package com.tpn.adbautoenable;

/**
 * Which port ADB is reachable on right now: the target port if it answers, otherwise the last
 * known port if it answers, otherwise -1. This is WebServer.getCurrentPort() with the socket
 * check injected so it can be unit tested. Pure Java: no Android classes.
 */
final class CurrentPortResolver {
    interface Probe {
        boolean isOpen(String host, int port);
    }

    private static final String LOOPBACK = "127.0.0.1";

    private CurrentPortResolver() {}

    static int resolve(String deviceIp, int targetPort, int lastPort, Probe probe) {
        if (reachable(deviceIp, targetPort, probe)) return targetPort;
        if (lastPort > 0 && lastPort != targetPort && reachable(deviceIp, lastPort, probe)) {
            return lastPort;
        }
        return -1;
    }

    // Device IP first (some TVs do not expose loopback), then loopback.
    private static boolean reachable(String deviceIp, int port, Probe probe) {
        if (deviceIp != null && !LOOPBACK.equals(deviceIp) && probe.isOpen(deviceIp, port)) return true;
        return probe.isOpen(LOOPBACK, port);
    }
}
