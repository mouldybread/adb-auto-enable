package com.tpn.adbautoenable.esphome.protocol;

import static com.tpn.adbautoenable.esphome.protocol.TestBytes.assertRefused;
import static com.tpn.adbautoenable.esphome.protocol.TestBytes.hex;
import static com.tpn.adbautoenable.esphome.protocol.TestBytes.repeat;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class ProtoCodecTest {
    @Test public void writesTheProtobufGuideNumberExample() {
        assertArrayEquals(hex("08 96 01"), new ProtoWriter().uint32(1, 150).toByteArray());
    }

    @Test public void writesTheProtobufGuideStringExample() throws Exception {
        assertArrayEquals(hex("12 07 74 65 73 74 69 6e 67"),
                new ProtoWriter().string(2, "testing", 32).toByteArray());
    }

    @Test public void doesNotWriteZeroFalseOrEmpty() throws Exception {
        byte[] out = new ProtoWriter().uint32(1, 0).bool(2, false).string(3, "", 10)
                .fixed32(4, 0).floatField(5, 0f).string(6, null, 10).toByteArray();
        assertEquals(0, out.length);
    }

    @Test public void writesTrueAsOne() {
        assertArrayEquals(hex("10 01"), new ProtoWriter().bool(2, true).toByteArray());
    }

    @Test public void writesAFloatAsLittleEndianFixed32() {
        assertArrayEquals(hex("15 00 00 80 3f"), new ProtoWriter().floatField(2, 1.0f).toByteArray());
    }

    @Test public void writesTheLargestUint32InFiveBytes() {
        assertArrayEquals(hex("08 ff ff ff ff 0f"),
                new ProtoWriter().uint32(1, 4294967295L).toByteArray());
    }

    @Test public void refusesAStringOverTheLimit() {
        assertRefused(() -> new ProtoWriter().string(1, repeat('a', 5), 4));
    }

    @Test public void refusesAnUnpairedSurrogate() {
        assertRefused(() -> new ProtoWriter().string(1, "\uD800", 10));
    }

    @Test public void refusesANumberOutOfRange() {
        try {
            new ProtoWriter().uint32(1, 4294967296L);
            fail("expected an IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test public void readsBackWhatWasWritten() throws Exception {
        byte[] data = new ProtoWriter()
                .uint32(1, 4294967295L)
                .string(2, "h\u00e9llo", 32)
                .bool(3, true)
                .floatField(4, 2.5f)
                .fixed32(5, -2)
                .toByteArray();
        ProtoReader reader = new ProtoReader(data);
        assertEquals(1, reader.nextField());
        assertEquals(ProtoWriter.WIRE_VARINT, reader.wireType());
        assertEquals(4294967295L, reader.readUint32());
        assertEquals(2, reader.nextField());
        assertEquals(ProtoWriter.WIRE_LENGTH_DELIMITED, reader.wireType());
        assertEquals("h\u00e9llo", reader.readString(32));
        assertEquals(3, reader.nextField());
        assertTrue(reader.readBool());
        assertEquals(4, reader.nextField());
        assertEquals(ProtoWriter.WIRE_FIXED32, reader.wireType());
        assertEquals(2.5f, reader.readFloat(), 0f);
        assertEquals(5, reader.nextField());
        assertEquals(-2, reader.readFixed32());
        assertFalse(reader.hasNext());
    }

    @Test public void readsTheLargestSixtyFourBitNumber() throws Exception {
        assertEquals(-1L, new ProtoReader(hex("ff ff ff ff ff ff ff ff ff 01")).readVarint());
    }

    @Test public void refusesAUint32OverThirtyTwoBits() {
        assertRefused(() -> new ProtoReader(hex("ff ff ff ff ff ff ff ff ff 01")).readUint32());
        assertRefused(() -> new ProtoReader(hex("80 80 80 80 10")).readUint32());
    }

    @Test public void refusesANumberLongerThanTenBytes() {
        assertRefused(() -> new ProtoReader(hex("ff ff ff ff ff ff ff ff ff ff 01")).readVarint());
    }

    @Test public void refusesATenthByteAboveOne() {
        assertRefused(() -> new ProtoReader(hex("ff ff ff ff ff ff ff ff ff 02")).readVarint());
    }

    @Test public void refusesANumberCutShort() {
        assertRefused(() -> new ProtoReader(hex("80")).readVarint());
    }

    @Test public void refusesAFixed32CutShort() {
        assertRefused(() -> new ProtoReader(hex("00 00 00")).readFixed32());
    }

    @Test public void skipsUnknownFieldsOfEveryAllowedType() throws Exception {
        ProtoReader reader = new ProtoReader(hex("78 01 82 01 02 61 62 8d 01 00 00 00 00 "
                + "91 01 00 00 00 00 00 00 00 00 08 07"));
        long found = -1;
        while (reader.hasNext()) {
            int field = reader.nextField();
            if (field == 1) {
                found = reader.readUint32();
            } else {
                reader.skip();
            }
        }
        assertEquals(7, found);
    }

    @Test public void refusesAGroupABadWireTypeAndFieldZero() {
        assertRefused(() -> new ProtoReader(hex("0b")).nextField());
        assertRefused(() -> new ProtoReader(hex("0c")).nextField());
        assertRefused(() -> new ProtoReader(hex("0e")).nextField());
        assertRefused(() -> new ProtoReader(hex("00")).nextField());
    }

    @Test public void refusesATagThatDoesNotFitThirtyTwoBits() {
        assertRefused(() -> new ProtoReader(hex("80 80 80 80 10")).nextField());
    }

    @Test public void refusesALengthPastTheEndOfTheMessage() {
        assertRefused(() -> {
            ProtoReader reader = new ProtoReader(hex("0a 05 41"));
            reader.nextField();
            reader.readString(32);
        });
        assertRefused(() -> {
            ProtoReader reader = new ProtoReader(hex("0a 05 41"));
            reader.nextField();
            reader.skip();
        });
    }

    @Test public void refusesAStringOverTheReadLimit() {
        assertRefused(() -> {
            ProtoReader reader = new ProtoReader(hex("0a 05 68 65 6c 6c 6f"));
            reader.nextField();
            reader.readString(4);
        });
    }

    @Test public void refusesTextThatIsNotValidUtf8() {
        String[] cases = {"0a 01 ff", "0a 02 c0 80", "0a 03 ed a0 80", "0a 02 c3"};
        for (String data : cases) {
            assertRefused(() -> {
                ProtoReader reader = new ProtoReader(hex(data));
                reader.nextField();
                reader.readString(32);
            });
        }
    }

    @Test public void readsMultiByteText() throws Exception {
        ProtoReader reader = new ProtoReader(hex("0a 04 f0 9f 98 80"));
        reader.nextField();
        assertEquals("\uD83D\uDE00", reader.readString(32));
    }
}
