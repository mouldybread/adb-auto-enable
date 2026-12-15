package com.tpn.adbautoenable.esphome.protocol;

/** One ESPHome API message: its id and its protobuf payload. */
public interface Message {
    int id();

    byte[] encode() throws ProtocolException;
}
