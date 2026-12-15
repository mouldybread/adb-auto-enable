package com.tpn.adbautoenable;

/**
 * Decides the next step of a reconcile from what a run has seen so far. Pure Java, no Android
 * classes, so it can be unit tested.
 *
 * The reconcile is only for port switching off, where wireless debugging staying on is the whole
 * job. A write to adb_wifi_enabled can be refused (a new or untrusted network), so a run writes
 * it once and then stops if it is still off.
 */
final class ReconcilePolicy {
    enum Action {
        /** Wireless debugging is on and the known port answers. */
        NONE,
        /** Wireless debugging is off and has not been re-enabled in this run. */
        REASSERT_SETTING,
        /** Wireless debugging is on but the known port does not answer, so it moved. */
        REDISCOVER_PORT,
        /** Wireless debugging is off again after this run re-enabled it. Do not loop. */
        STOP_REFUSED
    }

    private ReconcilePolicy() {}

    static Action decide(boolean settingEnabled, boolean knownPortAnswers, boolean reassertTried) {
        if (!settingEnabled) {
            return reassertTried ? Action.STOP_REFUSED : Action.REASSERT_SETTING;
        }
        return knownPortAnswers ? Action.NONE : Action.REDISCOVER_PORT;
    }
}
