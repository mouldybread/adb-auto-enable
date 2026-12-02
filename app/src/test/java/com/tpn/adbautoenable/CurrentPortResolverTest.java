package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class CurrentPortResolverTest {
    private static final String IP = "192.168.1.20";
    private static final String LOOPBACK = "127.0.0.1";
    private final List<String> asked = new ArrayList<>();

    private CurrentPortResolver.Probe open(String... openEndpoints) {
        Set<String> open = new HashSet<>(Arrays.asList(openEndpoints));
        return (host, port) -> {
            asked.add(host + ":" + port);
            return open.contains(host + ":" + port);
        };
    }

    @Test public void targetOpenOnTheDeviceIpIsReturnedWithoutFurtherChecks() {
        assertEquals(5555, CurrentPortResolver.resolve(IP, 5555, 40000, open(IP + ":5555")));
        assertEquals(Collections.singletonList(IP + ":5555"), asked);
    }

    @Test public void targetOpenOnLoopbackOnlyIsReturned() {
        assertEquals(5555, CurrentPortResolver.resolve(IP, 5555, -1, open(LOOPBACK + ":5555")));
        assertEquals(Arrays.asList(IP + ":5555", LOOPBACK + ":5555"), asked);
    }

    @Test public void lastPortIsUsedWhenTheTargetIsClosed() {
        assertEquals(40000, CurrentPortResolver.resolve(IP, 5555, 40000, open(LOOPBACK + ":40000")));
        assertEquals(Arrays.asList(IP + ":5555", LOOPBACK + ":5555", IP + ":40000", LOOPBACK + ":40000"), asked);
    }

    @Test public void targetWinsWhenBothPortsAreOpen() {
        assertEquals(5555, CurrentPortResolver.resolve(IP, 5555, 40000, open(IP + ":5555", IP + ":40000")));
    }

    @Test public void nothingOpenReturnsMinusOne() {
        assertEquals(-1, CurrentPortResolver.resolve(IP, 5555, 40000, open()));
        assertEquals(4, asked.size());
    }

    @Test public void noSavedPortChecksOnlyTheTarget() {
        assertEquals(-1, CurrentPortResolver.resolve(IP, 5555, -1, open()));
        assertEquals(2, asked.size());
    }

    @Test public void savedPortEqualToTheTargetIsNotProbedAgain() {
        assertEquals(-1, CurrentPortResolver.resolve(IP, 5555, 5555, open()));
        assertEquals(2, asked.size());
    }

    @Test public void loopbackDeviceIpIsNotProbedTwice() {
        assertEquals(5555, CurrentPortResolver.resolve(LOOPBACK, 5555, -1, open(LOOPBACK + ":5555")));
        assertEquals(Collections.singletonList(LOOPBACK + ":5555"), asked);
    }
}
