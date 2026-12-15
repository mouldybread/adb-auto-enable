package com.tpn.adbautoenable;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;

/**
 * Runs the reconcile for port switching off. It owns the triggers, runs ReconcileRun on one
 * background thread with the real checks, and publishes the result as the port state and the
 * status text. Serialised with the boot run and manual switches through PortConfigGuard. A newer
 * trigger makes an older run stale, and the single thread runs them one after the other.
 *
 * It never switches the port. With port switching off the job is to keep wireless debugging on
 * and to find its port again, because the port changes every time it is re-enabled.
 *
 * Usage in AdbConfigService: create it once with the service prefs and a supplier for "the boot
 * run is active", call sync() on every service start, and call stop() in onDestroy. It watches
 * the port switching preference itself and registers or removes its triggers when it changes.
 */
final class ReconcileExecutor implements ReconcileTriggers.Listener {
    private static final String TAG = "ADBAutoEnable";
    // Same keys and names as AdbConfigService.
    private static final String KEY_SWITCH_PORT_ENABLED = "switch_port_enabled";
    private static final String KEY_LAST_PORT = "last_port";
    private static final String KEY_LAST_STATUS = "last_status";
    private static final String KEY_LAST_RECONCILE = "reconcile_last_outcome";
    private static final String KEY_LAST_RECONCILE_AT = "reconcile_last_at";
    private static final String ADB_WIFI_ENABLED = "adb_wifi_enabled";
    private static final String ADB_ALLOWED_CONNECTION_TIME = "adb_allowed_connection_time";

