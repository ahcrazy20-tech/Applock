package com.ahcrazy.applock;

import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;
import android.util.Log;

import androidx.biometric.BiometricPrompt;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/**
 * A Keystore key that only a fingerprint can use and that Android destroys when a new fingerprint
 * is added. Somebody who knows the phone's PIN therefore cannot add their own finger to open apps:
 * the AppLock PIN is needed once after every change.
 */
final class BiometricKey {

    enum State {
        READY,
        /** Fingerprints changed since the PIN was last entered. */
        INVALIDATED,
        /** This phone cannot bind a key to fingerprints; the plain prompt is used. */
        UNSUPPORTED
    }

    private static final String TAG = "BiometricKey";
    private static final String PROVIDER = "AndroidKeyStore";
    private static final String ALIAS = "applock_biometric_key";
    private static final String TRANSFORMATION = "AES/CBC/PKCS7Padding";

    final State state;
    final BiometricPrompt.CryptoObject crypto;

    private BiometricKey(State state, BiometricPrompt.CryptoObject crypto) {
        this.state = state;
        this.crypto = crypto;
    }

    static BiometricKey open() {
        try {
            KeyStore keyStore = KeyStore.getInstance(PROVIDER);
            keyStore.load(null);
            SecretKey key = (SecretKey) keyStore.getKey(ALIAS, null);
            if (key == null) {
                key = create();
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            return new BiometricKey(State.READY, new BiometricPrompt.CryptoObject(cipher));
        } catch (KeyPermanentlyInvalidatedException e) {
            return new BiometricKey(State.INVALIDATED, null);
        } catch (Exception e) {
            Log.w(TAG, "Fingerprint-bound key unavailable", e);
            return new BiometricKey(State.UNSUPPORTED, null);
        }
    }

    /** The PIN was entered, so the fingerprints enrolled now are trusted. */
    static void trustCurrentFingerprints() {
        if (open().state == State.INVALIDATED) {
            try {
                KeyStore keyStore = KeyStore.getInstance(PROVIDER);
                keyStore.load(null);
                keyStore.deleteEntry(ALIAS);
            } catch (Exception e) {
                Log.w(TAG, "Could not renew the fingerprint-bound key", e);
            }
        }
    }

    private static SecretKey create() throws Exception {
        KeyGenParameterSpec.Builder spec = new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_CBC)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_PKCS7)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG);
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        generator.init(spec.build());
        return generator.generateKey();
    }
}
