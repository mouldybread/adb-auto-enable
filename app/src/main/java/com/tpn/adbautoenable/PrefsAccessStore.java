package com.tpn.adbautoenable;

import android.content.Context;
import android.content.SharedPreferences;
import java.security.SecureRandom;

/** Keeps the access code and session hashes in the app's device-protected preferences. */
final class PrefsAccessStore implements AccessControl.Store {
    private static final String PREFS_NAME = "ADBAutoEnablePrefs";

    private final SharedPreferences prefs;

    private PrefsAccessStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    static AccessControl forContext(Context context) {
        SharedPreferences prefs = NetworkUtils.getDeviceProtectedPrefs(context, PREFS_NAME);
        return new AccessControl(new PrefsAccessStore(prefs), System::currentTimeMillis, new SecureRandom());
    }

    @Override
    public String getString(String key) {
        return prefs.getString(key, null);
    }

    @Override
    public void putString(String key, String value) {
        prefs.edit().putString(key, value).apply();
    }
}
