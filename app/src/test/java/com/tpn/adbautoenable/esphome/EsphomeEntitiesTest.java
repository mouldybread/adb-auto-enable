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
import static org.junit.Assert.fail;

import com.tpn.adbautoenable.esphome.protocol.EntityMessages;
import com.tpn.adbautoenable.esphome.protocol.MessageIds;
import com.tpn.adbautoenable.esphome.protocol.Messages;
import com.tpn.adbautoenable.esphome.protocol.PlainFrames;
import com.tpn.adbautoenable.esphome.protocol.ProtoReader;
import com.tpn.adbautoenable.esphome.protocol.ProtocolException;
import com.tpn.adbautoenable.esphome.protocol.ProtoWriter;

import org.junit.After;
import org.junit.Test;

import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The entity list, the state pushes and the button, with real sockets and a fake state source. */
public class EsphomeEntitiesTest {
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

    private static void expectType(Socket socket, int type) throws Exception {
        PlainFrames.Frame frame = read(socket);
        assertNotNull("the server closed the connection", frame);
        assertEquals(type, frame.type);
    }

    private static void assertNoFrame(Socket socket) throws Exception {
        socket.setSoTimeout(300);
        try {
            PlainFrames.Frame frame = read(socket);
            fail("unexpected " + (frame == null ? "close" : "frame of type " + frame.type));
        } catch (SocketTimeoutException expected) {
            // nothing arrived, as it should
        } finally {
            socket.setSoTimeout(5000);
        }
    }

    private static final class State {
        int type;
        int key;
        boolean flag;
        float number;
        String text = "";
        boolean missing;
    }

    private static State parse(PlainFrames.Frame frame) throws ProtocolException {
        assertTrue("not a state message: " + frame.type,
                frame.type == MessageIds.BINARY_SENSOR_STATE_RESPONSE
                        || frame.type == MessageIds.SENSOR_STATE_RESPONSE
                        || frame.type == MessageIds.TEXT_SENSOR_STATE_RESPONSE);
        State state = new State();
        state.type = frame.type;
        ProtoReader reader = new ProtoReader(frame.payload);
        while (reader.hasNext()) {
            int field = reader.nextField();
            if (field == 1) {
                state.key = reader.readFixed32();
            } else if (field == 2) {
                if (frame.type == MessageIds.BINARY_SENSOR_STATE_RESPONSE) {
                    state.flag = reader.readBool();
                } else if (frame.type == MessageIds.SENSOR_STATE_RESPONSE) {
                    state.number = reader.readFloat();
                } else {
                    state.text = reader.readString(EntityMessages.MAX_TEXT_STATE);
                }
            } else if (field == 3) {
                state.missing = reader.readBool();
            } else {
                reader.skip();
            }
        }
        return state;
    }

    private static Map<String, State> readStates(Socket socket, int count) throws Exception {
        Map<String, State> states = new HashMap<>();
        for (int i = 0; i < count; i++) {
            PlainFrames.Frame frame = read(socket);
            assertNotNull("the server closed the connection", frame);
            State state = parse(frame);
            Entity entity = EntityCatalog.byKey(state.key);
            assertNotNull("a state for an unknown key", entity);
            assertTrue("the state of " + entity.objectId + " came twice",
                    states.put(entity.objectId, state) == null);
        }
        return states;
    }

    private static void press(Socket socket, int key, long deviceId) throws Exception {
        send(socket, new EntityMessages.ButtonCommand(key, deviceId));
    }

    @Test public void listsEveryEntityThenDone() throws Exception {
        EsphomeServer server = newServer(new FakeAdbState());
        Socket socket = helloed(server);
        send(socket, new Messages.Empty(MessageIds.LIST_ENTITIES_REQUEST));
        List<PlainFrames.Frame> frames = new ArrayList<>();
        while (true) {
            PlainFrames.Frame frame = read(socket);
            assertNotNull("the server closed the connection", frame);
            if (frame.type == MessageIds.LIST_ENTITIES_DONE_RESPONSE) {
                break;
            }
            frames.add(frame);
        }
        List<Integer> types = new ArrayList<>();
        for (PlainFrames.Frame frame : frames) {
            types.add(frame.type);
        }
        assertEquals(16, types.size());
        assertEquals(5, Collections.frequency(types, MessageIds.LIST_ENTITIES_BINARY_SENSOR_RESPONSE));
        assertEquals(4, Collections.frequency(types, MessageIds.LIST_ENTITIES_SENSOR_RESPONSE));
        assertEquals(6, Collections.frequency(types, MessageIds.LIST_ENTITIES_TEXT_SENSOR_RESPONSE));
        assertEquals(1, Collections.frequency(types, MessageIds.LIST_ENTITIES_BUTTON_RESPONSE));
        byte[] first = frames.get(0).payload;
        assertEquals(0x0a, first[0]);
        assertEquals("wireless_debugging".length(), first[1]);
        assertEquals("wireless_debugging", new String(first, 2, first[1], StandardCharsets.UTF_8));
    }

