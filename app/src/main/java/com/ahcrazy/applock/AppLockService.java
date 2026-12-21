package com.ahcrazy.applock;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

public class AppLockService extends Service {

    private static final String CHANNEL_ID = "applock_service_channel";
    private static final int NOTIFICATION_ID = 1001;

    public static volatile boolean isRunning = false;
    private static volatile String unlockedPackage = null;

    private Handler handler;
    private Runnable monitorRunnable;
    private String lastPackage = "";
    private BroadcastReceiver screenOffReceiver;

    public static void markAppUnlocked(String packageName) {
        unlockedPackage = packageName;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        if (!startForegroundCompat()) {
            stopSelf();
            return;
        }
        handler = new Handler(Looper.getMainLooper());
        isRunning = true;

        screenOffReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                unlockedPackage = null;
                lastPackage = "";
            }
        };
        ContextCompat.registerReceiver(
                this,
                screenOffReceiver,
                new IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED);

        monitorRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isRunning) return;
                String currentApp = getForegroundApp();
                if (currentApp != null && !currentApp.equals(getPackageName())) {
                    if (!currentApp.equals(lastPackage)) {
                        if (AppPrefs.isRelockOnSwitchEnabled(AppLockService.this)
                                && unlockedPackage != null
                                && !unlockedPackage.equals(currentApp)) {
                            unlockedPackage = null;
                        }
                        lastPackage = currentApp;
                    }
                    java.util.Set<String> lockedApps = AppPrefs.getLockedApps(AppLockService.this);
                    if (lockedApps.contains(currentApp) && !currentApp.equals(unlockedPackage)) {
                        Intent unlockIntent = new Intent(AppLockService.this, UnlockActivity.class);
                        unlockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        unlockIntent.putExtra(UnlockActivity.EXTRA_LOCKED_PACKAGE, currentApp);
                        startActivity(unlockIntent);
                    }
                }
                handler.postDelayed(this, 800);
            }
        };
        handler.post(monitorRunnable);
    }

    private boolean startForegroundCompat() {
        try {
            Notification notification = buildNotification();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("AppLock keeps monitoring locked apps in the background");
            channel.setShowBadge(false);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this,
                0,
                openIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(getString(R.string.app_name))
                .setContentText("حماية التطبيقات مفعّلة")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(pendingIntent)
                .build();
    }

    private String getForegroundApp() {
        UsageStatsManager usageStatsManager = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        if (usageStatsManager == null) {
            return null;
        }
        long time = System.currentTimeMillis();
        List<UsageStats> appList = usageStatsManager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, time - 1000 * 10, time);
        if (appList != null && appList.size() > 0) {
            SortedMap<Long, UsageStats> mySortedMap = new TreeMap<>();
            for (UsageStats usageStats : appList) {
                mySortedMap.put(usageStats.getLastTimeUsed(), usageStats);
            }
            if (!mySortedMap.isEmpty()) {
                return mySortedMap.get(mySortedMap.lastKey()).getPackageName();
            }
        }
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!startForegroundCompat()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        isRunning = true;
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        isRunning = false;
        unlockedPackage = null;
        if (handler != null && monitorRunnable != null) {
            handler.removeCallbacks(monitorRunnable);
        }
        if (screenOffReceiver != null) {
            try {
                unregisterReceiver(screenOffReceiver);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
