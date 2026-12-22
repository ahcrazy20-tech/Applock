package com.ahcrazy.applock;

import android.content.Context;

import androidx.appcompat.app.AppCompatDelegate;

/** Colour and light/dark choice, applied to every screen including the lock screen. */
final class Appearance {

    static final int[] ACCENT_NAMES = {
            R.string.accent_green, R.string.accent_blue, R.string.accent_purple, R.string.accent_orange
    };
    private static final int[] ACCENT_STYLES = {
            R.style.Accent_Green, R.style.Accent_Blue, R.style.Accent_Purple, R.style.Accent_Orange
    };

    static final int[] NIGHT_NAMES = {R.string.night_system, R.string.night_light, R.string.night_dark};
    static final int[] NIGHT_MODES = {
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            AppCompatDelegate.MODE_NIGHT_NO,
            AppCompatDelegate.MODE_NIGHT_YES
    };

    private Appearance() {
    }

    static int accentStyle(Context context) {
        int accent = AppLockSettings.getAccent(context);
        return ACCENT_STYLES[accent >= 0 && accent < ACCENT_STYLES.length ? accent : 0];
    }

    static void applyNightMode(Context context) {
        AppCompatDelegate.setDefaultNightMode(AppLockSettings.getNightMode(context));
    }
}
