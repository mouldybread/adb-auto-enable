package com.tpn.adbautoenable.esphome.noise;

/** Helpers for the Noise tests. */
public final class NoiseTestSupport {
    private NoiseTestSupport() {}

    public interface Action {
        void run() throws Exception;
    }

    public static byte[] hex(String text) {
        byte[] out = new byte[text.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(text.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    /** Runs the action and returns the exception of the given type it throws; fails when it throws none. */
    public static <T extends Throwable> T expect(Class<T> type, Action action) {
        try {
            action.run();
        } catch (Throwable t) {
            if (type.isInstance(t)) {
                return type.cast(t);
            }
            throw new AssertionError("expected " + type.getSimpleName() + " but got " + t, t);
        }
        throw new AssertionError("expected " + type.getSimpleName() + " but nothing was thrown");
    }

    /** The initiator side of the handshake, for tests: the client writes first, then reads. */
    public static final class NoiseInitiator {
        private final byte[] psk;
        private final byte[] ephemeralPrivate;
        private final NoiseSymmetric sym = new NoiseSymmetric(NoiseResponder.PROTOCOL_NAME);

        public NoiseInitiator(byte[] psk, byte[] prologue) {
            this(psk, prologue, NoiseResponder.randomKey());
        }

        public NoiseInitiator(byte[] psk, byte[] prologue, byte[] ephemeralPrivate) {
            this.psk = psk.clone();
            this.ephemeralPrivate = ephemeralPrivate;
            sym.mixHash(prologue);
        }

        public byte[] writeMessage() {
            sym.mixKeyAndHash(psk);
            byte[] e = X25519.publicKey(ephemeralPrivate);
            sym.mixHash(e);
            sym.mixKey(e);
            return Bytes.concat(e, sym.encryptAndHash(new byte[0]));
        }

        public NoiseTransport readMessage(byte[] message) throws NoiseException {
            byte[] re = java.util.Arrays.copyOfRange(message, 0, X25519.KEY_SIZE);
            sym.mixHash(re);
            sym.mixKey(re);
            sym.mixKey(X25519.scalarMult(ephemeralPrivate, re));
            sym.decryptAndHash(java.util.Arrays.copyOfRange(message, X25519.KEY_SIZE, message.length));
            byte[][] keys = sym.split();
            return new NoiseTransport(keys[0], keys[1]);
        }
    }

    /** A first message whose ephemeral key is the point of order one (all zeros), for the low-order test. */
    public static byte[] lowOrderMessage(byte[] psk, byte[] prologue) {
        NoiseSymmetric sym = new NoiseSymmetric(NoiseResponder.PROTOCOL_NAME);
        sym.mixHash(prologue);
        sym.mixKeyAndHash(psk);
        byte[] zeroPoint = new byte[32];
        sym.mixHash(zeroPoint);
        sym.mixKey(zeroPoint);
        return Bytes.concat(zeroPoint, sym.encryptAndHash(new byte[0]));
    }
}
