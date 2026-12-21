package com.ahcrazy.applock;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Reads and writes the in-app settings (PIN, biometric unlock, protection on/off).
 *
 * Everything lives in the same SharedPreferences file the app selection screen already uses, so the
 * service and the lock screen see the same values.
 */
public final class AppLockSettings {

    public static final String KEY_PIN_HASH = "settings_pin_hash";
    public static final String KEY_PIN_SALT = "settings_pin_salt";
    public static final String KEY_BIOMETRIC_ENABLED = "settings_biometric_enabled";
    public static final String KEY_PROTECTION_ENABLED = "settings_protection_enabled";

    private AppLockSettings() {
    }

    public static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(AppSelectionActivity.PREF_NAME, Context.MODE_PRIVATE);
    }

    public static boolean hasPin(Context context) {
        SharedPreferences prefs = prefs(context);
        String hash = prefs.getString(KEY_PIN_HASH, null);
        String salt = prefs.getString(KEY_PIN_SALT, null);
        return hash != null && salt != null;
    }

    public static void setPin(Context context, String pin) {
        String salt = PinHasher.newSalt();
        String hash = PinHasher.hash(pin, salt);
        if (hash == null) {
            return;
        }
        prefs(context).edit()
                .putString(KEY_PIN_SALT, salt)
                .putString(KEY_PIN_HASH, hash)
                .apply();
    }

    public static boolean verifyPin(Context context, String pin) {
        SharedPreferences prefs = prefs(context);
        String hash = prefs.getString(KEY_PIN_HASH, null);
        String salt = prefs.getString(KEY_PIN_SALT, null);
        return PinHasher.verify(pin, salt, hash);
    }

    public static void clearPin(Context context) {
        prefs(context).edit()
                .remove(KEY_PIN_HASH)
                .remove(KEY_PIN_SALT)
                .apply();
    }

    /** Fingerprint unlock is on by default; turning it off leaves the device PIN / pattern. */
    public static boolean isBiometricEnabled(Context context) {
        return prefs(context).getBoolean(KEY_BIOMETRIC_ENABLED, true);
    }

    public static void setBiometricEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply();
    }

    /** Master switch: when off, the service stops showing the lock screen. */
    public static boolean isProtectionEnabled(Context context) {
        return prefs(context).getBoolean(KEY_PROTECTION_ENABLED, true);
    }

    public static void setProtectionEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_PROTECTION_ENABLED, enabled).apply();
    }

    /** Device Administrator enabled flag. */
    public static boolean isDeviceAdminEnabled(Context context) {
        return prefs(context).getBoolean(KEY_DEVICE_ADMIN_ENABLED, false);
    }

    public static void setDeviceAdminEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_DEVICE_ADMIN_ENABLED, enabled).apply();
    }
}
