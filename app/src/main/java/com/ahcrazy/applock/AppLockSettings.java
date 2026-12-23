package com.ahcrazy.applock;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * AppLock settings and credentials.
 *
 * <p>Settings live in an app-private preference file that can always be read, so a Keystore problem
 * can never make the app forget which apps are locked. Only the PBKDF2 credential records are
 * additionally encrypted with the Android Keystore. When such a record exists but cannot be read,
 * {@link #getCredentialState} answers {@link CredentialState#UNREADABLE}: the app stays locked
 * instead of behaving as if no PIN had ever been set.
 */
@SuppressLint("ApplySharedPref") // Security state must be on disk before the caller continues.
public final class AppLockSettings {

    /** Whether an AppLock PIN exists and can be checked. */
    public enum CredentialState {
        NONE,
        READY,
        UNREADABLE
    }

    private static final String TAG = "AppLockSettings";

    static final String PREF_NAME = "applock_settings_v3";
    private static final String SECURITY_PREF_NAME = "applock_security_v3";
    private static final String KEY_MIGRATED = "_migrated_to_v3";
    /** The encrypted file of v2.x exists but could not be opened; its PIN is not lost silently. */
    private static final String KEY_LEGACY_UNREADABLE = "_legacy_store_unreadable";

    private static final String KEY_PIN_RECORD = "pin_record";
    private static final String KEY_RECOVERY_RECORD = "recovery_record";
    private static final String RECORD_KEYSTORE = "ks1:";
    private static final String RECORD_PLAIN = "pb1:";

    static final String KEY_LOCKED_APPS = "locked_apps";
    static final String KEY_BIOMETRIC_ENABLED = "settings_biometric_enabled";
    static final String KEY_PROTECTION_ENABLED = "settings_protection_enabled";
    static final String KEY_RELOCK_TIMEOUT_MS = "settings_relock_timeout_ms";
    static final String KEY_ANTI_TAMPER_ENABLED = "settings_anti_tamper_enabled";
    static final String KEY_SHUFFLED_KEYPAD = "settings_shuffled_keypad";
    static final String KEY_ACCESSIBILITY_ENGINE_ENABLED = "settings_accessibility_engine_enabled";

    private static final String KEY_HIDE_NOTIFICATIONS = "settings_hide_notifications";
    private static final String KEY_HIDE_IN_RECENTS = "settings_hide_in_recents";
    private static final String KEY_NEW_APP_PROMPT = "settings_new_app_prompt";
    private static final String KEY_INTRUDER_PHOTO = "settings_intruder_photo";
    private static final String KEY_CREDENTIAL_IS_PATTERN = "credential_is_pattern";
    private static final String KEY_RELOCK_BY_APP = "relock_by_app";
    private static final String KEY_SCHEDULE_ENABLED = "schedule_enabled";
    private static final String KEY_SCHEDULE_START = "schedule_start";
    private static final String KEY_SCHEDULE_END = "schedule_end";
    private static final String KEY_AUTO_UPDATE = "settings_auto_update_check";
    private static final String KEY_LAST_UPDATE_CHECK = "last_update_check_ms";
    private static final String KEY_ACCENT = "theme_accent";
    private static final String KEY_NIGHT_MODE = "theme_night_mode";

    /** What a backup holds. Credentials and the master switch are left out on purpose. */
    private static final String[] BACKUP_KEYS = {
            KEY_LOCKED_APPS, KEY_BIOMETRIC_ENABLED, KEY_RELOCK_TIMEOUT_MS, KEY_ANTI_TAMPER_ENABLED,
            KEY_SHUFFLED_KEYPAD, KEY_ACCESSIBILITY_ENGINE_ENABLED, KEY_HIDE_NOTIFICATIONS,
            KEY_NEW_APP_PROMPT, KEY_RELOCK_BY_APP, KEY_SCHEDULE_ENABLED, KEY_SCHEDULE_START,
            KEY_SCHEDULE_END, KEY_AUTO_UPDATE, KEY_ACCENT, KEY_NIGHT_MODE,
            KEY_HIDE_IN_RECENTS
    };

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

    // ---------------------------------------------------------------------------------- storage

    public static SharedPreferences prefs(Context context) {
        SharedPreferences prefs = cachedPrefs;
        if (prefs != null) {
            return prefs;
        }
        synchronized (AppLockSettings.class) {
            if (cachedPrefs == null) {
                Context app = context.getApplicationContext();
                SharedPreferences opened = app.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
                if (!opened.getBoolean(KEY_MIGRATED, false)) {
                    migrate(app, opened);
                }
                cachedPrefs = opened;
            }
            return cachedPrefs;
        }
    }

    static SharedPreferences securityPrefs(Context context) {
        SharedPreferences prefs = cachedSecurityPrefs;
        if (prefs == null) {
            prefs = context.getApplicationContext()
                    .getSharedPreferences(SECURITY_PREF_NAME, Context.MODE_PRIVATE);
            cachedSecurityPrefs = prefs;
        }
        return prefs;
    }

    /** Drops the cached preference handles so each test starts from its own storage. */
    static void resetForTests() {
        cachedPrefs = null;
        cachedSecurityPrefs = null;
    }

    private static void migrate(Context app, SharedPreferences target) {
        SharedPreferences plain = app.getSharedPreferences(LegacyStore.PLAIN_NAME, Context.MODE_PRIVATE);
        boolean encryptedExists = new File(app.getDataDir(),
                "shared_prefs/" + LegacyStore.ENCRYPTED_NAME + ".xml").exists();
        SharedPreferences.Editor editor = target.edit();
        if (encryptedExists) {
            try {
                copyLegacy(LegacyStore.openEncrypted(app), editor);
            } catch (Exception e) {
                Log.e(TAG, "The v2 settings could not be opened; staying locked", e);
                // The plaintext file of v1 still lists the apps that were locked back then.
                SharedPreferences.Editor damaged = target.edit();
                if (!target.contains(KEY_LOCKED_APPS)) {
                    damaged.putStringSet(KEY_LOCKED_APPS, new HashSet<>(
                            plain.getStringSet(KEY_LOCKED_APPS, Collections.emptySet())));
                }
                damaged.putBoolean(KEY_LEGACY_UNREADABLE, true).commit();
                return; // Not marked as migrated: tried again on the next start.
            }
        } else {
            copyLegacy(plain, editor);
        }
        editor.remove(KEY_LEGACY_UNREADABLE).putBoolean(KEY_MIGRATED, true);
        if (editor.commit()) {
            LegacyStore.delete(app);
        }
    }

    private static void copyLegacy(SharedPreferences source, SharedPreferences.Editor editor) {
        String hash = source.getString(LegacyStore.KEY_PIN_HASH, null);
        String salt = source.getString(LegacyStore.KEY_PIN_SALT, null);
        if (hash != null && salt != null) {
            editor.putString(KEY_PIN_RECORD, seal(salt, hash));
        }
        if (source.contains(KEY_LOCKED_APPS)) {
            editor.putStringSet(KEY_LOCKED_APPS, new HashSet<>(
                    source.getStringSet(KEY_LOCKED_APPS, Collections.emptySet())));
        }
        String[] flags = {KEY_BIOMETRIC_ENABLED, KEY_PROTECTION_ENABLED, KEY_ANTI_TAMPER_ENABLED,
                KEY_SHUFFLED_KEYPAD, KEY_ACCESSIBILITY_ENGINE_ENABLED};
        for (String flag : flags) {
            if (source.contains(flag)) {
                editor.putBoolean(flag, source.getBoolean(flag, true));
            }
        }
        if (source.contains(KEY_RELOCK_TIMEOUT_MS)) {
            editor.putLong(KEY_RELOCK_TIMEOUT_MS, source.getLong(KEY_RELOCK_TIMEOUT_MS, RELOCK_IMMEDIATE));
        }
    }

    // ------------------------------------------------------------------------------ credentials

    public static CredentialState getCredentialState(Context context) {
        SharedPreferences prefs = prefs(context);
        String record = prefs.getString(KEY_PIN_RECORD, null);
        if (record == null) {
            return prefs.getBoolean(KEY_LEGACY_UNREADABLE, false)
                    ? CredentialState.UNREADABLE : CredentialState.NONE;
        }
        return open(record) != null ? CredentialState.READY : CredentialState.UNREADABLE;
    }

    /** True when a PIN was set, even if its record cannot be read right now. */
    public static boolean hasPin(Context context) {
        SharedPreferences prefs = prefs(context);
        return prefs.contains(KEY_PIN_RECORD) || prefs.getBoolean(KEY_LEGACY_UNREADABLE, false);
    }

    /** Stores a new PIN. Slow (PBKDF2): call it off the main thread. */
    public static boolean setPin(Context context, String pin) {
        return setCredential(context, pin, isPattern(context));
    }

    static boolean setCredential(Context context, String pin, boolean pattern) {
        String record = newRecord(pin);
        return record != null && prefs(context).edit()
                .putString(KEY_PIN_RECORD, record)
                .putBoolean(KEY_CREDENTIAL_IS_PATTERN, pattern)
                .remove(KEY_LEGACY_UNREADABLE)
                .putBoolean(KEY_MIGRATED, true)
                .commit();
    }

    /**
     * Compares {@code pin} with the stored one, without counting failures. Screens must go through
     * {@link CredentialVerifier}, which enforces the attempt limit.
     */
    static boolean matchesPin(Context context, String pin) {
        String[] parts = open(prefs(context).getString(KEY_PIN_RECORD, null));
        if (parts == null || !PinHasher.verify(pin, parts[0], parts[1])) {
            return false;
        }
        if (PinHasher.needsRehash(parts[1])) {
            setPin(context, pin);
        }
        return true;
    }

    public static boolean hasRecoveryCode(Context context) {
        return prefs(context).contains(KEY_RECOVERY_RECORD);
    }

    static boolean setRecoveryCode(Context context, String code) {
        String record = newRecord(RecoveryCode.normalize(code));
        return record != null
                && prefs(context).edit().putString(KEY_RECOVERY_RECORD, record).commit()
                && (!OwnerMode.isActive(context) || keepRecoveryCodeReadable(context));
    }

    /**
     * Drops the Keystore layer of the recovery code's hash: {@link OwnerMode} must stay undoable
     * even if the phone loses that key. The code is random (about 78 bits), so its hash cannot be
     * guessed. False when there is no usable recovery code.
     */
    static boolean keepRecoveryCodeReadable(Context context) {
        String record = prefs(context).getString(KEY_RECOVERY_RECORD, null);
        String[] parts = open(record);
        return parts != null && (record.startsWith(RECORD_PLAIN) || prefs(context).edit()
                .putString(KEY_RECOVERY_RECORD, RECORD_PLAIN + parts[0] + "|" + parts[1]).commit());
    }

    static boolean matchesRecoveryCode(Context context, String code) {
        String[] parts = open(prefs(context).getString(KEY_RECOVERY_RECORD, null));
        return parts != null && PinHasher.verify(RecoveryCode.normalize(code), parts[0], parts[1]);
    }

    private static String newRecord(String secret) {
        String salt = PinHasher.newSalt();
        String hash = PinHasher.hash(secret, salt);
        return hash == null ? null : seal(salt, hash);
    }

    private static String seal(String salt, String hash) {
        String body = salt + "|" + hash;
        try {
            return RECORD_KEYSTORE + KeystoreBox.encrypt(body);
        } catch (Exception e) {
            // The record is still a salted PBKDF2 hash in app-private storage.
            Log.w(TAG, "Keystore unavailable, storing the hash without the extra layer", e);
            return RECORD_PLAIN + body;
        }
    }

    /** Returns {salt, hash}, or null when the record is missing or cannot be decrypted. */
    private static String[] open(String record) {
        if (record == null) {
            return null;
        }
        String body;
        if (record.startsWith(RECORD_PLAIN)) {
            body = record.substring(RECORD_PLAIN.length());
        } else if (record.startsWith(RECORD_KEYSTORE)) {
            try {
                body = KeystoreBox.decrypt(record.substring(RECORD_KEYSTORE.length()));
            } catch (Exception e) {
                Log.e(TAG, "The credential record cannot be decrypted", e);
                return null;
            }
        } else {
            return null;
        }
        int separator = body.indexOf('|');
        return separator <= 0 ? null
                : new String[]{body.substring(0, separator), body.substring(separator + 1)};
    }

    // --------------------------------------------------------------------------------- settings

    public static Set<String> getLockedApps(Context context) {
        return new HashSet<>(prefs(context).getStringSet(KEY_LOCKED_APPS, Collections.emptySet()));
    }

    /** Adds or removes one app without touching locked apps that are not installed right now. */
    public static void setAppLocked(Context context, String packageName, boolean locked) {
        Set<String> apps = getLockedApps(context);
        if (locked ? apps.add(packageName) : apps.remove(packageName)) {
            prefs(context).edit().putStringSet(KEY_LOCKED_APPS, apps).apply();
        }
    }

    /** Fingerprint unlock is on by default; turning it off uses the AppLock PIN. */
    public static boolean isBiometricEnabled(Context context) {
        return prefs(context).getBoolean(KEY_BIOMETRIC_ENABLED, true);
    }

    public static void setBiometricEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply();
    }

    /** Master switch. Use {@link ProtectionController} to change it together with the service. */
    public static boolean isProtectionEnabled(Context context) {
        return prefs(context).getBoolean(KEY_PROTECTION_ENABLED, true);
    }

    static void setProtectionEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_PROTECTION_ENABLED, enabled).commit();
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

    /** True when the stored credential is drawn on {@link PatternView} instead of typed. */
    static boolean isPattern(Context context) {
        return prefs(context).getBoolean(KEY_CREDENTIAL_IS_PATTERN, false);
    }

    static boolean isHideNotificationsEnabled(Context context) {
        return prefs(context).getBoolean(KEY_HIDE_NOTIFICATIONS, false);
    }

    static void setHideNotificationsEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_HIDE_NOTIFICATIONS, enabled).apply();
    }

    /** Covers the previews of locked apps in the open-apps screen; needs the accessibility service. */
    static boolean isHideInRecentsEnabled(Context context) {
        return prefs(context).getBoolean(KEY_HIDE_IN_RECENTS, true);
    }

    static void setHideInRecentsEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_HIDE_IN_RECENTS, enabled).apply();
    }

    static boolean isNewAppPromptEnabled(Context context) {
        return prefs(context).getBoolean(KEY_NEW_APP_PROMPT, true);
    }

    static void setNewAppPromptEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_NEW_APP_PROMPT, enabled).apply();
    }

    static boolean isIntruderPhotoEnabled(Context context) {
        return prefs(context).getBoolean(KEY_INTRUDER_PHOTO, false);
    }

    static void setIntruderPhotoEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_INTRUDER_PHOTO, enabled).apply();
    }

    static LockSchedule getSchedule(Context context) {
        SharedPreferences prefs = prefs(context);
        return new LockSchedule(prefs.getBoolean(KEY_SCHEDULE_ENABLED, false),
                prefs.getInt(KEY_SCHEDULE_START, 22 * 60), prefs.getInt(KEY_SCHEDULE_END, 7 * 60));
    }

    static void setSchedule(Context context, LockSchedule schedule) {
        prefs(context).edit()
                .putBoolean(KEY_SCHEDULE_ENABLED, schedule.enabled)
                .putInt(KEY_SCHEDULE_START, schedule.startMinute)
                .putInt(KEY_SCHEDULE_END, schedule.endMinute)
                .apply();
    }

    /** Relock delays that differ from the general one, by package name. */
    static Map<String, Long> getRelockByApp(Context context) {
        Map<String, Long> delays = new HashMap<>();
        for (String item : prefs(context).getStringSet(KEY_RELOCK_BY_APP, Collections.emptySet())) {
            int separator = item.indexOf('=');
            try {
                delays.put(item.substring(0, separator), Long.parseLong(item.substring(separator + 1)));
            } catch (RuntimeException e) {
                Log.w(TAG, "Ignoring a malformed relock delay");
            }
        }
        return delays;
    }

    /** Sets one app's relock delay; null returns it to the general one. */
    static void setRelockForApp(Context context, String packageName, @Nullable Long timeoutMs) {
        Map<String, Long> delays = getRelockByApp(context);
        if (timeoutMs == null) {
            delays.remove(packageName);
        } else {
            delays.put(packageName, timeoutMs);
        }
        Set<String> items = new HashSet<>();
        for (Map.Entry<String, Long> delay : delays.entrySet()) {
            items.add(delay.getKey() + "=" + delay.getValue());
        }
        prefs(context).edit().putStringSet(KEY_RELOCK_BY_APP, items).apply();
    }

    static int getAccent(Context context) {
        return prefs(context).getInt(KEY_ACCENT, 0);
    }

    static void setAccent(Context context, int accent) {
        prefs(context).edit().putInt(KEY_ACCENT, accent).apply();
    }

    /** One of the {@code AppCompatDelegate.MODE_NIGHT_*} values. */
    static int getNightMode(Context context) {
        return prefs(context).getInt(KEY_NIGHT_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
    }

    static void setNightMode(Context context, int mode) {
        prefs(context).edit().putInt(KEY_NIGHT_MODE, mode).apply();
    }

    static boolean isAutoUpdateCheckEnabled(Context context) {
        return prefs(context).getBoolean(KEY_AUTO_UPDATE, true);
    }

    static void setAutoUpdateCheckEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_AUTO_UPDATE, enabled).apply();
    }

    static long getLastUpdateCheckMs(Context context) {
        return prefs(context).getLong(KEY_LAST_UPDATE_CHECK, 0L);
    }

    static void setLastUpdateCheckMs(Context context, long timeMs) {
        prefs(context).edit().putLong(KEY_LAST_UPDATE_CHECK, timeMs).apply();
    }

    // ----------------------------------------------------------------------------------- backup

    static JSONObject exportSettings(Context context) throws JSONException {
        Map<String, ?> all = prefs(context).getAll();
        JSONObject settings = new JSONObject();
        for (String key : BACKUP_KEYS) {
            Object value = all.get(key);
            if (value instanceof Set) {
                settings.put(key, new JSONArray((Set<?>) value));
            } else if (value instanceof Long) {
                // Marked, because JSON does not tell a small long from an int.
                settings.put(key, value + "L");
            } else if (value != null) {
                settings.put(key, value);
            }
        }
        return settings;
    }

    /** Applies all known settings of a backup at once, or none when one of them is malformed. */
    static void importSettings(Context context, JSONObject settings) throws JSONException {
        SharedPreferences.Editor editor = prefs(context).edit();
        for (String key : BACKUP_KEYS) {
            Object value = settings.opt(key);
            if (value instanceof JSONArray) {
                Set<String> items = new HashSet<>();
                for (int i = 0; i < ((JSONArray) value).length(); i++) {
                    items.add(((JSONArray) value).getString(i));
                }
                editor.putStringSet(key, items);
            } else if (value instanceof String) {
                try {
                    editor.putLong(key, Long.parseLong(((String) value).replace("L", "")));
                } catch (NumberFormatException e) {
                    throw new JSONException("Malformed " + key);
                }
            } else if (value instanceof Boolean) {
                editor.putBoolean(key, (Boolean) value);
            } else if (value instanceof Integer) {
                editor.putInt(key, (Integer) value);
            }
        }
        editor.commit();
    }
}
