package com.tpn.adbautoenable.esphome;

import android.content.SharedPreferences;

/**
 * The on/off switch of the Home Assistant (ESPHome) feature, kept in the same device-protected
 * preferences as the other settings. It is off by default. Nothing reads it yet in CP0: no port
 * is opened and no thread is started.
 */
public final class EsphomeSettings {
    public static final String KEY_ENABLED = "esphome_enabled";

    /** The port the ESPHome server prefers. */
    public static final int PREFERRED_PORT = 6053;
    /** How many ports a start may try, counting the preferred one. */
    public static final int PORT_COUNT = 20;
    /** The last port a start may try (6072). */
    public static final int LAST_PORT = PREFERRED_PORT + PORT_COUNT - 1;

    private EsphomeSettings() {}

    /** False when the value is missing, or stored as anything but a boolean. */
    public static boolean isEnabled(SharedPreferences prefs) {
        try {
            return prefs.getBoolean(KEY_ENABLED, false);
        } catch (ClassCastException e) {
            return false;
        }
    }

    public static void setEnabled(SharedPreferences prefs, boolean enabled) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
    }
}
