package com.tpn.adbautoenable;

/**
 * Lets only one port configuration run at a time: the boot flow in AdbConfigService or a manual
 * switch from the web page or from Home Assistant. A holder older than STALE_MS is treated as
 * dead so a thread that never reached finish() cannot block switching until the process
 * restarts. Pure Java: the caller passes SystemClock.elapsedRealtime().
 */
final class PortConfigGuard {
    static final long STALE_MS = 10 * 60 * 1000L;

    /** Shared by the service and the web server, which run in the same process. */
    static final PortConfigGuard SHARED = new PortConfigGuard();

    private boolean held;
    private long heldAtMs;

    synchronized boolean tryStart(long nowMs) {
        boolean heldAndFresh = held && nowMs >= heldAtMs && nowMs - heldAtMs <= STALE_MS;
        if (heldAndFresh) return false;
        held = true;
        heldAtMs = nowMs;
        return true;
    }

    /** True while a configuration holds the guard and is not stale. Takes nothing. */
    synchronized boolean isHeld(long nowMs) {
        return held && nowMs >= heldAtMs && nowMs - heldAtMs <= STALE_MS;
    }

    synchronized void finish() {
        held = false;
    }
}
