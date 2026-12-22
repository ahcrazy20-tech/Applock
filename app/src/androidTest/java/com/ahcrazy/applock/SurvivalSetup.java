package com.ahcrazy.applock;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Prepares AppLock for {@code .github/scripts/survival-test.sh}, which kills the app from outside.
 * That cannot be done from here, because these tests run inside AppLock's own process.
 */
@RunWith(AndroidJUnit4.class)
public class SurvivalSetup {

    @Test
    public void lockOneApp() {
        String locked = InstrumentationRegistry.getArguments().getString("lock");
        Assume.assumeNotNull(locked);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AppLockSettings.setPin(context, "2580");
        AppLockSettings.setAntiTamperEnabled(context, false);
        AppLockSettings.setAppLocked(context, locked, true);
        AppLockSettings.setProtectionEnabled(context, true);
    }
}
