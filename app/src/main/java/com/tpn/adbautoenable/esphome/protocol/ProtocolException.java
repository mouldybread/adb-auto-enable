package com.tpn.adbautoenable.esphome.protocol;

import java.io.IOException;

/**
 * A message or frame that is not valid, or that goes over a limit. The text never contains the
 * data that was refused, only sizes and field numbers.
 */
public class ProtocolException extends IOException {
    public ProtocolException(String message) {
        super(message);
    }
}
