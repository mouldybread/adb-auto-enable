package com.tpn.adbautoenable.esphome;

import java.io.IOException;
import java.net.BindException;

/**
 * Picks the port of the ESPHome server: the first one that binds, starting at the preferred
 * port. Only a bind failure moves on to the next port; any other failure is thrown at once.
 * Nothing is remembered between calls. No Android classes.
 */
public final class PortFallback {
    private PortFallback() {}

    /** Tries one port. Throws a BindException (or an exception caused by one) when it is busy. */
    public interface Attempt<T> {
        T tryPort(int port) throws IOException;
    }

    public static final class Result<T> {
        public final int port;
        public final T value;

        Result(int port, T value) {
            this.port = port;
            this.value = value;
        }
    }

    /** Every port in the range was busy. The cause is the last bind failure. */
    public static final class AllBusyException extends IOException {
        AllBusyException(int first, int last, IOException lastBusy) {
            super("All ports " + first + " to " + last + " are busy", lastBusy);
        }
    }

    /** True for a BindException, or a failure that has one in its chain of causes. */
    public static boolean isBusy(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 8; depth++) {
            if (current instanceof BindException) {
                return true;
            }
            Throwable next = current.getCause();
            if (next == current) {
                return false;
            }
            current = next;
        }
        return false;
    }

    /**
     * Tries first, first + 1 and so on, tries ports in all, and returns the first that works.
     */
    public static <T> Result<T> firstFree(int first, int tries, Attempt<T> attempt)
            throws IOException {
        if (first < 1 || first > 65535) {
            throw new IllegalArgumentException("first port is out of range");
        }
        if (tries < 1) {
            throw new IllegalArgumentException("tries must be at least 1");
        }
        if ((long) first + tries - 1 > 65535) {
            throw new IllegalArgumentException("the range goes past port 65535");
        }
        IOException lastBusy = null;
        for (int i = 0; i < tries; i++) {
            int port = first + i;
            try {
                return new Result<>(port, attempt.tryPort(port));
            } catch (IOException e) {
                if (!isBusy(e)) {
                    throw e;
                }
                lastBusy = e;
            }
        }
        throw new AllBusyException(first, first + tries - 1, lastBusy);
    }
}
