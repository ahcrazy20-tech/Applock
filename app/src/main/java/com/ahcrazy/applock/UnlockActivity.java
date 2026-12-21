package com.ahcrazy.applock;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import java.util.concurrent.Executor;

public class UnlockActivity extends AppCompatActivity {

    private static final int REQUEST_DEVICE_CREDENTIAL = 42;

    private boolean authenticated = false;
    private String lockedPackage = null;
    // True while the system PIN / pattern / password screen is on top, so onStop() does not
    // relaunch this activity over it.
    private boolean deviceCredentialInProgress = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Prevent screenshots, screen recording, and recent app thumbnails from exposing the lock screen or data.
        getWindow().setFlags(
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
                android.view.WindowManager.LayoutParams.FLAG_SECURE
        );
        setContentView(R.layout.activity_unlock);

        if (getIntent() != null) {
            lockedPackage = getIntent().getStringExtra("locked_package");
        }

        Button btnUnlock = findViewById(R.id.btnUnlock);
        btnUnlock.setOnClickListener(v -> checkCooldownAndShowBiometric());

        long cooldownUntil = CooldownManager.getCooldownUntil(this);
        long now = System.currentTimeMillis();
        if (CooldownManager.isUnderCooldown(now, cooldownUntil)) {
            long remainingSec = CooldownManager.getRemainingSeconds(now, cooldownUntil);
            Toast.makeText(this, "Too many failed attempts. Try again in " + remainingSec + "s", Toast.LENGTH_LONG).show();
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            homeIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(homeIntent);
            } catch (Exception ignored) {
            }
            finish();
            return;
        }

        if (AppLockSettings.isBiometricEnabled(this)) {
            checkCooldownAndShowBiometric();
        } else {
            // Fingerprint unlock switched off in the settings screen: go straight to the device
            // PIN / pattern / password.
            showDeviceCredentialFallback();
        }
    }

    private void checkCooldownAndShowBiometric() {
        long cooldownUntil = CooldownManager.getCooldownUntil(this);
        long now = System.currentTimeMillis();
        if (CooldownManager.isUnderCooldown(now, cooldownUntil)) {
            long remainingSec = CooldownManager.getRemainingSeconds(now, cooldownUntil);
            Toast.makeText(this, "Too many failed attempts. Try again in " + remainingSec + "s", Toast.LENGTH_LONG).show();
            return;
        }
        showBiometricPrompt();
    }

    @Override
    public void onBackPressed() {
        // The back button must not dismiss the lock screen, otherwise the locked app stays reachable.
        showBiometricPrompt();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!authenticated && !isFinishing() && !deviceCredentialInProgress) {
            // The user pressed home / recents to slip past the lock screen: bring it back.
            Intent intent = new Intent(this, UnlockActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
        }
    }

    /**
     * Brings the app the user was trying to open back to the foreground.
     *
     * getLaunchIntentForPackage() returns null for packages that have no launcher entry, and in
     * that case the lock screen used to just finish() and drop the user back on AppLock's own main
     * screen. We now resolve the package's launcher activity ourselves as a fallback.
     */
    private void launchTargetApp() {
        if (lockedPackage == null || lockedPackage.isEmpty()) {
            return;
        }
        PackageManager pm = getPackageManager();
        Intent launchIntent = pm.getLaunchIntentForPackage(lockedPackage);
        if (launchIntent == null) {
            Intent resolveIntent = new Intent(Intent.ACTION_MAIN);
            resolveIntent.addCategory(Intent.CATEGORY_LAUNCHER);
            resolveIntent.setPackage(lockedPackage);
            java.util.List<android.content.pm.ResolveInfo> activities =
                    pm.queryIntentActivities(resolveIntent, 0);
            if (activities != null && !activities.isEmpty()) {
                launchIntent = new Intent(Intent.ACTION_MAIN);
                launchIntent.addCategory(Intent.CATEGORY_LAUNCHER);
                launchIntent.setClassName(lockedPackage, activities.get(0).activityInfo.name);
            }
        }
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try {
                startActivity(launchIntent);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    /**
     * Error codes after which the biometric prompt cannot be used any more and the user needs the
     * device credential (PIN / pattern / password) instead.
     */
    private boolean isFallbackError(int errorCode) {
        return errorCode == BiometricPrompt.ERROR_NO_BIOMETRICS
                || errorCode == BiometricPrompt.ERROR_HW_NOT_PRESENT
                || errorCode == BiometricPrompt.ERROR_HW_UNAVAILABLE
                || errorCode == BiometricPrompt.ERROR_LOCKOUT
                || errorCode == BiometricPrompt.ERROR_LOCKOUT_PERMANENT
                || errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                || errorCode == BiometricPrompt.ERROR_UNABLE_TO_PROCESS;
    }

    /**
     * Shows the system PIN / pattern / password screen. If the device has no screen lock set up
     * either, the lock screen is dismissed instead of trapping the user in front of a locked app.
     */
    private void showDeviceCredentialFallback() {
        KeyguardManager keyguardManager = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        Intent confirmIntent = keyguardManager == null
                ? null
                : keyguardManager.createConfirmDeviceCredentialIntent(
                        "AppLock Authentication", "Confirm your PIN, pattern or password");
        if (confirmIntent == null) {
            Toast.makeText(getApplicationContext(),
                    "No fingerprint or screen lock set up on this device", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        deviceCredentialInProgress = true;
        startActivityForResult(confirmIntent, REQUEST_DEVICE_CREDENTIAL);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_DEVICE_CREDENTIAL) {
            return;
        }
        deviceCredentialInProgress = false;
        if (resultCode == RESULT_OK) {
            authenticated = true;
            launchTargetApp();
            finish();
        } else {
            // Wrong PIN or cancelled: ask again instead of leaving the locked app reachable.
            showBiometricPrompt();
        }
    }

    private void showBiometricPrompt() {
        Executor executor = ContextCompat.getMainExecutor(this);
        BiometricPrompt biometricPrompt = new BiometricPrompt(UnlockActivity.this,
                executor, new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                super.onAuthenticationError(errorCode, errString);
                // Biometrics can be unavailable (no sensor, nothing enrolled, temporary lockout) or
                // the user can tap "Use PIN". In all those cases fall back to the device credential
                // so the user is never stuck in front of a lock screen they cannot dismiss.
                if (isFallbackError(errorCode)) {
                    showDeviceCredentialFallback();
                } else {
                    Toast.makeText(getApplicationContext(),
                            "Authentication error: " + errString, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                super.onAuthenticationSucceeded(result);
                authenticated = true;
                CooldownManager.reset(UnlockActivity.this);
                Toast.makeText(getApplicationContext(),
                        "Authenticated successfully!", Toast.LENGTH_SHORT).show();

                // Bring the locked/target app back to the foreground cleanly instead of returning to AppLock main
                launchTargetApp();
                finish();
            }

            @Override
            public void onAuthenticationFailed() {
                super.onAuthenticationFailed();
                int failures = CooldownManager.recordFailure(UnlockActivity.this, System.currentTimeMillis());
                long cooldownUntil = CooldownManager.getCooldownUntil(UnlockActivity.this);
                if (CooldownManager.isUnderCooldown(System.currentTimeMillis(), cooldownUntil)) {
                    long remainingSec = CooldownManager.getRemainingSeconds(System.currentTimeMillis(), cooldownUntil);
                    Toast.makeText(getApplicationContext(), "Too many failed attempts. Cooldown for " + remainingSec + "s", Toast.LENGTH_LONG).show();
                    finish();
                } else {
                    Toast.makeText(getApplicationContext(), "Authentication failed (" + failures + "/" + CooldownManager.MAX_FAILED_ATTEMPTS + ")",
                            Toast.LENGTH_SHORT).show();
                }
            }
        });

        BiometricPrompt.PromptInfo promptInfo = new BiometricPrompt.PromptInfo.Builder()
                .setTitle("AppLock Authentication")
                .setSubtitle("Use your fingerprint or device credential to unlock")
                .setDeviceCredentialAllowed(true)
                .build();

        biometricPrompt.authenticate(promptInfo);
    }
}
