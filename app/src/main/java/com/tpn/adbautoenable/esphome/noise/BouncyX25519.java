package com.tpn.adbautoenable.esphome.noise;

/** X25519 through BouncyCastle's raw routine (org.bouncycastle.math.ec.rfc7748), bundled with the app. */
final class BouncyX25519 implements X25519.Impl {
    @Override public String name() {
        return "bouncycastle";
    }

    @Override public byte[] scalarMult(byte[] scalar, byte[] point) {
        byte[] out = new byte[X25519.KEY_SIZE];
        org.bouncycastle.math.ec.rfc7748.X25519.scalarMult(scalar, 0, point, 0, out, 0);
        return out;
    }
}
