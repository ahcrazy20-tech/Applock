package com.ahcrazy.applock;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;

/**
 * Brings the monitoring service back after AppLock was closed from the open-apps screen, killed by
 * the phone or stopped from the list of active apps. Nothing tells the app about most of these, so
 * the running service keeps moving an alarm ahead of itself: the alarm only goes off once nobody
 * moves it any more. It never wakes a sleeping phone.
 *
 * <p>The alarm is exact because Android lets an app start a foreground service from the background
 * only in a few cases, and an exact alarm is one of them.
 */
public class ReviveReceiver extends BroadcastReceiver {

    /** How often the service moves the alarm while the screen is on. It is polling anyway then. */
    static final long PUSH_POLLING_MS = 5_000L;
    /** With the accessibility engine the service has nothing else to do, so it wakes up less often. */
    static final long PUSH_IDLE_MS = 20_000L;
    /** Nobody uses a dark phone; the alarm still has to be there when it lights up. */
    private static final long WHILE_SCREEN_OFF_MS = 15 * 60_000L;
    /** After Android refused the restart. */
    private static final long RETRY_MS = 5 * 60_000L;
    /** A second alarm behind the first: one is lost if the app is stopped while it is delivered. */
    private static final long BACKUP_MS = 15_000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!AppLockSettings.isProtectionEnabled(context)) {
            return;
        }
        // First, in case the process does not live long enough to start the service.
        arm(context);
        if (!AppLockService.isRunning() && !ProtectionController.startIfEnabled(context)) {
            armIn(context, RETRY_MS);
            ProtectionHealth.notifyOwner(context);
        }
    }

    /** Moves the alarm ahead of the running service. */
    static void arm(Context context) {
        PowerManager power = context.getSystemService(PowerManager.class);
        if (power != null && !power.isInteractive()) {
            armIn(context, WHILE_SCREEN_OFF_MS);
        } else {
            armIn(context, AppLockAccessibilityService.isServiceConnected()
                    ? PUSH_IDLE_MS + 10_000L : PUSH_POLLING_MS + 5_000L);
        }
    }

    /** The app was just closed, so the phone may be about to end its process. */
    static void armNow(Context context) {
        armIn(context, 1_000L);
    }

    private static void armIn(Context context, long delayMs) {
        long at = SystemClock.elapsedRealtime() + delayMs;
        set(context, at, pendingIntent(context, 0));
        set(context, at + BACKUP_MS, pendingIntent(context, 1));
    }

    private static void set(Context context, long at, PendingIntent intent) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarms.canScheduleExactAlarms()) {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, at, intent);
        } else {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, at, intent);
        }
    }

    static void cancel(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        alarms.cancel(pendingIntent(context, 0));
        alarms.cancel(pendingIntent(context, 1));
    }

    private static PendingIntent pendingIntent(Context context, int number) {
        return PendingIntent.getBroadcast(context, number, new Intent(context, ReviveReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
