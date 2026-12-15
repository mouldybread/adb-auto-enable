package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Map;

public class StateReaderTest {
    private static StateValue get(Map<Entity, StateValue> values, String objectId) {
        return values.get(EntityCatalog.byObjectId(objectId));
    }

    @Test public void readsEveryEntityExceptTheButton() {
        Map<Entity, StateValue> values =
                new StateReader(new FakeAdbState(), () -> 0L).read();
        assertEquals(15, values.size());
        assertEquals(StateValue.flag(true), get(values, EntityCatalog.WIRELESS_DEBUGGING));
        assertEquals(StateValue.flag(true), get(values, EntityCatalog.ADB_TARGET_PORT));
        assertEquals(StateValue.flag(false), get(values, EntityCatalog.BOOT_PROBLEM));
        assertEquals(StateValue.flag(true), get(values, EntityCatalog.PAIRED));
        assertEquals(StateValue.flag(true), get(values, EntityCatalog.SECURE_SETTINGS));
        assertEquals(StateValue.number(5555f), get(values, EntityCatalog.ADB_PORT));
        assertEquals(StateValue.number(5f), get(values, EntityCatalog.BOOT_RUNS));
        assertEquals(StateValue.number(2f), get(values, EntityCatalog.BOOT_FAILURES));
        assertEquals(StateValue.number(1234f), get(values, EntityCatalog.UPTIME));
        assertEquals(StateValue.text("OK"), get(values, EntityCatalog.LAST_BOOT_RESULT));
        assertEquals(StateValue.text("2023-11-14T22:13:20Z"),
                get(values, EntityCatalog.LAST_BOOT_TIME));
        assertEquals(StateValue.text("Port not found"), get(values, EntityCatalog.LAST_FAILURE));
        assertEquals(StateValue.text("switched"), get(values, EntityCatalog.PORT_STATE));
        assertEquals(StateValue.text("healthy"), get(values, EntityCatalog.LAST_RECOVERY));
        assertEquals(StateValue.text("Android 14 (API 34)"),
                get(values, EntityCatalog.ANDROID_VERSION));
    }

    @Test public void aFailedLastRunIsAProblem() {
        FakeAdbState state = new FakeAdbState();
        state.lastRun = new RunRecord(1, 1, 1700000000000L, RunReason.NO_IP, RunReason.NO_IP);
        Map<Entity, StateValue> values = new StateReader(state, () -> 0L).read();
        assertEquals(StateValue.flag(true), get(values, EntityCatalog.BOOT_PROBLEM));
        assertEquals(StateValue.text("No IP address"), get(values, EntityCatalog.LAST_BOOT_RESULT));
    }

    @Test public void withNoRunTheCountsAreZeroAndTheRestIsMissing() {
        FakeAdbState state = new FakeAdbState();
        state.lastRun = null;
        Map<Entity, StateValue> values = new StateReader(state, () -> 0L).read();
        assertEquals(StateValue.number(0f), get(values, EntityCatalog.BOOT_RUNS));
        assertEquals(StateValue.number(0f), get(values, EntityCatalog.BOOT_FAILURES));
        assertTrue(get(values, EntityCatalog.BOOT_PROBLEM).isMissing());
        assertTrue(get(values, EntityCatalog.LAST_BOOT_RESULT).isMissing());
        assertTrue(get(values, EntityCatalog.LAST_BOOT_TIME).isMissing());
        assertTrue(get(values, EntityCatalog.LAST_FAILURE).isMissing());
    }

    @Test public void noFailureRecordedMeansTheLastFailureIsMissing() {
        FakeAdbState state = new FakeAdbState();
        state.lastRun = new RunRecord(3, 0, 1700000000000L, RunReason.OK, null);
        Map<Entity, StateValue> values = new StateReader(state, () -> 0L).read();
        assertTrue(get(values, EntityCatalog.LAST_FAILURE).isMissing());
        assertEquals(StateValue.flag(false), get(values, EntityCatalog.BOOT_PROBLEM));
    }

