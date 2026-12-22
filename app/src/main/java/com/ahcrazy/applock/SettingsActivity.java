package com.ahcrazy.applock;

import android.app.admin.DevicePolicyManager;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

/** AppLock settings. Reached through {@link PinGate} and closed again when it leaves the screen. */
public class SettingsActivity extends SecureActivity {

    private static final long[] RELOCK_VALUES = {
            AppLockSettings.RELOCK_IMMEDIATE,
            AppLockSettings.RELOCK_30_SECONDS,
            AppLockSettings.RELOCK_1_MINUTE,
            AppLockSettings.RELOCK_5_MINUTES,
            AppLockSettings.RELOCK_UNTIL_SCREEN_OFF
    };
    private static final int[] RELOCK_LABELS = {
            R.string.relock_now, R.string.relock_30s, R.string.relock_1m, R.string.relock_5m,
            R.string.relock_screen_off
    };

    private interface Toggle {
        void set(boolean enabled);
    }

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
        findViewById(R.id.relockRow).setOnClickListener(v -> chooseRelock());
        showRelock();

        bind(R.id.biometricSwitch, AppLockSettings.isBiometricEnabled(this),
                on -> AppLockSettings.setBiometricEnabled(this, on));
        bind(R.id.shuffleSwitch, AppLockSettings.isShuffledKeypadEnabled(this),
                on -> AppLockSettings.setShuffledKeypadEnabled(this, on));
        bind(R.id.antiTamperSwitch, AppLockSettings.isAntiTamperEnabled(this),
                on -> AppLockSettings.setAntiTamperEnabled(this, on));
        bind(R.id.engineSwitch, AppLockSettings.isAccessibilityEngineEnabled(this),
                on -> AppLockSettings.setAccessibilityEngineEnabled(this, on));
        bind(R.id.adminSwitch, AppLockDeviceAdminReceiver.isAdminActive(this), this::setAdmin);
    }

    private void bind(int id, boolean checked, Toggle toggle) {
        MaterialSwitch view = findViewById(id);
        view.setSaveEnabled(false);
        view.setChecked(checked);
        view.setOnCheckedChangeListener((button, on) -> toggle.set(on));
    }

    private void setAdmin(boolean enabled) {
        if (enabled) {
            // Leaves this screen, which then closes; the switch shows the real state next time.
            SystemScreens.openNow(this, AppLockDeviceAdminReceiver.enableIntent(this));
            return;
        }
        DevicePolicyManager policy = getSystemService(DevicePolicyManager.class);
        if (policy != null) {
            policy.removeActiveAdmin(AppLockDeviceAdminReceiver.getComponentName(this));
        }
    }

    static int relockLabel(long timeoutMs) {
        for (int i = 0; i < RELOCK_VALUES.length; i++) {
            if (RELOCK_VALUES[i] == timeoutMs) {
                return RELOCK_LABELS[i];
            }
        }
        return RELOCK_LABELS[0];
    }

    private void showRelock() {
        ((TextView) findViewById(R.id.relockValue)).setText(relockLabel(AppLockSettings.getRelockTimeoutMs(this)));
    }

    private void chooseRelock() {
        CharSequence[] labels = new CharSequence[RELOCK_LABELS.length];
        int selected = 0;
        for (int i = 0; i < labels.length; i++) {
            labels[i] = getText(RELOCK_LABELS[i]);
            if (RELOCK_VALUES[i] == AppLockSettings.getRelockTimeoutMs(this)) {
                selected = i;
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_relock)
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    AppLockSettings.setRelockTimeoutMs(this, RELOCK_VALUES[which]);
                    showRelock();
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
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
                    new MaterialAlertDialogBuilder(this)
                            .setTitle(R.string.recovery_code_title)
                            .setMessage(getString(R.string.recovery_code_message, code))
                            .setCancelable(false)
                            .setPositiveButton(R.string.recovery_code_saved, null)
                            .show();
                });
    }
}
