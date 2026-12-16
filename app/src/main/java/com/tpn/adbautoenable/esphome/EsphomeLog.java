package com.tpn.adbautoenable.esphome;

/** Where the ESPHome classes write log lines. Never given a secret. No Android classes. */
public interface EsphomeLog {
    void info(String message);

    void warn(String message);

    EsphomeLog NONE = new EsphomeLog() {
        @Override public void info(String message) {}

        @Override public void warn(String message) {}
    };
}
