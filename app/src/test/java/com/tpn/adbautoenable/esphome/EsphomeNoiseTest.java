package com.tpn.adbautoenable.esphome;

import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.assertClosed;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.connect;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.freeRange;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.read;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.send;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.waitUntil;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.tpn.adbautoenable.esphome.noise.NoiseFrameReader;
import com.tpn.adbautoenable.esphome.noise.NoiseFrames;
import com.tpn.adbautoenable.esphome.noise.NoiseReject;
import com.tpn.adbautoenable.esphome.protocol.EntityMessages;
import com.tpn.adbautoenable.esphome.protocol.MessageIds;
import com.tpn.adbautoenable.esphome.protocol.Messages;
import com.tpn.adbautoenable.esphome.protocol.PlainFrames;

import org.junit.After;
import org.junit.Test;

import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** The encrypted connection, with real sockets, a fake state source and a test client. */
public class EsphomeNoiseTest {
    private static final EsphomeIdentity IDENTITY =
            new EsphomeIdentity("adb-auto-enable-a1b2c3", "02:00:00:AB:CD:EF");
    private static final DeviceDetails DETAILS = new DeviceDetails("Test TV", "Acme", "ADB Auto Enable");
    private static final byte[] KEY = new byte[32];

    static {
        for (int i = 0; i < KEY.length; i++) {
            KEY[i] = (byte) (i + 1);
        }
    }

    private final List<EsphomeServer> servers = new ArrayList<>();
    private final List<NoiseTestClient> noiseClients = new ArrayList<>();
    private final List<Socket> sockets = new ArrayList<>();

    @After public void tearDown() {
        for (NoiseTestClient client : noiseClients) {
            client.close();
        }
        for (Socket socket : sockets) {
            EsphomeTestSupport.close(socket);
        }
        for (EsphomeServer server : servers) {
            server.stop();
        }
    }

    private EsphomeServer newServer(FakeAdbState state, boolean plaintext, Supplier<byte[]> key)
            throws Exception {
        EsphomeServer server = new EsphomeServer(IDENTITY, DETAILS, plaintext, EsphomeLog.NONE, state)
                .withPorts(freeRange(3), 3)
                .withTickMs(50);
        if (key != null) {
            server.withNoiseKey(key);
        }
        servers.add(server);
        server.start();
        return server;
    }

    private EsphomeServer encryptedServer(FakeAdbState state) throws Exception {
        return newServer(state, false, () -> KEY.clone());
    }

    private NoiseTestClient client(EsphomeServer server, byte[] key, byte[] hello) throws Exception {
        NoiseTestClient client = new NoiseTestClient(server.getPort(), key, hello);
        noiseClients.add(client);
        return client;
    }

    /** A client that is through the handshake and has said hello. */
    private NoiseTestClient helloed(EsphomeServer server) throws Exception {
        NoiseTestClient client = client(server, KEY, new byte[0]);
        assertTrue(client.handshake());
        client.send(new Messages.HelloRequest("test", 1, 10));
        PlainFrames.Frame reply = client.read();
        assertNotNull(reply);
        assertEquals(MessageIds.HELLO_RESPONSE, reply.type);
        return client;
    }

    private static PlainFrames.Frame readUntil(NoiseTestClient client, int type) {
        while (true) {
            PlainFrames.Frame frame = client.read();
            assertNotNull("the server closed the connection", frame);
            if (frame.type == type) {
                return frame;
            }
        }
    }

    private static byte[] wrongKey() {
        byte[] other = KEY.clone();
        other[0] = 99;
        return other;
    }

    @Test public void anEncryptedClientDoesTheWholeConversation() throws Exception {
        FakeAdbState state = new FakeAdbState();
        EsphomeServer server = encryptedServer(state);
        NoiseTestClient client = client(server, KEY, new byte[0]);
        assertTrue(client.handshake());
        assertArrayEquals(NoiseFrames.serverHello(IDENTITY.name, IDENTITY.mac), client.serverHello);

        client.send(new Messages.HelloRequest("test", 1, 10));
        PlainFrames.Frame helloFrame = client.read();
        assertEquals(MessageIds.HELLO_RESPONSE, helloFrame.type);
        assertEquals(IDENTITY.name, Messages.HelloResponse.decode(helloFrame.payload).name);

        client.send(new Messages.Empty(MessageIds.DEVICE_INFO_REQUEST));
        Messages.DeviceInfoResponse info =
                Messages.DeviceInfoResponse.decode(readUntil(client, MessageIds.DEVICE_INFO_RESPONSE).payload);
        assertEquals(IDENTITY.mac, info.macAddress);
        assertTrue(info.apiEncryptionSupported);

        client.send(new Messages.Empty(MessageIds.PING_REQUEST));
        readUntil(client, MessageIds.PING_RESPONSE);

        client.send(new Messages.Empty(MessageIds.LIST_ENTITIES_REQUEST));
        int listed = 0;
        while (readUntil(client, MessageIds.LIST_ENTITIES_DONE_RESPONSE) == null) {
            listed++;
        }

        client.send(new Messages.Empty(MessageIds.SUBSCRIBE_STATES_REQUEST));
        for (int i = 0; i < 15; i++) {
            assertNotNull(client.read());
        }
        client.send(new EntityMessages.ButtonCommand(EntityCatalog.byObjectId(EntityCatalog.RUN_SETUP).key, 0));
        client.send(new Messages.Empty(MessageIds.PING_REQUEST));
        readUntil(client, MessageIds.PING_RESPONSE);
        assertEquals(1, state.runSetupCalls.get());

        state.paired = Boolean.FALSE;
        PlainFrames.Frame pushed = readUntil(client, MessageIds.BINARY_SENSOR_STATE_RESPONSE);
        assertNotNull(pushed);
        assertEquals(0, listed);
    }

