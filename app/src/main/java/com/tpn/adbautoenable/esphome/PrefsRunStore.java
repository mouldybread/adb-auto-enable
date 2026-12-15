package com.tpn.adbautoenable.esphome;

import android.content.SharedPreferences;

/** Keeps the run record in the device-protected preferences, next to the other settings. */
public final class PrefsRunStore implements RunStore {
    static final String KEY_RUNS = "esphome_runs";
    static final String KEY_FAILURES = "esphome_failures";
    static final String KEY_LAST_AT = "esphome_last_run_at";
    static final String KEY_LAST_REASON = "esphome_last_run_reason";
    static final String KEY_LAST_FAILURE = "esphome_last_failure_reason";

    private final SharedPreferences prefs;

    public PrefsRunStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    @Override public boolean enabled() {
        return EsphomeSettings.isEnabled(prefs);
    }

    @Override public RunRecord load() {
        try {
            long runs = prefs.getLong(KEY_RUNS, 0L);
            if (runs <= 0) {
                return null;
            }
            RunReason last = RunReason.fromCode(prefs.getString(KEY_LAST_REASON, null));
            if (last == null) {
                return null;
            }
            return new RunRecord(runs, prefs.getLong(KEY_FAILURES, 0L),
                    prefs.getLong(KEY_LAST_AT, 0L), last,
                    RunReason.fromCode(prefs.getString(KEY_LAST_FAILURE, null)));
        } catch (ClassCastException e) {
            return null;
        }
    }

    @Override public void save(RunRecord record) {
        SharedPreferences.Editor editor = prefs.edit()
                .putLong(KEY_RUNS, record.runs)
                .putLong(KEY_FAILURES, record.failures)
                .putLong(KEY_LAST_AT, record.lastAtMillis)
                .putString(KEY_LAST_REASON, record.lastReason.code);
        if (record.lastFailureReason == null) {
            editor.remove(KEY_LAST_FAILURE);
        } else {
            editor.putString(KEY_LAST_FAILURE, record.lastFailureReason.code);
        }
        editor.apply();
    }
}
