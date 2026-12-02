package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class BootStatusTextTest {
    @Test public void failureKeepsTheReasonOfTheLastAttempt() {
        assertEquals("Failed after 3 attempts (last: port not found)",
                BootStatusText.failedAfter(3, "Failed - port not found"));
    }

    @Test public void failureWithoutAStoredStatusHasNoReason() {
        assertEquals("Failed after 3 attempts", BootStatusText.failedAfter(3, null));
    }

    @Test public void failureIgnoresAStatusThatIsNotAFailure() {
        assertEquals("Failed after 3 attempts", BootStatusText.failedAfter(3, "Switching to port 5555..."));
        assertEquals("Failed after 3 attempts", BootStatusText.failedAfter(3, "Success - ADB at 127.0.0.1:5555"));
    }

    @Test public void failureIgnoresAnEmptyReason() {
        assertEquals("Failed after 3 attempts", BootStatusText.failedAfter(3, "Failed - "));
        assertEquals("Failed after 3 attempts", BootStatusText.failedAfter(3, "Failed - \u0020"));
    }

    @Test public void failureUsesTheGivenNumberOfAttempts() {
        assertEquals("Failed after 5 attempts (last: could not switch port)",
                BootStatusText.failedAfter(5, "Failed - could not switch port"));
    }

    @Test public void anAnsweringPortIsASuccessThatKeepsTheReason() {
        assertEquals("Success - port 5555 is available (attempt reported: target port not reachable)",
                BootStatusText.targetPortAvailable(5555, "Failed - target port not reachable"));
    }

    @Test public void anAnsweringPortWithoutAReasonSaysOnlyThat() {
        assertEquals("Success - port 5555 is available", BootStatusText.targetPortAvailable(5555, null));
        assertEquals("Success - port 5555 is available",
                BootStatusText.targetPortAvailable(5555, "Discovering ADB port..."));
    }

    @Test public void anAnsweringPortUsesTheGivenPort() {
        assertEquals("Success - port 6000 is available", BootStatusText.targetPortAvailable(6000, null));
    }

    @Test public void aRecoveredMessageIsNotReadAsAFailure() {
        String recovered = BootStatusText.targetPortAvailable(5555, "Failed - port not found");
        assertEquals("Failed after 3 attempts", BootStatusText.failedAfter(3, recovered));
    }
}
