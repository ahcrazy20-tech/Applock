package com.ahcrazy.applock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Restarts AppLockService automatically upon device boot completed if protection is enabled.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                || "android.intent.action.QUICKBOOT_POWERON".equals(intent.getAction()))) {
            try {
                if (AppLockSettings.isProtectionEnabled(context)) {
                    Intent serviceIntent = new Intent(context, AppLockService.class);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        try {
                            context.startForegroundService(serviceIntent);
                        } catch (Exception ignored) {
                        }
                    } else {
                        try {
                            context.startService(serviceIntent);
                        } catch (Exception ignored) {
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
    }
}
