package com.ahcrazy.applock;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Reads and writes AppLock settings and security state backed by Android Keystore
 * ({@link EncryptedSharedPreferences}), with one-time migration from legacy plaintext preferences
 * and transparent PBKDF2 hash upgrades on PIN verification.
 */
public final class AppLockSettings {

    private static final String ENCRYPTED_PREF_NAME = "applock_secure_prefs";
    private static final String ENCRYPTED_SECURITY_PREF_NAME = "applock_secure_cooldown_prefs";
    private static final String KEY_MIGRATED_FROM_LEGACY = "_migrated_from_legacy_v2";

    public static final String KEY_PIN_HASH = "settings_pin_hash";
    public static final String KEY_PIN_SALT = "settings_pin_salt";
    public static final String KEY_BIOMETRIC_ENABLED = "settings_biometric_enabled";
    public static final String KEY_PROTECTION_ENABLED = "settings_protection_enabled";
    public static final String KEY_RELOCK_TIMEOUT_MS = "settings_relock_timeout_ms";
    public static final String KEY_ANTI_TAMPER_ENABLED = "settings_anti_tamper_enabled";
    public static final String KEY_SHUFFLED_KEYPAD = "settings_shuffled_keypad";
    public static final String KEY_ACCESSIBILITY_ENGINE_ENABLED = "settings_accessibility_engine_enabled";

    /** Relock policy constants. */
    public static final long RELOCK_IMMEDIATE = 0L;
    public static final long RELOCK_30_SECONDS = 30_000L;
    public static final long RELOCK_1_MINUTE = 60_000L;
    public static final long RELOCK_5_MINUTES = 300_000L;
    public static final long RELOCK_UNTIL_SCREEN_OFF = -1L;

    private static volatile SharedPreferences cachedPrefs;
    private static volatile SharedPreferences cachedSecurityPrefs;

    private AppLockSettings() {
    }

    public static SharedPreferences prefs(Context context) {
        if (cachedPrefs != null) {
            return cachedPrefs;
        }
        synchronized (AppLockSettings.class) {
            if (cachedPrefs == null) {
                Context appContext = context.getApplicationContext();
                SharedPreferences prefs = createEncryptedPrefs(appContext, ENCRYPTED_PREF_NAME);
                if (prefs == null) {
                    prefs = appContext.getSharedPreferences(AppSelectionActivity.PREF_NAME, Context.MODE_PRIVATE);
                } else {
                    migrateLegacyIfNeeded(appContext, prefs);
                }
                cachedPrefs = prefs;
            }
            return cachedPrefs;
        }
    }

    static SharedPreferences securityPrefs(Context context) {
        if (cachedSecurityPrefs != null) {
            return cachedSecurityPrefs;
        }
        synchronized (AppLockSettings.class) {
            if (cachedSecurityPrefs == null) {
                Context appContext = context.getApplicationContext();
                SharedPreferences prefs = createEncryptedPrefs(appContext, ENCRYPTED_SECURITY_PREF_NAME);
                if (prefs == null) {
                    prefs = appContext.getSharedPreferences(CooldownManager.legacySecurityPrefName(), Context.MODE_PRIVATE);
                }
                cachedSecurityPrefs = prefs;
            }
            return cachedSecurityPrefs;
        }
    }

    private static SharedPreferences createEncryptedPrefs(Context appContext, String fileName) {
        try {
            MasterKey masterKey = new MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();
            return EncryptedSharedPreferences.create(
                    appContext,
                    fileName,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );
        } catch (Exception ignored) {
            // Safe fallback on devices with broken Keystore implementations.
            return null;
        }
    }

