package com.ahcrazy.applock;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Pure (Android-free) state machine managing {@code LOCKED -> PENDING_AUTH -> UNLOCKED} transitions
 * for protected apps.
 *
 * Crucially, launching the lock screen transitions an app to {@link LockState#PENDING_AUTH}, never
 * {@link LockState#UNLOCKED}. An app only becomes unlocked when {@link #markAuthenticated} is
 * explicitly invoked after credential verification succeeds, completely eliminating the 5-failure
 * bypass.
 */
public final class LockStateManager {

    public enum LockState {
        LOCKED,
        PENDING_AUTH,
        UNLOCKED
    }

    private static final LockStateManager INSTANCE = new LockStateManager();

    /** How long a requested lock screen may take to appear before it is requested again. */
    static final long PENDING_TIMEOUT_MS = 2_000L;
    /** Time for the launcher to come up after the user backs out of the lock screen. */
    static final long LEAVING_GRACE_MS = 800L;

    private String pendingPackage = null;
    private long pendingSinceMs = 0L;
    private boolean lockScreenVisible = false;
    private String leavingPackage = null;
    private long leavingUntilMs = 0L;
    private long systemScreensUntilMs = 0L;
    private String activeForegroundPackage = null;
    /** Package -> monotonic elapsedRealtime() timestamp when the user left that unlocked app. */
    private final Map<String, Long> unlockedSinceExitMs = new HashMap<>();
    /** Package currently unlocked and in the foreground. */
    private String activeUnlockedPackage = null;

    public static LockStateManager getInstance() {
        return INSTANCE;
    }

    public LockStateManager() {
    }

    public synchronized LockState getState(String packageName, long nowElapsedMs, long relockTimeoutMs) {
        if (packageName == null || packageName.isEmpty()) {
            return LockState.LOCKED;
        }
        if (nowElapsedMs < systemScreensUntilMs && AppLockPolicy.isAntiTamperPackage(packageName)) {
            return LockState.UNLOCKED;
        }
        if (packageName.equals(pendingPackage)) {
            // A lock screen that never appeared, or that went away, must not keep the app open.
            if (lockScreenVisible || nowElapsedMs - pendingSinceMs < PENDING_TIMEOUT_MS) {
                return LockState.PENDING_AUTH;
            }
            pendingPackage = null;
        }
        if (packageName.equals(leavingPackage)) {
            if (nowElapsedMs < leavingUntilMs) {
                return LockState.PENDING_AUTH;
            }
            leavingPackage = null;
        }
        if (packageName.equals(activeUnlockedPackage)) {
            return LockState.UNLOCKED;
        }
        Long exitTimeMs = unlockedSinceExitMs.get(packageName);
        if (exitTimeMs != null) {
            if (relockTimeoutMs < 0L) {
                // Until screen off.
                return LockState.UNLOCKED;
            }
            if (relockTimeoutMs > 0L && (nowElapsedMs - exitTimeMs) < relockTimeoutMs) {
                return LockState.UNLOCKED;
            }
            unlockedSinceExitMs.remove(packageName);
        }
        return LockState.LOCKED;
    }

    /**
     * Evaluates whether the lock screen must be shown for {@code foregroundPackage} right now.
     * Calling this never marks the app as unlocked; callers should call {@link #markPendingAuth}
     * right before starting the unlock prompt.
     */
    public synchronized boolean shouldPromptLock(Set<String> lockedApps,
                                                 String foregroundPackage,
                                                 String ownPackage,
                                                 boolean antiTamperEnabled,
                                                 long nowElapsedMs,
                                                 long relockTimeoutMs) {
        if (foregroundPackage == null || foregroundPackage.isEmpty()) {
            return false;
        }
        if (foregroundPackage.equals(ownPackage)) {
            return false;
        }

        // Handle moving away from a previously unlocked app.
        if (activeUnlockedPackage != null && !activeUnlockedPackage.equals(foregroundPackage)) {
            // Whether this still counts on return depends on that app's own relock delay.
            unlockedSinceExitMs.put(activeUnlockedPackage, nowElapsedMs);
            activeUnlockedPackage = null;
        }

        // Clear stale pending state if the user navigated to a different app.
        if (pendingPackage != null && !pendingPackage.equals(foregroundPackage)) {
            pendingPackage = null;
        }

        activeForegroundPackage = foregroundPackage;

        if (!AppLockPolicy.isProtectedPackage(lockedApps, foregroundPackage, ownPackage, antiTamperEnabled)) {
            return false;
        }

        LockState state = getState(foregroundPackage, nowElapsedMs, relockTimeoutMs);
        if (state == LockState.UNLOCKED) {
            // Bring back as active foreground unlocked app and clear its exit timer.
            unlockedSinceExitMs.remove(foregroundPackage);
            if (nowElapsedMs >= systemScreensUntilMs || !AppLockPolicy.isAntiTamperPackage(foregroundPackage)) {
                activeUnlockedPackage = foregroundPackage;
            }
            return false;
        }
        return state == LockState.LOCKED;
    }

    /** Marks {@code packageName} as awaiting authentication without unlocking it. */
    public synchronized void markPendingAuth(String packageName, long nowElapsedMs) {
        if (packageName != null && !packageName.isEmpty()) {
            pendingPackage = packageName;
            pendingSinceMs = nowElapsedMs;
        }
    }

    /** Marks {@code packageName} as authenticated after biometric or PIN verification succeeded. */
    public synchronized void markAuthenticated(String packageName, long nowElapsedMs) {
        if (packageName == null || packageName.isEmpty()) {
            return;
        }
        if (packageName.equals(pendingPackage)) {
            pendingPackage = null;
        }
        leavingPackage = null;
        unlockedSinceExitMs.remove(packageName);
        activeUnlockedPackage = packageName;
        activeForegroundPackage = packageName;
    }

    /**
     * Cancels a pending authentication (Back, Cancel, or Cooldown lockout).
     * Leaves the app strictly {@link LockState#LOCKED}.
     */
    public synchronized void cancelAuthentication(String packageName) {
        if (packageName == null || packageName.equals(pendingPackage)) {
            pendingPackage = null;
        }
        if (packageName != null && packageName.equals(activeUnlockedPackage)) {
            activeUnlockedPackage = null;
        }
    }

    /** Reported by the lock screen itself, so {@link LockState#PENDING_AUTH} lasts while it shows. */
    public synchronized void setLockScreenVisible(boolean visible) {
        lockScreenVisible = visible;
    }

    public synchronized boolean isLockScreenVisible() {
        return lockScreenVisible;
    }

    /**
     * Lets the owner, who just entered the PIN, use the guarded system screens until
     * {@code untilElapsedMs} or until the screen turns off.
     */
    public synchronized void allowSystemScreens(long untilElapsedMs) {
        systemScreensUntilMs = untilElapsedMs;
    }

    /** The user backed out of the lock screen and is on the way Home; the app stays locked. */
    public synchronized void cancelAndLeave(String packageName, long nowElapsedMs) {
        cancelAuthentication(packageName);
        leavingPackage = packageName;
        leavingUntilMs = nowElapsedMs + LEAVING_GRACE_MS;
    }

    /** Global relock triggered when the screen turns off. */
    public synchronized void onScreenOff() {
        pendingPackage = null;
        systemScreensUntilMs = 0L;
        activeUnlockedPackage = null;
        activeForegroundPackage = null;
        unlockedSinceExitMs.clear();
    }

    public synchronized String getPendingPackage() {
        return pendingPackage;
    }

    public synchronized String getActiveUnlockedPackage() {
        return activeUnlockedPackage;
    }

    public synchronized String getActiveForegroundPackage() {
        return activeForegroundPackage;
    }
}
