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
 * thread, no socket. With it on, the supervisor starts on its own thread, and the identity and
 * the encryption key are made there too, so no disk write happens on the caller's thread.
 * Nothing here throws.
 *
 * The server takes encrypted connections with the stored key. Plaintext connections are served
 * only by a debuggable build.
 */
public final class EsphomeHost {
    private static final String TAG = "ADBAutoEnable";
    private static final String FRIENDLY_NAME = "ADB Auto Enable";

    private final Context context;
    private final SharedPreferences prefs;
    private EsphomeSupervisor supervisor;

    public EsphomeHost(Context context, SharedPreferences prefs) {
        this.context = context;
        this.prefs = prefs;
    }

    /** Makes the running state match the setting. Cheap, and safe to call at every start. */
    public synchronized void sync() {
        try {
            boolean enabled = EsphomeSettings.isEnabled(prefs);
            if (enabled && supervisor == null) {
                supervisor = new EsphomeSupervisor(this::createServer, new AndroidLog());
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
        }
    }

    /** Stopping waits for the threads, so it never happens on the caller's thread. */
    private void stopInBackground() {
        final EsphomeSupervisor old = supervisor;
        supervisor = null;
        Thread thread = new Thread(old::stop, "esphome-stop");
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

    private static final class AndroidLog implements EsphomeLog {
        @Override public void info(String message) {
            Log.i(TAG, message);
        }

        @Override public void warn(String message) {
            Log.w(TAG, message);
        }
    }
}
