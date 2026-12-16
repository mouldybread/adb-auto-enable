package com.tpn.adbautoenable.esphome.noise;

import java.math.BigInteger;
import java.security.InvalidKeyException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.NamedParameterSpec;
import java.security.spec.XECPrivateKeySpec;
import java.security.spec.XECPublicKeySpec;

import javax.crypto.KeyAgreement;

/** X25519 through the platform's XDH key agreement (the JDK 11 and later, Android 13 and later). */
final class PlatformX25519 implements X25519.Impl {
    @Override public String name() {
        return "platform";
    }

    @Override public byte[] scalarMult(byte[] scalar, byte[] point) throws Exception {
        KeyFactory factory = KeyFactory.getInstance("XDH");
        PrivateKey privateKey =
                factory.generatePrivate(new XECPrivateKeySpec(NamedParameterSpec.X25519, scalar));
        PublicKey publicKey =
                factory.generatePublic(new XECPublicKeySpec(NamedParameterSpec.X25519, decodeU(point)));
        KeyAgreement agreement = KeyAgreement.getInstance("XDH");
        agreement.init(privateKey);
        try {
            agreement.doPhase(publicKey, true);
            return agreement.generateSecret();
        } catch (IllegalStateException | InvalidKeyException e) {
            // The platform refuses a point of low order; the arithmetic gives zeros.
            return new byte[X25519.KEY_SIZE];
        }
    }

    /** The u coordinate: 32 bytes, little-endian, the top bit ignored (RFC 7748, section 5). */
    private static BigInteger decodeU(byte[] point) {
        byte[] bigEndian = new byte[point.length];
        for (int i = 0; i < point.length; i++) {
            bigEndian[i] = point[point.length - 1 - i];
        }
        bigEndian[0] &= 0x7f;
        return new BigInteger(1, bigEndian);
    }
}
