package com.tpn.adbautoenable.esphome;

import java.util.function.LongSupplier;

/** Lets a button press through only when enough time has passed since the last one that did. */
public final class PressLimiter {
    private final long minIntervalMs;
    private final LongSupplier clock;
    private boolean pressed;
    private long lastAt;

    public PressLimiter(long minIntervalMs) {
        this(minIntervalMs, () -> System.nanoTime() / 1000000L);
    }

    public PressLimiter(long minIntervalMs, LongSupplier clock) {
        this.minIntervalMs = minIntervalMs;
        this.clock = clock;
    }

    /** True when this press may go ahead; it then counts as the last one. */
    public synchronized boolean tryPress() {
        long now = clock.getAsLong();
        if (pressed && now - lastAt < minIntervalMs) {
            return false;
        }
        pressed = true;
        lastAt = now;
        return true;
    }
}
