package com.tpn.adbautoenable;

/**
 * What counts as a target port. The web interface checks a whole number from 1 to 65535, and the
 * Home Assistant number entity sends a float, so this also says which floats stand for a port:
 * a whole number in range, and nothing else. No Android classes.
 */
public final class TargetPortRule {
    public static final int MIN = 1;
    public static final int MAX = 65535;

    private TargetPortRule() {}

    public static boolean isValid(int port) {
        return port >= MIN && port <= MAX;
    }

    /** The port this number stands for, or -1 for a NaN, an infinity, a fraction or a value out of range. */
    public static int fromNumber(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value)) {
            return -1;
        }
        if (value != Math.rint(value)) {
            return -1;
        }
        if (value < MIN || value > MAX) {
            return -1;
        }
        return (int) value;
    }
}
