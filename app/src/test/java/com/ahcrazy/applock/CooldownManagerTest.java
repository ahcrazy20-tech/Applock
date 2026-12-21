package com.ahcrazy.applock;

import org.junit.Test;
import static org.junit.Assert.*;

public class CooldownManagerTest {

    @Test
    public void testCooldownLogic() {
        long now = 1000000L;
        assertFalse(CooldownManager.isUnderCooldown(now, 0L));
        assertFalse(CooldownManager.isUnderCooldown(now, now));

        long futureCooldown = now + 15000L; // 15 seconds in future
        assertTrue(CooldownManager.isUnderCooldown(now, futureCooldown));
        assertEquals(15L, CooldownManager.getRemainingSeconds(now, futureCooldown));
    }
}
