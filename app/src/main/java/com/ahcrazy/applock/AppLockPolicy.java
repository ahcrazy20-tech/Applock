package com.ahcrazy.applock;

import java.util.Set;

/**
 * Pure (Android-free) helpers for the "should this app be locked right now?" decision.
 *
 * Keeping this logic out of {@link AppLockService} makes it unit testable on the JVM, so the
 * lock/unlock rules are pinned down by tests instead of only being verified by hand on a phone.
 */
public final class AppLockPolicy {

    private AppLockPolicy() {
        // no instances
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
