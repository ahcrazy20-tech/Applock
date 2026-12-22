package com.ahcrazy.applock;

import android.content.Context;
import android.content.Intent;

/**
 * Shared helper for launching {@link UnlockActivity} instantaneously without transition animations
 * so locked apps do not flash when switching apps.
 */
public final class LockScreenLauncher {

    private LockScreenLauncher() {
    }

    public static boolean launch(Context context, String lockedPackage) {
        if (context == null || lockedPackage == null || lockedPackage.isEmpty()) {
            return false;
        }
        Intent unlockIntent = new Intent(context, UnlockActivity.class);
        unlockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        unlockIntent.putExtra(UnlockActivity.EXTRA_LOCKED_PACKAGE, lockedPackage);
        try {
            context.startActivity(unlockIntent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
