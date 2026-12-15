package com.tpn.adbautoenable.esphome;

import java.nio.charset.StandardCharsets;

/** The entity key: the 32-bit FNV-1 hash of the object id, as ESPHome computes it. */
public final class EntityKeys {
    private static final int OFFSET_BASIS = 0x811C9DC5;
    private static final int PRIME = 16777619;

    private EntityKeys() {}

    /** FNV-1, not FNV-1a: multiply first, then xor the byte. */
    public static int fnv1(String text) {
        int hash = OFFSET_BASIS;
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
            hash *= PRIME;
            hash ^= (b & 0xFF);
        }
        return hash;
    }
}
