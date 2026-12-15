package com.tpn.adbautoenable.esphome.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

/**
 * Fixed byte examples for the switch and number messages. The expected bytes were worked out
 * with a separate small encoder from the field numbers of api.proto at the 2026.11.3 tag, not
 * with the code under test.
 */
public class ControlMessagesTest {
    private static final int KEY = 0x11223344;
    private static final int LIST_KEY = 0x01020304;

    private static byte[] hex(String text) {
        byte[] out = new byte[text.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(text.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    private static void assertRejected(Message message, String what) throws Exception {
        fail(what + " was accepted: " + message);
    }

    @Test public void switchStateOn() {
        assertArrayEquals(hex("0d443322111001"),
                new ControlMessages.SwitchState(KEY, true, false).encode());
    }

    @Test public void switchStateOffWritesOnlyTheKey() {
        assertArrayEquals(hex("0d44332211"),
                new ControlMessages.SwitchState(KEY, false, false).encode());
    }

    @Test public void switchStateMissingUsesFieldFour() {
        assertArrayEquals(hex("0d443322112001"),
                new ControlMessages.SwitchState(KEY, false, true).encode());
    }

    @Test public void numberState() {
        assertArrayEquals(hex("0d44332211150098ad45"),
                new ControlMessages.NumberState(KEY, 5555f, false).encode());
    }

    @Test public void numberStateMissing() {
        assertArrayEquals(hex("0d443322111801"),
                new ControlMessages.NumberState(KEY, 0f, true).encode());
    }

    @Test public void listSwitch() throws Exception {
        EntityMessages.Info info = new EntityMessages.Info("port_switching", LIST_KEY,
                "Port switching", "", "", true, EntityMessages.CATEGORY_CONFIG);
        assertArrayEquals(hex("0a0e706f72745f737769746368696e6715040302011a0e506f72742073776974"
                        + "6368696e6738014001"),
                new ControlMessages.ListEntitiesSwitch(info).encode());
    }

    @Test public void listNumberBox() throws Exception {
        EntityMessages.Info info = new EntityMessages.Info("target_port", LIST_KEY,
                "Target port", "", "", true, EntityMessages.CATEGORY_CONFIG);
        assertArrayEquals(hex("0a0b7461726765745f706f727415040302011a0b54617267657420706f7274"
                        + "350000803f3d00ff7f47450000803f480150016001"),
                new ControlMessages.ListEntitiesNumber(info, 1f, 65535f, 1f, "",
                        ControlMessages.NUMBER_MODE_BOX).encode());
    }

    @Test public void listNumberWithUnitAndSlider() throws Exception {
        EntityMessages.Info info = new EntityMessages.Info("n", LIST_KEY, "N", "", "", false,
                EntityMessages.CATEGORY_NONE);
        assertArrayEquals(hex("0a016e15040302011a014e350000003f3d00001041450000003f5a01736002"),
                new ControlMessages.ListEntitiesNumber(info, 0.5f, 9f, 0.5f, "s",
                        ControlMessages.NUMBER_MODE_SLIDER).encode());
    }

    @Test public void numberListRefusesBadLimits() {
        EntityMessages.Info info = new EntityMessages.Info("n", LIST_KEY, "N", "", "", false,
                EntityMessages.CATEGORY_NONE);
        float nan = Float.NaN;
        float inf = Float.POSITIVE_INFINITY;
        float[][] bad = {
                {nan, 10f, 1f}, {1f, nan, 1f}, {1f, 10f, nan}, {1f, inf, 1f},
                {10f, 1f, 1f}, {1f, 10f, 0f}, {1f, 10f, -1f}};
        for (float[] limits : bad) {
            try {
                new ControlMessages.ListEntitiesNumber(info, limits[0], limits[1], limits[2], "",
                        ControlMessages.NUMBER_MODE_BOX);
                fail("the limits were accepted");
            } catch (IllegalArgumentException expected) {
                // refused, as it should be
            }
        }
        try {
            new ControlMessages.ListEntitiesNumber(info, 1f, 10f, 1f, "", 3);
            fail("mode 3 was accepted");
        } catch (IllegalArgumentException expected) {
            // refused, as it should be
        }
    }

    @Test public void switchCommandDecodes() throws Exception {
        ControlMessages.SwitchCommand command =
                ControlMessages.SwitchCommand.decode(hex("0d443322111001"));
        assertEquals(KEY, command.key);
        assertTrue(command.state);
        assertEquals(0, command.deviceId);
    }

    @Test public void switchCommandOffAndDeviceId() throws Exception {
        ControlMessages.SwitchCommand command =
                ControlMessages.SwitchCommand.decode(hex("0d443322111807"));
        assertEquals(KEY, command.key);
        assertFalse(command.state);
        assertEquals(7, command.deviceId);
    }

    @Test public void switchCommandSkipsUnknownFields() throws Exception {
        ControlMessages.SwitchCommand command =
                ControlMessages.SwitchCommand.decode(hex("0d4433221110017805"));
        assertEquals(KEY, command.key);
        assertTrue(command.state);
    }

    @Test public void switchCommandRoundTrips() throws Exception {
        ControlMessages.SwitchCommand sent = new ControlMessages.SwitchCommand(KEY, true, 7);
        assertArrayEquals(hex("0d4433221110011807"), sent.encode());
        ControlMessages.SwitchCommand back = ControlMessages.SwitchCommand.decode(sent.encode());
        assertEquals(KEY, back.key);
        assertTrue(back.state);
        assertEquals(7, back.deviceId);
    }

    @Test public void numberCommandDecodes() throws Exception {
        ControlMessages.NumberCommand command =
                ControlMessages.NumberCommand.decode(hex("0d443322111500409a44"));
        assertEquals(KEY, command.key);
        assertEquals(1234f, command.state, 0f);
        assertEquals(0, command.deviceId);
    }

    @Test public void numberCommandRoundTrips() throws Exception {
        ControlMessages.NumberCommand sent = new ControlMessages.NumberCommand(KEY, 1234f, 7);
        assertArrayEquals(hex("0d443322111500409a441807"), sent.encode());
        ControlMessages.NumberCommand back = ControlMessages.NumberCommand.decode(sent.encode());
        assertEquals(KEY, back.key);
        assertEquals(1234f, back.state, 0f);
        assertEquals(7, back.deviceId);
    }

    @Test public void numberCommandKeepsAValueThatIsNotANumber() throws Exception {
        ControlMessages.NumberCommand command = ControlMessages.NumberCommand.decode(
                new ControlMessages.NumberCommand(KEY, Float.NaN, 0).encode());
        assertTrue(Float.isNaN(command.state));
    }

    @Test public void truncatedCommandsAreRejected() throws Exception {
        try {
            ControlMessages.SwitchCommand.decode(hex("0d44"));
            fail("a cut-short switch command was accepted");
        } catch (ProtocolException expected) {
            // refused, as it should be
        }
        try {
            ControlMessages.NumberCommand.decode(hex("0d443322111500"));
            fail("a cut-short number command was accepted");
        } catch (ProtocolException expected) {
            // refused, as it should be
        }
    }

    @Test public void commandsWithTheWrongWireTypeAreRejected() throws Exception {
        try {
            ControlMessages.SwitchCommand.decode(hex("0801"));
            fail("a switch command with a varint key was accepted");
        } catch (ProtocolException expected) {
            // refused, as it should be
        }
        try {
            ControlMessages.NumberCommand.decode(hex("0d443322111005"));
            fail("a number command with a varint state was accepted");
        } catch (ProtocolException expected) {
            // refused, as it should be
        }
    }

    @Test public void theDecoderFindsTheCommands() throws Exception {
        Message sw = MessageDecoder.decode(MessageIds.SWITCH_COMMAND_REQUEST,
                hex("0d443322111001"));
        assertTrue(sw instanceof ControlMessages.SwitchCommand);
        assertEquals(MessageIds.SWITCH_COMMAND_REQUEST, sw.id());
        Message num = MessageDecoder.decode(MessageIds.NUMBER_COMMAND_REQUEST,
                hex("0d443322111500409a44"));
        assertTrue(num instanceof ControlMessages.NumberCommand);
        assertEquals(MessageIds.NUMBER_COMMAND_REQUEST, num.id());
    }

    @Test public void theMessageIdsAreRight() {
        assertEquals(17, MessageIds.LIST_ENTITIES_SWITCH_RESPONSE);
        assertEquals(26, MessageIds.SWITCH_STATE_RESPONSE);
        assertEquals(33, MessageIds.SWITCH_COMMAND_REQUEST);
        assertEquals(49, MessageIds.LIST_ENTITIES_NUMBER_RESPONSE);
        assertEquals(50, MessageIds.NUMBER_STATE_RESPONSE);
        assertEquals(51, MessageIds.NUMBER_COMMAND_REQUEST);
        assertEquals(17, new ControlMessages.ListEntitiesSwitch(new EntityMessages.Info("a", 1,
                "A", "", "", false, EntityMessages.CATEGORY_NONE)).id());
        assertEquals(26, new ControlMessages.SwitchState(1, false, false).id());
        assertEquals(50, new ControlMessages.NumberState(1, 0f, false).id());
    }
}
