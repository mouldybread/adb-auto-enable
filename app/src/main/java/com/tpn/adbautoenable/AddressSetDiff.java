package com.tpn.adbautoenable;

import java.util.Collection;
import java.util.Set;
import java.util.TreeSet;

/**
 * Tells whether the set of local addresses really changed. Only IPv4 addresses count: ADB
 * discovery here is IPv4, and IPv6 privacy addresses rotate on their own, which would otherwise
 * trigger a reconcile for nothing. Loopback, link-local and unspecified addresses are ignored.
 * A VPN address appearing or going away is a change, since VPN is an event source. Pure Java.
 */
final class AddressSetDiff {
    private AddressSetDiff() {}

    /** The addresses that matter, as plain sorted IPv4 strings. Accepts the form "/10.0.0.2". */
    static Set<String> relevant(Collection<String> addresses) {
        Set<String> result = new TreeSet<>();
        if (addresses == null) {
            return result;
        }
        for (String raw : addresses) {
            if (raw == null) {
                continue;
            }
            String address = raw.trim();
            if (address.startsWith("/")) {
                address = address.substring(1);
            }
            int scope = address.indexOf('%');
            if (scope >= 0) {
                address = address.substring(0, scope);
            }
            if (address.isEmpty() || address.indexOf(':') >= 0) {
                continue;
            }
            if (address.startsWith("127.") || address.startsWith("169.254.") || address.equals("0.0.0.0")) {
                continue;
            }
            result.add(address);
        }
        return result;
    }

    static boolean changed(Collection<String> before, Collection<String> after) {
        return !relevant(before).equals(relevant(after));
    }
}
