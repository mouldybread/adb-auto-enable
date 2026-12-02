package com.tpn.adbautoenable;

/**
 * Where the boot configuration is, as shown on the web page. Stored in prefs as a string.
 * Pure Java: no Android classes.
 */
enum PortState {
    UNKNOWN("unknown"),
    DISCOVERING("discovering"),
    DISCOVERED("discovered"),
    SWITCHED("switched"),
    FAILED("failed");

    /** A run still "discovering" after this long is assumed to have been killed. */
    static final long DISCOVERING_STALE_MS = 120_000;

    final String wire;

    PortState(String wire) { this.wire = wire; }

    static PortState parse(String value) {
        for (PortState state : values()) if (state.wire.equals(value)) return state;
        return UNKNOWN;
    }

    /**
     * The state to report. Times are SystemClock.elapsedRealtime() values, so a wall-clock jump at
     * boot cannot make a fresh run look stale. A value stamped by a previous boot is larger than
     * now, and a missing stamp is 0; both mean the DISCOVERING state cannot be trusted.
     */
    static PortState effective(PortState stored, long storedAtMs, long nowMs) {
        if (stored == DISCOVERING
                && (storedAtMs <= 0 || nowMs < storedAtMs || nowMs - storedAtMs > DISCOVERING_STALE_MS)) {
            return UNKNOWN;
        }
        return stored;
    }
}
