package com.tpn.adbautoenable.esphome.noise;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** The Noise SymmetricState (revision 34) for SHA-256 and ChaChaPoly. */
final class NoiseSymmetric {
    private byte[] h;
    private byte[] ck;
    private byte[] k;
    private long n;

    NoiseSymmetric(byte[] protocolName) {
        h = protocolName.length <= 32 ? Arrays.copyOf(protocolName, 32) : sha256(protocolName);
        ck = h;
    }

    void mixHash(byte[] data) {
        h = sha256(Bytes.concat(h, data));
    }

    void mixKey(byte[] inputKeyMaterial) {
        byte[][] out = hkdf(ck, inputKeyMaterial, 2);
        ck = out[0];
        k = out[1];
        n = 0;
    }

    void mixKeyAndHash(byte[] inputKeyMaterial) {
        byte[][] out = hkdf(ck, inputKeyMaterial, 3);
        ck = out[0];
        mixHash(out[1]);
        k = out[2];
        n = 0;
    }

    byte[] encryptAndHash(byte[] plaintext) {
        byte[] ciphertext = k == null ? plaintext : ChaChaPoly.encrypt(k, n, h, plaintext);
        if (k != null) {
            n++;
        }
        mixHash(ciphertext);
        return ciphertext;
    }

    /** The counter moves only after the tag has been checked (Noise, DecryptWithAd). */
    byte[] decryptAndHash(byte[] ciphertext) throws NoiseException {
        byte[] plaintext = k == null ? ciphertext : ChaChaPoly.decrypt(k, n, h, ciphertext);
        if (k != null) {
            n++;
        }
        mixHash(ciphertext);
        return plaintext;
    }

    /** The two transport keys: the first is the initiator's sending key. */
    byte[][] split() {
        return hkdf(ck, new byte[0], 2);
    }

    static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }

    static byte[][] hkdf(byte[] chainingKey, byte[] inputKeyMaterial, int outputs) {
        byte[] temp = hmac(chainingKey, inputKeyMaterial);
        byte[] o1 = hmac(temp, new byte[] {1});
        byte[] o2 = hmac(temp, Bytes.concat(o1, new byte[] {2}));
        if (outputs == 2) {
            return new byte[][] {o1, o2};
        }
        byte[] o3 = hmac(temp, Bytes.concat(o2, new byte[] {3}));
        return new byte[][] {o1, o2, o3};
    }

    static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }
}
