package com.tpn.adbautoenable;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.util.Log;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The actions that both the web interface and Home Assistant (ESPHome) can start: switch the
 * port now, look for the wireless debugging port again, ask for the Secure Settings permission
 * again, and change the two settings behind the port. The code is the code that was in
 * WebServer, moved here so that one copy serves both. There is one instance for the whole
 * process (see get), so the guards below, the permission request running flag and the
 * find-port rate limit, hold across both entry points. PortConfigGuard.SHARED is shared with the
 * boot setup, as before.
 */
final class AdbControls {
    private static final String TAG = "ADBAutoEnable";
    private static final String PREFS_NAME = "ADBAutoEnablePrefs";
    private static final String KEY_TARGET_PORT = "target_port";
    private static final String KEY_SWITCH_PORT_ENABLED = "switch_port_enabled";
    private static final String KEY_LAST_PORT = "last_port";
    private static final String KEY_PAIRED = "is_paired";
    private static final String WRITE_SECURE_SETTINGS = "android.permission.WRITE_SECURE_SETTINGS";
    private static final long TARGET_PORT_VERIFY_TIMEOUT_MS = 15000;
    private static final long FIND_PORT_INTERVAL_MS = 5000;
    private static final int PROBE_TIMEOUT_MS = 300;

    enum SwitchStart { STARTED, PORT_SWITCHING_OFF, BUSY }

    enum FindStart { STARTED, PORT_SWITCHING_ON, TOO_SOON }

    /** The answer of a permission request: busy, or what happened. */
    static final class PermissionAttempt {
        final boolean busy;
        final SecureSettingsGrant.Outcome outcome;

        private PermissionAttempt(boolean busy, SecureSettingsGrant.Outcome outcome) {
            this.busy = busy;
            this.outcome = outcome;
        }

        static PermissionAttempt busyNow() {
            return new PermissionAttempt(true, null);
        }

        static PermissionAttempt of(SecureSettingsGrant.Outcome outcome) {
            return new PermissionAttempt(false, outcome);
        }
    }

    private static AdbControls instance;

    /** The one instance of the process. */
    static synchronized AdbControls get(Context context) {
        if (instance == null) {
            instance = new AdbControls(context.getApplicationContext());
        }
        return instance;
    }

    private final Context context;
    private final AdbHelper adbHelper;
    private final AtomicBoolean permissionRequestRunning = new AtomicBoolean(false);
    private final Object findLock = new Object();
    private long lastFindPortMs;

    private AdbControls(Context context) {
        this.context = context;
        this.adbHelper = new AdbHelper(context);
    }

    private SharedPreferences getPrefs() {
        return NetworkUtils.getDeviceProtectedPrefs(context, PREFS_NAME);
    }

    // ---- The two settings behind the port ------------------------------------------------

    int getTargetPort() {
        return getPrefs().getInt(KEY_TARGET_PORT, 5555);
    }

    /** Saves the target port; false, and nothing saved, when it is not a port. */
    boolean setTargetPort(int port) {
        if (!TargetPortRule.isValid(port)) {
            return false;
        }
        getPrefs().edit().putInt(KEY_TARGET_PORT, port).apply();
        Log.i(TAG, "Target port updated to " + port);
        return true;
    }

    boolean isPortSwitchEnabled() {
        return getPrefs().getBoolean(KEY_SWITCH_PORT_ENABLED, true);
    }

    void setPortSwitchEnabled(boolean enabled) {
        getPrefs().edit().putBoolean(KEY_SWITCH_PORT_ENABLED, enabled).apply();
        Log.i(TAG, "Port switching set to " + enabled);
    }

    // ---- Switch the port now --------------------------------------------------------------

    /**
     * Starts a manual port switch on its own thread. The boot flow and a manual switch must not
     * run at the same time, so a switch is refused while PortConfigGuard is held. A thread that
     * cannot be started releases the guard and the exception goes to the caller.
     */
    SwitchStart startPortSwitch() {
        if (!isPortSwitchEnabled()) {
            Log.i(TAG, "Port switch requested but port switching is turned off");
            return SwitchStart.PORT_SWITCHING_OFF;
        }
        if (!PortConfigGuard.SHARED.tryStart(SystemClock.elapsedRealtime())) {
            Log.i(TAG, "Port switch requested while another port configuration is running");
            return SwitchStart.BUSY;
        }
        try {
            new Thread(this::runSwitch).start();
        } catch (RuntimeException e) {
            PortConfigGuard.SHARED.finish();
            throw e;
        }
        return SwitchStart.STARTED;
    }

