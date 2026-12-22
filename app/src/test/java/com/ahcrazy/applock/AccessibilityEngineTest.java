package com.ahcrazy.applock;

import android.app.AppOpsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowLooper;

import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AccessibilityEngineTest {

    private static final String CHAT = "com.example.chat";
    private static final String CHAT_ACTIVITY = "com.example.chat.ChatActivity";
    private static final String LAUNCHER = "com.example.launcher";

    private Context context;
    private ShadowApplication shadowApp;
    private AppLockAccessibilityService service;

    @Before
    public void setUp() throws Exception {
        context = ApplicationProvider.getApplicationContext();
        shadowApp = Shadows.shadowOf((android.app.Application) context);
        AppLockSettings.resetForTests();
        LockStateManager.getInstance().onScreenOff();
        LockStateManager.getInstance().setLockScreenVisible(false);
        addActivity(CHAT, CHAT_ACTIVITY);
        addActivity(LAUNCHER, LAUNCHER + ".Home");
        IntentFilter home = new IntentFilter(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        Shadows.shadowOf(context.getPackageManager())
                .addIntentFilterForActivity(new ComponentName(LAUNCHER, LAUNCHER + ".Home"), home);
        AppLockSettings.setAppLocked(context, CHAT, true);
        service = Robolectric.buildService(AppLockAccessibilityService.class).create().get();
        service.onServiceConnected();
    }

    @After
    public void tearDown() {
        service.onDestroy();
        AppLockSettings.resetForTests();
    }

    private void addActivity(String packageName, String className) {
        ActivityInfo info = new ActivityInfo();
        info.packageName = packageName;
        info.name = className;
        Shadows.shadowOf(context.getPackageManager()).addOrUpdateActivity(info);
    }

    private void window(String packageName, String className) {
        AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
        event.setPackageName(packageName);
        event.setClassName(className);
        service.onAccessibilityEvent(event);
    }

    private boolean lockScreenRequested() {
        Intent started = shadowApp.getNextStartedActivity();
        return started != null
                && UnlockActivity.class.getName().equals(started.getComponent().getClassName())
                && CHAT.equals(started.getStringExtra(UnlockActivity.EXTRA_LOCKED_PACKAGE));
    }

    private void unlockChat() {
        window(CHAT, CHAT_ACTIVITY);
        assertTrue(lockScreenRequested());
        LockStateManager.getInstance().markAuthenticated(CHAT, 1L);
    }

    @Test
    public void typingAndToastsDoNotRelockTheOpenApp() {
        unlockChat();
        window("com.touchtype.swiftkey", "android.inputmethodservice.SoftInputWindow");
        window("com.example.music", "android.widget.Toast$TN");
        window("com.example.music", "android.widget.FrameLayout");
        window(CHAT, CHAT_ACTIVITY);
        assertFalse(lockScreenRequested());
    }

    @Test
    public void goingHomeRelocks() {
        unlockChat();
        window(LAUNCHER, "android.widget.FrameLayout");
        window(CHAT, CHAT_ACTIVITY);
        assertTrue(lockScreenRequested());
    }

    @Test
    public void toastOfALockedAppDoesNotAskForThePin() {
        window(LAUNCHER, LAUNCHER + ".Home");
        window(CHAT, "android.widget.Toast$TN");
        assertFalse(lockScreenRequested());
    }

    @Test
    public void lockScreenThatDidNotAppearIsRequestedAgain() {
        window(CHAT, CHAT_ACTIVITY);
        assertTrue(lockScreenRequested());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        assertTrue(lockScreenRequested());
    }

    @Test
    public void appRevealedWithoutAnEventIsLockedAgain() {
        window(CHAT, CHAT_ACTIVITY);
        assertTrue(lockScreenRequested());
        window(context.getPackageName(), UnlockActivity.class.getName());
        LockStateManager.getInstance().cancelAuthentication(CHAT);
        AppLockAccessibilityService.onLockScreenClosed();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertTrue(lockScreenRequested());
    }

    @Test
    public void systemScreensAreGuardedOnlyOnceAPinExists() {
        LockRules without = LockRules.load(context);
        assertFalse(without.protects("com.android.settings", context.getPackageName()));
        AppLockSettings.setPin(context, "2580");
        assertTrue(LockRules.load(context).protects("com.android.settings", context.getPackageName()));
    }

    @Test
    public void pollingRunsOnlyWithoutTheAccessibilityEngine() {
        AppLockService monitor = Robolectric.buildService(AppLockService.class).create().get();
        ShadowLooper worker = Shadows.shadowOf(monitor.worker.getLooper());
        try {
            worker.idle();
            assertTrue("no polling while app switches are reported",
                    worker.getNextScheduledTaskTime().minus(now()).toMillis() > 30_000L);
            service.onDestroy();
            worker.idle();
            assertTrue("polling takes over at once",
                    worker.getNextScheduledTaskTime().minus(now()).toMillis() <= 500L);
        } finally {
            monitor.onDestroy();
        }
    }

    private static Duration now() {
        return Duration.ofMillis(SystemClock.uptimeMillis());
    }

    @Test
    public void healthCheckNamesWhatIsMissing() {
        service.onDestroy();
        Shadows.shadowOf(context.getSystemService(AppOpsManager.class)).setMode(
                AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(),
                context.getPackageName(), AppOpsManager.MODE_IGNORED);
        assertTrue(ProtectionHealth.check(context).contains(ProtectionHealth.Problem.NO_PIN));
        assertTrue(ProtectionHealth.check(context).contains(ProtectionHealth.Problem.NO_DETECTION));
        assertEquals(LockStateManager.LockState.LOCKED,
                LockStateManager.getInstance().getState(CHAT, 1L, 0L));
    }
}
