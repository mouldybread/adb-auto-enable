package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.tpn.adbautoenable.esphome.protocol.Messages;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import org.junit.Test;

public class EsphomeIdentityTest {
    private static final class MapStore implements EsphomeIdentity.Store {
        final Map<String, String> values = new HashMap<>();
        int writes;
        boolean failWrites;

        @Override public String getString(String key) {
            return values.get(key);
        }

        @Override public boolean putString(String key, String value) {
            if (failWrites) {
                return false;
            }
            writes++;
            values.put(key, value);
            return true;
        }
    }

    @Test public void createsAndSavesBothValues() {
        MapStore store = new MapStore();
        EsphomeIdentity identity = EsphomeIdentity.loadOrCreate(store, new Random(1));
        assertTrue(identity.name.matches("adb-auto-enable-[0-9a-f]{6}"));
        assertTrue(identity.mac.matches("[0-9A-F]{2}(:[0-9A-F]{2}){5}"));
        assertEquals(identity.name, store.values.get(EsphomeIdentity.KEY_NAME));
        assertEquals(identity.mac, store.values.get(EsphomeIdentity.KEY_MAC));
        assertEquals(2, store.writes);
    }

    @Test public void theMacIsLocallyAdministeredAndUnicast() {
        for (long seed = 0; seed < 50; seed++) {
            EsphomeIdentity identity = EsphomeIdentity.loadOrCreate(new MapStore(), new Random(seed));
            int first = Integer.parseInt(identity.mac.substring(0, 2), 16);
            assertEquals(0x02, first & 0x03);
        }
    }

    @Test public void keepsWhatIsStored() {
        MapStore store = new MapStore();
        EsphomeIdentity first = EsphomeIdentity.loadOrCreate(store, new Random(1));
        EsphomeIdentity second = EsphomeIdentity.loadOrCreate(store, new Random(2));
        assertEquals(first.name, second.name);
        assertEquals(first.mac, second.mac);
        assertEquals(2, store.writes);
    }

    @Test public void makesAnInvalidNameAgainAndKeepsTheMac() {
        MapStore store = new MapStore();
        store.values.put(EsphomeIdentity.KEY_NAME, "not-a-name");
        store.values.put(EsphomeIdentity.KEY_MAC, "02:00:00:AB:CD:EF");
        EsphomeIdentity identity = EsphomeIdentity.loadOrCreate(store, new Random(3));
        assertTrue(identity.name.matches("adb-auto-enable-[0-9a-f]{6}"));
        assertEquals("02:00:00:AB:CD:EF", identity.mac);
        assertEquals(1, store.writes);
    }

    @Test public void makesAnInvalidMacAgainAndKeepsTheName() {
        MapStore store = new MapStore();
        store.values.put(EsphomeIdentity.KEY_NAME, "adb-auto-enable-a1b2c3");
        store.values.put(EsphomeIdentity.KEY_MAC, "aa:bb:cc:dd:ee:ff");
        EsphomeIdentity identity = EsphomeIdentity.loadOrCreate(store, new Random(4));
        assertEquals("adb-auto-enable-a1b2c3", identity.name);
        assertNotEquals("aa:bb:cc:dd:ee:ff", identity.mac);
        assertTrue(identity.mac.matches("[0-9A-F]{2}(:[0-9A-F]{2}){5}"));
        assertEquals(1, store.writes);
    }

    @Test public void differentRandomsGiveDifferentIdentities() {
        EsphomeIdentity a = EsphomeIdentity.loadOrCreate(new MapStore(), new Random(1));
        EsphomeIdentity b = EsphomeIdentity.loadOrCreate(new MapStore(), new Random(2));
        assertNotEquals(a.mac, b.mac);
    }

    @Test public void aValueThatCannotBeSavedIsAnError() {
        MapStore store = new MapStore();
        store.failWrites = true;
        try {
            EsphomeIdentity.loadOrCreate(store, new Random(1));
            fail("expected an IllegalStateException");
        } catch (IllegalStateException expected) {
            // expected
        }
    }

    @Test public void theValuesFitTheDeviceInfoMessage() throws Exception {
        EsphomeIdentity identity = EsphomeIdentity.loadOrCreate(new MapStore(), new Random(5));
        assertTrue(identity.name.length() <= Messages.MAX_NAME);
        Messages.DeviceInfoResponse.builder().name(identity.name).macAddress(identity.mac)
                .build().encode();
    }
}
