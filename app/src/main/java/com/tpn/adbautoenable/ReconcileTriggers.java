package com.tpn.adbautoenable;

import android.content.Context;
import android.database.ContentObserver;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The event sources for the reconcile. Registered only while port switching is off, so users
 * with port switching on get no callback, observer or timer from this class.
 *
 * Sources: a network callback for Wi-Fi, Ethernet and VPN, a ContentObserver on
 * adb_wifi_enabled as a safety net, a slow periodic probe, and the service start. Bursts are
 * collapsed by Debouncer, and TriggerGate keeps a refused write from triggering itself. While
 * the boot run is active a due trigger is deferred, so the boot flow is never disturbed.
 *
 * The listener runs on the main thread and must hand the work to a background thread. Nothing
 * creates this class yet. The executor that listens to it comes in CP4.
 */
final class ReconcileTriggers {
    interface Listener {
        void onTrigger(String reason);
    }

    static final long DEBOUNCE_MS = 3000;
    static final long MAX_WAIT_MS = 10000;
    static final long PERIODIC_MS = 4 * 60 * 1000L;
    static final long OWN_WRITE_GRACE_MS = 30 * 1000L;
    /** Callbacks that arrive this soon after registering describe the current state, not a change. */
    static final long REGISTRATION_BURST_MS = 1000;

    private static final String TAG = "ADBAutoEnable";
    private static final String ADB_WIFI_ENABLED = "adb_wifi_enabled";

    private final Context context;
    private final Listener listener;
    private final BooleanSupplier portSwitchingOn;
    private final BooleanSupplier bootRunActive;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Debouncer debouncer = new Debouncer(DEBOUNCE_MS, MAX_WAIT_MS);
    private final TriggerGate gate = new TriggerGate(OWN_WRITE_GRACE_MS);
    private final Runnable checkDueRunnable = this::checkDue;
    private final Runnable periodicRunnable = this::onPeriodic;

    private ConnectivityManager.NetworkCallback networkCallback;
    private ContentObserver settingObserver;
    private List<String> lastAddresses = Collections.emptyList();
    private long registeredAtMs;
    private volatile String pendingReason = "";

    ReconcileTriggers(Context context, Listener listener, BooleanSupplier portSwitchingOn,
                      BooleanSupplier bootRunActive) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.portSwitchingOn = portSwitchingOn;
        this.bootRunActive = bootRunActive;
    }

    /**
     * Call on every service start and whenever the port switching preference changes. It
     * registers the sources while port switching is off and removes them while it is on, and
     * counts as a service start trigger.
     */
    synchronized void sync() {
        if (portSwitchingOn.getAsBoolean()) {
            unregister();
            return;
        }
        if (networkCallback == null) {
            register();
        }
        request(TriggerGate.Source.SERVICE_START, "service start");
    }

    synchronized void stop() {
        unregister();
    }

    /** The reconcile wrote adb_wifi_enabled. The setting going off just after is not a new event. */
    void noteOwnWrite() {
        gate.noteOwnWrite(SystemClock.elapsedRealtime());
    }

    /** The reconcile ended because the write was refused. Waits for a network event or a service start. */
    void noteRefused() {
        gate.noteRefused();
    }

    private void register() {
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        if (cm == null) {
            Log.w(TAG, "Reconcile triggers: no ConnectivityManager");
            return;
        }
        // The default request only matches networks that are not a VPN and are trusted. VPN has to
        // be an event source, and a LAN without Internet must match too, so those are removed.
        NetworkRequest request = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED)
                .build();
        ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) {
                onNetworkEvent("network available", true);
            }

            @Override public void onLost(Network network) {
                onNetworkEvent("network lost", true);
            }

            @Override public void onLinkPropertiesChanged(Network network, LinkProperties properties) {
                onNetworkEvent("link properties changed", false);
            }
        };
        ContentObserver observer = new ContentObserver(handler) {
            @Override public void onChange(boolean selfChange) {
                if (!settingEnabled()) {
                    ReconcileTriggers.this.request(TriggerGate.Source.SETTING_OFF, "adb_wifi_enabled went off");
                }
            }
        };
        try {
            registeredAtMs = SystemClock.elapsedRealtime();
            lastAddresses = currentAddresses();
            cm.registerNetworkCallback(request, callback, handler);
            networkCallback = callback;
            context.getContentResolver().registerContentObserver(
                    Settings.Global.getUriFor(ADB_WIFI_ENABLED), false, observer);
            settingObserver = observer;
            handler.postDelayed(periodicRunnable, PERIODIC_MS);
        } catch (RuntimeException e) {
            Log.w(TAG, "Reconcile triggers could not be registered", e);
            unregister();
        }
    }

    private void unregister() {
        handler.removeCallbacksAndMessages(null);
        debouncer.clear();
        if (networkCallback != null) {
            try {
                ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
                if (cm != null) {
                    cm.unregisterNetworkCallback(networkCallback);
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "Reconcile network callback could not be removed", e);
            }
            networkCallback = null;
        }
        if (settingObserver != null) {
            context.getContentResolver().unregisterContentObserver(settingObserver);
            settingObserver = null;
        }
    }

    /**
     * Availability and loss always trigger, because an address-only check can miss a quick drop
     * and return. A link properties change triggers only when the address set really changed,
     * which filters IPv6 rotation noise.
     */
    private void onNetworkEvent(String reason, boolean always) {
        long now = SystemClock.elapsedRealtime();
        if (now - registeredAtMs < REGISTRATION_BURST_MS) {
            return;
        }
        List<String> addresses = currentAddresses();
        boolean changed = AddressSetDiff.changed(lastAddresses, addresses);
        lastAddresses = addresses;
        if (!always && !changed) {
            return;
        }
        request(TriggerGate.Source.NETWORK, changed ? reason + " (addresses changed)" : reason);
    }

    private void request(TriggerGate.Source source, String reason) {
        long now = SystemClock.elapsedRealtime();
        if (!gate.allow(source, now)) {
            Log.d(TAG, "Reconcile trigger ignored: " + reason);
            return;
        }
        pendingReason = reason;
        debouncer.trigger(now);
        handler.removeCallbacks(checkDueRunnable);
        handler.postDelayed(checkDueRunnable, Math.max(50, debouncer.millisUntilDue(now)));
    }

    private void checkDue() {
        long now = SystemClock.elapsedRealtime();
        long wait = debouncer.millisUntilDue(now);
        if (wait < 0) {
            return;
        }
        if (wait > 0) {
            handler.postDelayed(checkDueRunnable, wait);
            return;
        }
        if (bootRunActive.getAsBoolean()) {
            // The boot run owns the ports. Try again after a quiet window.
            debouncer.trigger(now);
            handler.postDelayed(checkDueRunnable, DEBOUNCE_MS);
            return;
        }
        if (debouncer.takeIfDue(now)) {
            Log.i(TAG, "Reconcile trigger: " + pendingReason);
            listener.onTrigger(pendingReason);
        }
    }

    private void onPeriodic() {
        if (networkCallback == null) {
            return;
        }
        request(TriggerGate.Source.PERIODIC, "periodic probe");
        handler.postDelayed(periodicRunnable, PERIODIC_MS);
    }

    private boolean settingEnabled() {
        return Settings.Global.getInt(context.getContentResolver(), ADB_WIFI_ENABLED, 0) == 1;
    }

    private List<String> currentAddresses() {
        return NetworkAddresses.snapshot(context).all();
    }
}
