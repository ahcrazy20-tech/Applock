package com.ahcrazy.applock;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Calendar;
import java.util.Collections;
import java.util.Map;
import java.util.Set;

/** Immutable copy of the settings both lock engines need, so hot paths never read storage. */
final class LockRules {

    final boolean protectionEnabled;
    final boolean accessibilityEngineEnabled;
    final boolean antiTamperEnabled;
    final boolean hideNotifications;
    final boolean hideInRecents;
    private final Set<String> lockedApps;
    private final long defaultRelockMs;
    private final Map<String, Long> relockByApp;
    private final LockSchedule schedule;

    private LockRules(Context context) {
        protectionEnabled = AppLockSettings.isProtectionEnabled(context);
        accessibilityEngineEnabled = AppLockSettings.isAccessibilityEngineEnabled(context);
        // Without a PIN this would only stop the owner from finishing the setup in Settings.
        antiTamperEnabled = AppLockSettings.isAntiTamperEnabled(context) && AppLockSettings.hasPin(context);
        hideNotifications = AppLockSettings.isHideNotificationsEnabled(context);
        hideInRecents = AppLockSettings.isHideInRecentsEnabled(context);
        lockedApps = Collections.unmodifiableSet(AppLockSettings.getLockedApps(context));
        defaultRelockMs = AppLockSettings.getRelockTimeoutMs(context);
        relockByApp = AppLockSettings.getRelockByApp(context);
        schedule = AppLockSettings.getSchedule(context);
    }

    static LockRules load(Context context) {
        return new LockRules(context);
    }

    /** Apps the owner chose, or none outside the scheduled hours. */
    Set<String> lockedAppsNow() {
        if (!schedule.enabled) {
            return lockedApps;
        }
        Calendar now = Calendar.getInstance();
        return schedule.isActive(now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE))
                ? lockedApps : Collections.emptySet();
    }

    long relockTimeoutMs(String packageName) {
        Long own = relockByApp.get(packageName);
        return own != null ? own : defaultRelockMs;
    }

    boolean protects(String packageName, String ownPackage) {
        return protectionEnabled
                && AppLockPolicy.isProtectedPackage(lockedAppsNow(), packageName, ownPackage, antiTamperEnabled);
    }

    /** Keeps {@link #current} in step with the settings until {@link #stop}. */
    static final class Watcher {
        private final Context context;
        private final SharedPreferences.OnSharedPreferenceChangeListener listener;
        private volatile LockRules current;

        Watcher(Context context) {
            this(context, () -> { });
        }

        /** @param onChange runs after the rules changed */
        Watcher(Context context, Runnable onChange) {
            this.context = context.getApplicationContext();
            current = load(this.context);
            // Kept in a field: SharedPreferences only holds listeners weakly.
            listener = (prefs, key) -> {
                current = load(this.context);
                onChange.run();
            };
            AppLockSettings.prefs(this.context).registerOnSharedPreferenceChangeListener(listener);
        }

        LockRules get() {
            return current;
        }

        void stop() {
            AppLockSettings.prefs(context).unregisterOnSharedPreferenceChangeListener(listener);
        }
    }
}
