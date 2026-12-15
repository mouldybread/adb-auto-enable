package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PressLimiterTest {
    @Test public void theFirstPressAlwaysGoesThrough() {
        assertTrue(new PressLimiter(30000L, () -> 0L).tryPress());
    }

    @Test public void aPressTooSoonAfterTheLastIsRefusedAndDoesNotRestartTheWait() {
        long[] now = {1000L};
        PressLimiter limiter = new PressLimiter(30000L, () -> now[0]);
        assertTrue(limiter.tryPress());
        now[0] = 1000L + 29999L;
        assertFalse(limiter.tryPress());
        now[0] = 1000L + 30000L;
        assertTrue(limiter.tryPress());
    }

    @Test public void anIntervalOfZeroLetsEveryPressThrough() {
        PressLimiter limiter = new PressLimiter(0L, () -> 5L);
        assertTrue(limiter.tryPress());
        assertTrue(limiter.tryPress());
    }
}
