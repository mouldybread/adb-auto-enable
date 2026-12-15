package com.tpn.adbautoenable.esphome.noise;

/** The reject texts. Clients match MAC_FAILURE to say that the key is wrong. */
public final class NoiseReject {
    public static final String MAC_FAILURE = "Handshake MAC failure";
    public static final String BAD_INDICATOR = "Bad indicator byte";
    public static final String BAD_LENGTH = "Bad handshake packet len";
    public static final String EMPTY = "Empty handshake message";
    public static final String BAD_STATUS = "Bad handshake error byte";

    private NoiseReject() {}
}
