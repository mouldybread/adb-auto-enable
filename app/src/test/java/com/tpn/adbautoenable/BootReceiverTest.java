package com.tpn.adbautoenable;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BootReceiverTest {
    @Test
    public void bootBroadcastsRunBootConfiguration() {
        assertTrue(BootReceiver.isBoot("android.intent.action.BOOT_COMPLETED"));
        assertTrue(BootReceiver.isBoot("android.intent.action.LOCKED_BOOT_COMPLETED"));
    }

    @Test
    public void updateAndOtherBroadcastsDoNot() {
        assertFalse(BootReceiver.isBoot("android.intent.action.MY_PACKAGE_REPLACED"));
        assertFalse(BootReceiver.isBoot(null));
    }
}
