package com.ahcrazy.applock;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import androidx.core.app.NotificationCompat;

import java.util.EnumSet;
import java.util.Set;

/** Finds out what keeps protection from working right now. */
final class ProtectionHealth {

    enum Problem {
        NO_PIN(R.string.problem_no_pin),
        PROTECTION_OFF(R.string.problem_protection_off),
        /** The only engine was stopped with the app; {@link #NO_DETECTION} is reported as well. */
        ENGINE_STOPPED(R.string.problem_engine_stopped),
        /** Neither accessibility nor usage access: app switches are invisible. */
        NO_DETECTION(R.string.problem_no_detection),
        NO_OVERLAY(R.string.problem_no_overlay),
        SERVICE_STOPPED(R.string.problem_service_stopped);

        final int message;

        Problem(int message) {
            this.message = message;
        }
    }

    private ProtectionHealth() {
    }

    static Set<Problem> check(Context context) {
        Set<Problem> problems = EnumSet.noneOf(Problem.class);
        if (!AppLockSettings.hasPin(context)) {
            problems.add(Problem.NO_PIN);
        }
        if (!AppLockSettings.isProtectionEnabled(context)) {
            problems.add(Problem.PROTECTION_OFF);
        } else if (!AppLockService.isRunning()) {
            problems.add(Problem.SERVICE_STOPPED);
        }
        boolean accessibility = AppLockSettings.isAccessibilityEngineEnabled(context)
                && AppLockAccessibilityService.isServiceConnected();
        if (!accessibility && !ForegroundDetector.hasPermission(context)) {
            problems.add(Problem.NO_DETECTION);
            if (AccessibilitySwitch.isOn(context)) {
                problems.add(Problem.ENGINE_STOPPED);
            }
        }
        if (!Settings.canDrawOverlays(context)) {
            problems.add(Problem.NO_OVERLAY);
        }
        return problems;
    }

    /** Warns the owner when protection is meant to be on but cannot work; clears the warning after. */
    static void notifyOwner(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        Set<Problem> problems = check(context);
        if (AppLockSettings.getLockedApps(context).isEmpty() || problems.isEmpty()
                || problems.contains(Problem.PROTECTION_OFF)) {
            manager.cancel(Notifications.ID_HEALTH);
            return;
        }
        String reason = context.getString(problems.iterator().next().message);
        manager.notify(Notifications.ID_HEALTH,
                new NotificationCompat.Builder(context, Notifications.alertChannel(context))
                        .setSmallIcon(R.drawable.ic_lock)
                        .setContentTitle(context.getString(R.string.health_title))
                        .setContentText(reason)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(reason))
                        .setContentIntent(PendingIntent.getActivity(context, 1,
                                new Intent(context, MainActivity.class)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                PendingIntent.FLAG_IMMUTABLE))
                        .setOnlyAlertOnce(true)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .build());
    }
}
