package com.tpn.adbautoenable.esphome.protocol;

import static com.tpn.adbautoenable.esphome.protocol.TestBytes.ascii;
import static com.tpn.adbautoenable.esphome.protocol.TestBytes.assertRefused;
import static com.tpn.adbautoenable.esphome.protocol.TestBytes.concat;
import static com.tpn.adbautoenable.esphome.protocol.TestBytes.hex;
import static com.tpn.adbautoenable.esphome.protocol.TestBytes.repeat;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;

import org.junit.Test;

public class MessagesTest {
    @Test public void encodesAHelloRequest() throws Exception {
        assertArrayEquals(hex("0a 02 48 41 10 01 18 0a"),
                new Messages.HelloRequest("HA", 1, 10).encode());
    }

    @Test public void decodesAHelloRequestAndIgnoresTheDialBackFlag() throws Exception {
        Messages.HelloRequest request = Messages.HelloRequest.decode(
                hex("0a 02 48 41 10 01 18 0a 20 01"));
        assertEquals("HA", request.clientInfo);
        assertEquals(1, request.apiVersionMajor);
        assertEquals(10, request.apiVersionMinor);
    }

    @Test public void encodesAHelloResponse() throws Exception {
        byte[] expected = concat(hex("08 01 10 13 1a 11"), ascii("ESPHome 2026.11.3"),
                hex("22 16"), ascii("adb-auto-enable-a1b2c3"));
        Messages.HelloResponse response = new Messages.HelloResponse(1, 19, "ESPHome 2026.11.3",
                "adb-auto-enable-a1b2c3");
        assertArrayEquals(expected, response.encode());
        Messages.HelloResponse back = Messages.HelloResponse.decode(expected);
        assertEquals(1, back.apiVersionMajor);
        assertEquals(19, back.apiVersionMinor);
        assertEquals("ESPHome 2026.11.3", back.serverInfo);
        assertEquals("adb-auto-enable-a1b2c3", back.name);
    }

    @Test public void helloResponseLimitsAreChecked() throws Exception {
        assertRefused(() -> new Messages.HelloResponse(1, 19, "x", repeat('a', 32)).encode());
        assertRefused(() -> new Messages.HelloResponse(1, 19, repeat('a', 33), "x").encode());
        assertRefused(() -> Messages.HelloResponse.decode(
                concat(hex("22 20"), ascii(repeat('a', 32)))));
        assertEquals(31, Messages.HelloResponse.decode(
                concat(hex("22 1f"), ascii(repeat('a', 31)))).name.length());
    }

    @Test public void refusesAKnownFieldWithTheWrongWireType() {
        assertRefused(() -> Messages.HelloRequest.decode(hex("12 01 05")));
        assertRefused(() -> Messages.HelloResponse.decode(hex("1a 01")));
    }

    @Test public void encodesAndDecodesADisconnectRequest() throws Exception {
        assertArrayEquals(hex("08 01"), new Messages.DisconnectRequest(1).encode());
        assertEquals(1, Messages.DisconnectRequest.decode(hex("08 01")).reason);
        assertEquals(0, Messages.DisconnectRequest.decode(new byte[0]).reason);
    }

    @Test public void deviceInfoWithOnlyEncryptionSupportedIsThreeBytes() throws Exception {
        byte[] out = Messages.DeviceInfoResponse.builder().apiEncryptionSupported(true).build()
                .encode();
        assertArrayEquals(hex("98 01 01"), out);
    }

    @Test public void deviceInfoRoundTrips() throws Exception {
        Messages.DeviceInfoResponse info = Messages.DeviceInfoResponse.builder()
                .name("adb-auto-enable-a1b2c3")
                .macAddress("02:00:00:AB:CD:EF")
                .esphomeVersion("2026.11.3")
                .compilationTime("Dec 16 2026, 00:00:00")
                .model("Test TV")
                .projectName("mouldybread.adb-auto-enable")
                .projectVersion("1.0.0")
                .manufacturer("Acme")
                .friendlyName("Living room")
                .apiEncryptionSupported(true)
                .build();
        Messages.DeviceInfoResponse back = Messages.DeviceInfoResponse.decode(info.encode());
        assertEquals(info.name, back.name);
        assertEquals(info.macAddress, back.macAddress);
        assertEquals(info.esphomeVersion, back.esphomeVersion);
        assertEquals(info.compilationTime, back.compilationTime);
        assertEquals(info.model, back.model);
        assertEquals(info.projectName, back.projectName);
        assertEquals(info.projectVersion, back.projectVersion);
        assertEquals(info.manufacturer, back.manufacturer);
        assertEquals(info.friendlyName, back.friendlyName);
        assertTrue(back.apiEncryptionSupported);
    }

