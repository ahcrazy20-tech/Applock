package com.ahcrazy.applock;

import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link LockStateManager}, including explicit regression coverage for the
 * 5-failure bypass, relock grace windows, screen-off reset, and anti-tamper protection.
 */
public class LockStateManagerTest {

    private static final String OWN = "com.ahcrazy.applock";
    private static final String CHAT = "com.example.chat";
    private static final String MAIL = "com.example.mail";
    private static final String LAUNCHER = "com.android.launcher";

    private Set<String> locked() {
        Set<String> set = new HashSet<>();
        set.add(CHAT);
        set.add(MAIL);
        return set;
    }

    @Test
    public void pendingAuthNeverUnlocksAppAndCancelRelocksIt() {
        LockStateManager manager = new LockStateManager();
        long t = 10_000L;

        assertTrue(manager.shouldPromptLock(locked(), CHAT, OWN, false, t, AppLockSettings.RELOCK_IMMEDIATE));
        manager.markPendingAuth(CHAT, t);
        assertEquals(LockStateManager.LockState.PENDING_AUTH,
                manager.getState(CHAT, t, AppLockSettings.RELOCK_IMMEDIATE));

        // While PENDING_AUTH, we do not spam launch another prompt.
        assertFalse(manager.shouldPromptLock(locked(), CHAT, OWN, false, t + 100L, AppLockSettings.RELOCK_IMMEDIATE));

        // Regression test for 5-failure bypass: cancelling auth keeps the app LOCKED.
        manager.cancelAuthentication(CHAT);
        assertEquals(LockStateManager.LockState.LOCKED,
                manager.getState(CHAT, t + 200L, AppLockSettings.RELOCK_IMMEDIATE));
        assertTrue(manager.shouldPromptLock(locked(), CHAT, OWN, false, t + 300L, AppLockSettings.RELOCK_IMMEDIATE));
    }

    @Test
    public void markAuthenticatedUnlocksOnlyThatAppUntilLeft() {
        LockStateManager manager = new LockStateManager();
        long t = 10_000L;

        manager.markPendingAuth(CHAT, t);
        manager.markAuthenticated(CHAT, t);
        assertFalse(manager.shouldPromptLock(locked(), CHAT, OWN, false, t + 500L, AppLockSettings.RELOCK_IMMEDIATE));

        // Another locked app still prompts.
        assertTrue(manager.shouldPromptLock(locked(), MAIL, OWN, false, t + 1000L, AppLockSettings.RELOCK_IMMEDIATE));

        // Moving back to CHAT after leaving with IMMEDIATE relock prompts again.
        assertTrue(manager.shouldPromptLock(locked(), CHAT, OWN, false, t + 1500L, AppLockSettings.RELOCK_IMMEDIATE));
    }

    @Test
    public void relockGraceWindowKeepsAppUnlockedWithinTimeout() {
        LockStateManager manager = new LockStateManager();
        long timeout = 30_000L;

        manager.markAuthenticated(CHAT, 1_000L);
        // Leave to launcher at t = 5_000
        assertFalse(manager.shouldPromptLock(locked(), LAUNCHER, OWN, false, 5_000L, timeout));
        // Return within 30s -> stays unlocked
        assertFalse(manager.shouldPromptLock(locked(), CHAT, OWN, false, 20_000L, timeout));
        // Leave again at t = 25_000
        assertFalse(manager.shouldPromptLock(locked(), LAUNCHER, OWN, false, 25_000L, timeout));
        // Return after 30s -> locked again
        assertTrue(manager.shouldPromptLock(locked(), CHAT, OWN, false, 60_000L, timeout));
    }

    @Test
    public void screenOffRelocksEverythingIncludingUntilScreenOffMode() {
        LockStateManager manager = new LockStateManager();
        manager.markAuthenticated(CHAT, 1_000L);
        assertFalse(manager.shouldPromptLock(locked(), LAUNCHER, OWN, false, 2_000L,
                AppLockSettings.RELOCK_UNTIL_SCREEN_OFF));
        assertFalse(manager.shouldPromptLock(locked(), CHAT, OWN, false, 999_000L,
                AppLockSettings.RELOCK_UNTIL_SCREEN_OFF));

        manager.onScreenOff();
        assertTrue(manager.shouldPromptLock(locked(), CHAT, OWN, false, 1_000_000L,
                AppLockSettings.RELOCK_UNTIL_SCREEN_OFF));
    }

    @Test
    public void antiTamperProtectsSettingsAndInstallerWhenEnabled() {
        LockStateManager manager = new LockStateManager();
        assertTrue(manager.shouldPromptLock(Collections.emptySet(), "com.android.settings", OWN,
                true, 1_000L, AppLockSettings.RELOCK_IMMEDIATE));
        assertTrue(manager.shouldPromptLock(Collections.emptySet(), "com.google.android.packageinstaller", OWN,
                true, 1_000L, AppLockSettings.RELOCK_IMMEDIATE));
        assertFalse(manager.shouldPromptLock(Collections.emptySet(), "com.android.settings", OWN,
                false, 1_000L, AppLockSettings.RELOCK_IMMEDIATE));
    }

    @Test
    public void lockScreenThatNeverAppearedIsRequestedAgain() {
        LockStateManager manager = new LockStateManager();
        manager.markPendingAuth(CHAT, 1_000L);
        assertFalse(manager.shouldPromptLock(locked(), CHAT, OWN, false, 2_000L, 0L));
        assertTrue(manager.shouldPromptLock(locked(), CHAT, OWN, false, 3_100L, 0L));
    }

    @Test
    public void lockScreenIsNotRequestedAgainWhileItShows() {
        LockStateManager manager = new LockStateManager();
        manager.markPendingAuth(CHAT, 1_000L);
        manager.setLockScreenVisible(true);
        assertFalse(manager.shouldPromptLock(locked(), CHAT, OWN, false, 60_000L, 0L));
        manager.setLockScreenVisible(false);
        assertTrue(manager.shouldPromptLock(locked(), CHAT, OWN, false, 60_500L, 0L));
    }

    @Test
    public void leavingGraceIsShortAndNeverUnlocks() {
        LockStateManager manager = new LockStateManager();
        manager.markPendingAuth(CHAT, 1_000L);
        manager.cancelAndLeave(CHAT, 5_000L);
        assertFalse(manager.shouldPromptLock(locked(), CHAT, OWN, false, 5_300L, 0L));
        assertTrue(manager.shouldPromptLock(locked(), CHAT, OWN, false, 5_900L, 0L));
    }

    @Test
    public void ownersSystemScreenPassEndsWithTimeOrScreenOff() {
        LockStateManager manager = new LockStateManager();
        manager.allowSystemScreens(10_000L);
        assertFalse(manager.shouldPromptLock(locked(), "com.android.settings", OWN, true, 5_000L, 0L));
        assertTrue("only system screens", manager.shouldPromptLock(locked(), CHAT, OWN, true, 5_100L, 0L));
        assertTrue(manager.shouldPromptLock(locked(), "com.android.settings", OWN, true, 10_500L, 0L));
        manager.allowSystemScreens(90_000L);
        manager.onScreenOff();
        assertTrue(manager.shouldPromptLock(locked(), "com.android.settings", OWN, true, 11_000L, 0L));
    }
}
