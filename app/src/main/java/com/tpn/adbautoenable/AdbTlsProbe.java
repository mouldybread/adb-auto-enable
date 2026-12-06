package com.tpn.adbautoenable;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Recognizes a wireless ADB listener without entering TLS or authenticating. */
final class AdbTlsProbe implements AdbPortScanner.Verifier {
    private static final int CNXN = 0x4e584e43;
    private static final int STLS = 0x534c5453;
    private static final int HEADER_BYTES = 24;

    @Override public boolean isAdb(AdbEndpoint endpoint) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(endpoint.host, endpoint.port), 500);
            socket.setSoTimeout(1500);
            byte[] banner = "host::\0".getBytes(StandardCharsets.US_ASCII);
            int checksum = 0;
            for (byte b : banner) checksum += b & 0xff;
            ByteBuffer request = ByteBuffer.allocate(HEADER_BYTES + banner.length)
                    .order(ByteOrder.LITTLE_ENDIAN);
            request.putInt(CNXN).putInt(0x01000000).putInt(256 * 1024)
                    .putInt(banner.length).putInt(checksum).putInt(~CNXN).put(banner);
            socket.getOutputStream().write(request.array());

            byte[] header = new byte[HEADER_BYTES];
            new DataInputStream(socket.getInputStream()).readFully(header);
            ByteBuffer reply = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
            return reply.getInt(0) == STLS && reply.getInt(12) == 0
                    && reply.getInt(20) == ~STLS;
        } catch (IOException e) {
            return false;
        }
    }
}
