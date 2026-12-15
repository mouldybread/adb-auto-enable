package com.tpn.adbautoenable.esphome.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Reads protobuf fields from one message. Strict: a number longer than 10 bytes or over 64
 * bits, a field cut short, a length past the end of the message, a group, a bad wire type and
 * text that is not valid UTF-8 are all refused. Unknown fields can be skipped. No Android
 * classes.
 */
public final class ProtoReader {
    private final byte[] buf;
    private int pos;
    private int wireType = -1;

    public ProtoReader(byte[] data) {
        this.buf = data;
    }

    public boolean hasNext() {
        return pos < buf.length;
    }

    /** The wire type of the field that nextField() returned last. */
    public int wireType() {
        return wireType;
    }

    /** Reads the next field tag and returns the field number. */
    public int nextField() throws ProtocolException {
        long tag = readVarint();
        if (tag < 0 || tag > 0xFFFFFFFFL) {
            throw new ProtocolException("field tag does not fit 32 bits");
        }
        long field = tag >>> 3;
        int wire = (int) (tag & 7);
        if (field == 0 || field > ProtoWriter.MAX_FIELD_NUMBER) {
            throw new ProtocolException("bad field number");
        }
        if (wire == 3 || wire == 4) {
            throw new ProtocolException("groups are not supported");
        }
        if (wire > 5) {
            throw new ProtocolException("bad wire type " + wire);
        }
        wireType = wire;
        return (int) field;
    }

    /** A varint as an unsigned 64-bit number: the bits come back in a long. */
    public long readVarint() throws ProtocolException {
        long result = 0;
        for (int shift = 0; ; shift += 7) {
            if (pos >= buf.length) {
                throw new ProtocolException("number cut short");
            }
            int b = buf[pos++] & 0xFF;
            if (shift == 63) {
                if ((b & 0xFE) != 0) {
                    throw new ProtocolException("number is longer than 64 bits");
                }
                return result | ((long) b << 63);
            }
            result |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return result;
            }
        }
    }

    public long readUint32() throws ProtocolException {
        long value = readVarint();
        if (value < 0 || value > 0xFFFFFFFFL) {
            throw new ProtocolException("number does not fit 32 bits");
        }
        return value;
    }

    public boolean readBool() throws ProtocolException {
        return readVarint() != 0;
    }

    public int readFixed32() throws ProtocolException {
        requireBytes(4);
        int value = (buf[pos] & 0xFF)
                | ((buf[pos + 1] & 0xFF) << 8)
                | ((buf[pos + 2] & 0xFF) << 16)
                | ((buf[pos + 3] & 0xFF) << 24);
        pos += 4;
        return value;
    }

    public float readFloat() throws ProtocolException {
        return Float.intBitsToFloat(readFixed32());
    }

    public String readString(int maxBytes) throws ProtocolException {
        int length = readLength();
        if (length > maxBytes) {
            throw new ProtocolException("string is " + length + " bytes, the limit is " + maxBytes);
        }
        String text = decodeUtf8(buf, pos, length);
        pos += length;
        return text;
    }

    /** Skips the field that nextField() returned last, whatever its type. */
    public void skip() throws ProtocolException {
        switch (wireType) {
            case ProtoWriter.WIRE_VARINT:
                readVarint();
                break;
            case ProtoWriter.WIRE_FIXED64:
                requireBytes(8);
                pos += 8;
                break;
            case ProtoWriter.WIRE_LENGTH_DELIMITED: {
                // Read the length first: in "pos += readLength()" Java takes the old value of pos
                // before the call, which would drop the bytes of the length itself.
                int length = readLength();
                pos += length;
                break;
            }
            case ProtoWriter.WIRE_FIXED32:
                requireBytes(4);
                pos += 4;
                break;
            default:
                throw new ProtocolException("no field to skip");
        }
    }

    private int readLength() throws ProtocolException {
        long length = readVarint();
        if (length < 0 || length > buf.length - pos) {
            throw new ProtocolException("field is longer than the message");
        }
        return (int) length;
    }

    private void requireBytes(int count) throws ProtocolException {
        if (buf.length - pos < count) {
            throw new ProtocolException("field cut short");
        }
    }

    private static String decodeUtf8(byte[] data, int offset, int length) throws ProtocolException {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data, offset, length))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new ProtocolException("text is not valid UTF-8");
        }
    }
}
