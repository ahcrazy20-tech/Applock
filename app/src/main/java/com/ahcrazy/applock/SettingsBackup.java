package com.ahcrazy.applock;

import android.content.Context;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Password-protected copy of the locked apps and settings. The PIN and the recovery code are never
 * part of it.
 */
final class SettingsBackup {

    static final int MIN_PASSWORD_LENGTH = 6;
    private static final int VERSION = 1;
    private static final int ITERATIONS = 300_000;
    private static final int TAG_BITS = 128;

    private SettingsBackup() {
    }

    static byte[] create(Context context, String password) throws GeneralSecurityException, JSONException {
        byte[] salt = random(16);
        byte[] iv = random(12);
        byte[] data = cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(
                AppLockSettings.exportSettings(context).toString().getBytes(StandardCharsets.UTF_8));
        return new JSONObject()
                .put("applock_backup", VERSION)
                .put("salt", encode(salt))
                .put("iv", encode(iv))
                .put("data", encode(data))
                .toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * @throws GeneralSecurityException when the password is wrong or the file was changed
     * @throws JSONException            when the file is not an AppLock backup
     */
    static void restore(Context context, byte[] file, String password)
            throws GeneralSecurityException, JSONException {
        JSONObject backup = new JSONObject(new String(file, StandardCharsets.UTF_8));
        if (backup.getInt("applock_backup") != VERSION) {
            throw new JSONException("Unknown backup version");
        }
        byte[] data;
        try {
            data = cipher(Cipher.DECRYPT_MODE, password, decode(backup.getString("salt")),
                    decode(backup.getString("iv"))).doFinal(decode(backup.getString("data")));
        } catch (IllegalArgumentException e) {
            throw new JSONException("Damaged backup");
        }
        AppLockSettings.importSettings(context, new JSONObject(new String(data, StandardCharsets.UTF_8)));
    }

    private static Cipher cipher(int mode, String password, byte[] salt, byte[] iv)
            throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256);
        byte[] key = SecretKeyFactory.getInstance(PinHasher.PBKDF2_ALGORITHM).generateSecret(spec).getEncoded();
        spec.clearPassword();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
        return cipher;
    }

    private static byte[] random(int length) {
        byte[] bytes = new byte[length];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    private static String encode(byte[] bytes) {
        return Base64.encodeToString(bytes, Base64.NO_WRAP);
    }

    private static byte[] decode(String text) {
        return Base64.decode(text, Base64.NO_WRAP);
    }
}
