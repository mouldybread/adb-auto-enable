package com.tpn.adbautoenable.esphome;

/** What the recorder keeps: the counts, the time and reason of the last run, and of the last failure. */
public final class RunRecord {
    public final long runs;
    public final long failures;
    public final long lastAtMillis;
    public final RunReason lastReason;
    /** The reason of the last failed run, or null when no run has failed. */
    public final RunReason lastFailureReason;

    public RunRecord(long runs, long failures, long lastAtMillis, RunReason lastReason,
                     RunReason lastFailureReason) {
        this.runs = runs;
        this.failures = failures;
        this.lastAtMillis = lastAtMillis;
        this.lastReason = lastReason;
        this.lastFailureReason = lastFailureReason;
    }
}
