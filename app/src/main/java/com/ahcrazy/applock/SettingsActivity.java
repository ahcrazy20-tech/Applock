package com.ahcrazy.applock;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/**
 * In-app settings screen, protected by its own PIN: while a PIN is set the switches stay disabled
 * until the correct PIN is typed, so nobody can silently turn the protection off.
 */
public class SettingsActivity extends AppCompatActivity {

    private EditText pinInput;
    private Button btnVerify;
    private Button btnRemovePin;
    private CheckBox biometricCheck;
    private CheckBox protectionCheck;
    private CheckBox deviceAdminCheck;
    private TextView statusText;

    private boolean unlocked = false;
    private boolean loading = false;
    private boolean suppressListener = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        pinInput = findViewById(R.id.pinInput);
        btnVerify = findViewById(R.id.btnVerifyPin);
        btnRemovePin = findViewById(R.id.btnRemovePin);
        biometricCheck = findViewById(R.id.biometricCheck);
        protectionCheck = findViewById(R.id.protectionCheck);
        deviceAdminCheck = findViewById(R.id.deviceAdminCheck);
        statusText = findViewById(R.id.settingsStatus);

        unlocked = !AppLockSettings.hasPin(this);

        loading = true;
        biometricCheck.setChecked(AppLockSettings.isBiometricEnabled(this));
        protectionCheck.setChecked(AppLockSettings.isProtectionEnabled(this));
        deviceAdminCheck.setChecked(AppLockSettings.isDeviceAdminEnabled(this));
        loading = false;

        btnVerify.setOnClickListener(v -> onVerifyClicked());
        btnRemovePin.setOnClickListener(v -> onRemovePinClicked());

        biometricCheck.setOnCheckedChangeListener((button, checked) -> {
            if (loading || suppressListener) {
                return;
            }
            if (!unlocked) {
                revert(button, checked);
                return;
            }
            AppLockSettings.setBiometricEnabled(this, checked);
        });

        protectionCheck.setOnCheckedChangeListener((button, checked) -> {
            if (loading || suppressListener) {
                return;
            }
            if (!unlocked) {
                revert(button, checked);
                return;
            }
            AppLockSettings.setProtectionEnabled(this, checked);
            if (!checked) {
                stopService(new Intent(this, AppLockService.class));
                Toast.makeText(this, R.string.settings_protection_off, Toast.LENGTH_SHORT).show();
            }
        });

        deviceAdminCheck.setOnCheckedChangeListener((button, checked) -> {
            if (loading || suppressListener) {
                return;
            }
            if (!unlocked) {
                revert(button, checked);
                return;
            }
            if (checked) {
                startActivity(new Intent(this, AppLockAdminActivity.class));
            } else {
                AppLockSettings.setDeviceAdminEnabled(this, false);
                stopService(new Intent(this, AppLockService.class));
            }
        });

        updateUi();
    }

    /** Puts a switch back without re-entering the listener (which would loop forever). */
    private void revert(android.widget.CompoundButton button, boolean checked) {
        suppressListener = true;
        button.setChecked(!checked);
        suppressListener = false;
        Toast.makeText(this, R.string.settings_verify_first, Toast.LENGTH_SHORT).show();
    }

    private void onVerifyClicked() {
        String pin = pinInput.getText().toString().trim();
        if (!unlocked) {
            if (AppLockSettings.verifyPin(this, pin)) {
                unlocked = true;
                pinInput.setText("");
                Toast.makeText(this, R.string.settings_pin_ok, Toast.LENGTH_SHORT).show();
                updateUi();
            } else {
                Toast.makeText(this, R.string.settings_pin_wrong, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (!PinHasher.isValidPin(pin)) {
            Toast.makeText(this, R.string.settings_pin_invalid, Toast.LENGTH_LONG).show();
            return;
        }
        AppLockSettings.setPin(this, pin);
        pinInput.setText("");
        Toast.makeText(this, R.string.settings_pin_saved, Toast.LENGTH_SHORT).show();
        updateUi();
    }

    private void onRemovePinClicked() {
        if (!unlocked) {
            Toast.makeText(this, R.string.settings_verify_first, Toast.LENGTH_SHORT).show();
            return;
        }
        AppLockSettings.clearPin(this);
        Toast.makeText(this, R.string.settings_pin_removed, Toast.LENGTH_SHORT).show();
        updateUi();
    }

    private void updateUi() {
        boolean hasPin = AppLockSettings.hasPin(this);
        biometricCheck.setEnabled(unlocked);
        protectionCheck.setEnabled(unlocked);
        deviceAdminCheck.setEnabled(unlocked);
        btnRemovePin.setEnabled(unlocked && hasPin);
        btnVerify.setText(unlocked ? R.string.settings_save_pin : R.string.settings_verify_pin);
        if (!unlocked) {
            statusText.setText(R.string.settings_locked_hint);
        } else if (hasPin) {
            statusText.setText(R.string.settings_unlocked_hint);
        } else {
            statusText.setText(R.string.settings_no_pin_hint);
        }
    }
}
