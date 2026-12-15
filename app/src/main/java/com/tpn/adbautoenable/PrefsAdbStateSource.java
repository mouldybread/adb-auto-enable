package com.tpn.adbautoenable;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import com.tpn.adbautoenable.esphome.AdbStateSource;
import com.tpn.adbautoenable.esphome.PrefsRunStore;
import com.tpn.adbautoenable.esphome.RunRecord;
import com.tpn.adbautoenable.esphome.RunStore;

import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Reads the state of wireless ADB for the ESPHome entities, the same way the web interface's
 * status route does: the same preference keys, the same Settings.Global value, the same probe
 * of the target port and the same CurrentPortResolver. It lives in this package because
 * PortStateStore and CurrentPortResolver are package-private. Nothing here writes anything.
 * The Run setup now button does what POST /api/test does: it hands a BOOT_COMPLETED broadcast
 * to BootReceiver on its own thread.
 */
public final class PrefsAdbStateSource implements AdbStateSource {
    private static final String TAG = "ADBAutoEnable";
    private static final String KEY_TARGET_PORT = "target_port";
    private static final String KEY_LAST_PORT = "last_port";
    private static final String KEY_PAIRED = "is_paired";
    private static final String KEY_RECOVERY = "reconcile_last_outcome";
    private static final String WRITE_SECURE_SETTINGS = "android.permission.WRITE_SECURE_SETTINGS";
    private static final String LOOPBACK = "127.0.0.1";
    private static final int PROBE_TIMEOUT_MS = 300;

    private final Context context;
    private final SharedPreferences prefs;
    private final RunStore runStore;

    public PrefsAdbStateSource(Context context, SharedPreferences prefs) {
        this.context = context;
        this.prefs = prefs;
        this.runStore = new PrefsRunStore(prefs);
    }

    @Override public Boolean wirelessDebuggingOn() {
        return Settings.Global.getInt(context.getContentResolver(), "adb_wifi_enabled", 0) == 1;
    }

    @Override public Boolean targetPortAnswers() {
        int target = targetPort();
        String ip = deviceIp();
        if (ip != null && checkSocket(ip, target)) {
            return Boolean.TRUE;
        }
        return checkSocket(LOOPBACK, target);
    }

    @Override public Boolean paired() {
        return prefs.getBoolean(KEY_PAIRED, false);
    }

    @Override public Boolean secureSettingsGranted() {
        return context.checkSelfPermission(WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override public int adbPort() {
        return CurrentPortResolver.resolve(deviceIp(), targetPort(),
                prefs.getInt(KEY_LAST_PORT, -1), this::checkSocket);
    }

    @Override public long uptimeSeconds() {
        return SystemClock.elapsedRealtime() / 1000L;
    }

    @Override public String portState() {
        return PortStateStore.get(prefs).wire;
    }

    /** Only the four known words are passed on, never any other stored text. */
    @Override public String lastRecovery() {
        String value = prefs.getString(KEY_RECOVERY, null);
        if ("healthy".equals(value) || "recovered".equals(value) || "refused".equals(value)
                || "exhausted".equals(value)) {
            return value;
        }
        return null;
    }

    @Override public String androidVersion() {
        return "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
    }

    @Override public RunRecord lastRun() {
        return runStore.load();
    }

    @Override public void runSetupNow() {
        Thread thread = new Thread(() -> {
            try {
                new BootReceiver().onReceive(context, new Intent(Intent.ACTION_BOOT_COMPLETED));
            } catch (Throwable t) {
                Log.w(TAG, "Run setup now from ESPHome could not start ("
                        + t.getClass().getSimpleName() + ")");
            }
        }, "esphome-run-setup");
        thread.setDaemon(true);
        thread.start();
    }

    private int targetPort() {
        return prefs.getInt(KEY_TARGET_PORT, 5555);
    }

    /** The live device address, or null when there is none worth probing. */
    private String deviceIp() {
        String ip = NetworkUtils.getLiveDeviceIP(context);
        if (ip == null || LOOPBACK.equals(ip) || "0.0.0.0".equals(ip)) {
            return null;
        }
        return ip;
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
