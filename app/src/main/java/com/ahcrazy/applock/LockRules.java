package com.ahcrazy.applock;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.Set;

/** Immutable copy of the settings both lock engines need, so hot paths never read storage. */
final class LockRules {

    final boolean protectionEnabled;
    final boolean accessibilityEngineEnabled;
    final boolean antiTamperEnabled;
    final long relockTimeoutMs;
    final Set<String> lockedApps;

    private LockRules(Context context) {
        protectionEnabled = AppLockSettings.isProtectionEnabled(context);
        accessibilityEngineEnabled = AppLockSettings.isAccessibilityEngineEnabled(context);
        // Without a PIN this would only stop the owner from finishing the setup in Settings.
        antiTamperEnabled = AppLockSettings.isAntiTamperEnabled(context) && AppLockSettings.hasPin(context);
        relockTimeoutMs = AppLockSettings.getRelockTimeoutMs(context);
        lockedApps = Collections.unmodifiableSet(AppLockSettings.getLockedApps(context));
    }

    static LockRules load(Context context) {
        return new LockRules(context);
    }

    boolean protects(String packageName, String ownPackage) {
        return protectionEnabled
                && AppLockPolicy.isProtectedPackage(lockedApps, packageName, ownPackage, antiTamperEnabled);
    }

    /** Keeps {@link #current} in step with the settings until {@link #stop}. */
    static final class Watcher {
        private final Context context;
        private final SharedPreferences.OnSharedPreferenceChangeListener listener;
        private volatile LockRules current;

        Watcher(Context context) {
            this.context = context.getApplicationContext();
            current = load(this.context);
            // Kept in a field: SharedPreferences only holds listeners weakly.
            listener = (prefs, key) -> current = load(this.context);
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
