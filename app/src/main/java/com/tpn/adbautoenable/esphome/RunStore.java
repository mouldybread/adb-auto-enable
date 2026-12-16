package com.tpn.adbautoenable.esphome;

/** Where the recorder keeps its record. The real one is PrefsRunStore. */
public interface RunStore {
    /** True while the ESPHome feature is on. The recorder writes nothing otherwise. */
    boolean enabled();

    /** The record, or null when no run has been recorded (or the stored one is unreadable). */
    RunRecord load();

    void save(RunRecord record);
}