    private static void migrateLegacyIfNeeded(Context appContext, SharedPreferences target) {
        if (target.getBoolean(KEY_MIGRATED_FROM_LEGACY, false)) {
            return;
        }
        SharedPreferences legacy = appContext.getSharedPreferences(AppSelectionActivity.PREF_NAME, Context.MODE_PRIVATE);
        SharedPreferences.Editor targetEditor = target.edit();
        if (legacy.contains(KEY_PIN_HASH) && legacy.contains(KEY_PIN_SALT)) {
            targetEditor.putString(KEY_PIN_HASH, legacy.getString(KEY_PIN_HASH, null));
            targetEditor.putString(KEY_PIN_SALT, legacy.getString(KEY_PIN_SALT, null));
        }
        if (legacy.contains(KEY_BIOMETRIC_ENABLED)) {
            targetEditor.putBoolean(KEY_BIOMETRIC_ENABLED, legacy.getBoolean(KEY_BIOMETRIC_ENABLED, true));
        }
        if (legacy.contains(KEY_PROTECTION_ENABLED)) {
            targetEditor.putBoolean(KEY_PROTECTION_ENABLED, legacy.getBoolean(KEY_PROTECTION_ENABLED, true));
        }
        if (legacy.contains(AppSelectionActivity.KEY_LOCKED_APPS)) {
            Set<String> legacyApps = legacy.getStringSet(AppSelectionActivity.KEY_LOCKED_APPS, Collections.emptySet());
            targetEditor.putStringSet(AppSelectionActivity.KEY_LOCKED_APPS, new HashSet<>(legacyApps));
        }
        targetEditor.putBoolean(KEY_MIGRATED_FROM_LEGACY, true).apply();

        // Remove sensitive plaintext credentials from the legacy file once copied.
        legacy.edit()
                .remove(KEY_PIN_HASH)
                .remove(KEY_PIN_SALT)
                .apply();
    }

    public static Set<String> getLockedApps(Context context) {
        Set<String> stored = prefs(context).getStringSet(AppSelectionActivity.KEY_LOCKED_APPS, Collections.emptySet());
        return stored == null ? new HashSet<>() : new HashSet<>(stored);
    }

    public static void setLockedApps(Context context, Set<String> lockedApps) {
        Set<String> copy = lockedApps == null ? new HashSet<>() : new HashSet<>(lockedApps);
        prefs(context).edit().putStringSet(AppSelectionActivity.KEY_LOCKED_APPS, copy).apply();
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
        boolean valid = PinHasher.verify(pin, salt, hash);
        if (valid && PinHasher.needsRehash(hash)) {
            // Transparently upgrade legacy SHA-256 or lower-iteration hashes to PBKDF2 120k.
            setPin(context, pin);
        }
        return valid;
    }

    public static void clearPin(Context context) {
        prefs(context).edit()
                .remove(KEY_PIN_HASH)
                .remove(KEY_PIN_SALT)
                .apply();
    }

    /** Fingerprint unlock is on by default; turning it off uses the AppLock PIN. */
    public static boolean isBiometricEnabled(Context context) {
        return prefs(context).getBoolean(KEY_BIOMETRIC_ENABLED, true);
    }

    public static void setBiometricEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply();
    }

    /** Master switch: when off, monitoring stops triggering the lock screen. */
    public static boolean isProtectionEnabled(Context context) {
        return prefs(context).getBoolean(KEY_PROTECTION_ENABLED, true);
    }

    public static void setProtectionEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_PROTECTION_ENABLED, enabled).apply();
    }

    /** Relock grace timeout in ms. Default is immediate relock on leaving the app. */
    public static long getRelockTimeoutMs(Context context) {
        return prefs(context).getLong(KEY_RELOCK_TIMEOUT_MS, RELOCK_IMMEDIATE);
    }

    public static void setRelockTimeoutMs(Context context, long timeoutMs) {
        prefs(context).edit().putLong(KEY_RELOCK_TIMEOUT_MS, timeoutMs).apply();
    }

    /** Anti-tamper guard protects Android Settings and Package Installer screens. */
    public static boolean isAntiTamperEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ANTI_TAMPER_ENABLED, true);
    }

    public static void setAntiTamperEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ANTI_TAMPER_ENABLED, enabled).apply();
    }

    /** Shuffles PIN keypad digits each time the lock screen opens to defeat shoulder-surfing. */
    public static boolean isShuffledKeypadEnabled(Context context) {
        return prefs(context).getBoolean(KEY_SHUFFLED_KEYPAD, false);
    }

    public static void setShuffledKeypadEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_SHUFFLED_KEYPAD, enabled).apply();
    }

    /** When true and the Accessibility Service is active, it serves as the primary lock engine. */
    public static boolean isAccessibilityEngineEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ACCESSIBILITY_ENGINE_ENABLED, true);
    }

    public static void setAccessibilityEngineEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ACCESSIBILITY_ENGINE_ENABLED, enabled).apply();
    }
}
