package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class AdbCandidateHostsTest {
    private static final String LAN = "192.168.3.146";
    private static final String LAN2 = "192.168.3.150";
    private static final String VPN = "100.101.102.103";

    private static List<String> list(String... addresses) {
        return Arrays.asList(addresses);
    }

    @Test public void withoutVpnTheResultIsTheExistingOne() {
        List<String> lan = list(LAN, LAN2);
        assertEquals(LocalAdbAddresses.candidates(LAN2, lan), AdbCandidateHosts.order(LAN2, lan, null));
        assertEquals(LocalAdbAddresses.candidates(LAN2, lan),
                AdbCandidateHosts.order(LAN2, lan, Collections.<String>emptyList()));
    }

    @Test public void vpnAddressesComeLast() {
        assertEquals(list("127.0.0.1", LAN, VPN), AdbCandidateHosts.order(LAN, list(LAN), list(VPN)));
    }

    @Test public void aVpnResolvedHostIsNotPromotedOverTheLan() {
        List<String> result = AdbCandidateHosts.order(VPN, list(LAN), list(VPN));
        assertEquals(list("127.0.0.1", LAN, VPN), result);
        assertEquals(LAN, result.get(1));
    }

    @Test public void aResolvedLanAddressStaysFirstAfterLoopback() {
        assertEquals(list("127.0.0.1", LAN2, LAN, VPN),
                AdbCandidateHosts.order(LAN2, list(LAN, LAN2), list(VPN)));
    }

    @Test public void anAddressInBothListsIsNotRepeated() {
        assertEquals(list("127.0.0.1", LAN, VPN),
                AdbCandidateHosts.order(LAN, list(LAN), list(LAN, VPN)));
    }

    @Test public void namesAreNeverCandidates() {
        assertEquals(list("127.0.0.1", LAN),
                AdbCandidateHosts.order(LAN, list(LAN), list("tailscale.example.com", "not-an-address")));
    }

    @Test public void aVpnIpv6AddressIsAppended() {
        assertEquals(list("127.0.0.1", LAN, "fd7a:115c:a1e0::1"),
                AdbCandidateHosts.order(LAN, list(LAN), list("fd7a:115c:a1e0::1")));
    }

    @Test public void withOnlyAVpnTheVpnIsStillTried() {
        assertEquals(list("127.0.0.1", VPN),
                AdbCandidateHosts.order(null, Collections.<String>emptyList(), list(VPN)));
    }
}
