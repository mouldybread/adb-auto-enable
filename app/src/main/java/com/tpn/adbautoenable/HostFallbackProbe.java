package com.tpn.adbautoenable;

import java.util.List;

/**
 * Probes a candidate on every host the app would use to reach it, in order. This mirrors the
 * connect step, which tries loopback first and falls back to the LAN address, so a port the
 * connect step could use is never rejected here. Pure Java: no Android classes.
 */
final class HostFallbackProbe implements EndpointSelector.Prober {
    interface HostSource {
        /** Hosts to try for this endpoint, in the order the app connects to them. */
        List<String> hostsFor(AdbEndpoint endpoint);
    }

    private final EndpointSelector.Prober inner;
    private final HostSource hosts;

    HostFallbackProbe(EndpointSelector.Prober inner, HostSource hosts) {
        this.inner = inner;
        this.hosts = hosts;
    }

    @Override public boolean isOpen(AdbEndpoint endpoint) {
        List<String> list = hosts.hostsFor(endpoint);
        if (list == null || list.isEmpty()) return inner.isOpen(endpoint);
        for (String host : list) {
            if (Thread.currentThread().isInterrupted()) return false;
            if (host != null && inner.isOpen(new AdbEndpoint(host, endpoint.port))) return true;
        }
        return false;
    }
}
