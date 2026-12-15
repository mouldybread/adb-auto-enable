package com.tpn.adbautoenable.esphome;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What the mDNS record of the ESPHome server says. Plain Java, so unit tests cover it; EsphomeMdns
 * puts it on the network.
 *
 * Home Assistant's ESPHome integration listens for _esphomelib._tcp.local. The records are the
 * ones the mdns component of ESPHome 2026.11.3 publishes for the API, less the ones that describe
 * an ESP firmware build: platform, board, config_hash, ota_signed, project_name, project_version
 * and package_import_url. This app is not an ESP and does not claim to be one. There is no
 * api_encryption_supported and no api_provisioning either: the server always has a key and never
 * accepts the all-zero provisioning key.
 *
 * ESPHome publishes friendly_name only when it is not empty, api_encryption (the name of the Noise
 * protocol) when the device has a key, and network as wifi, ethernet or thread. This app never
 * publishes thread.
 *
 * Adapted from EsphomeMdnsRecord.kt in android-stream-viewer, which has a fixed network of wifi.
 */
public final class EsphomeMdnsRecord {
    public static final String SERVICE_TYPE = "_esphomelib._tcp";
    /** The value ESPHome gives api_encryption: the name of the Noise protocol the server speaks. */
    public static final String NOISE_PROTOCOL = "Noise_NNpsk0_25519_ChaChaPoly_SHA256";
    public static final String NETWORK_WIFI = "wifi";
    public static final String NETWORK_ETHERNET = "ethernet";
    /** One TXT entry (key=value) is at most 255 bytes (RFC 6763, section 6.1). */
    public static final int MAX_ENTRY_BYTES = 255;

    private EsphomeMdnsRecord() {
    }

    /** The MAC address as ESPHome publishes it: 12 lower-case hex digits, no colons. */
    public static String macHex(String macAddress) {
        return macAddress.replace(":", "").toLowerCase(Locale.ROOT);
    }

    /**
     * The TXT records, in the order ESPHome writes them. A friendly name that is null or empty is
     * left out. encrypted is true when a client needs the key, which is always so for this server.
     * Throws IllegalArgumentException for a network other than wifi or ethernet, or an entry over
     * 255 bytes.
     */
    public static Map<String, String> txt(EsphomeIdentity identity, String friendlyName,
                                          String network, boolean encrypted) {
        if (!NETWORK_WIFI.equals(network) && !NETWORK_ETHERNET.equals(network)) {
            throw new IllegalArgumentException("The network is not wifi or ethernet");
        }
        Map<String, String> records = new LinkedHashMap<>();
        if (friendlyName != null && !friendlyName.isEmpty()) {
            records.put("friendly_name", friendlyName);
        }
        records.put("version", EsphomeServer.ESPHOME_VERSION);
        records.put("mac", macHex(identity.mac));
        records.put("network", network);
        if (encrypted) {
            records.put("api_encryption", NOISE_PROTOCOL);
        }
        for (Map.Entry<String, String> entry : records.entrySet()) {
            int size = entry.getKey().getBytes(StandardCharsets.UTF_8).length + 1
                    + entry.getValue().getBytes(StandardCharsets.UTF_8).length;
            if (size > MAX_ENTRY_BYTES) {
                throw new IllegalArgumentException("The TXT record " + entry.getKey() + " is too long");
            }
        }
        return records;
    }
}
