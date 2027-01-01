package com.tpn.adbautoenable;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Starts {@link AdbConfigService} after a boot, to set up ADB, and after an update of this app, to bring
 * back the web UI and ESPHome API. Android does not restart an updated app's service on its own. Both
 * broadcasts are exempt from Android's limit on starting a foreground service from the background.
 */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "ADBAutoEnable";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        Log.i(TAG, "Received broadcast: " + action);

        if (isBoot(action)) {
            Log.i(TAG, "Boot event detected, starting ADB configuration service immediately...");
            startServiceNow(context, true);
        } else if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            // ADB is already set up for this boot; start the service as opening the app does.
            Log.i(TAG, "App updated, restarting the service");
            startServiceNow(context, false);
        } else {
            Log.i(TAG, "Ignoring broadcast: " + action);
        }
    }

    static boolean isBoot(String action) {
        return Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action);
    }

    private void startServiceNow(Context context, boolean bootConfig) {
        Intent serviceIntent = new Intent(context, AdbConfigService.class);
        serviceIntent.putExtra("boot_config", bootConfig);
        try {
            context.startForegroundService(serviceIntent);
        } catch (Exception e) {
            // Android refuses a foreground service start that comes too late after the broadcast.
            Log.e(TAG, "Could not start the service from the broadcast", e);
        }
    }
}
