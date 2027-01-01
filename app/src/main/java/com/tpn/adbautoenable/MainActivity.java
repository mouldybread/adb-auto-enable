package com.tpn.adbautoenable;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.tpn.adbautoenable.esphome.EsphomeSettings;

public class MainActivity extends Activity {

    private static final int WEB_PORT = 9093;
    private static final String PREFS_NAME = "ADBAutoEnablePrefs";
    private static final String KEY_WEB_SERVER_ENABLED = "web_server_enabled";
    private static final String KEY_SWITCH_PORT_ENABLED = "switch_port_enabled";

    private SharedPreferences prefs;
    private Switch webServerSwitch;
    private Switch switchPortSwitch;
    private Switch esphomeSwitch;

    // True while the switches are set from the stored values, so that does not count as a tap.
    private boolean updatingSwitches;

    // Kept in a field because SharedPreferences holds its listeners weakly. The web interface
    // changes these settings from the web server thread, so the switches follow them here.
    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener =
            (changedPrefs, key) -> {
                if (key == null || KEY_WEB_SERVER_ENABLED.equals(key)
                        || KEY_SWITCH_PORT_ENABLED.equals(key)
                        || EsphomeSettings.KEY_ENABLED.equals(key)) {
                    showStoredSettings();
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // The app name is drawn on the page itself, centred under the logo, so the small title
        // bar is not needed. Some themes (and TV) have no action bar at all.
        android.app.ActionBar titleBar = getActionBar();
        if (titleBar != null) {
            titleBar.hide();
        }

        // Read web server preference
        prefs = NetworkUtils.getDeviceProtectedPrefs(this, PREFS_NAME);
        boolean webServerEnabled = prefs.getBoolean(KEY_WEB_SERVER_ENABLED, true);

        // Start or stop the foreground service to match the settings
        applyServiceState();

        // Create UI
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(40, 40, 40, 40);

        // App logo at the top
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_logo);
        logo.setContentDescription("ADB Auto-Enable logo");
        logo.setPadding(0, 0, 0, 10);

        // The app name, centred under the logo and above the address of the web interface
        TextView titleText = new TextView(this);
        titleText.setText("ADB Auto-Enable");
        titleText.setTextSize(26);
        titleText.setTypeface(Typeface.DEFAULT_BOLD);
        titleText.setGravity(Gravity.CENTER_HORIZONTAL);
        titleText.setPadding(0, 0, 0, 20);

        // The address of the web interface, centred under the app name. The server speaks
        // HTTPS only.
        TextView urlText = new TextView(this);
        urlText.setTextSize(20);
        urlText.setTextColor(0xFF2196F3);
        urlText.setGravity(Gravity.CENTER_HORIZONTAL);
        urlText.setText("https://" + getLocalIpAddress() + ":" + WEB_PORT);

        // Access code needed to open the web interface or call the API: one centred line, with
        // the button to replace it on its own centred line below
        AccessControl access = PrefsAccessStore.forContext(this);

        TextView codeText = new TextView(this);
        codeText.setTextSize(24);
        codeText.setTypeface(Typeface.MONOSPACE);
        codeText.setGravity(Gravity.CENTER_HORIZONTAL);
        codeText.setPadding(0, 30, 0, 0);
        codeText.setText(accessCodeLine(access.getOrCreateCode()));

        Button newCodeButton = new Button(this);
        newCodeButton.setText("Generate new code");
        newCodeButton.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Generate a new access code?")
                .setMessage("Every browser and script using the current code will be logged out, and the API token will be removed.")
                .setPositiveButton("Generate", (dialog, which) ->
                        codeText.setText(accessCodeLine(access.regenerateCode())))
                .setNegativeButton("Cancel", null)
                .show());

        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        buttonParams.gravity = Gravity.CENTER_HORIZONTAL;

        // Native On-Device Toggle Switch for Web Server
        webServerSwitch = new Switch(this);
        webServerSwitch.setTextSize(16);
        webServerSwitch.setText("\nEnable Web Interface on Boot");
        webServerSwitch.setChecked(webServerEnabled);
        webServerSwitch.setPadding(0, 30, 0, 10);

        webServerSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            // Set from the stored value after a change made elsewhere: nothing to start or stop.
            if (updatingSwitches) {
                return;
            }
            prefs.edit().putBoolean(KEY_WEB_SERVER_ENABLED, isChecked).apply();
            // Off stops the whole service, unless Home Assistant (ESPHome) is on: then only the
            // web server stops and the service keeps running for ESPHome.
            applyServiceState();
        });

        // Native On-Device Toggle Switch for the legacy ADB port switch (#33)
        switchPortSwitch = new Switch(this);
        switchPortSwitch.setTextSize(16);
        switchPortSwitch.setText("\nSwitch ADB to legacy TCP port on boot");
        switchPortSwitch.setChecked(prefs.getBoolean(KEY_SWITCH_PORT_ENABLED, true));
        switchPortSwitch.setPadding(0, 30, 0, 10);

        switchPortSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingSwitches) {
                return;
            }
            prefs.edit().putBoolean(KEY_SWITCH_PORT_ENABLED, isChecked).apply();
        });

        // Native On-Device Toggle Switch for Home Assistant (ESPHome), off by default. The key
        // is shown on the web page only.
        esphomeSwitch = new Switch(this);
        esphomeSwitch.setTextSize(16);
        esphomeSwitch.setText("\nHome Assistant (ESPHome)");
        esphomeSwitch.setChecked(EsphomeSettings.isEnabled(prefs));
        esphomeSwitch.setPadding(0, 30, 0, 10);

        esphomeSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingSwitches) {
                return;
            }
            EsphomeSettings.setEnabled(prefs, isChecked);
            applyServiceState();
        });

        layout.addView(logo);
        layout.addView(titleText);
        layout.addView(urlText);
        layout.addView(codeText);
        layout.addView(newCodeButton, buttonParams);
        layout.addView(webServerSwitch);
        layout.addView(switchPortSwitch);
        layout.addView(esphomeSwitch);

        // Scrollable, so nothing is cut off on small or low-resolution screens
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(layout);
        padForSystemBars(scrollView);
        setContentView(scrollView);
    }

    /**
     * Makes the service match the settings. It runs while the web interface or Home Assistant
     * (ESPHome) is on. Starting it again is how a changed setting reaches it: the service reads
     * the settings at every start, and stops only the web server when that is off but ESPHome is
     * on. With ESPHome off this is what the web interface switch always did.
     */
    private void applyServiceState() {
        boolean webServerEnabled = prefs.getBoolean(KEY_WEB_SERVER_ENABLED, true);
        Intent serviceIntent = new Intent(this, AdbConfigService.class);
        if (webServerEnabled || EsphomeSettings.isEnabled(prefs)) {
            serviceIntent.putExtra("boot_config", false);
            startForegroundService(serviceIntent);
        } else {
            stopService(serviceIntent);
        }
    }

    /**
     * An app that targets SDK 35 is drawn edge to edge on Android 15 and later: under the status
     * bar, the title bar, the navigation bar and the display cutout. Without this padding the
     * first rows sit under them and the scroll view cannot bring them back (#59). Earlier
     * versions fit the window inside the system bars themselves, so they are left as they are.
     */
    @TargetApi(35)
    private static void padForSystemBars(ScrollView scrollView) {
        if (Build.VERSION.SDK_INT < 35) {
            return;
        }
        scrollView.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        prefs.registerOnSharedPreferenceChangeListener(prefsListener);
        // The settings may have changed while the screen was stopped.
        showStoredSettings();
    }

    @Override
    protected void onStop() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener);
        super.onStop();
    }

    /** Sets the switches from the stored values without running their tap handlers. */
    private void showStoredSettings() {
        updatingSwitches = true;
        try {
            webServerSwitch.setChecked(prefs.getBoolean(KEY_WEB_SERVER_ENABLED, true));
            switchPortSwitch.setChecked(prefs.getBoolean(KEY_SWITCH_PORT_ENABLED, true));
            esphomeSwitch.setChecked(EsphomeSettings.isEnabled(prefs));
        } finally {
            updatingSwitches = false;
        }
    }

    private static String formatCode(String code) {
        return code.substring(0, 3) + " " + code.substring(3);
    }

    private static String accessCodeLine(String code) {
        return "Access Code: " + formatCode(code);
    }

    private String getLocalIpAddress() {
        return NetworkUtils.getLiveDeviceIP(this);
    }
}
