package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SecureSettingsGrantTest {
    @Test public void anUnpairedDeviceIsReportedBeforeAnythingElse() {
        assertEquals(SecureSettingsGrant.Outcome.NOT_PAIRED, SecureSettingsGrant.outcomeOf(false, false, false));
        assertEquals(SecureSettingsGrant.Outcome.NOT_PAIRED, SecureSettingsGrant.outcomeOf(false, true, true));
    }

    @Test public void aMissingPortIsReportedBeforeTheGrant() {
        assertEquals(SecureSettingsGrant.Outcome.NO_PORT, SecureSettingsGrant.outcomeOf(true, false, false));
    }

    @Test public void aPortThatWasFoundDecidesOnTheGrant() {
        assertEquals(SecureSettingsGrant.Outcome.GRANTED, SecureSettingsGrant.outcomeOf(true, true, true));
        assertEquals(SecureSettingsGrant.Outcome.REFUSED, SecureSettingsGrant.outcomeOf(true, true, false));
    }

    @Test public void onlyAGrantedPermissionIsASuccess() {
        assertTrue(SecureSettingsGrant.succeeded(SecureSettingsGrant.Outcome.GRANTED));
        assertFalse(SecureSettingsGrant.succeeded(SecureSettingsGrant.Outcome.REFUSED));
        assertFalse(SecureSettingsGrant.succeeded(SecureSettingsGrant.Outcome.NOT_PAIRED));
        assertFalse(SecureSettingsGrant.succeeded(SecureSettingsGrant.Outcome.NO_PORT));
    }

    @Test public void everyOutcomeHasItsOwnMessage() {
        SecureSettingsGrant.Outcome[] all = SecureSettingsGrant.Outcome.values();
        for (int i = 0; i < all.length; i++) {
            assertNotEquals("Unknown result.", SecureSettingsGrant.message(all[i]));
            for (int j = i + 1; j < all.length; j++) {
                assertNotEquals(SecureSettingsGrant.message(all[i]), SecureSettingsGrant.message(all[j]));
            }
        }
    }
}
