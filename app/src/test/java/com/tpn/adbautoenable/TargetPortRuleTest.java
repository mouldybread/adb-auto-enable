package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TargetPortRuleTest {
    @Test public void thePortRangeIsOneToSixtyFiveThousandFiveHundredThirtyFive() {
        assertEquals(1, TargetPortRule.MIN);
        assertEquals(65535, TargetPortRule.MAX);
    }

    @Test public void validPorts() {
        assertTrue(TargetPortRule.isValid(1));
        assertTrue(TargetPortRule.isValid(5555));
        assertTrue(TargetPortRule.isValid(65535));
    }

    @Test public void invalidPorts() {
        assertFalse(TargetPortRule.isValid(0));
        assertFalse(TargetPortRule.isValid(-1));
        assertFalse(TargetPortRule.isValid(65536));
        assertFalse(TargetPortRule.isValid(Integer.MAX_VALUE));
        assertFalse(TargetPortRule.isValid(Integer.MIN_VALUE));
    }

    @Test public void wholeNumbersInRangeStandForAPort() {
        assertEquals(1, TargetPortRule.fromNumber(1f));
        assertEquals(5555, TargetPortRule.fromNumber(5555f));
        assertEquals(65535, TargetPortRule.fromNumber(65535f));
    }

    @Test public void numbersOutOfRangeAreRefused() {
        assertEquals(-1, TargetPortRule.fromNumber(0f));
        assertEquals(-1, TargetPortRule.fromNumber(-5555f));
        assertEquals(-1, TargetPortRule.fromNumber(65536f));
        assertEquals(-1, TargetPortRule.fromNumber(1e10f));
    }

    @Test public void fractionsAreRefused() {
        assertEquals(-1, TargetPortRule.fromNumber(5555.5f));
        assertEquals(-1, TargetPortRule.fromNumber(0.5f));
        assertEquals(-1, TargetPortRule.fromNumber(1.0001f));
    }

    @Test public void notANumberAndInfinitiesAreRefused() {
        assertEquals(-1, TargetPortRule.fromNumber(Float.NaN));
        assertEquals(-1, TargetPortRule.fromNumber(Float.POSITIVE_INFINITY));
        assertEquals(-1, TargetPortRule.fromNumber(Float.NEGATIVE_INFINITY));
    }
}
