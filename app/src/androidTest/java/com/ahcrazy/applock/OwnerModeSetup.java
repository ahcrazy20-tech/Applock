package com.ahcrazy.applock;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.security.KeyStore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Single steps for {@code .github/scripts/owner-mode-test.sh}, which makes AppLock the device owner
 * and looks at the phone from outside. Skipped in the normal test run.
 */
@RunWith(AndroidJUnit4.class)
public class OwnerModeSetup {

    private Context context;
    private String target;
    private String code;

    @Before
    public void readArguments() {
        Bundle arguments = InstrumentationRegistry.getArguments();
        target = arguments.getString("target");
        code = arguments.getString("code");
        Assume.assumeNotNull(target, code);
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    @Test
    public void saveCode() {
        AppLockSettings.setProtectionEnabled(context, false);
        assertTrue(AppLockSettings.setPin(context, "2580"));
        assertTrue(AppLockSettings.setRecoveryCode(context, code));
        assertFalse("inactive on a normal phone", OwnerMode.setSuspended(context, target, true));
        assertFalse("inactive on a normal phone", OwnerMode.setHidden(context, target, true));
    }

    @Test
    public void refuseWithoutCode() {
        AppLockSettings.prefs(context).edit().remove("recovery_record").commit();
        assertTrue(OwnerMode.isActive(context));
        assertFalse(OwnerMode.setSuspended(context, target, true));
        assertFalse(OwnerMode.setHidden(context, target, true));
        assertFalse(OwnerMode.setSafeModeBlocked(context, true));
        assertTrue(AppLockSettings.setRecoveryCode(context, code));
    }

    @Test
    public void suspend() {
        assertFalse("AppLock itself", OwnerMode.setSuspended(context, context.getPackageName(), true));
        assertTrue(OwnerMode.setSuspended(context, target, true));
    }

    @Test
    public void resume() {
        assertTrue(OwnerMode.setSuspended(context, target, false));
    }

    @Test
    public void hide() {
        assertTrue(OwnerMode.setHidden(context, target, true));
    }

    @Test
    public void show() {
        assertTrue(OwnerMode.setHidden(context, target, false));
    }

    @Test
    public void suspendHideAndBlockSafeMode() {
        assertTrue(OwnerMode.setSuspended(context, target, true));
        assertTrue(OwnerMode.setHidden(context, target, true));
        assertTrue(OwnerMode.setSafeModeBlocked(context, true));
    }

    /** The phone lost AppLock's encryption keys; the recovery code must still work. */
    @Test
    public void loseKeys() throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        for (String alias : java.util.Collections.list(keys.aliases())) {
            keys.deleteEntry(alias);
        }
        assertEquals(AppLockSettings.CredentialState.UNREADABLE,
                AppLockSettings.getCredentialState(context));
    }

    @Test
    public void undoOnScreen() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        RecoveryActivity screen = (RecoveryActivity) instrumentation.startActivitySync(
                new Intent(context, RecoveryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        View undo = screen.findViewById(R.id.btnUndoOwnerMode);
        TextView input = screen.findViewById(R.id.recoveryInput);
        TextView message = screen.findViewById(R.id.recoveryMessage);
        assertEquals(View.VISIBLE, undo.getVisibility());

        instrumentation.runOnMainSync(() -> {
            input.setText("AAAA-AAAA-AAAA-AAAA");
            undo.performClick();
        });
        waitUntilEnabled(undo);
        assertTrue("a wrong code changes nothing", OwnerMode.isActive(context));

        instrumentation.runOnMainSync(() -> {
            input.setText(code);
            undo.performClick();
        });
        String done = context.getString(R.string.owner_undo_done);
        for (int i = 0; i < 300 && !done.contentEquals(message.getText()); i++) {
            SystemClock.sleep(100);
        }
        assertEquals(done, message.getText().toString());
        assertFalse(OwnerMode.isActive(context));
        assertEquals(View.GONE, undo.getVisibility());
    }

    private static void waitUntilEnabled(View view) {
        for (int i = 0; i < 300 && !view.isEnabled(); i++) {
            SystemClock.sleep(100);
        }
        assertTrue(view.isEnabled());
    }
}
