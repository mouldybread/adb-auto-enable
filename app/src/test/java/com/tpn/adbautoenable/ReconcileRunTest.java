package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;

public class ReconcileRunTest {
    private static final class FakeEnv implements ReconcileRun.Env {
        boolean enabled;
        boolean enableWorks = true;
        boolean portAnswers;
        int rediscoverSucceedsOnCall = Integer.MAX_VALUE;
        int writes;
        int answerChecks;
        int rediscoverCalls;

        @Override public boolean settingEnabled() {
            return enabled;
        }

        @Override public void enableSetting() {
            writes++;
            if (enableWorks) {
                enabled = true;
            }
        }

        @Override public boolean knownPortAnswers() {
            answerChecks++;
            return portAnswers;
        }

        @Override public boolean rediscoverPort() {
            rediscoverCalls++;
            return rediscoverCalls >= rediscoverSucceedsOnCall;
        }
    }

    private final FakeEnv env = new FakeEnv();
    private final ReconcileGeneration generation = new ReconcileGeneration();
    private final List<Long> sleeps = new ArrayList<>();
    private final AttemptRecovery.Sleeper sleeper = millis -> sleeps.add(millis);
    private long token;

    @Before public void setUp() {
        token = generation.begin();
    }

    private ReconcileRun.Outcome run() throws Exception {
        return ReconcileRun.run(env, generation, token, ReconcileBackoff.DEFAULT_MILLIS, sleeper);
    }

    @Test public void aHealthyDeviceIsLeftAlone() throws Exception {
        env.enabled = true;
        env.portAnswers = true;
        assertEquals(ReconcileRun.Outcome.HEALTHY, run());
        assertEquals(0, env.writes);
        assertEquals(0, env.rediscoverCalls);
        assertEquals(Collections.emptyList(), sleeps);
    }

    @Test public void aMovedPortIsRediscoveredWithoutWaiting() throws Exception {
        env.enabled = true;
        env.rediscoverSucceedsOnCall = 1;
        assertEquals(ReconcileRun.Outcome.RECOVERED, run());
        assertEquals(0, env.writes);
        assertEquals(Collections.emptyList(), sleeps);
    }

    @Test public void aSettingThatIsOffIsWrittenThenThePortIsRediscovered() throws Exception {
        env.rediscoverSucceedsOnCall = 1;
        assertEquals(ReconcileRun.Outcome.RECOVERED, run());
        assertEquals(1, env.writes);
        assertEquals(Arrays.asList(1500L), sleeps);
    }

    @Test public void thePortIsNotProbedWhileTheSettingIsOff() throws Exception {
        env.enableWorks = false;
        run();
        assertEquals(0, env.answerChecks);
    }

    @Test public void aSettingThatIsOffAndAPortThatAnswersEndsRecovered() throws Exception {
        env.portAnswers = true;
        assertEquals(ReconcileRun.Outcome.RECOVERED, run());
        assertEquals(1, env.writes);
        assertEquals(0, env.rediscoverCalls);
    }

    @Test public void aRefusedWriteIsNotRetriedInALoop() throws Exception {
        env.enableWorks = false;
        assertEquals(ReconcileRun.Outcome.REFUSED, run());
        assertEquals(1, env.writes);
        assertEquals(Arrays.asList(1500L), sleeps);
    }

    @Test public void aSettingThatAndroidTurnsOffAgainIsNotWrittenTwice() throws Exception {
        AttemptRecovery.Sleeper reverting = millis -> {
            sleeps.add(millis);
            env.enabled = false;
        };
        assertEquals(ReconcileRun.Outcome.REFUSED,
                ReconcileRun.run(env, generation, token, ReconcileBackoff.DEFAULT_MILLIS, reverting));
        assertEquals(1, env.writes);
    }

    @Test public void aPortThatIsNeverFoundUsesTheWholeScheduleAndStops() throws Exception {
        env.enabled = true;
        assertEquals(ReconcileRun.Outcome.EXHAUSTED, run());
        assertEquals(Arrays.asList(1500L, 5000L, 15000L), sleeps);
        assertEquals(4, env.rediscoverCalls);
    }

    @Test public void aPortFoundOnALaterTryEndsTheRun() throws Exception {
        env.enabled = true;
        env.rediscoverSucceedsOnCall = 3;
        assertEquals(ReconcileRun.Outcome.RECOVERED, run());
        assertEquals(Arrays.asList(1500L, 5000L), sleeps);
    }

    @Test public void anEmptyScheduleTriesOnceAndStops() throws Exception {
        env.enabled = true;
        assertEquals(ReconcileRun.Outcome.EXHAUSTED,
                ReconcileRun.run(env, generation, token, new long[0], sleeper));
        assertEquals(1, env.rediscoverCalls);
        assertEquals(Collections.emptyList(), sleeps);
    }

    @Test public void aNewerTriggerCancelsARunThatHasNotStarted() throws Exception {
        env.enabled = true;
        generation.begin();
        assertEquals(ReconcileRun.Outcome.CANCELLED, run());
        assertEquals(0, env.answerChecks);
        assertEquals(0, env.rediscoverCalls);
    }

    @Test public void aNewerTriggerCancelsARunThatIsWaiting() throws Exception {
        env.enabled = true;
        AttemptRecovery.Sleeper cancelling = millis -> {
            sleeps.add(millis);
            generation.cancel();
        };
        assertEquals(ReconcileRun.Outcome.CANCELLED,
                ReconcileRun.run(env, generation, token, ReconcileBackoff.DEFAULT_MILLIS, cancelling));
        assertEquals(1, env.rediscoverCalls);
    }
}
