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
    }

    @Test
    public void testRemainingSeconds() {
        long now = 100_000L;
        assertEquals(10L, CooldownManager.getRemainingSeconds(now, now + 10_000L));
        assertEquals(1L, CooldownManager.getRemainingSeconds(now, now + 100L));
        assertEquals(0L, CooldownManager.getRemainingSeconds(now, now));
        assertEquals(0L, CooldownManager.getRemainingSeconds(now, now - 5_000L));
    }

    @Test
    public void testTriggerCooldownAtMaxFailures() {
        assertFalse(CooldownManager.shouldTriggerCooldown(0));
        assertFalse(CooldownManager.shouldTriggerCooldown(4));
        assertTrue(CooldownManager.shouldTriggerCooldown(5));
        assertTrue(CooldownManager.shouldTriggerCooldown(6));
    }
}
