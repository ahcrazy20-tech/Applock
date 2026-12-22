package com.ahcrazy.applock;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;

/** Finds the app in front from usage events; needs the Usage Access permission. */
final class ForegroundDetector {

    /** First look back far enough to find an app that has been open for a while. */
    private static final long FIRST_WINDOW_MS = 60 * 60 * 1000L;
    private static final long OVERLAP_MS = 5_000L;

    private final Context context;
    private String lastKnown;
    private long lastQueryMs;

    ForegroundDetector(Context context) {
        this.context = context.getApplicationContext();
    }

    static boolean hasPermission(Context context) {
        AppOpsManager appOps = context.getSystemService(AppOpsManager.class);
        return appOps != null && appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), context.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    /** Returns the package in front, or null when it is unknown. */
    synchronized String current() {
        UsageStatsManager usage = context.getSystemService(UsageStatsManager.class);
        if (usage == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        long from = lastKnown == null || lastQueryMs > now
                ? now - FIRST_WINDOW_MS : Math.max(lastQueryMs - OVERLAP_MS, now - FIRST_WINDOW_MS);
        UsageEvents events;
        try {
            events = usage.queryEvents(from, now);
        } catch (RuntimeException e) {
            return lastKnown;
        }
        lastQueryMs = now;
        if (events == null) {
            return lastKnown;
        }
        UsageEvents.Event event = new UsageEvents.Event();
        long latest = 0L;
        while (events.getNextEvent(event)) {
            if (isResumed(event) && event.getTimeStamp() >= latest) {
                latest = event.getTimeStamp();
                lastKnown = event.getPackageName();
            }
        }
        return lastKnown;
    }

    @SuppressWarnings("deprecation") // Same value as ACTIVITY_RESUMED, which needs API 29.
    private static boolean isResumed(UsageEvents.Event event) {
        return event.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND;
    }
}
