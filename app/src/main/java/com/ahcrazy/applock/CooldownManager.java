package com.ahcrazy.applock;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Counts failed authentication attempts and enforces an exponential cooldown.
 *
 * <p>The deadline uses {@link SystemClock#elapsedRealtime()}, so changing the wall clock does not
 * shorten it. That clock restarts at zero on reboot; the cooldown then starts again in full rather
 * than being forgotten, so restarting the phone is never faster than waiting.
 */
@SuppressLint("ApplySharedPref") // A failure must be on disk before the next attempt is allowed.
public final class CooldownManager {

    public static final int MAX_FAILED_ATTEMPTS = 5;

    /** Cooldown per cycle: 30s, 60s, 5m, then 15m for every later cycle. */
    static final long[] BACKOFF_STEPS_MS = {30_000L, 60_000L, 300_000L, 900_000L};

    private static final String KEY_FAILED_ATTEMPTS = "failed_attempts";
    private static final String KEY_UNTIL_ELAPSED = "cooldown_until_elapsed";
    private static final String KEY_DURATION = "cooldown_duration";
    private static final String KEY_CYCLE = "cooldown_cycle";
    private static final String KEY_BOOT_COUNT = "cooldown_boot_count";

    private CooldownManager() {
    }

    /** Returns the cooldown duration in milliseconds for a 0-based cycle index. */
    public static long getCooldownDurationMs(int cycleIndex) {
        return BACKOFF_STEPS_MS[Math.max(0, Math.min(cycleIndex, BACKOFF_STEPS_MS.length - 1))];
    }

    /**
     * The deadline that applies now, given the stored one. After a reboot, or when the stored
     * deadline is further away than the cooldown can be, the full duration starts again.
     */
    static long resolveDeadline(long nowMs, long storedUntilMs, long durationMs,
                                int currentBoot, int storedBoot) {
        if (storedUntilMs <= 0L) {
            return 0L;
        }
        if (currentBoot != storedBoot || storedUntilMs - nowMs > durationMs) {
            return nowMs + durationMs;
        }
        return storedUntilMs;
    }

    static long remainingSeconds(long nowMs, long untilMs) {
        return untilMs <= nowMs ? 0L : (untilMs - nowMs + 999L) / 1000L;
    }

    public static boolean isUnderCooldown(Context context) {
        return getRemainingSeconds(context) > 0L;
    }

    public static synchronized long getRemainingSeconds(Context context) {
        SharedPreferences prefs = AppLockSettings.securityPrefs(context);
        long stored = prefs.getLong(KEY_UNTIL_ELAPSED, 0L);
        if (stored <= 0L) {
            return 0L;
        }
        long now = SystemClock.elapsedRealtime();
        int boot = getBootCount(context);
        long until = resolveDeadline(now, stored,
                prefs.getLong(KEY_DURATION, BACKOFF_STEPS_MS[0]), boot, prefs.getInt(KEY_BOOT_COUNT, -1));
        if (until <= now) {
            prefs.edit().remove(KEY_UNTIL_ELAPSED).commit();
            return 0L;
        }
        if (until != stored) {
            prefs.edit().putLong(KEY_UNTIL_ELAPSED, until).putInt(KEY_BOOT_COUNT, boot).commit();
        }
        return remainingSeconds(now, until);
    }

    /** Records one failed attempt and returns how many were made in this cycle. */
    public static synchronized int recordFailure(Context context) {
        SharedPreferences prefs = AppLockSettings.securityPrefs(context);
        int failures = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1;
        SharedPreferences.Editor editor = prefs.edit();
        if (failures >= MAX_FAILED_ATTEMPTS) {
            int cycle = prefs.getInt(KEY_CYCLE, 0);
            long duration = getCooldownDurationMs(cycle);
            editor.putLong(KEY_UNTIL_ELAPSED, SystemClock.elapsedRealtime() + duration)
                    .putLong(KEY_DURATION, duration)
                    .putInt(KEY_BOOT_COUNT, getBootCount(context))
                    .putInt(KEY_CYCLE, cycle + 1)
                    .putInt(KEY_FAILED_ATTEMPTS, 0);
        } else {
            editor.putInt(KEY_FAILED_ATTEMPTS, failures);
        }
        editor.commit();
        return failures;
    }

    public static synchronized void reset(Context context) {
        AppLockSettings.securityPrefs(context).edit()
                .remove(KEY_FAILED_ATTEMPTS)
                .remove(KEY_UNTIL_ELAPSED)
                .remove(KEY_DURATION)
                .remove(KEY_CYCLE)
                .remove(KEY_BOOT_COUNT)
                .commit();
    }

    private static int getBootCount(Context context) {
        return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }
}
