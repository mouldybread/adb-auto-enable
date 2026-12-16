package com.tpn.adbautoenable.esphome;

import java.io.IOException;

/**
 * Keeps one EsphomeServer running while the feature is on, on its own thread. A failed start is
 * tried again after 5, 10, 20, 40 and 80 seconds and then every 60 seconds; while the server
 * runs it is checked every 60 seconds and started again if it died. A start never throws into
 * the caller. stop() is safe at any time, also while a start or a wait is going on. No Android
 * classes.
 *
 * A listener, if one is set, is told when a server is up (with the port really bound) and when it
 * is gone. It is called outside the lock, on the supervisor thread or on the thread that called
 * stop(), and an exception from it is caught. After stop() the last call is always onServerStopped:
 * a start that finishes while stop() runs is followed by one more onServerStopped, so a listener
 * must accept that call more than once.
 */
public final class EsphomeSupervisor {
    public static final long[] DEFAULT_RETRY_DELAYS_MS = {5000, 10000, 20000, 40000, 80000};
    public static final long DEFAULT_CHECK_MS = 60000;

    /** Makes a new, not yet started server. Called on the supervisor thread. */
    public interface ServerFactory {
        EsphomeServer create();
    }

    /** Hears when the server is up and when it is gone. */
    public interface Listener {
        /** A server is listening on this port. */
        void onServerStarted(int port);

        /** The server is gone (stopped, or found dead). Can be called more than once. */
        void onServerStopped();
    }

    private final ServerFactory factory;
    private final long[] retryDelaysMs;
    private final long checkMs;
    private final EsphomeLog log;

    private final Object lock = new Object();
    private volatile Listener listener;
    private Thread thread;
    private boolean stopped;
    private EsphomeServer server;
    private int failedStarts;

    public EsphomeSupervisor(ServerFactory factory, EsphomeLog log) {
        this(factory, DEFAULT_RETRY_DELAYS_MS, DEFAULT_CHECK_MS, log);
    }

    public EsphomeSupervisor(ServerFactory factory, long[] retryDelaysMs, long checkMs,
                             EsphomeLog log) {
        this.factory = factory;
        this.retryDelaysMs = retryDelaysMs.clone();
        this.checkMs = checkMs;
        this.log = log == null ? EsphomeLog.NONE : log;
    }

    /** Sets the listener. Call before start(). */
    public EsphomeSupervisor withListener(Listener listener) {
        this.listener = listener;
        return this;
    }

    public void start() {
        synchronized (lock) {
            if (thread != null || stopped) {
                return;
            }
            thread = new Thread(this::run, "esphome-supervisor");
            thread.setDaemon(true);
            thread.start();
        }
    }

    public void stop() {
        Thread supervisorThread;
        EsphomeServer current;
        synchronized (lock) {
            if (stopped) {
                return;
            }
            stopped = true;
            supervisorThread = thread;
            current = server;
            server = null;
            lock.notifyAll();
        }
        if (current != null) {
            current.stop();
            notifyStopped();
        }
        if (supervisorThread != null && supervisorThread != Thread.currentThread()) {
            try {
                supervisorThread.join(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public boolean isServerRunning() {
        EsphomeServer current;
        synchronized (lock) {
            current = server;
        }
        return current != null && current.isRunning();
    }

    /** The port really bound, or 6053 (the preferred port) when no server is running. */
    public int getPort() {
        EsphomeServer current;
        synchronized (lock) {
            current = server;
        }
        return current != null ? current.getPort() : EsphomeSettings.PREFERRED_PORT;
    }

    public int clientCount() {
        EsphomeServer current;
        synchronized (lock) {
            current = server;
        }
        return current != null ? current.clientCount() : 0;
    }

    /** How many starts have failed so far. */
    public int failedStarts() {
        synchronized (lock) {
            return failedStarts;
        }
    }

    EsphomeServer currentServer() {
        synchronized (lock) {
            return server;
        }
    }

    private void notifyStarted(int port) {
        Listener current = listener;
        if (current == null) {
            return;
        }
        try {
            current.onServerStarted(port);
        } catch (Throwable t) {
            log.warn("The ESPHome listener failed on start (" + t.getClass().getSimpleName() + ")");
        }
    }

    private void notifyStopped() {
        Listener current = listener;
        if (current == null) {
            return;
        }
        try {
            current.onServerStopped();
        } catch (Throwable t) {
            log.warn("The ESPHome listener failed on stop (" + t.getClass().getSimpleName() + ")");
        }
    }

    private void run() {
        int failures = 0;
        try {
            while (true) {
                EsphomeServer current;
                synchronized (lock) {
                    if (stopped) {
                        return;
                    }
                    current = server;
                }
                long waitMs;
                if (current != null && current.isRunning()) {
                    waitMs = checkMs;
                } else {
                    if (current != null) {
                        log.warn("The ESPHome server is not running any more, starting it again");
                        current.stop();
                        synchronized (lock) {
                            if (server == current) {
                                server = null;
                            }
                        }
                        notifyStopped();
                    }
                    EsphomeServer fresh = null;
                    try {
                        fresh = factory.create();
                        fresh.start();
                        boolean keep;
                        synchronized (lock) {
                            keep = !stopped;
                            if (keep) {
                                server = fresh;
                            }
                        }
                        if (!keep) {
                            fresh.stop();
                            return;
                        }
                        failures = 0;
                        waitMs = checkMs;
                        notifyStarted(fresh.getPort());
                        boolean stoppedMeanwhile;
                        synchronized (lock) {
                            stoppedMeanwhile = stopped;
                        }
                        if (stoppedMeanwhile) {
                            notifyStopped();
                        }
                    } catch (IOException | RuntimeException e) {
                        if (fresh != null) {
                            fresh.stop();
                        }
                        synchronized (lock) {
                            failedStarts++;
                        }
                        waitMs = failures < retryDelaysMs.length ? retryDelaysMs[failures] : checkMs;
                        failures++;
                        log.warn("Could not start the ESPHome server (" + e.getClass().getSimpleName()
                                + ": " + e.getMessage() + "), trying again in " + (waitMs / 1000)
                                + " s");
                    }
                }
                if (!sleep(waitMs)) {
                    return;
                }
            }
        } catch (Throwable t) {
            log.warn("The ESPHome supervisor stopped (" + t.getClass().getSimpleName() + ")");
        } finally {
            EsphomeServer leftover;
            synchronized (lock) {
                leftover = server;
                server = null;
            }
            if (leftover != null) {
                leftover.stop();
                notifyStopped();
            }
        }
    }

    /** Waits, and returns false when stop() was called or the thread was interrupted. */
    private boolean sleep(long millis) {
        long deadline = System.nanoTime() + millis * 1000000L;
        synchronized (lock) {
            while (!stopped) {
                long remaining = (deadline - System.nanoTime()) / 1000000L;
                if (remaining <= 0) {
                    return true;
                }
                try {
                    lock.wait(remaining);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return false;
        }
    }
}
