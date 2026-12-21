package com.ahcrazy.applock;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import java.util.concurrent.Executor;

public class UnlockActivity extends AppCompatActivity {

    private boolean authenticated = false;
    private String lockedPackage = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_unlock);

        if (getIntent() != null) {
            lockedPackage = getIntent().getStringExtra("locked_package");
        }

        Button btnUnlock = findViewById(R.id.btnUnlock);
        btnUnlock.setOnClickListener(v -> showBiometricPrompt());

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
        if (!authenticated && !isFinishing()) {
            // The user pressed home / recents to slip past the lock screen: bring it back.
            Intent intent = new Intent(this, UnlockActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
        }
    }

    private void showBiometricPrompt() {
        Executor executor = ContextCompat.getMainExecutor(this);
        BiometricPrompt biometricPrompt = new BiometricPrompt(UnlockActivity.this,
                executor, new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                super.onAuthenticationError(errorCode, errString);
                Toast.makeText(getApplicationContext(),
                        "Authentication error: " + errString, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                super.onAuthenticationSucceeded(result);
                authenticated = true;
                Toast.makeText(getApplicationContext(),
                        "Authenticated successfully!", Toast.LENGTH_SHORT).show();

                // Bring the locked/target app back to the foreground cleanly instead of returning to AppLock main
                if (lockedPackage != null && !lockedPackage.isEmpty()) {
                    PackageManager pm = getPackageManager();
                    Intent launchIntent = pm.getLaunchIntentForPackage(lockedPackage);
                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        startActivity(launchIntent);
                    }
                }
                finish();
            }

            @Override
            public void onAuthenticationFailed() {
                super.onAuthenticationFailed();
                Toast.makeText(getApplicationContext(), "Authentication failed",
                        Toast.LENGTH_SHORT).show();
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
