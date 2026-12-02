package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

/** Issue #32: mDNS keeps a stale port that is no longer open. */
public class EndpointSelectorTest {
    private static final String HOST = "192.168.1.10";
    private static final int STALE = 40001;
    private static final int LIVE = 40002;

    /** Stands in for mDNS and the network: it reports candidates and knows which ports are open. */
    private static final class FakeMdns implements EndpointSelector.Prober {
        final List<AdbEndpoint> reported = new ArrayList<>();
        final Set<Integer> openPorts = new HashSet<>();
        final List<Integer> probed = new ArrayList<>();
        boolean throwOnProbe;

        FakeMdns report(int... ports) {
            for (int port : ports) reported.add(new AdbEndpoint(HOST, port));
            return this;
        }
        FakeMdns open(int... ports) {
            for (int port : ports) openPorts.add(port);
            return this;
        }
        @Override public boolean isOpen(AdbEndpoint endpoint) {
            probed.add(endpoint.port);
            if (throwOnProbe) throw new IllegalStateException("probe failed");
            return openPorts.contains(endpoint.port);
        }
        AdbEndpoint select() { return EndpointSelector.select(reported, this); }
    }

    @Test public void staleReportedFirstLiveLast_returnsLive() {
        FakeMdns mdns = new FakeMdns().report(STALE, LIVE).open(LIVE);
        assertEquals(LIVE, mdns.select().port);
    }

    @Test public void staleReportedLastLiveFirst_returnsLive() {
        FakeMdns mdns = new FakeMdns().report(LIVE, STALE).open(LIVE);
        assertEquals(LIVE, mdns.select().port);
        assertEquals(Arrays.asList(STALE, LIVE), mdns.probed);
    }

    @Test public void onlyStaleReported_returnsNullSoCallerCanSweep() {
        FakeMdns mdns = new FakeMdns().report(STALE);
        assertNull(mdns.select());
    }

    @Test public void everyCandidateClosed_returnsNull() {
        FakeMdns mdns = new FakeMdns().report(STALE, LIVE);
        assertNull(mdns.select());
    }

    @Test public void severalOpen_prefersNewestReported() {
        FakeMdns mdns = new FakeMdns().report(STALE, LIVE).open(STALE, LIVE);
        assertEquals(LIVE, mdns.select().port);
    }

    @Test public void stopsProbingAfterFirstOpen() {
        FakeMdns mdns = new FakeMdns().report(40001, 40002, 40003).open(40003);
        assertEquals(40003, mdns.select().port);
        assertEquals(Collections.singletonList(40003), mdns.probed);
    }

    @Test public void duplicateCandidatesAreProbedOnce() {
        FakeMdns mdns = new FakeMdns().report(STALE, STALE, STALE);
        assertNull(mdns.select());
        assertEquals(Collections.singletonList(STALE), mdns.probed);
    }

    @Test public void noCandidates_returnsNull() {
        assertNull(new FakeMdns().select());
        assertNull(EndpointSelector.select(null, endpoint -> true));
    }

    @Test public void probeThatThrowsCountsAsClosed() {
        FakeMdns mdns = new FakeMdns().report(LIVE).open(LIVE);
        mdns.throwOnProbe = true;
        assertNull(mdns.select());
    }
}
