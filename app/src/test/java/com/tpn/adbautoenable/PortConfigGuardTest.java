package com.tpn.adbautoenable;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PortConfigGuardTest {
    @Test public void firstStartIsAllowed() {
        assertTrue(new PortConfigGuard().tryStart(1_000));
    }

    @Test public void secondStartIsRefusedWhileTheFirstIsRunning() {
        PortConfigGuard guard = new PortConfigGuard();
        assertTrue(guard.tryStart(1_000));
        assertFalse(guard.tryStart(2_000));
    }

    @Test public void startIsAllowedAgainAfterFinish() {
        PortConfigGuard guard = new PortConfigGuard();
        assertTrue(guard.tryStart(1_000));
        guard.finish();
        assertTrue(guard.tryStart(2_000));
    }

    @Test public void finishWithoutAStartIsHarmless() {
        PortConfigGuard guard = new PortConfigGuard();
        guard.finish();
        assertTrue(guard.tryStart(1_000));
    }

    @Test public void aHolderExactlyAtTheLimitStillBlocks() {
        PortConfigGuard guard = new PortConfigGuard();
        assertTrue(guard.tryStart(1_000));
        assertFalse(guard.tryStart(1_000 + PortConfigGuard.STALE_MS));
    }

    @Test public void aHolderPastTheLimitIsTreatedAsDead() {
        PortConfigGuard guard = new PortConfigGuard();
        assertTrue(guard.tryStart(1_000));
        assertTrue(guard.tryStart(1_000 + PortConfigGuard.STALE_MS + 1));
    }

    @Test public void aHolderStampedInTheFutureIsTreatedAsDead() {
        PortConfigGuard guard = new PortConfigGuard();
        assertTrue(guard.tryStart(500_000));
        assertTrue(guard.tryStart(1_000));
    }
}
