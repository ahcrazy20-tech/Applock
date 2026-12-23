package com.ahcrazy.applock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.List;

/**
 * The way out of {@link OwnerMode} when AppLock's own screens cannot be used, from a computer:
 * {@code adb shell am broadcast -n com.ahcrazy.applock/.OwnerRecoveryReceiver --es code XXXX-XXXX-XXXX-XXXX}
 *
 * <p>The manifest lets only adb send it, and it needs the recovery code, with the same attempt
 * limit as on the screen.
 */
public class OwnerRecoveryReceiver extends BroadcastReceiver {

    static final String EXTRA_CODE = "code";

    @Override
    public void onReceive(Context context, Intent intent) {
        Context app = context.getApplicationContext();
        if (!OwnerMode.isActive(app)) {
            setResultData("not the device owner");
            return;
        }
        PendingResult pending = goAsync();
        CredentialVerifier.EXECUTOR.execute(() -> {
            try {
                CredentialVerifier.Result result = CredentialVerifier.verifyBlocking(
                        app, intent.getStringExtra(EXTRA_CODE), true);
                if (result.status != CredentialVerifier.Status.SUCCESS) {
                    pending.setResultData("refused: " + result.status);
                    return;
                }
                List<String> left = OwnerMode.undoEverything(app);
                pending.setResultData(left.isEmpty() ? "everything undone" : "still restricted: " + left);
            } finally {
                pending.finish();
            }
        });
    }
}
