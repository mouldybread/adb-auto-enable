package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The parts of the ESPHome web routes that need no Android classes: the answers and the checks. */
public class EsphomeWebApiTest {

    @Test public void theStatusAnswerHasEveryField() {
        assertEquals("{\"enabled\":true,\"controls\":false,\"running\":true,"
                        + "\"name\":\"adb-auto-enable-0a1b2c\",\"port\":6054,\"clients\":2}",
                EsphomeWebApi.statusJson(true, false, true, "adb-auto-enable-0a1b2c", 6054, 2));
    }

    @Test public void aMissingNameIsAnEmptyString() {
        assertTrue(EsphomeWebApi.statusJson(false, false, false, null, 6053, 0)
                .contains("\"name\":\"\""));
    }

    @Test public void theStatusAnswerNeverHasAKey() {
        String json = EsphomeWebApi.statusJson(true, true, true, "adb-auto-enable-0a1b2c", 6053, 1);
        assertFalse(json.contains("key"));
    }

    @Test public void aSettingMustBeTrueOrFalse() {
        assertNull(EsphomeWebApi.validateSettings("true", null));
        assertNull(EsphomeWebApi.validateSettings(null, "false"));
        assertNull(EsphomeWebApi.validateSettings("TRUE", "False"));
        assertNotNull(EsphomeWebApi.validateSettings("yes", null));
        assertNotNull(EsphomeWebApi.validateSettings(null, "1"));
        assertNotNull(EsphomeWebApi.validateSettings("", null));
        assertNotNull(EsphomeWebApi.validateSettings("true", "maybe"));
    }

    @Test public void atLeastOneSettingIsNeeded() {
        assertNotNull(EsphomeWebApi.validateSettings(null, null));
    }
}
