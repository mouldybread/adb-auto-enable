package com.tpn.adbautoenable;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TriggerGateTest {
    private static final long GRACE = 30000;
    private final TriggerGate gate = new TriggerGate(GRACE);

    @Test public void everythingIsAllowedAtFirst() {
        for (TriggerGate.Source source : TriggerGate.Source.values()) {
            assertTrue(source.name(), gate.allow(source, 0));
        }
    }

    @Test public void aSettingDropRightAfterOurOwnWriteIsIgnored() {
        gate.noteOwnWrite(1000);
        assertFalse(gate.allow(TriggerGate.Source.SETTING_OFF, 1000 + GRACE - 1));
    }

    @Test public void aSettingDropAfterTheGraceIsAllowed() {
        gate.noteOwnWrite(1000);
        assertTrue(gate.allow(TriggerGate.Source.SETTING_OFF, 1000 + GRACE));
    }

    @Test public void anOwnWriteDoesNotBlockNetworkOrPeriodicTriggers() {
        gate.noteOwnWrite(1000);
        assertTrue(gate.allow(TriggerGate.Source.NETWORK, 1001));
        assertTrue(gate.allow(TriggerGate.Source.PERIODIC, 1001));
    }

    @Test public void aRefusedWriteBlocksSettingAndPeriodicTriggers() {
        gate.noteRefused();
        assertFalse(gate.allow(TriggerGate.Source.SETTING_OFF, 1000000));
        assertFalse(gate.allow(TriggerGate.Source.PERIODIC, 1000000));
    }

    @Test public void aNetworkEventClearsARefusal() {
        gate.noteRefused();
        assertTrue(gate.allow(TriggerGate.Source.NETWORK, 1000000));
        assertTrue(gate.allow(TriggerGate.Source.SETTING_OFF, 1000001));
        assertTrue(gate.allow(TriggerGate.Source.PERIODIC, 1000001));
    }

    @Test public void aServiceStartClearsARefusal() {
        gate.noteRefused();
        assertTrue(gate.allow(TriggerGate.Source.SERVICE_START, 1000000));
        assertTrue(gate.allow(TriggerGate.Source.SETTING_OFF, 1000001));
        assertTrue(gate.allow(TriggerGate.Source.PERIODIC, 1000001));
    }

    @Test public void aRefusalNeverBlocksNetworkEventsOrServiceStarts() {
        gate.noteRefused();
        assertTrue(gate.allow(TriggerGate.Source.NETWORK, 5));
        gate.noteRefused();
        assertTrue(gate.allow(TriggerGate.Source.SERVICE_START, 6));
    }
}
