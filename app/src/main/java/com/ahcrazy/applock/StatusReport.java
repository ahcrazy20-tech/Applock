package com.ahcrazy.applock;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;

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
                + "\nBattery exemption: "
                + (power != null && power.isIgnoringBatteryOptimizations(context.getPackageName()))
                + "\nDevice admin: " + AppLockDeviceAdminReceiver.isAdminActive(context)
                + "\nFingerprint allowed: " + AppLockSettings.isBiometricEnabled(context)
                + "\nGuard settings: " + AppLockSettings.isAntiTamperEnabled(context)
                + "\nHide notifications: " + AppLockSettings.isHideNotificationsEnabled(context)
                + ", access: " + NotificationHider.hasPermission(context)
                + "\nHide in open apps: " + AppLockSettings.isHideInRecentsEnabled(context)
                + ", last seen: " + RecentsGuard.lastResult()
                + "\nLocking hours: " + AppLockSettings.getSchedule(context).enabled
                + "\nLocked apps: " + AppLockSettings.getLockedApps(context).size();
    }
}
