package com.ahcrazy.applock;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for the lock decision that AppLockService runs on every poll tick.
 */
public class AppLockUnitTest {

    private static final String OWN = "com.ahcrazy.applock";

    private Set<String> locked(String... packages) {
        return new HashSet<>(Arrays.asList(packages));
    }

    @Test
    public void locksSelectedApp() {
        assertTrue(AppLockPolicy.shouldLock(locked("com.example.chat"), "com.example.chat", OWN));
    }

    @Test
    public void doesNotLockUnselectedApp() {
        assertFalse(AppLockPolicy.shouldLock(locked("com.example.chat"), "com.example.other", OWN));
    }

    @Test
    public void neverLocksItself() {
        assertFalse(AppLockPolicy.shouldLock(locked(OWN), OWN, OWN));
    }

    @Test
    public void doesNotLockWhenNothingSelected() {
        assertFalse(AppLockPolicy.shouldLock(new HashSet<>(), "com.example.chat", OWN));
        assertFalse(AppLockPolicy.shouldLock(null, "com.example.chat", OWN));
    }

    @Test
    public void doesNotLockWithoutForegroundApp() {
        assertFalse(AppLockPolicy.shouldLock(locked("com.example.chat"), null, OWN));
        assertFalse(AppLockPolicy.shouldLock(locked("com.example.chat"), "", OWN));
    }

    @Test
    public void showsLockScreenOnlyOncePerAppSwitch() {
        assertTrue(AppLockPolicy.isNewForeground("com.example.chat", "com.example.other"));
        assertTrue(AppLockPolicy.isNewForeground("com.example.chat", ""));
        assertFalse(AppLockPolicy.isNewForeground("com.example.chat", "com.example.chat"));
        assertFalse(AppLockPolicy.isNewForeground(null, "com.example.chat"));
    }
}
