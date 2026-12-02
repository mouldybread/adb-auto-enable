package com.tpn.adbautoenable;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import fi.iki.elonen.NanoHTTPD;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class WebServer extends NanoHTTPD {
    private static final String TAG = "ADBAutoEnable";
    private static final String PREFS_NAME = "ADBAutoEnablePrefs";
    private static final String KEY_TARGET_PORT = "target_port";
    private static final String KEY_SWITCH_PORT_ENABLED = "switch_port_enabled";

    private final Context context;
    private final AdbHelper adbHelper;

    public WebServer(Context context, int port) {
        super(port);
        this.context = context;
        this.adbHelper = new AdbHelper(context);
    }

    private SharedPreferences getPrefs() {
        return NetworkUtils.getDeviceProtectedPrefs(context, PREFS_NAME);
    }

    @Override
    public Response serve(IHTTPSession session) {
        String uri = session.getUri();
        Method method = session.getMethod();

        if (uri.startsWith("/api/")) {
            return serveApi(uri, method, session);
        } else if (uri.equals("/style.css")) {
            return serveAsset("web/style.css", "text/css; charset=utf-8");
        } else if (uri.equals("/app.js")) {
            return serveAsset("web/app.js", "application/javascript; charset=utf-8");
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
            case "/api/port":
                return method == Method.POST ? handleSetPort(session) : methodNotAllowed("POST");
            case "/api/reset":
                return method == Method.POST ? handleReset() : methodNotAllowed("POST");
            case "/api/webserver":
                return method == Method.POST ? handleToggleWebServer(session) : methodNotAllowed("POST");
            case "/api/switchport":
                return method == Method.POST ? handleToggleSwitchPort(session) : methodNotAllowed("POST");
            default:
                return jsonResponse(Response.Status.NOT_FOUND, ApiJson.error("Unknown endpoint: " + uri));
        }
    }

    private Response jsonResponse(Response.Status status, String json) {
        return newFixedLengthResponse(status, "application/json", json);
    }

    private Response methodNotAllowed(String allowed) {
        Response response = jsonResponse(Response.Status.METHOD_NOT_ALLOWED,
                ApiJson.error("Method not allowed. Use " + allowed + "."));
        response.addHeader("Allow", allowed);
        return response;
    }

    private static String firstParam(Map<String, List<String>> params, String name) {
        List<String> values = params.get(name);
        return (values != null && !values.isEmpty()) ? values.get(0) : null;
    }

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

            if (!enable) {
                // Stop server on a background thread after a brief delay so response finishes sending
                new Thread(() -> {
                    try {
                        Thread.sleep(500);
                        stop();
                        Log.i(TAG, "WebServer stopped via API request");
                    } catch (Exception e) {
                        Log.e(TAG, "Error stopping web server", e);
                    }
                }).start();
            }

            return jsonResponse(Response.Status.OK,
                    ApiJson.success("Web server " + (enable ? "enabled" : "disabled (will stop shortly)")));
        } catch (Exception e) {
            Log.e(TAG, "Web API: Toggle web server error", e);
            return jsonResponse(Response.Status.INTERNAL_ERROR, ApiJson.error(e.getMessage()));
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
            getPrefs().edit().putBoolean(KEY_SWITCH_PORT_ENABLED, enable).apply();
            Log.i(TAG, "Web API: Port switching set to " + enable);

            return jsonResponse(Response.Status.OK,
                    "{\"success\":true,\"switchPortEnabled\":" + enable + ",\"message\":"
                            + ApiJson.quote("Port switching " + (enable ? "enabled" : "disabled")) + "}");
        } catch (Exception e) {
            Log.e(TAG, "Web API: Toggle port switching error", e);
            return jsonResponse(Response.Status.INTERNAL_ERROR, ApiJson.error(e.getMessage()));
        }
    }

    private Response handlePairing(IHTTPSession session) {
        try {
            Map<String, String> files = new HashMap<>();
            session.parseBody(files);
            Map<String, List<String>> params = session.getParameters();

            String portStr = firstParam(params, "port");
            String code = firstParam(params, "code");

            Log.i(TAG, "Web API: Received pairing request - port: " + portStr);

            if (portStr == null || code == null || portStr.isEmpty() || code.isEmpty()) {
                return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error("Port and code required"));
            }

            int port = Integer.parseInt(portStr);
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
                                    "com.tpn.adbautoenable", "android.permission.WRITE_SECURE_SETTINGS");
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
            Log.e(TAG, "Web API: Pairing error", e);
            return jsonResponse(Response.Status.INTERNAL_ERROR, ApiJson.error(e.getMessage()));
        }
    }

    private Response handleStatus() {
        Log.d(TAG, "handleStatus() called - checking status");
        SharedPreferences prefs = getPrefs();
        String lastStatus = prefs.getString("last_status", "Not run yet");
        boolean isPaired = prefs.getBoolean("is_paired", false);
        int targetPort = getTargetPort();
        int currentPort = getCurrentPort();
        boolean webServerEnabled = prefs.getBoolean("web_server_enabled", true);
        boolean switchPortEnabled = isPortSwitchEnabled();

        boolean adbTargetAvailable = checkTargetPortAvailable();

        String json = String.format(Locale.US,
                "{\"lastStatus\":%s,\"currentPort\":%d,\"isPaired\":%b,\"adb5555Available\":%b,\"targetPort\":%d,\"webServerEnabled\":%b,\"switchPortEnabled\":%b}",
                ApiJson.quote(lastStatus), currentPort, isPaired, adbTargetAvailable, targetPort, webServerEnabled, switchPortEnabled
        );
        Log.d(TAG, "handleStatus() completed");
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
            if (port < 1 || port > 65535) {
                return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error("Invalid port range (1-65535)"));
            }

            SharedPreferences prefs = getPrefs();
            prefs.edit().putInt(KEY_TARGET_PORT, port).apply();
            Log.i(TAG, "Web API: Target port updated to " + port);

            return jsonResponse(Response.Status.OK,
                    ApiJson.success("Target port updated successfully to " + port));
        } catch (NumberFormatException e) {
            return jsonResponse(Response.Status.BAD_REQUEST, ApiJson.error("Invalid port number"));
        } catch (Exception e) {
            Log.e(TAG, "Web API: Set port error", e);
            return jsonResponse(Response.Status.INTERNAL_ERROR, ApiJson.error(e.getMessage()));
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
            Log.e(TAG, "Failed to read logs", e);
            return jsonResponse(Response.Status.INTERNAL_ERROR,
                    ApiJson.error("Failed to read logs: " + e.getMessage()));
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
            Log.e(TAG, "Web API: Reset error", e);
            return jsonResponse(Response.Status.INTERNAL_ERROR, ApiJson.error(e.getMessage()));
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
        int targetPort = getTargetPort();
        String deviceIP = getDeviceIP();

        // Check target port first
        if (!deviceIP.equals("127.0.0.1") && checkSocket(deviceIP, targetPort)) {
            return targetPort;
        }
        if (checkSocket("127.0.0.1", targetPort)) {
            return targetPort;
        }

        // Check last known successful port if different from target
        SharedPreferences prefs = getPrefs();
        int lastPort = prefs.getInt("last_port", -1);
        if (lastPort > 0 && lastPort != targetPort) {
            if (!deviceIP.equals("127.0.0.1") && checkSocket(deviceIP, lastPort)) {
                return lastPort;
            }
            if (checkSocket("127.0.0.1", lastPort)) {
                return lastPort;
            }
        }

        return -1;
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

    private Response handleSwitch() {
        if (!isPortSwitchEnabled()) {
            Log.i(TAG, "Web API: Port switch requested but port switching is turned off");
            return jsonResponse(Response.Status.OK,
                    ApiJson.failure("Port switching is turned off in settings."));
        }

        new Thread(() -> {
            try {
                Log.i(TAG, "Web API: Discovering ADB port...");
                AdbEndpoint endpoint = discoverEndpoint();

                if (endpoint == null) {
                    Log.e(TAG, "Web API: Could not find ADB port");
                    return;
                }

                int targetPort = getTargetPort();

                Log.i(TAG, "Web API: Found ADB at " + endpoint + ", switching to target port " + targetPort + "...");

                // Loopback first, then the resolved LAN host and local Wi-Fi/Ethernet
                // addresses (Fixes #8, Fixes #21).
                boolean success = false;
                for (String host : NetworkUtils.getAdbCandidateHosts(context, endpoint.host)) {
                    Log.i(TAG, "Web API: Switching via " + host + "...");
                    success = adbHelper.switchToPort(host, endpoint.port, targetPort);
                    if (success) break;
                }

                if (success) {
                    Log.i(TAG, "Web API: Successfully switched to port " + targetPort);
                } else {
                    Log.e(TAG, "Web API: Failed to switch to port " + targetPort);
                }

            } catch (Exception e) {
                Log.e(TAG, "Web API: Switch error", e);
            }

        }).start();

        return jsonResponse(Response.Status.OK,
                ApiJson.success("Port switch started. Check logs below for status."));
    }

    private int getTargetPort() {
        return getPrefs().getInt(KEY_TARGET_PORT, 5555);
    }

    private boolean isPortSwitchEnabled() {
        return getPrefs().getBoolean(KEY_SWITCH_PORT_ENABLED, true);
    }

    private AdbEndpoint discoverEndpoint() {
        AdbEndpoint endpoint = AdbDiscovery.discover(context);
        if (endpoint != null) return endpoint;
        Log.i(TAG, "mDNS discovery found nothing, falling back to port scan");
        int cachedPort = getPrefs().getInt("last_port", -1);
        return AdbPortScanner.find(context, cachedPort,
                candidate -> adbHelper.connect(candidate.host, candidate.port));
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
}
