package com.tpn.adbautoenable.esphome;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;

import java.util.Map;

/**
 * Advertises the name and _esphomelib._tcp with Android's NsdManager, so that Home Assistant finds
 * the device on its own. The records are EsphomeMdnsRecord.txt. The port is the one the server
 * really bound, so the record is made only after a bind and is made again when the port changes.
 *
 * Adapted from EspHomeMdns in libs/esphome-api-android of GlassworksHQ/glassworks (MIT licence,
 * Copyright (c) 2026 aguilaair; see THIRD_PARTY_NOTICES.md), through EsphomeMdns.kt in
 * android-stream-viewer. What is changed: it uses this app's identity and record builder, has no
 * board and no provisioning records, logs through EsphomeLog, takes a new port, registers again
 * when the active network changes between Wi-Fi and Ethernet, and stop() is safe when the
 * registration has not finished.
 *
 * The SRV target is Android's own host name, not the device name: NsdManager has no way to set it.
 * Whether Home Assistant shows the right name with that is not verified (CP9).
 *
 * Android may rename the service ("name (2)") when the name is taken on the network. A record that
 * is replaced is first unregistered, and the new one is registered when Android says the old one
 * is gone, so that the device does not clash with itself.
 *
 * One registration at a time. Every method and every callback synchronizes on this object, so any
 * thread may call them. Nothing here is logged with a secret: the log has the name, the port and
 * the network, never the records.
 */
public final class EsphomeMdns implements ServiceAdvertiser {
    private final Context app;
    private final EsphomeIdentity identity;
    private final String friendlyName;
    private final EsphomeLog log;

    // Made on first use: the NsdManager constructor waits for its channel to Android's NsdService.
    private NsdManager nsd;
    private ConnectivityManager connectivity;
    private Registration current;
    private int wantedPort;
    private ConnectivityManager.NetworkCallback watch;
    private String watchedNetwork = EsphomeMdnsRecord.NETWORK_WIFI;

    public EsphomeMdns(Context context, EsphomeIdentity identity, String friendlyName, EsphomeLog log) {
        Context applicationContext = context.getApplicationContext();
        this.app = applicationContext != null ? applicationContext : context;
        this.identity = identity;
        this.friendlyName = friendlyName;
        this.log = log == null ? EsphomeLog.NONE : log;
    }

    @Override public synchronized void advertise(int port) {
        try {
            wantedPort = port;
            startWatch();
            if (current == null) {
                register(port);
            } else if (current.port != port) {
                retire(current);
            }
        } catch (RuntimeException e) {
            log.warn("mDNS: could not advertise (" + e.getClass().getSimpleName() + ")");
        }
    }

    @Override public synchronized void stop() {
        try {
            wantedPort = 0;
            stopWatch();
            if (current != null) {
                retire(current);
            }
        } catch (RuntimeException e) {
            log.warn("mDNS: could not stop (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** Registers the record again, for example after the network changed. */
    private void refresh() {
        if (wantedPort <= 0) {
            return;
        }
        if (current == null) {
            register(wantedPort);
        } else {
            retire(current);
        }
    }

    private NsdManager nsd() {
        if (nsd == null) {
            nsd = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
        }
        return nsd;
    }

    private ConnectivityManager connectivity() {
        if (connectivity == null) {
            connectivity = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
        }
        return connectivity;
    }

    private void register(int port) {
        NsdManager manager = nsd();
        if (manager == null) {
            log.warn("mDNS: this device has no NsdManager");
            return;
        }
        Map<String, String> records;
        try {
            records = EsphomeMdnsRecord.txt(identity, friendlyName, watchedNetwork, true);
        } catch (IllegalArgumentException e) {
            log.warn("mDNS: the record is not valid");
            return;
        }
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(identity.name);
        info.setServiceType(EsphomeMdnsRecord.SERVICE_TYPE);
        info.setPort(port);
        for (Map.Entry<String, String> entry : records.entrySet()) {
            info.setAttribute(entry.getKey(), entry.getValue());
        }
        Registration registration = new Registration(port);
        try {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration);
            current = registration;
        } catch (RuntimeException e) {
            log.warn("mDNS: registerService threw " + e.getClass().getSimpleName());
        }
    }

    /**
     * Takes the registration off the network. One that has not finished registering is marked, and
     * removes itself when Android reports it. The next registration, if one is wanted, follows when
     * Android reports that this one is gone.
     */
    private void retire(Registration registration) {
        registration.stale = true;
        if (!registration.registered || registration.unregistering) {
            return;
        }
        registration.unregistering = true;
        try {
            nsd().unregisterService(registration);
        } catch (RuntimeException e) {
            // The second call for one registration is refused; the callback ends it.
            log.warn("mDNS: unregisterService threw " + e.getClass().getSimpleName());
        }
    }

    private void ended(Registration registration, boolean registerAgain) {
        registration.registered = false;
        if (current == registration) {
            current = null;
        }
        if (registerAgain && wantedPort > 0 && current == null) {
            register(wantedPort);
        }
    }

    private void startWatch() {
        if (watch != null) {
            return;
        }
        ConnectivityManager manager = connectivity();
        if (manager == null) {
            return;
        }
        watchedNetwork = networkOf(activeCapabilities(manager));
        ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
                onNetwork(networkOf(capabilities));
            }
        };
        try {
            manager.registerDefaultNetworkCallback(callback);
            watch = callback;
        } catch (RuntimeException e) {
            log.warn("mDNS: the network could not be watched (" + e.getClass().getSimpleName() + ")");
        }
    }

