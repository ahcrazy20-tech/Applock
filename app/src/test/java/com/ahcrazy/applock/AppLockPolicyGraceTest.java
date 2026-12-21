package com.ahcrazy.applock;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Tests for the "already unlocked" grace period that stops the lock screen from re-appearing in a
 * loop right after the user authenticated.
 */
public class AppLockPolicyGraceTest {

    private static final String OWN = "com.ahcrazy.applock";
    private static final String LOCKED = "com.example.chat";
    private static final String OTHER_LOCKED = "com.example.mail";

    private Set<String> lockedApps() {
        Set<String> set = new HashSet<>();
        set.add(LOCKED);
        set.add(OTHER_LOCKED);
        return set;
    }

    @Test
    public void unlockedPackageIsNotLockedAgain() {
        assertFalse(AppLockPolicy.shouldLock(lockedApps(), LOCKED, OWN, LOCKED));
    }

    @Test
    public void otherLockedAppIsStillLockedWhileOneIsUnlocked() {
        assertTrue(AppLockPolicy.shouldLock(lockedApps(), OTHER_LOCKED, OWN, LOCKED));
    }

    @Test
    public void lockedAppIsLockedAgainAfterTheUnlockWasCleared() {
        assertTrue(AppLockPolicy.shouldLock(lockedApps(), LOCKED, OWN, null));
    }

    @Test
    public void unlockIsClearedWhenAnotherAppComesToTheForeground() {
        assertTrue(AppLockPolicy.shouldClearUnlock("com.android.launcher", OWN, LOCKED));
        assertTrue(AppLockPolicy.shouldClearUnlock(OTHER_LOCKED, OWN, LOCKED));
    }

    @Test
    public void unlockIsKeptWhileTheLockScreenItselfIsInTheForeground() {
        assertFalse(AppLockPolicy.shouldClearUnlock(OWN, OWN, LOCKED));
        assertFalse(AppLockPolicy.shouldClearUnlock(LOCKED, OWN, LOCKED));
        assertFalse(AppLockPolicy.shouldClearUnlock(null, OWN, LOCKED));
        assertFalse(AppLockPolicy.shouldClearUnlock("com.android.launcher", OWN, null));
    }

    @Test
    public void ownPackageIsNeverLocked() {
        assertFalse(AppLockPolicy.shouldLock(lockedApps(), OWN, OWN, null));
    }
}
