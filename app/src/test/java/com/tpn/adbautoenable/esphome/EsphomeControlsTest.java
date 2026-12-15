package com.tpn.adbautoenable.esphome;

import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.assertClosed;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.connect;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.freeRange;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.read;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.send;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.tpn.adbautoenable.esphome.protocol.ControlMessages;
import com.tpn.adbautoenable.esphome.protocol.EntityMessages;
import com.tpn.adbautoenable.esphome.protocol.MessageIds;
import com.tpn.adbautoenable.esphome.protocol.Messages;
import com.tpn.adbautoenable.esphome.protocol.PlainFrames;
import com.tpn.adbautoenable.esphome.protocol.ProtoReader;
import com.tpn.adbautoenable.esphome.protocol.ProtocolException;

import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.After;
import org.junit.Test;

/**
 * The five controls over real sockets and a fake state source, in the way of the Stream Viewer
 * server tests: a command is run, the new state comes back, an unknown key or a value out of
 * range is ignored, and a payload that is not valid closes the connection.
 */
public class EsphomeControlsTest {
    private static final EsphomeIdentity IDENTITY =
            new EsphomeIdentity("adb-auto-enable-a1b2c3", "02:00:00:AB:CD:EF");
    private static final DeviceDetails DETAILS = new DeviceDetails("Test TV", "Acme", "ADB Auto Enable");

    private final List<EsphomeServer> servers = new ArrayList<>();
    private final List<Socket> sockets = new ArrayList<>();

    @After public void tearDown() {
        for (Socket socket : sockets) {
            EsphomeTestSupport.close(socket);
        }
        for (EsphomeServer server : servers) {
            server.stop();
        }
    }

    private static FakeAdbState controlsOn() {
        FakeAdbState state = new FakeAdbState();
        state.controls = true;
        return state;
    }

    private EsphomeServer newServer(FakeAdbState state) throws Exception {
        EsphomeServer server = new EsphomeServer(IDENTITY, DETAILS, true, EsphomeLog.NONE, state)
                .withPorts(freeRange(3), 3)
                .withTickMs(50);
        servers.add(server);
        server.start();
        return server;
    }

    private Socket helloed(EsphomeServer server) throws Exception {
        Socket socket = connect(server.getPort());
        sockets.add(socket);
        send(socket, new Messages.HelloRequest("test", 1, 10));
        PlainFrames.Frame reply = read(socket);
        assertNotNull(reply);
        assertEquals(MessageIds.HELLO_RESPONSE, reply.type);
        return socket;
    }

    /** Says hello and subscribes, and reads the first states (15, and 17 with the controls on). */
    private Socket subscribed(EsphomeServer server, int states) throws Exception {
        Socket socket = helloed(server);
        send(socket, new Messages.Empty(MessageIds.SUBSCRIBE_STATES_REQUEST));
        for (int i = 0; i < states; i++) {
            assertNotNull("the server closed the connection", read(socket));
        }
        return socket;
    }

    private static List<PlainFrames.Frame> list(Socket socket) throws Exception {
        send(socket, new Messages.Empty(MessageIds.LIST_ENTITIES_REQUEST));
        List<PlainFrames.Frame> frames = new ArrayList<>();
        while (true) {
            PlainFrames.Frame frame = read(socket);
            assertNotNull("the server closed the connection", frame);
            if (frame.type == MessageIds.LIST_ENTITIES_DONE_RESPONSE) {
                return frames;
            }
            frames.add(frame);
        }
    }

    /** A ping that is answered shows that every command before it was handled. */
    private static void pingAnswered(Socket socket) throws Exception {
        send(socket, new Messages.Empty(MessageIds.PING_REQUEST));
        while (true) {
            PlainFrames.Frame frame = read(socket);
            assertNotNull("the server closed the connection", frame);
            if (frame.type == MessageIds.PING_RESPONSE) {
                return;
            }
        }
    }

    private static int key(String objectId) {
        return EntityCatalog.byObjectId(objectId).key;
    }

    private static final class Control {
        int type;
        int key;
        boolean flag;
        float number;
        boolean missing;
    }

