package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ReconcilePolicyTest {
    @Test public void aHealthyDeviceNeedsNothing() {
        assertEquals(ReconcilePolicy.Action.NONE, ReconcilePolicy.decide(true, true, false));
    }

    @Test public void aMovedPortIsRediscovered() {
        assertEquals(ReconcilePolicy.Action.REDISCOVER_PORT, ReconcilePolicy.decide(true, false, false));
    }

    @Test public void aSettingThatIsOffIsWrittenOnce() {
        assertEquals(ReconcilePolicy.Action.REASSERT_SETTING, ReconcilePolicy.decide(false, false, false));
    }

    @Test public void aSettingThatIsOffAgainAfterTheWriteStopsTheRun() {
        assertEquals(ReconcilePolicy.Action.STOP_REFUSED, ReconcilePolicy.decide(false, false, true));
    }

    @Test public void thePortIsIgnoredWhileTheSettingIsOff() {
        assertEquals(ReconcilePolicy.Action.REASSERT_SETTING, ReconcilePolicy.decide(false, true, false));
    }

    @Test public void aRunThatFixedTheSettingEndsWhenThePortAnswers() {
        assertEquals(ReconcilePolicy.Action.NONE, ReconcilePolicy.decide(true, true, true));
    }
}
