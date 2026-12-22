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

    /**
     * True when the app currently in the foreground must be covered by the lock screen.
     *
     * @param lockedApps        packages the user selected in AppSelectionActivity (may be null)
     * @param foregroundPackage package of the app currently in the foreground (may be null/empty)
     * @param ownPackage        AppLock's own package name, which must never lock itself
     */
    public static boolean shouldLock(Set<String> lockedApps, String foregroundPackage, String ownPackage) {
        return shouldLock(lockedApps, foregroundPackage, ownPackage, null);
    }

    /**
     * Same as {@link #shouldLock(Set, String, String)} but also honours the package the user has
     * already authenticated for.
     *
     * @param unlockedPackage package the user just unlocked; it stays unlocked until the foreground
     *                        moves to a different app (see {@link #shouldClearUnlock})
     */
    public static boolean shouldLock(Set<String> lockedApps, String foregroundPackage, String ownPackage,
                                     String unlockedPackage) {
        if (foregroundPackage == null || foregroundPackage.isEmpty()) {
            return false;
        }
        if (foregroundPackage.equals(ownPackage)) {
            return false;
        }
        if (foregroundPackage.equals(unlockedPackage)) {
            return false;
        }
        if (lockedApps == null || lockedApps.isEmpty()) {
            return false;
        }
        return lockedApps.contains(foregroundPackage);
    }

    /**
     * True when the "already unlocked" package must be forgotten because the user moved on to a
     * different app. The lock screen itself (our own package) does not count as moving on.
     */
    public static boolean shouldClearUnlock(String foregroundPackage, String ownPackage, String unlockedPackage) {
        if (unlockedPackage == null || foregroundPackage == null || foregroundPackage.isEmpty()) {
            return false;
        }
        if (foregroundPackage.equals(ownPackage)) {
            return false;
        }
        return !foregroundPackage.equals(unlockedPackage);
    }

    /**
     * True when the foreground app changed since the last monitor tick, so the lock screen is
     * shown once per app switch instead of being re-launched on every tick.
     */
    public static boolean isNewForeground(String foregroundPackage, String lastPackage) {
        return foregroundPackage != null && !foregroundPackage.equals(lastPackage);
    }
}
