package com.tpn.adbautoenable;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import com.tpn.adbautoenable.esphome.EsphomeHost;
import com.tpn.adbautoenable.esphome.PrefsRunStore;
import com.tpn.adbautoenable.esphome.RunReason;
import com.tpn.adbautoenable.esphome.RunRecorder;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;

public class AdbConfigService extends Service {
    private static final String TAG = "ADBAutoEnable";
    private static final String CHANNEL_ID = "ADBAutoEnableChannel";
    private static final String PREFS_NAME = "ADBAutoEnablePrefs";
    private static final String KEY_LAST_STATUS = "last_status";
    private static final String KEY_LAST_PORT = "last_port";
    private static final String KEY_TARGET_PORT = "target_port";
    private static final String KEY_SWITCH_PORT_ENABLED = "switch_port_enabled";
    private static final int INITIAL_BOOT_DELAY_SECONDS = 30;
    private static final int MAX_RETRY_ATTEMPTS = 3;
    private static final int RETRY_DELAY_SECONDS = 10;
    private static final int WEB_SERVER_PORT = 9093;
    private static final long TARGET_PORT_VERIFY_TIMEOUT_MS = 15000;
    private static final long WIRELESS_DEBUGGING_VERIFY_DELAY_MS = 3000;
    private static final long FAILED_ATTEMPT_PORT_WAIT_MS = 5000;
    private static final long FAILED_ATTEMPT_PORT_POLL_MS = 500;

    private volatile WebServer webServer;
    private final Object webServerLock = new Object();
    private boolean webServerStarting = false;
    private boolean webServerDestroyed = false;
    private volatile boolean isConfiguring = false;
    private ReconcileExecutor reconcileExecutor;
    // Home Assistant (ESPHome). Created on the first service start; does nothing while the feature is off.
    private EsphomeHost esphomeHost;
    // What the last configureAdb() decided about the secure-settings permission; null before the first.
    private volatile SecureSettingsPolicy.Action lastSecureSettingsAction = null;

    private SharedPreferences getPrefs() {
        return NetworkUtils.getDeviceProtectedPrefs(this, PREFS_NAME);
    }

