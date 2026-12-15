package com.tpn.adbautoenable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The device's local addresses, split by kind: physical (Wi-Fi, Ethernet) and VPN. The two jobs
 * that are fused today stay apart: any network is an event source, but only physical addresses
 * are preferred ADB candidates (this protects #21). Each list is de-duplicated with IPv4 first,
 * and an address that is in both stays physical. Pure Java.
 */
final class LocalAddressSet {
    private final List<String> physical;
    private final List<String> vpn;

    LocalAddressSet(Collection<String> physical, Collection<String> vpn) {
        List<String> physicalOrdered = ordered(physical, null);
        this.physical = Collections.unmodifiableList(physicalOrdered);
        this.vpn = Collections.unmodifiableList(ordered(vpn, new LinkedHashSet<String>(physicalOrdered)));
    }

    List<String> physical() {
        return physical;
    }

    List<String> vpn() {
        return vpn;
    }

    /** Physical addresses first, then VPN addresses. Use this to detect any address change. */
    List<String> all() {
        List<String> all = new ArrayList<>(physical);
        all.addAll(vpn);
        return all;
    }

    private static List<String> ordered(Collection<String> addresses, Set<String> exclude) {
        Set<String> ipv4 = new LinkedHashSet<>();
        Set<String> other = new LinkedHashSet<>();
        if (addresses != null) {
            for (String address : addresses) {
                if (address == null || address.isEmpty()) {
                    continue;
                }
                if (exclude != null && exclude.contains(address)) {
                    continue;
                }
                if (address.indexOf(':') < 0) {
                    ipv4.add(address);
                } else {
                    other.add(address);
                }
            }
        }
        List<String> result = new ArrayList<>(ipv4);
        result.addAll(other);
        return result;
    }
}
