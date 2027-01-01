package com.tpn.adbautoenable;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.Log;
import fi.iki.elonen.NanoHTTPD;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class WebServer extends NanoHTTPD {
    private static final String TAG = "ADBAutoEnable";
    private static final String PREFS_NAME = "ADBAutoEnablePrefs";
    private static final String KEY_TARGET_PORT = "target_port";
    private static final String KEY_SWITCH_PORT_ENABLED = "switch_port_enabled";
    private static final String KEY_LAST_PORT = "last_port";
    private static final String WRITE_SECURE_SETTINGS = "android.permission.WRITE_SECURE_SETTINGS";

    private static final String COOKIE_NAME = "adb_session";
    private static final long SESSION_MAX_AGE_SECONDS = 365L * 24 * 60 * 60;
    private static final long PAIR_COOLDOWN_MS = 3000;

    private static final String CONTENT_SECURITY_POLICY = "default-src 'self'; "
            + "script-src 'self'; style-src 'self'; "
            + "img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; "
            + "base-uri 'none'; form-action 'self'; object-src 'none'";

    private static final Response.IStatus TOO_MANY_REQUESTS = customStatus(429, "Too Many Requests");
    private static final Response.IStatus PAYLOAD_TOO_LARGE = customStatus(413, "Payload Too Large");

    private final Context context;
    private final AdbHelper adbHelper;
    private final AccessControl access;
    private final Object pairLock = new Object();
    private long lastPairAttemptMs;

    public WebServer(Context context, int port) {
        super(port);
        this.context = context;
        this.adbHelper = new AdbHelper(context);
        this.access = PrefsAccessStore.forContext(context);
        this.access.getOrCreateCode();
    }

    private static Response.IStatus customStatus(final int code, final String description) {
        return new Response.IStatus() {
            @Override
            public int getRequestStatus() {
                return code;
            }

            @Override
            public String getDescription() {
                return code + " " + description;
            }
        };
    }

    private SharedPreferences getPrefs() {
        return NetworkUtils.getDeviceProtectedPrefs(context, PREFS_NAME);
    }

    @Override
    public Response serve(IHTTPSession session) {
        Response response = route(session);
        addSecurityHeaders(response);
        return response;
    }

    private static void addSecurityHeaders(Response response) {
        response.addHeader("X-Frame-Options", "DENY");
        response.addHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
        response.addHeader("X-Content-Type-Options", "nosniff");
        response.addHeader("Referrer-Policy", "no-referrer");
        response.addHeader("Cache-Control", "no-store");
        response.addHeader("Cross-Origin-Resource-Policy", "same-origin");
    }

    private Response rejected(Response.IStatus status, String message) {
        Response response = jsonResponse(status, ApiJson.error(message));
        // The request body may be unread, so do not reuse the connection.
        response.closeConnection(true);
        return response;
    }

    private Response route(IHTTPSession session) {
        String uri = session.getUri();
        Method method = session.getMethod();
        Map<String, String> headers = session.getHeaders();
        String host = headers.get("host");

        if (RequestGuard.isBodyTooLarge(headers.get("content-length"))) {
            return rejected(PAYLOAD_TOO_LARGE, "Request body too large.");
        }
        if (method == Method.OPTIONS) {
            return methodNotAllowed("GET, HEAD, POST");
        }
        // CSRF: a state-changing request must come from this server's own pages (or have no
        // browser headers at all, in which case it still needs the access code).
        if (method != Method.GET && method != Method.HEAD
                && !RequestGuard.isSameOrigin(headers.get("origin"), headers.get("referer"), host)) {
            return rejected(Response.Status.FORBIDDEN, "Cross-origin request refused.");
        }
        if (!uri.startsWith("/api/") && method != Method.GET && method != Method.HEAD) {
            return methodNotAllowed("GET, HEAD");
        }

        // Reachable without the access code: the login endpoint and the files the login page needs.
        if (uri.equals("/api/login")) {
            return method == Method.POST ? handleLogin(session) : methodNotAllowed("POST");
        } else if (uri.equals("/style.css")) {
            return serveAsset("web/style.css", "text/css; charset=utf-8");
        } else if (uri.equals("/login.js")) {
            return serveAsset("web/login.js", "application/javascript; charset=utf-8");
        } else if (uri.equals("/theme.js")) {
            return serveAsset("web/theme.js", "application/javascript; charset=utf-8");
        } else if (uri.equals("/logo.svg")) {
            return serveAsset("web/logo.svg", "image/svg+xml; charset=utf-8");
        } else if (uri.equals("/session.js")) {
            return serveAsset("web/session.js", "application/javascript; charset=utf-8");
        }

        AccessControl.Result auth = authenticate(session);
        if (auth.outcome != AccessControl.Outcome.OK) {
            if (uri.startsWith("/api/") || uri.equals("/app.js") || uri.equals("/esphome.js")
                    || uri.equals("/token.js")) {
                return authFailure(auth);
            }
            return newFixedLengthResponse(getLoginHTML());
        }

        if (uri.startsWith("/api/")) {
            return serveApi(uri, method, session);
        } else if (uri.equals("/app.js")) {
            return serveAsset("web/app.js", "application/javascript; charset=utf-8");
        } else if (uri.equals("/esphome.js")) {
            return serveAsset("web/esphome.js", "application/javascript; charset=utf-8");
        } else if (uri.equals("/token.js")) {
            return serveAsset("web/token.js", "application/javascript; charset=utf-8");
        } else {
            return newFixedLengthResponse(getHTML());
        }
    }

    private Response serveApi(String uri, Method method, IHTTPSession session) {
        switch (uri) {
            case "/api/status":
                return method == Method.GET ? handleStatus() : methodNotAllowed("GET");
            case "/api/logs":
                return method == Method.GET ? handleLogs() : methodNotAllowed("GET");
            case "/api/test":
                return method == Method.POST ? handleTest() : methodNotAllowed("POST");
            case "/api/switch":
                return method == Method.POST ? handleSwitch() : methodNotAllowed("POST");
            case "/api/pair":
                return method == Method.POST ? handlePairing(session) : methodNotAllowed("POST");
            case "/api/permission":
                return method == Method.POST ? handleRetrySecureSettingsPermission() : methodNotAllowed("POST");
            case "/api/port":
                return method == Method.POST ? handleSetPort(session) : methodNotAllowed("POST");
            case "/api/reset":
                return method == Method.POST ? handleReset() : methodNotAllowed("POST");
            case "/api/webserver":
                return method == Method.POST ? handleToggleWebServer(session) : methodNotAllowed("POST");
            case "/api/switchport":
                return method == Method.POST ? handleToggleSwitchPort(session) : methodNotAllowed("POST");
            case "/api/findport":
                return method == Method.POST ? handleFindPort() : methodNotAllowed("POST");
            case "/api/esphome/status":
                return method == Method.GET ? handleEsphomeStatus() : methodNotAllowed("GET");
            case "/api/esphome/settings":
                return method == Method.POST ? handleEsphomeSettings(session) : methodNotAllowed("POST");
            case "/api/esphome/key":
                return method == Method.GET ? handleEsphomeKey() : methodNotAllowed("GET");
            case "/api/esphome/regenerate-key":
                return method == Method.POST ? handleEsphomeRegenerateKey() : methodNotAllowed("POST");
            case "/api/logout":
                return method == Method.POST ? handleLogout(session) : methodNotAllowed("POST");
            case "/api/token":
                return method == Method.GET ? handleTokenStatus() : methodNotAllowed("GET");
            case "/api/token/regenerate":
                return method == Method.POST ? handleTokenRegenerate() : methodNotAllowed("POST");
            case "/api/token/revoke":
                return method == Method.POST ? handleTokenRevoke() : methodNotAllowed("POST");
            default:
                return jsonResponse(Response.Status.NOT_FOUND, ApiJson.error("Unknown endpoint: " + uri));
        }
    }

    private Response jsonResponse(Response.IStatus status, String json) {
        return newFixedLengthResponse(status, "application/json", json);
    }

    private Response methodNotAllowed(String allowed) {
        Response response = jsonResponse(Response.Status.METHOD_NOT_ALLOWED,
                ApiJson.error("Method not allowed. Use " + allowed + "."));
        response.addHeader("Allow", allowed);
        return response;
    }

    /** Logs the details on the device and returns a message that does not leak them. */
    private Response internalError(String what, Exception e) {
        Log.e(TAG, "Web API: " + what, e);
        return jsonResponse(Response.Status.INTERNAL_ERROR,
                ApiJson.error("Internal error. Check the logs on the device."));
    }

    private static String firstParam(Map<String, List<String>> params, String name) {
        List<String> values = params.get(name);
        return (values != null && !values.isEmpty()) ? values.get(0) : null;
    }

    // ---- Access control -------------------------------------------------------------------

    private static String readCookie(String header, String name) {
        if (header == null) {
            return null;
        }
        for (String part : header.split(";")) {
            String trimmed = part.trim();
            if (trimmed.startsWith(name + "=")) {
                return trimmed.substring(name.length() + 1);
            }
        }
        return null;
    }

    private static String sessionCookie(String value, long maxAgeSeconds) {
        return COOKIE_NAME + "=" + value + "; Max-Age=" + maxAgeSeconds + "; Path=/; HttpOnly; SameSite=Strict";
    }

    private static String clientIp(IHTTPSession session) {
        String ip = session.getRemoteIpAddress();
        return ip == null ? "unknown" : ip;
    }

    /**
     * A valid session cookie wins. Then an {@code Authorization: Bearer} API token is checked: a
     * match is accepted and anything else is refused, without the rate limiter and without
     * falling back to the code. Otherwise an X-Access-Code header is checked (and rate limited).
     */
    private AccessControl.Result authenticate(IHTTPSession session) {
        Map<String, String> headers = session.getHeaders();
        String token = readCookie(headers.get("cookie"), COOKIE_NAME);
        if (token != null && access.isValidSession(token)) {
            return AccessControl.Result.of(AccessControl.Outcome.OK);
        }
        String bearer = AccessControl.bearerToken(headers.get("authorization"));
        if (bearer != null) {
            return AccessControl.Result.of(access.isValidApiToken(bearer)
                    ? AccessControl.Outcome.OK : AccessControl.Outcome.WRONG_TOKEN);
        }
        String code = headers.get("x-access-code");
        if (code == null) {
            return AccessControl.Result.of(AccessControl.Outcome.MISSING);
        }
        return access.checkCode(clientIp(session), code);
    }

    private Response authFailure(AccessControl.Result result) {
        Response response;
        if (result.outcome == AccessControl.Outcome.LOCKED) {
            response = jsonResponse(TOO_MANY_REQUESTS, ApiJson.error(
                    "Too many attempts. Try again in " + result.retryAfterSeconds + " seconds."));
            response.addHeader("Retry-After", Long.toString(result.retryAfterSeconds));
        } else if (result.outcome == AccessControl.Outcome.WRONG_CODE) {
            response = jsonResponse(Response.Status.UNAUTHORIZED, ApiJson.error("Wrong access code."));
        } else if (result.outcome == AccessControl.Outcome.WRONG_TOKEN) {
            response = jsonResponse(Response.Status.UNAUTHORIZED, ApiJson.error("Wrong API token."));
        } else {
            response = jsonResponse(Response.Status.UNAUTHORIZED, ApiJson.error(
                    "Access code required. Log in with POST /api/login or send the X-Access-Code header."));
        }
        // The request body may be unread, so do not reuse the connection.
        response.closeConnection(true);
        return response;
    }

    private Response handleLogin(IHTTPSession session) {
        try {
            Map<String, String> files = new HashMap<>();
            session.parseBody(files);
            String code = firstParam(session.getParameters(), "code");

            AccessControl.Result result = access.checkCode(clientIp(session), code);
            if (result.outcome != AccessControl.Outcome.OK) {
                Log.i(TAG, "Web API: Login refused (" + result.outcome + ")");
                return authFailure(result);
            }

            String token = access.issueSession();
            Log.i(TAG, "Web API: Login succeeded");
            Response response = jsonResponse(Response.Status.OK, ApiJson.success("Logged in"));
            response.addHeader("Set-Cookie", sessionCookie(token, SESSION_MAX_AGE_SECONDS));
            return response;
        } catch (Exception e) {
            return internalError("Login error", e);
        }
    }

    private Response handleLogout(IHTTPSession session) {
        String token = readCookie(session.getHeaders().get("cookie"), COOKIE_NAME);
        access.revokeSession(token);
        Response response = jsonResponse(Response.Status.OK, ApiJson.success("Logged out"));
        response.addHeader("Set-Cookie", sessionCookie("", 0));
        return response;
    }

    // ---- API token ------------------------------------------------------------------------
    // The token is in one answer only, the one of /api/token/regenerate. It is never logged.

    private Response handleTokenStatus() {
        return jsonResponse(Response.Status.OK, "{\"exists\":" + access.hasApiToken() + "}");
    }

    private Response handleTokenRegenerate() {
        try {
            boolean replaced = access.hasApiToken();
            String token = access.regenerateApiToken();
            Log.i(TAG, "Web API: API token " + (replaced ? "replaced" : "made"));
            return jsonResponse(Response.Status.OK, "{\"success\":true,\"message\":"
                    + ApiJson.quote("New API token made. It is shown once") + ",\"token\":" + ApiJson.quote(token) + "}");
        } catch (Exception e) {
            return internalError("API token error", e);
        }
    }

    private Response handleTokenRevoke() {
        access.revokeApiToken();
        Log.i(TAG, "Web API: API token removed");
        return jsonResponse(Response.Status.OK, ApiJson.success("API token removed"));
    }

    // ---- Endpoints ------------------------------------------------------------------------

    private Response handleToggleWebServer(IHTTPSession session) {
        try {
            Map<String, String> files = new HashMap<>();
            session.parseBody(files);
            String enabledStr = firstParam(session.getParameters(), "enabled");

            if (!"true".equalsIgnoreCase(enabledStr) && !"false".equalsIgnoreCase(enabledStr)) {
                return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error("enabled must be true or false"));
            }

            boolean enable = Boolean.parseBoolean(enabledStr);

            SharedPreferences prefs = getPrefs();
            prefs.edit().putBoolean("web_server_enabled", enable).apply();
            Log.i(TAG, "Web API: Web server enabled set to " + enable);

            Response response = jsonResponse(Response.Status.OK,
                    ApiJson.success("Web server " + (enable ? "enabled" : "disabled (will stop shortly)")));
            if (!enable) {
                // Stop only after the response was written and its body stream closed.
                final InputStream body = response.getData();
                response.setData(new FilterInputStream(body) {
                    @Override
                    public void close() throws IOException {
                        try {
                            super.close();
                        } finally {
                            scheduleStop();
                        }
                    }
                });
            }
            return response;
        } catch (Exception e) {
            return internalError("Toggle web server error", e);
        }
    }

    private void scheduleStop() {
        new Thread(() -> {
            try {
                Thread.sleep(250); // let the socket flush; the connection thread must not stop its own server
                stop();
                Log.i(TAG, "WebServer stopped via API request");
            } catch (Exception e) {
                Log.e(TAG, "Error stopping web server", e);
            }
        }).start();
    }

    private Response handleEsphomeStatus() {
        return jsonResponse(Response.Status.OK, EsphomeWebApi.status(context));
    }

    private Response handleEsphomeSettings(IHTTPSession session) {
        try {
            Map<String, String> files = new HashMap<>();
            session.parseBody(files);
            Map<String, List<String>> params = session.getParameters();
            String error = EsphomeWebApi.applySettings(context,
                    firstParam(params, "enabled"), firstParam(params, "controls"));
            if (error != null) {
                return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error(error));
            }
            return jsonResponse(Response.Status.OK, EsphomeWebApi.status(context));
        } catch (Exception e) {
            return internalError("ESPHome settings error", e);
        }
    }

    private Response handleEsphomeKey() {
        try {
            return jsonResponse(Response.Status.OK, EsphomeWebApi.key(context));
        } catch (Exception e) {
            return internalError("ESPHome key error", e);
        }
    }

    private Response handleEsphomeRegenerateKey() {
        try {
            return jsonResponse(Response.Status.OK, EsphomeWebApi.regenerateKey(context));
        } catch (Exception e) {
            return internalError("ESPHome key regeneration error", e);
        }
    }

    private Response handleToggleSwitchPort(IHTTPSession session) {
        try {
            Map<String, String> files = new HashMap<>();
            session.parseBody(files);
            String enabledStr = firstParam(session.getParameters(), "enabled");

            if (!"true".equalsIgnoreCase(enabledStr) && !"false".equalsIgnoreCase(enabledStr)) {
                return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error("enabled must be true or false"));
            }

            boolean enable = Boolean.parseBoolean(enabledStr);
            AdbControls.get(context).setPortSwitchEnabled(enable);
            Log.i(TAG, "Web API: Port switching set to " + enable);

            return jsonResponse(Response.Status.OK,
                    "{\"success\":true,\"switchPortEnabled\":" + enable + ",\"message\":"
                            + ApiJson.quote("Port switching " + (enable ? "enabled" : "disabled")) + "}");
        } catch (Exception e) {
            return internalError("Toggle port switching error", e);
        }
    }

    /**
     * Looks for the wireless debugging port again. A service start is one of the reconcile
     * triggers, so starting the service is all that is needed. Port switching off only. The work
     * is in AdbControls, which the Home Assistant button uses too.
     */
    private Response handleFindPort() {
        try {
            switch (AdbControls.get(context).startFindPort()) {
                case PORT_SWITCHING_ON:
                    return jsonResponse(Response.Status.OK,
                            ApiJson.failure("Find port is only available when port switching is off."));
                case TOO_SOON: {
                    Response response = jsonResponse(TOO_MANY_REQUESTS,
                            ApiJson.error("Wait a few seconds before trying again."));
                    response.addHeader("Retry-After", "5");
                    return response;
                }
                default:
                    return jsonResponse(Response.Status.OK, ApiJson.success(
                            "Looking for the wireless debugging port. Check the status in a few seconds."));
            }
        } catch (RuntimeException e) {
            return internalError("Find port error", e);
        }
    }

    private Response handlePairing(IHTTPSession session) {
        try {
            Map<String, String> files = new HashMap<>();
            session.parseBody(files);
            Map<String, List<String>> params = session.getParameters();

            String portStr = firstParam(params, "port");
            String rawCode = firstParam(params, "code");

            Log.i(TAG, "Web API: Received pairing request - port: " + portStr);

            if (portStr == null || rawCode == null || portStr.isEmpty() || rawCode.isEmpty()) {
                return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error("Port and code required"));
            }

            String code = rawCode.replaceAll("\\s", "");
            if (!code.matches("[0-9]{6}")) {
                return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error("Pairing code must be 6 digits"));
            }

            int port = Integer.parseInt(portStr.trim());
            if (port < 1 || port > 65535) {
                return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error("Invalid port range (1-65535)"));
            }

            synchronized (pairLock) {
                long now = System.currentTimeMillis();
                if (now - lastPairAttemptMs < PAIR_COOLDOWN_MS) {
                    Response response = jsonResponse(TOO_MANY_REQUESTS,
                            ApiJson.error("Wait a few seconds before trying to pair again."));
                    response.addHeader("Retry-After", "3");
                    return response;
                }
                lastPairAttemptMs = now;
            }

            Log.i(TAG, "Web API: Pairing on port " + port);

            boolean success = adbHelper.pair("127.0.0.1", port, code);

            if (success) {
                SharedPreferences prefs = getPrefs();
                prefs.edit().putBoolean("is_paired", true).apply();
                Log.i(TAG, "Web API: Pairing successful");

                new Thread(() -> {
                    try {
                        Thread.sleep(2000);
                        Log.i(TAG, "Attempting to self-grant WRITE_SECURE_SETTINGS permission");

                        AdbEndpoint endpoint = discoverEndpoint();
                        if (endpoint == null) {
                            Log.w(TAG, "Could not discover ADB port for self-grant, skipping");
                            return;
                        }

                        boolean granted = false;
                        for (String host : NetworkUtils.getAdbCandidateHosts(context, endpoint.host)) {
                            Log.i(TAG, "Attempting self-grant via " + host + " on " + endpoint);
                            granted = adbHelper.selfGrantPermission(host, endpoint.port,
                                    context.getPackageName(), "android.permission.WRITE_SECURE_SETTINGS");
                            if (granted) break;
                        }

                        if (granted) {
                            Log.i(TAG, "Successfully self-granted WRITE_SECURE_SETTINGS permission!");
                        } else {
                            Log.w(TAG, "Failed to self-grant permission, user will need to grant manually");
                        }

                        TclAutostartProtection.Result policy = TclAutostartProtection.apply(
                                context.getContentResolver(),
                                context.getPackageName()
                        );
                        if (policy.success) {
                            boolean autoStartAllowed = false;
                            for (String host : NetworkUtils.getAdbCandidateHosts(context, endpoint.host)) {
                                autoStartAllowed = adbHelper.ensureTclAutoStart(
                                        host,
                                        endpoint.port,
                                        context.getPackageName()
                                );
                                if (autoStartAllowed) break;
                            }
                            Log.i(TAG, "TCL AUTO_START configured after pairing: " + autoStartAllowed);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error during self-grant attempt", e);
                    }
                }).start();

                return jsonResponse(Response.Status.OK,
                        ApiJson.success("Pairing successful! Attempting to self-grant permissions..."));
            } else {
                return jsonResponse(Response.Status.INTERNAL_ERROR,
                        ApiJson.error("Pairing failed. Make sure wireless debugging is enabled and code is correct."));
            }

        } catch (NumberFormatException e) {
            return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error("Invalid port number"));
        } catch (Exception e) {
            return internalError("Pairing error", e);
        }
    }

    private boolean hasSecureSettingsPermission() {
        return context.checkSelfPermission(WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    /** Reading needs no permission. A value that is missing or unreadable counts as off. */
    private boolean isWirelessDebuggingOn() {
        return Settings.Global.getInt(context.getContentResolver(), "adb_wifi_enabled", 0) == 1;
    }

    /**
     * Asks the device for WRITE_SECURE_SETTINGS again, the same way the pairing step does, and
     * reports what happened. The request runs while the caller waits, so the answer is the
     * result and not "started". A device that refuses the grant is an expected outcome, so it is
     * a normal answer, not an HTTP error. The work is in AdbControls, which the Home Assistant
     * button uses too, so only one request runs at a time whoever asked.
     */
    private Response handleRetrySecureSettingsPermission() {
        try {
            AdbControls.PermissionAttempt attempt =
                    AdbControls.get(context).requestSecureSettingsPermission();
            if (attempt.busy) {
                return jsonResponse(Response.Status.OK,
                        ApiJson.failure("A permission request is already running. Try again when it finishes."));
            }
            String message = SecureSettingsGrant.message(attempt.outcome);
            return jsonResponse(Response.Status.OK, SecureSettingsGrant.succeeded(attempt.outcome)
                    ? ApiJson.success(message)
                    : ApiJson.failure(message));
        } catch (Exception e) {
            return internalError("Permission request error", e);
        }
    }

    private Response handleStatus() {
        SharedPreferences prefs = getPrefs();
        String lastStatus = prefs.getString("last_status", "Not run yet");
        boolean isPaired = prefs.getBoolean("is_paired", false);
        int targetPort = getTargetPort();
        int currentPort = getCurrentPort();
        boolean webServerEnabled = prefs.getBoolean("web_server_enabled", true);
        boolean switchPortEnabled = isPortSwitchEnabled();
        PortState portState = PortStateStore.get(prefs);
        int lastKnownPort = PortStateStore.knownPort(prefs);
        boolean secureSettingsGranted = hasSecureSettingsPermission();
        boolean wirelessDebuggingOn = isWirelessDebuggingOn();
        String lastReconcile = prefs.getString("reconcile_last_outcome", null);
        String lastReconcileJson = lastReconcile == null ? "null" : ApiJson.quote(lastReconcile);
        long lastReconcileAt = prefs.getLong("reconcile_last_at", 0L);

        boolean adbTargetAvailable = checkTargetPortAvailable();

        String json = String.format(Locale.US,
                "{\"lastStatus\":%s,\"currentPort\":%d,\"isPaired\":%b,\"adb5555Available\":%b,\"targetPort\":%d,\"webServerEnabled\":%b,\"switchPortEnabled\":%b,\"portState\":%s,\"lastKnownPort\":%d,\"secureSettingsGranted\":%b,\"wirelessDebuggingOn\":%b}",
                ApiJson.quote(lastStatus), currentPort, isPaired, adbTargetAvailable, targetPort, webServerEnabled, switchPortEnabled,
                ApiJson.quote(portState.wire), lastKnownPort, secureSettingsGranted, wirelessDebuggingOn,
                !switchPortEnabled, lastReconcileJson, lastReconcileAt
        );
        return jsonResponse(Response.Status.OK, json);
    }

    private Response handleSetPort(IHTTPSession session) {
        try {
            Map<String, String> files = new HashMap<>();
            session.parseBody(files);
            String portStr = firstParam(session.getParameters(), "port");

            if (portStr == null || portStr.isEmpty()) {
                return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error("Port required"));
            }

            int port = Integer.parseInt(portStr);
            if (!AdbControls.get(context).setTargetPort(port)) {
                return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error("Invalid port range (1-65535)"));
            }
            Log.i(TAG, "Web API: Target port updated to " + port);

            return jsonResponse(Response.Status.OK,
                    ApiJson.success("Target port updated successfully to " + port));
        } catch (NumberFormatException e) {
            return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error("Invalid port number"));
        } catch (Exception e) {
            return internalError("Set port error", e);
        }
    }

    private Response handleLogs() {
        Process process = null;
        try {
            process = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-s", "ADBAutoEnable:*"});

            StringBuilder logs = new StringBuilder();
            try (InputStreamReader isr = new InputStreamReader(process.getInputStream());
                 BufferedReader reader = new BufferedReader(isr)) {

                String line;
                while ((line = reader.readLine()) != null) {
                    logs.append(line).append("\n");
                }
            }

            process.waitFor();

            String logsText = logs.toString();
            if (logsText.isEmpty()) {
                logsText = "No logs found for ADBAutoEnable";
            }

            return jsonResponse(Response.Status.OK, "{\"logs\":" + ApiJson.quote(logsText) + "}");
        } catch (Exception e) {
            return internalError("Failed to read logs", e);
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    private Response handleReset() {
        try {
            Log.i(TAG, "Web API: Resetting pairing status");

            SharedPreferences prefs = getPrefs();
            prefs.edit()
                    .putBoolean("is_paired", false)
                    .apply();

            File keyDir = new File(context.getFilesDir(), "adb_key");
            File pubKeyFile = new File(context.getFilesDir(), "adb_key.pub");
            File certFile = new File(context.getFilesDir(), "adb_cert");

            boolean deleted1 = keyDir.delete();
            boolean deleted2 = pubKeyFile.delete();
            boolean deleted3 = certFile.delete();

            Log.i(TAG, "Deleted adb_key: " + deleted1);
            Log.i(TAG, "Deleted adb_key.pub: " + deleted2);
            Log.i(TAG, "Deleted adb_cert: " + deleted3);

            Log.i(TAG, "Pairing reset successful");
            return jsonResponse(Response.Status.OK, ApiJson.success("Pairing reset successful. Please pair again."));

        } catch (Exception e) {
            return internalError("Reset error", e);
        }
    }

    private boolean checkTargetPortAvailable() {
        String deviceIP = getDeviceIP();
        int targetPort = getTargetPort();

        // Check device IP first (fixes Chromecast/TV devices that don't expose loopback)
        if (!deviceIP.equals("127.0.0.1") && checkSocket(deviceIP, targetPort)) {
            return true;
        }

        // Fallback to loopback
        return checkSocket("127.0.0.1", targetPort);
    }

    private int getCurrentPort() {
        return CurrentPortResolver.resolve(getDeviceIP(), getTargetPort(),
                getPrefs().getInt(KEY_LAST_PORT, -1), this::checkSocket);
    }

    private boolean checkSocket(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 300);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private Response handleTest() {
        new Thread(() -> {
            BootReceiver receiver = new BootReceiver();
            receiver.onReceive(context, new android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED));
        }).start();

        return jsonResponse(Response.Status.OK,
                ApiJson.success("Boot test started. Check logs below for progress."));
    }

    /**
     * Starts a manual port switch. The work, the guard against a second configuration and the
     * thread are in AdbControls, which the Home Assistant button uses too.
     */
    private Response handleSwitch() {
        AdbControls.SwitchStart start;
        try {
            start = AdbControls.get(context).startPortSwitch();
        } catch (RuntimeException e) {
            return internalError("Switch error", e);
        }
        switch (start) {
            case PORT_SWITCHING_OFF:
                return jsonResponse(Response.Status.OK,
                        ApiJson.failure("Port switching is turned off in settings."));
            case BUSY:
                return jsonResponse(Response.Status.OK,
                        ApiJson.failure("A port configuration is already running. Try again when it finishes."));
            default:
                return jsonResponse(Response.Status.OK,
                        ApiJson.success("Port switch started. Check logs below for status."));
        }
    }

    private int getTargetPort() {
        return getPrefs().getInt(KEY_TARGET_PORT, 5555);
    }

    private boolean isPortSwitchEnabled() {
        return getPrefs().getBoolean(KEY_SWITCH_PORT_ENABLED, true);
    }

    private AdbEndpoint discoverEndpoint() {
        return AdbControls.get(context).discoverEndpoint();
    }

    private String getDeviceIP() {
        return NetworkUtils.getLiveDeviceIP(context);
    }

    private String readAsset(String path) throws IOException {
        try (InputStream in = context.getAssets().open(path);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private Response serveAsset(String path, String mimeType) {
        try {
            return newFixedLengthResponse(Response.Status.OK, mimeType, readAsset(path));
        } catch (IOException e) {
            Log.e(TAG, "Web UI asset could not be loaded: " + path, e);
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found");
        }
    }

    private String getHTML() {
        try {
            return readAsset("web/index.html").replace("{{deviceIP}}", getDeviceIP());
        } catch (IOException e) {
            Log.e(TAG, "Web UI page could not be loaded", e);
            return "<!DOCTYPE html><html><body>Web UI assets could not be loaded.</body></html>";
        }
    }

    private String getLoginHTML() {
        try {
            return readAsset("web/login.html");
        } catch (IOException e) {
            Log.e(TAG, "Login page could not be loaded", e);
            return "<!DOCTYPE html><html><body>Login page could not be loaded.</body></html>";
        }
    }
}
