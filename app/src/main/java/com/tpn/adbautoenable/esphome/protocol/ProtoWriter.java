package com.tpn.adbautoenable.esphome.protocol;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Writes protobuf fields. Like proto3, a zero number, a false flag and an empty string are not
 * written. Every string has a limit in bytes and is checked before it is written. No Android
 * classes.
 */
public final class ProtoWriter {
    public static final int WIRE_VARINT = 0;
    public static final int WIRE_FIXED64 = 1;
    public static final int WIRE_LENGTH_DELIMITED = 2;
    public static final int WIRE_FIXED32 = 5;
    static final int MAX_FIELD_NUMBER = 536870911;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    /** An unsigned 32-bit number, 0 to 4294967295. */
    public ProtoWriter uint32(int field, long value) {
        checkField(field);
        if (value < 0 || value > 0xFFFFFFFFL) {
            throw new IllegalArgumentException("uint32 out of range");
        }
        if (value != 0) {
            writeTag(field, WIRE_VARINT);
            writeVarint(out, value);
        }
        return this;
    }

    public ProtoWriter bool(int field, boolean value) {
        checkField(field);
        if (value) {
            writeTag(field, WIRE_VARINT);
            out.write(1);
        }
        return this;
    }

    public ProtoWriter fixed32(int field, int value) {
        checkField(field);
        if (value != 0) {
            writeTag(field, WIRE_FIXED32);
            out.write(value & 0xFF);
            out.write((value >>> 8) & 0xFF);
            out.write((value >>> 16) & 0xFF);
            out.write((value >>> 24) & 0xFF);
        }
        return this;
    }

    /** A float is a fixed32 on the wire. Positive zero is not written, negative zero is. */
    public ProtoWriter floatField(int field, float value) {
        return fixed32(field, Float.floatToRawIntBits(value));
    }

    public ProtoWriter string(int field, String value, int maxBytes) throws ProtocolException {
        checkField(field);
        byte[] bytes = encodeUtf8(value == null ? "" : value);
        if (bytes.length > maxBytes) {
            throw new ProtocolException("string field " + field + " is " + bytes.length
                    + " bytes, the limit is " + maxBytes);
        }
        if (bytes.length != 0) {
            writeTag(field, WIRE_LENGTH_DELIMITED);
            writeVarint(out, bytes.length);
            out.write(bytes, 0, bytes.length);
        }
        return this;
    }

    public byte[] toByteArray() {
        return out.toByteArray();
    }

    static void writeVarint(ByteArrayOutputStream stream, long value) {
        long v = value;
        while ((v & ~0x7FL) != 0) {
            stream.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
        stream.write((int) v);
    }

    private void writeTag(int field, int wire) {
        writeVarint(out, ((long) field << 3) | wire);
    }

    private static void checkField(int field) {
        if (field < 1 || field > MAX_FIELD_NUMBER) {
            throw new IllegalArgumentException("bad field number");
        }
    }

    private static byte[] encodeUtf8(String value) throws ProtocolException {
        try {
            ByteBuffer buffer = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(value));
            byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            return bytes;
        } catch (CharacterCodingException e) {
            throw new ProtocolException("text is not valid Unicode");
        }
    }
}
