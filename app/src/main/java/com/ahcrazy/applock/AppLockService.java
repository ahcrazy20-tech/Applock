package com.ahcrazy.applock;

import android.app.Service;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;
import androidx.core.app.NotificationCompat;

import androidx.annotation.Nullable;

import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

public class AppLockService extends Service {

    private boolean isRunning = false;
    private Handler handler;
    private Runnable monitorRunnable;
    private String lastPackage = "";

    private static final String CHANNEL_ID = "AppLockServiceChannel";

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("AppLock is Running")
                .setContentText("Protecting your locked apps")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
        // On Android 14+ (API 34+), calling startForeground immediately in onCreate can cause 
        // ForegroundServiceDidNotStartInTimeException or RemoteServiceException on One UI / Samsung devices
        // if the service type constraints aren't fully satisfied or timed out.
        if (Build.VERSION.SDK_INT < 34) {
            startForeground(1, notification);
        } else {
            try {
                startForeground(1, notification, 0x00000400);
            } catch (Throwable t) {
                t.printStackTrace();
            }
        }

        handler = new Handler(Looper.getMainLooper());
        isRunning = true;

        monitorRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isRunning) return;
                String currentApp = getForegroundApp();
                if (currentApp != null && !currentApp.equals(getPackageName())) {
                    android.content.SharedPreferences prefs = getSharedPreferences(AppSelectionActivity.PREF_NAME, Context.MODE_PRIVATE);
                    java.util.Set<String> lockedApps = prefs.getStringSet(AppSelectionActivity.KEY_LOCKED_APPS, new java.util.HashSet<>());
                    if (lockedApps.contains(currentApp)) {
                        if (!currentApp.equals(lastPackage)) {
                            lastPackage = currentApp;
                            Intent unlockIntent = new Intent(AppLockService.this, UnlockActivity.class);
                            unlockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                            unlockIntent.putExtra("locked_package", currentApp);
                            startActivity(unlockIntent);
                        }
                    } else {
                        lastPackage = currentApp;
                    }
                }
                handler.postDelayed(this, 1000);
            }
        };
        handler.post(monitorRunnable);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel serviceChannel = new NotificationChannel(
                    CHANNEL_ID,
                    "AppLock Service Channel",
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(serviceChannel);
            }
        }
    }

    private String getForegroundApp() {
        UsageStatsManager usageStatsManager = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        if (usageStatsManager == null) {
            return null;
        }
        long time = System.currentTimeMillis();
        List<UsageStats> appList = null;
        try {
            appList = usageStatsManager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, time - 1000 * 10, time);
        } catch (Exception e) {
            e.printStackTrace();
        }
        if (appList != null && !appList.isEmpty()) {
            SortedMap<Long, UsageStats> mySortedMap = new TreeMap<>();
            for (UsageStats usageStats : appList) {
                if (usageStats != null) {
                    mySortedMap.put(usageStats.getLastTimeUsed(), usageStats);
                }
            }
            if (!mySortedMap.isEmpty()) {
                return mySortedMap.get(mySortedMap.lastKey()).getPackageName();
            }
        }
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        isRunning = false;
        if (handler != null && monitorRunnable != null) {
            handler.removeCallbacks(monitorRunnable);
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
