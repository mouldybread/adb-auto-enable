package com.tpn.adbautoenable;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

public class MainActivity extends Activity {

    private static final int WEB_PORT = 9093;
    private static final String PREFS_NAME = "ADBAutoEnablePrefs";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Read web server preference
        SharedPreferences prefs = NetworkUtils.getDeviceProtectedPrefs(this, PREFS_NAME);
        boolean webServerEnabled = prefs.getBoolean("web_server_enabled", true);

        // Start or stop the foreground service to manage web server state based on user preference
        if (webServerEnabled) {
            Intent serviceIntent = new Intent(this, AdbConfigService.class);
            serviceIntent.putExtra("boot_config", false);
            startForegroundService(serviceIntent);
        } else {
            Intent serviceIntent = new Intent(this, AdbConfigService.class);
            stopService(serviceIntent);
        }

        // Create UI
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(40, 40, 40, 40);

        // The title bar already shows the app name, so the first line is the address of the web interface
        TextView urlText = new TextView(this);
        urlText.setTextSize(20);
        urlText.setTextColor(0xFF2196F3);
        urlText.setText("http://" + getLocalIpAddress() + ":" + WEB_PORT);

        // Access code needed to open the web interface or call the API
        AccessControl access = PrefsAccessStore.forContext(this);

        LinearLayout codeRow = new LinearLayout(this);
        codeRow.setOrientation(LinearLayout.HORIZONTAL);
        codeRow.setGravity(Gravity.CENTER_VERTICAL);
        codeRow.setPadding(0, 30, 0, 0);

        TextView codeText = new TextView(this);
        codeText.setTextSize(24);
        codeText.setTypeface(Typeface.MONOSPACE);
        codeText.setText(accessCodeLine(access.getOrCreateCode()));

        Button newCodeButton = new Button(this);
        newCodeButton.setText("Generate new code");
        newCodeButton.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Generate a new access code?")
                .setMessage("Every browser and script using the current code will be logged out.")
                .setPositiveButton("Generate", (dialog, which) ->
                        codeText.setText(accessCodeLine(access.regenerateCode())))
                .setNegativeButton("Cancel", null)
                .show());

        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        buttonParams.leftMargin = 40;
        codeRow.addView(codeText);
        codeRow.addView(newCodeButton, buttonParams);

        // Native On-Device Toggle Switch for Web Server
        Switch webServerSwitch = new Switch(this);
        webServerSwitch.setTextSize(16);
        webServerSwitch.setText("\nEnable Web Interface on Boot");
        webServerSwitch.setChecked(webServerEnabled);
        webServerSwitch.setPadding(0, 30, 0, 10);

        webServerSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.edit().putBoolean("web_server_enabled", isChecked).apply();

            if (isChecked) {
                Intent serviceIntent = new Intent(this, AdbConfigService.class);
                serviceIntent.putExtra("boot_config", false);
                startForegroundService(serviceIntent);
            } else {
                stopService(new Intent(this, AdbConfigService.class));
            }
        });

        // Native On-Device Toggle Switch for the legacy ADB port switch (#33)
        Switch switchPortSwitch = new Switch(this);
        switchPortSwitch.setTextSize(16);
        switchPortSwitch.setText("\nSwitch ADB to legacy TCP port on boot");
        switchPortSwitch.setChecked(prefs.getBoolean("switch_port_enabled", true));
        switchPortSwitch.setPadding(0, 30, 0, 10);

        switchPortSwitch.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean("switch_port_enabled", isChecked).apply());

        TextView instructionText = new TextView(this);
        instructionText.setText("\nOpen this URL in your browser and enter the access code to configure pairing, target ports, and manage the app.\n\nGenerating a new code logs out every browser and script that used the old one.\n\nYou can also toggle the web server directly from this screen if you want it disabled on future reboots.\n\nTurn off the port switch to only enable Wireless Debugging at boot, without switching to the legacy TCP port.");
        // Lets a remote's D-pad move focus here, so the screen scrolls down to the end of the text
        instructionText.setFocusable(true);

        layout.addView(urlText);
        layout.addView(codeRow);
        layout.addView(webServerSwitch);
        layout.addView(switchPortSwitch);
        layout.addView(instructionText);

        // Scrollable, so nothing is cut off on small or low-resolution screens
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(layout);
        setContentView(scrollView);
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
