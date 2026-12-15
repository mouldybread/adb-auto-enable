package com.tpn.adbautoenable.esphome;

import com.tpn.adbautoenable.esphome.protocol.PlainFrames;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** A connection that talks in plaintext frames (debug builds and the tests). */
final class PlainChannel implements FrameChannel {
    private final InputStream in;
    private final OutputStream out;

    PlainChannel(InputStream in, OutputStream out) {
        this.in = in;
        this.out = out;
    }

    @Override public PlainFrames.Frame read() throws IOException {
        return PlainFrames.read(in);
    }

    @Override public void write(int type, byte[] payload) throws IOException {
        byte[] frame = PlainFrames.encode(type, payload);
        synchronized (out) {
            out.write(frame);
            out.flush();
        }
    }
}