    /** A switch state (26: key 1, state 2, missing 4) or a number state (50: 1, 2, missing 3). */
    private static Control control(PlainFrames.Frame frame) throws ProtocolException {
        assertTrue("not a control state: " + frame.type,
                frame.type == MessageIds.SWITCH_STATE_RESPONSE
                        || frame.type == MessageIds.NUMBER_STATE_RESPONSE);
        Control control = new Control();
        control.type = frame.type;
        boolean isSwitch = frame.type == MessageIds.SWITCH_STATE_RESPONSE;
        ProtoReader reader = new ProtoReader(frame.payload);
        while (reader.hasNext()) {
            int field = reader.nextField();
            if (field == 1) {
                control.key = reader.readFixed32();
            } else if (field == 2) {
                if (isSwitch) {
                    control.flag = reader.readBool();
                } else {
                    control.number = reader.readFloat();
                }
            } else if (field == (isSwitch ? 4 : 3)) {
                control.missing = reader.readBool();
            } else {
                reader.skip();
            }
        }
        return control;
    }

    /** Fields of a list message: the disabled_by_default flag and the entity category. */
    private static int[] flagsOf(PlainFrames.Frame frame, int disabledField, int categoryField)
            throws ProtocolException {
        int disabled = 0;
        int category = 0;
        ProtoReader reader = new ProtoReader(frame.payload);
        while (reader.hasNext()) {
            int field = reader.nextField();
            if (field == disabledField) {
                disabled = reader.readBool() ? 1 : 0;
            } else if (field == categoryField) {
                category = (int) reader.readUint32();
            } else {
                reader.skip();
            }
        }
        return new int[] {disabled, category};
    }

    private static int count(List<PlainFrames.Frame> frames, int type) {
        int found = 0;
        for (PlainFrames.Frame frame : frames) {
            if (frame.type == type) {
                found++;
            }
        }
        return found;
    }

    // ---- The list -------------------------------------------------------------------------

    @Test public void withTheControlsOffTheListHasSixteenAndNoSwitchOrNumber() throws Exception {
        EsphomeServer server = newServer(new FakeAdbState());
        List<PlainFrames.Frame> frames = list(helloed(server));
        assertEquals(16, frames.size());
        assertEquals(0, count(frames, MessageIds.LIST_ENTITIES_SWITCH_RESPONSE));
        assertEquals(0, count(frames, MessageIds.LIST_ENTITIES_NUMBER_RESPONSE));
        assertEquals(1, count(frames, MessageIds.LIST_ENTITIES_BUTTON_RESPONSE));
    }

    @Test public void withTheControlsOnTheListHasTwentyOne() throws Exception {
        EsphomeServer server = newServer(controlsOn());
        List<PlainFrames.Frame> frames = list(helloed(server));
        assertEquals(21, frames.size());
        assertEquals(1, count(frames, MessageIds.LIST_ENTITIES_SWITCH_RESPONSE));
        assertEquals(1, count(frames, MessageIds.LIST_ENTITIES_NUMBER_RESPONSE));
        assertEquals(4, count(frames, MessageIds.LIST_ENTITIES_BUTTON_RESPONSE));
    }

    @Test public void theSwitchAndTheNumberAreConfigAndDisabledByDefault() throws Exception {
        EsphomeServer server = newServer(controlsOn());
        for (PlainFrames.Frame frame : list(helloed(server))) {
            if (frame.type == MessageIds.LIST_ENTITIES_SWITCH_RESPONSE) {
                int[] flags = flagsOf(frame, 7, 8);
                assertEquals(1, flags[0]);
                assertEquals(Entity.CATEGORY_CONFIG, flags[1]);
            } else if (frame.type == MessageIds.LIST_ENTITIES_NUMBER_RESPONSE) {
                int[] flags = flagsOf(frame, 9, 10);
                assertEquals(1, flags[0]);
                assertEquals(Entity.CATEGORY_CONFIG, flags[1]);
            }
        }
    }

    // ---- The states -----------------------------------------------------------------------

