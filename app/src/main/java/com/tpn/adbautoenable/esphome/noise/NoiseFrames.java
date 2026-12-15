package com.tpn.adbautoenable.esphome.noise;

import java.util.Locale;

/** The frame of an encrypted connection: 0x01, a 16-bit big-endian size, then the payload. */
public final class NoiseFrames {
    public static final int INDICATOR = 1;
    public static final int HEADER_SIZE = 3;
    public static final int HANDSHAKE_OK = 0;
    public static final int HANDSHAKE_REJECT = 1;

    /** ESPHome's limit for a handshake frame. */
    public static final int MAX_HANDSHAKE_PAYLOAD = 128;

    /** ESPHome's limit for an encrypted data frame on an ESP32 and other platforms. */
    public static final int MAX_DATA_PAYLOAD = 32768;

    private static final byte[] PROLOGUE_INIT = NoiseSymmetric.ascii("NoiseAPIInit");

    private NoiseFrames() {}

    public static byte[] frame(byte[] payload) {
        if (payload.length > 0xFFFF) {
            throw new IllegalArgumentException("A frame holds at most 65535 bytes");
        }
        byte[] out = new byte[HEADER_SIZE + payload.length];
        out[0] = (byte) INDICATOR;
        out[1] = (byte) (payload.length >>> 8);
        out[2] = (byte) payload.length;
        System.arraycopy(payload, 0, out, HEADER_SIZE, payload.length);
        return out;
    }

    /** The frame that tells a client why its handshake failed: a status byte of 1 and the text. */
    public static byte[] rejectFrame(String reason) {
        return frame(Bytes.concat(new byte[] {(byte) HANDSHAKE_REJECT}, NoiseSymmetric.ascii(reason)));
    }

    /**
     * The server hello: the chosen protocol (1), the device name and the MAC address as text, each
     * ended by a zero byte. The MAC address is twelve lower-case hex digits, as ESPHome sends it.
     */
    public static byte[] serverHello(String name, String macAddress) {
        String mac = macAddress.replace(":", "").toLowerCase(Locale.ROOT);
        return Bytes.concat(new byte[] {1}, NoiseSymmetric.ascii(name), new byte[] {0},
                NoiseSymmetric.ascii(mac), new byte[] {0});
    }

    /**
     * The prologue of the handshake: the text NoiseAPIInit, then the size of the client hello as
     * two bytes and the hello itself. The server hello is not part of it.
     */
    public static byte[] prologue(byte[] clientHello) {
        return Bytes.concat(PROLOGUE_INIT,
                new byte[] {(byte) (clientHello.length >>> 8), (byte) clientHello.length},
                clientHello);
    }
}
