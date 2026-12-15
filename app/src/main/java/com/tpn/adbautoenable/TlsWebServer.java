package com.tpn.adbautoenable;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.List;

import org.bouncycastle.operator.OperatorCreationException;

/**
 * The web server, speaking HTTPS only. It starts the same server as {@link WebServer} but with
 * the self-signed certificate from {@link TlsIdentity}. If the certificate cannot be set up, the
 * server does not start at all: it never falls back to plain HTTP.
 */
public class TlsWebServer extends WebServer {
    private static final String PREFS_NAME = "ADBAutoEnablePrefs";
    private static final String[] PROTOCOLS = {"TLSv1.3", "TLSv1.2"};

    private final Context appContext;

    public TlsWebServer(Context context, int port) {
        super(context, port);
        this.appContext = context;
    }

    @Override
    public void start(int timeout, boolean daemon) throws IOException {
        try {
            List<String> hostnames = AllowedHostnames.build(
                    NetworkUtils.getLiveDeviceIP(appContext),
                    NetworkAddresses.snapshot(appContext).all());
            SharedPreferences prefs = NetworkUtils.getDeviceProtectedPrefs(appContext, PREFS_NAME);
            makeSecure(TlsIdentity.serverSocketFactory(prefs, hostnames), PROTOCOLS);
        } catch (GeneralSecurityException | OperatorCreationException | RuntimeException e) {
            throw new IOException("Could not set up TLS for the web server", e);
        }
        super.start(timeout, daemon);
    }

    /** Marks the session cookie Secure, so a browser only ever sends it over HTTPS. */
    @Override
    public Response serve(IHTTPSession session) {
        Response response = super.serve(session);
        String cookie = response.getHeader("Set-Cookie");
        if (cookie != null && !cookie.contains("; Secure")) {
            response.addHeader("Set-Cookie", cookie + "; Secure");
        }
        return response;
    }
}
