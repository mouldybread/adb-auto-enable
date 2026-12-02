package com.tpn.adbautoenable;

/**
 * What a boot run does about WRITE_SECURE_SETTINGS. The permission is only needed to turn
 * wireless debugging on and to keep its authorisation from expiring. Discovery, the port
 * switch and the check after it run over the app's own ADB connection. So a missing
 * permission only stops a run when wireless debugging is also off: then nothing the app can
 * do will start it, and retrying cannot help.
 * Pure Java: no Android classes.
 */
final class SecureSettingsPolicy {
    enum Action {
        /** The permission is granted: write the settings as before. */
        WRITE_SETTINGS,
        /** No permission, but wireless debugging is on: skip the write and carry on. */
        CONTINUE_WITHOUT_WRITE,
        /** No permission and wireless debugging is off: stop, retries cannot help. */
        STOP
    }

    /** Written to the status when the run stops. Starts with "Failed - " like the other reasons. */
    static final String STOP_STATUS =
            "Failed - Secure Settings permission unavailable and wireless debugging is off";

    /** Logged when the run carries on without the permission. */
    static final String CONTINUE_NOTE =
            "WRITE_SECURE_SETTINGS unavailable; continuing with wireless debugging already on";

    private SecureSettingsPolicy() {}

    static Action decide(boolean permissionGranted, boolean wirelessDebuggingOn) {
        if (permissionGranted) return Action.WRITE_SETTINGS;
        return wirelessDebuggingOn ? Action.CONTINUE_WITHOUT_WRITE : Action.STOP;
    }

    /** False only for STOP: every other action can still end in success. */
    static boolean retriesCanHelp(Action action) {
        return action != Action.STOP;
    }
}
