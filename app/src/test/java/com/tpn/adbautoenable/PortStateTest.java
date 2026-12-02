package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PortStateTest {
    @Test public void everyStateRoundTripsThroughItsWireValue() {
        for (PortState state : PortState.values()) {
            assertEquals(state, PortState.parse(state.wire));
        }
    }

    @Test public void unknownOrMissingValuesParseAsUnknown() {
        assertEquals(PortState.UNKNOWN, PortState.parse(null));
        assertEquals(PortState.UNKNOWN, PortState.parse(""));
        assertEquals(PortState.UNKNOWN, PortState.parse("something-else"));
    }

    @Test public void freshDiscoveringStaysDiscovering() {
        long start = 1_000;
        assertEquals(PortState.DISCOVERING,
                PortState.effective(PortState.DISCOVERING, start, start + PortState.DISCOVERING_STALE_MS));
    }

    @Test public void staleDiscoveringBecomesUnknown() {
        long start = 1_000;
        assertEquals(PortState.UNKNOWN,
                PortState.effective(PortState.DISCOVERING, start, start + PortState.DISCOVERING_STALE_MS + 1));
    }

    @Test public void discoveringStampedByAnEarlierBootBecomesUnknown() {
        assertEquals(PortState.UNKNOWN, PortState.effective(PortState.DISCOVERING, 500_000, 1_000));
    }

    @Test public void discoveringWithoutATimestampBecomesUnknown() {
        assertEquals(PortState.UNKNOWN, PortState.effective(PortState.DISCOVERING, 0, 1_000));
    }

    @Test public void otherStatesAreReportedAsStoredWhateverTheirAge() {
        for (PortState state : new PortState[] {PortState.UNKNOWN, PortState.DISCOVERED,
                PortState.SWITCHED, PortState.FAILED}) {
            assertEquals(state, PortState.effective(state, 1_000, 10_000_000));
            assertEquals(state, PortState.effective(state, 0, 1_000));
        }
    }
}
