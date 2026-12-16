package com.tpn.adbautoenable.esphome;

import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.freeRange;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.hold;
import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Test;

public class EsphomeSupervisorTest {
    private static final EsphomeIdentity IDENTITY =
            new EsphomeIdentity("adb-auto-enable-a1b2c3", "02:00:00:AB:CD:EF");
    private static final DeviceDetails DETAILS = new DeviceDetails("Test TV", "Acme", "ADB Auto Enable");

    private final List<EsphomeSupervisor> supervisors = new ArrayList<>();
    private final List<ServerSocket> held = new ArrayList<>();

    @After public void tearDown() {
        for (EsphomeSupervisor supervisor : supervisors) {
            supervisor.stop();
        }
        for (ServerSocket socket : held) {
            EsphomeTestSupport.close(socket);
        }
    }

    private EsphomeSupervisor newSupervisor(int base, long[] delays, long checkMs) {
        EsphomeSupervisor supervisor = new EsphomeSupervisor(
                () -> new EsphomeServer(IDENTITY, DETAILS, true, EsphomeLog.NONE).withPorts(base, 3),
                delays, checkMs, EsphomeLog.NONE);
        supervisors.add(supervisor);
        return supervisor;
    }

    @Test public void doesNothingUntilItIsStarted() {
        AtomicInteger created = new AtomicInteger();
        EsphomeSupervisor supervisor = new EsphomeSupervisor(() -> {
            created.incrementAndGet();
            return new EsphomeServer(IDENTITY, DETAILS, true, EsphomeLog.NONE);
        }, EsphomeLog.NONE);
        supervisors.add(supervisor);
        assertEquals(0, created.get());
        assertFalse(supervisor.isServerRunning());
        assertEquals(EsphomeSettings.PREFERRED_PORT, supervisor.getPort());
    }

    @Test public void startsTheServer() throws Exception {
        int base = freeRange(3);
        EsphomeSupervisor supervisor = newSupervisor(base, new long[] {20}, 50);
        supervisor.start();
        waitUntil(supervisor::isServerRunning);
        assertEquals(base, supervisor.getPort());
        assertEquals(0, supervisor.failedStarts());
    }

    @Test public void retriesWhileEveryPortIsBusyAndStartsWhenOneIsFree() throws Exception {
        int base = freeRange(3);
        List<ServerSocket> busy = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            busy.add(hold(base + i));
        }
        held.addAll(busy);
        EsphomeSupervisor supervisor = newSupervisor(base, new long[] {20, 20, 20}, 50);
        supervisor.start();
        waitUntil(() -> supervisor.failedStarts() >= 4);
        assertFalse(supervisor.isServerRunning());
        assertEquals(EsphomeSettings.PREFERRED_PORT, supervisor.getPort());

        busy.get(1).close();
        waitUntil(supervisor::isServerRunning);
        assertEquals(base + 1, supervisor.getPort());
    }

    @Test public void startsAServerThatDiedAgain() throws Exception {
        int base = freeRange(3);
        EsphomeSupervisor supervisor = newSupervisor(base, new long[] {20}, 50);
        supervisor.start();
        waitUntil(supervisor::isServerRunning);
        EsphomeServer first = supervisor.currentServer();
        first.stop();
        waitUntil(() -> supervisor.currentServer() != null
                && supervisor.currentServer() != first && supervisor.isServerRunning());
        assertNotSame(first, supervisor.currentServer());
    }

    @Test public void stopClosesTheServerAndFreesThePort() throws Exception {
        int base = freeRange(3);
        EsphomeSupervisor supervisor = newSupervisor(base, new long[] {20}, 50);
        supervisor.start();
        waitUntil(supervisor::isServerRunning);
        int port = supervisor.getPort();
        supervisor.stop();
        assertFalse(supervisor.isServerRunning());
        held.add(hold(port));
    }

    @Test public void stopWakesAWaitingSupervisorAtOnce() throws Exception {
        int base = freeRange(3);
        for (int i = 0; i < 3; i++) {
            held.add(hold(base + i));
        }
        EsphomeSupervisor supervisor = newSupervisor(base, new long[] {60000}, 60000);
        supervisor.start();
        waitUntil(() -> supervisor.failedStarts() >= 1);
        long start = System.nanoTime();
        supervisor.stop();
        long elapsedMs = (System.nanoTime() - start) / 1000000L;
        assertTrue("stop took " + elapsedMs + " ms", elapsedMs < 2000);
    }

    @Test public void aStoppedSupervisorDoesNotStartAgain() throws Exception {
        int base = freeRange(3);
        EsphomeSupervisor supervisor = newSupervisor(base, new long[] {20}, 50);
        supervisor.stop();
        supervisor.start();
        Thread.sleep(200);
        assertFalse(supervisor.isServerRunning());
    }

    @Test public void aFactoryThatThrowsIsTriedAgain() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        EsphomeSupervisor supervisor = new EsphomeSupervisor(() -> {
            if (calls.incrementAndGet() < 3) {
                throw new IllegalStateException("could not save");
            }
            return new EsphomeServer(IDENTITY, DETAILS, true, EsphomeLog.NONE)
                    .withPorts(20000, 1);
        }, new long[] {20}, 50, EsphomeLog.NONE);
        supervisors.add(supervisor);
        supervisor.start();
        waitUntil(() -> supervisor.failedStarts() >= 2);
        assertTrue(supervisor.failedStarts() >= 2);
    }
}
