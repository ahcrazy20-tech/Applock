package com.ahcrazy.applock;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

/** Reads the preference files written by v1 and v2 so an update keeps the PIN and locked apps. */
@SuppressWarnings("deprecation")
final class LegacyStore {

    static final String PLAIN_NAME = "AppLockPrefs";
    static final String ENCRYPTED_NAME = "applock_secure_prefs";
    static final String KEY_PIN_HASH = "settings_pin_hash";
    static final String KEY_PIN_SALT = "settings_pin_salt";

    private LegacyStore() {
    }

    static SharedPreferences openEncrypted(Context app) throws Exception {
        MasterKey masterKey = new MasterKey.Builder(app)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build();
        return EncryptedSharedPreferences.create(app, ENCRYPTED_NAME, masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
    }

    static void delete(Context app) {
        app.deleteSharedPreferences(PLAIN_NAME);
        app.deleteSharedPreferences(ENCRYPTED_NAME);
        app.deleteSharedPreferences("applock_secure_cooldown_prefs");
        app.deleteSharedPreferences("applock_security_prefs");
    }
}
