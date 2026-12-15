package com.tpn.adbautoenable;

/**
 * One reconcile run for port switching off: make sure wireless debugging is on and that the
 * port the app knows about answers. The checks and actions are injected through Env and the
 * sleep through AttemptRecovery.Sleeper, so the run can be unit tested without Android.
 *
 * A run is bounded: every step that does not finish the job counts as a failure and waits for
 * the next delay of the schedule, and the run ends when the schedule is used up. A write to
 * adb_wifi_enabled is made at most once per run, so a refused write (a new or untrusted
 * network) ends the run and is not retried in a loop.
 */
final class ReconcileRun {
    interface Env {
        /** Reads adb_wifi_enabled. */
        boolean settingEnabled();

        /** Writes adb_wifi_enabled = 1. May be refused, so the caller reads it back. */
        void enableSetting();

        /** One cheap probe of the port the app knows about. */
        boolean knownPortAnswers();

        /** Looks for the current port and records it if found. True if a port was found. */
        boolean rediscoverPort();
    }

    enum Outcome {
        /** Nothing was wrong. */
        HEALTHY,
        /** Something was wrong and is fixed. */
        RECOVERED,
        /** The setting went off again after being re-enabled. Waits for the next trigger. */
        REFUSED,
        /** The schedule is used up. Waits for the next trigger. */
        EXHAUSTED,
        /** A newer trigger took over. */
        CANCELLED
    }

    private ReconcileRun() {}

    static Outcome run(Env env, ReconcileGeneration generation, long token, long[] schedule,
                       AttemptRecovery.Sleeper sleeper) throws InterruptedException {
        boolean reasserted = false;
        int failures = 0;
        while (true) {
            if (!generation.isCurrent(token)) {
                return Outcome.CANCELLED;
            }
            boolean enabled = env.settingEnabled();
            boolean answers = enabled && env.knownPortAnswers();
            switch (ReconcilePolicy.decide(enabled, answers, reasserted)) {
                case NONE:
                    return reasserted ? Outcome.RECOVERED : Outcome.HEALTHY;
                case STOP_REFUSED:
                    return Outcome.REFUSED;
                case REDISCOVER_PORT:
                    if (env.rediscoverPort()) {
                        return Outcome.RECOVERED;
                    }
                    break;
                case REASSERT_SETTING:
                    env.enableSetting();
                    reasserted = true;
                    break;
                default:
                    return Outcome.EXHAUSTED;
            }
            failures++;
            long delay = ReconcileBackoff.delayAfterFailures(failures, schedule);
            if (delay < 0) {
                return Outcome.EXHAUSTED;
            }
            sleeper.sleep(delay);
        }
    }
}
