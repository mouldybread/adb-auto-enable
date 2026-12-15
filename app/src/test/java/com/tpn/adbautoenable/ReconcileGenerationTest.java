package com.tpn.adbautoenable;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ReconcileGenerationTest {
    @Test public void aNewTokenIsCurrent() {
        ReconcileGeneration generation = new ReconcileGeneration();
        assertTrue(generation.isCurrent(generation.begin()));
    }

    @Test public void aNewerTokenMakesTheOlderOneStale() {
        ReconcileGeneration generation = new ReconcileGeneration();
        long older = generation.begin();
        long newer = generation.begin();
        assertFalse(generation.isCurrent(older));
        assertTrue(generation.isCurrent(newer));
    }

    @Test public void cancelMakesEveryTokenStale() {
        ReconcileGeneration generation = new ReconcileGeneration();
        long token = generation.begin();
        generation.cancel();
        assertFalse(generation.isCurrent(token));
    }
}
