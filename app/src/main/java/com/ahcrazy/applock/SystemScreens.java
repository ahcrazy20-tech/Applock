package com.ahcrazy.applock;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.widget.Toast;

import java.util.Set;

/** Opens Android's own settings screens without the anti-tamper guard stopping the owner. */
final class SystemScreens {

    private static final long PASS_MS = 2 * 60 * 1000L;

    private SystemScreens() {
    }

    /**
     * Opens the first of {@code intents} that exists on this phone. Asks for the PIN first once
     * protection works; during setup there is nothing to protect yet.
     */
    static void open(Activity activity, Intent... intents) {
        if (isSetUp(activity)) {
            PinGate.require(activity, () -> openNow(activity, intents));
        } else {
            openNow(activity, intents);
        }
    }

    private static boolean isSetUp(Activity activity) {
        Set<ProtectionHealth.Problem> problems = ProtectionHealth.check(activity);
        return !problems.contains(ProtectionHealth.Problem.NO_DETECTION)
                && !problems.contains(ProtectionHealth.Problem.NO_OVERLAY)
                && !AppLockSettings.getLockedApps(activity).isEmpty();
    }

    /** For callers that already checked the PIN. */
    static void openNow(Activity activity, Intent... intents) {
        LockStateManager.getInstance().allowSystemScreens(SystemClock.elapsedRealtime() + PASS_MS);
        for (Intent intent : intents) {
            try {
                activity.startActivity(intent);
                return;
            } catch (RuntimeException e) {
                // Not on this phone, or not open to other apps: try the next one.
            }
        }
        Toast.makeText(activity, R.string.open_failed, Toast.LENGTH_LONG).show();
    }

    static Uri packageUri(Activity activity) {
        return Uri.fromParts("package", activity.getPackageName(), null);
    }
}
