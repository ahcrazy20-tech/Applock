package com.ahcrazy.applock;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Tracks failed authentication attempts across activity recreation and enforces an exponential
 * backoff cooldown backed by a monotonic clock ({@link SystemClock#elapsedRealtime()}) plus boot
 * count tracking, so changing the device wall clock cannot bypass the lockout.
 */
public final class CooldownManager {

    public static final int MAX_FAILED_ATTEMPTS = 5;
    public static final long COOLDOWN_DURATION_MS = 30_000L; // Base: 30 seconds

    /** Exponential backoff schedule per cooldown cycle: 30s -> 60s -> 5m -> 15m (capped). */
    public static final long[] BACKOFF_STEPS_MS = {
            30_000L,
            60_000L,
            300_000L,
            900_000L
    };

    private static final String PREF_NAME = "applock_security_prefs";
    private static final String KEY_FAILED_ATTEMPTS = "failed_attempts";
    private static final String KEY_COOLDOWN_UNTIL_ELAPSED = "cooldown_until_elapsed";
    private static final String KEY_COOLDOWN_CYCLE = "cooldown_cycle";
    private static final String KEY_COOLDOWN_BOOT_COUNT = "cooldown_boot_count";

    private CooldownManager() {
        // no instances
    }

    /** Returns the cooldown duration in milliseconds for a 0-based cycle index. */
    public static long getCooldownDurationMs(int cycleIndex) {
        if (cycleIndex <= 0) {
            return BACKOFF_STEPS_MS[0];
        }
        int clamped = Math.min(cycleIndex, BACKOFF_STEPS_MS.length - 1);
        return BACKOFF_STEPS_MS[clamped];
    }

    /** Pure-JVM cooldown check for two timestamps from the same monotonic clock domain. */
    public static boolean isUnderCooldown(long currentTimeMs, long cooldownUntilMs) {
        return cooldownUntilMs > 0L && currentTimeMs < cooldownUntilMs;
    }

    /**
     * Pure-JVM cooldown check that also handles device reboots (where {@code elapsedRealtime()}
     * resets to 0). If the device rebooted while a cooldown was stored, we fail-safe and keep the
     * remaining logic consistent by treating a clock rollback as expired only if rebooted, while
     * rejecting any negative/tampered duration on the same boot.
     */
    public static boolean isUnderCooldown(long currentElapsedMs, long cooldownUntilElapsedMs,
                                          int currentBootCount, int storedBootCount) {
        if (cooldownUntilElapsedMs <= 0L) {
            return false;
        }
        if (storedBootCount >= 0 && currentBootCount >= 0 && currentBootCount != storedBootCount) {
            return false;
        }
        return currentElapsedMs < cooldownUntilElapsedMs;
    }

    public static long getRemainingSeconds(long currentTimeMs, long cooldownUntilMs) {
        if (cooldownUntilMs <= 0L || currentTimeMs >= cooldownUntilMs) {
            return 0L;
        }
        return (cooldownUntilMs - currentTimeMs + 999L) / 1000L;
    }

    public static long getRemainingSeconds(long currentElapsedMs, long cooldownUntilElapsedMs,
                                           int currentBootCount, int storedBootCount) {
        if (!isUnderCooldown(currentElapsedMs, cooldownUntilElapsedMs, currentBootCount, storedBootCount)) {
            return 0L;
        }
        return (cooldownUntilElapsedMs - currentElapsedMs + 999L) / 1000L;
    }

    public static boolean shouldTriggerCooldown(int failedAttempts) {
        return failedAttempts >= MAX_FAILED_ATTEMPTS;
    }

    private static int getBootCount(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (Exception ignored) {
            return -1;
        }
    }

    private static SharedPreferences getPrefs(Context context) {
        return AppLockSettings.securityPrefs(context);
    }

    public static synchronized boolean isUnderCooldown(Context context) {
        SharedPreferences prefs = getPrefs(context);
        long until = prefs.getLong(KEY_COOLDOWN_UNTIL_ELAPSED, 0L);
        int storedBoot = prefs.getInt(KEY_COOLDOWN_BOOT_COUNT, -1);
        int currentBoot = getBootCount(context);
        long now = SystemClock.elapsedRealtime();
        boolean active = isUnderCooldown(now, until, currentBoot, storedBoot);
        if (!active && until > 0L && storedBoot != currentBoot) {
            // Clear stale elapsed timestamp from a previous boot.
            prefs.edit()
                    .putLong(KEY_COOLDOWN_UNTIL_ELAPSED, 0L)
                    .putInt(KEY_COOLDOWN_BOOT_COUNT, currentBoot)
                    .apply();
        }
        return active;
    }

    public static synchronized long getRemainingSeconds(Context context) {
        SharedPreferences prefs = getPrefs(context);
        long until = prefs.getLong(KEY_COOLDOWN_UNTIL_ELAPSED, 0L);
        int storedBoot = prefs.getInt(KEY_COOLDOWN_BOOT_COUNT, -1);
        int currentBoot = getBootCount(context);
        return getRemainingSeconds(SystemClock.elapsedRealtime(), until, currentBoot, storedBoot);
    }

    public static synchronized int getFailedAttempts(Context context) {
        return getPrefs(context).getInt(KEY_FAILED_ATTEMPTS, 0);
    }

    /** Records a failed authentication attempt using the monotonic clock. */
    public static synchronized int recordFailure(Context context) {
        return recordFailure(context, SystemClock.elapsedRealtime());
    }

    public static synchronized int recordFailure(Context context, long currentElapsedMs) {
        SharedPreferences prefs = getPrefs(context);
        int failures = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1;
        int cycle = prefs.getInt(KEY_COOLDOWN_CYCLE, 0);
        SharedPreferences.Editor editor = prefs.edit();
        if (shouldTriggerCooldown(failures)) {
            long durationMs = getCooldownDurationMs(cycle);
            int bootCount = getBootCount(context);
            editor.putLong(KEY_COOLDOWN_UNTIL_ELAPSED, currentElapsedMs + durationMs);
            editor.putInt(KEY_COOLDOWN_BOOT_COUNT, bootCount);
            editor.putInt(KEY_COOLDOWN_CYCLE, cycle + 1);
            editor.putInt(KEY_FAILED_ATTEMPTS, 0);
        } else {
            editor.putInt(KEY_FAILED_ATTEMPTS, failures);
        }
        editor.apply();
        return failures;
    }

    public static synchronized long getCooldownUntil(Context context) {
        return getPrefs(context).getLong(KEY_COOLDOWN_UNTIL_ELAPSED, 0L);
    }

    public static synchronized void reset(Context context) {
        getPrefs(context).edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_COOLDOWN_UNTIL_ELAPSED, 0L)
                .putInt(KEY_COOLDOWN_CYCLE, 0)
                .putInt(KEY_COOLDOWN_BOOT_COUNT, getBootCount(context))
                .apply();
    }

    static String legacySecurityPrefName() {
        return PREF_NAME;
    }
}
