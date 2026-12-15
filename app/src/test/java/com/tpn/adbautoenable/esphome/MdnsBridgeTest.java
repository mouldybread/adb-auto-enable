package com.tpn.adbautoenable.esphome;

import static com.tpn.adbautoenable.esphome.EsphomeTestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class MdnsBridgeTest {
    private static final EsphomeIdentity IDENTITY =
            new EsphomeIdentity("adb-auto-enable-a1b2c3", "02:00:00:AB:CD:EF");
    private static final DeviceDetails DETAILS = new DeviceDetails("Test TV", "Acme", "ADB Auto Enable");

    private static final class FakeAdvertiser implements ServiceAdvertiser {
        final List<String> calls = Collections.synchronizedList(new ArrayList<String>());

        @Override public void advertise(int port) {
            calls.add("advertise:" + port);
        }

        @Override public void stop() {
            calls.add("stop");
        }

        List<String> snapshot() {
            synchronized (calls) {
                return new ArrayList<>(calls);
            }
        }
    }

    private final FakeAdvertiser advertiser = new FakeAdvertiser();
    private final AtomicInteger made = new AtomicInteger();
    private final MdnsBridge bridge = new MdnsBridge(() -> {
        made.incrementAndGet();
        return advertiser;
    });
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

    @Test public void theAdvertiserIsMadeOnlyWhenTheFirstServerIsUpAndIsUsedAgain() {
        MdnsBridge.Link link = bridge.attach();
        assertEquals(0, made.get());
        link.onServerStarted(6053);
        link.onServerStopped();
        link.onServerStarted(6054);
        assertEquals(1, made.get());
        assertEquals(Arrays.asList("advertise:6053", "stop", "advertise:6054"), advertiser.snapshot());
    }

    @Test public void aStopBeforeAnyStartMakesNoAdvertiser() {
        MdnsBridge.Link link = bridge.attach();
        link.onServerStopped();
        bridge.settle();
        assertEquals(0, made.get());
        assertTrue(advertiser.snapshot().isEmpty());
    }

    @Test public void aDetachedLinkHasNoEffect() {
        MdnsBridge.Link link = bridge.attach();
        bridge.detach(link);
        link.onServerStarted(6053);
        link.onServerStopped();
        assertEquals(0, made.get());
        assertTrue(advertiser.snapshot().isEmpty());
    }

    @Test public void onlyTheNewestLinkHasAnEffect() {
        MdnsBridge.Link older = bridge.attach();
        MdnsBridge.Link newer = bridge.attach();
        older.onServerStarted(6053);
        assertTrue(advertiser.snapshot().isEmpty());
        newer.onServerStarted(6054);
        older.onServerStopped();
        assertEquals(Arrays.asList("advertise:6054"), advertiser.snapshot());
    }

    @Test public void settleTakesTheServiceOffWhenNoLinkIsActive() {
        MdnsBridge.Link link = bridge.attach();
        link.onServerStarted(6053);
        bridge.detach(link);
        bridge.settle();
        assertEquals(Arrays.asList("advertise:6053", "stop"), advertiser.snapshot());
    }

    @Test public void settleLeavesTheServiceAloneWhileANewerLinkIsActive() {
        MdnsBridge.Link older = bridge.attach();
        older.onServerStarted(6053);
        MdnsBridge.Link newer = bridge.attach();
        newer.onServerStarted(6054);
        bridge.detach(older);
        bridge.settle();
        assertEquals(Arrays.asList("advertise:6053", "advertise:6054"), advertiser.snapshot());
    }

    @Test public void withARealSupervisorTheServiceIsAdvertisedWithTheBoundPortAndRemovedAtStop()
            throws Exception {
        MdnsBridge.Link link = bridge.attach();
        supervisor = new EsphomeSupervisor(
                () -> new EsphomeServer(IDENTITY, DETAILS, true, EsphomeLog.NONE)
                        .withPorts(freeBase(), 3),
                new long[] {50}, 60000, EsphomeLog.NONE).withListener(link);
        supervisor.start();
        waitUntil(() -> !advertiser.snapshot().isEmpty());
        assertEquals("advertise:" + supervisor.getPort(), advertiser.snapshot().get(0));
        bridge.detach(link);
        supervisor.stop();
        bridge.settle();
        List<String> calls = advertiser.snapshot();
        assertEquals("stop", calls.get(calls.size() - 1));
        assertEquals(1, made.get());
    }

    @Test public void withARealSupervisorAServerThatDiedIsAdvertisedAgain() throws Exception {
        MdnsBridge.Link link = bridge.attach();
        supervisor = new EsphomeSupervisor(
                () -> new EsphomeServer(IDENTITY, DETAILS, true, EsphomeLog.NONE)
                        .withPorts(freeBase(), 3),
                new long[] {50}, 100, EsphomeLog.NONE).withListener(link);
        supervisor.start();
        waitUntil(() -> !advertiser.snapshot().isEmpty());
        supervisor.currentServer().stop();
        waitUntil(() -> advertiser.snapshot().size() >= 3);
        List<String> calls = advertiser.snapshot();
        assertTrue(calls.get(0).startsWith("advertise:"));
        assertEquals("stop", calls.get(1));
        assertTrue(calls.get(2).startsWith("advertise:"));
    }
}
