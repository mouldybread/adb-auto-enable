package com.tpn.adbautoenable.esphome;

import com.tpn.adbautoenable.esphome.noise.NoiseException;
import com.tpn.adbautoenable.esphome.noise.NoiseFrameReader;
import com.tpn.adbautoenable.esphome.noise.NoiseFrames;
import com.tpn.adbautoenable.esphome.noise.NoiseTransport;
import com.tpn.adbautoenable.esphome.protocol.PlainFrames;
import com.tpn.adbautoenable.esphome.protocol.ProtocolException;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * An encrypted connection after the handshake. A message is a 16-bit type and a 16-bit size (both
 * big-endian, not varints) and the payload, encrypted as one frame. The message is encrypted and
 * written under one lock, so the counter and the order on the wire agree.
 */
final class NoiseChannel implements FrameChannel {
    private static final int MAC_SIZE = 16;

    private final NoiseFrameReader reader;
    private final OutputStream out;
    private final NoiseTransport transport;

    NoiseChannel(NoiseFrameReader reader, OutputStream out, NoiseTransport transport) {
        this.reader = reader;
        this.out = out;
        this.transport = transport;
    }

    @Override public PlainFrames.Frame read() throws IOException {
        byte[] encrypted = reader.read(NoiseFrames.MAX_DATA_PAYLOAD, null);
        if (encrypted == null) {
            return null;
        }
        byte[] plain = transport.decrypt(encrypted);
        if (plain.length < 4) {
            throw new NoiseException("A message is too short");
        }
        int type = ((plain[0] & 0xFF) << 8) | (plain[1] & 0xFF);
        int size = ((plain[2] & 0xFF) << 8) | (plain[3] & 0xFF);
        if (size > plain.length - 4) {
            throw new NoiseException("A message is longer than its frame");
        }
        return new PlainFrames.Frame(type, Arrays.copyOfRange(plain, 4, 4 + size));
    }

    @Override public void write(int type, byte[] payload) throws IOException {
        if (type < 0 || type > 0xFFFF) {
            throw new ProtocolException("message type " + type + " is out of range");
        }
        if (payload.length + 4 + MAC_SIZE > NoiseFrames.MAX_DATA_PAYLOAD) {
            throw new ProtocolException("payload of " + payload.length + " bytes is over the limit");
        }
        byte[] plain = new byte[4 + payload.length];
        plain[0] = (byte) (type >>> 8);
        plain[1] = (byte) type;
        plain[2] = (byte) (payload.length >>> 8);
        plain[3] = (byte) payload.length;
        System.arraycopy(payload, 0, plain, 4, payload.length);
        synchronized (out) {
            out.write(NoiseFrames.frame(transport.encrypt(plain)));
            out.flush();
        }
    }
}
