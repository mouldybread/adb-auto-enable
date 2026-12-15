package com.tpn.adbautoenable.esphome.protocol;

import static com.tpn.adbautoenable.esphome.protocol.TestBytes.assertRefused;
import static com.tpn.adbautoenable.esphome.protocol.TestBytes.hex;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

import org.junit.Test;

public class PlainFramesTest {
    private static InputStream stream(String hexText) {
        return new ByteArrayInputStream(hex(hexText));
    }

    /** Gives one byte for every read, like a slow socket. */
    private static final class OneByteStream extends InputStream {
        private final byte[] data;
        private int pos;

        OneByteStream(byte[] data) {
            this.data = data;
        }

        @Override public int read() {
            return pos < data.length ? data[pos++] & 0xFF : -1;
        }

        @Override public int read(byte[] b, int off, int len) {
            if (len == 0) {
                return 0;
            }
            int value = read();
            if (value < 0) {
                return -1;
            }
            b[off] = (byte) value;
            return 1;
        }
    }

    @Test public void encodesAnEmptyPing() throws Exception {
        assertArrayEquals(hex("00 00 07"), PlainFrames.encode(MessageIds.PING_REQUEST, new byte[0]));
    }

    @Test public void encodesAHelloRequest() throws Exception {
        assertArrayEquals(hex("00 08 01 0a 02 48 41 10 01 18 0a"),
                PlainFrames.encode(1, hex("0a 02 48 41 10 01 18 0a")));
    }

    @Test public void writesASizeOverSevenBitsAsTwoBytes() throws Exception {
        byte[] frame = PlainFrames.encode(10, new byte[300]);
        assertEquals(304, frame.length);
        assertArrayEquals(hex("00 ac 02 0a"), java.util.Arrays.copyOf(frame, 4));
    }

    @Test public void readsFramesOneAfterTheOther() throws Exception {
        InputStream in = stream("00 00 07 00 08 01 0a 02 48 41 10 01 18 0a");
        PlainFrames.Frame ping = PlainFrames.read(in);
        assertEquals(7, ping.type);
        assertEquals(0, ping.payload.length);
        PlainFrames.Frame hello = PlainFrames.read(in);
        assertEquals(1, hello.type);
        assertArrayEquals(hex("0a 02 48 41 10 01 18 0a"), hello.payload);
        assertNull(PlainFrames.read(in));
    }

    @Test public void readsAFrameThatArrivesOneByteAtATime() throws Exception {
        InputStream in = new OneByteStream(hex("00 08 01 0a 02 48 41 10 01 18 0a"));
        PlainFrames.Frame hello = PlainFrames.read(in);
        assertNotNull(hello);
        assertEquals(1, hello.type);
        assertEquals(8, hello.payload.length);
    }

    @Test public void anEmptyStreamIsACleanEnd() throws Exception {
        assertNull(PlainFrames.read(stream("")));
    }

    @Test public void refusesABadIndicatorByte() {
        assertRefused(() -> PlainFrames.read(stream("01 00 07")));
    }

    @Test public void refusesAFrameCutShort() {
        assertRefused(() -> PlainFrames.read(stream("00")));
        assertRefused(() -> PlainFrames.read(stream("00 05")));
        assertRefused(() -> PlainFrames.read(stream("00 05 01 aa")));
    }

    @Test public void refusesAPayloadOverTheLimitBeforeReadingIt() throws Exception {
        assertRefused(() -> PlainFrames.read(stream("00 81 80 04 07")));
        // 65536 bytes need a 3-byte size, so the frame is 1 + 3 + 1 + 65536 bytes.
        assertEquals(65541, PlainFrames.encode(1, new byte[PlainFrames.MAX_PAYLOAD]).length);
        assertRefused(() -> PlainFrames.encode(1, new byte[PlainFrames.MAX_PAYLOAD + 1]));
    }

    @Test public void refusesANumberThatDoesNotFitThirtyTwoBits() {
        assertRefused(() -> PlainFrames.read(stream("00 ff ff ff ff 1f 07")));
        assertRefused(() -> PlainFrames.read(stream("00 80 80 80 80 80 01 07")));
    }

    @Test public void refusesAMessageTypeOverSixteenBits() {
        assertRefused(() -> PlainFrames.read(stream("00 00 80 80 04")));
        assertRefused(() -> PlainFrames.encode(65536, new byte[0]));
    }
}
