package com.ahcrazy.applock;

import android.Manifest;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

public class SettingsActivity extends AppCompatActivity {

    private static final int REQ_NOTIFICATIONS = 1002;

    private DevicePolicyManager devicePolicyManager;
    private ComponentName adminComponent;
    private SwitchCompat switchPreventUninstall;
    private TextView tvPinStatus;
    private Button btnRemovePin;
    private Button btnUsagePermission;
    private Button btnOverlayPermission;
    private Button btnBatteryPermission;
    private Button btnNotificationPermission;
    private UpdateManager updateManager;
    private boolean updatingAdminSwitch = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        setTitle("إعدادات الحماية والتحديثات");

        devicePolicyManager = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        adminComponent = new ComponentName(this, AppLockDeviceAdminReceiver.class);
        updateManager = new UpdateManager(this);

        SwitchCompat switchSelfLock = findViewById(R.id.switchSelfLock);
        SwitchCompat switchDeviceCredential = findViewById(R.id.switchDeviceCredential);
        SwitchCompat switchRelockOnSwitch = findViewById(R.id.switchRelockOnSwitch);
        switchPreventUninstall = findViewById(R.id.switchPreventUninstall);
        SwitchCompat switchAutoUpdate = findViewById(R.id.switchAutoUpdate);

        tvPinStatus = findViewById(R.id.tvPinStatus);
        Button btnSetPin = findViewById(R.id.btnSetPin);
        btnRemovePin = findViewById(R.id.btnRemovePin);

        btnUsagePermission = findViewById(R.id.btnUsagePermission);
        btnOverlayPermission = findViewById(R.id.btnOverlayPermission);
        btnBatteryPermission = findViewById(R.id.btnBatteryPermission);
        btnNotificationPermission = findViewById(R.id.btnNotificationPermission);

        TextView tvCurrentVersion = findViewById(R.id.tvCurrentVersion);
        Button btnCheckUpdatesNow = findViewById(R.id.btnCheckUpdatesNow);

        String verName = UpdateManager.getCurrentVersionName(this);
        long verCode = UpdateManager.getCurrentVersionCode(this);
        tvCurrentVersion.setText("الإصدار الحالي: " + verName + " (" + verCode + ")");

        switchSelfLock.setChecked(AppPrefs.isSelfLockEnabled(this));
        switchSelfLock.setOnCheckedChangeListener((buttonView, isChecked) -> {
            AppPrefs.setSelfLockEnabled(this, isChecked);
            Toast.makeText(this,
                    isChecked ? "سيتم طلب البصمة/الرمز عند فتح AppLock" : "تم إلغاء قفل AppLock نفسه",
                    Toast.LENGTH_SHORT).show();
        });

        switchDeviceCredential.setChecked(AppPrefs.isDeviceCredentialAllowed(this));
        switchDeviceCredential.setOnCheckedChangeListener((buttonView, isChecked) ->
                AppPrefs.setDeviceCredentialAllowed(this, isChecked));

        switchRelockOnSwitch.setChecked(AppPrefs.isRelockOnSwitchEnabled(this));
        switchRelockOnSwitch.setOnCheckedChangeListener((buttonView, isChecked) ->
                AppPrefs.setRelockOnSwitchEnabled(this, isChecked));

        switchAutoUpdate.setChecked(AppPrefs.isAutoCheckUpdatesEnabled(this));
        switchAutoUpdate.setOnCheckedChangeListener((buttonView, isChecked) ->
                AppPrefs.setAutoCheckUpdatesEnabled(this, isChecked));

        switchPreventUninstall.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingAdminSwitch) {
                return;
            }
            if (devicePolicyManager == null) {
                Toast.makeText(this, "خدمة مدير الجهاز غير متاحة", Toast.LENGTH_SHORT).show();
                return;
            }
            if (isChecked) {
                Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
                intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent);
                intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "يمنع هذا الإعداد حذف برنامج AppLock بدون تعطيل الحماية أولاً.");
                startActivity(intent);
            } else {
                if (devicePolicyManager.isAdminActive(adminComponent)) {
                    devicePolicyManager.removeActiveAdmin(adminComponent);
                    Toast.makeText(this, "تم تعطيل حماية منع الحذف", Toast.LENGTH_SHORT).show();
                }
            }
        });

        btnSetPin.setOnClickListener(v -> showSetPinDialog());
        btnRemovePin.setOnClickListener(v -> {
            AppPrefs.clearCustomPin(this);
            updatePinUi();
            Toast.makeText(this, "تم حذف رمز PIN الخاص", Toast.LENGTH_SHORT).show();
        });

        btnUsagePermission.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));

        btnOverlayPermission.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        });

        btnBatteryPermission.setOnClickListener(v -> {
            try {
                Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });

        btnNotificationPermission.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS},
                        REQ_NOTIFICATIONS);
            } else {
                Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                startActivity(intent);
            }
        });

        btnCheckUpdatesNow.setOnClickListener(v -> updateManager.checkForUpdates(true));
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePinUi();
        updateAdminUi();
        updatePermissionsUi();
    }

    private void updatePinUi() {
        boolean enabled = AppPrefs.isCustomPinEnabled(this);
        tvPinStatus.setText(enabled ? "رمز PIN الخاص: مفعّل" : "رمز PIN الخاص: غير مفعّل");
        btnRemovePin.setEnabled(enabled);
    }

    private void updateAdminUi() {
        boolean active = devicePolicyManager != null && devicePolicyManager.isAdminActive(adminComponent);
        updatingAdminSwitch = true;
        switchPreventUninstall.setChecked(active);
        updatingAdminSwitch = false;
    }

    private void updatePermissionsUi() {
        btnUsagePermission.setText("صلاحية الوصول للاستخدام: " + (hasUsageStats() ? "مفعّلة" : "غير مفعّلة"));
        btnOverlayPermission.setText("الظهور فوق التطبيقات: " + (Settings.canDrawOverlays(this) ? "مفعّلة" : "غير مفعّلة"));
        btnBatteryPermission.setText("استثناء تحسين البطارية: " + (isIgnoringBatteryOptimizations() ? "مفعّل" : "غير مفعّل"));
        btnNotificationPermission.setText("صلاحية الإشعارات: "
                + (NotificationManagerCompat.from(this).areNotificationsEnabled() ? "مفعّلة" : "غير مفعّلة"));
    }

    private boolean hasUsageStats() {
        AppOpsManager appOps = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
        if (appOps == null) {
            return false;
        }
        int mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    private boolean isIgnoringBatteryOptimizations() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void showSetPinDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad, pad, pad);

        EditText pinInput = new EditText(this);
        pinInput.setHint("أدخل رمز PIN (4 أرقام على الأقل)");
        pinInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);

        EditText confirmInput = new EditText(this);
        confirmInput.setHint("تأكيد رمز PIN");
        confirmInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);

        layout.addView(pinInput);
        layout.addView(confirmInput);

        new AlertDialog.Builder(this)
                .setTitle("تعيين رمز PIN خاص")
                .setView(layout)
                .setPositiveButton("حفظ", (dialog, which) -> {
                    String pin = pinInput.getText().toString().trim();
                    String confirm = confirmInput.getText().toString().trim();
                    if (pin.length() < 4) {
                        Toast.makeText(this, "يجب أن يكون الرمز 4 أرقام على الأقل", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (!pin.equals(confirm)) {
                        Toast.makeText(this, "الرمزان غير متطابقين", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    AppPrefs.setCustomPin(this, pin);
                    updatePinUi();
                    Toast.makeText(this, "تم حفظ رمز PIN بنجاح", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }
}