    @Test public void unknownValuesAreMissing() {
        FakeAdbState state = new FakeAdbState();
        state.wirelessDebugging = null;
        state.targetPort = null;
        state.adbPort = -1;
        state.uptime = -1;
        state.portState = null;
        state.lastRecovery = "";
        Map<Entity, StateValue> values = new StateReader(state, () -> 0L).read();
        assertTrue(get(values, EntityCatalog.WIRELESS_DEBUGGING).isMissing());
        assertTrue(get(values, EntityCatalog.ADB_TARGET_PORT).isMissing());
        assertTrue(get(values, EntityCatalog.ADB_PORT).isMissing());
        assertTrue(get(values, EntityCatalog.UPTIME).isMissing());
        assertTrue(get(values, EntityCatalog.PORT_STATE).isMissing());
        assertTrue(get(values, EntityCatalog.LAST_RECOVERY).isMissing());
    }

    @Test public void aSourceThatThrowsGivesMissingValues() {
        FakeAdbState state = new FakeAdbState();
        state.failReads = true;
        Map<Entity, StateValue> values = new StateReader(state, () -> 0L).read();
        assertEquals(15, values.size());
        assertTrue(get(values, EntityCatalog.WIRELESS_DEBUGGING).isMissing());
        assertTrue(get(values, EntityCatalog.ADB_TARGET_PORT).isMissing());
        assertTrue(get(values, EntityCatalog.ADB_PORT).isMissing());
        assertTrue(get(values, EntityCatalog.UPTIME).isMissing());
        assertTrue(get(values, EntityCatalog.ANDROID_VERSION).isMissing());
        assertEquals(StateValue.number(0f), get(values, EntityCatalog.BOOT_RUNS));
    }

    @Test public void theProbesAreReadAtMostEveryFifteenSeconds() {
        FakeAdbState state = new FakeAdbState();
        long[] now = {1000L};
        StateReader reader = new StateReader(state, () -> now[0]);
        reader.read();
        assertEquals(1, state.probeCalls.get());
        state.targetPort = Boolean.FALSE;
        now[0] = 1000L + StateReader.PROBE_INTERVAL_MS - 1;
        Map<Entity, StateValue> cached = reader.read();
        assertEquals(1, state.probeCalls.get());
        assertEquals(StateValue.flag(true), get(cached, EntityCatalog.ADB_TARGET_PORT));
        now[0] = 1000L + StateReader.PROBE_INTERVAL_MS;
        Map<Entity, StateValue> fresh = reader.read();
        assertEquals(2, state.probeCalls.get());
        assertEquals(StateValue.flag(false), get(fresh, EntityCatalog.ADB_TARGET_PORT));
    }

    @Test public void theUptimeIsReadAtMostEverySixtySeconds() {
        FakeAdbState state = new FakeAdbState();
        long[] now = {0L};
        StateReader reader = new StateReader(state, () -> now[0]);
        reader.read();
        now[0] = StateReader.UPTIME_INTERVAL_MS - 1;
        reader.read();
        assertEquals(1, state.uptimeCalls.get());
        state.uptime = 1300;
        now[0] = StateReader.UPTIME_INTERVAL_MS;
        Map<Entity, StateValue> fresh = reader.read();
        assertEquals(2, state.uptimeCalls.get());
        assertEquals(StateValue.number(1300f), get(fresh, EntityCatalog.UPTIME));
    }

    @Test public void theCheapValuesAreReadEveryTime() {
        FakeAdbState state = new FakeAdbState();
        StateReader reader = new StateReader(state, () -> 0L);
        reader.read();
        state.paired = Boolean.FALSE;
        state.portState = "failed";
        Map<Entity, StateValue> values = reader.read();
        assertEquals(StateValue.flag(false), get(values, EntityCatalog.PAIRED));
        assertEquals(StateValue.text("failed"), get(values, EntityCatalog.PORT_STATE));
    }
}
