package com.ahcrazy.applock;

import android.content.Context;

import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

/** Confirms the phone's owner with the phone's own PIN, pattern, password or biometrics. */
final class PhoneLock {

    static final int AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_WEAK
            | BiometricManager.Authenticators.DEVICE_CREDENTIAL;

    private PhoneLock() {
    }

    static boolean isAvailable(Context context) {
        return BiometricManager.from(context).canAuthenticate(AUTHENTICATORS)
                == BiometricManager.BIOMETRIC_SUCCESS;
    }

    static void confirm(FragmentActivity activity, String title,
                        BiometricPrompt.AuthenticationCallback callback) {
        new BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
                .authenticate(new BiometricPrompt.PromptInfo.Builder()
                        .setTitle(title)
                        .setSubtitle(activity.getString(R.string.phone_lock_reason))
                        .setAllowedAuthenticators(AUTHENTICATORS)
                        .build());
    }
}
