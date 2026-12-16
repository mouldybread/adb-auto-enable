package com.tpn.adbautoenable.esphome;

import com.tpn.adbautoenable.esphome.noise.NoiseException;
import com.tpn.adbautoenable.esphome.noise.NoiseFrameReader;
import com.tpn.adbautoenable.esphome.noise.NoiseFrames;
import com.tpn.adbautoenable.esphome.noise.NoiseTestSupport.NoiseInitiator;
import com.tpn.adbautoenable.esphome.noise.NoiseTransport;
import com.tpn.adbautoenable.esphome.protocol.Message;
import com.tpn.adbautoenable.esphome.protocol.PlainFrames;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** A client of the encrypted API over a real socket, for server tests. */
final class NoiseTestClient {
    final Socket socket;
    private final OutputStream out;
    final NoiseFrameReader reader;
    private final byte[] key;
    private final byte[] clientHello;
    private final byte[] prologueHello;

    byte[] serverHello;
    String rejectReason;
    NoiseTransport transport;

    NoiseTestClient(int port, byte[] key, byte[] clientHello) throws IOException {
        this(port, key, clientHello, clientHello);
    }

    /** prologueHello is what the client puts in its prologue; it differs from the hello to test a mismatch. */
    NoiseTestClient(int port, byte[] key, byte[] clientHello, byte[] prologueHello) throws IOException {
        this.socket = EsphomeTestSupport.connect(port);
        this.out = socket.getOutputStream();
        this.reader = new NoiseFrameReader(socket.getInputStream());
        this.key = key;
        this.clientHello = clientHello;
        this.prologueHello = prologueHello;
    }

    void sendRaw(byte[] bytes) throws IOException {
        out.write(bytes);
        out.flush();
    }

    /** Runs the handshake. Returns false when the server rejected it or closed the connection. */
    boolean handshake() {
        try {
            sendRaw(NoiseFrames.frame(clientHello));
            serverHello = reader.read(1024, null);
            if (serverHello == null) {
                return false;
            }
            NoiseInitiator initiator = new NoiseInitiator(key, NoiseFrames.prologue(prologueHello));
            byte[] first = initiator.writeMessage();
            byte[] payload = new byte[1 + first.length];
            System.arraycopy(first, 0, payload, 1, first.length);
            sendRaw(NoiseFrames.frame(payload));
            byte[] reply = reader.read(1024, null);
            if (reply == null) {
                return false;
            }
            if (reply[0] != 0) {
                rejectReason = new String(reply, 1, reply.length - 1, StandardCharsets.US_ASCII);
                return false;
            }
            transport = initiator.readMessage(Arrays.copyOfRange(reply, 1, reply.length));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** The reject text of the next frame, or null when the server closed the connection instead. */
    String readReject() {
        try {
            byte[] frame = reader.read(1024, null);
            if (frame == null || frame.length == 0 || frame[0] != 1) {
                return null;
            }
            return new String(frame, 1, frame.length - 1, StandardCharsets.US_ASCII);
        } catch (IOException e) {
            return null;
        }
    }

    void send(Message message) throws IOException {
        sendMessage(message.id(), message.encode());
    }

    void sendMessage(int type, byte[] payload) throws IOException {
        byte[] plain = new byte[4 + payload.length];
        plain[0] = (byte) (type >>> 8);
        plain[1] = (byte) type;
        plain[2] = (byte) (payload.length >>> 8);
        plain[3] = (byte) payload.length;
        System.arraycopy(payload, 0, plain, 4, payload.length);
        sendRaw(NoiseFrames.frame(transport.encrypt(plain)));
    }

    /** The next message, or null when the server closed the connection. */
    PlainFrames.Frame read() {
        try {
            byte[] encrypted = reader.read(NoiseFrames.MAX_DATA_PAYLOAD, null);
            if (encrypted == null) {
                return null;
            }
            byte[] plain = transport.decrypt(encrypted);
            int type = ((plain[0] & 0xFF) << 8) | (plain[1] & 0xFF);
            int size = ((plain[2] & 0xFF) << 8) | (plain[3] & 0xFF);
            return new PlainFrames.Frame(type, Arrays.copyOfRange(plain, 4, 4 + size));
        } catch (NoiseException e) {
            return null;
        } catch (IOException e) {
            return null;
        }
    }

    /** True when the server has closed the connection (nothing more can be read). */
    boolean closedByServer() {
        try {
            return reader.read(1024, null) == null;
        } catch (IOException e) {
            return true;
        }
    }

    void close() {
        EsphomeTestSupport.close(socket);
    }
}
