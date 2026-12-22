package com.ahcrazy.applock;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.SystemClock;

/** The step both engines share: decide about the app in front and show the lock screen. */
final class LockEngine {

    private LockEngine() {
    }

    /**
     * Reports {@code packageName} as the app in front and covers it when needed.
     *
     * @return true while the app is protected and not unlocked, so the caller must look again soon
     */
    static boolean enforce(Context context, LockRules rules, String packageName) {
        if (!rules.protectionEnabled || packageName == null) {
            return false;
        }
        LockStateManager state = LockStateManager.getInstance();
        long now = SystemClock.elapsedRealtime();
        String own = context.getPackageName();
        long relockMs = rules.relockTimeoutMs(packageName);
        if (state.shouldPromptLock(rules.lockedAppsNow(), packageName, own, rules.antiTamperEnabled,
                now, relockMs)) {
            state.markPendingAuth(packageName, now);
            if (!LockScreenLauncher.launch(context, packageName)) {
                state.cancelAuthentication(packageName);
            }
            return true;
        }
        return rules.protects(packageName, own)
                && state.getState(packageName, now, relockMs) != LockStateManager.LockState.UNLOCKED;
    }

    /** The phone's own lock screen is showing, so nothing behind it can be used. */
    static boolean isKeyguardShowing(Context context) {
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return keyguard != null && keyguard.isKeyguardLocked();
    }
}
