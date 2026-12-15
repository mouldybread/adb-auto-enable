package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DebouncerTest {
    @Test public void nothingIsDueWithoutATrigger() {
        Debouncer debouncer = new Debouncer(3000, 10000);
        assertEquals(-1, debouncer.millisUntilDue(0));
        assertFalse(debouncer.takeIfDue(100000));
    }

    @Test public void aSingleTriggerIsDueAfterTheWindow() {
        Debouncer debouncer = new Debouncer(3000, 10000);
        debouncer.trigger(1000);
        assertEquals(3000, debouncer.millisUntilDue(1000));
        assertFalse(debouncer.takeIfDue(3999));
        assertTrue(debouncer.takeIfDue(4000));
    }

    @Test public void aBurstIsCollapsedIntoOneRun() {
        Debouncer debouncer = new Debouncer(3000, 10000);
        debouncer.trigger(0);
        debouncer.trigger(100);
        debouncer.trigger(200);
        assertFalse(debouncer.takeIfDue(3199));
        assertTrue(debouncer.takeIfDue(3200));
        assertFalse(debouncer.takeIfDue(3300));
    }

    @Test public void aTriggerThatKeepsFiringIsStillRunAtTheMaximumWait() {
        Debouncer debouncer = new Debouncer(3000, 10000);
        for (long t = 0; t <= 9000; t += 1000) {
            debouncer.trigger(t);
        }
        assertEquals(1000, debouncer.millisUntilDue(9000));
        assertTrue(debouncer.takeIfDue(10000));
    }

    @Test public void aTriggerAfterARunStartsANewWindow() {
        Debouncer debouncer = new Debouncer(3000, 10000);
        debouncer.trigger(0);
        assertTrue(debouncer.takeIfDue(3000));
        debouncer.trigger(5000);
        assertFalse(debouncer.takeIfDue(7999));
        assertTrue(debouncer.takeIfDue(8000));
    }

    @Test public void clearDropsAPendingRun() {
        Debouncer debouncer = new Debouncer(3000, 10000);
        debouncer.trigger(0);
        debouncer.clear();
        assertEquals(-1, debouncer.millisUntilDue(0));
        assertFalse(debouncer.takeIfDue(100000));
    }

    @Test public void aMaximumWaitBelowTheWindowIsRaisedToTheWindow() {
        Debouncer debouncer = new Debouncer(3000, 1000);
        debouncer.trigger(0);
        assertEquals(3000, debouncer.millisUntilDue(0));
    }
}
