package com.ahcrazy.applock;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        TextView statusText = findViewById(R.id.statusText);
        Button btnPermissions = findViewById(R.id.btnPermissions);
        Button btnSelectApps = findViewById(R.id.btnSelectApps);
        Button btnToggleService = findViewById(R.id.btnToggleService);
        Button btnSettings = findViewById(R.id.btnSettings);
        Button btnCheckUpdates = findViewById(R.id.btnCheckUpdates);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            // Android 13+ hides the foreground-service notification without this permission.
            ActivityCompat.requestPermissions(this,
                    new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 100);
        }

        btnPermissions.setOnClickListener(v -> requestMissingPermissions());

        btnSelectApps.setOnClickListener(v -> PinGate.require(this, () -> {
            Intent intent = new Intent(this, AppSelectionActivity.class);
            startActivity(intent);
        }));

        btnSettings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));

        btnCheckUpdates.setOnClickListener(v -> AppUpdater.checkForUpdates(this));

        btnToggleService.setOnClickListener(v -> PinGate.require(this, () -> {
            if (!hasUsageStatsPermission()) {
                Toast.makeText(this, "Please grant Usage Stats permission first", Toast.LENGTH_SHORT).show();
                openUsageAccessSettings();
                return;
            }
            if (!canDrawOverlays()) {
                // Android 10+ refuses to start an activity from the background unless the app holds
                // SYSTEM_ALERT_WINDOW, so the lock screen would never appear without this.
                Toast.makeText(this, "Please allow 'Display over other apps' so the lock screen can appear", Toast.LENGTH_LONG).show();
                openOverlaySettings();
                return;
            }
            AppLockSettings.setProtectionEnabled(this, true);
            Intent serviceIntent = new Intent(this, AppLockService.class);
            try {
                // The service calls startForeground() in onStartCommand(), so on Android 8+ it must
                // be started with startForegroundService().
                ContextCompat.startForegroundService(this, serviceIntent);
                Toast.makeText(this, "AppLock Service Started", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                e.printStackTrace();
                Toast.makeText(this, "Failed to start service: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }));
    }

    @Override
    protected void onResume() {
        super.onResume();
        TextView statusText = findViewById(R.id.statusText);
        if (!hasUsageStatsPermission()) {
            statusText.setText("Usage Stats permission is required to lock apps.");
        } else if (!canDrawOverlays()) {
            statusText.setText("Allow 'Display over other apps' so the lock screen can appear.");
        } else {
            statusText.setText("Permissions Granted. AppLock is ready.");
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