    private void stopWatch() {
        ConnectivityManager.NetworkCallback callback = watch;
        watch = null;
        if (callback == null) {
            return;
        }
        try {
            connectivity().unregisterNetworkCallback(callback);
        } catch (RuntimeException e) {
            log.warn("mDNS: the network watch could not be removed (" + e.getClass().getSimpleName() + ")");
        }
    }

    private synchronized void onNetwork(String network) {
        if (watch == null || network.equals(watchedNetwork)) {
            return;
        }
        watchedNetwork = network;
        log.info("mDNS: the network is now " + network + ", registering the record again");
        try {
            refresh();
        } catch (RuntimeException e) {
            log.warn("mDNS: could not register again (" + e.getClass().getSimpleName() + ")");
        }
    }

    private static NetworkCapabilities activeCapabilities(ConnectivityManager manager) {
        try {
            Network network = manager.getActiveNetwork();
            return network == null ? null : manager.getNetworkCapabilities(network);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** ethernet when the default network is Ethernet, otherwise wifi (also when it is not known). */
    static String networkOf(NetworkCapabilities capabilities) {
        if (capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            return EsphomeMdnsRecord.NETWORK_ETHERNET;
        }
        return EsphomeMdnsRecord.NETWORK_WIFI;
    }

    private final class Registration implements NsdManager.RegistrationListener {
        final int port;
        // The fields below are used only while holding the lock of the outer object.
        boolean registered;
        boolean unregistering;
        boolean stale;

        Registration(int port) {
            this.port = port;
        }

        @Override public void onServiceRegistered(NsdServiceInfo info) {
            synchronized (EsphomeMdns.this) {
                registered = true;
                log.info("mDNS: registered " + info.getServiceName() + "." + EsphomeMdnsRecord.SERVICE_TYPE
                        + " on port " + port);
                if (stale) {
                    retire(this);
                }
            }
        }

        @Override public void onRegistrationFailed(NsdServiceInfo info, int errorCode) {
            synchronized (EsphomeMdns.this) {
                log.warn("mDNS: registration failed (" + errorCode + ")");
                // Only a record for another port is tried: the same one again could fail forever.
                ended(this, wantedPort > 0 && wantedPort != port);
            }
        }

        @Override public void onServiceUnregistered(NsdServiceInfo info) {
            synchronized (EsphomeMdns.this) {
                log.info("mDNS: unregistered " + info.getServiceName());
                ended(this, true);
            }
        }

        @Override public void onUnregistrationFailed(NsdServiceInfo info, int errorCode) {
            synchronized (EsphomeMdns.this) {
                log.warn("mDNS: unregistration failed (" + errorCode + ")");
                ended(this, true);
            }
        }
    }
}
