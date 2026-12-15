package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class AllowedHostnamesTest {
    private static final int PORT = 8080;
    private static final String LAN = "192.168.3.146";
    private static final String VPN = "100.101.102.103";

    private static List<String> list(String... addresses) {
        return Arrays.asList(addresses);
    }

    @Test public void withNothingElseOnlyLoopbackIsAllowed() {
        assertEquals(list("127.0.0.1", "localhost", "[::1]"), AllowedHostnames.build(null, null));
    }

    @Test public void theDeviceIpIsAllowedAndNotRepeated() {
        assertEquals(list("127.0.0.1", "localhost", "[::1]", LAN), AllowedHostnames.build(LAN, list(LAN)));
        assertEquals(3, AllowedHostnames.build("127.0.0.1", null).size());
    }

    @Test public void aVpnAddressIsAllowed() {
        List<String> names = AllowedHostnames.build(LAN, list(LAN, VPN));
        assertTrue(RequestGuard.isAllowedHost(VPN + ":" + PORT, names, PORT));
        assertTrue(RequestGuard.isAllowedHost(LAN + ":" + PORT, names, PORT));
    }

    @Test public void anIpv6AddressIsBracketed() {
        List<String> names = AllowedHostnames.build(null, list("fd7a:115c:a1e0::1"));
        assertTrue(names.contains("[fd7a:115c:a1e0::1]"));
        assertTrue(RequestGuard.isAllowedHost("[fd7a:115c:a1e0::1]:" + PORT, names, PORT));
    }

    @Test public void anIpv6ScopeIsStripped() {
        assertTrue(AllowedHostnames.build(null, list("fe80::1%tun0")).contains("[fe80::1]"));
    }

    @Test public void namesAreNeverAdded() {
        List<String> names = AllowedHostnames.build(null, list("evil.example.com", "tailscale.local"));
        assertEquals(list("127.0.0.1", "localhost", "[::1]"), names);
        assertFalse(RequestGuard.isAllowedHost("evil.example.com:" + PORT, names, PORT));
    }

    @Test public void invalidAddressesAreSkipped() {
        List<String> names = AllowedHostnames.build(null, list("999.1.1.1", "192.168.1.5%wlan0", "", "1.2.3"));
        assertEquals(list("127.0.0.1", "localhost", "[::1]"), names);
    }

    @Test public void nullEntriesAreSkipped() {
        List<String> names = AllowedHostnames.build(null, Arrays.asList((String) null, "100.64.0.2"));
        assertTrue(names.contains("100.64.0.2"));
        assertEquals(4, names.size());
    }

    @Test public void anAddressThatIsNotLocalIsStillRefused() {
        List<String> names = AllowedHostnames.build(LAN, list(LAN, VPN));
        assertFalse(RequestGuard.isAllowedHost("100.101.102.104:" + PORT, names, PORT));
        assertFalse(RequestGuard.isAllowedHost("100.64.0.9:" + PORT, names, PORT));
    }

    @Test public void theWrongPortIsStillRefused() {
        List<String> names = AllowedHostnames.build(LAN, list(LAN, VPN));
        assertFalse(RequestGuard.isAllowedHost(VPN + ":9999", names, PORT));
    }
}
