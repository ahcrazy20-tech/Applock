package com.ahcrazy.applock;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.biometric.BiometricPrompt;

/**
 * Creates or replaces the AppLock PIN and shows a new recovery code.
 *
 * <p>Changing a PIN needs an {@link AdminSession}. Creating the first one does not, but when apps
 * are already locked (fingerprint-only users of older versions) the phone's own lock is asked for,
 * so somebody holding an open phone cannot choose the PIN.
 */
public class PinSetupActivity extends SecureActivity {

    private static final String STATE_OWNER_CONFIRMED = "owner_confirmed";
    private static final String STATE_CODE = "recovery_code";

    private boolean ownerConfirmed;
    private String recoveryCode;

    private View pinStep;
    private View codeStep;
    private EditText pinInput;
    private EditText confirmInput;
    private TextView errorText;
    private Button btnSave;

    @Override
    protected boolean isAccessAllowed() {
        return AdminSession.isActive() || !AppLockSettings.hasPin(this) || recoveryCode != null;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            ownerConfirmed = savedInstanceState.getBoolean(STATE_OWNER_CONFIRMED);
            recoveryCode = savedInstanceState.getString(STATE_CODE);
        }
        super.onCreate(savedInstanceState);
        if (isFinishing()) {
            return;
        }
        setContentView(R.layout.activity_pin_setup);
        pinStep = findViewById(R.id.pinStep);
        codeStep = findViewById(R.id.codeStep);
        pinInput = findViewById(R.id.newPinInput);
        confirmInput = findViewById(R.id.confirmPinInput);
        errorText = findViewById(R.id.pinSetupError);
        btnSave = findViewById(R.id.btnSavePin);
        Button btnDone = findViewById(R.id.btnRecoveryDone);
        CheckBox savedCheck = findViewById(R.id.recoverySavedCheck);

        btnSave.setOnClickListener(v -> onSaveClicked());
        savedCheck.setOnCheckedChangeListener((button, checked) -> btnDone.setEnabled(checked));
        btnDone.setOnClickListener(v -> finish());

        // The code is shown only once, so Back must not skip it.
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (recoveryCode == null) {
                    finish();
                }
            }
        });

        if (recoveryCode != null) {
            showRecoveryCode();
        } else if (!ownerConfirmed && needsPhoneLock()) {
            confirmOwner();
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_OWNER_CONFIRMED, ownerConfirmed);
        outState.putString(STATE_CODE, recoveryCode);
    }

    private boolean needsPhoneLock() {
        return !AdminSession.isActive()
                && !AppLockSettings.getLockedApps(this).isEmpty()
                && PhoneLock.isAvailable(this);
    }

    private void confirmOwner() {
        btnSave.setEnabled(false);
        PhoneLock.confirm(this, getString(R.string.pin_setup_title), new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                ownerConfirmed = true;
                btnSave.setEnabled(true);
            }

            @Override
            public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                finish();
            }
        });
    }

    private void onSaveClicked() {
        String pin = pinInput.getText().toString();
        if (!PinHasher.isValidPin(pin)) {
            errorText.setText(R.string.settings_pin_invalid);
            return;
        }
        if (PinHasher.isWeakPin(pin)) {
            errorText.setText(R.string.pin_too_simple);
            return;
        }
        if (!pin.equals(confirmInput.getText().toString())) {
            errorText.setText(R.string.pin_mismatch);
            return;
        }
        errorText.setText("");
        btnSave.setEnabled(false);
        String code = RecoveryCode.generate();
        boolean[] saved = new boolean[1];
        CredentialVerifier.runInBackground(
                () -> saved[0] = AppLockSettings.setPin(getApplicationContext(), pin)
                        && AppLockSettings.setRecoveryCode(getApplicationContext(), code),
                () -> {
                    if (isDestroyed()) {
                        return;
                    }
                    btnSave.setEnabled(true);
                    if (!saved[0]) {
                        errorText.setText(R.string.pin_save_failed);
                        return;
                    }
                    CooldownManager.reset(this);
                    recoveryCode = code;
                    pinInput.setText("");
                    confirmInput.setText("");
                    showRecoveryCode();
                });
    }

    private void showRecoveryCode() {
        pinStep.setVisibility(View.GONE);
        codeStep.setVisibility(View.VISIBLE);
        ((TextView) findViewById(R.id.recoveryCodeText)).setText(recoveryCode);
    }
}
