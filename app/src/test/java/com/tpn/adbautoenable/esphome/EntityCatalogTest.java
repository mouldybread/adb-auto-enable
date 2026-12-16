package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.tpn.adbautoenable.esphome.protocol.EntityMessages;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

public class EntityCatalogTest {
    @Test public void fnv1MatchesTheKnownVectors() {
        assertEquals(0x811C9DC5, EntityKeys.fnv1(""));
        assertEquals(0x050C5D7E, EntityKeys.fnv1("a"));
        assertEquals(0x31F0B262, EntityKeys.fnv1("foobar"));
    }

    @Test public void theKeysDoNotChange() {
        assertEquals(0x64390a3c, EntityCatalog.byObjectId(EntityCatalog.WIRELESS_DEBUGGING).key);
        assertEquals(0x12703f1a, EntityCatalog.byObjectId(EntityCatalog.PAIRED).key);
        assertEquals(0x39112b12, EntityCatalog.byObjectId(EntityCatalog.RUN_SETUP).key);
    }

    @Test public void thereAreSixteenEntitiesWithDifferentKeysAndIds() {
        assertEquals(16, EntityCatalog.all().size());
        Set<Integer> keys = new HashSet<>();
        Set<String> ids = new HashSet<>();
        for (Entity entity : EntityCatalog.all()) {
            assertNotEquals(0, entity.key);
            assertTrue("duplicate key for " + entity.objectId, keys.add(entity.key));
            assertTrue("duplicate id " + entity.objectId, ids.add(entity.objectId));
        }
    }

    @Test public void theKindsAreAsInTheDesignNote() {
        int binary = 0;
        int sensors = 0;
        int text = 0;
        int buttons = 0;
        for (Entity entity : EntityCatalog.all()) {
            switch (entity.kind) {
                case BINARY_SENSOR:
                    binary++;
                    break;
                case SENSOR:
                    sensors++;
                    break;
                case TEXT_SENSOR:
                    text++;
                    break;
                default:
                    buttons++;
            }
        }
        assertEquals(5, binary);
        assertEquals(3, sensors);
        assertEquals(7, text);
        assertEquals(1, buttons);
        assertEquals(Entity.Kind.BUTTON, EntityCatalog.all().get(15).kind);
        assertEquals(EntityCatalog.RUN_SETUP, EntityCatalog.all().get(15).objectId);
    }

    @Test public void everyEntityCanBeListedAndGivesAMissingState() throws Exception {
        for (Entity entity : EntityCatalog.all()) {
            assertNotNull(entity.listMessage().encode());
            if (entity.kind == Entity.Kind.BUTTON) {
                assertNull(entity.stateMessage(StateValue.MISSING));
            } else {
                assertNotNull(entity.stateMessage(StateValue.MISSING).encode());
            }
        }
    }

    @Test public void aValueOfTheWrongKindIsSentAsMissing() throws Exception {
        Entity sensor = EntityCatalog.byObjectId(EntityCatalog.BOOT_RUNS);
        byte[] wrong = sensor.stateMessage(StateValue.flag(true)).encode();
        byte[] missing = sensor.stateMessage(StateValue.MISSING).encode();
        assertEquals(java.util.Arrays.toString(missing), java.util.Arrays.toString(wrong));
    }

    @Test public void lookUpByKeyAndByObjectId() {
        Entity uptime = EntityCatalog.byObjectId(EntityCatalog.UPTIME);
        assertEquals(uptime, EntityCatalog.byKey(uptime.key));
        assertEquals("s", uptime.unit);
        assertEquals("duration", uptime.deviceClass);
        assertEquals(EntityMessages.STATE_CLASS_TOTAL_INCREASING, uptime.stateClass);
        assertNull(EntityCatalog.byKey(12345));
        assertNull(EntityCatalog.byObjectId("nothing"));
    }

    @Test public void theTextStateValuesAreNeverEmpty() {
        assertTrue(StateValue.text("").isMissing());
        assertTrue(StateValue.text(null).isMissing());
        assertTrue(StateValue.text("x").isText());
    }
}
