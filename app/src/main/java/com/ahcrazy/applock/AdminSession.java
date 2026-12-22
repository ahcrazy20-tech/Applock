package com.ahcrazy.applock;

import android.os.SystemClock;

/**
 * Remembers that the PIN was just entered for AppLock's own screens. The session ends as soon as
 * none of them is visible, so leaving the app and coming back always asks for the PIN again.
 */
final class AdminSession {

    /** Time allowed between entering the PIN and the first protected screen appearing. */
    static final long START_WINDOW_MS = 10_000L;
    private static final long PICKER_MS = 2 * 60 * 1000L;

    private static boolean granted;
    private static long grantedAtMs;
    private static long keepUntilMs;
    private static int visibleScreens;

    private AdminSession() {
    }

    static void grant() {
        grant(SystemClock.elapsedRealtime());
    }

    static boolean isActive() {
        return isActive(SystemClock.elapsedRealtime());
    }

    static synchronized void grant(long nowMs) {
        granted = true;
        grantedAtMs = nowMs;
    }

    static synchronized boolean isActive(long nowMs) {
        return granted && (visibleScreens > 0 || nowMs - grantedAtMs < START_WINDOW_MS
                || nowMs < keepUntilMs);
    }

    /** Survives a trip to Android's file picker, for at most {@link #PICKER_MS}. */
    static synchronized void keepForPicker() {
        keepUntilMs = SystemClock.elapsedRealtime() + PICKER_MS;
    }

    static synchronized void onScreenStarted() {
        visibleScreens++;
        keepUntilMs = 0L;
    }

    static synchronized void onScreenStopped(boolean recreating) {
        visibleScreens = Math.max(0, visibleScreens - 1);
        if (visibleScreens == 0) {
            if (recreating) {
                grantedAtMs = SystemClock.elapsedRealtime();
            } else if (SystemClock.elapsedRealtime() >= keepUntilMs) {
                granted = false;
            }
        }
    }

    static synchronized void end() {
        granted = false;
        keepUntilMs = 0L;
        visibleScreens = 0;
    }
}
