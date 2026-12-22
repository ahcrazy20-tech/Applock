package com.ahcrazy.applock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Restarts AppLockService automatically upon device boot, quick boot, direct boot unlock, or
 * in-place app update ({@code ACTION_MY_PACKAGE_REPLACED}) if protection is enabled.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        boolean shouldRestart = Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action);

        if (!shouldRestart) {
            return;
        }
        try {
            if (AppLockSettings.isProtectionEnabled(context)) {
                Intent serviceIntent = new Intent(context, AppLockService.class);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent);
                } else {
                    context.startService(serviceIntent);
                }
            }
        } catch (Exception ignored) {
        }
    }
}
