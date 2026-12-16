package com.tpn.adbautoenable.esphome;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.util.Log;

import com.tpn.adbautoenable.PrefsAdbStateSource;

import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Connects the service to the ESPHome classes. The service calls sync() when it starts and stop()
 * when it ends. With the feature off, sync() reads one boolean and nothing else happens: no
 * thread, no socket, no mDNS record. With it on, the supervisor starts on its own thread, and the
 * identity and the encryption key are made there too, so no disk write happens on the caller's
 * thread. Nothing here throws.
 *
 * The server takes encrypted connections with the stored key. Plaintext connections are served
 * only by a debuggable build.
 *
 * The mDNS record is made by MdnsBridge when the server is up, with the port really bound, and is
 * taken off when the server is gone, when the feature is turned off and when the service stops.
 *
 * The web routes reach the running host through active(), and read its state through the methods
 * below.
 */
public final class EsphomeHost {
    private static final String TAG = "ADBAutoEnable";
    private static final String FRIENDLY_NAME = "ADB Auto Enable";

    private static volatile EsphomeHost active;

    private final Context context;
    private final SharedPreferences prefs;
    private final MdnsBridge mdns = new MdnsBridge(this::createAdvertiser);
    private EsphomeSupervisor supervisor;
    private MdnsBridge.Link link;

    public EsphomeHost(Context context, SharedPreferences prefs) {
        this.context = context;
        this.prefs = prefs;
        active = this;
    }

    /** The host of the running service, or null when there is none. For the web routes. */
    public static EsphomeHost active() {
        return active;
    }

    public synchronized boolean isServerRunning() {
        return supervisor != null && supervisor.isServerRunning();
    }

    /** The port really bound, or the preferred port when no server runs. */
    public synchronized int port() {
        return supervisor != null ? supervisor.getPort() : EsphomeSettings.PREFERRED_PORT;
    }

    public synchronized int clientCount() {
        return supervisor != null ? supervisor.clientCount() : 0;
    }

    /** Closes every connected client and keeps listening. Used after the key changed. */
    public synchronized void disconnectClients() {
        EsphomeServer server = supervisor != null ? supervisor.currentServer() : null;
        if (server != null) {
            server.disconnectClients();
        }
    }

    /** Makes the running state match the setting. Cheap, and safe to call at every start. */
    public synchronized void sync() {
        try {
            boolean enabled = EsphomeSettings.isEnabled(prefs);
            if (enabled && supervisor == null) {
                link = mdns.attach();
                supervisor = new EsphomeSupervisor(this::createServer, new AndroidLog())
                        .withListener(link);
                supervisor.start();
            } else if (!enabled && supervisor != null) {
                stopInBackground();
            }
        } catch (Throwable t) {
            Log.e(TAG, "The ESPHome feature could not be synced (" + t.getClass().getSimpleName() + ")");
        }
    }

    public synchronized void stop() {
        try {
            if (supervisor != null) {
                stopInBackground();
            }
        } catch (Throwable t) {
            Log.e(TAG, "The ESPHome feature could not be stopped (" + t.getClass().getSimpleName() + ")");
        } finally {
            if (active == this) {
                active = null;
            }
        }
    }

    /**
     * Stopping waits for the threads, so it never happens on the caller's thread. The link is
     * detached first, so that a late call of this supervisor cannot touch the record of a newer
     * one; the record is taken off at the end unless a newer supervisor has already started.
     */
    private void stopInBackground() {
        final EsphomeSupervisor old = supervisor;
        final MdnsBridge.Link oldLink = link;
        supervisor = null;
        link = null;
        Thread thread = new Thread(() -> {
            try {
                mdns.detach(oldLink);
                old.stop();
            } finally {
                try {
                    mdns.settle();
                } catch (Throwable t) {
                    Log.e(TAG, "The mDNS record could not be removed (" + t.getClass().getSimpleName() + ")");
                }
            }
        }, "esphome-stop");
        thread.setDaemon(true);
        thread.start();
    }

    private EsphomeServer createServer() {
        EsphomeIdentity identity =
                EsphomeIdentity.loadOrCreate(new PrefsIdentityStore(prefs), new SecureRandom());
        EsphomeKeyStore keys = new EsphomeKeyStore(new PrefsIdentityStore(prefs));
        // Make the key now, on this thread, so that it exists before the first client comes.
        Arrays.fill(keys.key(), (byte) 0);
        DeviceDetails details = new DeviceDetails(Build.MODEL, Build.MANUFACTURER, FRIENDLY_NAME);
        boolean debuggable = (context.getApplicationInfo().flags
                & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        return new EsphomeServer(identity, details, debuggable, new AndroidLog(),
                new PrefsAdbStateSource(context, prefs))
                .withNoiseKey(keys::key);
    }

    /**
     * Called once, on the supervisor thread, when the first server is up. The identity was made by
     * createServer a moment before, so this only reads it.
     */
    private ServiceAdvertiser createAdvertiser() {
        EsphomeIdentity identity =
                EsphomeIdentity.loadOrCreate(new PrefsIdentityStore(prefs), new SecureRandom());
        DeviceDetails details = new DeviceDetails(Build.MODEL, Build.MANUFACTURER, FRIENDLY_NAME);
        return new EsphomeMdns(context, identity, details.friendlyName, new AndroidLog());
    }

    private static final class AndroidLog implements EsphomeLog {
        @Override public void info(String message) {
            Log.i(TAG, message);
        }

        @Override public void warn(String message) {
            Log.w(TAG, message);
        }
    }
}
