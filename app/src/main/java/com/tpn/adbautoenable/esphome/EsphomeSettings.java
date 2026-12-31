package com.tpn.adbautoenable.esphome;

import android.content.SharedPreferences;

/**
 * The settings of the Home Assistant (ESPHome) feature, kept in the same device-protected
 * preferences as the other settings. Both are off by default: the feature itself, and the
 * controls (the entities that change something on the device).
 */
public final class EsphomeSettings {
    public static final String KEY_ENABLED = "esphome_enabled";
    public static final String KEY_CONTROLS_ENABLED = "esphome_controls_enabled";

    /** The port the ESPHome server prefers. */
    /** Preferred port. 6053 is left to Glasshouse; DisplayLauncher uses 6054, Stream Viewer 6055. */
    public static final int PREFERRED_PORT = 6056;
    /** How many ports a start may try, counting the preferred one. */
    public static final int PORT_COUNT = 20;
    /** The last port a start may try (6075). */
    public static final int LAST_PORT = PREFERRED_PORT + PORT_COUNT - 1;

    private EsphomeSettings() {}

    /** False when the value is missing, or stored as anything but a boolean. */
    public static boolean isEnabled(SharedPreferences prefs) {
        return readFlag(prefs, KEY_ENABLED);
    }

    public static void setEnabled(SharedPreferences prefs, boolean enabled) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** False when the value is missing, or stored as anything but a boolean. */
    public static boolean isControlsEnabled(SharedPreferences prefs) {
        return readFlag(prefs, KEY_CONTROLS_ENABLED);
    }

    public static void setControlsEnabled(SharedPreferences prefs, boolean enabled) {
        prefs.edit().putBoolean(KEY_CONTROLS_ENABLED, enabled).apply();
    }

    private static boolean readFlag(SharedPreferences prefs, String key) {
        try {
            return prefs.getBoolean(key, false);
        } catch (ClassCastException e) {
            return false;
        }
    }
}