    private final Context context;
    private final SharedPreferences prefs;
    private final ReconcileGeneration generation = new ReconcileGeneration();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "network-reconcile");
        thread.setDaemon(true);
        return thread;
    });
    private final ReconcileTriggers triggers;
    // SharedPreferences keeps listeners weakly, so this field must stay referenced.
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener;

    ReconcileExecutor(Context context, SharedPreferences prefs, BooleanSupplier bootRunActive) {
        this.context = context.getApplicationContext();
        this.prefs = prefs;
        this.triggers = new ReconcileTriggers(this.context, this, this::portSwitchingOn, bootRunActive);
        this.prefListener = (changed, key) -> {
            if (KEY_SWITCH_PORT_ENABLED.equals(key)) {
                triggers.sync();
            }
        };
    }

    /** Call on every service start. */
    void sync() {
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        triggers.sync();
    }

    /** Call in onDestroy. */
    void stop() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        generation.cancel();
        triggers.stop();
        worker.shutdownNow();
    }

    /** Called on the main thread by ReconcileTriggers. */
    @Override public void onTrigger(String reason) {
        long token = generation.begin();
        try {
            worker.execute(() -> runOnce(reason, token));
        } catch (RejectedExecutionException e) {
            Log.d(TAG, "Reconcile trigger dropped, the executor is stopped");
        }
    }

    private void runOnce(String reason, long token) {
        if (!generation.isCurrent(token) || portSwitchingOn()) {
            return;
        }
        if (!PortConfigGuard.SHARED.tryStart(SystemClock.elapsedRealtime())) {
            Log.i(TAG, "Reconcile (" + reason + ") skipped: a port configuration is running");
            return;
        }
        try {
            if (SecureSettingsPolicy.decide(hasSecureSettingsPermission(), settingEnabled())
                    == SecureSettingsPolicy.Action.STOP) {
                Log.e(TAG, "Reconcile (" + reason + "): " + SecureSettingsPolicy.STOP_STATUS);
                publish(PortState.FAILED, SecureSettingsPolicy.STOP_STATUS, -1);
                triggers.noteRefused();
                return;
            }
            Log.i(TAG, "Reconcile starting: " + reason);
            ReconcileRun.Outcome outcome = ReconcileRun.run(new DeviceEnv(), generation, token,
                    ReconcileBackoff.DEFAULT_MILLIS, millis -> Thread.sleep(millis));
            Log.i(TAG, "Reconcile finished: " + outcome);
            recordOutcome(outcome);
            applyOutcome(outcome);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            Log.e(TAG, "Reconcile failed", e);
        } finally {
            PortConfigGuard.SHARED.finish();
        }
    }

    private void recordOutcome(ReconcileRun.Outcome outcome) {
        String wire = ReconcileResult.wire(outcome);
        if (wire != null) {
            prefs.edit()
                    .putString(KEY_LAST_RECONCILE, wire)
                    .putLong(KEY_LAST_RECONCILE_AT, System.currentTimeMillis())
                    .apply();
        }
    }

    private void applyOutcome(ReconcileRun.Outcome outcome) {
        PortState state = ReconcileResult.portState(outcome);
        int port = PortStateStore.knownPort(prefs);
        String status = ReconcileResult.status(outcome, port);
        if (state == null || status == null) {
            return;
        }
        publish(state, status, port);
        if (outcome == ReconcileRun.Outcome.REFUSED || outcome == ReconcileRun.Outcome.EXHAUSTED) {
            // Gave up. Only a network event or a service start tries again, so a network that
            // never allows wireless debugging does not cause a scan every few minutes.
            triggers.noteRefused();
        }
    }

    private void publish(PortState state, String status, int port) {
        if (state == PortState.DISCOVERED && port > 0) {
            PortStateStore.set(prefs, state, port);
        } else {
            PortStateStore.set(prefs, state);
        }
        prefs.edit().putString(KEY_LAST_STATUS, status).apply();
    }

    private boolean portSwitchingOn() {
        return prefs.getBoolean(KEY_SWITCH_PORT_ENABLED, true);
    }

    private boolean settingEnabled() {
        return Settings.Global.getInt(context.getContentResolver(), ADB_WIFI_ENABLED, 0) == 1;
    }

    private boolean hasSecureSettingsPermission() {
        return context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED;
    }

    private final class DeviceEnv implements ReconcileRun.Env {
        @Override public boolean settingEnabled() {
            return ReconcileExecutor.this.settingEnabled();
        }

        @Override public void enableSetting() {
            PortStateStore.set(prefs, PortState.DISCOVERING);
            triggers.noteOwnWrite();
            try {
                Settings.Global.putInt(context.getContentResolver(), ADB_WIFI_ENABLED, 1);
                Settings.Global.putLong(context.getContentResolver(), ADB_ALLOWED_CONNECTION_TIME, 0L);
            } catch (SecurityException e) {
                Log.e(TAG, "Reconcile could not write adb_wifi_enabled", e);
            }
        }

        @Override public boolean knownPortAnswers() {
            int port = PortStateStore.knownPort(prefs);
            if (port <= 0) {
                return false;
            }
            LocalAddressSet addresses = NetworkAddresses.snapshot(context);
            List<String> hosts = AdbCandidateHosts.order(null, addresses.physical(), addresses.vpn());
            AdbTlsProbe probe = new AdbTlsProbe();
            for (String host : hosts) {
                if (probe.isAdb(new AdbEndpoint(host, port))) {
                    return true;
                }
            }
            return false;
        }

        @Override public boolean rediscoverPort() {
            PortStateStore.set(prefs, PortState.DISCOVERING);
            AdbEndpoint endpoint = AdbDiscovery.discover(context);
            if (endpoint == null) {
                int cachedPort = prefs.getInt(KEY_LAST_PORT, -1);
                endpoint = AdbPortScanner.find(context, cachedPort, new AdbTlsProbe());
            }
            if (endpoint == null) {
                return false;
            }
            Log.i(TAG, "Reconcile found the wireless debugging port: " + endpoint);
            prefs.edit().putInt(KEY_LAST_PORT, endpoint.port).apply();
            PortStateStore.set(prefs, PortState.DISCOVERED, endpoint.port);
            return true;
        }
    }
}
