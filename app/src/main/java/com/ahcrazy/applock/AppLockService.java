package com.ahcrazy.applock;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

public class AppLockService extends Service {

    private static final String CHANNEL_ID = "applock_service_channel";
    private static final int NOTIFICATION_ID = 1001;
    // How far back we look for the last "app came to the foreground" event on each tick. A short
    // window keeps queryEvents() cheap; lastKnownForeground covers ticks with no new event.
    private static final long EVENT_WINDOW_MS = 5 * 1000L;
    // Poll interval: short enough that the lock screen appears almost immediately after a locked
    // app is opened, without hammering the usage-stats API.
    private static final long POLL_INTERVAL_MS = 400L;

    private boolean isRunning = false;
    private Handler handler;
    private Runnable monitorRunnable;
    private String lastPackage = "";
    // Last package seen in the foreground, used when a tick finds no new usage event.
    private String lastKnownForeground = null;
    private android.content.BroadcastReceiver screenOffReceiver;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        handler = new Handler(Looper.getMainLooper());
        isRunning = true;

        screenOffReceiver = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null && Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                    unlockedPackage = null;
                    lastPackage = "";
                    lastKnownForeground = null;
                }
            }
        };
        android.content.IntentFilter filter = new android.content.IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenOffReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screenOffReceiver, filter);
        }

        monitorRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isRunning) return;
                if (!AppLockSettings.isProtectionEnabled(AppLockService.this)) {
                    // Master switch off in the settings screen: keep the service alive but stop
                    // showing the lock screen.
                    handler.postDelayed(this, POLL_INTERVAL_MS);
                    return;
                }
                String currentApp = getForegroundApp();
                android.content.SharedPreferences prefs = getSharedPreferences(AppSelectionActivity.PREF_NAME, Context.MODE_PRIVATE);
                java.util.Set<String> lockedApps = prefs.getStringSet(AppSelectionActivity.KEY_LOCKED_APPS, new java.util.HashSet<>());
                if (AppLockPolicy.shouldClearUnlock(currentApp, getPackageName(), unlockedPackage)) {
                    unlockedPackage = null;
                }
                if (AppLockPolicy.shouldLock(lockedApps, currentApp, getPackageName(), unlockedPackage)) {
                    if (AppLockPolicy.isNewForeground(currentApp, lastPackage)) {
                        lastPackage = currentApp;
                        unlockedPackage = currentApp;
                        Intent unlockIntent = new Intent(AppLockService.this, UnlockActivity.class);
                        unlockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        unlockIntent.putExtra("locked_package", currentApp);
                        try {
                            startActivity(unlockIntent);
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    }
                } else {
                    lastPackage = currentApp;
                }
                handler.postDelayed(this, POLL_INTERVAL_MS);
            }
        };
        handler.post(monitorRunnable);
    }

    /**
     * Package the user already authenticated for. It stays unlocked until the foreground moves to a
     * different app, otherwise the monitor would re-lock the app right after UnlockActivity opened
     * it (the "unlock -> lock screen again" loop).
     */
    private String unlockedPackage = null;

    private String getForegroundApp() {
        UsageStatsManager usageStatsManager = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        if (usageStatsManager == null) {
            return null;
        }
        // queryUsageStats(INTERVAL_DAILY, now - 10s, now) only returns aggregated buckets and is
        // usually empty for such a short window, which is why no app was ever detected as
        // foreground. queryEvents() returns the real activity-resume events instead.
        long now = System.currentTimeMillis();
        UsageEvents events;
        try {
            events = usageStatsManager.queryEvents(now - EVENT_WINDOW_MS, now);
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
        if (events == null) {
            return null;
        }
        UsageEvents.Event event = new UsageEvents.Event();
        String foregroundPackage = null;
        long lastTimestamp = 0L;
        while (events.hasNextEvent()) {
            events.getNextEvent(event);
            // ACTIVITY_RESUMED (API 29+) has the same value as MOVE_TO_FOREGROUND, so this single
            // check covers both old and new Android versions.
            if (event.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND
                    && event.getTimeStamp() >= lastTimestamp) {
                lastTimestamp = event.getTimeStamp();
                foregroundPackage = event.getPackageName();
            }
        }
        if (foregroundPackage != null) {
            lastKnownForeground = foregroundPackage;
        }
        // With a short event window a tick can legitimately contain no event (the user is simply
        // staying in the same app), so fall back to the last package we saw.
        return foregroundPackage != null ? foregroundPackage : lastKnownForeground;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Must call startForeground() right after startForegroundService(), otherwise Android 8+
        // kills the app with ForegroundServiceDidNotStartInTimeException. Running as a foreground
        // service also stops the system from killing the monitor loop in the background.
        startForeground(NOTIFICATION_ID, buildNotification());
        return START_STICKY;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "AppLock protection", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Keeps AppLock running so locked apps stay protected");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification() {
        Intent openApp = new Intent(this, MainActivity.class);
        openApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pendingFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent contentIntent = PendingIntent.getActivity(this, 0, openApp, pendingFlags);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("AppLock is protecting your apps")
                .setContentText("Locked apps will ask for your fingerprint")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        isRunning = false;
        if (handler != null && monitorRunnable != null) {
            handler.removeCallbacks(monitorRunnable);
        }
        if (screenOffReceiver != null) {
            try {
                unregisterReceiver(screenOffReceiver);
            } catch (Exception ignored) {
            }
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
