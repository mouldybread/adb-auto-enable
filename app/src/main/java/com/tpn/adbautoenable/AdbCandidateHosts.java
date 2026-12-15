package com.tpn.adbautoenable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Candidate hosts for reaching the local ADB daemon, with VPN addresses as a last fallback.
 * The order is loopback, the resolved host if it is a physical address, the physical addresses,
 * then the VPN addresses. A resolved host that is a VPN address is not promoted, so a VPN
 * address is never chosen over the LAN address (#21). With no VPN addresses the result is the
 * same as LocalAdbAddresses.candidates. Pure Java.
 */
final class AdbCandidateHosts {
    private AdbCandidateHosts() {}

    static List<String> order(String resolvedHost, Collection<String> physical, Collection<String> vpn) {
        List<String> result = new ArrayList<>(LocalAdbAddresses.candidates(resolvedHost, physical));
        if (vpn == null) {
            return result;
        }
        for (String address : vpn) {
            if (address == null) {
                continue;
            }
            // Only numeric addresses are candidates, never names that would need DNS.
            if (!LocalAdbAddresses.matches(address, Collections.singletonList(address))) {
                continue;
            }
            if (LocalAdbAddresses.matches(address, result)) {
                continue;
            }
            result.add(address);
        }
        return result;
    }
}
