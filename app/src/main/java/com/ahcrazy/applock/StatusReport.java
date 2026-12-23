package com.ahcrazy.applock;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.os.PowerManager;

import java.util.Date;

/** Plain text about this phone and the state of protection, for reporting a problem. Names no apps. */
final class StatusReport {

    private StatusReport() {
    }

    static String create(Context context) {
        PowerManager power = context.getSystemService(PowerManager.class);
        return "AppLock " + AppUpdater.getCurrentVersionName(context)
                + "\nAndroid " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + "\nPhone: " + Build.MANUFACTURER + " " + Build.MODEL
                + "\nProblems: " + ProtectionHealth.check(context)
                + "\nAccessibility engine: " + AppLockSettings.isAccessibilityEngineEnabled(context)
                + ", connected: " + AppLockAccessibilityService.isServiceConnected()
                + "\nUsage access: " + ForegroundDetector.hasPermission(context)
                + "\nService running: " + AppLockService.isRunning()
                + "\nLast stopped: " + lastExit(context)
                + "\nBattery exemption: "
                + (power != null && power.isIgnoringBatteryOptimizations(context.getPackageName()))
                + "\nDevice admin: " + AppLockDeviceAdminReceiver.isAdminActive(context)
                + ", device owner: " + OwnerMode.isActive(context)
                + "\nFingerprint allowed: " + AppLockSettings.isBiometricEnabled(context)
                + "\nGuard settings: " + AppLockSettings.isAntiTamperEnabled(context)
                + "\nHide notifications: " + AppLockSettings.isHideNotificationsEnabled(context)
                + ", access: " + NotificationHider.hasPermission(context)
                + "\nHide in open apps: " + AppLockSettings.isHideInRecentsEnabled(context)
                + ", last seen: " + RecentsGuard.lastResult()
                + "\nLocking hours: " + AppLockSettings.getSchedule(context).enabled
                + "\nLocked apps: " + AppLockSettings.getLockedApps(context).size();
    }

    /** Why AppLock last ended, in Android's own words: shows what a phone does to it. */
    private static String lastExit(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return "unknown";
        }
        StringBuilder text = new StringBuilder();
        for (ApplicationExitInfo exit : context.getSystemService(ActivityManager.class)
                .getHistoricalProcessExitReasons(null, 0, 3)) {
            text.append("\n  ").append(new Date(exit.getTimestamp())).append(", reason ")
                    .append(exit.getReason()).append(", ").append(exit.getDescription());
        }
        return text.length() == 0 ? "never" : text.toString();
    }
}
