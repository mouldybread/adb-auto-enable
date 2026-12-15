package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class AddressSetDiffTest {
    private static List<String> list(String... addresses) {
        return Arrays.asList(addresses);
    }

    @Test public void theSameAddressesInAnotherOrderAreNotAChange() {
        assertFalse(AddressSetDiff.changed(list("192.168.1.5", "100.64.0.2"), list("100.64.0.2", "192.168.1.5")));
    }

    @Test public void anIpChangeIsAChange() {
        assertTrue(AddressSetDiff.changed(list("192.168.3.146"), list("192.168.3.147")));
    }

    @Test public void aVpnAddressAppearingIsAChange() {
        assertTrue(AddressSetDiff.changed(list("192.168.3.146"), list("192.168.3.146", "100.101.102.103")));
    }

    @Test public void aRemovedAddressIsAChange() {
        assertTrue(AddressSetDiff.changed(list("192.168.3.146", "100.101.102.103"), list("192.168.3.146")));
    }

    @Test public void ipv6RotationIsNotAChange() {
        assertFalse(AddressSetDiff.changed(
                list("192.168.3.146", "2001:db8::1"),
                list("192.168.3.146", "2001:db8::2")));
    }

    @Test public void loopbackLinkLocalAndUnspecifiedAreIgnored() {
        assertFalse(AddressSetDiff.changed(
                list("192.168.3.146"),
                list("192.168.3.146", "127.0.0.1", "169.254.10.10", "0.0.0.0", "fe80::1%wlan0")));
    }

    @Test public void aLeadingSlashAndAScopeAreStripped() {
        assertEquals(Collections.singleton("192.168.1.5"),
                AddressSetDiff.relevant(list("/192.168.1.5", "192.168.1.5%wlan0")));
    }

    @Test public void nullAndEmptyInputAreHandled() {
        assertFalse(AddressSetDiff.changed(null, list()));
        assertTrue(AddressSetDiff.changed(null, list("192.168.1.5")));
        assertTrue(AddressSetDiff.relevant(list(null, "", " ")).isEmpty());
    }
}
