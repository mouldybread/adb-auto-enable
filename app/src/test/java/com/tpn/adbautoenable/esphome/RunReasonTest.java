package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

public class RunReasonTest {
    @Test public void theCodesAreDifferentAndRoundTrip() {
        Set<String> codes = new HashSet<>();
        for (RunReason reason : RunReason.values()) {
            assertTrue("duplicate code " + reason.code, codes.add(reason.code));
            assertEquals(reason, RunReason.fromCode(reason.code));
            assertFalse(reason.text.isEmpty());
        }
        assertEquals(10, RunReason.values().length);
    }

    @Test public void anUnknownCodeIsNull() {
        assertNull(RunReason.fromCode("nothing"));
        assertNull(RunReason.fromCode(null));
    }

    @Test public void onlyTheTwoSuccessReasonsAreOk() {
        assertTrue(RunReason.OK.ok);
        assertTrue(RunReason.OK_PORT_SWITCHING_OFF.ok);
        for (RunReason reason : RunReason.values()) {
            if (reason != RunReason.OK && reason != RunReason.OK_PORT_SWITCHING_OFF) {
                assertFalse(reason.code, reason.ok);
            }
        }
    }

    // These are the status lines AdbConfigService.configureAdb() writes when an attempt fails.
    @Test public void theFailureLinesMapToTheirReasons() {
        assertEquals(RunReason.NO_IP, RunReason.fromFailureStatus("Failed - no valid IP address"));
        assertEquals(RunReason.PORT_NOT_FOUND, RunReason.fromFailureStatus("Failed - port not found"));
        assertEquals(RunReason.SWITCH_FAILED, RunReason.fromFailureStatus("Failed - could not switch port"));
        assertEquals(RunReason.TARGET_PORT_NOT_REACHABLE,
                RunReason.fromFailureStatus("Failed - target port not reachable"));
        assertEquals(RunReason.WIRELESS_DEBUGGING_TURNED_OFF,
                RunReason.fromFailureStatus("Failed - Android turned wireless debugging off"));
        assertEquals(RunReason.INTERRUPTED, RunReason.fromFailureStatus("Failed - interrupted"));
    }

    @Test public void anythingElseIsAnErrorAndTheTextIsNotKept() {
        assertEquals(RunReason.ERROR, RunReason.fromFailureStatus(null));
        assertEquals(RunReason.ERROR, RunReason.fromFailureStatus(""));
        assertEquals(RunReason.ERROR, RunReason.fromFailureStatus("Failed - permission denied"));
        assertEquals(RunReason.ERROR,
                RunReason.fromFailureStatus("Failed - connect to 192.168.1.20:5555 failed"));
        assertEquals(RunReason.ERROR, RunReason.fromFailureStatus("Success - ADB at 192.168.1.20:5555"));
    }
}
