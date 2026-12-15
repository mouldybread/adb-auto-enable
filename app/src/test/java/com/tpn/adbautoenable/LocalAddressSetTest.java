package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class LocalAddressSetTest {
    private static List<String> list(String... addresses) {
        return Arrays.asList(addresses);
    }

    @Test public void ipv4ComesBeforeIpv6() {
        LocalAddressSet set = new LocalAddressSet(list("fe80::1", "192.168.1.5"), null);
        assertEquals(list("192.168.1.5", "fe80::1"), set.physical());
    }

    @Test public void duplicatesAreRemoved() {
        LocalAddressSet set = new LocalAddressSet(list("192.168.1.5", "192.168.1.5"), list("100.64.0.2", "100.64.0.2"));
        assertEquals(list("192.168.1.5"), set.physical());
        assertEquals(list("100.64.0.2"), set.vpn());
    }

    @Test public void anAddressInBothKindsStaysPhysical() {
        LocalAddressSet set = new LocalAddressSet(list("192.168.1.5"), list("192.168.1.5", "100.64.0.2"));
        assertEquals(list("192.168.1.5"), set.physical());
        assertEquals(list("100.64.0.2"), set.vpn());
    }

    @Test public void allIsPhysicalThenVpn() {
        LocalAddressSet set = new LocalAddressSet(list("192.168.1.5"), list("100.64.0.2"));
        assertEquals(list("192.168.1.5", "100.64.0.2"), set.all());
    }

    @Test public void nullAndEmptyAreIgnored() {
        LocalAddressSet set = new LocalAddressSet(null, list(null, ""));
        assertTrue(set.physical().isEmpty());
        assertTrue(set.vpn().isEmpty());
        assertTrue(set.all().isEmpty());
    }

    @Test(expected = UnsupportedOperationException.class)
    public void theListsCannotBeChanged() {
        new LocalAddressSet(list("192.168.1.5"), null).physical().add("10.0.0.1");
    }
}
