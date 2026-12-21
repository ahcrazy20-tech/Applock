package com.ahcrazy.applock;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Tracks failed authentication attempts across activity recreation and enforces a cooldown period
 * after repeated failures to prevent brute force bypass attempts.
 */
public final class CooldownManager {

    public static final int MAX_FAILED_ATTEMPTS = 5;
    public static final long COOLDOWN_DURATION_MS = 30_000L; // 30 seconds

    private static final String PREF_NAME = "applock_security_prefs";
    private static final String KEY_FAILED_ATTEMPTS = "failed_attempts";
    private static final String KEY_COOLDOWN_UNTIL = "cooldown_until";

    private CooldownManager() {
        // no instances
    }

    public static boolean isUnderCooldown(long currentTimeMs, long cooldownUntilMs) {
        return currentTimeMs < cooldownUntilMs;
    }

    public static long getRemainingSeconds(long currentTimeMs, long cooldownUntilMs) {
        if (currentTimeMs >= cooldownUntilMs) {
            return 0L;
        }
        return (cooldownUntilMs - currentTimeMs + 999L) / 1000L;
    }

    public static boolean shouldTriggerCooldown(int failedAttempts) {
        return failedAttempts >= MAX_FAILED_ATTEMPTS;
    }

    public static synchronized int recordFailure(Context context, long currentTimeMs) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        int failures = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1;
        SharedPreferences.Editor editor = prefs.edit();
        editor.putInt(KEY_FAILED_ATTEMPTS, failures);
        if (shouldTriggerCooldown(failures)) {
            editor.putLong(KEY_COOLDOWN_UNTIL, currentTimeMs + COOLDOWN_DURATION_MS);
            editor.putInt(KEY_FAILED_ATTEMPTS, 0); // Reset failures counter for next cycle
        }
        editor.apply();
        return failures;
    }

    public static synchronized long getCooldownUntil(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return prefs.getLong(KEY_COOLDOWN_UNTIL, 0L);
    }

    public static synchronized void reset(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_COOLDOWN_UNTIL, 0L)
                .apply();
    }
}
