package com.tpn.adbautoenable.esphome.noise;

import java.io.IOException;
import java.io.InputStream;

/**
 * Reads frames of an encrypted connection from a stream, blocking. The caller sets a socket read
 * timeout. A frame that is not valid is a NoiseException with the reject text ESPHome would send.
 */
public final class NoiseFrameReader {
    private final InputStream input;

    public NoiseFrameReader(InputStream input) {
        this.input = input;
    }

    /**
     * The payload of the next frame, or null when the stream ended cleanly between two frames. A
     * frame over maxPayload bytes is refused with oversizeReason before its payload is read.
     */
    public byte[] read(int maxPayload, String oversizeReason) throws IOException {
        int first = input.read();
        if (first == -1) {
            return null;
        }
        if (first != NoiseFrames.INDICATOR) {
            throw new NoiseException("Bad indicator byte", NoiseReject.BAD_INDICATOR);
        }
        int high = input.read();
        int low = input.read();
        if (high == -1 || low == -1) {
            throw new NoiseException("Frame is cut short");
        }
        int size = (high << 8) | low;
        if (size > maxPayload) {
            throw new NoiseException("Frame is too large", oversizeReason);
        }
        byte[] payload = new byte[size];
        int done = 0;
        while (done < size) {
            int count = input.read(payload, done, size - done);
            if (count < 0) {
                throw new NoiseException("Frame is cut short");
            }
            done += count;
        }
        return payload;
    }
}
