package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SecureSettingsPolicyTest {
    @Test public void aGrantedPermissionWritesTheSettings() {
        assertEquals(SecureSettingsPolicy.Action.WRITE_SETTINGS, SecureSettingsPolicy.decide(true, false));
        assertEquals(SecureSettingsPolicy.Action.WRITE_SETTINGS, SecureSettingsPolicy.decide(true, true));
    }

    @Test public void noPermissionButWirelessDebuggingOnCarriesOn() {
        assertEquals(SecureSettingsPolicy.Action.CONTINUE_WITHOUT_WRITE,
                SecureSettingsPolicy.decide(false, true));
    }

    @Test public void noPermissionAndWirelessDebuggingOffStops() {
        assertEquals(SecureSettingsPolicy.Action.STOP, SecureSettingsPolicy.decide(false, false));
    }

    @Test public void onlyStoppingMeansRetriesCannotHelp() {
        assertTrue(SecureSettingsPolicy.retriesCanHelp(SecureSettingsPolicy.Action.WRITE_SETTINGS));
        assertTrue(SecureSettingsPolicy.retriesCanHelp(SecureSettingsPolicy.Action.CONTINUE_WITHOUT_WRITE));
        assertFalse(SecureSettingsPolicy.retriesCanHelp(SecureSettingsPolicy.Action.STOP));
    }

    @Test public void theStopStatusIsAFailureWithAReason() {
        assertEquals("Failed after 3 attempts (last: Secure Settings permission unavailable and wireless debugging is off)",
                BootStatusText.failedAfter(3, SecureSettingsPolicy.STOP_STATUS));
    }
}
