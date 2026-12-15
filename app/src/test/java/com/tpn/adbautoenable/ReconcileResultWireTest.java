package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ReconcileResultWireTest {
    @Test public void finishedRunsAreReportedInLowerCase() {
        assertEquals("healthy", ReconcileResult.wire(ReconcileRun.Outcome.HEALTHY));
        assertEquals("recovered", ReconcileResult.wire(ReconcileRun.Outcome.RECOVERED));
        assertEquals("refused", ReconcileResult.wire(ReconcileRun.Outcome.REFUSED));
        assertEquals("exhausted", ReconcileResult.wire(ReconcileRun.Outcome.EXHAUSTED));
    }

    @Test public void aRunReplacedByANewerTriggerIsNotReported() {
        assertNull(ReconcileResult.wire(ReconcileRun.Outcome.CANCELLED));
    }
}