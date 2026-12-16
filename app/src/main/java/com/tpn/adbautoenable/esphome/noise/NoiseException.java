package com.tpn.adbautoenable.esphome.noise;

import java.io.IOException;

/**
 * A failure of the Noise handshake or of an encrypted frame. getRejectReason(), when it is not
 * null, is the text ESPHome sends back to the client in a reject frame for this failure (the
 * texts are those of api_frame_helper_noise.cpp at 2026.11.3). The text never holds a secret.
 * It is an IOException so that a connection handler that already closes a client on an I/O
 * failure closes it for this too.
 */
public final class NoiseException extends IOException {
    private final String rejectReason;

    public NoiseException(String message) {
        this(message, null);
    }

    public NoiseException(String message, String rejectReason) {
        super(message);
        this.rejectReason = rejectReason;
    }

    public String getRejectReason() {
        return rejectReason;
    }
}
