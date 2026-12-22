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

    /** How often the service moves the alarm while it is the only thing that locks apps. */
    static final long PUSH_MS = 20_000L;
    private static final long WHILE_POLLING_MS = 30_000L;
    /** Android itself brings the accessibility engine back, so the service only checks each minute. */
    private static final long WITH_ACCESSIBILITY_MS = 75_000L;
    /** Nobody uses a dark phone; the alarm still has to be there when it lights up. */
    private static final long WHILE_SCREEN_OFF_MS = 15 * 60_000L;
    /** After Android refused the restart. */
    private static final long RETRY_MS = 5 * 60_000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!AppLockSettings.isProtectionEnabled(context)) {
            return;
        }
        if (AppLockService.isRunning() || ProtectionController.startIfEnabled(context)) {
            arm(context);
        } else {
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
                    ? WITH_ACCESSIBILITY_MS : WHILE_POLLING_MS);
        }
    }

    /** The app was just closed, so the phone may be about to end its process. */
    static void armNow(Context context) {
        armIn(context, 1_000L);
    }

    private static void armIn(Context context, long delayMs) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        long at = SystemClock.elapsedRealtime() + delayMs;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarms.canScheduleExactAlarms()) {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, at, pendingIntent(context));
        } else {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, at, pendingIntent(context));
        }
    }

    static void cancel(Context context) {
        context.getSystemService(AlarmManager.class).cancel(pendingIntent(context));
    }

    private static PendingIntent pendingIntent(Context context) {
        return PendingIntent.getBroadcast(context, 0, new Intent(context, ReviveReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
