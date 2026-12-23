package com.ahcrazy.applock;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.biometric.BiometricPrompt;

import java.util.ArrayList;
import java.util.List;

/** Lets the owner choose a new PIN with the recovery code that was shown when the PIN was set. */
public class RecoveryActivity extends BaseActivity {

    private EditText input;
    private TextView message;
    private Button verify;
    private Button undoOwnerMode;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_recovery);

        input = findViewById(R.id.recoveryInput);
        message = findViewById(R.id.recoveryMessage);
        verify = findViewById(R.id.btnVerifyRecovery);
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

        verify.setOnClickListener(v -> checkCode(this::chooseNewPin));

        undoOwnerMode = findViewById(R.id.btnUndoOwnerMode);
        undoOwnerMode.setVisibility(hasCode && OwnerMode.isActive(this) ? View.VISIBLE : View.GONE);
        undoOwnerMode.setOnClickListener(v -> checkCode(this::undoOwnerMode));
    }

    private void checkCode(Runnable onCorrect) {
        setButtonsEnabled(false);
        CredentialVerifier.verifyRecoveryCode(this, input.getText().toString(), result -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            setButtonsEnabled(true);
            if (result.status == CredentialVerifier.Status.SUCCESS) {
                onCorrect.run();
            } else {
                message.setText(result.message(this));
            }
        });
    }

    private void setButtonsEnabled(boolean enabled) {
        verify.setEnabled(enabled);
        undoOwnerMode.setEnabled(enabled);
    }

    private void undoOwnerMode() {
        setButtonsEnabled(false);
        List<String> left = new ArrayList<>();
        CredentialVerifier.runInBackground(
                () -> left.addAll(OwnerMode.undoEverything(getApplicationContext())),
                () -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    setButtonsEnabled(true);
                    if (left.isEmpty()) {
                        undoOwnerMode.setVisibility(View.GONE);
                        message.setText(R.string.owner_undo_done);
                    } else {
                        message.setText(getString(R.string.owner_undo_partial,
                                TextUtils.join(", ", left)));
                    }
                });
    }

    private void chooseNewPin() {
        AdminSession.grant();
        startActivity(new Intent(this, PinSetupActivity.class));
        finish();
    }
}
