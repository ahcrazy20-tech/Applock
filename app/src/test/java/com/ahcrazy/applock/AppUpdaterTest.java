package com.ahcrazy.applock;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Unit tests for {@link AppUpdater} version parsing and comparison logic. */
public class AppUpdaterTest {

    @Test
    public void normalizesVersionPrefix() {
        assertEquals("2.1.0", AppUpdater.normalizeVersion("v2.1.0"));
        assertEquals("2.1", AppUpdater.normalizeVersion("V2.1"));
        assertEquals("2.0", AppUpdater.normalizeVersion(" 2.0 "));
        assertEquals("", AppUpdater.normalizeVersion(null));
    }

    @Test
    public void detectsNewerVersionsCorrectly() {
        assertTrue(AppUpdater.isNewerVersion("v2.1", "2.0"));
        assertTrue(AppUpdater.isNewerVersion("2.0.1", "2.0"));
        assertTrue(AppUpdater.isNewerVersion("3.0", "2.9.9"));
        assertFalse(AppUpdater.isNewerVersion("v2.0", "2.0"));
        assertFalse(AppUpdater.isNewerVersion("2.0.0", "2.0"));
        assertFalse(AppUpdater.isNewerVersion("1.9.9", "2.0"));
        assertFalse(AppUpdater.isNewerVersion(null, "2.0"));
        assertFalse(AppUpdater.isNewerVersion("2.1", ""));
    }
}
