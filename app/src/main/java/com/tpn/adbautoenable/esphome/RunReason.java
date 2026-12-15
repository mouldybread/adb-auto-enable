package com.tpn.adbautoenable.esphome;

/**
 * Why a boot setup run ended, from a fixed list. Only the code is stored and only the text is
 * sent. Free text from the app (the status line) and exception messages are never recorded.
 */
public enum RunReason {
    OK("ok", true, "OK"),
    OK_PORT_SWITCHING_OFF("ok_port_switching_off", true, "OK, port switching off"),
    PERMISSION_MISSING("permission_missing", false, "Permission missing and wireless debugging off"),
    NO_IP("no_ip", false, "No IP address"),
    PORT_NOT_FOUND("port_not_found", false, "Port not found"),
    SWITCH_FAILED("switch_failed", false, "Switch failed"),
    TARGET_PORT_NOT_REACHABLE("target_port_not_reachable", false, "Target port not reachable"),
    WIRELESS_DEBUGGING_TURNED_OFF("wireless_debugging_turned_off", false,
            "Android turned wireless debugging off"),
    INTERRUPTED("interrupted", false, "Interrupted"),
    ERROR("error", false, "Error");

    public final String code;
    public final boolean ok;
    public final String text;

    RunReason(String code, boolean ok, String text) {
        this.code = code;
        this.ok = ok;
        this.text = text;
    }

    /** The reason with this code, or null. */
    public static RunReason fromCode(String code) {
        if (code != null) {
            for (RunReason reason : values()) {
                if (reason.code.equals(code)) {
                    return reason;
                }
            }
        }
        return null;
    }

    /**
     * The reason for a failed attempt, from the status line AdbConfigService wrote for it. A line
     * that is not one of the known ones, including any that carries an exception message, is
     * ERROR. The text itself is not kept.
     */
    public static RunReason fromFailureStatus(String status) {
        if (status == null) {
            return ERROR;
        }
        switch (status) {
            case "Failed - no valid IP address":
                return NO_IP;
            case "Failed - port not found":
                return PORT_NOT_FOUND;
            case "Failed - could not switch port":
                return SWITCH_FAILED;
            case "Failed - target port not reachable":
                return TARGET_PORT_NOT_REACHABLE;
            case "Failed - Android turned wireless debugging off":
                return WIRELESS_DEBUGGING_TURNED_OFF;
            case "Failed - interrupted":
                return INTERRUPTED;
            default:
                return ERROR;
        }
    }
}