    // Some devices disable BootReceiver behind the app's back, which takes it out
    // of the BOOT_COMPLETED resolution set and stops the app ever starting at
    // boot. A shell cannot undo that for an app that is not test-only, and
    // reinstalling loses the app's adb key, but the app may set its own
    // components, so it is repaired here on every service start.
    private void ensureBootReceiverEnabled() {
        try {
            PackageManager pm = getPackageManager();
            ComponentName receiver = new ComponentName(this, BootReceiver.class);
            // Anything that is not enabled, rather than the one disabled state:
            // DISABLED_USER and DISABLED_UNTIL_USED keep it out of the resolution
            // set just as surely, and DEFAULT means the manifest value, enabled.
            int state = pm.getComponentEnabledSetting(receiver);
            if (state != PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    && state != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                pm.setComponentEnabledSetting(receiver,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP);
                Log.i(TAG, "BootReceiver was disabled, re-enabled it");
            }
        } catch (Exception e) {
            Log.e(TAG, "Could not check or re-enable BootReceiver", e);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "AdbConfigService onCreate() called");

        // Log app version and device model for easier debugging
        String appVersion = "Unknown";
        try {
            android.content.pm.PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            appVersion = pInfo.versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            Log.e(TAG, "Unable to get package info", e);
        }

        String deviceInfo = android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL;
        Log.i(TAG, "Starting ADBAutoEnable v" + appVersion + " on device: " + deviceInfo);

        try {
            ensureBootReceiverEnabled();
            createNotificationChannel();
            Log.i(TAG, "Notification channel created");

            // Only start web server if enabled in preferences
            SharedPreferences prefs = getPrefs();
            if (prefs.getBoolean("web_server_enabled", true)) {
                startWebServer();
            } else {
                Log.i(TAG, "Web server is disabled by user preference");
            }
        } catch (Exception e) {
            Log.e(TAG, "Error in onCreate", e);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.i(TAG, "AdbConfigService onStartCommand() called");
        Log.i(TAG, "Intent: " + (intent != null ? intent.toString() : "NULL"));
        Log.i(TAG, "Flags: " + flags);

        if (intent != null) {
            Bundle extras = intent.getExtras();
            if (extras != null) {
                for (String key : extras.keySet()) {
                    Log.i(TAG, "Extra: " + key + " = " + extras.getString(key));
                }
            } else {
                Log.i(TAG, "Intent has no extras");
            }
        }

        boolean isBootConfigMode = intent != null && intent.getBooleanExtra("boot_config", false);
        Log.i(TAG, "isBootConfigMode: " + isBootConfigMode);

        try {
            // Start as foreground service IMMEDIATELY
            Notification notification = createNotification(
                    isBootConfigMode ? "Starting ADB configuration..." : "Web server running on port " + WEB_SERVER_PORT
            );
            startForeground(1, notification);
            Log.i(TAG, "Started foreground service with notification");

            // Ensure the web server state matches the user's preference
            SharedPreferences prefs = getPrefs();
            if (prefs.getBoolean("web_server_enabled", true)) {
                // NanoHTTPD's isAlive() checks if the server thread is actively running
                if (webServer == null || !webServer.isAlive()) {
                    Log.i(TAG, "Web server enabled but not running, starting it now...");
                    startWebServer();
                }
            } else {
                if (webServer != null) {
                    webServer.stop();
                    webServer = null;
                    Log.i(TAG, "Web server disabled by preference, ensuring it is stopped");
                }
            }

            ensureTclAutostartProtectionAsync();
            // Fix: Ensure wireless debugging is enabled on EVERY service start, not just boot events.
            enableWirelessDebuggingImmediately();

            // Network reconcile: only active while port switching is off (it removes itself when it is on)
            if (reconcileExecutor == null) {
                reconcileExecutor = new ReconcileExecutor(this, getPrefs(), () -> isConfiguring);
            }
            reconcileExecutor.sync();

            // Only run boot configuration if this is a boot event
            if (isBootConfigMode) {
                if (isConfiguring) {
                    Log.w(TAG, "Configuration already in progress, ignoring duplicate request");
                    return START_STICKY;
                }
                if (!PortConfigGuard.SHARED.tryStart(SystemClock.elapsedRealtime())) {
                    Log.w(TAG, "A manual port switch is running, ignoring boot configuration request");
                    return START_STICKY;
                }

                isConfiguring = true;
                setPortState(PortState.DISCOVERING);
                // The previous boot's result must not stay on screen as if it were this run's.
                updateStatus("Boot configuration starting...");

                // Run configuration in background thread
                new Thread(() -> {
                    try {
                        // Step 1: Wait for WiFi to be connected
                        waitForWifiConnection();
                        // The state is re-stamped after each long wait so a slow boot is not
                        // mistaken for a run that was killed.
                        setPortState(PortState.DISCOVERING);
                        // Step 2: Wait for system to stabilize
                        waitForBootStabilization();
                        setPortState(PortState.DISCOVERING);
                        // Step 3: Attempt configuration with retries
                        configureAdbWithRetries();
                    } catch (Exception e) {
                        Log.e(TAG, "Error in configuration thread", e);
                        setPortState(PortState.FAILED);
                        updateStatus("Failed - " + e.getMessage());
                        updateNotification("Web server running - Boot config failed");
                        recordRun(e instanceof InterruptedException
                                ? RunReason.INTERRUPTED : RunReason.ERROR);
                    } finally {
                        isConfiguring = false;
                        PortConfigGuard.SHARED.finish();
                    }
                    // Keep web server running
                    updateNotification("Web server running on port " + WEB_SERVER_PORT);
                }).start();
            }

            // Home Assistant (ESPHome): off by default. Off, this reads one boolean and nothing else
            // runs. On, the server starts on its own thread. It comes after the boot setup thread
            // has started, so nothing of it can run before the boot setup, and it cannot throw.
            if (esphomeHost == null) {
                esphomeHost = new EsphomeHost(this, getPrefs());
            }
            esphomeHost.sync();
        } catch (Exception e) {
            Log.e(TAG, "Error in onStartCommand", e);
        }

        return START_STICKY;
    }

    private void ensureTclAutostartProtectionAsync() {
        new Thread(() -> {
            TclAutostartProtection.Result policy = TclAutostartProtection.apply(
                    getContentResolver(),
                    getPackageName()
            );
            if (!policy.available) {
                return;
            }
            if (!policy.success) {
                Log.w(TAG, "TCL AppBootPolicy protection could not be applied");
                return;
            }

            SharedPreferences prefs = getPrefs();
            if (!prefs.getBoolean("is_paired", false)) {
                Log.i(TAG, "TCL AppBootPolicy applied; ADB pairing is needed for AUTO_START app-op");
                return;
            }

            int targetPort = getTargetPort();
            AdbHelper adbHelper = new AdbHelper(this);
            boolean allowed = adbHelper.ensureTclAutoStart(
                    getDeviceIP(),
                    targetPort,
                    getPackageName()
            );
            if (!allowed) {
                Log.w(TAG, "TCL AUTO_START app-op could not be verified");
            }
        }, "tcl-autostart-protection").start();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        if (reconcileExecutor != null) {
            reconcileExecutor.stop();
            reconcileExecutor = null;
        }
        if (esphomeHost != null) {
            esphomeHost.stop();
            esphomeHost = null;
        }
        super.onDestroy();
        Log.i(TAG, "AdbConfigService onDestroy() called");

        WebServer running;
        synchronized (webServerLock) {
            webServerDestroyed = true;
            running = webServer;
        }
        if (running != null) {
            running.stop();
            Log.i(TAG, "Web server stopped");
        }
    }

    private boolean hasSecureSettingsPermission() {
        return checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Reading needs no permission. A value that is missing or unreadable counts as off,
     * which is what the default of 0 gives.
     */
    private boolean isWirelessDebuggingOn() {
        return Settings.Global.getInt(getContentResolver(), "adb_wifi_enabled", 0) == 1;
    }

    private void enableWirelessDebuggingImmediately() {
        if (!hasSecureSettingsPermission()) {
            Log.i(TAG, "Step 0 skipped: WRITE_SECURE_SETTINGS is not granted");
            return;
        }
        try {
            Log.i(TAG, "Step 0: Immediately enabling wireless debugging & disabling key revocation...");

            // Enable Wireless Debugging
            Settings.Global.putInt(
                    getContentResolver(),
                    "adb_wifi_enabled",
                    1
            );

            // Disable automatic ADB authorization revocation (0 = never expire)
            Settings.Global.putLong(
                    getContentResolver(),
                    "adb_allowed_connection_time",
                    0L
            );

            Log.i(TAG, "Wireless debugging and key revocation settings successfully updated early");
        } catch (SecurityException e) {
            Log.e(TAG, "Early settings write failed - permission WRITE_SECURE_SETTINGS missing", e);
        } catch (Exception e) {
            Log.e(TAG, "Early settings write unexpected error", e);
        }
    }

    // The TLS setup (key and certificate) takes seconds on a TV box, and far longer while it
    // boots. It runs on its own thread: on the main thread it held up the boot broadcast and the
    // foreground service start, and the process was killed before the boot setup could run.
    private void startWebServer() {
        synchronized (webServerLock) {
            if (webServerStarting || webServerDestroyed) {
                return;
            }
            webServerStarting = true;
        }
        new Thread(() -> {
            WebServer started = null;
            try {
                started = new TlsWebServer(this, WEB_SERVER_PORT);
                started.start();
                Log.i(TAG, "Web server started on port " + WEB_SERVER_PORT);
            } catch (IOException e) {
                Log.e(TAG, "Failed to start web server", e);
                started = null;
            } catch (RuntimeException e) {
                Log.e(TAG, "Web server start failed", e);
                started = null;
            }
            boolean keep;
            synchronized (webServerLock) {
                keep = started != null && !webServerDestroyed;
                if (keep) {
                    webServer = started;
                }
                webServerStarting = false;
            }
            if (started != null && !keep) {
                started.stop();
            }
        }, "web-server-start").start();
    }

    private void waitForWifiConnection() throws InterruptedException {
        Log.i(TAG, "Waiting for WiFi connection...");
        updateNotification("Waiting for WiFi...");
        int maxWaitSeconds = 60;
        int waitedSeconds = 0;

        while (waitedSeconds < maxWaitSeconds) {
            if (isWifiConnected()) {
                String deviceIP = getDeviceIP();
                if (!deviceIP.equals("127.0.0.1") && !deviceIP.equals("0.0.0.0")) {
                    Log.i(TAG, "WiFi connected! Device IP: " + deviceIP);
                    return;
                }
            }
            Thread.sleep(1000);
            waitedSeconds++;
            if (waitedSeconds % 10 == 0) {
                Log.i(TAG, "Still waiting for WiFi... (" + waitedSeconds + "s)");
                updateNotification("Waiting for WiFi... (" + waitedSeconds + "s)");
            }
        }
        Log.w(TAG, "WiFi wait timeout - proceeding anyway");
    }

    private boolean isWifiConnected() {
        return NetworkUtils.isNetworkConnected(this);
    }

    private void waitForBootStabilization() throws InterruptedException {
        Log.i(TAG, "Waiting " + INITIAL_BOOT_DELAY_SECONDS + " seconds for system to stabilize...");
        for (int i = INITIAL_BOOT_DELAY_SECONDS; i > 0; i--) {
            updateNotification("System stabilizing... " + i + "s");
            Thread.sleep(1000);
            if (i % 10 == 0) {
                Log.i(TAG, "Boot stabilization: " + i + " seconds remaining");
            }
        }
        Log.i(TAG, "Boot stabilization complete");
    }

    private void configureAdbWithRetries() {
        // Why the latest failed attempt failed; only the code is kept, never the status text.
        RunReason lastAttemptReason = RunReason.ERROR;
        for (int attempt = 1; attempt <= MAX_RETRY_ATTEMPTS; attempt++) {
            Log.i(TAG, "Configuration attempt " + attempt + " of " + MAX_RETRY_ATTEMPTS);
            updateNotification("Attempt " + attempt + " of " + MAX_RETRY_ATTEMPTS);
            setPortState(PortState.DISCOVERING);

            lastSecureSettingsAction = null;
            boolean success = configureAdb();
            if (!success) {
                lastAttemptReason = failureReason();
            }
            if (!success && !SecureSettingsPolicy.retriesCanHelp(lastSecureSettingsAction)) {
                // configureAdb() has already set the status and the notification.
                Log.e(TAG, "Not retrying: " + SecureSettingsPolicy.STOP_STATUS);
                setPortState(PortState.FAILED);
                recordRun(lastAttemptReason);
                return;
            }
            if (!success) {
                // A failed attempt does not mean the target port is closed: it may have been
                // open all along, or opened just after the attempt gave up on it.
                success = recoverIfTargetPortAnswers(attempt);
            }
            if (success) {
                Log.i(TAG, "Configuration successful on attempt " + attempt);
                recordRun(isPortSwitchEnabled() ? RunReason.OK : RunReason.OK_PORT_SWITCHING_OFF);
                return;
            }

            if (attempt < MAX_RETRY_ATTEMPTS) {
                Log.i(TAG, "Attempt " + attempt + " failed, waiting " + RETRY_DELAY_SECONDS + "s before retry...");
                updateNotification("Failed, retrying in " + RETRY_DELAY_SECONDS + "s...");
                try {
                    Thread.sleep(RETRY_DELAY_SECONDS * 1000);
                } catch (InterruptedException e) {
                    Log.e(TAG, "Retry delay interrupted", e);
                    setPortState(PortState.FAILED);
                    recordRun(RunReason.INTERRUPTED);
                    return;
                }
            }
        }

        Log.e(TAG, "All " + MAX_RETRY_ATTEMPTS + " attempts failed");
        setPortState(PortState.FAILED);
        // The last attempt left its reason in the status; keep it in the final message.
        String finalStatus = BootStatusText.failedAfter(MAX_RETRY_ATTEMPTS,
                getPrefs().getString(KEY_LAST_STATUS, null));
        updateStatus(finalStatus);
        updateNotification(finalStatus);
        recordRun(lastAttemptReason);
    }

    /**
     * The reason the attempt that just failed gave, as a code. The secure-settings stop is known
     * from the policy decision; every other reason comes from the status line configureAdb()
     * wrote, and a line that is not a known one is an error. The text is not kept.
     */
    private RunReason failureReason() {
        if (lastSecureSettingsAction == SecureSettingsPolicy.Action.STOP) {
            return RunReason.PERMISSION_MISSING;
        }
        return RunReason.fromFailureStatus(getPrefs().getString(KEY_LAST_STATUS, null));
    }

    /**
     * Records the end of a boot setup run for the ESPHome entities. It writes only while the
     * ESPHome feature is on, and it never throws into the boot path.
     */
    private void recordRun(RunReason reason) {
        try {
            new RunRecorder(new PrefsRunStore(getPrefs())).record(reason);
        } catch (Throwable t) {
            Log.w(TAG, "The boot run could not be recorded (" + t.getClass().getSimpleName() + ")");
        }
    }

    /**
     * Called after a failed attempt. With port switching on, the goal is ADB on the target port,
     * so if that port answers the run is done: the retries would only run tcpip again and
     * restart adbd. The status keeps the reason the attempt reported. With port switching off
     * the target port is not the goal, so nothing is checked.
     */
    private boolean recoverIfTargetPortAnswers(int attempt) {
        if (!isPortSwitchEnabled()) return false;

        int targetPort = getTargetPort();
        String deviceIp = getDeviceIP();
        if ("0.0.0.0".equals(deviceIp)) deviceIp = null;
        String attemptStatus = getPrefs().getString(KEY_LAST_STATUS, null);

        try {
            if (!AttemptRecovery.targetAnswers(deviceIp, targetPort, this::isTcpPortOpen,
                    SystemClock::elapsedRealtime, millis -> Thread.sleep(millis),
                    FAILED_ATTEMPT_PORT_WAIT_MS, FAILED_ATTEMPT_PORT_POLL_MS)) {
                return false;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }

        Log.i(TAG, "Attempt " + attempt + " reported \"" + attemptStatus + "\" but target port "
                + targetPort + " answers; treating ADB as configured");
        setPortState(PortState.SWITCHED, targetPort);
        updateStatus(BootStatusText.targetPortAvailable(targetPort, attemptStatus));
        updateNotification("Success - ADB on port " + targetPort);
        return true;
    }

    private boolean configureAdb() {
        try {
            // Re-assert wireless debugging & auto-revocation settings when the permission
            // allows it. Without it the run only goes on if wireless debugging is already on.
            SecureSettingsPolicy.Action action = SecureSettingsPolicy.decide(
                    hasSecureSettingsPermission(), isWirelessDebuggingOn());
            lastSecureSettingsAction = action;
            if (action == SecureSettingsPolicy.Action.STOP) {
                Log.e(TAG, SecureSettingsPolicy.STOP_STATUS);
                updateStatus(SecureSettingsPolicy.STOP_STATUS);
                updateNotification(SecureSettingsPolicy.STOP_STATUS);
                return false;
            }
            if (action == SecureSettingsPolicy.Action.WRITE_SETTINGS) {
                Settings.Global.putInt(
                        getContentResolver(),
                        "adb_wifi_enabled",
                        1
                );
                Settings.Global.putLong(
                        getContentResolver(),
                        "adb_allowed_connection_time",
                        0L
                );
            } else {
                Log.w(TAG, SecureSettingsPolicy.CONTINUE_NOTE);
            }

            // Dual-homed devices can bind TLS ADB to Wi-Fi while Ethernet stays the
            // active network; prepare the Wi-Fi ADB stack before waiting for the
            // daemon. Adapted from #27 by @Andi316.
            prepareWirelessAdbStack();

            // Port switching is optional (#33). When it is off, enabling wireless
            // debugging is the whole job: no tcpip switch. The port is still looked up
            // afterwards, for display only.
            if (!isPortSwitchEnabled()) {
                boolean enabled = verifyWirelessDebuggingEnabled();
                if (enabled) discoverPortForDisplay();
                return enabled;
            }

            Log.i(TAG, "Step 2: Waiting for ADB service to start...");
            updateNotification("Waiting for ADB service...");
            Thread.sleep(15000);

            String deviceIP = getDeviceIP();
            Log.i(TAG, "Device IP: " + deviceIP);

            if (deviceIP.equals("127.0.0.1") || deviceIP.equals("0.0.0.0")) {
                Log.e(TAG, "Invalid device IP: " + deviceIP);
                updateStatus("Failed - no valid IP address");
                return false;
            }

            Log.i(TAG, "Step 3: Discovering ADB port...");
            updateNotification("Discovering ADB port...");
            updateStatus("Discovering ADB port...");

            AdbHelper adbHelper = new AdbHelper(this);

            AdbEndpoint endpoint = AdbDiscovery.discover(this);
            if (endpoint == null) {
                Log.i(TAG, "mDNS failed, falling back to port scan...");
                updateNotification("mDNS failed, scanning ports...");
                updateStatus("mDNS failed, scanning ports...");
                int cachedPort = getPrefs().getInt(KEY_LAST_PORT, -1);
                endpoint = AdbPortScanner.find(this, cachedPort,
                        candidate -> adbHelper.connect(candidate.host, candidate.port));
            }

            if (endpoint == null) {
                Log.e(TAG, "Could not find ADB port");
                updateStatus("Failed - port not found");
                updateNotification("Failed - port not found");
                return false;
            }

            Log.i(TAG, "Found ADB at " + endpoint);
            saveLastPort(endpoint.port);
            setPortState(PortState.DISCOVERED, endpoint.port);

            int targetPort = getTargetPort();
            Log.i(TAG, "Step 4: Switching to port " + targetPort + "...");
            updateNotification("Switching to port " + targetPort + "...");
            updateStatus("Switching to port " + targetPort + "...");

            // Loopback first (avoids hangs on some devices), then the resolved LAN
            // host and every local Wi-Fi/Ethernet address (Fixes #8, Fixes #21).
            boolean success = false;
            for (String host : NetworkUtils.getAdbCandidateHosts(this, endpoint.host)) {
                Log.i(TAG, "Switching via " + host + "...");
                success = adbHelper.switchToPort(host, endpoint.port, targetPort);
                if (success) break;
            }

            if (success) {
                // A successful tcpip command does not guarantee the listener is up yet.
                // Verify the target port is actually reachable before reporting success.
                // Adapted from #27 by @Andi316.
                String verifiedHost = waitForTargetPort(endpoint.host, targetPort);
                if (verifiedHost == null) {
                    Log.e(TAG, "tcpip command succeeded but target port "
                            + targetPort + " is not reachable");
                    updateStatus("Failed - target port not reachable");
                    updateNotification("Failed - target port not reachable");
                    return false;
                }
                Log.i(TAG, "Successfully configured ADB at " + verifiedHost + ":" + targetPort + "!");
                setPortState(PortState.SWITCHED, targetPort);
                updateStatus("Success - ADB at " + verifiedHost + ":" + targetPort);
                updateNotification("Success - ADB on port " + targetPort);
                return true;
            } else {
                Log.e(TAG, "Failed to switch to port " + targetPort);
                updateStatus("Failed - could not switch port");
                updateNotification("Failed - could not switch port");
                return false;
            }

        } catch (SecurityException e) {
            Log.e(TAG, "Permission denied - grant WRITE_SECURE_SETTINGS via ADB", e);
            updateStatus("Failed - permission denied");
            updateNotification("Failed - permission denied");
            return false;
        } catch (InterruptedException e) {
            Log.e(TAG, "Thread interrupted", e);
            updateStatus("Failed - interrupted");
            updateNotification("Failed - interrupted");
            return false;
        } catch (Exception e) {
            Log.e(TAG, "Unexpected error", e);
            updateStatus("Failed - " + e.getMessage());
            updateNotification("Failed - error");
            return false;
        }
    }

    private boolean isPortSwitchEnabled() {
        return getPrefs().getBoolean(KEY_SWITCH_PORT_ENABLED, true);
    }

    /**
     * Used when port switching is disabled. Android can silently reset
     * adb_wifi_enabled (for example when the current network is not trusted yet),
     * so read the setting back after a short delay instead of assuming the write
     * stuck. Returning false lets the normal retry loop re-assert it.
     */
    private boolean verifyWirelessDebuggingEnabled() throws InterruptedException {
        Log.i(TAG, "Port switching is disabled by preference; only enabling wireless debugging");
        updateNotification("Verifying wireless debugging...");
        updateStatus("Verifying wireless debugging...");
        Thread.sleep(WIRELESS_DEBUGGING_VERIFY_DELAY_MS);

        int enabled = Settings.Global.getInt(getContentResolver(), "adb_wifi_enabled", 0);
        if (enabled == 1) {
            Log.i(TAG, "Wireless debugging is enabled; port switch skipped");
            updateStatus("Success - wireless debugging enabled (port switch off)");
            updateNotification("Success - wireless debugging enabled");
            return true;
        }

        Log.e(TAG, "Wireless debugging was turned off again by Android");
        updateStatus("Failed - Android turned wireless debugging off");
        updateNotification("Failed - wireless debugging turned off");
        return false;
    }

    /**
     * Display only. With port switching off nothing else looks for the wireless debugging
     * port, so the web page would have no port to show. This never switches the port and
     * never changes whether the boot configuration succeeded: the caller has already
     * decided that, and any failure here is only recorded in the port state.
     */
    private void discoverPortForDisplay() {
        try {
            Log.i(TAG, "Port switching is off; looking up the wireless debugging port for display");
            updateNotification("Looking for the wireless debugging port...");
            AdbEndpoint endpoint = AdbDiscovery.discover(this);
            if (endpoint == null) {
                Log.i(TAG, "mDNS found nothing, falling back to port scan for display");
                updateNotification("mDNS failed, scanning ports...");
                int cachedPort = getPrefs().getInt(KEY_LAST_PORT, -1);
                endpoint = AdbPortScanner.find(this, cachedPort, new AdbTlsProbe());
            }
            if (endpoint != null) {
                Log.i(TAG, "Wireless debugging port for display: " + endpoint);
                saveLastPort(endpoint.port);
                setPortState(PortState.DISCOVERED, endpoint.port);
            } else {
                Log.i(TAG, "No wireless debugging port found for display");
                setPortState(PortState.FAILED);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Port lookup for display failed", e);
            setPortState(PortState.FAILED);
        }
    }

    /**
     * Dual-homed devices (for example Sony BRAVIA) can bind TLS ADB to the Wi-Fi
     * stack while Ethernet stays the ConnectivityManager active network. Keep Wi-Fi
     * requested, and on such devices re-request wireless ADB so it binds before
     * discovery runs. The Wi-Fi bounce from the original PR is omitted because
     * {@code setWifiEnabled} is a no-op for third-party apps on API 29+.
     * Adapted from #27 by @Andi316.
     */
    private void prepareWirelessAdbStack() {
        try {
            Settings.Global.putInt(getContentResolver(), "wifi_always_requested", 1);
        } catch (Exception e) {
            Log.w(TAG, "Unable to set wifi_always_requested", e);
        }

        String wifiIp = NetworkUtils.getIpv4ForInterface("wlan0");
        String ethIp = NetworkUtils.getIpv4ForInterface("eth0");
        if (ethIp == null) ethIp = NetworkUtils.getIpv4ForInterface("eth1");
        if (wifiIp == null || ethIp == null) return;

        Log.i(TAG, "Dual-homed device (Wi-Fi " + wifiIp + ", Ethernet " + ethIp
                + "); re-requesting wireless ADB so it binds to Wi-Fi");
        try {
            Settings.Global.putInt(getContentResolver(), "adb_wifi_enabled", 0);
            Thread.sleep(2000);
            Settings.Global.putInt(getContentResolver(), "adb_wifi_enabled", 1);
            Log.i(TAG, "Toggled adb_wifi_enabled 0 -> 1");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            Log.w(TAG, "Unable to toggle adb_wifi_enabled", e);
        }
    }

    /**
     * Polls the target port across the candidate hosts until one accepts a TCP
     * connection or the deadline passes; returns the host that answered.
     * Adapted from #27 by @Andi316.
     */
    private String waitForTargetPort(String resolvedHost, int targetPort)
            throws InterruptedException {
        List<String> hosts = NetworkUtils.getAdbCandidateHosts(this, resolvedHost);
        long deadline = SystemClock.elapsedRealtime() + TARGET_PORT_VERIFY_TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            for (String host : hosts) {
                if (Thread.currentThread().isInterrupted()) return null;
                if (isTcpPortOpen(host, targetPort)) return host;
            }
            Thread.sleep(500);
        }
        return null;
    }

    private boolean isTcpPortOpen(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 500);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String getDeviceIP() {
        return NetworkUtils.getLiveDeviceIP(this);
    }

    private int getTargetPort() {
        return getPrefs().getInt(KEY_TARGET_PORT, 5555);
    }

    private void updateStatus(String status) {
        getPrefs().edit().putString(KEY_LAST_STATUS, status).apply();
    }

    private void saveLastPort(int port) {
        getPrefs().edit().putInt(KEY_LAST_PORT, port).apply();
    }

    private void setPortState(PortState state) {
        PortStateStore.set(getPrefs(), state);
    }

    private void setPortState(PortState state, int knownPort) {
        PortStateStore.set(getPrefs(), state, knownPort);
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "ADB Configuration",
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setDescription("ADB auto-configuration service");
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.createNotificationChannel(channel);
        }
    }

    private Notification createNotification(String text) {
        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("ADB Auto-Enable")
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_notification)
                .build();
    }

    private void updateNotification(String text) {
        try {
            Notification notification = createNotification(text);
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) {
                manager.notify(1, notification);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error updating notification", e);
        }
    }
}
