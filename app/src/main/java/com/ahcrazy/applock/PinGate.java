package com.ahcrazy.applock;

import android.app.Activity;
import android.content.Intent;
import android.text.InputFilter;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;

/**
 * Asks for the AppLock PIN before running a protected action. Without a PIN the owner is sent to
 * create one first; the action never runs unprotected.
 */
public final class PinGate {

    private PinGate() {
    }

    public static void require(Activity activity, Runnable action) {
        if (!AppLockSettings.hasPin(activity)) {
            activity.startActivity(new Intent(activity, PinSetupActivity.class));
            return;
        }
        EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint(R.string.settings_pin_hint);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PinHasher.MAX_LENGTH)});

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.settings_enter_pin)
                .setView(input)
                .setPositiveButton(R.string.settings_verify_pin, null)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.forgot_pin, (d, which) ->
                        activity.startActivity(new Intent(activity, RecoveryActivity.class)))
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        dialog.show();

        // Set after show() so a wrong PIN keeps the dialog open with the reason.
        Button verify = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        verify.setOnClickListener(v -> {
            String pin = input.getText().toString();
            if (pin.isEmpty()) {
                return;
            }
            verify.setEnabled(false);
            CredentialVerifier.verifyPin(activity, pin, result -> {
                if (activity.isFinishing() || activity.isDestroyed() || !dialog.isShowing()) {
                    return;
                }
                verify.setEnabled(true);
                if (result.status == CredentialVerifier.Status.SUCCESS) {
                    dialog.dismiss();
                    AdminSession.grant();
                    action.run();
                } else {
                    input.setText("");
                    input.setError(result.message(activity));
                }
            });
        });
    }
}
