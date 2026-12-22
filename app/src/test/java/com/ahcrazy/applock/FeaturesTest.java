package com.ahcrazy.applock;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.IntentFilter;
import android.content.ComponentName;
import android.net.Uri;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class FeaturesTest {

    private static final String CHAT = "com.example.chat";

    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        AppLockSettings.resetForTests();
        AttemptLog.clear(context);
        LockStateManager.getInstance().onScreenOff();
    }

    @After
    public void tearDown() {
        AppLockSettings.resetForTests();
        LockStateManager.getInstance().onScreenOff();
    }

    private static String draw(String digits) {
        StringBuilder pattern = new StringBuilder();
        for (char digit : digits.toCharArray()) {
            PatternView.append(pattern, digit);
        }
        return pattern.toString();
    }

    @Test
    public void patternPassesThroughTheDotInBetween() {
        assertEquals("123", draw("13"));
        assertEquals("159", draw("19"));
        assertEquals("147", draw("17"));
        assertEquals("a knight's move skips no dot", "16", draw("16"));
        assertEquals("a visited dot is not added twice", "5139".length() + 2, draw("5139").length());
        assertEquals("12", draw("121"));
    }

    @Test
    public void aPatternIsCheckedLikeAPin() {
        assertTrue(AppLockSettings.setCredential(context, "12369", true));
        assertTrue(AppLockSettings.isPattern(context));
        assertEquals(CredentialVerifier.Status.SUCCESS,
                CredentialVerifier.verifyBlocking(context, "12369", false).status);
        assertTrue(AppLockSettings.setCredential(context, "2580", false));
        assertFalse(AppLockSettings.isPattern(context));
    }

    @Test
    public void scheduleMayRunPastMidnight() {
        LockSchedule night = new LockSchedule(true, 22 * 60, 7 * 60);
        assertTrue(night.isActive(23 * 60));
        assertTrue(night.isActive(6 * 60 + 59));
        assertFalse(night.isActive(7 * 60));
        assertFalse(night.isActive(12 * 60));
        LockSchedule day = new LockSchedule(true, 9 * 60, 17 * 60);
        assertTrue(day.isActive(9 * 60));
        assertFalse(day.isActive(17 * 60));
        assertTrue("switched off means locked all day", new LockSchedule(false, 0, 1).isActive(500));
        assertTrue("an empty range must not unlock everything", new LockSchedule(true, 60, 60).isActive(500));
    }

    @Test
    public void oneAppMayHaveItsOwnRelockDelay() {
        AppLockSettings.setRelockTimeoutMs(context, AppLockSettings.RELOCK_IMMEDIATE);
        AppLockSettings.setRelockForApp(context, CHAT, AppLockSettings.RELOCK_1_MINUTE);
        LockRules rules = LockRules.load(context);
        assertEquals(AppLockSettings.RELOCK_1_MINUTE, rules.relockTimeoutMs(CHAT));
        assertEquals(AppLockSettings.RELOCK_IMMEDIATE, rules.relockTimeoutMs("com.example.other"));
        AppLockSettings.setRelockForApp(context, CHAT, null);
        assertEquals(AppLockSettings.RELOCK_IMMEDIATE, LockRules.load(context).relockTimeoutMs(CHAT));
    }

    @Test
    public void attemptsAreKeptNewestFirstAndLimited() {
        for (int i = 1; i <= AttemptLog.MAX_ENTRIES + 5; i++) {
            AttemptLog.add(context, i, i % 2 == 0 ? CHAT : null);
        }
        List<AttemptLog.Entry> entries = AttemptLog.read(context);
        assertEquals(AttemptLog.MAX_ENTRIES, entries.size());
        assertEquals(AttemptLog.MAX_ENTRIES + 5, entries.get(0).timeMs);
        assertNull(entries.get(0).packageName);
        assertEquals(CHAT, entries.get(1).packageName);
        AttemptLog.attachPhoto(context, entries.get(1).timeMs, "x.jpg");
        assertEquals("x.jpg", AttemptLog.read(context).get(1).photo);
        AttemptLog.clear(context);
        assertTrue(AttemptLog.read(context).isEmpty());
    }

    @Test
    public void newAppsAreOfferedForLocking() {
        ComponentName launcher = new ComponentName(CHAT, CHAT + ".Main");
        PackageInfo info = new PackageInfo();
        info.packageName = CHAT;
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.packageName = CHAT;
        ActivityInfo activity = new ActivityInfo();
        activity.packageName = CHAT;
        activity.name = launcher.getClassName();
        Shadows.shadowOf(context.getPackageManager()).installPackage(info);
        Shadows.shadowOf(context.getPackageManager()).addOrUpdateActivity(activity);
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_LAUNCHER);
        Shadows.shadowOf(context.getPackageManager()).addIntentFilterForActivity(launcher, filter);
        AppLockSettings.setPin(context, "2580");

        NewAppReceiver receiver = new NewAppReceiver();
        receiver.onReceive(context, new Intent(Intent.ACTION_PACKAGE_ADDED, Uri.parse("package:" + CHAT))
                .putExtra(Intent.EXTRA_REPLACING, true));
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        assertNull("an update is not a new app",
                Shadows.shadowOf(manager).getNotification(CHAT, Notifications.ID_NEW_APP));

        receiver.onReceive(context, new Intent(Intent.ACTION_PACKAGE_ADDED, Uri.parse("package:" + CHAT)));
        Notification offer = Shadows.shadowOf(manager).getNotification(CHAT, Notifications.ID_NEW_APP);
        assertEquals(1, offer.actions.length);

        receiver.onReceive(context, new Intent(NewAppReceiver.ACTION_LOCK)
                .putExtra(NewAppReceiver.EXTRA_PACKAGE, CHAT));
        assertTrue(AppLockSettings.getLockedApps(context).contains(CHAT));
        assertNull(Shadows.shadowOf(manager).getNotification(CHAT, Notifications.ID_NEW_APP));
    }
}
