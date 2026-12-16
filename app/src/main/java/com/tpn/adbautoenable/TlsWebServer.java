package com.tpn.adbautoenable;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.IOException;
import java.net.BindException;
import java.security.GeneralSecurityException;
import java.util.List;

import org.bouncycastle.operator.OperatorCreationException;

/**
 * The web server, speaking HTTPS only. It starts the same server as {@link WebServer} but with
 * the self-signed certificate from {@link TlsIdentity}. If the certificate cannot be set up, the
 * server does not start at all: it never falls back to plain HTTP.
 *
 * A busy port is retried for up to 10 seconds. The service starts this server on its own thread,
 * so a server of a service that was just stopped can still hold the port for a moment, and the
 * next service must not give up because of that.
 */
public class TlsWebServer extends WebServer {
    private static final String TAG = "ADBAutoEnable";
    private static final String PREFS_NAME = "ADBAutoEnablePrefs";
    private static final String[] PROTOCOLS = {"TLSv1.3", "TLSv1.2"};
    private static final int BIND_ATTEMPTS = 20;
    private static final long BIND_RETRY_MS = 500L;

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
        startWhenPortIsFree(timeout, daemon);
    }

    private void startWhenPortIsFree(int timeout, boolean daemon) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                super.start(timeout, daemon);
                return;
            } catch (BindException e) {
                if (attempt >= BIND_ATTEMPTS) {
                    throw e;
                }
                Log.w(TAG, "Web server port is busy, trying again (attempt " + attempt + ")");
                try {
                    Thread.sleep(BIND_RETRY_MS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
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
