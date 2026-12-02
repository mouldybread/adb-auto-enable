package com.tpn.adbautoenable;

/**
 * After a configuration attempt fails, the target port can still be open: it may have been
 * open already, or it may come up a moment after the attempt gave up on it. This waits a short
 * time for the target port to answer. Pure Java: the probe, the clock and the sleep are
 * injected so it can be unit tested.
 */
final class AttemptRecovery {
    interface Clock {
        long now();
    }

    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private AttemptRecovery() {}

    /**
     * Probes the target port (device IP first, then loopback, as CurrentPortResolver does) and
     * repeats every pollMillis until it answers or waitMillis has passed. A waitMillis of 0
     * probes once.
     */
    static boolean targetAnswers(String deviceIp, int targetPort, CurrentPortResolver.Probe probe,
                                 Clock clock, Sleeper sleeper, long waitMillis, long pollMillis)
            throws InterruptedException {
        long step = Math.max(1, pollMillis);
        long deadline = clock.now() + waitMillis;
        while (true) {
            if (CurrentPortResolver.resolve(deviceIp, targetPort, -1, probe) == targetPort) {
                return true;
            }
            if (clock.now() + step > deadline) {
                return false;
            }
            sleeper.sleep(step);
        }
    }
}
