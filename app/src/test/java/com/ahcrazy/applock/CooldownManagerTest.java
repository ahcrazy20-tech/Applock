package com.ahcrazy.applock;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CooldownManagerTest {

    @Test
    public void testCooldownDetection() {
        long now = 100_000L;
        assertTrue(CooldownManager.isUnderCooldown(now, now + 10_000L));
        assertFalse(CooldownManager.isUnderCooldown(now, now));
        assertFalse(CooldownManager.isUnderCooldown(now, now - 1_000L));
        assertFalse(CooldownManager.isUnderCooldown(now, 0L));
    }

    @Test
    public void testRemainingSeconds() {
        long now = 100_000L;
        assertEquals(10L, CooldownManager.getRemainingSeconds(now, now + 10_000L));
        assertEquals(1L, CooldownManager.getRemainingSeconds(now, now + 100L));
        assertEquals(0L, CooldownManager.getRemainingSeconds(now, now));
        assertEquals(0L, CooldownManager.getRemainingSeconds(now, now - 5_000L));
        assertEquals(0L, CooldownManager.getRemainingSeconds(now, 0L));
    }

    @Test
    public void testTriggerCooldownAtMaxFailures() {
        assertFalse(CooldownManager.shouldTriggerCooldown(0));
        assertFalse(CooldownManager.shouldTriggerCooldown(4));
        assertTrue(CooldownManager.shouldTriggerCooldown(5));
        assertTrue(CooldownManager.shouldTriggerCooldown(6));
    }

    @Test
    public void testExponentialBackoffSchedule() {
        assertEquals(30_000L, CooldownManager.getCooldownDurationMs(0));
        assertEquals(60_000L, CooldownManager.getCooldownDurationMs(1));
        assertEquals(300_000L, CooldownManager.getCooldownDurationMs(2));
        assertEquals(900_000L, CooldownManager.getCooldownDurationMs(3));
        // Capped at 15 minutes for subsequent cycles
        assertEquals(900_000L, CooldownManager.getCooldownDurationMs(10));
    }

    @Test
    public void testBootCountHandlesRebootAndSameBoot() {
        long now = 50_000L;
        long until = 80_000L;
        // Same boot: still under cooldown
        assertTrue(CooldownManager.isUnderCooldown(now, until, 7, 7));
        assertEquals(30L, CooldownManager.getRemainingSeconds(now, until, 7, 7));
        // Different boot: stale elapsed timestamp from previous boot is expired
        assertFalse(CooldownManager.isUnderCooldown(now, until, 8, 7));
        assertEquals(0L, CooldownManager.getRemainingSeconds(now, until, 8, 7));
    }
}
