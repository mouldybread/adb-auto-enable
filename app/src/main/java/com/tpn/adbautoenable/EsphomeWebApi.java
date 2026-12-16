package com.tpn.adbautoenable;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.tpn.adbautoenable.esphome.EsphomeHost;
import com.tpn.adbautoenable.esphome.EsphomeIdentity;
import com.tpn.adbautoenable.esphome.EsphomeKeyStore;
import com.tpn.adbautoenable.esphome.EsphomeSettings;
import com.tpn.adbautoenable.esphome.PrefsIdentityStore;

import java.util.Arrays;
import java.util.Locale;

/**
 * What the ESPHome routes of the web interface do, kept out of WebServer. The on-device screen
 * uses keyText() and regenerateKey() too, so the key has one way in and one way out. The key is
 * only ever returned by key() and keyText(), and never written to a log or put in another answer.
 * Reading or making the key writes to the disk when there is none yet: not for the main thread.
 */
final class EsphomeWebApi {
    private static final String TAG = "ADBAutoEnable";
    private static final String PREFS_NAME = "ADBAutoEnablePrefs";

    private EsphomeWebApi() {}

    private static SharedPreferences prefs(Context context) {
        return NetworkUtils.getDeviceProtectedPrefs(context, PREFS_NAME);
    }

    /** The state of the feature. The port is the one really bound, or 6053 when nothing runs. */
    static String status(Context context) {
        SharedPreferences prefs = prefs(context);
        EsphomeHost host = EsphomeHost.active();
        boolean running = host != null && host.isServerRunning();
        int port = host != null ? host.port() : EsphomeSettings.PREFERRED_PORT;
        int clients = host != null ? host.clientCount() : 0;
        String name = new PrefsIdentityStore(prefs).getString(EsphomeIdentity.KEY_NAME);
        return statusJson(EsphomeSettings.isEnabled(prefs), EsphomeSettings.isControlsEnabled(prefs),
                running, name, port, clients);
    }

    /** The status answer. It never has the key. */
    static String statusJson(boolean enabled, boolean controls, boolean running, String name,
                             int port, int clients) {
        return String.format(Locale.US,
                "{\"enabled\":%b,\"controls\":%b,\"running\":%b,\"name\":%s,\"port\":%d,\"clients\":%d}",
                enabled, controls, running, ApiJson.quote(name == null ? "" : name), port, clients);
    }

    /** Null when the two form values are acceptable, otherwise the reason they are not. */
    static String validateSettings(String enabled, String controls) {
        if ((enabled != null && parse(enabled) == null) || (controls != null && parse(controls) == null)) {
            return "enabled and controls must be true or false";
        }
        if (enabled == null && controls == null) {
            return "enabled or controls is required";
        }
        return null;
    }

    /** Null when the settings were applied, otherwise the reason they were not. */
    static String applySettings(Context context, String enabled, String controls) {
        String error = validateSettings(enabled, controls);
        if (error != null) {
            return error;
        }
        Boolean enabledValue = parse(enabled);
        Boolean controlsValue = parse(controls);
        SharedPreferences prefs = prefs(context);
        if (enabledValue != null) {
            EsphomeSettings.setEnabled(prefs, enabledValue);
        }
        if (controlsValue != null) {
            EsphomeSettings.setControlsEnabled(prefs, controlsValue);
        }
        EsphomeHost host = EsphomeHost.active();
        if (host != null) {
            host.sync();
        }
        Log.i(TAG, "Web API: ESPHome settings changed (enabled=" + enabledValue + ", controls=" + controlsValue + ")");
        return null;
    }

    /** The key as base64, made and saved when there is none. */
    static String keyText(Context context) {
        return new EsphomeKeyStore(new PrefsIdentityStore(prefs(context))).keyBase64();
    }

    static String key(Context context) {
        return "{\"key\":" + ApiJson.quote(keyText(context)) + "}";
    }

    /** Saves the new key first, then disconnects every client. The new key is not returned. */
    static String regenerateKey(Context context) {
        byte[] fresh = new EsphomeKeyStore(new PrefsIdentityStore(prefs(context))).regenerate();
        Arrays.fill(fresh, (byte) 0);
        EsphomeHost host = EsphomeHost.active();
        if (host != null) {
            host.disconnectClients();
        }
        Log.i(TAG, "ESPHome key regenerated");
        return "{\"success\":true,\"message\":\"Key regenerated\"}";
    }

    private static Boolean parse(String value) {
        if ("true".equalsIgnoreCase(value)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(value)) {
            return Boolean.FALSE;
        }
        return null;
    }
}
