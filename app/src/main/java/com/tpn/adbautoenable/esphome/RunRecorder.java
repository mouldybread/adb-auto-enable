package com.tpn.adbautoenable.esphome;

import java.util.function.LongSupplier;

/**
 * Records the end of a boot setup run: a count of runs, a count of failures, the wall-clock time
 * and the coded reason. It writes only while the ESPHome feature is on, so with the feature off
 * the boot path writes nothing new. The read-then-write step shares one process-wide lock.
 */
public final class RunRecorder {
    private static final Object LOCK = new Object();

    private final RunStore store;
    private final LongSupplier clock;

    public RunRecorder(RunStore store) {
        this(store, System::currentTimeMillis);
    }

    public RunRecorder(RunStore store, LongSupplier clock) {
        this.store = store;
        this.clock = clock;
    }

    /** Returns true when the run was recorded, false when the feature is off. */
    public boolean record(RunReason reason) {
        synchronized (LOCK) {
            if (!store.enabled()) {
                return false;
            }
            RunRecord before = store.load();
            long runs = (before == null ? 0 : before.runs) + 1;
            long failures = (before == null ? 0 : before.failures) + (reason.ok ? 0 : 1);
            RunReason lastFailure = reason.ok
                    ? (before == null ? null : before.lastFailureReason)
                    : reason;
            store.save(new RunRecord(runs, failures, clock.getAsLong(), reason, lastFailure));
            return true;
        }
    }
}
