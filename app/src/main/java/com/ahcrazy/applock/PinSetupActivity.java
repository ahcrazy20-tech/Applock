package com.ahcrazy.applock;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.widget.Toolbar;
import androidx.biometric.BiometricPrompt;

/**
 * Creates or replaces the AppLock PIN or pattern and shows a new recovery code.
 *
 * <p>Changing a PIN needs an {@link AdminSession}. Creating the first one does not, but when apps
 * are already locked (fingerprint-only users of older versions) the phone's own lock is asked for,
 * so somebody holding an open phone cannot choose the PIN.
 */
public class PinSetupActivity extends SecureActivity {

    private static final String STATE_OWNER_CONFIRMED = "owner_confirmed";
    private static final String STATE_CODE = "recovery_code";
    private static final String STATE_PATTERN = "pattern";

    private boolean ownerConfirmed;
    private boolean pattern;
    private String firstPattern;
    private String recoveryCode;

    private View pinStep;
    private View codeStep;
    private EditText pinInput;
    private EditText confirmInput;
    private PatternView patternView;
    private TextView hintText;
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

        hintText = findViewById(R.id.pinSetupHint);
        patternView = findViewById(R.id.newPattern);
        patternView.setListener(this::onPatternDrawn);
        findViewById(R.id.btnSwitchType).setOnClickListener(v -> showType(!pattern));
        showType(savedInstanceState != null ? savedInstanceState.getBoolean(STATE_PATTERN)
                : AppLockSettings.isPattern(this));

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
        outState.putBoolean(STATE_PATTERN, pattern);
    }

    private boolean needsPhoneLock() {
        return !AdminSession.isActive()
                && !AppLockSettings.getLockedApps(this).isEmpty()
                && PhoneLock.isAvailable(this);
    }

    private void confirmOwner() {
        setInputEnabled(false);
        PhoneLock.confirm(this, getString(R.string.pin_setup_title), new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                ownerConfirmed = true;
                setInputEnabled(true);
            }

            @Override
            public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                finish();
            }
        });
    }

    /** Switches between typing a PIN and drawing a pattern. */
    private void showType(boolean usePattern) {
        pattern = usePattern;
        firstPattern = null;
        errorText.setText("");
        patternView.clear();
        int fields = usePattern ? View.GONE : View.VISIBLE;
        pinInput.setVisibility(fields);
        confirmInput.setVisibility(fields);
        btnSave.setVisibility(fields);
        patternView.setVisibility(usePattern ? View.VISIBLE : View.GONE);
        setTitleText(usePattern ? R.string.pattern_setup_title : R.string.pin_setup_title);
        hintText.setText(usePattern ? R.string.pattern_setup_hint : R.string.pin_setup_hint);
        ((Button) findViewById(R.id.btnSwitchType)).setText(usePattern ? R.string.use_pin : R.string.use_pattern);
    }

    private void setTitleText(int title) {
        ((Toolbar) findViewById(R.id.toolbar)).setTitle(title);
    }

    private void onPatternDrawn(String digits) {
        patternView.clear();
        errorText.setText("");
        if (firstPattern == null) {
            if (digits.length() < PinHasher.MIN_LENGTH) {
                errorText.setText(R.string.pattern_too_short);
            } else {
                firstPattern = digits;
                hintText.setText(R.string.pattern_repeat);
            }
        } else if (firstPattern.equals(digits)) {
            save(digits);
        } else {
            firstPattern = null;
            hintText.setText(R.string.pattern_setup_hint);
            errorText.setText(R.string.pattern_mismatch);
        }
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
        save(pin);
    }

    private void save(String secret) {
        boolean isPattern = pattern;
        errorText.setText("");
        setInputEnabled(false);
        String code = RecoveryCode.generate();
        boolean[] saved = new boolean[1];
        CredentialVerifier.runInBackground(
                () -> saved[0] = AppLockSettings.setCredential(getApplicationContext(), secret, isPattern)
                        && AppLockSettings.setRecoveryCode(getApplicationContext(), code),
                () -> {
                    if (isDestroyed()) {
                        return;
                    }
                    setInputEnabled(true);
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

    private void setInputEnabled(boolean enabled) {
        btnSave.setEnabled(enabled);
        patternView.setEnabled(enabled);
        findViewById(R.id.btnSwitchType).setEnabled(enabled);
    }

    private void showRecoveryCode() {
        setTitleText(R.string.recovery_code_title);
        pinStep.setVisibility(View.GONE);
        codeStep.setVisibility(View.VISIBLE);
        ((TextView) findViewById(R.id.recoveryCodeText)).setText(recoveryCode);
    }
}
