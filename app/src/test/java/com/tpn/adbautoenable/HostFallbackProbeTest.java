package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class HostFallbackProbeTest {
    private static final String LOOPBACK = "127.0.0.1";
    private static final String LAN = "192.168.1.20";
    private static final List<String> HOSTS = Arrays.asList(LOOPBACK, LAN);
    private static final AdbEndpoint MDNS = new AdbEndpoint(LAN, 40000);

    private static EndpointSelector.Prober answering(List<String> asked, String... open) {
        Set<String> openSet = new HashSet<>(Arrays.asList(open));
        return endpoint -> {
            asked.add(endpoint.host);
            return openSet.contains(endpoint.host + ":" + endpoint.port);
        };
    }

    private static HostFallbackProbe probe(List<String> asked, List<String> hosts, String... open) {
        return new HostFallbackProbe(answering(asked, open), endpoint -> hosts);
    }

    @Test public void loopbackOnlyDeviceIsAccepted() {
        List<String> asked = new ArrayList<>();
        assertTrue(probe(asked, HOSTS, LOOPBACK + ":40000").isOpen(MDNS));
    }

    @Test public void lanOnlyDeviceIsAccepted() {
        List<String> asked = new ArrayList<>();
        assertTrue(probe(asked, HOSTS, LAN + ":40000").isOpen(MDNS));
        assertEquals(HOSTS, asked);
    }

    @Test public void loopbackIsTriedFirstAndStopsAtFirstAnswer() {
        List<String> asked = new ArrayList<>();
        assertTrue(probe(asked, HOSTS, LOOPBACK + ":40000", LAN + ":40000").isOpen(MDNS));
        assertEquals(Collections.singletonList(LOOPBACK), asked);
    }

    @Test public void portClosedOnEveryHostIsRejected() {
        List<String> asked = new ArrayList<>();
        assertFalse(probe(asked, HOSTS).isOpen(MDNS));
        assertEquals(HOSTS, asked);
    }

    @Test public void differentPortOnSameHostIsRejected() {
        List<String> asked = new ArrayList<>();
        assertFalse(probe(asked, HOSTS, LOOPBACK + ":40001").isOpen(MDNS));
    }

    @Test public void emptyHostListProbesTheEndpointItself() {
        List<String> asked = new ArrayList<>();
        assertTrue(probe(asked, Collections.<String>emptyList(), LAN + ":40000").isOpen(MDNS));
        assertEquals(Collections.singletonList(LAN), asked);
    }

    @Test public void staleNewestIsSkippedAndLiveOlderOneIsChosenViaLoopback() {
        AdbEndpoint live = new AdbEndpoint(LAN, 41000);
        AdbEndpoint stale = new AdbEndpoint(LAN, 40000);
        List<String> asked = new ArrayList<>();
        HostFallbackProbe prober = probe(asked, HOSTS, LOOPBACK + ":41000");
        assertSame(live, EndpointSelector.select(Arrays.asList(live, stale), prober));
    }

    @Test public void nothingOpenSelectsNothing() {
        List<String> asked = new ArrayList<>();
        assertEquals(null, EndpointSelector.select(Collections.singletonList(MDNS), probe(asked, HOSTS)));
    }
}
