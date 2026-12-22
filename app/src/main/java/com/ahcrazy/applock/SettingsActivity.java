package com.ahcrazy.applock;

import android.Manifest;
import android.app.TimePickerDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.util.Calendar;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** AppLock settings. Reached through {@link PinGate} and closed again when it leaves the screen. */
public class SettingsActivity extends SecureActivity {

    private static final String TAG = "SettingsActivity";
    private static final int REQUEST_CAMERA = 1;
    private static final int MAX_BACKUP_BYTES = 1024 * 1024;

    private interface Toggle {
        void set(boolean enabled);
    }

    private final ActivityResultLauncher<String> createBackup = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/json"), this::writeBackup);
    private final ActivityResultLauncher<String[]> openBackup = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::readBackup);
    private String backupPassword;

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
        findViewById(R.id.scheduleRow).setOnClickListener(v -> chooseSchedule());
        findViewById(R.id.attemptsRow).setOnClickListener(v ->
                startActivity(new Intent(this, AttemptsActivity.class)));
        findViewById(R.id.nightRow).setOnClickListener(v ->
                choose(R.string.settings_night, Appearance.NIGHT_NAMES, nightIndex(), which -> {
                    AppLockSettings.setNightMode(this, Appearance.NIGHT_MODES[which]);
                    Appearance.applyNightMode(this);
                }));
        findViewById(R.id.accentRow).setOnClickListener(v ->
                choose(R.string.settings_accent, Appearance.ACCENT_NAMES, AppLockSettings.getAccent(this),
                        which -> {
                            AppLockSettings.setAccent(this, which);
                            recreate();
                        }));
        findViewById(R.id.backupRow).setOnClickListener(v ->
                askPassword(R.string.backup_title, R.string.backup_password_new, password -> {
                    backupPassword = password;
                    AdminSession.keepForPicker();
                    createBackup.launch("applock-backup.json");
                }));
        findViewById(R.id.restoreRow).setOnClickListener(v -> {
            AdminSession.keepForPicker();
            openBackup.launch(new String[]{"*/*"});
        });
        findViewById(R.id.reportRow).setOnClickListener(v -> copyReport());
        showRows();

        bind(R.id.biometricSwitch, AppLockSettings.isBiometricEnabled(this),
                on -> AppLockSettings.setBiometricEnabled(this, on));
        bind(R.id.shuffleSwitch, AppLockSettings.isShuffledKeypadEnabled(this),
                on -> AppLockSettings.setShuffledKeypadEnabled(this, on));
        bind(R.id.antiTamperSwitch, AppLockSettings.isAntiTamperEnabled(this),
                on -> AppLockSettings.setAntiTamperEnabled(this, on));
        bind(R.id.engineSwitch, AppLockSettings.isAccessibilityEngineEnabled(this),
                on -> AppLockSettings.setAccessibilityEngineEnabled(this, on));
        bind(R.id.adminSwitch, AppLockDeviceAdminReceiver.isAdminActive(this), this::setAdmin);
        bind(R.id.newAppSwitch, AppLockSettings.isNewAppPromptEnabled(this),
                on -> AppLockSettings.setNewAppPromptEnabled(this, on));
        bind(R.id.autoUpdateSwitch, AppLockSettings.isAutoUpdateCheckEnabled(this),
                on -> AppLockSettings.setAutoUpdateCheckEnabled(this, on));
        bind(R.id.hideInRecentsSwitch, AppLockSettings.isHideInRecentsEnabled(this),
                on -> AppLockSettings.setHideInRecentsEnabled(this, on));
        bind(R.id.hideNotificationsSwitch, AppLockSettings.isHideNotificationsEnabled(this)
                && NotificationHider.hasPermission(this), this::setHideNotifications);
        bind(R.id.photoSwitch, AppLockSettings.isIntruderPhotoEnabled(this)
                && IntruderCamera.hasPermission(this), this::setIntruderPhoto);
        int photo = IntruderCamera.isAvailable(this) ? View.VISIBLE : View.GONE;
        findViewById(R.id.photoSwitch).setVisibility(photo);
        findViewById(R.id.photoHint).setVisibility(photo);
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

    private void showRow(int id, int title, CharSequence value) {
        View row = findViewById(id);
        ((TextView) row.findViewById(R.id.settingTitle)).setText(title);
        ((TextView) row.findViewById(R.id.settingValue)).setText(value);
    }

    private void showRows() {
        LockSchedule schedule = AppLockSettings.getSchedule(this);
        showRow(R.id.relockRow, R.string.settings_relock,
                getText(RelockChoice.label(AppLockSettings.getRelockTimeoutMs(this))));
        showRow(R.id.scheduleRow, R.string.settings_schedule, schedule.enabled
                ? getString(R.string.schedule_hours, clock(schedule.startMinute), clock(schedule.endMinute))
                : getText(R.string.schedule_always));
        showRow(R.id.attemptsRow, R.string.attempts_title, getText(R.string.attempts_desc));
        showRow(R.id.backupRow, R.string.backup_title, getText(R.string.backup_desc));
        showRow(R.id.restoreRow, R.string.restore_title, getText(R.string.restore_desc));
        showRow(R.id.reportRow, R.string.report_title, getText(R.string.report_desc));
        showRow(R.id.nightRow, R.string.settings_night, getText(Appearance.NIGHT_NAMES[nightIndex()]));
        showRow(R.id.accentRow, R.string.settings_accent,
                getText(Appearance.ACCENT_NAMES[AppLockSettings.getAccent(this)]));
    }

    private String clock(int minuteOfDay) {
        Calendar time = Calendar.getInstance();
        time.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60);
        time.set(Calendar.MINUTE, minuteOfDay % 60);
        return DateFormat.getTimeFormat(this).format(time.getTime());
    }

    private int nightIndex() {
        int mode = AppLockSettings.getNightMode(this);
        for (int i = 0; i < Appearance.NIGHT_MODES.length; i++) {
            if (Appearance.NIGHT_MODES[i] == mode) {
                return i;
            }
        }
        return 0;
    }

    private void choose(int title, int[] names, int selected, IntConsumer listener) {
        CharSequence[] labels = new CharSequence[names.length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = getText(names[i]);
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    dialog.dismiss();
                    listener.accept(which);
                    showRows();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseRelock() {
        RelockChoice.show(this, getText(R.string.settings_relock), false,
                AppLockSettings.getRelockTimeoutMs(this), timeoutMs -> {
                    if (timeoutMs != null) {
                        AppLockSettings.setRelockTimeoutMs(this, timeoutMs);
                        showRows();
                    }
                });
    }

    private void chooseSchedule() {
        LockSchedule old = AppLockSettings.getSchedule(this);
        choose(R.string.settings_schedule, new int[]{R.string.schedule_always, R.string.schedule_custom},
                old.enabled ? 1 : 0, which -> {
                    if (which == 0) {
                        AppLockSettings.setSchedule(this,
                                new LockSchedule(false, old.startMinute, old.endMinute));
                        return;
                    }
                    pickTime(R.string.schedule_from, old.startMinute, start ->
                            pickTime(R.string.schedule_until, old.endMinute, end -> {
                                AppLockSettings.setSchedule(this, new LockSchedule(true, start, end));
                                showRows();
                            }));
                });
    }

    private void pickTime(int title, int minuteOfDay, IntConsumer listener) {
        TimePickerDialog dialog = new TimePickerDialog(this,
                (view, hour, minute) -> listener.accept(hour * 60 + minute),
                minuteOfDay / 60, minuteOfDay % 60, DateFormat.is24HourFormat(this));
        dialog.setTitle(title);
        dialog.show();
    }

    private void setHideNotifications(boolean enabled) {
        AppLockSettings.setHideNotificationsEnabled(this, enabled);
        if (enabled && !NotificationHider.hasPermission(this)) {
            SystemScreens.openNow(this, new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        }
    }

    private void setIntruderPhoto(boolean enabled) {
        AppLockSettings.setIntruderPhotoEnabled(this, enabled);
        if (enabled && !IntruderCamera.hasPermission(this)) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA);
        }
    }

    private void askPassword(int title, int message, Consumer<String> listener) {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint(R.string.backup_password);
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(message)
                .setView(PinGate.padded(input))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.settings_verify_pin, (dialog, which) -> {
                    String password = input.getText().toString();
                    if (password.length() < SettingsBackup.MIN_PASSWORD_LENGTH) {
                        toast(R.string.backup_password_short);
                    } else {
                        listener.accept(password);
                    }
                })
                .show();
    }

    private void toast(int message) {
        Toast.makeText(getApplicationContext(), message, Toast.LENGTH_LONG).show();
    }

    private void writeBackup(@Nullable Uri target) {
        String password = backupPassword;
        backupPassword = null;
        if (target == null) {
            return;
        }
        if (password == null) {
            toast(R.string.backup_failed); // Android restarted AppLock while the picker was open.
            return;
        }
        Context app = getApplicationContext();
        int[] message = {R.string.backup_failed};
        CredentialVerifier.runInBackground(() -> {
            try (OutputStream out = app.getContentResolver().openOutputStream(target)) {
                if (out != null) {
                    out.write(SettingsBackup.create(app, password));
                    message[0] = R.string.backup_saved;
                }
            } catch (IOException | GeneralSecurityException | JSONException | RuntimeException e) {
                Log.w(TAG, "Backup failed", e);
            }
        }, () -> toast(message[0]));
    }

    private void readBackup(@Nullable Uri source) {
        if (source == null) {
            return;
        }
        Context app = getApplicationContext();
        askPassword(R.string.restore_title, R.string.restore_password, password -> {
            int[] message = {R.string.restore_done};
            CredentialVerifier.runInBackground(() -> {
                try (InputStream in = app.getContentResolver().openInputStream(source)) {
                    SettingsBackup.restore(app, readLimited(in), password);
                } catch (GeneralSecurityException e) {
                    message[0] = R.string.restore_wrong_password;
                } catch (IOException | JSONException | RuntimeException e) {
                    Log.w(TAG, "Restore failed", e);
                    message[0] = R.string.restore_failed;
                }
            }, () -> {
                toast(message[0]);
                if (message[0] == R.string.restore_done) {
                    Appearance.applyNightMode(app);
                    if (!isFinishing() && !isDestroyed()) {
                        recreate();
                    }
                }
            });
        });
    }

    private static byte[] readLimited(@Nullable InputStream in) throws IOException {
        if (in == null) {
            throw new IOException("The file cannot be opened");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            bytes.write(buffer, 0, read);
            if (bytes.size() > MAX_BACKUP_BYTES) {
                throw new IOException("Too large to be a backup");
            }
        }
        return bytes.toByteArray();
    }

    private void copyReport() {
        getSystemService(ClipboardManager.class).setPrimaryClip(
                ClipData.newPlainText("AppLock", StatusReport.create(this)));
        toast(R.string.report_copied);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CAMERA && !IntruderCamera.hasPermission(this)) {
            ((MaterialSwitch) findViewById(R.id.photoSwitch)).setChecked(false);
            Toast.makeText(this, R.string.camera_denied, Toast.LENGTH_LONG).show();
        }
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
