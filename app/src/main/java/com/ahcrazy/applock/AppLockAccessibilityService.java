package com.ahcrazy.applock;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Event-driven, zero-polling foreground detector powered by {@link AccessibilityService}.
 *
 * Fires instantaneously when a window state changes (&lt;30ms) with virtually zero battery impact:
 * no periodic timer, no UsageStatsManager queries, and no disk reads on hot events (locked apps
 * and settings are cached in memory and updated via {@link SharedPreferences.OnSharedPreferenceChangeListener}).
 */
public class AppLockAccessibilityService extends AccessibilityService {

    private static volatile boolean connected = false;

    private volatile Set<String> cachedLockedApps = Collections.emptySet();
    private volatile boolean cachedProtectionEnabled = true;
    private volatile boolean cachedAntiTamperEnabled = true;
    private volatile boolean cachedEngineEnabled = true;
    private volatile long cachedRelockTimeoutMs = AppLockSettings.RELOCK_IMMEDIATE;

    private String lastHandledPackage = "";
    private BroadcastReceiver screenOffReceiver;
    private SharedPreferences.OnSharedPreferenceChangeListener prefListener;

    /** True while the AccessibilityService is actively connected and ready to intercept apps. */
    public static boolean isServiceConnected() {
        return connected;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        connected = true;
        refreshCache();

        SharedPreferences prefs = AppLockSettings.prefs(this);
        prefListener = (sharedPreferences, key) -> refreshCache();
        prefs.registerOnSharedPreferenceChangeListener(prefListener);

        screenOffReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null && Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                    LockStateManager.getInstance().onScreenOff();
                    lastHandledPackage = "";
                }
            }
        };
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenOffReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screenOffReceiver, filter);
        }
    }

    private void refreshCache() {
        cachedProtectionEnabled = AppLockSettings.isProtectionEnabled(this);
        cachedAntiTamperEnabled = AppLockSettings.isAntiTamperEnabled(this);
        cachedEngineEnabled = AppLockSettings.isAccessibilityEngineEnabled(this);
        cachedRelockTimeoutMs = AppLockSettings.getRelockTimeoutMs(this);
        cachedLockedApps = Collections.unmodifiableSet(new HashSet<>(AppLockSettings.getLockedApps(this)));
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        if (!cachedProtectionEnabled || !cachedEngineEnabled) {
            return;
        }
        CharSequence pkgSeq = event.getPackageName();
        if (pkgSeq == null) {
            return;
        }
        String pkg = pkgSeq.toString();
        if (pkg.isEmpty() || pkg.equals(getPackageName())) {
            return;
        }
        // Ignore transient system UI overlays (status bar / volume panel / keyboard) unless it's
        // one of the guarded anti-tamper packages.
        if (isIgnoredSystemPackage(pkg)) {
            return;
        }

        long nowElapsedMs = SystemClock.elapsedRealtime();
        LockStateManager stateManager = LockStateManager.getInstance();
        if (stateManager.shouldPromptLock(cachedLockedApps, pkg, getPackageName(),
                cachedAntiTamperEnabled, nowElapsedMs, cachedRelockTimeoutMs)) {
            if (!pkg.equals(lastHandledPackage)
                    || stateManager.getPendingPackage() == null) {
                lastHandledPackage = pkg;
                stateManager.markPendingAuth(pkg);
                if (!LockScreenLauncher.launch(this, pkg)) {
                    stateManager.cancelAuthentication(pkg);
                }
            }
        } else {
            lastHandledPackage = pkg;
        }
    }

    private boolean isIgnoredSystemPackage(String pkg) {
        return "com.android.systemui".equals(pkg)
                || "android".equals(pkg)
                || pkg.contains("inputmethod")
                || pkg.endsWith(".honeyboard");
    }

    @Override
    public void onInterrupt() {
        // Nothing to interrupt.
    }

    @Override
    public boolean onUnbind(Intent intent) {
        connected = false;
        cleanup();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        connected = false;
        cleanup();
        super.onDestroy();
    }

    private void cleanup() {
        if (prefListener != null) {
            try {
                AppLockSettings.prefs(this).unregisterOnSharedPreferenceChangeListener(prefListener);
            } catch (Exception ignored) {
            }
            prefListener = null;
        }
        if (screenOffReceiver != null) {
            try {
                unregisterReceiver(screenOffReceiver);
            } catch (Exception ignored) {
            }
            screenOffReceiver = null;
        }
    }
}
