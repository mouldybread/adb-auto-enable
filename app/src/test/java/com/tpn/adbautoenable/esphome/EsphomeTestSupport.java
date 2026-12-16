package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import com.tpn.adbautoenable.esphome.protocol.Message;
import com.tpn.adbautoenable.esphome.protocol.PlainFrames;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.BooleanSupplier;

final class EsphomeTestSupport {
    private EsphomeTestSupport() {}

    /** The first port of a range of count ports that can all be bound at the same time. */
    static int freeRange(int count) throws IOException {
        Random random = new Random();
        for (int attempt = 0; attempt < 50; attempt++) {
            int base = 20000 + random.nextInt(20000);
            List<ServerSocket> held = new ArrayList<>();
            try {
                for (int i = 0; i < count; i++) {
                    held.add(hold(base + i));
                }
                return base;
            } catch (IOException e) {
                // try another range
            } finally {
                for (ServerSocket socket : held) {
                    close(socket);
                }
            }
        }
        throw new IOException("no free port range");
    }

    static ServerSocket hold(int port) throws IOException {
        ServerSocket socket = new ServerSocket();
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(port));
            return socket;
        } catch (IOException e) {
            close(socket);
            throw e;
        }
    }

    static Socket connect(int port) throws IOException {
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress("127.0.0.1", port), 3000);
        socket.setSoTimeout(5000);
        return socket;
    }

    static void send(Socket socket, Message message) throws IOException {
        socket.getOutputStream().write(PlainFrames.encode(message.id(), message.encode()));
        socket.getOutputStream().flush();
    }

    static PlainFrames.Frame read(Socket socket) throws IOException {
        return PlainFrames.read(socket.getInputStream());
    }

    /** The server must close the connection without sending anything more. */
    static void assertClosed(Socket socket) {
        try {
            assertNull("expected the server to close the connection", read(socket));
        } catch (SocketTimeoutException e) {
            fail("the connection is still open");
        } catch (IOException e) {
            // closed with a reset
        }
    }

    static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + 5000L * 1000000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                fail("the condition did not become true within 5 seconds");
            }
            Thread.sleep(20);
        }
    }

    static void close(Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException ignored) {
            // nothing to do
        }
    }
}
