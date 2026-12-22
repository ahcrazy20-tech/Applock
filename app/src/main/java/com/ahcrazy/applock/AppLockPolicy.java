package com.ahcrazy.applock;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Pure (Android-free) helpers for the "should this app be locked right now?" decision and the
 * anti-tamper protected system package list.
 *
 * Keeping this logic out of Android services makes it unit testable on the JVM, so the lock/unlock
 * rules are pinned down by tests instead of only being verified by hand on a phone.
 */
public final class AppLockPolicy {

    /**
     * System packages that allow force-stopping, uninstalling, or revoking permissions from
     * AppLock. Protected automatically when anti-tamper guard is enabled.
     */
    public static final Set<String> ANTI_TAMPER_PACKAGES;

    static {
        Set<String> set = new HashSet<>();
        set.add("com.android.settings");
        set.add("com.google.android.packageinstaller");
        set.add("com.android.packageinstaller");
        set.add("com.samsung.android.packageinstaller");
        // Samsung splits these screens out of the Settings app.
        set.add("com.samsung.accessibility");
        set.add("com.samsung.android.lool");
        set.add("com.samsung.android.sm");
        set.add("com.miui.securitycenter");
        set.add("com.coloros.safecenter");
        set.add("com.oplus.safecenter");
        set.add("com.iqoo.secure");
        ANTI_TAMPER_PACKAGES = Collections.unmodifiableSet(set);
    }

    private AppLockPolicy() {
        // no instances
    }

    /** True when {@code packageName} is a sensitive system package guarded by anti-tamper. */
    public static boolean isAntiTamperPackage(String packageName) {
        return packageName != null && ANTI_TAMPER_PACKAGES.contains(packageName);
    }

    /**
     * True when {@code packageName} is protected either by the user's selected list or by the
     * anti-tamper guard.
     */
    public static boolean isProtectedPackage(Set<String> lockedApps, String packageName,
                                             String ownPackage, boolean antiTamperEnabled) {
        if (packageName == null || packageName.isEmpty() || packageName.equals(ownPackage)) {
            return false;
        }
        if (antiTamperEnabled && isAntiTamperPackage(packageName)) {
            return true;
        }
        return lockedApps != null && lockedApps.contains(packageName);
    }
}