    @Test public void deviceInfoDefaultsAreEmptyAndFalse() throws Exception {
        Messages.DeviceInfoResponse back = Messages.DeviceInfoResponse.decode(new byte[0]);
        assertEquals("", back.name);
        assertEquals("", back.macAddress);
        assertFalse(back.apiEncryptionSupported);
    }

    @Test public void deviceInfoChecksTheMacAddressForm() throws Exception {
        assertTrue(Messages.DeviceInfoResponse.builder().macAddress("AC:BC:32:89:0E:A9").build()
                .encode().length > 0);
        assertRefused(() -> Messages.DeviceInfoResponse.builder().macAddress("aabbccddeeff")
                .build().encode());
        assertRefused(() -> Messages.DeviceInfoResponse.builder().macAddress("AA:BB:CC:DD:EE")
                .build().encode());
        assertRefused(() -> Messages.DeviceInfoResponse.decode(
                concat(hex("1a 0c"), ascii("aabbccddeeff"))));
    }

    @Test public void deviceInfoLimitsAreChecked() {
        assertRefused(() -> Messages.DeviceInfoResponse.builder().name(repeat('a', 32)).build()
                .encode());
        assertRefused(() -> Messages.DeviceInfoResponse.builder().manufacturer(repeat('a', 21))
                .build().encode());
        assertRefused(() -> Messages.DeviceInfoResponse.builder().friendlyName(repeat('a', 121))
                .build().encode());
    }

    @Test public void messagesWithNoFieldsAreEmptyAndSkipUnknownFields() throws Exception {
        int[] ids = {MessageIds.DISCONNECT_RESPONSE, MessageIds.PING_REQUEST,
                MessageIds.PING_RESPONSE, MessageIds.DEVICE_INFO_REQUEST,
                MessageIds.LIST_ENTITIES_REQUEST, MessageIds.LIST_ENTITIES_DONE_RESPONSE,
                MessageIds.SUBSCRIBE_STATES_REQUEST, MessageIds.DEVICE_CAPABILITIES_REQUEST,
                MessageIds.DEVICE_CAPABILITIES_RESPONSE};
        for (int id : ids) {
            Message message = MessageDecoder.decode(id, hex("78 01"));
            assertTrue(message instanceof Messages.Empty);
            assertEquals(id, message.id());
            assertEquals(0, message.encode().length);
        }
        assertRefused(() -> MessageDecoder.decode(MessageIds.PING_REQUEST, hex("0b")));
    }

    @Test public void anIdItDoesNotKnowIsUnknownAndKeepsItsPayload() throws Exception {
        Message message = MessageDecoder.decode(1234, hex("0a 01 70"));
        assertTrue(message instanceof Messages.UnknownMessage);
        assertEquals(1234, message.id());
        assertArrayEquals(hex("0a 01 70"), message.encode());
    }

    @Test public void thePasswordLoginIdsAreNeverDecoded() throws Exception {
        for (int id : new int[] {3, 4}) {
            Message message = MessageDecoder.decode(id, hex("0a 01 70"));
            assertTrue(message instanceof Messages.UnknownMessage);
        }
    }

    @Test public void aMessageSurvivesAFrame() throws Exception {
        Message sent = new Messages.HelloRequest("HA", 1, 10);
        byte[] frame = PlainFrames.encode(sent.id(), sent.encode());
        PlainFrames.Frame read = PlainFrames.read(new ByteArrayInputStream(frame));
        Message back = MessageDecoder.decode(read.type, read.payload);
        assertTrue(back instanceof Messages.HelloRequest);
        assertEquals("HA", ((Messages.HelloRequest) back).clientInfo);
    }
}
