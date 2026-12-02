package com.tpn.adbautoenable;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Plain TCP reachability check for an endpoint. No Android classes. */
final class TcpProbe implements EndpointSelector.Prober {
    static final int DEFAULT_TIMEOUT_MS = 300;
    private final int timeoutMs;

    TcpProbe() { this(DEFAULT_TIMEOUT_MS); }

    TcpProbe(int timeoutMs) { this.timeoutMs = timeoutMs; }

    @Override public boolean isOpen(AdbEndpoint endpoint) {
        if (Thread.currentThread().isInterrupted()) return false;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(endpoint.host, endpoint.port), timeoutMs);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
