package com.tpn.adbautoenable.esphome.noise;

import java.security.SecureRandom;
import java.util.Arrays;

/**
 * The responder of Noise_NNpsk0_25519_ChaChaPoly_SHA256, the pattern ESPHome uses:
 * {@code -> psk, e} and {@code <- e, ee}, with no payload. The prologue is what ESPHome builds
 * from the client hello (see NoiseFrames.prologue). The caller reads one message, writes one,
 * and splits. The ephemeral private key is a parameter for tests; the default is a new random key.
 */
public final class NoiseResponder {
    static final byte[] PROTOCOL_NAME = NoiseSymmetric.ascii("Noise_NNpsk0_25519_ChaChaPoly_SHA256");

    private static final int STEP_READ = 0;
    private static final int STEP_WRITE = 1;
    private static final int STEP_SPLIT = 2;
    private static final int STEP_FAILED = 3;

    private final byte[] ephemeralPrivate;
    private final NoiseSymmetric sym = new NoiseSymmetric(PROTOCOL_NAME);
    private byte[] pendingPsk;
    private byte[] remoteEphemeral;
    private int step = STEP_READ;

    public NoiseResponder(byte[] psk, byte[] prologue) {
        this(psk, prologue, randomKey());
    }

    public NoiseResponder(byte[] psk, byte[] prologue, byte[] ephemeralPrivate) {
        if (psk.length != ChaChaPoly.KEY_SIZE) {
            throw new IllegalArgumentException("The key is 32 bytes");
        }
        if (Bytes.isAllZero(psk)) {
            throw new IllegalArgumentException("The all-zero key is not a key");
        }
        this.pendingPsk = Arrays.copyOf(psk, psk.length);
        this.ephemeralPrivate = ephemeralPrivate;
        sym.mixHash(prologue);
    }

    public static byte[] randomKey() {
        byte[] key = new byte[X25519.KEY_SIZE];
        new SecureRandom().nextBytes(key);
        return key;
    }

    /** Reads the client's message: its ephemeral key and a tag, with an empty payload. */
    public void readMessage(byte[] message) throws NoiseException {
        if (step != STEP_READ) {
            throw new NoiseException("Bad handshake step");
        }
        step = STEP_FAILED;
        if (message.length < X25519.KEY_SIZE + ChaChaPoly.TAG_SIZE) {
            throw new NoiseException("The handshake message is too short", NoiseReject.BAD_LENGTH);
        }
        byte[] psk = pendingPsk;
        if (psk == null) {
            throw new NoiseException("Bad handshake step");
        }
        pendingPsk = null;
        sym.mixKeyAndHash(psk);
        Arrays.fill(psk, (byte) 0);
        byte[] re = Arrays.copyOfRange(message, 0, X25519.KEY_SIZE);
        sym.mixHash(re);
        sym.mixKey(re);
        sym.decryptAndHash(Arrays.copyOfRange(message, X25519.KEY_SIZE, message.length));
        remoteEphemeral = re;
        step = STEP_WRITE;
    }

    /** The reply: this side's ephemeral key and a tag. */
    public byte[] writeMessage() throws NoiseException {
        if (step != STEP_WRITE) {
            throw new NoiseException("Bad handshake step");
        }
        step = STEP_FAILED;
        byte[] re = remoteEphemeral;
        if (re == null) {
            throw new NoiseException("Bad handshake step");
        }
        byte[] e = X25519.publicKey(ephemeralPrivate);
        sym.mixHash(e);
        sym.mixKey(e);
        byte[] shared = X25519.scalarMult(ephemeralPrivate, re);
        if (Bytes.isAllZero(shared)) {
            throw new NoiseException("The key agreement failed", NoiseReject.MAC_FAILURE);
        }
        sym.mixKey(shared);
        Arrays.fill(shared, (byte) 0);
        byte[] message = Bytes.concat(e, sym.encryptAndHash(new byte[0]));
        step = STEP_SPLIT;
        return message;
    }

    /** The transport ciphers. This side sends with the second key and reads with the first. */
    public NoiseTransport split() throws NoiseException {
        if (step != STEP_SPLIT) {
            throw new NoiseException("Bad handshake step");
        }
        step = STEP_FAILED;
        byte[][] keys = sym.split();
        Arrays.fill(ephemeralPrivate, (byte) 0);
        return new NoiseTransport(keys[1], keys[0]);
    }
}
