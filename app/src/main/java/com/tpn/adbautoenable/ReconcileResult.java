package com.tpn.adbautoenable;

/**
 * What a finished reconcile run means for the port state and the status text shown in the UI.
 * Pure Java, so the mapping can be unit tested.
 */
final class ReconcileResult {
    private ReconcileResult() {}

    /** The port state to publish, or null when the run changes nothing (healthy or cancelled). */
    static PortState portState(ReconcileRun.Outcome outcome) {
        switch (outcome) {
            case RECOVERED:
                return PortState.DISCOVERED;
            case REFUSED:
            case EXHAUSTED:
                return PortState.FAILED;
            default:
                return null;
        }
    }

    /** The outcome as the status API reports it, or null for a run that a newer trigger replaced. */
    static String wire(ReconcileRun.Outcome outcome) {
        return outcome == ReconcileRun.Outcome.CANCELLED
                ? null : outcome.name().toLowerCase(java.util.Locale.US);
    }

    /** The status text to publish, or null when the run changes nothing. */
    static String status(ReconcileRun.Outcome outcome, int port) {
        switch (outcome) {
            case RECOVERED:
                return port > 0
                        ? "Success - wireless debugging restored on port " + port
                        : "Success - wireless debugging restored";
            case REFUSED:
                return "Failed - Android turned wireless debugging off again. "
                        + "A new network may need approval on the device";
            case EXHAUSTED:
                return "Failed - wireless debugging port not found";
            default:
                return null;
        }
    }
}
