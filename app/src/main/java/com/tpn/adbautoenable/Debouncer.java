package com.tpn.adbautoenable;

/**
 * Collapses a burst of triggers into one run. The run is due a quiet window after the last
 * trigger, but never later than a maximum wait after the first one, so a source that keeps
 * firing (for example a VPN that flaps) cannot postpone it forever. The clock is passed in, so
 * it can be unit tested. Pure Java.
 */
final class Debouncer {
    private final long windowMillis;
    private final long maxWaitMillis;
    private boolean pending;
    private long firstTrigger;
    private long lastTrigger;

    Debouncer(long windowMillis, long maxWaitMillis) {
        this.windowMillis = Math.max(0, windowMillis);
        this.maxWaitMillis = Math.max(this.windowMillis, maxWaitMillis);
    }

    synchronized void trigger(long now) {
        if (!pending) {
            pending = true;
            firstTrigger = now;
        }
        lastTrigger = now;
    }

    /** Milliseconds until the pending run is due, 0 if it is due now, -1 if nothing is pending. */
    synchronized long millisUntilDue(long now) {
        if (!pending) {
            return -1;
        }
        long due = Math.min(lastTrigger + windowMillis, firstTrigger + maxWaitMillis);
        return Math.max(0, due - now);
    }

    /** True once, when a pending run is due. Clears the pending state. */
    synchronized boolean takeIfDue(long now) {
        if (!pending || millisUntilDue(now) > 0) {
            return false;
        }
        pending = false;
        return true;
    }

    synchronized void clear() {
        pending = false;
    }
}
