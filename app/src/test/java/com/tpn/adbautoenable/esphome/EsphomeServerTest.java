package com.tpn.adbautoenable.esphome;

import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.assertClosed;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.connect;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.freeRange;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.hold;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.read;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.send;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.tpn.adbautoenable.esphome.protocol.MessageIds;
import com.tpn.adbautoenable.esphome.protocol.Messages;
import com.tpn.adbautoenable.esphome.protocol.PlainFrames;

import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Test;

public class EsphomeServerTest {
    private static final EsphomeIdentity IDENTITY =
            new EsphomeIdentity("adb-auto-enable-a1b2c3", "02:00:00:AB:CD:EF");
    private static final DeviceDetails DETAILS = new DeviceDetails("Test TV", "Acme", "ADB Auto Enable");

    private final List<EsphomeServer> servers = new ArrayList<>();
    private final List<Socket> sockets = new ArrayList<>();
    private final List<ServerSocket> held = new ArrayList<>();

    @After public void tearDown() {
        for (Socket socket : sockets) {
            EsphomeTestSupport.close(socket);
        }
        for (EsphomeServer server : servers) {
            server.stop();
        }
        for (ServerSocket socket : held) {
            EsphomeTestSupport.close(socket);
        }
    }

    private EsphomeServer newServer(int base, int count, boolean plaintext) {
        EsphomeServer server = new EsphomeServer(IDENTITY, DETAILS, plaintext, EsphomeLog.NONE)
                .withPorts(base, count);
        servers.add(server);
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

    @Test public void answersTheHandshakeAndTheBaseMessages() throws Exception {
        EsphomeServer server = newServer(freeRange(3), 3, true);
        server.start();
        assertTrue(server.isRunning());

        Socket socket = connect(server.getPort());
        sockets.add(socket);
        send(socket, new Messages.HelloRequest("test", 1, 10));
        PlainFrames.Frame helloFrame = read(socket);
        assertEquals(MessageIds.HELLO_RESPONSE, helloFrame.type);
        Messages.HelloResponse hello = Messages.HelloResponse.decode(helloFrame.payload);
        assertEquals(1, hello.apiVersionMajor);
        assertEquals(19, hello.apiVersionMinor);
        assertEquals(EsphomeServer.SERVER_INFO, hello.serverInfo);
        assertEquals(IDENTITY.name, hello.name);

        send(socket, new Messages.Empty(MessageIds.DEVICE_INFO_REQUEST));
        PlainFrames.Frame infoFrame = read(socket);
        assertEquals(MessageIds.DEVICE_INFO_RESPONSE, infoFrame.type);
        Messages.DeviceInfoResponse info = Messages.DeviceInfoResponse.decode(infoFrame.payload);
        assertEquals(IDENTITY.name, info.name);
        assertEquals(IDENTITY.mac, info.macAddress);
        assertEquals(EsphomeServer.ESPHOME_VERSION, info.esphomeVersion);
        assertEquals("Test TV", info.model);
        assertEquals("Acme", info.manufacturer);
        assertEquals("ADB Auto Enable", info.friendlyName);
        assertFalse(info.apiEncryptionSupported);

        send(socket, new Messages.Empty(MessageIds.PING_REQUEST));
        expectType(socket, MessageIds.PING_RESPONSE);

        send(socket, new Messages.Empty(MessageIds.SUBSCRIBE_STATES_REQUEST));
        send(socket, new Messages.Empty(MessageIds.LIST_ENTITIES_REQUEST));
        expectType(socket, MessageIds.LIST_ENTITIES_DONE_RESPONSE);

        send(socket, new Messages.Empty(MessageIds.DEVICE_CAPABILITIES_REQUEST));
        expectType(socket, MessageIds.DEVICE_CAPABILITIES_RESPONSE);

        socket.getOutputStream().write(PlainFrames.encode(1234, new byte[] {0x0a, 0x01, 0x70}));
        send(socket, new Messages.Empty(MessageIds.PING_REQUEST));
        expectType(socket, MessageIds.PING_RESPONSE);

        waitUntil(() -> server.clientCount() == 1);
        send(socket, new Messages.DisconnectRequest(0));
        expectType(socket, MessageIds.DISCONNECT_RESPONSE);
        assertNull(read(socket));
        waitUntil(() -> server.clientCount() == 0);
    }

    @Test public void aFirstMessageThatIsNotAHelloClosesTheConnection() throws Exception {
        EsphomeServer server = newServer(freeRange(3), 3, true);
        server.start();
        Socket socket = connect(server.getPort());
        sockets.add(socket);
        send(socket, new Messages.Empty(MessageIds.PING_REQUEST));
        assertClosed(socket);
    }

    @Test public void aSecondHelloClosesTheConnection() throws Exception {
        EsphomeServer server = newServer(freeRange(3), 3, true);
        server.start();
        Socket socket = helloed(server);
        send(socket, new Messages.HelloRequest("again", 1, 10));
        assertClosed(socket);
    }

    @Test public void aHelloThatIsTooLongClosesTheConnection() throws Exception {
        EsphomeServer server = newServer(freeRange(3), 3, true);
        server.start();
        Socket socket = connect(server.getPort());
        sockets.add(socket);
        byte[] payload = new byte[303];
        payload[0] = 0x0a;
        payload[1] = (byte) 0xAC;
        payload[2] = 0x02;
        Arrays.fill(payload, 3, 303, (byte) 'a');
        socket.getOutputStream().write(PlainFrames.encode(MessageIds.HELLO_REQUEST, payload));
        assertClosed(socket);
    }

    @Test public void aFrameOverTheSizeLimitClosesTheConnection() throws Exception {
        EsphomeServer server = newServer(freeRange(3), 3, true);
        server.start();
        Socket socket = connect(server.getPort());
        sockets.add(socket);
        socket.getOutputStream().write(new byte[] {0x00, (byte) 0x81, (byte) 0x80, 0x04, 0x07});
        assertClosed(socket);
    }

    @Test public void anEncryptedFirstByteClosesTheConnection() throws Exception {
        EsphomeServer server = newServer(freeRange(3), 3, true);
        server.start();
        Socket socket = connect(server.getPort());
        sockets.add(socket);
        socket.getOutputStream().write(new byte[] {0x01, 0x00, 0x00});
        assertClosed(socket);
    }

    @Test public void plaintextIsRefusedWhenItIsNotAllowed() throws Exception {
        EsphomeServer server = newServer(freeRange(3), 3, false);
        server.start();
        Socket socket = connect(server.getPort());
        sockets.add(socket);
        try {
            send(socket, new Messages.HelloRequest("test", 1, 10));
        } catch (java.io.IOException e) {
            // the server was quicker than the write
        }
        assertClosed(socket);
    }

    @Test public void aClientThatSaysNothingIsClosedAfterTheHandshakeTimeout() throws Exception {
        EsphomeServer server = newServer(freeRange(3), 3, true).withTimeouts(300, 5000);
        server.start();
        Socket socket = connect(server.getPort());
        sockets.add(socket);
        assertClosed(socket);
    }

    @Test public void aClientThatGoesQuietIsClosedAfterTheIdleTimeout() throws Exception {
        EsphomeServer server = newServer(freeRange(3), 3, true).withTimeouts(5000, 300);
        server.start();
        Socket socket = helloed(server);
        assertClosed(socket);
    }

    @Test public void refusesClientsOverTheLimit() throws Exception {
        EsphomeServer server = newServer(freeRange(3), 3, true).withMaxClients(2);
        server.start();
        helloed(server);
        helloed(server);
        waitUntil(() -> server.clientCount() == 2);
        Socket third = connect(server.getPort());
        sockets.add(third);
        try {
            send(third, new Messages.HelloRequest("third", 1, 10));
        } catch (java.io.IOException e) {
            // closed before the write
        }
        assertClosed(third);
        assertEquals(2, server.clientCount());
    }

    @Test public void movesToALaterPortWhenThePreferredOneIsHeld() throws Exception {
        int base = freeRange(3);
        held.add(hold(base));
        EsphomeServer server = newServer(base, 3, true);
        server.start();
        assertEquals(base + 1, server.getPort());
        helloed(server);
    }

    @Test public void aSecondServerMovesUpWhileTheFirstKeepsRunning() throws Exception {
        int base = freeRange(3);
        EsphomeServer first = newServer(base, 3, true);
        first.start();
        assertEquals(base, first.getPort());
        EsphomeServer second = newServer(base, 3, true);
        second.start();
        assertEquals(base + 1, second.getPort());
        helloed(first);
        helloed(second);
        assertTrue(first.isRunning());
    }

    @Test public void failsWithAClearErrorWhenEveryPortIsBusy() throws Exception {
        int base = freeRange(3);
        for (int i = 0; i < 3; i++) {
            held.add(hold(base + i));
        }
        EsphomeServer server = newServer(base, 3, true);
        try {
            server.start();
            fail("expected every port to be busy");
        } catch (PortFallback.AllBusyException e) {
            assertTrue(e.getMessage().contains(base + " to " + (base + 2)));
        }
        assertFalse(server.isRunning());
        assertEquals(EsphomeSettings.PREFERRED_PORT, server.getPort());
    }

    @Test public void reportsThePreferredPortBeforeItStarts() {
        EsphomeServer server = newServer(20000, 3, true);
        assertFalse(server.isRunning());
        assertEquals(6053, server.getPort());
    }

    @Test public void stopClosesTheClientsAndFreesThePort() throws Exception {
        EsphomeServer server = newServer(freeRange(3), 3, true);
        server.start();
        Socket socket = helloed(server);
        int port = server.getPort();
        server.stop();
        assertFalse(server.isRunning());
        assertEquals(EsphomeSettings.PREFERRED_PORT, server.getPort());
        assertClosed(socket);
        held.add(hold(port));
    }

    @Test public void aServerCanBeStartedOnlyOnce() throws Exception {
        EsphomeServer server = newServer(freeRange(3), 3, true);
        server.start();
        try {
            server.start();
            fail("expected an IllegalStateException");
        } catch (IllegalStateException expected) {
            // expected
        }
    }
}
