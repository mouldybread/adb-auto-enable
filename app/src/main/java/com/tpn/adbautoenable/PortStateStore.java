package com.tpn.adbautoenable;

import android.content.SharedPreferences;
import android.os.SystemClock;

/**
 * Reads and writes the {@link PortState} in prefs, stamped with elapsedRealtime, together with
 * the last known port: the mDNS port once it is found, the target port once the switch to it is
 * verified.
 */
final class PortStateStore {
    static final String KEY_STATE = "port_state";
    static final String KEY_STATE_AT = "port_state_at";
    static final String KEY_KNOWN_PORT = "known_port";
    private static final String KEY_LEGACY_LAST_PORT = "last_port";

    private PortStateStore() {}

    /** Sets the state and keeps the known port as it was. */
    static void set(SharedPreferences prefs, PortState state) {
        prefs.edit()
                .putString(KEY_STATE, state.wire)
                .putLong(KEY_STATE_AT, SystemClock.elapsedRealtime())
                .apply();
    }

    /** Sets the state and the known port together. */
    static void set(SharedPreferences prefs, PortState state, int knownPort) {
        prefs.edit()
                .putString(KEY_STATE, state.wire)
                .putLong(KEY_STATE_AT, SystemClock.elapsedRealtime())
                .putInt(KEY_KNOWN_PORT, knownPort)
                .apply();
    }

    /** The state to report: a stale or foreign DISCOVERING comes back as UNKNOWN. */
    static PortState get(SharedPreferences prefs) {
        return PortState.effective(
                PortState.parse(prefs.getString(KEY_STATE, null)),
                prefs.getLong(KEY_STATE_AT, 0),
                SystemClock.elapsedRealtime());
    }

    /**
     * The last known port, or -1. Falls back to last_port for an install that has not run the
     * boot flow since the upgrade.
     */
    static int knownPort(SharedPreferences prefs) {
        int known = prefs.getInt(KEY_KNOWN_PORT, -1);
        if (known > 0) return known;
        int legacy = prefs.getInt(KEY_LEGACY_LAST_PORT, -1);
        return legacy > 0 ? legacy : -1;
    }
}
