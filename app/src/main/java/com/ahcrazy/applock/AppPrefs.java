package com.ahcrazy.applock;

import android.content.Context;
import android.content.SharedPreferences;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

public final class AppPrefs {

    public static final String PREF_NAME = "AppLockPrefs";
    public static final String KEY_LOCKED_APPS = "locked_apps";
    public static final String KEY_SELF_LOCK = "self_lock_enabled";
    public static final String KEY_ALLOW_DEVICE_CREDENTIAL = "allow_device_credential";
    public static final String KEY_RELOCK_ON_SWITCH = "relock_on_switch";
    public static final String KEY_CUSTOM_PIN_ENABLED = "custom_pin_enabled";
    public static final String KEY_CUSTOM_PIN_HASH = "custom_pin_hash";
    public static final String KEY_AUTO_CHECK_UPDATES = "auto_check_updates";

    private AppPrefs() {
    }

    public static SharedPreferences get(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static Set<String> getLockedApps(Context context) {
        Set<String> stored = get(context).getStringSet(KEY_LOCKED_APPS, null);
        return stored == null ? new HashSet<>() : new HashSet<>(stored);
    }

    public static void setLockedApps(Context context, Set<String> apps) {
        get(context).edit().putStringSet(KEY_LOCKED_APPS, new HashSet<>(apps)).apply();
    }

    public static boolean isSelfLockEnabled(Context context) {
        return get(context).getBoolean(KEY_SELF_LOCK, false);
    }

    public static void setSelfLockEnabled(Context context, boolean enabled) {
        get(context).edit().putBoolean(KEY_SELF_LOCK, enabled).apply();
    }

    public static boolean isDeviceCredentialAllowed(Context context) {
        return get(context).getBoolean(KEY_ALLOW_DEVICE_CREDENTIAL, true);
    }

    public static void setDeviceCredentialAllowed(Context context, boolean allowed) {
        get(context).edit().putBoolean(KEY_ALLOW_DEVICE_CREDENTIAL, allowed).apply();
    }

    public static boolean isRelockOnSwitchEnabled(Context context) {
        return get(context).getBoolean(KEY_RELOCK_ON_SWITCH, true);
    }

    public static void setRelockOnSwitchEnabled(Context context, boolean enabled) {
        get(context).edit().putBoolean(KEY_RELOCK_ON_SWITCH, enabled).apply();
    }

    public static boolean isAutoCheckUpdatesEnabled(Context context) {
        return get(context).getBoolean(KEY_AUTO_CHECK_UPDATES, true);
    }

    public static void setAutoCheckUpdatesEnabled(Context context, boolean enabled) {
        get(context).edit().putBoolean(KEY_AUTO_CHECK_UPDATES, enabled).apply();
    }

    public static boolean isCustomPinEnabled(Context context) {
        return get(context).getBoolean(KEY_CUSTOM_PIN_ENABLED, false)
                && get(context).getString(KEY_CUSTOM_PIN_HASH, null) != null;
    }

    public static void setCustomPin(Context context, String pin) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String saltHex = bytesToHex(salt);
        String hashHex = sha256Hex(saltHex + ":" + pin);
        get(context).edit()
                .putString(KEY_CUSTOM_PIN_HASH, saltHex + ":" + hashHex)
                .putBoolean(KEY_CUSTOM_PIN_ENABLED, true)
                .apply();
    }

    public static void clearCustomPin(Context context) {
        get(context).edit()
                .remove(KEY_CUSTOM_PIN_HASH)
                .putBoolean(KEY_CUSTOM_PIN_ENABLED, false)
                .apply();
    }

    public static boolean verifyCustomPin(Context context, String pin) {
        String stored = get(context).getString(KEY_CUSTOM_PIN_HASH, null);
        if (stored == null || pin == null) {
            return false;
        }
        int sep = stored.indexOf(':');
        if (sep <= 0) {
            return false;
        }
        String saltHex = stored.substring(0, sep);
        String expectedHash = stored.substring(sep + 1);
        String actualHash = sha256Hex(saltHex + ":" + pin);
        return MessageDigest.isEqual(
                expectedHash.getBytes(StandardCharsets.UTF_8),
                actualHash.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return bytesToHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
