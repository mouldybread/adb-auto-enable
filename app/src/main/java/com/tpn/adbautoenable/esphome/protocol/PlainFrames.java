package com.tpn.adbautoenable.esphome.protocol;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * The plaintext ESPHome frame: a zero byte, the payload size as a varint (the type is not part
 * of it), the message type as a varint, then the payload. The payload is limited to 64 KiB and
 * the type to 16 bits (both are our limits, set before anything is allocated). A stream that
 * ends between two frames is a clean end; one that ends inside a frame is refused. No Android
 * classes.
 */
public final class PlainFrames {
    public static final int MAX_PAYLOAD = 64 * 1024;
    public static final int MAX_TYPE = 0xFFFF;

    private PlainFrames() {}

    public static final class Frame {
        public final int type;
        public final byte[] payload;

        public Frame(int type, byte[] payload) {
            this.type = type;
            this.payload = payload;
        }
    }

    public static byte[] encode(int type, byte[] payload) throws ProtocolException {
        if (type < 0 || type > MAX_TYPE) {
            throw new ProtocolException("message type " + type + " is out of range");
        }
        if (payload.length > MAX_PAYLOAD) {
            throw new ProtocolException("payload is " + payload.length + " bytes, the limit is "
                    + MAX_PAYLOAD);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(payload.length + 11);
        out.write(0);
        ProtoWriter.writeVarint(out, payload.length);
        ProtoWriter.writeVarint(out, type);
        out.write(payload, 0, payload.length);
        return out.toByteArray();
    }

    /** Reads one frame, or returns null when the stream ends cleanly before a frame. */
    public static Frame read(InputStream in) throws IOException {
        int indicator = in.read();
        if (indicator < 0) {
            return null;
        }
        if (indicator != 0) {
            throw new ProtocolException("bad indicator byte");
        }
        long size = readVarint32(in);
        if (size > MAX_PAYLOAD) {
            throw new ProtocolException("payload is " + size + " bytes, the limit is " + MAX_PAYLOAD);
        }
        long type = readVarint32(in);
        if (type > MAX_TYPE) {
            throw new ProtocolException("message type " + type + " is out of range");
        }
        byte[] payload = new byte[(int) size];
        int offset = 0;
        while (offset < payload.length) {
            int count = in.read(payload, offset, payload.length - offset);
            if (count < 0) {
                throw new ProtocolException("frame cut short");
            }
            offset += count;
        }
        return new Frame((int) type, payload);
    }

    private static long readVarint32(InputStream in) throws IOException {
        long result = 0;
        for (int i = 0; i < 5; i++) {
            int b = in.read();
            if (b < 0) {
                throw new ProtocolException("frame cut short");
            }
            if (i == 4 && (b & 0xF0) != 0) {
                throw new ProtocolException("number does not fit 32 bits");
            }
            result |= (long) (b & 0x7F) << (7 * i);
            if ((b & 0x80) == 0) {
                return result;
            }
        }
        throw new ProtocolException("number does not fit 32 bits");
    }
}
