package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class EsphomeMdnsRecordTest {
    private static final EsphomeIdentity IDENTITY =
            new EsphomeIdentity("adb-auto-enable-a1b2c3", "02:AB:00:00:00:0F");

    private static List<String> keys(Map<String, String> records) {
        return new ArrayList<>(records.keySet());
    }

    @Test public void theServiceTypeIsTheEsphomeOne() {
        assertEquals("_esphomelib._tcp", EsphomeMdnsRecord.SERVICE_TYPE);
    }

    @Test public void theRecordsAreTheOnesHomeAssistantReadsInTheOrderEsphomeWritesThem() {
        Map<String, String> records =
                EsphomeMdnsRecord.txt(IDENTITY, "ADB Auto Enable", "wifi", true);
        assertEquals(Arrays.asList("friendly_name", "version", "mac", "network", "api_encryption"),
                keys(records));
        assertEquals("ADB Auto Enable", records.get("friendly_name"));
        assertEquals(EsphomeServer.ESPHOME_VERSION, records.get("version"));
        assertEquals("wifi", records.get("network"));
        assertEquals("Noise_NNpsk0_25519_ChaChaPoly_SHA256", records.get("api_encryption"));
    }

    @Test public void theMacIsLowerCaseWithoutColonsAndIsTheOneOfTheServerHello() {
        Map<String, String> records = EsphomeMdnsRecord.txt(IDENTITY, "x", "wifi", true);
        assertEquals("02ab0000000f", records.get("mac"));
        assertEquals(12, records.get("mac").length());
        assertEquals("02ab0000000f", EsphomeMdnsRecord.macHex(IDENTITY.mac));
    }

    @Test public void theNetworkIsWifiOrEthernetAndNothingElse() {
        assertEquals("ethernet",
                EsphomeMdnsRecord.txt(IDENTITY, "x", "ethernet", true).get("network"));
        for (String bad : new String[] {null, "", "thread", "WIFI", "cellular"}) {
            try {
                EsphomeMdnsRecord.txt(IDENTITY, "x", bad, true);
                fail("accepted " + bad);
            } catch (IllegalArgumentException expected) {
                // refused
            }
        }
    }

    @Test public void anEmptyOrMissingFriendlyNameIsLeftOutAsEsphomeDoes() {
        assertFalse(EsphomeMdnsRecord.txt(IDENTITY, "", "wifi", true).containsKey("friendly_name"));
        assertFalse(EsphomeMdnsRecord.txt(IDENTITY, null, "wifi", true).containsKey("friendly_name"));
    }

    @Test public void withoutEncryptionNoEncryptionRecordIsPublished() {
        assertFalse(EsphomeMdnsRecord.txt(IDENTITY, "x", "wifi", false).containsKey("api_encryption"));
    }

    @Test public void nothingThatDescribesAnEspBuildIsPublished() {
        Map<String, String> records = EsphomeMdnsRecord.txt(IDENTITY, "x", "ethernet", true);
        for (String key : new String[] {"platform", "board", "config_hash", "ota_signed",
                "project_name", "project_version", "package_import_url", "api_provisioning",
                "api_encryption_supported"}) {
            assertFalse(key, records.containsKey(key));
        }
    }

    @Test public void anEntryOverTheLimitIsRefused() {
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            longName.append('a');
        }
        try {
            EsphomeMdnsRecord.txt(IDENTITY, longName.toString(), "wifi", true);
            fail("accepted a name of 300 bytes");
        } catch (IllegalArgumentException expected) {
            // refused
        }
    }

    @Test public void theLimitIsCountedInBytesNotCharacters() {
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            name.append('\u00e9');
        }
        // 100 characters, 200 bytes, plus "friendly_name=": under the limit
        assertTrue(EsphomeMdnsRecord.txt(IDENTITY, name.toString(), "wifi", true)
                .containsKey("friendly_name"));
        name.append(name);
        // 200 characters, 400 bytes: over the limit
        try {
            EsphomeMdnsRecord.txt(IDENTITY, name.toString(), "wifi", true);
            fail("accepted 400 bytes");
        } catch (IllegalArgumentException expected) {
            // refused
        }
    }
}
