package com.ahcrazy.applock;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        TextView statusText = findViewById(R.id.statusText);
        Button btnPermissions = findViewById(R.id.btnPermissions);
        Button btnSelectApps = findViewById(R.id.btnSelectApps);
        Button btnToggleService = findViewById(R.id.btnToggleService);

        btnPermissions.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
            startActivity(intent);
        });

        btnSelectApps.setOnClickListener(v -> {
            Intent intent = new Intent(this, AppSelectionActivity.class);
            startActivity(intent);
        });

        btnToggleService.setOnClickListener(v -> {
            if (!hasUsageStatsPermission()) {
                Toast.makeText(this, "Please grant Usage Stats permission first", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent serviceIntent = new Intent(this, AppLockService.class);
            try {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent);
                } else {
                    startService(serviceIntent);
                }
                Toast.makeText(this, "AppLock Service Started", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                e.printStackTrace();
                try {
                    startService(serviceIntent);
                    Toast.makeText(this, "AppLock Service Started (Fallback)", Toast.LENGTH_SHORT).show();
                } catch (Exception ex) {
                    ex.printStackTrace();
                    Toast.makeText(this, "Failed to start service: " + ex.getMessage(), Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        TextView statusText = findViewById(R.id.statusText);
        if (hasUsageStatsPermission()) {
            statusText.setText("Permissions Granted. AppLock is ready.");
        } else {
            statusText.setText("Usage Stats permission is required to lock apps.");
        }
    }

    private boolean hasUsageStatsPermission() {
        AppOpsManager appOps = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
        int mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }
}
