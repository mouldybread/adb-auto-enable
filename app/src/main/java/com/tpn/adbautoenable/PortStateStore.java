package com.tpn.adbautoenable;

import android.content.SharedPreferences;
import android.os.SystemClock;

/** Reads and writes the {@link PortState} in prefs, stamped with elapsedRealtime. */
final class PortStateStore {
    static final String KEY_STATE = "port_state";
    static final String KEY_STATE_AT = "port_state_at";

    private PortStateStore() {}

    static void set(SharedPreferences prefs, PortState state) {
        prefs.edit()
                .putString(KEY_STATE, state.wire)
                .putLong(KEY_STATE_AT, SystemClock.elapsedRealtime())
                .apply();
    }

    /** The state to report: a stale or foreign DISCOVERING comes back as UNKNOWN. */
    static PortState get(SharedPreferences prefs) {
        return PortState.effective(
                PortState.parse(prefs.getString(KEY_STATE, null)),
                prefs.getLong(KEY_STATE_AT, 0),
                SystemClock.elapsedRealtime());
    }
}
