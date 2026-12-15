package com.tpn.adbautoenable.esphome;

import android.content.SharedPreferences;

/** Keeps the identity in the device-protected preferences, next to the other settings. */
public final class PrefsIdentityStore implements EsphomeIdentity.Store {
    private final SharedPreferences prefs;

    public PrefsIdentityStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    @Override public String getString(String key) {
        try {
            return prefs.getString(key, null);
        } catch (ClassCastException e) {
            return null;
        }
    }

    /** Written with commit(), so the caller knows whether it was saved. Not for the main thread. */
    @Override public boolean putString(String key, String value) {
        return prefs.edit().putString(key, value).commit();
    }
}
