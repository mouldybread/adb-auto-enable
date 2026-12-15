package com.tpn.adbautoenable;

import java.util.concurrent.atomic.AtomicLong;

/**
 * A generation counter. Each reconcile run takes a token when it starts. A newer trigger takes a
 * new token, which makes the older run stale so it stops at its next check. Pure Java.
 */
final class ReconcileGeneration {
    private final AtomicLong current = new AtomicLong();

    /** Starts a new generation and returns its token. Earlier tokens are no longer current. */
    long begin() {
        return current.incrementAndGet();
    }

    /** Makes every token handed out so far stale. */
    void cancel() {
        current.incrementAndGet();
    }

    boolean isCurrent(long token) {
        return current.get() == token;
    }
}
