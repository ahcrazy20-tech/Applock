package com.ahcrazy.applock;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

/**
 * Foreground service that keeps protection alive. It polls usage data only while the accessibility
 * engine is unavailable, stops completely while the screen is off, and warns the owner when a
 * permission that protection needs was taken away.
 */
public class AppLockService extends Service {

    private static final String TAG = "AppLockService";
    private static final int NOTIFICATION_ID = 1001;
    private static final long POLL_MS = 500L;
    /** Nothing to lock right now, but the locking hours may begin. */
    private static final long IDLE_MS = 5_000L;
    /** Behind the phone's own lock screen; unlocking the phone wakes the loop at once. */
    private static final long KEYGUARD_MS = 2_000L;
    private static final long HEALTH_CHECK_MS = 60_000L;

    /** Time Android gets to connect the accessibility engine before AppLock asks for it. */
    private static final long RECONNECT_AFTER_MS = 4_000L;

    private static volatile AppLockService instance;

    private HandlerThread workerThread;
    /** Read by tests. */
    Handler worker;
    private final Runnable tick = this::onTick;
    private volatile boolean screenOn = true;
    private long nextHealthCheckMs;
    private long lastPushMs = -HEALTH_CHECK_MS;
    private long reconnectAtMs;

    private LockRules.Watcher rules;
    private ForegroundDetector detector;
    private BroadcastReceiver screenReceiver;
    private BroadcastReceiver newAppReceiver;

    static boolean isRunning() {
        return instance != null;
    }

    /** Something changed that decides whether this service has to poll. */
    static void wake() {
        AppLockService service = instance;
        if (service != null) {
            service.schedule(0L);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        PowerManager power = getSystemService(PowerManager.class);
        screenOn = power == null || power.isInteractive();
        detector = new ForegroundDetector(this);

        workerThread = new HandlerThread("AppLockMonitor");
        workerThread.start();
        worker = new Handler(workerThread.getLooper());
        rules = new LockRules.Watcher(this, AppLockService::wake);
        reconnectAtMs = android.os.SystemClock.elapsedRealtime() + RECONNECT_AFTER_MS;
        instance = this;

        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                screenOn = !Intent.ACTION_SCREEN_OFF.equals(intent.getAction());
                if (!screenOn) {
                    LockStateManager.getInstance().onScreenOff();
                }
                ReviveReceiver.arm(context);
                schedule(0L);
            }
        };
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
        // Android delivers package broadcasts only to receivers registered while running.
        newAppReceiver = new NewAppReceiver();
        ContextCompat.registerReceiver(this, newAppReceiver, NewAppReceiver.installFilter(),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        ReviveReceiver.arm(this);
        schedule(0L);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            startForeground(NOTIFICATION_ID, buildNotification());
        } catch (RuntimeException e) {
            // Android 12+ can refuse a restart from the background, but not one from the alarm.
            Log.e(TAG, "Foreground start refused", e);
            ReviveReceiver.armNow(this);
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    /** AppLock was swiped away in the open-apps screen. Many phones end the process right after. */
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        if (AppLockSettings.isProtectionEnabled(this)) {
            ReviveReceiver.armNow(this);
        }
    }

    private void schedule(long delayMs) {
        worker.removeCallbacks(tick);
        if (instance == this && screenOn) {
            worker.postDelayed(tick, delayMs);
        }
    }

    private void onTick() {
        if (instance != this || !screenOn) {
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if (now >= nextHealthCheckMs) {
            nextHealthCheckMs = now + HEALTH_CHECK_MS;
            ProtectionHealth.notifyOwner(this);
        }
        LockRules current = rules.get();
        boolean accessibilityWorks = current.accessibilityEngineEnabled
                && AppLockAccessibilityService.isServiceConnected();
        long pushMs = accessibilityWorks ? ReviveReceiver.PUSH_IDLE_MS : ReviveReceiver.PUSH_POLLING_MS;
        if (now - lastPushMs >= pushMs) {
            lastPushMs = now;
            ReviveReceiver.arm(this);
        }
        if (accessibilityWorks) {
            // The other engine is told about every app switch and calls wake() when it stops.
            schedule(Math.min(nextHealthCheckMs, lastPushMs + pushMs) - now);
            return;
        }
        if (now >= reconnectAtMs) {
            reconnectAtMs = Long.MAX_VALUE;
            AccessibilitySwitch.reconnectIfStuck(this);
        }
        if (LockEngine.isKeyguardShowing(this)) {
            schedule(KEYGUARD_MS);
            return;
        }
        if (!current.protectionEnabled
                || (current.lockedAppsNow().isEmpty() && !current.antiTamperEnabled)) {
            schedule(IDLE_MS);
            return;
        }
        LockEngine.enforce(this, current, detector.current());
        schedule(POLL_MS);
    }

    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, Notifications.serviceChannel(this))
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_text))
                .setSmallIcon(R.drawable.ic_lock)
                .setContentIntent(open)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    @Override
    public void onDestroy() {
        instance = null;
        worker.removeCallbacksAndMessages(null);
        workerThread.quitSafely();
        rules.stop();
        unregisterReceiver(screenReceiver);
        unregisterReceiver(newAppReceiver);
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
