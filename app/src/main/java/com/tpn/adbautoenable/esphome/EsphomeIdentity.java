package com.tpn.adbautoenable.esphome;

import java.util.Locale;
import java.util.Random;
import java.util.regex.Pattern;

/**
 * The name and MAC address the device gives to Home Assistant. Made once, at the first start of
 * the server, and kept: the name is adb-auto-enable- plus 6 random hex digits, the MAC is random,
 * locally administered and unicast. A stored value that does not look right is made again.
 * Read-then-write steps share one process-wide lock. No Android classes.
 */
public final class EsphomeIdentity {
    public static final String KEY_NAME = "esphome_device_name";
    public static final String KEY_MAC = "esphome_mac";
    public static final String NAME_PREFIX = "adb-auto-enable-";

    private static final Pattern NAME = Pattern.compile("adb-auto-enable-[0-9a-f]{6}");
    private static final Pattern MAC = Pattern.compile("[0-9A-F]{2}(:[0-9A-F]{2}){5}");
    private static final Object LOCK = new Object();

    /** Where the identity is kept. */
    public interface Store {
        /** The stored text, or null when there is none or it is not text. */
        String getString(String key);

        /** True when the value was saved. */
        boolean putString(String key, String value);
    }

    public final String name;
    public final String mac;

    EsphomeIdentity(String name, String mac) {
        this.name = name;
        this.mac = mac;
    }

    public static EsphomeIdentity loadOrCreate(Store store, Random random) {
        synchronized (LOCK) {
            String name = store.getString(KEY_NAME);
            if (name == null || !NAME.matcher(name).matches()) {
                name = NAME_PREFIX + hex(random, 3);
                if (!store.putString(KEY_NAME, name)) {
                    throw new IllegalStateException("The device name could not be saved");
                }
            }
            String mac = store.getString(KEY_MAC);
            if (mac == null || !MAC.matcher(mac).matches()) {
                mac = randomMac(random);
                if (!store.putString(KEY_MAC, mac)) {
                    throw new IllegalStateException("The MAC address could not be saved");
                }
            }
            return new EsphomeIdentity(name, mac);
        }
    }

    private static String hex(Random random, int byteCount) {
        byte[] bytes = new byte[byteCount];
        random.nextBytes(bytes);
        StringBuilder out = new StringBuilder();
        for (byte b : bytes) {
            out.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        }
        return out.toString();
    }

    private static String randomMac(Random random) {
        byte[] bytes = new byte[6];
        random.nextBytes(bytes);
        bytes[0] = (byte) ((bytes[0] & 0xFE) | 0x02);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) {
                out.append(':');
            }
            out.append(String.format(Locale.ROOT, "%02X", bytes[i] & 0xFF));
        }
        return out.toString();
    }
}
