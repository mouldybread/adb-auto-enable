package com.tpn.adbautoenable.esphome;

/**
 * Where the entities get their values, and what the Run setup now button does. The real one is
 * PrefsAdbStateSource. A null (or -1 for the port) means the value is not known, and it is sent
 * as missing. The methods may block for a moment (the probes open sockets) and may throw: the
 * reader treats a throw as not known. They are never called on the main thread.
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
}
