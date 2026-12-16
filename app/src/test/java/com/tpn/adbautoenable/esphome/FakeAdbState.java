package com.tpn.adbautoenable.esphome;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** A state source for the tests: every value can be changed, every call is counted. */
final class FakeAdbState implements AdbStateSource {
    volatile Boolean wirelessDebugging = Boolean.TRUE;
    volatile Boolean targetPort = Boolean.TRUE;
    volatile Boolean paired = Boolean.TRUE;
    volatile Boolean secureSettings = Boolean.TRUE;
    volatile int adbPort = 5555;
    volatile long uptime = 1234;
    volatile String portState = "switched";
    volatile String lastRecovery = "healthy";
    volatile String androidVersion = "Android 14 (API 34)";
    volatile RunRecord lastRun =
            new RunRecord(5, 2, 1700000000000L, RunReason.OK, RunReason.PORT_NOT_FOUND);
    volatile boolean failReads;

    /** The controls setting. Off by default, as in the app. */
    volatile boolean controls;
    volatile Boolean portSwitching = Boolean.TRUE;
    volatile int targetPortValue = 5555;

    final AtomicInteger probeCalls = new AtomicInteger();
    final AtomicInteger uptimeCalls = new AtomicInteger();
    final AtomicInteger runSetupCalls = new AtomicInteger();
    final AtomicInteger switchPortCalls = new AtomicInteger();
    final AtomicInteger findPortCalls = new AtomicInteger();
    final AtomicInteger permissionCalls = new AtomicInteger();
    final List<Boolean> portSwitchingSets = new CopyOnWriteArrayList<>();
    final List<Integer> targetPortsSet = new CopyOnWriteArrayList<>();

    private void check() {
        if (failReads) {
            throw new IllegalStateException("the fake fails on purpose");
        }
    }

    @Override public Boolean wirelessDebuggingOn() {
        check();
        return wirelessDebugging;
    }

    @Override public Boolean targetPortAnswers() {
        probeCalls.incrementAndGet();
        check();
        return targetPort;
    }

    @Override public Boolean paired() {
        check();
        return paired;
    }

    @Override public Boolean secureSettingsGranted() {
        check();
        return secureSettings;
    }

    @Override public int adbPort() {
        check();
        return adbPort;
    }

    @Override public long uptimeSeconds() {
        uptimeCalls.incrementAndGet();
        check();
        return uptime;
    }

    @Override public String portState() {
        check();
        return portState;
    }

    @Override public String lastRecovery() {
        check();
        return lastRecovery;
    }

    @Override public String androidVersion() {
        check();
        return androidVersion;
    }

    @Override public RunRecord lastRun() {
        check();
        return lastRun;
    }

    @Override public void runSetupNow() {
        runSetupCalls.incrementAndGet();
    }

    @Override public boolean controlsEnabled() {
        return controls;
    }

    @Override public Boolean portSwitchingOn() {
        check();
        return portSwitching;
    }

    @Override public int targetPortSetting() {
        check();
        return targetPortValue;
    }

    @Override public void setPortSwitching(boolean enabled) {
        portSwitchingSets.add(enabled);
        portSwitching = enabled;
    }

    @Override public boolean setTargetPort(int port) {
        targetPortsSet.add(port);
        targetPortValue = port;
        return true;
    }

    @Override public void switchPortNow() {
        switchPortCalls.incrementAndGet();
    }

    @Override public void findPortNow() {
        findPortCalls.incrementAndGet();
    }

    @Override public void requestPermissionNow() {
        permissionCalls.incrementAndGet();
    }
}