    /** Runs on its own thread, holding PortConfigGuard.SHARED, which it releases at the end. */
    private void runSwitch() {
        SharedPreferences prefs = getPrefs();
        try {
            PortStateStore.set(prefs, PortState.DISCOVERING);
            Log.i(TAG, "Discovering ADB port...");
            AdbEndpoint endpoint = discoverEndpoint();

            if (endpoint == null) {
                Log.e(TAG, "Could not find ADB port");
                PortStateStore.set(prefs, PortState.FAILED);
                return;
            }

            int targetPort = getTargetPort();

            Log.i(TAG, "Found ADB at " + endpoint + ", switching to target port " + targetPort + "...");
            prefs.edit().putInt(KEY_LAST_PORT, endpoint.port).apply();
            PortStateStore.set(prefs, PortState.DISCOVERED, endpoint.port);

            // Loopback first, then the resolved LAN host and local Wi-Fi/Ethernet
            // addresses (Fixes #8, Fixes #21).
            boolean success = false;
            for (String host : NetworkUtils.getAdbCandidateHosts(context, endpoint.host)) {
                Log.i(TAG, "Switching via " + host + "...");
                success = adbHelper.switchToPort(host, endpoint.port, targetPort);
                if (success) break;
            }

            if (success && waitForTargetPort(endpoint.host, targetPort)) {
                Log.i(TAG, "Successfully switched to port " + targetPort);
                PortStateStore.set(prefs, PortState.SWITCHED, targetPort);
            } else {
                Log.e(TAG, "Failed to switch to port " + targetPort
                        + (success ? " (the port did not come up)" : ""));
                PortStateStore.set(prefs, PortState.FAILED);
            }

        } catch (Exception e) {
            Log.e(TAG, "Switch error", e);
            PortStateStore.set(prefs, PortState.FAILED);
        } finally {
            PortConfigGuard.SHARED.finish();
        }
    }

    /** Polls the target port on the candidate hosts until one answers or the deadline passes. */
    private boolean waitForTargetPort(String resolvedHost, int targetPort) throws InterruptedException {
        List<String> hosts = NetworkUtils.getAdbCandidateHosts(context, resolvedHost);
        long deadline = SystemClock.elapsedRealtime() + TARGET_PORT_VERIFY_TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            for (String host : hosts) {
                if (checkSocket(host, targetPort)) return true;
            }
            Thread.sleep(500);
        }
        return false;
    }

    // ---- Find the port now ----------------------------------------------------------------

    /**
     * Looks for the wireless debugging port again. A service start is one of the reconcile
     * triggers, so starting the service is all that is needed. Port switching off only, and not
     * more often than every 5 seconds. Exceptions from starting the service go to the caller.
     */
    FindStart startFindPort() {
        if (isPortSwitchEnabled()) {
            return FindStart.PORT_SWITCHING_ON;
        }
        synchronized (findLock) {
            long now = SystemClock.elapsedRealtime();
            if (lastFindPortMs != 0 && now - lastFindPortMs < FIND_PORT_INTERVAL_MS) {
                return FindStart.TOO_SOON;
            }
            lastFindPortMs = now;
        }
        Log.i(TAG, "Find port requested");
        context.startForegroundService(new Intent(context, AdbConfigService.class));
        return FindStart.STARTED;
    }

    // ---- Ask for the Secure Settings permission again -------------------------------------

    private boolean hasSecureSettingsPermission() {
        return context.checkSelfPermission(WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Asks the device for WRITE_SECURE_SETTINGS again, the same way the pairing step does, and
     * reports what happened. The request runs while the caller waits, so the answer is the
     * result and not "started"; a caller that must not wait runs it on a worker. A device that
     * refuses the grant is an expected outcome, so it is a normal answer. Only one request runs
     * at a time, whoever asked.
     */
    PermissionAttempt requestSecureSettingsPermission() {
        if (!permissionRequestRunning.compareAndSet(false, true)) {
            return PermissionAttempt.busyNow();
        }
        try {
            Log.i(TAG, "Retrying WRITE_SECURE_SETTINGS permission request");
            SecureSettingsGrant.Outcome outcome;
            if (hasSecureSettingsPermission()) {
                outcome = SecureSettingsGrant.Outcome.GRANTED;
            } else {
                boolean paired = getPrefs().getBoolean(KEY_PAIRED, false);
                boolean portFound = false;
                if (paired) {
                    AdbEndpoint endpoint = discoverEndpoint();
                    portFound = endpoint != null;
                    if (portFound) {
                        for (String host : NetworkUtils.getAdbCandidateHosts(context, endpoint.host)) {
                            Log.i(TAG, "Requesting permission via " + host + " on " + endpoint);
                            if (adbHelper.selfGrantPermission(host, endpoint.port,
                                    context.getPackageName(), WRITE_SECURE_SETTINGS)) {
                                break;
                            }
                        }
                    }
                }
                // What counts is whether the app holds the permission now, not what the command said.
                outcome = SecureSettingsGrant.outcomeOf(paired, portFound, hasSecureSettingsPermission());
            }
            Log.i(TAG, "Permission request result: " + outcome);
            return PermissionAttempt.of(outcome);
        } finally {
            permissionRequestRunning.set(false);
        }
    }

    // ---- Shared helpers -------------------------------------------------------------------

    /** Finds the wireless debugging endpoint: mDNS first, then a port scan. */
    AdbEndpoint discoverEndpoint() {
        AdbEndpoint endpoint = AdbDiscovery.discover(context);
        if (endpoint != null) return endpoint;
        Log.i(TAG, "mDNS discovery found nothing, falling back to port scan");
        int cachedPort = getPrefs().getInt(KEY_LAST_PORT, -1);
        return AdbPortScanner.find(context, cachedPort,
                candidate -> adbHelper.connect(candidate.host, candidate.port));
    }

    private boolean checkSocket(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), PROBE_TIMEOUT_MS);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
