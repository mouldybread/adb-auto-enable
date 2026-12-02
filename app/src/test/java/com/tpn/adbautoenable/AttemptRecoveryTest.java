package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class AttemptRecoveryTest {
    private static final String IP = "192.168.1.20";
    private static final String LOOPBACK = "127.0.0.1";

    private long now;
    private final List<String> asked = new ArrayList<>();
    private final AttemptRecovery.Clock clock = () -> now;
    private final AttemptRecovery.Sleeper sleeper = millis -> now += millis;

    private CurrentPortResolver.Probe opensAt(long openAtMillis) {
        return (host, port) -> {
            asked.add(host + ":" + port);
            return now >= openAtMillis;
        };
    }

    @Test public void aPortThatAlreadyAnswersIsFoundWithoutWaiting() throws Exception {
        assertTrue(AttemptRecovery.targetAnswers(IP, 5555, opensAt(0), clock, sleeper, 5000, 500));
        assertEquals(0, now);
        assertEquals(1, asked.size());
    }

    @Test public void aPortThatOpensLaterIsFoundOnceItDoes() throws Exception {
        assertTrue(AttemptRecovery.targetAnswers(IP, 5555, opensAt(1500), clock, sleeper, 5000, 500));
        assertEquals(1500, now);
    }

    @Test public void aPortThatNeverOpensIsGivenUpOnAfterTheWait() throws Exception {
        assertFalse(AttemptRecovery.targetAnswers(IP, 5555, opensAt(Long.MAX_VALUE), clock, sleeper, 2000, 500));
        assertEquals(2000, now);
        // Probed at 0, 500, 1000, 1500 and 2000, two hosts each time.
        assertEquals(10, asked.size());
    }

    @Test public void aPortThatOpensAfterTheWaitIsNotFound() throws Exception {
        assertFalse(AttemptRecovery.targetAnswers(IP, 5555, opensAt(2600), clock, sleeper, 2000, 500));
    }

    @Test public void aZeroWaitProbesOnce() throws Exception {
        assertFalse(AttemptRecovery.targetAnswers(IP, 5555, opensAt(Long.MAX_VALUE), clock, sleeper, 0, 500));
        assertEquals(0, now);
        assertEquals(2, asked.size());
    }

    @Test public void onlyTheTargetPortIsProbed() throws Exception {
        AttemptRecovery.targetAnswers(IP, 5555, opensAt(Long.MAX_VALUE), clock, sleeper, 1000, 500);
        for (String endpoint : asked) {
            assertTrue(endpoint, endpoint.endsWith(":5555"));
        }
    }

    @Test public void aLoopbackDeviceIpIsProbedOncePerRound() throws Exception {
        AttemptRecovery.targetAnswers(LOOPBACK, 5555, opensAt(Long.MAX_VALUE), clock, sleeper, 1000, 500);
        // Probed at 0, 500 and 1000, one host each time.
        assertEquals(3, asked.size());
    }

    @Test public void aMissingDeviceIpStillChecksLoopback() throws Exception {
        assertTrue(AttemptRecovery.targetAnswers(null, 5555, opensAt(0), clock, sleeper, 1000, 500));
        assertEquals(1, asked.size());
        assertEquals(LOOPBACK + ":5555", asked.get(0));
    }

    @Test public void aZeroPollIntervalStillEnds() throws Exception {
        assertFalse(AttemptRecovery.targetAnswers(LOOPBACK, 5555, opensAt(Long.MAX_VALUE), clock, sleeper, 3, 0));
        assertEquals(3, now);
    }
}
