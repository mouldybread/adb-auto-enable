package com.tpn.adbautoenable.esphome.noise;

import static com.tpn.adbautoenable.esphome.noise.NoiseTestSupport.expect;
import static com.tpn.adbautoenable.esphome.noise.NoiseTestSupport.hex;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * The test vectors of RFC 7748, sections 5.2 and 6.1, run against every implementation that can
 * be made here, and the choice that X25519 makes.
 */
public class X25519Test {
    private static final byte[] ALICE =
            hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a");
    private static final byte[] BOB =
            hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb");

    private static byte[] basePoint() {
        byte[] base = new byte[32];
        base[0] = 9;
        return base;
    }

    @Test public void everyImplementationCanBeMadeOnTheJvm() {
        List<X25519.Impl> all = X25519.candidates();
        assertEquals(3, all.size());
        assertEquals("platform", all.get(0).name());
        assertEquals("bouncycastle", all.get(1).name());
        assertEquals("pure-java", all.get(2).name());
    }

    @Test public void everyImplementationPassesTheFirstVectorOfSection52() throws Exception {
        byte[] scalar = hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4");
        byte[] point = hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c");
        byte[] expected = hex("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552");
        for (X25519.Impl impl : X25519.candidates()) {
            assertArrayEquals(impl.name(), expected, impl.scalarMult(scalar.clone(), point.clone()));
        }
    }

    @Test public void everyImplementationPassesTheSecondVectorOfSection52() throws Exception {
        byte[] scalar = hex("4b66e9d4d1b4673c5ad22691957d6af5c11b6421e0ea01d42ca4169e7918ba0d");
        byte[] point = hex("e5210f12786811d3f4b7959d0538ae2c31dbe7106fc03c3efc4cd549c715a493");
        byte[] expected = hex("95cbde9476e8907d7aade45cb4b873f88b595a68799fa152e6f8f7647aac7957");
        for (X25519.Impl impl : X25519.candidates()) {
            assertArrayEquals(impl.name(), expected, impl.scalarMult(scalar.clone(), point.clone()));
        }
    }

    @Test public void everyImplementationPassesTheLoopOfSection52() throws Exception {
        for (X25519.Impl impl : X25519.candidates()) {
            byte[] k = basePoint();
            byte[] u = k.clone();
            for (int i = 1; i <= 1000; i++) {
                byte[] next = impl.scalarMult(k.clone(), u.clone());
                u = k;
                k = next;
                if (i == 1) {
                    assertArrayEquals(impl.name() + " after 1",
                            hex("422c8e7a6227d7bca1350b3e2bb7279f7897b87bb6854b783c60e80311ae3079"), k);
                }
            }
            assertArrayEquals(impl.name() + " after 1000",
                    hex("684cf59ba83309552800ef566f2f4d3c1c3887c49360e3875f2eb94d99532c51"), k);
        }
    }

    @Test public void everyImplementationPassesTheKeyAgreementOfSection61() throws Exception {
        byte[] shared = hex("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742");
        for (X25519.Impl impl : X25519.candidates()) {
            byte[] alicePublic = impl.scalarMult(ALICE.clone(), basePoint());
            byte[] bobPublic = impl.scalarMult(BOB.clone(), basePoint());
            assertArrayEquals(impl.name(),
                    hex("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a"), alicePublic);
            assertArrayEquals(impl.name(),
                    hex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f"), bobPublic);
            assertArrayEquals(impl.name(), shared, impl.scalarMult(ALICE.clone(), bobPublic));
            assertArrayEquals(impl.name(), shared, impl.scalarMult(BOB.clone(), alicePublic));
        }
    }

    @Test public void everyImplementationGivesZerosForAPointOfLowOrder() throws Exception {
        for (X25519.Impl impl : X25519.candidates()) {
            byte[] out = impl.scalarMult(ALICE.clone(), new byte[32]);
            assertTrue(impl.name(), Bytes.isAllZero(out));
        }
    }

    @Test public void everyImplementationPassesTheSelfTestThatChoosesOne() {
        for (X25519.Impl impl : X25519.candidates()) {
            assertTrue(impl.name(), X25519.passesVectors(impl));
        }
    }

    @Test public void theFacadeUsesAnImplementationAndDoesNotChangeItsInput() {
        assertNotNull(X25519.implementationName());
        byte[] scalar = new byte[32];
        java.util.Arrays.fill(scalar, (byte) 0xFF);
        byte[] point = hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c");
        X25519.scalarMult(scalar, point);
        for (byte b : scalar) {
            assertEquals((byte) 0xFF, b);
        }
        assertArrayEquals(hex("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a"),
                X25519.publicKey(ALICE));
    }

    @Test public void aWrongSizeIsRefused() {
        expect(IllegalArgumentException.class, () -> X25519.publicKey(new byte[31]));
        expect(IllegalArgumentException.class, () -> X25519.scalarMult(new byte[32], new byte[33]));
    }
}
