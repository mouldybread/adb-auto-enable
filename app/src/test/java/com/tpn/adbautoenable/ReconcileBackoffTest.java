package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ReconcileBackoffTest {
    @Test public void theDefaultScheduleGrowsAndThenStops() {
        assertEquals(1500, ReconcileBackoff.delayAfterFailures(1, ReconcileBackoff.DEFAULT_MILLIS));
        assertEquals(5000, ReconcileBackoff.delayAfterFailures(2, ReconcileBackoff.DEFAULT_MILLIS));
        assertEquals(15000, ReconcileBackoff.delayAfterFailures(3, ReconcileBackoff.DEFAULT_MILLIS));
        assertEquals(-1, ReconcileBackoff.delayAfterFailures(4, ReconcileBackoff.DEFAULT_MILLIS));
    }

    @Test public void zeroOrNegativeFailuresGiveNoDelay() {
        assertEquals(-1, ReconcileBackoff.delayAfterFailures(0, ReconcileBackoff.DEFAULT_MILLIS));
        assertEquals(-1, ReconcileBackoff.delayAfterFailures(-1, ReconcileBackoff.DEFAULT_MILLIS));
    }

    @Test public void anEmptyOrMissingScheduleStopsAtOnce() {
        assertEquals(-1, ReconcileBackoff.delayAfterFailures(1, new long[0]));
        assertEquals(-1, ReconcileBackoff.delayAfterFailures(1, null));
    }
}
