package com.tpn.adbautoenable;

/**
 * The ways a request for WRITE_SECURE_SETTINGS can end, and what to tell the user for each.
 * Pure Java: no Android classes.
 */
final class SecureSettingsGrant {
    enum Outcome { GRANTED, REFUSED, NOT_PAIRED, NO_PORT }

    private SecureSettingsGrant() {}

    /**
     * @param granted whether the permission is held after the request, not whether the
     *                request was sent
     */
    static Outcome outcomeOf(boolean paired, boolean portFound, boolean granted) {
        if (!paired) return Outcome.NOT_PAIRED;
        if (!portFound) return Outcome.NO_PORT;
        return granted ? Outcome.GRANTED : Outcome.REFUSED;
    }

    static boolean succeeded(Outcome outcome) {
        return outcome == Outcome.GRANTED;
    }

    static String message(Outcome outcome) {
        switch (outcome) {
            case GRANTED:
                return "Secure Settings permission granted.";
            case REFUSED:
                return "The device refused the permission. Its developer-security policy may block it.";
            case NOT_PAIRED:
                return "Pair the device before requesting the Secure Settings permission.";
            case NO_PORT:
                return "Could not find the wireless debugging port. Turn wireless debugging on and try again.";
            default:
                return "Unknown result.";
        }
    }
}