    @Test public void subscribingSendsEveryStateOnce() throws Exception {
        EsphomeServer server = newServer(new FakeAdbState());
        Socket socket = helloed(server);
        send(socket, new Messages.Empty(MessageIds.SUBSCRIBE_STATES_REQUEST));
        Map<String, State> states = readStates(socket, 15);
        assertEquals(15, states.size());
        assertTrue(states.get(EntityCatalog.WIRELESS_DEBUGGING).flag);
        assertTrue(states.get(EntityCatalog.ADB_TARGET_PORT).flag);
        assertFalse(states.get(EntityCatalog.BOOT_PROBLEM).flag);
        assertTrue(states.get(EntityCatalog.PAIRED).flag);
        assertTrue(states.get(EntityCatalog.SECURE_SETTINGS).flag);
        assertEquals(5555f, states.get(EntityCatalog.ADB_PORT).number, 0f);
        assertEquals(5f, states.get(EntityCatalog.BOOT_RUNS).number, 0f);
        assertEquals(2f, states.get(EntityCatalog.BOOT_FAILURES).number, 0f);
        assertEquals(1234f, states.get(EntityCatalog.UPTIME).number, 0f);
        assertEquals("OK", states.get(EntityCatalog.LAST_BOOT_RESULT).text);
        assertEquals("2023-11-14T22:13:20Z", states.get(EntityCatalog.LAST_BOOT_TIME).text);
        assertEquals("Port not found", states.get(EntityCatalog.LAST_FAILURE).text);
        assertEquals("switched", states.get(EntityCatalog.PORT_STATE).text);
        assertEquals("healthy", states.get(EntityCatalog.LAST_RECOVERY).text);
        assertEquals("Android 14 (API 34)", states.get(EntityCatalog.ANDROID_VERSION).text);
        for (State state : states.values()) {
            assertFalse(state.missing);
        }
        assertNoFrame(socket);
    }

    @Test public void onlyAChangedStateIsPushedLater() throws Exception {
        FakeAdbState state = new FakeAdbState();
        EsphomeServer server = newServer(state);
        Socket socket = helloed(server);
        send(socket, new Messages.Empty(MessageIds.SUBSCRIBE_STATES_REQUEST));
        readStates(socket, 15);
        state.paired = Boolean.FALSE;
        PlainFrames.Frame frame = read(socket);
        assertNotNull(frame);
        State changed = parse(frame);
        assertEquals(MessageIds.BINARY_SENSOR_STATE_RESPONSE, changed.type);
        assertEquals(EntityCatalog.byObjectId(EntityCatalog.PAIRED).key, changed.key);
        assertFalse(changed.flag);
        assertNoFrame(socket);
    }

    @Test public void aSecondClientGetsTheFullSnapshot() throws Exception {
        EsphomeServer server = newServer(new FakeAdbState());
        Socket first = helloed(server);
        send(first, new Messages.Empty(MessageIds.SUBSCRIBE_STATES_REQUEST));
        readStates(first, 15);
        Socket second = helloed(server);
        send(second, new Messages.Empty(MessageIds.SUBSCRIBE_STATES_REQUEST));
        assertEquals(15, readStates(second, 15).size());
        assertNoFrame(first);
        assertNoFrame(second);
    }

    @Test public void aClientThatDidNotSubscribeGetsNoState() throws Exception {
        EsphomeServer server = newServer(new FakeAdbState());
        Socket socket = helloed(server);
        assertNoFrame(socket);
        send(socket, new Messages.Empty(MessageIds.PING_REQUEST));
        expectType(socket, MessageIds.PING_RESPONSE);
    }

    @Test public void unknownValuesAreSentAsMissing() throws Exception {
        FakeAdbState state = new FakeAdbState();
        state.wirelessDebugging = null;
        state.lastRun = null;
        EsphomeServer server = newServer(state);
        Socket socket = helloed(server);
        send(socket, new Messages.Empty(MessageIds.SUBSCRIBE_STATES_REQUEST));
        Map<String, State> states = readStates(socket, 15);
        assertTrue(states.get(EntityCatalog.WIRELESS_DEBUGGING).missing);
        assertTrue(states.get(EntityCatalog.BOOT_PROBLEM).missing);
        assertTrue(states.get(EntityCatalog.LAST_BOOT_RESULT).missing);
        assertTrue(states.get(EntityCatalog.LAST_BOOT_TIME).missing);
        assertTrue(states.get(EntityCatalog.LAST_FAILURE).missing);
        assertFalse(states.get(EntityCatalog.BOOT_RUNS).missing);
        assertEquals(0f, states.get(EntityCatalog.BOOT_RUNS).number, 0f);
    }

