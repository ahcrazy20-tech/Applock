package com.ahcrazy.applock;

import android.app.Activity;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

/**
 * Asks for the settings PIN before running a protected action (opening the app list, starting or
 * stopping the service). When no PIN is set the action runs straight away.
 */
public final class PinGate {

    public interface OnUnlocked {
        void run();
    }

    private PinGate() {
    }

    public static void require(Activity activity, OnUnlocked action) {
        if (!AppLockSettings.hasPin(activity)) {
            action.run();
            return;
        }
        EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint(R.string.settings_pin_hint);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.settings_enter_pin)
                .setView(input)
                .setPositiveButton(R.string.settings_verify_pin, (dialog, which) -> {
                    if (AppLockSettings.verifyPin(activity, input.getText().toString().trim())) {
                        action.run();
                    } else {
                        Toast.makeText(activity, R.string.settings_pin_wrong, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