    @Test public void theListOfAnEncryptedClientHasEverySixteenEntities() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient client = helloed(server);
        client.send(new Messages.Empty(MessageIds.LIST_ENTITIES_REQUEST));
        int count = 0;
        while (true) {
            PlainFrames.Frame frame = client.read();
            assertNotNull(frame);
            if (frame.type == MessageIds.LIST_ENTITIES_DONE_RESPONSE) {
                break;
            }
            count++;
        }
        assertEquals(16, count);
    }

    @Test public void aClientHelloOfAnySizeIsPartOfThePrologue() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient client = client(server, KEY, new byte[] {1, 2, 3, 4, 5});
        assertTrue(client.handshake());
    }

    @Test public void aPrologueThatDoesNotMatchTheClientHelloFailsWithTheMacText() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient client = new NoiseTestClient(server.getPort(), KEY, new byte[] {1, 2, 3},
                new byte[] {9, 9, 9});
        noiseClients.add(client);
        assertFalse(client.handshake());
        assertEquals(NoiseReject.MAC_FAILURE, client.rejectReason);
    }

    @Test public void aWrongKeyGetsTheMacFailureTextAndIsClosed() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient client = client(server, wrongKey(), new byte[0]);
        assertFalse(client.handshake());
        assertEquals(NoiseReject.MAC_FAILURE, client.rejectReason);
        assertTrue(client.closedByServer());
        waitUntil(() -> server.clientCount() == 0);
        assertTrue(server.isRunning());
    }

    @Test public void plaintextIsRefusedWithTheBadIndicatorTextWhenItIsNotAllowed() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        Socket socket = connect(server.getPort());
        sockets.add(socket);
        send(socket, new Messages.HelloRequest("test", 1, 10));
        NoiseFrameReader frames = new NoiseFrameReader(socket.getInputStream());
        byte[] reject = frames.read(1024, null);
        assertNotNull(reject);
        assertEquals(1, reject[0]);
        assertEquals(NoiseReject.BAD_INDICATOR,
                new String(reject, 1, reject.length - 1, StandardCharsets.US_ASCII));
        assertNull(frames.read(1024, null));
    }

    @Test public void anEncryptedClientWorksWhenPlaintextIsNotAllowed() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        helloed(server);
    }

    @Test public void plaintextAndEncryptedClientsWorkOnTheSameServerWhenPlaintextIsAllowed() throws Exception {
        EsphomeServer server = newServer(new FakeAdbState(), true, () -> KEY.clone());
        Socket socket = connect(server.getPort());
        sockets.add(socket);
        send(socket, new Messages.HelloRequest("test", 1, 10));
        PlainFrames.Frame reply = read(socket);
        assertNotNull(reply);
        assertEquals(MessageIds.HELLO_RESPONSE, reply.type);
        helloed(server);
        waitUntil(() -> server.clientCount() == 2);
    }

    @Test public void withoutAKeyNoClientCanUseEncryption() throws Exception {
        EsphomeServer server = newServer(new FakeAdbState(), true, null);
        NoiseTestClient client = client(server, KEY, new byte[0]);
        assertFalse(client.handshake());
        assertNull(client.rejectReason);
        assertTrue(client.closedByServer());
    }

    @Test public void anAllZeroKeyAKeyOfTheWrongSizeAndASupplierThatThrowsAreNoKey() throws Exception {
        List<Supplier<byte[]>> unusable = new ArrayList<>();
        unusable.add(() -> new byte[32]);
        unusable.add(() -> new byte[31]);
        unusable.add(() -> null);
        unusable.add(() -> {
            throw new IllegalStateException("no key");
        });
        for (Supplier<byte[]> supplier : unusable) {
            EsphomeServer server = newServer(new FakeAdbState(), false, supplier);
            NoiseTestClient client = client(server, KEY, new byte[0]);
            assertFalse(client.handshake());
            assertNull(client.rejectReason);
            assertTrue(client.closedByServer());
        }
    }

    @Test public void theServerWipesTheKeyItWasGiven() throws Exception {
        final byte[][] given = new byte[1][];
        EsphomeServer server = newServer(new FakeAdbState(), false, () -> {
            given[0] = KEY.clone();
            return given[0];
        });
        NoiseTestClient client = client(server, KEY, new byte[0]);
        assertTrue(client.handshake());
        waitUntil(() -> given[0] != null && java.util.Arrays.equals(given[0], new byte[32]));
    }

    @Test public void aStatusByteThatIsNotZeroGetsTheBadStatusText() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient client = client(server, KEY, new byte[0]);
        client.sendRaw(NoiseFrames.frame(new byte[0]));
        assertNotNull(client.reader.read(1024, null));
        client.sendRaw(NoiseFrames.frame(new byte[] {1, 2, 3}));
        assertEquals(NoiseReject.BAD_STATUS, client.readReject());
        assertTrue(client.closedByServer());
    }

    @Test public void anEmptyHandshakeMessageGetsTheEmptyText() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient client = client(server, KEY, new byte[0]);
        client.sendRaw(NoiseFrames.frame(new byte[0]));
        assertNotNull(client.reader.read(1024, null));
        client.sendRaw(NoiseFrames.frame(new byte[0]));
        assertEquals(NoiseReject.EMPTY, client.readReject());
    }

    @Test public void aHandshakeMessageThatIsTooShortGetsTheBadLengthText() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient client = client(server, KEY, new byte[0]);
        client.sendRaw(NoiseFrames.frame(new byte[0]));
        assertNotNull(client.reader.read(1024, null));
        client.sendRaw(NoiseFrames.frame(new byte[] {0, 1, 2, 3}));
        assertEquals(NoiseReject.BAD_LENGTH, client.readReject());
    }

    @Test public void aHandshakeFrameOverTheLimitGetsTheBadLengthText() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient bigHello = client(server, KEY, new byte[0]);
        bigHello.sendRaw(NoiseFrames.frame(new byte[129]));
        assertEquals(NoiseReject.BAD_LENGTH, bigHello.readReject());

        NoiseTestClient bigMessage = client(server, KEY, new byte[0]);
        bigMessage.sendRaw(NoiseFrames.frame(new byte[0]));
        assertNotNull(bigMessage.reader.read(1024, null));
        bigMessage.sendRaw(NoiseFrames.frame(new byte[129]));
        assertEquals(NoiseReject.BAD_LENGTH, bigMessage.readReject());
    }

    @Test public void aFirstByteThatIsNeitherFrameIndicatorClosesTheConnectionWithoutAnAnswer() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        Socket socket = connect(server.getPort());
        sockets.add(socket);
        socket.getOutputStream().write(new byte[] {0x02, 0x00, 0x00});
        assertClosed(socket);
    }

    @Test public void aFrameThatCannotBeDecryptedClosesTheConnection() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient client = helloed(server);
        byte[] garbage = new byte[40];
        garbage[0] = 7;
        client.sendRaw(NoiseFrames.frame(garbage));
        assertTrue(client.closedByServer());
        waitUntil(() -> server.clientCount() == 0);
    }

    @Test public void aMessageLongerThanItsFrameClosesTheConnection() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient client = helloed(server);
        byte[] plain = {0, 7, 0, 9, 1};
        client.sendRaw(NoiseFrames.frame(client.transport.encrypt(plain)));
        assertTrue(client.closedByServer());
    }

    @Test public void aFirstEncryptedMessageThatIsNotAHelloClosesTheConnection() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient client = client(server, KEY, new byte[0]);
        assertTrue(client.handshake());
        client.send(new Messages.Empty(MessageIds.PING_REQUEST));
        assertTrue(client.closedByServer());
    }

    @Test public void aSecondHelloOverEncryptionClosesTheConnection() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient client = helloed(server);
        client.send(new Messages.HelloRequest("again", 1, 10));
        assertTrue(client.closedByServer());
    }

    @Test public void disconnectClientsClosesAnEncryptedClientAndTheServerKeepsListening() throws Exception {
        EsphomeServer server = encryptedServer(new FakeAdbState());
        NoiseTestClient client = helloed(server);
        waitUntil(() -> server.clientCount() == 1);
        server.disconnectClients();
        assertTrue(client.closedByServer());
        waitUntil(() -> server.clientCount() == 0);
        assertTrue(server.isRunning());
        NoiseTestClient again = helloed(server);
        again.send(new Messages.Empty(MessageIds.PING_REQUEST));
        readUntil(again, MessageIds.PING_RESPONSE);
    }

    @Test public void aServerWithAKeyReportsThatItSupportsEncryption() throws Exception {
        EsphomeServer server = newServer(new FakeAdbState(), true, () -> KEY.clone());
        Socket socket = connect(server.getPort());
        sockets.add(socket);
        send(socket, new Messages.HelloRequest("test", 1, 10));
        assertNotNull(read(socket));
        send(socket, new Messages.Empty(MessageIds.DEVICE_INFO_REQUEST));
        PlainFrames.Frame frame = read(socket);
        assertEquals(MessageIds.DEVICE_INFO_RESPONSE, frame.type);
        assertTrue(Messages.DeviceInfoResponse.decode(frame.payload).apiEncryptionSupported);
    }
}
