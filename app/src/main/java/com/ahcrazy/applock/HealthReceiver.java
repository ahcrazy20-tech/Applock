package com.ahcrazy.applock;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

/** Every half hour: restarts the service if the phone stopped it, or tells the owner. */
public class HealthReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!AppLockSettings.isProtectionEnabled(context)) {
            return;
        }
        AppUpdater.checkInBackground(context, goAsync()::finish);
        if (!AppLockService.isRunning() && ProtectionController.startIfEnabled(context)) {
            return; // The service checks everything else once it runs.
        }
        ProtectionHealth.notifyOwner(context);
    }

    static void schedule(Context context) {
        context.getSystemService(AlarmManager.class).setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_HALF_HOUR,
                AlarmManager.INTERVAL_HALF_HOUR, pendingIntent(context));
    }

    static void cancel(Context context) {
        context.getSystemService(AlarmManager.class).cancel(pendingIntent(context));
    }

    private static PendingIntent pendingIntent(Context context) {
        return PendingIntent.getBroadcast(context, 0, new Intent(context, HealthReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
