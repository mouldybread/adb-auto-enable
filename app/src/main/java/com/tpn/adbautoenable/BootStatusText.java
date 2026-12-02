package com.tpn.adbautoenable;

/**
 * The boot run's messages that need the reason of the last failed attempt. Attempts record
 * their failure as "Failed - <reason>"; anything else is left out rather than guessed at.
 * Pure Java: no Android classes.
 */
final class BootStatusText {
    private static final String FAILED_PREFIX = "Failed - ";

    private BootStatusText() {}

    /** "Failed after 3 attempts (last: port not found)", or without the reason if unknown. */
    static String failedAfter(int attempts, String lastAttemptStatus) {
        String reason = reasonOf(lastAttemptStatus);
        String base = "Failed after " + attempts + " attempts";
        return reason == null ? base : base + " (last: " + reason + ")";
    }

    /**
     * Used when an attempt failed but the target port answers anyway. It is a success, and it
     * keeps what the attempt reported so the cause is not lost.
     */
    static String targetPortAvailable(int targetPort, String lastAttemptStatus) {
        String reason = reasonOf(lastAttemptStatus);
        String base = "Success - port " + targetPort + " is available";
        return reason == null ? base : base + " (attempt reported: " + reason + ")";
    }

    private static String reasonOf(String status) {
        if (status == null || !status.startsWith(FAILED_PREFIX)) return null;
        String reason = status.substring(FAILED_PREFIX.length()).trim();
        return reason.isEmpty() ? null : reason;
    }
}
