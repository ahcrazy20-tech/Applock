package com.ahcrazy.applock;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Looper;
import android.provider.Settings;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** One regression test per lock bypass found in the December 2026 audit. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SecurityFlowTest {

    private static final String PIN = "2580";
    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        // Starting the app already created the current settings file; drop it so tests can put the
        // files of older versions in place first.
        context.deleteSharedPreferences(AppLockSettings.PREF_NAME);
        AppLockSettings.resetForTests();
        AdminSession.end();
    }

    @After
    public void tearDown() {
        AppLockSettings.resetForTests();
        AdminSession.end();
    }

    private CredentialVerifier.Status verify(String pin) {
        return CredentialVerifier.verifyBlocking(context, pin, false).status;
    }

    @Test
    public void guessingThePinIsLimitedEverywhere() {
        AppLockSettings.setPin(context, PIN);
        for (int i = 1; i < CooldownManager.MAX_FAILED_ATTEMPTS; i++) {
            assertEquals(CredentialVerifier.Status.WRONG, verify("0000"));
        }
        assertEquals(CredentialVerifier.Status.COOLDOWN, verify("0000"));
        assertEquals("the right PIN must wait too", CredentialVerifier.Status.COOLDOWN, verify(PIN));
        assertEquals("recovery shares the limit", CredentialVerifier.Status.COOLDOWN,
                CredentialVerifier.verifyBlocking(context, "X", true).status);
    }

    @Test
    public void rebootDoesNotEndTheCooldown() {
        Settings.Global.putInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, 1);
        for (int i = 0; i < CooldownManager.MAX_FAILED_ATTEMPTS; i++) {
            CooldownManager.recordFailure(context);
        }
        Settings.Global.putInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, 2);
        assertEquals(30L, CooldownManager.getRemainingSeconds(context));
    }

    @Test
    public void withoutAPinProtectedActionsLeadToPinSetup() {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        boolean[] ran = new boolean[1];
        PinGate.require(activity, () -> ran[0] = true);
        assertFalse(ran[0]);
        Intent next = Shadows.shadowOf(activity).getNextStartedActivity();
        while (next != null && next.getComponent() == null) {
            next = Shadows.shadowOf(activity).getNextStartedActivity();
        }
        assertNotNull(next);
        assertEquals(PinSetupActivity.class.getName(), next.getComponent().getClassName());
    }

    @Test
    public void settingsCloseWithoutASessionAndAfterLeaving() {
        AppLockSettings.setPin(context, PIN);
        assertTrue(Robolectric.buildActivity(SettingsActivity.class).create().get().isFinishing());

        AdminSession.grant();
        ActivityController<SettingsActivity> settings =
                Robolectric.buildActivity(SettingsActivity.class).setup();
        assertFalse(settings.get().isFinishing());
        settings.pause().stop();
        settings.restart();
        assertTrue("coming back must need the PIN again", settings.get().isFinishing());
    }

    @Test
    public void protectionSwitchStartsAndStopsTheService() {
        ProtectionController.setEnabled(context, true);
        assertEquals(AppLockService.class.getName(), Shadows.shadowOf(
                (android.app.Application) context).getNextStartedService().getComponent().getClassName());
        ProtectionController.setEnabled(context, false);
        assertNotNull(Shadows.shadowOf((android.app.Application) context).getNextStoppedService());
        assertFalse(AppLockSettings.isProtectionEnabled(context));
    }

    @Test
    public void aStoppedServiceIsBroughtBackOnlyWhileProtectionIsOn() {
        android.app.Application app = (android.app.Application) context;
        android.app.AlarmManager alarms = context.getSystemService(android.app.AlarmManager.class);
        ProtectionController.setEnabled(context, true);
        Shadows.shadowOf(app).clearStartedServices();

        new ReviveReceiver().onReceive(context, new android.content.Intent());
        assertEquals(AppLockService.class.getName(),
                Shadows.shadowOf(app).getNextStartedService().getComponent().getClassName());
        assertTrue("the next check is set", Shadows.shadowOf(alarms).getScheduledAlarms().stream()
                .anyMatch(alarm -> Shadows.shadowOf(alarm.operation).getSavedIntent().getComponent()
                        .getClassName().equals(ReviveReceiver.class.getName())));

        ProtectionController.setEnabled(context, false);
        assertTrue("no alarm outlives the switch", Shadows.shadowOf(alarms).getScheduledAlarms().isEmpty());
        new ReviveReceiver().onReceive(context, new android.content.Intent());
        assertNull(Shadows.shadowOf(app).getNextStartedService());
    }

    @Test
    public void damagedCredentialStaysLocked() {
        AppLockSettings.prefs(context).edit().putString("pin_record", "ks1:AAAA").commit();
        assertTrue(AppLockSettings.hasPin(context));
        assertEquals(CredentialVerifier.Status.UNREADABLE, verify(PIN));
    }

    @Test
    public void unreadableV2StoreStaysLockedAndKeepsTheAppList() throws Exception {
        SharedPreferences v1 = context.getSharedPreferences(LegacyStore.PLAIN_NAME, Context.MODE_PRIVATE);
        v1.edit().putStringSet("locked_apps", Collections.singleton("com.example.chat")).commit();
        File encrypted = new File(context.getDataDir(), "shared_prefs/applock_secure_prefs.xml");
        assertTrue(encrypted.getParentFile().isDirectory() || encrypted.getParentFile().mkdirs());
        try (FileOutputStream out = new FileOutputStream(encrypted)) {
            out.write("<map><string name=\"broken\">x</string></map>".getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(AppLockSettings.hasPin(context));
        assertEquals(AppLockSettings.CredentialState.UNREADABLE, AppLockSettings.getCredentialState(context));
        assertTrue(AppLockSettings.getLockedApps(context).contains("com.example.chat"));
    }

    @Test
    public void v1PinAndAppsSurviveTheUpdate() {
        String salt = PinHasher.newSalt();
        context.getSharedPreferences(LegacyStore.PLAIN_NAME, Context.MODE_PRIVATE).edit()
                .putString("settings_pin_salt", salt)
                .putString("settings_pin_hash", PinHasher.hashLegacySha256(PIN, salt))
                .putStringSet("locked_apps", Collections.singleton("com.example.chat"))
                .commit();
        assertEquals(CredentialVerifier.Status.SUCCESS, verify(PIN));
        assertEquals(Collections.singleton("com.example.chat"), AppLockSettings.getLockedApps(context));
        assertNull(context.getSharedPreferences(LegacyStore.PLAIN_NAME, Context.MODE_PRIVATE)
                .getString("settings_pin_hash", null));
    }

    @Test
    public void recoveryCodeIgnoresFormatting() {
        String code = RecoveryCode.generate();
        AppLockSettings.setPin(context, PIN);
        AppLockSettings.setRecoveryCode(context, code);
        assertEquals(CredentialVerifier.Status.SUCCESS, CredentialVerifier.verifyBlocking(
                context, code.toLowerCase().replace("-", " "), true).status);
        assertEquals(CredentialVerifier.Status.WRONG,
                CredentialVerifier.verifyBlocking(context, "nope", true).status);
    }

    @Test
    public void lockScreenRejectsAWrongPinAndAcceptsTheRightOne() throws Exception {
        AppLockSettings.setPin(context, PIN);
        LockStateManager.getInstance().onScreenOff();
        UnlockActivity screen = Robolectric.buildActivity(UnlockActivity.class,
                new Intent().putExtra(UnlockActivity.EXTRA_LOCKED_PACKAGE, "com.example.chat")).setup().get();
        type(screen, "1111");
        assertNull(LockStateManager.getInstance().getActiveUnlockedPackage());
        type(screen, PIN);
        assertEquals("com.example.chat", LockStateManager.getInstance().getActiveUnlockedPackage());
        assertTrue(screen.isFinishing());
    }

    private void type(UnlockActivity screen, String pin) throws Exception {
        int[] keys = {R.id.btnKey0, R.id.btnKey1, R.id.btnKey2, R.id.btnKey3, R.id.btnKey4,
                R.id.btnKey5, R.id.btnKey6, R.id.btnKey7, R.id.btnKey8, R.id.btnKey9};
        for (char digit : pin.toCharArray()) {
            screen.findViewById(keys[digit - '0']).performClick();
        }
        screen.findViewById(R.id.btnKeyConfirm).performClick();
        CredentialVerifier.EXECUTOR.submit(() -> { }).get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
