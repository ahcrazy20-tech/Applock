package com.ahcrazy.applock;

import android.app.Activity;
import android.content.Intent;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.function.Consumer;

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
        if (AppLockSettings.isPattern(activity)) {
            askPattern(activity, action);
        } else {
            askPin(activity, action);
        }
    }

    private static void askPin(Activity activity, Runnable action) {
        EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint(R.string.settings_pin_hint);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PinHasher.MAX_LENGTH)});

        AlertDialog dialog = show(builder(activity, R.string.settings_enter_pin, R.string.forgot_pin, input)
                .setPositiveButton(R.string.settings_verify_pin, null));

        // Set after show() so a wrong PIN keeps the dialog open with the reason.
        Button verify = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        verify.setOnClickListener(v -> {
            String pin = input.getText().toString();
            if (pin.isEmpty()) {
                return;
            }
            verify.setEnabled(false);
            verify(activity, dialog, pin, action, message -> {
                verify.setEnabled(true);
                input.setText("");
                input.setError(message);
            });
        });
    }

    private static void askPattern(Activity activity, Runnable action) {
        PatternView pattern = new PatternView(activity, null);
        AlertDialog dialog = show(builder(activity, R.string.enter_pattern, R.string.forgot_pattern, pattern)
                // Reserves the line that later shows what went wrong.
                .setMessage(" "));
        pattern.setListener(digits -> {
            pattern.setEnabled(false);
            verify(activity, dialog, digits, action, message -> {
                pattern.setEnabled(true);
                pattern.clear();
                dialog.setMessage(message);
            });
        });
    }

    private static AlertDialog.Builder builder(Activity activity, int title, int forgot, View input) {
        return new MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .setView(padded(input))
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(forgot, (dialog, which) ->
                        activity.startActivity(new Intent(activity, RecoveryActivity.class)));
    }

    private static AlertDialog show(AlertDialog.Builder builder) {
        AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        dialog.show();
        return dialog;
    }

    private static void verify(Activity activity, AlertDialog dialog, String secret, Runnable action,
                               Consumer<String> onRefused) {
        CredentialVerifier.verifyPin(activity, secret, result -> {
            if (activity.isFinishing() || activity.isDestroyed() || !dialog.isShowing()) {
                return;
            }
            if (result.status == CredentialVerifier.Status.SUCCESS) {
                dialog.dismiss();
                AdminSession.grant();
                action.run();
            } else {
                onRefused.accept(result.message(activity));
            }
        });
    }

    private static View padded(View input) {
        FrameLayout frame = new FrameLayout(input.getContext());
        int side = Math.round(20 * input.getResources().getDisplayMetrics().density);
        frame.setPadding(side, side / 2, side, 0);
        frame.addView(input, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        return frame;
    }
}
