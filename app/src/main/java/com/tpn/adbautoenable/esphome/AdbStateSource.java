package com.tpn.adbautoenable.esphome;

/**
 * Where the entities get their values, and what the buttons and controls do. The real one is
 * PrefsAdbStateSource. A null (or -1 for the port) means the value is not known, and it is sent
 * as missing. The methods may block for a moment (the probes open sockets) and may throw: the
 * reader treats a throw as not known. They are never called on the main thread. Every action
 * must return at once: the work runs on its own thread.
 *
 * The control methods have defaults (controls off, nothing known, nothing done) so that a source
 * written before the controls existed still works and lists no controls.
 */
public interface AdbStateSource {
    Boolean wirelessDebuggingOn();

    /** Probe: does the ADB target port answer. */
    Boolean targetPortAnswers();

    Boolean paired();

    Boolean secureSettingsGranted();

    /** Probe: the port ADB is reachable on, or -1. */
    int adbPort();

    /** Seconds since the device booted, or -1. */
    long uptimeSeconds();

    /** One of the port state words (unknown, discovering, discovered, switched, failed). */
    String portState();

    /** One of healthy, recovered, refused, exhausted, or null. */
    String lastRecovery();

    String androidVersion();

    /** The recorded boot runs, or null when none was recorded yet. */
    RunRecord lastRun();

    /** Starts the same boot setup as POST /api/test. Must return at once. */
    void runSetupNow();

    /** Whether the controls are listed and obeyed (esphome_controls_enabled). Read live. */
    default boolean controlsEnabled() {
        return false;
    }

    /** The port switching setting, or null when not known. */
    default Boolean portSwitchingOn() {
        return null;
    }

    /** The target port setting, or -1 when not known. */
    default int targetPortSetting() {
        return -1;
    }

    /** Same as POST /api/switchport. */
    default void setPortSwitching(boolean enabled) {}

    /** Same as POST /api/port. False when the port was not accepted. The caller has checked the range. */
    default boolean setTargetPort(int port) {
        return false;
    }

    /** Same as POST /api/switch. Must return at once. */
    default void switchPortNow() {}

    /** Same as POST /api/findport. Must return at once. */
    default void findPortNow() {}

    /** Same as POST /api/permission. Must return at once. */
    default void requestPermissionNow() {}
}
