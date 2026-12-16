package com.tpn.adbautoenable.esphome.noise;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * X25519 (RFC 7748). Three implementations can do it, tried in this order: the platform (the XDH
 * key agreement of the JDK and of Android 13 and later), BouncyCastle's raw routine (already a
 * dependency), and a pure-Java routine. Each is checked against test vectors of the RFC the first
 * time X25519 is used, and the first that gives the right answers is used from then on. So a
 * runtime where one of them is missing or wrong falls back to the next without a code change. A
 * point of low order gives 32 zero bytes, as the arithmetic says; the caller refuses that.
 */
public final class X25519 {
    public static final int KEY_SIZE = 32;

    /** One way of computing the function. */
    interface Impl {
        String name();

        /** The scalar (clamped inside) times the point. Both are 32 bytes. */
        byte[] scalarMult(byte[] scalar, byte[] point) throws Exception;
    }

    private static final byte[] BASE_POINT = new byte[KEY_SIZE];

    static {
        BASE_POINT[0] = 9;
    }

    private static Impl selected;

    private X25519() {}

    /** The public key for the private key. */
    public static byte[] publicKey(byte[] privateKey) {
        return scalarMult(privateKey, BASE_POINT);
    }

    /** The scalar times the point. The scalar is clamped, as the RFC says. */
    public static byte[] scalarMult(byte[] scalar, byte[] point) {
        if (scalar.length != KEY_SIZE) {
            throw new IllegalArgumentException("A scalar is 32 bytes");
        }
        if (point.length != KEY_SIZE) {
            throw new IllegalArgumentException("A point is 32 bytes");
        }
        try {
            return impl().scalarMult(scalar.clone(), point.clone());
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("X25519 failed", e);
        }
    }

    /** The name of the implementation in use: platform, bouncycastle or pure-java. */
    public static String implementationName() {
        return impl().name();
    }

    private static synchronized Impl impl() {
        if (selected == null) {
            selected = select();
        }
        return selected;
    }

    private static Impl select() {
        for (Impl candidate : candidates()) {
            if (passesVectors(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("no X25519 implementation passed its test");
    }

    /** Every implementation that could be made on this runtime, in the order they are tried. */
    static List<Impl> candidates() {
        List<Impl> found = new ArrayList<>();
        try {
            found.add(new PlatformX25519());
        } catch (Throwable t) {
            // not available here
        }
        try {
            found.add(new BouncyX25519());
        } catch (Throwable t) {
            // not available here
        }
        found.add(new PureX25519());
        return found;
    }

    private static byte[] hex(String text) {
        byte[] out = new byte[text.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(text.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    /** The vectors of RFC 7748, sections 5.2 (the first) and 6.1 (Alice and Bob). */
    static boolean passesVectors(Impl impl) {
        try {
            byte[] one = impl.scalarMult(
                    hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"),
                    hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c"));
            if (!Arrays.equals(hex("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552"), one)) {
                return false;
            }
            byte[] alice = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a");
            byte[] bob = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb");
            byte[] alicePublic = impl.scalarMult(alice, BASE_POINT);
            byte[] bobPublic = impl.scalarMult(bob, BASE_POINT);
            if (!Arrays.equals(hex("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a"),
                    alicePublic)) {
                return false;
            }
            byte[] shared = hex("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742");
            return Arrays.equals(shared, impl.scalarMult(alice, bobPublic))
                    && Arrays.equals(shared, impl.scalarMult(bob, alicePublic));
        } catch (Throwable t) {
            return false;
        }
    }
}
