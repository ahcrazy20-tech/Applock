package com.ahcrazy.applock;

import android.app.AppOpsManager;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

public class MainActivity extends AppCompatActivity {

    private Button btnAccessibility;
    private Button btnDeviceAdmin;
    private Button btnBatteryExemption;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        Button btnPermissions = findViewById(R.id.btnPermissions);
        btnAccessibility = findViewById(R.id.btnAccessibility);
        btnDeviceAdmin = findViewById(R.id.btnDeviceAdmin);
        btnBatteryExemption = findViewById(R.id.btnBatteryExemption);
        Button btnSelectApps = findViewById(R.id.btnSelectApps);
        Button btnToggleService = findViewById(R.id.btnToggleService);
        Button btnSettings = findViewById(R.id.btnSettings);
        Button btnCheckUpdates = findViewById(R.id.btnCheckUpdates);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 100);
        }

        btnPermissions.setOnClickListener(v -> requestMissingPermissions());
        btnAccessibility.setOnClickListener(v -> openAccessibilitySettings());
        btnDeviceAdmin.setOnClickListener(v -> PinGate.require(this, this::toggleDeviceAdmin));
        btnBatteryExemption.setOnClickListener(v -> requestBatteryExemption());

        btnSelectApps.setOnClickListener(v -> PinGate.require(this, () -> {
            Intent intent = new Intent(this, AppSelectionActivity.class);
            startActivity(intent);
        }));

        btnSettings.setOnClickListener(v -> PinGate.require(this, () ->
                startActivity(new Intent(this, SettingsActivity.class))));

        btnCheckUpdates.setOnClickListener(v -> AppUpdater.checkForUpdates(this));

        btnToggleService.setOnClickListener(v -> PinGate.require(this, () -> {
            if (!hasUsageStatsPermission() && !AppLockAccessibilityService.isServiceConnected()) {
                Toast.makeText(this, "Please grant Usage Stats or Instant Lock (Accessibility) first", Toast.LENGTH_SHORT).show();
                openUsageAccessSettings();
                return;
            }
            if (!canDrawOverlays()) {
                Toast.makeText(this, "Please allow 'Display over other apps' so the lock screen can appear", Toast.LENGTH_LONG).show();
                openOverlaySettings();
                return;
            }
            boolean started = ProtectionController.setEnabled(this, true);
            Toast.makeText(this, started ? R.string.settings_protection_on : R.string.service_start_failed,
                    Toast.LENGTH_LONG).show();
        }));
    }

    @Override
    protected void onResume() {
        super.onResume();
        ProtectionController.startIfEnabled(this);
        TextView statusText = findViewById(R.id.statusText);
        boolean instantActive = AppLockAccessibilityService.isServiceConnected();
        boolean adminActive = AppLockDeviceAdminReceiver.isAdminActive(this);

        btnAccessibility.setText(instantActive
                ? R.string.btn_enable_accessibility_active
                : R.string.btn_enable_accessibility);
        btnDeviceAdmin.setText(adminActive
                ? R.string.btn_device_admin_active
                : R.string.btn_device_admin);

        if (!AppLockSettings.hasPin(this)) {
            statusText.setText(R.string.status_no_pin);
        } else if (!AppLockSettings.isProtectionEnabled(this)) {
            statusText.setText(R.string.settings_protection_off);
        } else if (instantActive && canDrawOverlays()) {
            statusText.setText("Instant Battery-Saver Lock Active.");
        } else if (!hasUsageStatsPermission() && !instantActive) {
            statusText.setText("Enable Instant Lock (Accessibility) or Usage Stats permission.");
        } else if (!canDrawOverlays()) {
            statusText.setText("Allow 'Display over other apps' so the lock screen can appear.");
        } else {
            statusText.setText("Permissions Granted. AppLock is ready.");
        }
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            Toast.makeText(this, "Find AppLock and turn on Instant Lock", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private void toggleDeviceAdmin() {
        if (AppLockDeviceAdminReceiver.isAdminActive(this)) {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm != null) {
                dpm.removeActiveAdmin(AppLockDeviceAdminReceiver.getComponentName(this));
            }
            btnDeviceAdmin.setText(R.string.btn_device_admin);
            return;
        }
        Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
        intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                AppLockDeviceAdminReceiver.getComponentName(this));
        intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                getString(R.string.device_admin_explanation));
        try {
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Device Admin unavailable: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void requestBatteryExemption() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, "Already exempted from battery optimization", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
            }
        }
    }

    private void requestMissingPermissions() {
        if (!hasUsageStatsPermission()) {
            openUsageAccessSettings();
            return;
        }
        if (!canDrawOverlays()) {
            openOverlaySettings();
            return;
        }
        Toast.makeText(this, "All permissions granted", Toast.LENGTH_SHORT).show();
    }

    private void openUsageAccessSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private void openOverlaySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
        }
    }

    private boolean canDrawOverlays() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
    }

    private boolean hasUsageStatsPermission() {
        AppOpsManager appOps = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
        if (appOps == null) {
            return false;
        }
        int mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }
}
