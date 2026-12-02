package com.tpn.adbautoenable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Chooses which mDNS candidate to use. mDNS can keep announcing a port that is no longer
 * open, so a candidate is only accepted if the prober says it is reachable.
 * Pure Java: no Android classes, so it can be unit tested.
 */
final class EndpointSelector {
    interface Prober {
        /** True if the endpoint currently accepts a connection. */
        boolean isOpen(AdbEndpoint endpoint);
    }

    private EndpointSelector() {}

    /**
     * @param candidates endpoints in the order mDNS reported them, oldest first
     * @return the newest candidate that is open, or null if none is (caller falls back to the sweep)
     */
    static AdbEndpoint select(List<AdbEndpoint> candidates, Prober prober) {
        if (candidates == null || candidates.isEmpty()) return null;
        Set<String> seen = new HashSet<>();
        List<AdbEndpoint> newestFirst = new ArrayList<>();
        for (int i = candidates.size() - 1; i >= 0; i--) {
            AdbEndpoint candidate = candidates.get(i);
            if (candidate != null && seen.add(candidate.toString())) newestFirst.add(candidate);
        }
        for (AdbEndpoint candidate : newestFirst) {
            boolean open;
            try { open = prober.isOpen(candidate); }
            catch (RuntimeException e) { open = false; }
            if (open) return candidate;
        }
        return null;
    }
}