    @Test public void aButtonPressRunsTheSetupOnceAndATooSoonPressIsIgnored() throws Exception {
        FakeAdbState state = new FakeAdbState();
        EsphomeServer server = newServer(state);
        Socket socket = helloed(server);
        int key = EntityCatalog.byObjectId(EntityCatalog.RUN_SETUP).key;
        press(socket, key, 0);
        press(socket, key, 0);
        send(socket, new Messages.Empty(MessageIds.PING_REQUEST));
        expectType(socket, MessageIds.PING_RESPONSE);
        assertEquals(1, state.runSetupCalls.get());
    }

    @Test public void aPressGoesThroughAgainAfterTheInterval() throws Exception {
        FakeAdbState state = new FakeAdbState();
        EsphomeServer server = new EsphomeServer(IDENTITY, DETAILS, true, EsphomeLog.NONE, state)
                .withPorts(freeRange(3), 3)
                .withButtonInterval(0);
        servers.add(server);
        server.start();
        Socket socket = helloed(server);
        int key = EntityCatalog.byObjectId(EntityCatalog.RUN_SETUP).key;
        press(socket, key, 0);
        press(socket, key, 0);
        send(socket, new Messages.Empty(MessageIds.PING_REQUEST));
        expectType(socket, MessageIds.PING_RESPONSE);
        assertEquals(2, state.runSetupCalls.get());
    }

    @Test public void otherKeysAndDeviceIdsAreIgnored() throws Exception {
        FakeAdbState state = new FakeAdbState();
        EsphomeServer server = newServer(state);
        Socket socket = helloed(server);
        press(socket, EntityCatalog.byObjectId(EntityCatalog.UPTIME).key, 0);
        press(socket, 12345, 0);
        press(socket, EntityCatalog.byObjectId(EntityCatalog.RUN_SETUP).key, 1);
        send(socket, new Messages.Empty(MessageIds.PING_REQUEST));
        expectType(socket, MessageIds.PING_RESPONSE);
        assertEquals(0, state.runSetupCalls.get());
        press(socket, EntityCatalog.byObjectId(EntityCatalog.RUN_SETUP).key, 0);
        send(socket, new Messages.Empty(MessageIds.PING_REQUEST));
        expectType(socket, MessageIds.PING_RESPONSE);
        assertEquals(1, state.runSetupCalls.get());
    }

    @Test public void aButtonCommandThatIsCutShortClosesTheConnection() throws Exception {
        EsphomeServer server = newServer(new FakeAdbState());
        Socket socket = helloed(server);
        socket.getOutputStream().write(PlainFrames.encode(MessageIds.BUTTON_COMMAND_REQUEST,
                new byte[] {0x0d, 0x12}));
        assertClosed(socket);
    }

    @Test public void aStateSourceThatThrowsDoesNotStopTheServer() throws Exception {
        FakeAdbState state = new FakeAdbState();
        state.failReads = true;
        EsphomeServer server = newServer(state);
        Socket socket = helloed(server);
        send(socket, new Messages.Empty(MessageIds.SUBSCRIBE_STATES_REQUEST));
        Map<String, State> states = readStates(socket, 15);
        assertTrue(states.get(EntityCatalog.WIRELESS_DEBUGGING).missing);
        send(socket, new Messages.Empty(MessageIds.PING_REQUEST));
        expectType(socket, MessageIds.PING_RESPONSE);
        waitUntil(() -> server.clientCount() == 1);
        assertTrue(server.isRunning());
    }

    @Test public void aServerWithoutAStateSourceListsNothingAndPushesNothing() throws Exception {
        EsphomeServer server = new EsphomeServer(IDENTITY, DETAILS, true, EsphomeLog.NONE)
                .withPorts(freeRange(3), 3);
        servers.add(server);
        server.start();
        Socket socket = helloed(server);
        send(socket, new Messages.Empty(MessageIds.SUBSCRIBE_STATES_REQUEST));
        send(socket, new Messages.Empty(MessageIds.LIST_ENTITIES_REQUEST));
        expectType(socket, MessageIds.LIST_ENTITIES_DONE_RESPONSE);
        press(socket, EntityCatalog.byObjectId(EntityCatalog.RUN_SETUP).key, 0);
        send(socket, new Messages.Empty(MessageIds.PING_REQUEST));
        expectType(socket, MessageIds.PING_RESPONSE);
    }

    @Test public void theWriterAndReaderAgreeOnAFloat() throws Exception {
        byte[] bytes = new ProtoWriter().floatField(2, 5555f).toByteArray();
        ProtoReader reader = new ProtoReader(bytes);
        assertEquals(2, reader.nextField());
        assertEquals(5555f, reader.readFloat(), 0f);
    }
}
