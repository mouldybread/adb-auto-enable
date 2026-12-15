package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ReconcileResultTest {
    @Test public void aRecoveredRunPublishesADiscoveredPort() {
        assertEquals(PortState.DISCOVERED, ReconcileResult.portState(ReconcileRun.Outcome.RECOVERED));
        assertEquals("Success - wireless debugging restored on port 41659",
                ReconcileResult.status(ReconcileRun.Outcome.RECOVERED, 41659));
    }

    @Test public void aRecoveredRunWithoutAKnownPortStillReportsSuccess() {
        assertEquals("Success - wireless debugging restored",
                ReconcileResult.status(ReconcileRun.Outcome.RECOVERED, -1));
    }

    @Test public void aRefusedRunFailsAndMentionsTheNetworkPrompt() {
        assertEquals(PortState.FAILED, ReconcileResult.portState(ReconcileRun.Outcome.REFUSED));
        assertTrue(ReconcileResult.status(ReconcileRun.Outcome.REFUSED, -1).contains("approval"));
    }

    @Test public void anExhaustedRunFails() {
        assertEquals(PortState.FAILED, ReconcileResult.portState(ReconcileRun.Outcome.EXHAUSTED));
        assertEquals("Failed - wireless debugging port not found",
                ReconcileResult.status(ReconcileRun.Outcome.EXHAUSTED, 41659));
    }

    @Test public void healthyAndCancelledRunsChangeNothing() {
        assertNull(ReconcileResult.portState(ReconcileRun.Outcome.HEALTHY));
        assertNull(ReconcileResult.status(ReconcileRun.Outcome.HEALTHY, 41659));
        assertNull(ReconcileResult.portState(ReconcileRun.Outcome.CANCELLED));
        assertNull(ReconcileResult.status(ReconcileRun.Outcome.CANCELLED, 41659));
    }
}
