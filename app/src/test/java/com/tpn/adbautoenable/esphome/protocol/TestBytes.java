package com.tpn.adbautoenable.esphome.protocol;

import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class TestBytes {
    interface Action {
        void run() throws Exception;
    }

    private TestBytes() {}

    static byte[] hex(String text) {
        String trimmed = text.trim();
        String[] parts = trimmed.isEmpty() ? new String[0] : trimmed.split("\\s+");
        byte[] out = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = (byte) Integer.parseInt(parts[i], 16);
        }
        return out;
    }

    static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.write(part, 0, part.length);
        }
        return out.toByteArray();
    }

    static String repeat(char c, int count) {
        char[] chars = new char[count];
        Arrays.fill(chars, c);
        return new String(chars);
    }

    /** The action must throw a ProtocolException. */
    static void assertRefused(Action action) {
        try {
            action.run();
        } catch (ProtocolException expected) {
            return;
        } catch (Exception other) {
            fail("expected a ProtocolException but got " + other);
        }
        fail("expected a ProtocolException");
    }
}
