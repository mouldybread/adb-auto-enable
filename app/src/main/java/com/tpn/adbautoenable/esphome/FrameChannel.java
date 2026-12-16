package com.tpn.adbautoenable.esphome;

import com.tpn.adbautoenable.esphome.protocol.PlainFrames;

import java.io.IOException;

/** Reads and writes whole messages of one connection, in plaintext or encrypted. */
interface FrameChannel {
    /** The next message, or null when the client ended the connection between two messages. */
    PlainFrames.Frame read() throws IOException;

    void write(int type, byte[] payload) throws IOException;
}
