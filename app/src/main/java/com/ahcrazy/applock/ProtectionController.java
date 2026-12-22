package com.ahcrazy.applock;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.core.content.ContextCompat;

/** Keeps the protection setting and the monitoring service in step. */
final class ProtectionController {

    private static final String TAG = "ProtectionController";

    private ProtectionController() {
    }

    static boolean setEnabled(Context context, boolean enabled) {
        AppLockSettings.setProtectionEnabled(context, enabled);
        if (enabled) {
            return startService(context);
        }
        HealthReceiver.cancel(context);
        ReviveReceiver.cancel(context);
        context.stopService(new Intent(context, AppLockService.class));
        return true;
    }

    /** Starts the service when protection is on. Returns false when Android refused to start it. */
    static boolean startIfEnabled(Context context) {
        return !AppLockSettings.isProtectionEnabled(context) || startService(context);
    }

    private static boolean startService(Context context) {
        HealthReceiver.schedule(context);
        try {
            ContextCompat.startForegroundService(context, new Intent(context, AppLockService.class));
            return true;
        } catch (RuntimeException e) {
            Log.e(TAG, "The monitoring service could not be started", e);
            return false;
        }
    }
}
