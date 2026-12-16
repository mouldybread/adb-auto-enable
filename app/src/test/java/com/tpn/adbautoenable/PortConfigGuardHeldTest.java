package com.tpn.adbautoenable;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PortConfigGuardHeldTest {
    @Test public void notHeldAtFirst() {
        assertFalse(new PortConfigGuard().isHeld(1000));
    }

    @Test public void heldAfterAStartAndAskingTakesNothing() {
        PortConfigGuard guard = new PortConfigGuard();
        assertTrue(guard.tryStart(1000));
        assertTrue(guard.isHeld(1000));
        assertTrue(guard.isHeld(2000));
        assertFalse(guard.tryStart(2000));
    }

    @Test public void notHeldAfterFinish() {
        PortConfigGuard guard = new PortConfigGuard();
        guard.tryStart(1000);
        guard.finish();
        assertFalse(guard.isHeld(1000));
        assertTrue(guard.tryStart(1000));
    }

    @Test public void aStaleHolderIsNotHeld() {
        PortConfigGuard guard = new PortConfigGuard();
        guard.tryStart(1000);
        assertTrue(guard.isHeld(1000 + PortConfigGuard.STALE_MS));
        assertFalse(guard.isHeld(1000 + PortConfigGuard.STALE_MS + 1));
    }

    @Test public void aClockThatWentBackIsNotHeld() {
        PortConfigGuard guard = new PortConfigGuard();
        guard.tryStart(5000);
        assertFalse(guard.isHeld(4000));
    }
}
