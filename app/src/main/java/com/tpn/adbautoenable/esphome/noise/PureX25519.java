package com.tpn.adbautoenable.esphome.noise;

import java.util.Arrays;

/**
 * X25519 written out (RFC 7748), for a runtime where neither the platform nor BouncyCastle gives
 * the right answers. It is the TweetNaCl routine: sixteen 16-bit limbs held in longs, a
 * Montgomery ladder that swaps with a mask instead of a branch, and no table lookup that depends
 * on the scalar. It is the same routine as Stream Viewer's X25519.kt. Java gives no hard
 * guarantee of constant time; the key protects a local network connection.
 */
final class PureX25519 implements X25519.Impl {
    private static final long[] K121665 = new long[16];

    static {
        K121665[0] = 0xDB41L;
        K121665[1] = 1L;
    }

    @Override public String name() {
        return "pure-java";
    }

    @Override public byte[] scalarMult(byte[] scalar, byte[] point) {
        byte[] z = scalar.clone();
        z[31] = (byte) ((scalar[31] & 127) | 64);
        z[0] = (byte) (z[0] & 248);
        long[] x = unpack(point);
        long[] a = new long[16];
        long[] b = x.clone();
        long[] c = new long[16];
        long[] d = new long[16];
        long[] e = new long[16];
        long[] f = new long[16];
        a[0] = 1;
        d[0] = 1;
        for (int i = 254; i >= 0; i--) {
            long r = (z[i >>> 3] >> (i & 7)) & 1;
            select(a, b, r);
            select(c, d, r);
            add(e, a, c);
            sub(a, a, c);
            add(c, b, d);
            sub(b, b, d);
            mul(d, e, e);
            mul(f, a, a);
            mul(a, c, a);
            mul(c, b, e);
            add(e, a, c);
            sub(a, a, c);
            mul(b, a, a);
            sub(c, d, f);
            mul(a, c, K121665);
            add(a, a, d);
            mul(c, c, a);
            mul(a, d, f);
            mul(d, b, x);
            mul(b, e, e);
            select(a, b, r);
            select(c, d, r);
        }
        invert(c, c);
        mul(a, a, c);
        Arrays.fill(z, (byte) 0);
        return pack(a);
    }

    private static void carry(long[] o) {
        for (int i = 0; i < 16; i++) {
            o[i] += 1L << 16;
            long c = o[i] >> 16;
            if (i < 15) {
                o[i + 1] += c - 1;
            } else {
                o[0] += 38 * (c - 1);
            }
            o[i] -= c << 16;
        }
    }

    /** Swaps p and q when b is 1, and leaves them when it is 0, without a branch. */
    private static void select(long[] p, long[] q, long b) {
        long mask = ~(b - 1);
        for (int i = 0; i < 16; i++) {
            long t = mask & (p[i] ^ q[i]);
            p[i] ^= t;
            q[i] ^= t;
        }
    }

    private static byte[] pack(long[] n) {
        long[] t = n.clone();
        carry(t);
        carry(t);
        carry(t);
        long[] m = new long[16];
        for (int j = 0; j < 2; j++) {
            m[0] = t[0] - 0xffedL;
            for (int i = 1; i < 15; i++) {
                m[i] = t[i] - 0xffffL - ((m[i - 1] >> 16) & 1);
                m[i - 1] &= 0xffffL;
            }
            m[15] = t[15] - 0x7fffL - ((m[14] >> 16) & 1);
            long b = (m[15] >> 16) & 1;
            m[14] &= 0xffffL;
            select(t, m, 1 - b);
        }
        byte[] o = new byte[X25519.KEY_SIZE];
        for (int i = 0; i < 16; i++) {
            o[2 * i] = (byte) (t[i] & 0xff);
            o[2 * i + 1] = (byte) (t[i] >> 8);
        }
        return o;
    }

    private static long[] unpack(byte[] n) {
        long[] o = new long[16];
        for (int i = 0; i < 16; i++) {
            o[i] = (n[2 * i] & 0xffL) + ((n[2 * i + 1] & 0xffL) << 8);
        }
        o[15] &= 0x7fffL;
        return o;
    }

    private static void add(long[] o, long[] a, long[] b) {
        for (int i = 0; i < 16; i++) {
            o[i] = a[i] + b[i];
        }
    }

    private static void sub(long[] o, long[] a, long[] b) {
        for (int i = 0; i < 16; i++) {
            o[i] = a[i] - b[i];
        }
    }

    private static void mul(long[] o, long[] a, long[] b) {
        long[] t = new long[31];
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                t[i + j] += a[i] * b[j];
            }
        }
        for (int i = 0; i < 15; i++) {
            t[i] += 38 * t[i + 16];
        }
        for (int i = 0; i < 16; i++) {
            o[i] = t[i];
        }
        carry(o);
        carry(o);
    }

    private static void invert(long[] o, long[] input) {
        long[] c = input.clone();
        for (int a = 253; a >= 0; a--) {
            mul(c, c, c);
            if (a != 2 && a != 4) {
                mul(c, c, input);
            }
        }
        for (int i = 0; i < 16; i++) {
            o[i] = c[i];
        }
    }
}
