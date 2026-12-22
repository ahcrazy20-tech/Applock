package com.ahcrazy.applock;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Tells real app switches apart from keyboards, toasts, dialogs and floating windows, which also
 * send window events but do not mean that the user left the app in front.
 */
class WindowClassifier {

    enum Kind {
        /** An activity, or any window of the launcher: the user is in this app now. */
        APP,
        /** Another window of the same package; only counts when that app is in front anyway. */
        AUXILIARY,
        /** Keyboard, toast or system UI: says nothing about the app in front. */
        IGNORED
    }

    private static final long REFRESH_MS = 60_000L;
    private static final int MAX_CACHED = 500;

    private final Context context;
    private final Map<String, Boolean> activities = new HashMap<>();
    private Set<String> keyboards = new HashSet<>();
    private Set<String> launchers = new HashSet<>();
    private long refreshedAtMs = Long.MIN_VALUE / 2;

    WindowClassifier(Context context) {
        this.context = context.getApplicationContext();
    }

    /** Home screen apps, as of the last {@link #classify}. */
    Set<String> launchers() {
        return launchers;
    }

    Kind classify(String packageName, String className) {
        if ("com.android.systemui".equals(packageName) || "android".equals(packageName)
                || className.startsWith("android.widget.Toast")) {
            return Kind.IGNORED;
        }
        refreshIfStale();
        if (keyboards.contains(packageName) && !isActivity(packageName, className)) {
            return Kind.IGNORED;
        }
        if (launchers.contains(packageName) || isActivity(packageName, className)) {
            return Kind.APP;
        }
        return Kind.AUXILIARY;
    }

    private void refreshIfStale() {
        long now = SystemClock.elapsedRealtime();
        if (now - refreshedAtMs < REFRESH_MS) {
            return;
        }
        refreshedAtMs = now;
        keyboards = findKeyboards();
        launchers = findLaunchers();
    }

    private Set<String> findKeyboards() {
        Set<String> packages = new HashSet<>();
        InputMethodManager manager = context.getSystemService(InputMethodManager.class);
        if (manager != null) {
            for (InputMethodInfo info : manager.getEnabledInputMethodList()) {
                packages.add(info.getPackageName());
            }
        }
        return packages;
    }

    private Set<String> findLaunchers() {
        Set<String> packages = new HashSet<>();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo info : context.getPackageManager().queryIntentActivities(home, 0)) {
            packages.add(info.activityInfo.packageName);
        }
        // Android Settings registers a fallback home screen, but it is not a launcher.
        packages.removeAll(AppLockPolicy.ANTI_TAMPER_PACKAGES);
        return packages;
    }

    private boolean isActivity(String packageName, String className) {
        String key = packageName + "/" + className;
        Boolean cached = activities.get(key);
        if (cached == null) {
            if (activities.size() >= MAX_CACHED) {
                activities.clear();
            }
            cached = lookUpActivity(packageName, className);
            activities.put(key, cached);
        }
        return cached;
    }

    private boolean lookUpActivity(String packageName, String className) {
        if (className.isEmpty()) {
            return false;
        }
        try {
            context.getPackageManager().getActivityInfo(new ComponentName(packageName, className),
                    PackageManager.MATCH_DISABLED_COMPONENTS);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}
