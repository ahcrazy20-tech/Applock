package com.ahcrazy.applock;

import android.content.Context;

import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

/** Dialog for how long an app stays open after it was left. */
final class RelockChoice {

    private static final long[] VALUES = {
            AppLockSettings.RELOCK_IMMEDIATE,
            AppLockSettings.RELOCK_30_SECONDS,
            AppLockSettings.RELOCK_1_MINUTE,
            AppLockSettings.RELOCK_5_MINUTES,
            AppLockSettings.RELOCK_UNTIL_SCREEN_OFF
    };
    private static final int[] LABELS = {
            R.string.relock_now, R.string.relock_30s, R.string.relock_1m, R.string.relock_5m,
            R.string.relock_screen_off
    };

    interface Listener {
        /** Null means the general setting. */
        void onChosen(@Nullable Long timeoutMs);
    }

    private RelockChoice() {
    }

    static int label(long timeoutMs) {
        for (int i = 0; i < VALUES.length; i++) {
            if (VALUES[i] == timeoutMs) {
                return LABELS[i];
            }
        }
        return LABELS[0];
    }

    static void show(Context context, CharSequence title, boolean offerGeneral, @Nullable Long current,
                     Listener listener) {
        List<Long> values = new ArrayList<>();
        List<CharSequence> labels = new ArrayList<>();
        if (offerGeneral) {
            values.add(null);
            labels.add(context.getText(R.string.relock_general));
        }
        for (int i = 0; i < VALUES.length; i++) {
            values.add(VALUES[i]);
            labels.add(context.getText(LABELS[i]));
        }
        new MaterialAlertDialogBuilder(context)
                .setTitle(title)
                .setSingleChoiceItems(labels.toArray(new CharSequence[0]), values.indexOf(current),
                        (dialog, which) -> {
                            listener.onChosen(values.get(which));
                            dialog.dismiss();
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
