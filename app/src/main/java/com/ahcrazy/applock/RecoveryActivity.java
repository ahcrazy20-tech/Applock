package com.ahcrazy.applock;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricPrompt;

/** Lets the owner choose a new PIN with the recovery code that was shown when the PIN was set. */
public class RecoveryActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_recovery);

        EditText input = findViewById(R.id.recoveryInput);
        TextView message = findViewById(R.id.recoveryMessage);
        Button verify = findViewById(R.id.btnVerifyRecovery);
        Button phoneLock = findViewById(R.id.btnUsePhoneLock);

        boolean hasCode = AppLockSettings.hasRecoveryCode(this);
        input.setVisibility(hasCode ? View.VISIBLE : View.GONE);
        verify.setVisibility(hasCode ? View.VISIBLE : View.GONE);

        // Only when the stored PIN itself is damaged: otherwise knowing the phone's PIN would be
        // enough to get past AppLock.
        boolean damaged = AppLockSettings.getCredentialState(this)
                == AppLockSettings.CredentialState.UNREADABLE;
        boolean canUsePhoneLock = damaged && PhoneLock.isAvailable(this);
        phoneLock.setVisibility(canUsePhoneLock ? View.VISIBLE : View.GONE);
        phoneLock.setOnClickListener(v -> PhoneLock.confirm(this, getString(R.string.recovery_title),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(
                            @NonNull BiometricPrompt.AuthenticationResult result) {
                        chooseNewPin();
                    }
                }));
        if (damaged) {
            message.setText(R.string.credential_unreadable);
        } else if (!hasCode) {
            message.setText(R.string.recovery_no_code);
        }

        verify.setOnClickListener(v -> {
            verify.setEnabled(false);
            CredentialVerifier.verifyRecoveryCode(this, input.getText().toString(), result -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                verify.setEnabled(true);
                if (result.status == CredentialVerifier.Status.SUCCESS) {
                    chooseNewPin();
                } else {
                    message.setText(result.message(this));
                }
            });
        });
    }

    private void chooseNewPin() {
        AdminSession.grant();
        startActivity(new Intent(this, PinSetupActivity.class));
        finish();
    }
}
