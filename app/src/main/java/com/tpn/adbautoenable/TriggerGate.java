package com.tpn.adbautoenable;

/**
 * Decides whether a trigger may start a reconcile. It stops a refused write from triggering
 * itself in a loop: when this app writes adb_wifi_enabled and Android turns it off again
 * (a new or untrusted network), the setting observer would fire, the run would write again, and
 * so on. After a refusal only a real network event or a service start (the user opened the app,
 * perhaps after accepting the network prompt) can start another run. The clock is passed in, so
 * it can be unit tested. Pure Java.
 */
final class TriggerGate {
    enum Source {
        /** The network callback saw a change. */
        NETWORK,
        /** The service was started, for example because the user opened the app. */
        SERVICE_START,
        /** The adb_wifi_enabled setting went off. */
        SETTING_OFF,
        /** The slow periodic probe. */
        PERIODIC
    }

    private final long ownWriteGraceMillis;
    private boolean refused;
    private boolean wrote;
    private long lastOwnWriteMillis;

    TriggerGate(long ownWriteGraceMillis) {
        this.ownWriteGraceMillis = ownWriteGraceMillis;
    }

    /** The reconcile just wrote adb_wifi_enabled. */
    synchronized void noteOwnWrite(long nowMillis) {
        wrote = true;
        lastOwnWriteMillis = nowMillis;
    }

    /** A run ended because the setting went off again after the write. */
    synchronized void noteRefused() {
        refused = true;
    }

    synchronized boolean allow(Source source, long nowMillis) {
        switch (source) {
            case NETWORK:
            case SERVICE_START:
                refused = false;
                return true;
            case SETTING_OFF:
                if (refused) {
                    return false;
                }
                return !(wrote && nowMillis - lastOwnWriteMillis < ownWriteGraceMillis);
            case PERIODIC:
            default:
                return !refused;
        }
    }
}