    @Test public void subscribingWithTheControlsOnSendsTheTwoControlStates() throws Exception {
        EsphomeServer server = newServer(controlsOn());
        Socket socket = helloed(server);
        send(socket, new Messages.Empty(MessageIds.SUBSCRIBE_STATES_REQUEST));
        List<Control> controls = new ArrayList<>();
        for (int i = 0; i < 17; i++) {
            PlainFrames.Frame frame = read(socket);
            assertNotNull(frame);
            if (frame.type == MessageIds.SWITCH_STATE_RESPONSE
                    || frame.type == MessageIds.NUMBER_STATE_RESPONSE) {
                controls.add(control(frame));
            }
        }
        assertEquals(2, controls.size());
        for (Control control : controls) {
            assertFalse(control.missing);
            if (control.type == MessageIds.SWITCH_STATE_RESPONSE) {
                assertEquals(key(EntityCatalog.PORT_SWITCHING), control.key);
                assertTrue(control.flag);
            } else {
                assertEquals(key(EntityCatalog.TARGET_PORT), control.key);
                assertEquals(5555f, control.number, 0f);
            }
        }
    }

    // ---- The commands ---------------------------------------------------------------------

    @Test public void aSwitchCommandIsRunAndTheNewStateComesBack() throws Exception {
        FakeAdbState state = controlsOn();
        EsphomeServer server = newServer(state);
        Socket socket = subscribed(server, 17);
        send(socket, new ControlMessages.SwitchCommand(key(EntityCatalog.PORT_SWITCHING), false, 0));
        PlainFrames.Frame frame = read(socket);
        assertNotNull(frame);
        Control pushed = control(frame);
        assertEquals(MessageIds.SWITCH_STATE_RESPONSE, pushed.type);
        assertEquals(key(EntityCatalog.PORT_SWITCHING), pushed.key);
        assertFalse(pushed.flag);
        assertEquals(Collections.singletonList(Boolean.FALSE), state.portSwitchingSets);
    }

    @Test public void aNumberCommandIsRunAndTheNewStateComesBack() throws Exception {
        FakeAdbState state = controlsOn();
        EsphomeServer server = newServer(state);
        Socket socket = subscribed(server, 17);
        send(socket, new ControlMessages.NumberCommand(key(EntityCatalog.TARGET_PORT), 7777f, 0));
        PlainFrames.Frame frame = read(socket);
        assertNotNull(frame);
        Control pushed = control(frame);
        assertEquals(MessageIds.NUMBER_STATE_RESPONSE, pushed.type);
        assertEquals(key(EntityCatalog.TARGET_PORT), pushed.key);
        assertEquals(7777f, pushed.number, 0f);
        assertEquals(Collections.singletonList(7777), state.targetPortsSet);
    }

    @Test public void theLowestAndTheHighestPortAreAccepted() throws Exception {
        FakeAdbState state = controlsOn();
        EsphomeServer server = newServer(state);
        Socket socket = subscribed(server, 17);
        send(socket, new ControlMessages.NumberCommand(key(EntityCatalog.TARGET_PORT), 1f, 0));
        send(socket, new ControlMessages.NumberCommand(key(EntityCatalog.TARGET_PORT), 65535f, 0));
        pingAnswered(socket);
        assertEquals(java.util.Arrays.asList(1, 65535), state.targetPortsSet);
    }

    @Test public void aFractionNaNInfinityOrAValueOutOfRangeIsRefused() throws Exception {
        FakeAdbState state = controlsOn();
        EsphomeServer server = newServer(state);
        Socket socket = subscribed(server, 17);
        float[] bad = {5555.5f, Float.NaN, 0f, 65536f, -1f, Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY, 1e10f};
        for (float value : bad) {
            send(socket, new ControlMessages.NumberCommand(key(EntityCatalog.TARGET_PORT), value, 0));
        }
        pingAnswered(socket);
        assertTrue(state.targetPortsSet.isEmpty());
        assertEquals(5555, state.targetPortValue);
    }

