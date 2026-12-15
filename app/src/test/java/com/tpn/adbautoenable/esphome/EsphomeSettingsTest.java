package com.tpn.adbautoenable.esphome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.SharedPreferences;

import org.junit.Test;

public class EsphomeSettingsTest {
    private static SharedPreferences prefsStoring(Boolean stored) {
        SharedPreferences prefs = mock(SharedPreferences.class);
        when(prefs.getBoolean(eq(EsphomeSettings.KEY_ENABLED), anyBoolean()))
                .thenAnswer(invocation -> stored != null ? stored : (Boolean) invocation.getArgument(1));
        return prefs;
    }

    @Test public void isOffWhenNothingIsStored() {
        assertFalse(EsphomeSettings.isEnabled(prefsStoring(null)));
    }

    @Test public void isOnWhenStoredOn() {
        assertTrue(EsphomeSettings.isEnabled(prefsStoring(Boolean.TRUE)));
    }

    @Test public void isOffWhenStoredOff() {
        assertFalse(EsphomeSettings.isEnabled(prefsStoring(Boolean.FALSE)));
    }

    @Test public void isOffWhenTheStoredValueIsNotABoolean() {
        SharedPreferences prefs = mock(SharedPreferences.class);
        when(prefs.getBoolean(eq(EsphomeSettings.KEY_ENABLED), anyBoolean()))
                .thenThrow(new ClassCastException());
        assertFalse(EsphomeSettings.isEnabled(prefs));
    }

    @Test public void setEnabledWritesTheSwitchAndApplies() {
        SharedPreferences prefs = mock(SharedPreferences.class);
        SharedPreferences.Editor editor = mock(SharedPreferences.Editor.class);
        when(prefs.edit()).thenReturn(editor);
        when(editor.putBoolean(anyString(), anyBoolean())).thenReturn(editor);

        EsphomeSettings.setEnabled(prefs, true);

        verify(editor).putBoolean(EsphomeSettings.KEY_ENABLED, true);
        verify(editor).apply();
    }

    @Test public void thePortRangeIs6053To6072() {
        assertEquals(6053, EsphomeSettings.PREFERRED_PORT);
        assertEquals(20, EsphomeSettings.PORT_COUNT);
        assertEquals(6072, EsphomeSettings.LAST_PORT);
    }

    @Test public void theSwitchKeyIsStable() {
        assertEquals("esphome_enabled", EsphomeSettings.KEY_ENABLED);
    }
}
