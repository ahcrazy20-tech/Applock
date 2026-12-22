package com.ahcrazy.applock;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import androidx.core.app.NotificationCompat;

/** Offers to lock an app that was just installed. Locking needs no PIN; unlocking always does. */
public class NewAppReceiver extends BroadcastReceiver {

    static final String ACTION_LOCK = "com.ahcrazy.applock.LOCK_NEW_APP";
    static final String EXTRA_PACKAGE = "package";

    static IntentFilter installFilter() {
        IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        filter.addDataScheme("package");
        return filter;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (ACTION_LOCK.equals(intent.getAction())) {
            String packageName = intent.getStringExtra(EXTRA_PACKAGE);
            if (packageName != null) {
                AppLockSettings.setAppLocked(context, packageName, true);
                context.getSystemService(NotificationManager.class)
                        .cancel(packageName, Notifications.ID_NEW_APP);
            }
        } else if (Intent.ACTION_PACKAGE_ADDED.equals(intent.getAction())
                && !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false) && intent.getData() != null) {
            offerLock(context, intent.getData().getSchemeSpecificPart());
        }
    }

    private void offerLock(Context context, String packageName) {
        if (!AppLockSettings.isNewAppPromptEnabled(context) || !AppLockSettings.hasPin(context)
                || AppLockSettings.getLockedApps(context).contains(packageName)
                || context.getPackageManager().getLaunchIntentForPackage(packageName) == null) {
            return;
        }
        PendingIntent lock = PendingIntent.getBroadcast(context, packageName.hashCode(),
                new Intent(context, NewAppReceiver.class).setAction(ACTION_LOCK)
                        .putExtra(EXTRA_PACKAGE, packageName),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        context.getSystemService(NotificationManager.class).notify(packageName, Notifications.ID_NEW_APP,
                new NotificationCompat.Builder(context, Notifications.newAppChannel(context))
                        .setSmallIcon(R.drawable.ic_lock)
                        .setContentTitle(context.getString(R.string.new_app_title,
                                AppNames.label(context, packageName)))
                        .setContentText(context.getString(R.string.new_app_text))
                        .addAction(0, context.getString(R.string.new_app_lock), lock)
                        .setAutoCancel(true)
                        .build());
    }
}
