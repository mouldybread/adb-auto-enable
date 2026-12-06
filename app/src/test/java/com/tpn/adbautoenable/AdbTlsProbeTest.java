package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.DataInputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public class AdbTlsProbeTest {
    private static final int CNXN = 0x4e584e43;
    private static final int AUTH = 0x48545541;
    private static final int STLS = 0x534c5453;

    private interface Peer { void serve(Socket client) throws Exception; }

    private static boolean probe(Peer peer) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Thread thread = new Thread(() -> {
                try (Socket client = server.accept()) {
                    peer.serve(client);
                } catch (Exception ignored) {
                }
            });
            thread.setDaemon(true);
            thread.start();
            return new AdbTlsProbe().isAdb(new AdbEndpoint("127.0.0.1", server.getLocalPort()));
        }
    }

    private static byte[] readRequest(Socket client) throws Exception {
        DataInputStream in = new DataInputStream(client.getInputStream());
        byte[] header = new byte[24];
        in.readFully(header);
        int length = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(12);
        byte[] request = new byte[24 + length];
        System.arraycopy(header, 0, request, 0, 24);
        in.readFully(request, 24, length);
        return request;
    }

    private static byte[] header(int command, int magic) {
        return ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(command).putInt(0x01000000).putInt(0).putInt(0).putInt(0).putInt(magic)
                .array();
    }

    @Test public void tlsReplyIsWirelessAdb() throws Exception {
        assertTrue(probe(client -> {
            readRequest(client);
            client.getOutputStream().write(header(STLS, ~STLS));
            client.getOutputStream().flush();
        }));
    }

    @Test public void authReplyIsNotWirelessAdb() throws Exception {
        assertFalse(probe(client -> {
            readRequest(client);
            client.getOutputStream().write(header(AUTH, ~AUTH));
            client.getOutputStream().flush();
        }));
    }

    @Test public void wrongMagicIsRejected() throws Exception {
        assertFalse(probe(client -> {
            readRequest(client);
            client.getOutputStream().write(header(STLS, 0));
            client.getOutputStream().flush();
        }));
    }

    @Test public void garbageIsRejected() throws Exception {
        assertFalse(probe(client -> {
            readRequest(client);
            byte[] junk = new byte[24];
            java.util.Arrays.fill(junk, (byte) 'x');
            client.getOutputStream().write(junk);
            client.getOutputStream().flush();
        }));
    }

    @Test public void truncatedReplyIsRejected() throws Exception {
        assertFalse(probe(client -> {
            readRequest(client);
            client.getOutputStream().write(new byte[10]);
            client.getOutputStream().flush();
        }));
    }

    @Test public void silentPeerIsRejected() throws Exception {
        assertFalse(probe(client -> {
            readRequest(client);
            Thread.sleep(3000);
        }));
    }

    @Test public void closedPortIsRejected() throws Exception {
        int port;
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = server.getLocalPort();
        }
        assertFalse(new AdbTlsProbe().isAdb(new AdbEndpoint("127.0.0.1", port)));
    }

    @Test public void sendsWellFormedConnectRequest() throws Exception {
        AtomicReference<byte[]> seen = new AtomicReference<>();
        assertTrue(probe(client -> {
            seen.set(readRequest(client));
            client.getOutputStream().write(header(STLS, ~STLS));
            client.getOutputStream().flush();
        }));
        byte[] request = seen.get();
        ByteBuffer words = ByteBuffer.wrap(request).order(ByteOrder.LITTLE_ENDIAN);
        int checksum = 0;
        for (int i = 24; i < request.length; i++) checksum += request[i] & 0xff;
        assertEquals(CNXN, words.getInt(0));
        assertEquals(7, words.getInt(12));
        assertEquals(checksum, words.getInt(16));
        assertEquals(~CNXN, words.getInt(20));
        assertEquals(31, request.length);
    }
}
