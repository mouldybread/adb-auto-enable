package com.tpn.adbautoenable;

/**
 * Retry schedule for a reconcile. adbd may not have bound its listener when a network event
 * arrives, so a failed step is retried a few times with growing delays and then abandoned until
 * the next trigger. Pure Java.
 *
 * The defaults come from the CP0 device test: the TLS server was up within 0.5s of a setting
 * write and the IP within about 5s of Wi-Fi returning.
 */
final class ReconcileBackoff {
    /** Delay after the first, second and third failed step. A fourth failure stops the run. */
    static final long[] DEFAULT_MILLIS = {1500, 5000, 15000};

    private ReconcileBackoff() {}

    /**
     * The delay to wait after the given number of failed steps (1 for the first), or -1 when the
     * schedule is used up and the run should stop.
     */
    static long delayAfterFailures(int failures, long[] schedule) {
        if (schedule == null || failures < 1 || failures > schedule.length) {
            return -1;
        }
        return schedule[failures - 1];
    }
}
