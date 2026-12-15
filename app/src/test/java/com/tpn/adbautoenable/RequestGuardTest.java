package com.tpn.adbautoenable;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class RequestGuardTest {
    private static final List<String> ALLOWED =
            Arrays.asList("192.168.1.50", "127.0.0.1", "localhost", "[::1]");
    private static final int PORT = 9093;

    private static boolean host(String header) {
        return RequestGuard.isAllowedHost(header, ALLOWED, PORT);
    }

    @Test
    public void allowsTheDeviceIpAndLoopbackOnTheServerPort() {
        assertTrue(host("192.168.1.50:9093"));
        assertTrue(host("127.0.0.1:9093"));
        assertTrue(host("localhost:9093"));
        assertTrue(host("[::1]:9093"));
        assertTrue(host("LocalHost:9093"));
    }

    @Test
    public void rejectsOtherHostnamesAndRebindingTricks() {
        assertFalse(host(null));
        assertFalse(host(""));
        assertFalse(host("evil.example:9093"));
        assertFalse(host("192.168.1.51:9093"));
        assertFalse(host("192.168.1.50.evil.example:9093"));
        assertFalse(host("192.168.1.50:9093.evil.example"));
        assertFalse(host("[::1"));
        assertFalse(host("[::1]x"));
    }

    @Test
    public void rejectsTheWrongPortOrNoPort() {
        assertFalse(host("192.168.1.50:80"));
        assertFalse(host("192.168.1.50:9094"));
        assertFalse(host("192.168.1.50"));
        assertTrue(RequestGuard.isAllowedHost("192.168.1.50", ALLOWED, 80));
    }

    @Test
    public void sameOriginAcceptsOnlyThisServer() {
        String host = "192.168.1.50:9093";
        assertTrue(RequestGuard.isSameOrigin("https://192.168.1.50:9093", null, host));
        assertFalse(RequestGuard.isSameOrigin("https://evil.example", null, host));
        assertFalse(RequestGuard.isSameOrigin("http://192.168.1.50:9093", null, host));
        assertFalse(RequestGuard.isSameOrigin("null", null, host));
        assertFalse(RequestGuard.isSameOrigin("https://192.168.1.50:9093.evil.example", null, host));
    }

    @Test
    public void originWinsOverReferer() {
        String host = "192.168.1.50:9093";
        assertFalse(RequestGuard.isSameOrigin("https://evil.example", "https://192.168.1.50:9093/", host));
    }

    @Test
    public void refererIsUsedWhenThereIsNoOrigin() {
        String host = "192.168.1.50:9093";
        assertTrue(RequestGuard.isSameOrigin(null, "https://192.168.1.50:9093/", host));
        assertTrue(RequestGuard.isSameOrigin(null, "https://192.168.1.50:9093/some/page", host));
        assertFalse(RequestGuard.isSameOrigin(null, "https://evil.example/", host));
        assertFalse(RequestGuard.isSameOrigin(null, "https://192.168.1.50:9093@evil.example/", host));
        assertFalse(RequestGuard.isSameOrigin(null, "https://192.168.1.50:9093.evil.example/", host));
        assertFalse(RequestGuard.isSameOrigin(null, "http://192.168.1.50:9093/", host));
    }

    @Test
    public void requestsWithoutOriginOrRefererAreLeftToTheAccessCode() {
        assertTrue(RequestGuard.isSameOrigin(null, null, "192.168.1.50:9093"));
    }

    @Test
    public void bodySizeLimitStaysBelowNanoHttpdsMemoryLimit() {
        assertFalse(RequestGuard.isBodyTooLarge(null));
        assertFalse(RequestGuard.isBodyTooLarge("0"));
        assertFalse(RequestGuard.isBodyTooLarge("1023"));
        assertTrue(RequestGuard.isBodyTooLarge("1024"));
        assertTrue(RequestGuard.isBodyTooLarge("-1"));
        assertTrue(RequestGuard.isBodyTooLarge("abc"));
    }
}