    @Test public void theThreeControlButtonsRunTheirActions() throws Exception {
        FakeAdbState state = controlsOn();
        EsphomeServer server = newServer(state);
        Socket socket = subscribed(server, 17);
        send(socket, new EntityMessages.ButtonCommand(key(EntityCatalog.SWITCH_PORT), 0));
        send(socket, new EntityMessages.ButtonCommand(key(EntityCatalog.FIND_PORT), 0));
        send(socket, new EntityMessages.ButtonCommand(key(EntityCatalog.REQUEST_PERMISSION), 0));
        send(socket, new EntityMessages.ButtonCommand(key(EntityCatalog.RUN_SETUP), 0));
        pingAnswered(socket);
        assertEquals(1, state.switchPortCalls.get());
        assertEquals(1, state.findPortCalls.get());
        assertEquals(1, state.permissionCalls.get());
        assertEquals(1, state.runSetupCalls.get());
    }

    @Test public void aSecondPressOfAControlButtonTooSoonIsIgnored() throws Exception {
        FakeAdbState state = controlsOn();
        EsphomeServer server = newServer(state);
        Socket socket = subscribed(server, 17);
        int key = key(EntityCatalog.SWITCH_PORT);
        send(socket, new EntityMessages.ButtonCommand(key, 0));
        send(socket, new EntityMessages.ButtonCommand(key, 0));
        pingAnswered(socket);
        assertEquals(1, state.switchPortCalls.get());
    }

    // ---- What is ignored ------------------------------------------------------------------

    @Test public void withTheControlsOffEveryControlCommandIsIgnoredButRunSetupStillWorks()
            throws Exception {
        FakeAdbState state = new FakeAdbState();
        EsphomeServer server = newServer(state);
        Socket socket = subscribed(server, 15);
        send(socket, new ControlMessages.SwitchCommand(key(EntityCatalog.PORT_SWITCHING), false, 0));
        send(socket, new ControlMessages.NumberCommand(key(EntityCatalog.TARGET_PORT), 7777f, 0));
        send(socket, new EntityMessages.ButtonCommand(key(EntityCatalog.SWITCH_PORT), 0));
        send(socket, new EntityMessages.ButtonCommand(key(EntityCatalog.FIND_PORT), 0));
        send(socket, new EntityMessages.ButtonCommand(key(EntityCatalog.REQUEST_PERMISSION), 0));
        send(socket, new EntityMessages.ButtonCommand(key(EntityCatalog.RUN_SETUP), 0));
        pingAnswered(socket);
        assertTrue(state.portSwitchingSets.isEmpty());
        assertTrue(state.targetPortsSet.isEmpty());
        assertEquals(0, state.switchPortCalls.get());
        assertEquals(0, state.findPortCalls.get());
        assertEquals(0, state.permissionCalls.get());
        assertEquals(1, state.runSetupCalls.get());
    }

    @Test public void aCommandWithADeviceIdIsIgnored() throws Exception {
        FakeAdbState state = controlsOn();
        EsphomeServer server = newServer(state);
        Socket socket = subscribed(server, 17);
        send(socket, new ControlMessages.SwitchCommand(key(EntityCatalog.PORT_SWITCHING), false, 1));
        send(socket, new ControlMessages.NumberCommand(key(EntityCatalog.TARGET_PORT), 7777f, 1));
        send(socket, new EntityMessages.ButtonCommand(key(EntityCatalog.SWITCH_PORT), 1));
        pingAnswered(socket);
        assertTrue(state.portSwitchingSets.isEmpty());
        assertTrue(state.targetPortsSet.isEmpty());
        assertEquals(0, state.switchPortCalls.get());
    }

