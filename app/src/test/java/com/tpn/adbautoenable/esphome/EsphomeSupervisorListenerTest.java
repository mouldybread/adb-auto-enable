package com.tpn.adbautoenable.esphome;

import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class EsphomeSupervisorListenerTest {
    private static final EsphomeIdentity IDENTITY =
            new EsphomeIdentity("adb-auto-enable-a1b2c3", "02:00:00:AB:CD:EF");
    private static final DeviceDetails DETAILS = new DeviceDetails("Test TV", "Acme", "ADB Auto Enable");

    private static final class Recorder implements EsphomeSupervisor.Listener {
        private final List<String> events = Collections.synchronizedList(new ArrayList<String>());

        @Override public void onServerStarted(int port) {
            events.add("started:" + port);
        }

        @Override public void onServerStopped() {
            events.add("stopped");
        }

        List<String> snapshot() {
            synchronized (events) {
                return new ArrayList<>(events);
            }
        }
    }

    private EsphomeSupervisor supervisor;

    @After public void tearDown() {
        if (supervisor != null) {
            supervisor.stop();
        }
    }

    /** The first port of a free range of three. The factory of the supervisor cannot throw an IOException. */
    private static int freeBase() {
        try {
            return EsphomeTestSupport.freeRange(3);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static EsphomeSupervisor.ServerFactory factory() {
        return () -> new EsphomeServer(IDENTITY, DETAILS, true, EsphomeLog.NONE)
                .withPorts(freeBase(), 3);
    }

    private static long count(List<String> events, String prefix) {
        long n = 0;
        for (String event : events) {
            if (event.startsWith(prefix)) {
                n++;
            }
        }
        return n;
    }

    @Test public void theListenerIsToldThePortReallyBound() throws Exception {
        Recorder recorder = new Recorder();
        supervisor = new EsphomeSupervisor(factory(), new long[] {50}, 60000, EsphomeLog.NONE)
                .withListener(recorder);
        supervisor.start();
        waitUntil(() -> !recorder.snapshot().isEmpty());
        assertEquals("started:" + supervisor.getPort(), recorder.snapshot().get(0));
        assertTrue(supervisor.getPort() != 0);
    }

    @Test public void stoppingTellsTheListenerAndTheLastCallIsStopped() throws Exception {
        Recorder recorder = new Recorder();
        supervisor = new EsphomeSupervisor(factory(), new long[] {50}, 60000, EsphomeLog.NONE)
                .withListener(recorder);
        supervisor.start();
        waitUntil(() -> !recorder.snapshot().isEmpty());
        supervisor.stop();
        List<String> events = recorder.snapshot();
        assertTrue(events.get(0).startsWith("started:"));
        assertEquals("stopped", events.get(events.size() - 1));
        assertEquals(1, count(events, "started:"));
    }

    @Test public void aServerThatDiedIsReportedAndStartedAgain() throws Exception {
        Recorder recorder = new Recorder();
        supervisor = new EsphomeSupervisor(factory(), new long[] {50}, 100, EsphomeLog.NONE)
                .withListener(recorder);
        supervisor.start();
        waitUntil(() -> !recorder.snapshot().isEmpty());
        supervisor.currentServer().stop();
        waitUntil(() -> recorder.snapshot().size() >= 3);
        List<String> events = recorder.snapshot();
        assertTrue(events.get(0).startsWith("started:"));
        assertEquals("stopped", events.get(1));
        assertTrue(events.get(2).startsWith("started:"));
    }

    @Test public void aListenerThatThrowsDoesNotStopTheSupervisor() throws Exception {
        EsphomeSupervisor.Listener bad = new EsphomeSupervisor.Listener() {
            @Override public void onServerStarted(int port) {
                throw new IllegalStateException("started");
            }

            @Override public void onServerStopped() {
                throw new IllegalStateException("stopped");
            }
        };
        supervisor = new EsphomeSupervisor(factory(), new long[] {50}, 60000, EsphomeLog.NONE)
                .withListener(bad);
        supervisor.start();
        waitUntil(supervisor::isServerRunning);
        supervisor.stop();
        assertTrue(!supervisor.isServerRunning());
    }
}
