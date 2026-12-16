package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RunRecorderTest {
    private static final class MemoryStore implements RunStore {
        boolean enabled = true;
        RunRecord record;
        int saves;

        @Override public boolean enabled() {
            return enabled;
        }

        @Override public RunRecord load() {
            return record;
        }

        @Override public void save(RunRecord value) {
            record = value;
            saves++;
        }
    }

    @Test public void nothingIsWrittenWhileTheFeatureIsOff() {
        MemoryStore store = new MemoryStore();
        store.enabled = false;
        assertFalse(new RunRecorder(store, () -> 1L).record(RunReason.OK));
        assertEquals(0, store.saves);
        assertNull(store.record);
    }

    @Test public void aSuccessCountsOneRunAndNoFailure() {
        MemoryStore store = new MemoryStore();
        assertTrue(new RunRecorder(store, () -> 1234L).record(RunReason.OK));
        assertEquals(1, store.record.runs);
        assertEquals(0, store.record.failures);
        assertEquals(1234L, store.record.lastAtMillis);
        assertEquals(RunReason.OK, store.record.lastReason);
        assertNull(store.record.lastFailureReason);
    }

    @Test public void aFailureCountsARunAndAFailureAndKeepsItsReason() {
        MemoryStore store = new MemoryStore();
        new RunRecorder(store, () -> 5L).record(RunReason.PORT_NOT_FOUND);
        assertEquals(1, store.record.runs);
        assertEquals(1, store.record.failures);
        assertEquals(RunReason.PORT_NOT_FOUND, store.record.lastReason);
        assertEquals(RunReason.PORT_NOT_FOUND, store.record.lastFailureReason);
    }

    @Test public void theLastFailureSurvivesALaterSuccess() {
        MemoryStore store = new MemoryStore();
        long[] now = {100L};
        RunRecorder recorder = new RunRecorder(store, () -> now[0]);
        recorder.record(RunReason.NO_IP);
        now[0] = 200L;
        recorder.record(RunReason.OK_PORT_SWITCHING_OFF);
        assertEquals(2, store.record.runs);
        assertEquals(1, store.record.failures);
        assertEquals(200L, store.record.lastAtMillis);
        assertEquals(RunReason.OK_PORT_SWITCHING_OFF, store.record.lastReason);
        assertEquals(RunReason.NO_IP, store.record.lastFailureReason);
    }

    @Test public void aNewerFailureReplacesTheOlderOne() {
        MemoryStore store = new MemoryStore();
        RunRecorder recorder = new RunRecorder(store, () -> 1L);
        recorder.record(RunReason.NO_IP);
        recorder.record(RunReason.SWITCH_FAILED);
        assertEquals(2, store.record.failures);
        assertEquals(RunReason.SWITCH_FAILED, store.record.lastFailureReason);
    }

    @Test public void theCountsStartAgainWhenTheFeatureIsTurnedOnLater() {
        MemoryStore store = new MemoryStore();
        RunRecorder recorder = new RunRecorder(store, () -> 1L);
        store.enabled = false;
        recorder.record(RunReason.OK);
        store.enabled = true;
        recorder.record(RunReason.OK);
        assertEquals(1, store.record.runs);
    }
}
