package com.tpn.adbautoenable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The exact Host header names the web server accepts (see RequestGuard.isAllowedHost). Besides
 * loopback and the device IP, every numeric local address is allowed, so the UI is reachable
 * through a Tailscale or ZeroTier address. This only widens an exact-match list. Names are never
 * added, no ranges are matched, and the access code and Origin checks are unchanged. IPv6 is
 * written in brackets without a scope, which is how a Host header carries it. Pure Java.
 */
final class AllowedHostnames {
    private AllowedHostnames() {}

    static List<String> build(String deviceIp, Collection<String> localAddresses) {
        Set<String> names = new LinkedHashSet<>(Arrays.asList("127.0.0.1", "localhost", "[::1]"));
        if (deviceIp != null && !deviceIp.isEmpty()) {
            names.add(deviceIp);
        }
        if (localAddresses != null) {
            for (String address : localAddresses) {
                String name = hostName(address);
                if (name != null) {
                    names.add(name);
                }
            }
        }
        return new ArrayList<>(names);
    }

    private static String hostName(String address) {
        if (address == null || !LocalAdbAddresses.matches(address, Collections.singletonList(address))) {
            return null;
        }
        String literal = LocalAdbAddresses.withoutScope(address);
        return literal.indexOf(':') >= 0 ? "[" + literal + "]" : literal;
    }
}
