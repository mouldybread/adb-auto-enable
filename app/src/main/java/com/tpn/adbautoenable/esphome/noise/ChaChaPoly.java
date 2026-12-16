package com.tpn.adbautoenable.esphome.noise;

import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * ChaCha20-Poly1305 as Noise uses it: a 96-bit nonce of four zero bytes and the counter,
 * little-endian. The name of the cipher differs between the JDK and Android, so the first of the
 * names below that does a round trip on this runtime is used from then on. A new Cipher object is
 * made for each call, because the platform refuses to reuse a key and nonce on one object.
 */
final class ChaChaPoly {
    static final int KEY_SIZE = 32;
    static final int TAG_SIZE = 16;

    private static final String[] TRANSFORMS = {"ChaCha20-Poly1305", "ChaCha20/Poly1305/NoPadding"};

    private static String chosen;

    private ChaChaPoly() {}

    /** The cipher name in use on this runtime. */
    static synchronized String transformName() {
        if (chosen == null) {
            chosen = choose();
        }
        return chosen;
    }

    private static String choose() {
        byte[] key = new byte[KEY_SIZE];
        for (int i = 0; i < key.length; i++) {
            key[i] = (byte) i;
        }
        byte[] message = {1, 2, 3, 4, 5};
        byte[] ad = {9, 8, 7};
        for (String name : TRANSFORMS) {
            try {
                byte[] sealed = seal(name, key, 0L, ad, message);
                byte[] opened = open(name, key, 0L, ad, sealed);
                if (sealed.length == message.length + TAG_SIZE && Arrays.equals(message, opened)) {
                    return name;
                }
            } catch (GeneralSecurityException | RuntimeException e) {
                // try the next name
            }
        }
        throw new IllegalStateException("no ChaCha20-Poly1305 cipher is available");
    }

    private static byte[] nonce(long counter) {
        byte[] n = new byte[12];
        for (int i = 0; i < 8; i++) {
            n[4 + i] = (byte) (counter >>> (8 * i));
        }
        return n;
    }

    private static Cipher cipher(String name, int mode, byte[] key, long counter, byte[] ad)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(name);
        cipher.init(mode, new SecretKeySpec(key, "ChaCha20"), new IvParameterSpec(nonce(counter)));
        if (ad.length > 0) {
            cipher.updateAAD(ad);
        }
        return cipher;
    }

    private static byte[] seal(String name, byte[] key, long counter, byte[] ad, byte[] plaintext)
            throws GeneralSecurityException {
        return cipher(name, Cipher.ENCRYPT_MODE, key, counter, ad).doFinal(plaintext);
    }

    private static byte[] open(String name, byte[] key, long counter, byte[] ad, byte[] ciphertext)
            throws GeneralSecurityException {
        return cipher(name, Cipher.DECRYPT_MODE, key, counter, ad).doFinal(ciphertext);
    }

    static byte[] encrypt(byte[] key, long counter, byte[] ad, byte[] plaintext) {
        try {
            return seal(transformName(), key, counter, ad, plaintext);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("encryption failed", e);
        }
    }

    static byte[] decrypt(byte[] key, long counter, byte[] ad, byte[] ciphertext) throws NoiseException {
        if (ciphertext.length < TAG_SIZE) {
            throw new NoiseException("Ciphertext is too short", NoiseReject.MAC_FAILURE);
        }
        try {
            return open(transformName(), key, counter, ad, ciphertext);
        } catch (GeneralSecurityException e) {
            throw new NoiseException("Decryption failed", NoiseReject.MAC_FAILURE);
        }
    }
}
