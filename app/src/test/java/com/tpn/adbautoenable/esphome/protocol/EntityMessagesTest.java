package com.tpn.adbautoenable.esphome.protocol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.tpn.adbautoenable.esphome.EntityKeys;

import org.junit.Test;

import java.util.Arrays;

public class EntityMessagesTest {
    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        for (byte b : bytes) {
            out.append(String.format("%02x", b & 0xFF));
        }
        return out.toString();
    }

    private static byte[] bytes(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static EntityMessages.Info info(String id, String name, String icon,
                                            String deviceClass, boolean disabled, int category) {
        return new EntityMessages.Info(id, EntityKeys.fnv1(id), name, icon, deviceClass, disabled,
                category);
    }

    // The expected bytes were computed by a separate protobuf encoder, not by this code.

    @Test public void binarySensorWithACategory() throws Exception {
        Message message = new EntityMessages.ListEntitiesBinarySensor(
                info("paired", "Paired", "", "", false, EntityMessages.CATEGORY_DIAGNOSTIC));
        assertEquals(MessageIds.LIST_ENTITIES_BINARY_SENSOR_RESPONSE, message.id());
        assertEquals("0a06706169726564151a3f70121a065061697265644802", hex(message.encode()));
    }

    @Test public void binarySensorWithDeviceClassIconAndDisabled() throws Exception {
        Message message = new EntityMessages.ListEntitiesBinarySensor(
                info("boot_problem", "Boot setup problem", "mdi:alert", "problem", true, 0));
        assertEquals("0a0c626f6f745f70726f626c656d1571e41c0f1a12426f6f742073657475702070726f626c656d"
                + "2a0770726f626c656d380142096d64693a616c657274", hex(message.encode()));
    }

    @Test public void sensorWithUnitDeviceClassAndStateClass() throws Exception {
        Message message = new EntityMessages.ListEntitiesSensor(
                info("uptime", "Uptime", "", "duration", false, EntityMessages.CATEGORY_DIAGNOSTIC),
                "s", 0, EntityMessages.STATE_CLASS_TOTAL_INCREASING);
        assertEquals(MessageIds.LIST_ENTITIES_SENSOR_RESPONSE, message.id());
        assertEquals("0a06757074696d6515699fee4e1a06557074696d653201734a086475726174696f6e50026802",
                hex(message.encode()));
    }

    @Test public void sensorWithOnlyTheBasicFields() throws Exception {
        Message message = new EntityMessages.ListEntitiesSensor(
                info("adb_port", "ADB port", "", "", false, 0), "", 0,
                EntityMessages.STATE_CLASS_NONE);
        assertEquals("0a086164625f706f727415922a21461a0841444220706f7274", hex(message.encode()));
    }

    @Test public void sensorWithEveryField() throws Exception {
        Message message = new EntityMessages.ListEntitiesSensor(
                info("x1", "X", "mdi:a", "", true, EntityMessages.CATEGORY_CONFIG), "w", 2,
                EntityMessages.STATE_CLASS_MEASUREMENT);
        assertEquals("0a02783115140977591a01582a056d64693a613201773802500160016801",
                hex(message.encode()));
    }

    @Test public void textSensor() throws Exception {
        Message message = new EntityMessages.ListEntitiesTextSensor(
                info("port_state", "Port state", "", "", false, EntityMessages.CATEGORY_DIAGNOSTIC));
        assertEquals(MessageIds.LIST_ENTITIES_TEXT_SENSOR_RESPONSE, message.id());
        assertEquals("0a0a706f72745f737461746515824315471a0a506f72742073746174653802",
                hex(message.encode()));
    }

    @Test public void button() throws Exception {
        Message message = new EntityMessages.ListEntitiesButton(
                info("run_setup", "Run setup now", "", "", false, 0));
        assertEquals(MessageIds.LIST_ENTITIES_BUTTON_RESPONSE, message.id());
        assertEquals("0a0972756e5f736574757015122b11391a0d52756e207365747570206e6f77",
                hex(message.encode()));
    }

    @Test public void statesWithAValue() throws Exception {
        int key = EntityKeys.fnv1("paired");
        assertEquals("0d1a3f70121001", hex(new EntityMessages.BinarySensorState(key, true, false).encode()));
        assertEquals("0d1a3f7012150098ad45", hex(new EntityMessages.SensorState(key, 5555f, false).encode()));
        assertEquals("0d1a3f7012150000c0bf", hex(new EntityMessages.SensorState(key, -1.5f, false).encode()));
        assertEquals("0d1a3f701212026f6b", hex(new EntityMessages.TextSensorState(key, "ok", false).encode()));
    }

    @Test public void aMissingStateSetsOnlyTheMissingFlag() throws Exception {
        int key = EntityKeys.fnv1("paired");
        assertEquals("0d1a3f70121801", hex(new EntityMessages.BinarySensorState(key, false, true).encode()));
        assertEquals("0d1a3f70121801", hex(new EntityMessages.TextSensorState(key, "", true).encode()));
    }

    @Test public void stateIds() {
        assertEquals(MessageIds.BINARY_SENSOR_STATE_RESPONSE, new EntityMessages.BinarySensorState(1, true, false).id());
        assertEquals(MessageIds.SENSOR_STATE_RESPONSE, new EntityMessages.SensorState(1, 1f, false).id());
        assertEquals(MessageIds.TEXT_SENSOR_STATE_RESPONSE, new EntityMessages.TextSensorState(1, "a", false).id());
    }

    @Test public void aButtonCommandIsRead() throws Exception {
        Message message = MessageDecoder.decode(MessageIds.BUTTON_COMMAND_REQUEST, bytes("0d122b1139"));
        assertTrue(message instanceof EntityMessages.ButtonCommand);
        EntityMessages.ButtonCommand command = (EntityMessages.ButtonCommand) message;
        assertEquals(EntityKeys.fnv1("run_setup"), command.key);
        assertEquals(0, command.deviceId);
    }

    @Test public void aButtonCommandWithADeviceIdAndAnUnknownFieldIsRead() throws Exception {
        EntityMessages.ButtonCommand command =
                EntityMessages.ButtonCommand.decode(bytes("0d122b11391002" + "7801"));
        assertEquals(EntityKeys.fnv1("run_setup"), command.key);
        assertEquals(2, command.deviceId);
    }

    @Test public void aButtonCommandRoundTrips() throws Exception {
        EntityMessages.ButtonCommand sent = new EntityMessages.ButtonCommand(0x39112b12, 0);
        assertEquals("0d122b1139", hex(sent.encode()));
        EntityMessages.ButtonCommand read = EntityMessages.ButtonCommand.decode(sent.encode());
        assertEquals(sent.key, read.key);
    }

    @Test public void aButtonCommandWithTheWrongWireTypeIsRefused() {
        try {
            EntityMessages.ButtonCommand.decode(bytes("0801"));
            fail("expected a ProtocolException");
        } catch (ProtocolException expected) {
            // expected
        }
    }

    @Test public void aButtonCommandCutShortIsRefused() {
        try {
            EntityMessages.ButtonCommand.decode(bytes("0d122b"));
            fail("expected a ProtocolException");
        } catch (ProtocolException expected) {
            // expected
        }
    }

    @Test public void aNameOverTheLimitIsRefused() {
        char[] name = new char[EntityMessages.MAX_NAME + 1];
        Arrays.fill(name, 'a');
        try {
            new EntityMessages.ListEntitiesButton(
                    info("b", new String(name), "", "", false, 0)).encode();
            fail("expected a ProtocolException");
        } catch (ProtocolException expected) {
            // expected
        }
    }

    @Test public void anUnknownCategoryIsRefused() {
        try {
            info("a", "A", "", "", false, 3);
            fail("expected an IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test public void aNegativeAccuracyIsRefused() {
        try {
            new EntityMessages.ListEntitiesSensor(info("a", "A", "", "", false, 0), "", -1, 0);
            fail("expected an IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
