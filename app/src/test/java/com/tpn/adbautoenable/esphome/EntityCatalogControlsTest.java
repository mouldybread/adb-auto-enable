package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.tpn.adbautoenable.esphome.protocol.MessageIds;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.Test;

public class EntityCatalogControlsTest {
    @Test public void withControlsOffTheListIsTheSixteen() {
        assertEquals(16, EntityCatalog.all().size());
        assertSame(EntityCatalog.all(), EntityCatalog.listed(false));
    }

    @Test public void withControlsOnTheListIsTwentyOneAndTheControlsComeLast() {
        List<Entity> listed = EntityCatalog.listed(true);
        assertEquals(21, listed.size());
        assertEquals(EntityCatalog.all(), listed.subList(0, 16));
        assertEquals(EntityCatalog.controls(), listed.subList(16, 21));
    }

    @Test public void theControlsAreTheFiveOfTheDesignTable() {
        Set<String> ids = new HashSet<>();
        for (Entity entity : EntityCatalog.controls()) {
            ids.add(entity.objectId);
        }
        assertEquals(new HashSet<>(Arrays.asList("switch_port", "find_port",
                "request_permission", "port_switching", "target_port")), ids);
    }

    @Test public void onlyTheControlsAreControls() {
        for (Entity entity : EntityCatalog.all()) {
            assertFalse(entity.objectId, EntityCatalog.isControl(entity));
        }
        for (Entity entity : EntityCatalog.controls()) {
            assertTrue(entity.objectId, EntityCatalog.isControl(entity));
        }
        assertFalse(EntityCatalog.isControl(null));
    }

    @Test public void runSetupStaysOutsideTheControls() {
        Entity run = EntityCatalog.byObjectId(EntityCatalog.RUN_SETUP);
        assertNotNull(run);
        assertFalse(EntityCatalog.isControl(run));
        assertTrue(EntityCatalog.all().contains(run));
    }

    @Test public void everyEntityIsFoundByItsKeyAndItsObjectId() {
        for (Entity entity : EntityCatalog.listed(true)) {
            assertSame(entity, EntityCatalog.byKey(entity.key));
            assertSame(entity, EntityCatalog.byObjectId(entity.objectId));
        }
        assertNull(EntityCatalog.byObjectId("no_such_entity"));
    }

    @Test public void theSwitchAndTheNumberAreConfigAndDisabledByDefault() {
        for (String id : new String[] {EntityCatalog.PORT_SWITCHING, EntityCatalog.TARGET_PORT}) {
            Entity entity = EntityCatalog.byObjectId(id);
            assertTrue(id, entity.disabledByDefault);
            assertEquals(id, Entity.CATEGORY_CONFIG, entity.category);
        }
    }

    @Test public void theThreeButtonsAreNotDisabledByDefault() {
        for (String id : new String[] {EntityCatalog.SWITCH_PORT, EntityCatalog.FIND_PORT,
                EntityCatalog.REQUEST_PERMISSION}) {
            Entity entity = EntityCatalog.byObjectId(id);
            assertEquals(id, Entity.Kind.BUTTON, entity.kind);
            assertFalse(id, entity.disabledByDefault);
        }
    }

    @Test public void theTargetPortNumberRunsFromOneToSixtyFiveThousandFiveHundredThirtyFiveInSteps() {
        Entity entity = EntityCatalog.byObjectId(EntityCatalog.TARGET_PORT);
        assertEquals(Entity.Kind.NUMBER, entity.kind);
        assertEquals(1f, entity.min, 0f);
        assertEquals(65535f, entity.max, 0f);
        assertEquals(1f, entity.step, 0f);
    }

    @Test public void theListMessagesHaveTheRightIdsAndEncode() throws Exception {
        Entity sw = EntityCatalog.byObjectId(EntityCatalog.PORT_SWITCHING);
        Entity number = EntityCatalog.byObjectId(EntityCatalog.TARGET_PORT);
        assertEquals(MessageIds.LIST_ENTITIES_SWITCH_RESPONSE, sw.listMessage().id());
        assertEquals(MessageIds.LIST_ENTITIES_NUMBER_RESPONSE, number.listMessage().id());
        assertTrue(sw.listMessage().encode().length > 0);
        assertTrue(number.listMessage().encode().length > 0);
    }

    @Test public void theStateMessagesHaveTheRightIdsAndAWrongKindIsMissing() throws Exception {
        Entity sw = EntityCatalog.byObjectId(EntityCatalog.PORT_SWITCHING);
        Entity number = EntityCatalog.byObjectId(EntityCatalog.TARGET_PORT);
        assertEquals(MessageIds.SWITCH_STATE_RESPONSE, sw.stateMessage(StateValue.flag(true)).id());
        assertEquals(MessageIds.NUMBER_STATE_RESPONSE,
                number.stateMessage(StateValue.number(5555f)).id());
        assertFalse(java.util.Arrays.equals(sw.stateMessage(StateValue.flag(true)).encode(),
                sw.stateMessage(StateValue.MISSING).encode()));
        assertFalse(java.util.Arrays.equals(number.stateMessage(StateValue.number(5555f)).encode(),
                number.stateMessage(StateValue.MISSING).encode()));
    }

    @Test public void aButtonHasNoState() {
        Entity button = EntityCatalog.byObjectId(EntityCatalog.SWITCH_PORT);
        assertNull(button.stateMessage(StateValue.flag(true)));
    }
}
