package com.tpn.adbautoenable;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.net.InetAddress;
import java.net.ServerSocket;
import org.junit.Test;

public class TcpProbeTest {
    @Test public void listeningPortIsOpen() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            AdbEndpoint endpoint = new AdbEndpoint("127.0.0.1", server.getLocalPort());
            assertTrue(new TcpProbe(1000).isOpen(endpoint));
        }
    }

    @Test public void closedPortIsNotOpen() throws Exception {
        int port;
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = server.getLocalPort();
        }
        assertFalse(new TcpProbe(1000).isOpen(new AdbEndpoint("127.0.0.1", port)));
    }

    @Test public void unresolvableHostIsNotOpen() {
        assertFalse(new TcpProbe(200).isOpen(new AdbEndpoint("no-such-host.invalid", 40000)));
    }
}
