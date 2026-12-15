package com.tpn.adbautoenable.esphome;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Random;

/**
 * The ESPHome Noise encryption key: 32 random bytes, kept as base64 (the form Home Assistant asks
 * for) in the same preferences as the identity. It is made the first time it is asked for and
 * then stays the same until regenerate(). A stored value that is not 32 bytes of base64, or is all
 * zeros (the key ESPHome reserves for a device that has none), is replaced.
 *
 * The key is never logged. key() gives a new array each time, so a caller can wipe its copy. The
 * read-then-write steps share one process-wide lock, so two store objects over the same
 * preferences cannot both make a first key. Writing may block on the disk: not for the main
 * thread. No Android classes.
 */
public final class EsphomeKeyStore {
    public static final String KEY_NOISE = "esphome_noise_key";
    public static final int KEY_SIZE = 32;

    private static final Object LOCK = new Object();

    private final EsphomeIdentity.Store store;
    private final Random random;

    public EsphomeKeyStore(EsphomeIdentity.Store store) {
        this(store, new SecureRandom());
    }

    EsphomeKeyStore(EsphomeIdentity.Store store, Random random) {
        this.store = store;
        this.random = random;
    }

    /** The key, made and saved when there is none. */
    public byte[] key() {
        synchronized (LOCK) {
            byte[] key = read();
            return key != null ? key : create();
        }
    }

    /** The key as base64, for the page that shows it to the user. */
    public String keyBase64() {
        byte[] key = key();
        try {
            return Base64.getEncoder().encodeToString(key);
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    /** Saves a new key and returns it. Clients that use the old one can no longer connect. */
    public byte[] regenerate() {
        synchronized (LOCK) {
            byte[] old = read();
            byte[] fresh = create();
            while (old != null && Arrays.equals(old, fresh)) {
                Arrays.fill(fresh, (byte) 0);
                fresh = create();
            }
            if (old != null) {
                Arrays.fill(old, (byte) 0);
            }
            return fresh;
        }
    }

    private byte[] read() {
        String text = store.getString(KEY_NOISE);
        if (text == null) {
            return null;
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (bytes.length != KEY_SIZE || isAllZero(bytes)) {
            Arrays.fill(bytes, (byte) 0);
            return null;
        }
        return bytes;
    }

    private byte[] create() {
        byte[] bytes = new byte[KEY_SIZE];
        do {
            random.nextBytes(bytes);
        } while (isAllZero(bytes));
        if (!store.putString(KEY_NOISE, Base64.getEncoder().encodeToString(bytes))) {
            Arrays.fill(bytes, (byte) 0);
            throw new IllegalStateException("The key could not be saved");
        }
        return bytes;
    }

    private static boolean isAllZero(byte[] bytes) {
        for (byte b : bytes) {
            if (b != 0) {
                return false;
            }
        }
        return true;
    }
}
