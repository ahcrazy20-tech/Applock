package com.ahcrazy.applock;

import android.content.Intent;
import android.os.Bundle;
import android.widget.CheckBox;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

/** AppLock settings. Reached through {@link PinGate} and closed again when it leaves the screen. */
public class SettingsActivity extends SecureActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (isFinishing()) {
            return;
        }
        setContentView(R.layout.activity_settings);

        findViewById(R.id.btnChangePin).setOnClickListener(v ->
                startActivity(new Intent(this, PinSetupActivity.class)));
        findViewById(R.id.btnNewRecoveryCode).setOnClickListener(v -> replaceRecoveryCode());

        CheckBox biometric = findViewById(R.id.biometricCheck);
        biometric.setChecked(AppLockSettings.isBiometricEnabled(this));
        biometric.setOnCheckedChangeListener((button, checked) ->
                AppLockSettings.setBiometricEnabled(this, checked));

        CheckBox protection = findViewById(R.id.protectionCheck);
        protection.setChecked(AppLockSettings.isProtectionEnabled(this));
        protection.setOnCheckedChangeListener((button, checked) -> {
            boolean applied = ProtectionController.setEnabled(this, checked);
            int message = !checked ? R.string.settings_protection_off
                    : applied ? R.string.settings_protection_on : R.string.service_start_failed;
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        });
    }

    private void replaceRecoveryCode() {
        String code = RecoveryCode.generate();
        boolean[] saved = new boolean[1];
        CredentialVerifier.runInBackground(
                () -> saved[0] = AppLockSettings.setRecoveryCode(getApplicationContext(), code),
                () -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    if (!saved[0]) {
                        Toast.makeText(this, R.string.pin_save_failed, Toast.LENGTH_LONG).show();
                        return;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.recovery_code_title)
                            .setMessage(getString(R.string.recovery_code_message, code))
                            .setCancelable(false)
                            .setPositiveButton(R.string.recovery_code_saved, null)
                            .show();
                });
    }
}
