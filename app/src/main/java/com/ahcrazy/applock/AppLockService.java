package com.ahcrazy.applock;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Battery-optimized foreground monitoring service.
 *
 * <ul>
 *   <li>Runs on a dedicated background {@link HandlerThread} instead of the main thread.</li>
 *   <li>Caches locked apps and settings in memory (updated via preference change listener).</li>
 *   <li>Completely pauses polling while the screen is off ({@code ACTION_SCREEN_OFF}) and resumes
 *       on {@code ACTION_SCREEN_ON} / {@code ACTION_USER_PRESENT}.</li>
 *   <li>Automatically yields (zero {@code UsageStatsManager} queries) while
 *       {@link AppLockAccessibilityService} is active, achieving near-zero battery usage.</li>
 * </ul>
 */
public class AppLockService extends Service {

    private static final String CHANNEL_ID = "applock_service_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final long EVENT_WINDOW_MS = 5 * 1000L;
    private static final long POLL_INTERVAL_ACTIVE_MS = 500L;
    private static final long POLL_INTERVAL_IDLE_ACCESSIBILITY_MS = 5_000L;

    private volatile boolean isRunning = false;
    private volatile boolean isScreenOn = true;

    private volatile Set<String> cachedLockedApps = Collections.emptySet();
    private volatile boolean cachedProtectionEnabled = true;
    private volatile boolean cachedAntiTamperEnabled = true;
    private volatile boolean cachedAccessibilityEngineEnabled = true;
    private volatile long cachedRelockTimeoutMs = AppLockSettings.RELOCK_IMMEDIATE;

    private HandlerThread workerThread;
    private Handler workerHandler;
    private Runnable monitorRunnable;
    private String lastPackage = "";
    private String lastKnownForeground = null;
    private BroadcastReceiver screenReceiver;
    private SharedPreferences.OnSharedPreferenceChangeListener prefListener;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        isRunning = true;

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        isScreenOn = pm == null || pm.isInteractive();

        refreshCache();
        prefListener = (sharedPreferences, key) -> refreshCache();
        AppLockSettings.prefs(this).registerOnSharedPreferenceChangeListener(prefListener);

        workerThread = new HandlerThread("AppLockMonitorThread");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());

        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getAction() == null) {
                    return;
                }
                String action = intent.getAction();
                if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                    isScreenOn = false;
                    LockStateManager.getInstance().onScreenOff();
                    lastPackage = "";
                    lastKnownForeground = null;
                    if (workerHandler != null && monitorRunnable != null) {
                        workerHandler.removeCallbacks(monitorRunnable);
                    }
                } else if (Intent.ACTION_SCREEN_ON.equals(action)
                        || Intent.ACTION_USER_PRESENT.equals(action)) {
                    isScreenOn = true;
                    scheduleNextTick(0L);
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screenReceiver, filter);
        }

        monitorRunnable = this::runMonitorTick;
        if (isScreenOn) {
            scheduleNextTick(0L);
        }
    }

    private void refreshCache() {
        cachedProtectionEnabled = AppLockSettings.isProtectionEnabled(this);
        cachedAntiTamperEnabled = AppLockSettings.isAntiTamperEnabled(this);
        cachedAccessibilityEngineEnabled = AppLockSettings.isAccessibilityEngineEnabled(this);
        cachedRelockTimeoutMs = AppLockSettings.getRelockTimeoutMs(this);
        cachedLockedApps = Collections.unmodifiableSet(new HashSet<>(AppLockSettings.getLockedApps(this)));
    }

    private void scheduleNextTick(long delayMs) {
        if (!isRunning || !isScreenOn || workerHandler == null || monitorRunnable == null) {
            return;
        }
        workerHandler.removeCallbacks(monitorRunnable);
        workerHandler.postDelayed(monitorRunnable, delayMs);
    }

    private void runMonitorTick() {
        if (!isRunning || !isScreenOn) {
            return;
        }
        // Zero-polling battery saver: yield completely when AccessibilityService is active.
        if (cachedAccessibilityEngineEnabled && AppLockAccessibilityService.isServiceConnected()) {
            scheduleNextTick(POLL_INTERVAL_IDLE_ACCESSIBILITY_MS);
            return;
        }
        if (!cachedProtectionEnabled) {
            scheduleNextTick(POLL_INTERVAL_IDLE_ACCESSIBILITY_MS);
            return;
        }

        String currentApp = getForegroundApp();
        long nowElapsedMs = SystemClock.elapsedRealtime();

        LockStateManager stateManager = LockStateManager.getInstance();
        if (stateManager.shouldPromptLock(cachedLockedApps, currentApp, getPackageName(),
                cachedAntiTamperEnabled, nowElapsedMs, cachedRelockTimeoutMs)) {
            if (AppLockPolicy.isNewForeground(currentApp, lastPackage)) {
                lastPackage = currentApp;
                stateManager.markPendingAuth(currentApp);
                if (!LockScreenLauncher.launch(this, currentApp)) {
                    stateManager.cancelAuthentication(currentApp);
                }
            }
        } else if (currentApp != null && !currentApp.equals(getPackageName())) {
            lastPackage = currentApp;
        }

        scheduleNextTick(POLL_INTERVAL_ACTIVE_MS);
    }

    private String getForegroundApp() {
        UsageStatsManager usageStatsManager = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        if (usageStatsManager == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        UsageEvents events;
        try {
            events = usageStatsManager.queryEvents(now - EVENT_WINDOW_MS, now);
        } catch (Exception e) {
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
            if (event.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND
                    && event.getTimeStamp() >= lastTimestamp) {
                lastTimestamp = event.getTimeStamp();
                foregroundPackage = event.getPackageName();
            }
        }
        if (foregroundPackage != null) {
            lastKnownForeground = foregroundPackage;
        }
        return foregroundPackage != null ? foregroundPackage : lastKnownForeground;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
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
        int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentIntent = PendingIntent.getActivity(this, 0, openApp, pendingFlags);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(AppLockAccessibilityService.isServiceConnected()
                        ? getString(R.string.notification_text_instant)
                        : getString(R.string.notification_text_standard))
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
        if (workerHandler != null && monitorRunnable != null) {
            workerHandler.removeCallbacks(monitorRunnable);
        }
        if (workerThread != null) {
            workerThread.quitSafely();
            workerThread = null;
        }
        if (prefListener != null) {
            try {
                AppLockSettings.prefs(this).unregisterOnSharedPreferenceChangeListener(prefListener);
            } catch (Exception ignored) {
            }
            prefListener = null;
        }
        if (screenReceiver != null) {
            try {
                unregisterReceiver(screenReceiver);
            } catch (Exception ignored) {
            }
            screenReceiver = null;
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
