package com.tpn.adbautoenable.esphome;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Reads the value of every entity that has a state. The cheap values (settings, preferences)
 * are read on every call. The two probes (the target port answers, the port ADB is on) are
 * read at most every 15 seconds, and the uptime at most every 60 seconds; in between the last
 * answer is reused. A value that cannot be read or is not known is missing, never a guess.
 * The state of the two controls that have one (the switch and the number) is read only when
 * the caller says the controls are on.
 */
public final class StateReader {
    public static final long PROBE_INTERVAL_MS = 15000L;
    public static final long UPTIME_INTERVAL_MS = 60000L;

    private final AdbStateSource source;
    private final LongSupplier clock;

    private boolean probed;
    private long probedAt;
    private StateValue targetPort = StateValue.MISSING;
    private StateValue adbPort = StateValue.MISSING;
    private boolean uptimeRead;
    private long uptimeAt;
    private StateValue uptime = StateValue.MISSING;

    public StateReader(AdbStateSource source, LongSupplier clock) {
        this.source = source;
        this.clock = clock;
    }

    public StateReader(AdbStateSource source) {
        this(source, () -> System.nanoTime() / 1000000L);
    }

    /** The value of every entity except the buttons, controls not included. */
    public Map<Entity, StateValue> read() {
        return read(false);
    }

    /** The value of every entity except the buttons, in the order of the catalog. */
    public synchronized Map<Entity, StateValue> read(boolean controlsOn) {
        long now = clock.getAsLong();
        if (!probed || now - probedAt >= PROBE_INTERVAL_MS) {
            targetPort = readFlag(source::targetPortAnswers);
            adbPort = readPort();
            probed = true;
            probedAt = now;
        }
        if (!uptimeRead || now - uptimeAt >= UPTIME_INTERVAL_MS) {
            uptime = readUptime();
            uptimeRead = true;
            uptimeAt = now;
        }
        RunRecord run;
        try {
            run = source.lastRun();
        } catch (Throwable t) {
            run = null;
        }
        Map<Entity, StateValue> values = new LinkedHashMap<>();
        for (Entity entity : EntityCatalog.listed(controlsOn)) {
            if (entity.kind != Entity.Kind.BUTTON) {
                values.put(entity, valueOf(entity.objectId, run));
            }
        }
        return values;
    }

    private StateValue valueOf(String objectId, RunRecord run) {
        switch (objectId) {
            case EntityCatalog.WIRELESS_DEBUGGING:
                return readFlag(source::wirelessDebuggingOn);
            case EntityCatalog.ADB_TARGET_PORT:
                return targetPort;
            case EntityCatalog.BOOT_PROBLEM:
                return run == null ? StateValue.MISSING : StateValue.flag(!run.lastReason.ok);
            case EntityCatalog.PAIRED:
                return readFlag(source::paired);
            case EntityCatalog.SECURE_SETTINGS:
                return readFlag(source::secureSettingsGranted);
            case EntityCatalog.ADB_PORT:
                return adbPort;
            case EntityCatalog.BOOT_RUNS:
                return StateValue.number(run == null ? 0f : (float) run.runs);
            case EntityCatalog.BOOT_FAILURES:
                return StateValue.number(run == null ? 0f : (float) run.failures);
            case EntityCatalog.UPTIME:
                return uptime;
            case EntityCatalog.LAST_BOOT_RESULT:
                return run == null ? StateValue.MISSING : StateValue.text(run.lastReason.text);
            case EntityCatalog.LAST_BOOT_TIME:
                return run == null || run.lastAtMillis <= 0
                        ? StateValue.MISSING
                        : StateValue.text(Instant.ofEpochMilli(run.lastAtMillis)
                                .truncatedTo(ChronoUnit.SECONDS).toString());
            case EntityCatalog.LAST_FAILURE:
                return run == null || run.lastFailureReason == null
                        ? StateValue.MISSING
                        : StateValue.text(run.lastFailureReason.text);
            case EntityCatalog.PORT_STATE:
                return readText(source::portState);
            case EntityCatalog.LAST_RECOVERY:
                return readText(source::lastRecovery);
            case EntityCatalog.ANDROID_VERSION:
                return readText(source::androidVersion);
            case EntityCatalog.PORT_SWITCHING:
                return readFlag(source::portSwitchingOn);
            case EntityCatalog.TARGET_PORT:
                return readTargetPortSetting();
            default:
                return StateValue.MISSING;
        }
    }

    private static StateValue readFlag(Supplier<Boolean> supplier) {
        try {
            Boolean value = supplier.get();
            return value == null ? StateValue.MISSING : StateValue.flag(value);
        } catch (Throwable t) {
            return StateValue.MISSING;
        }
    }

    private static StateValue readText(Supplier<String> supplier) {
        try {
            return StateValue.text(supplier.get());
        } catch (Throwable t) {
            return StateValue.MISSING;
        }
    }

    private StateValue readPort() {
        try {
            int port = source.adbPort();
            return port > 0 ? StateValue.text(Integer.toString(port)) : StateValue.MISSING;
        } catch (Throwable t) {
            return StateValue.MISSING;
        }
    }

    private StateValue readTargetPortSetting() {
        try {
            int port = source.targetPortSetting();
            return port > 0 ? StateValue.number(port) : StateValue.MISSING;
        } catch (Throwable t) {
            return StateValue.MISSING;
        }
    }

    private StateValue readUptime() {
        try {
            long seconds = source.uptimeSeconds();
            return seconds >= 0 ? StateValue.number(seconds) : StateValue.MISSING;
        } catch (Throwable t) {
            return StateValue.MISSING;
        }
    }
}
