package com.ahcrazy.applock;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CooldownManagerTest {

    @Test
    public void remainingSecondsRoundsUp() {
        assertEquals(10L, CooldownManager.remainingSeconds(100_000L, 110_000L));
        assertEquals(1L, CooldownManager.remainingSeconds(100_000L, 100_100L));
        assertEquals(0L, CooldownManager.remainingSeconds(100_000L, 100_000L));
        assertEquals(0L, CooldownManager.remainingSeconds(100_000L, 0L));
    }

    @Test
    public void backoffGrowsAndIsCapped() {
        assertEquals(30_000L, CooldownManager.getCooldownDurationMs(0));
        assertEquals(60_000L, CooldownManager.getCooldownDurationMs(1));
        assertEquals(300_000L, CooldownManager.getCooldownDurationMs(2));
        assertEquals(900_000L, CooldownManager.getCooldownDurationMs(3));
        assertEquals(900_000L, CooldownManager.getCooldownDurationMs(10));
    }

    @Test
    public void rebootRestartsTheFullCooldownInsteadOfClearingIt() {
        assertEquals(80_000L, CooldownManager.resolveDeadline(50_000L, 80_000L, 30_000L, 7, 7));
        assertEquals(920_000L, CooldownManager.resolveDeadline(20_000L, 5_000_000L, 900_000L, 8, 7));
        assertEquals(920_000L, CooldownManager.resolveDeadline(20_000L, 10_000L, 900_000L, 8, 7));
    }

    @Test
    public void deadlineFurtherThanTheCooldownMeansTheClockRestarted() {
        // Devices that do not report a boot count.
        assertEquals(50_000L, CooldownManager.resolveDeadline(20_000L, 5_000_000L, 30_000L, -1, -1));
    }
}