    @Test public void aCommandForTheWrongKindOfEntityOrAnUnknownKeyIsIgnored() throws Exception {
        FakeAdbState state = controlsOn();
        EsphomeServer server = newServer(state);
        Socket socket = subscribed(server, 17);
        send(socket, new ControlMessages.SwitchCommand(12345, true, 0));
        send(socket, new ControlMessages.SwitchCommand(key(EntityCatalog.PAIRED), false, 0));
        send(socket, new ControlMessages.SwitchCommand(key(EntityCatalog.TARGET_PORT), false, 0));
        send(socket, new ControlMessages.NumberCommand(12345, 7777f, 0));
        send(socket, new ControlMessages.NumberCommand(key(EntityCatalog.UPTIME), 7777f, 0));
        send(socket, new ControlMessages.NumberCommand(key(EntityCatalog.PORT_SWITCHING), 7777f, 0));
        send(socket, new EntityMessages.ButtonCommand(key(EntityCatalog.PORT_SWITCHING), 0));
        pingAnswered(socket);
        assertTrue(state.portSwitchingSets.isEmpty());
        assertTrue(state.targetPortsSet.isEmpty());
        assertEquals(0, state.switchPortCalls.get());
    }

    // ---- Commands that are not valid ------------------------------------------------------

    @Test public void aSwitchCommandThatIsCutShortClosesTheConnection() throws Exception {
        EsphomeServer server = newServer(controlsOn());
        Socket socket = helloed(server);
        socket.getOutputStream().write(PlainFrames.encode(MessageIds.SWITCH_COMMAND_REQUEST,
                new byte[] {0x0d, 0x12}));
        assertClosed(socket);
    }

    @Test public void aSwitchCommandWithTheWrongWireTypeClosesTheConnection() throws Exception {
        EsphomeServer server = newServer(controlsOn());
        Socket socket = helloed(server);
        socket.getOutputStream().write(PlainFrames.encode(MessageIds.SWITCH_COMMAND_REQUEST,
                new byte[] {0x08, 0x01}));
        assertClosed(socket);
    }

    @Test public void aNumberCommandThatIsCutShortClosesTheConnection() throws Exception {
        EsphomeServer server = newServer(controlsOn());
        Socket socket = helloed(server);
        socket.getOutputStream().write(PlainFrames.encode(MessageIds.NUMBER_COMMAND_REQUEST,
                new byte[] {0x0d, 0x12}));
        assertClosed(socket);
    }

    @Test public void aNumberCommandWithTheWrongWireTypeClosesTheConnection() throws Exception {
        EsphomeServer server = newServer(controlsOn());
        Socket socket = helloed(server);
        socket.getOutputStream().write(PlainFrames.encode(MessageIds.NUMBER_COMMAND_REQUEST,
                new byte[] {0x08, 0x01}));
        assertClosed(socket);
    }

    @Test public void aCommandBeforeTheHelloClosesTheConnection() throws Exception {
        FakeAdbState state = controlsOn();
        EsphomeServer server = newServer(state);
        Socket socket = connect(server.getPort());
        sockets.add(socket);
        send(socket, new ControlMessages.SwitchCommand(key(EntityCatalog.PORT_SWITCHING), false, 0));
        assertClosed(socket);
        assertTrue(state.portSwitchingSets.isEmpty());
    }

    // ---- A change of the setting ----------------------------------------------------------

    @Test public void turningTheControlsOnClosesTheClientsAndTheNextListHasThem() throws Exception {
        FakeAdbState state = new FakeAdbState();
        EsphomeServer server = newServer(state);
        Socket socket = subscribed(server, 15);
        assertEquals(16, list(socket).size());
        state.controls = true;
        assertClosed(socket);
        waitUntil(() -> server.clientCount() == 0);
        assertEquals(21, list(helloed(server)).size());
    }

    @Test public void turningTheControlsOffClosesTheClientsAndTheNextListLacksThem() throws Exception {
        FakeAdbState state = controlsOn();
        EsphomeServer server = newServer(state);
        Socket socket = subscribed(server, 17);
        state.controls = false;
        assertClosed(socket);
        waitUntil(() -> server.clientCount() == 0);
        assertEquals(16, list(helloed(server)).size());
    }

    @Test public void aSettingThatDoesNotChangeClosesNothing() throws Exception {
        FakeAdbState state = controlsOn();
        EsphomeServer server = newServer(state);
        Socket socket = subscribed(server, 17);
        Thread.sleep(300);
        pingAnswered(socket);
        assertEquals(1, server.clientCount());
    }
}
