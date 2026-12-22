package com.ahcrazy.applock;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;

/** Replaces notifications of locked apps with one that names the app but not the content. */
public class NotificationHider extends NotificationListenerService {

    private LockRules.Watcher rules;

    static boolean hasPermission(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(),
                "enabled_notification_listeners");
        return enabled != null && enabled.contains(context.getPackageName() + "/");
    }

    /** Removes the replacement once the owner opened the app. */
    static void clear(Context context, String packageName) {
        context.getSystemService(NotificationManager.class)
                .cancel(packageName, Notifications.ID_HIDDEN);
    }

    @Override
    public void onListenerConnected() {
        stopWatching();
        rules = new LockRules.Watcher(this);
    }

    @Override
    public void onListenerDisconnected() {
        stopWatching();
    }

    @Override
    public void onDestroy() {
        stopWatching();
        super.onDestroy();
    }

    private void stopWatching() {
        if (rules != null) {
            rules.stop();
            rules = null;
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification posted) {
        LockRules.Watcher watcher = rules;
        if (watcher == null || !shouldHide(watcher.get(), posted)) {
            return;
        }
        cancelNotification(posted.getKey());
        Notification original = posted.getNotification();
        if ((original.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
            return;
        }
        String packageName = posted.getPackageName();
        CharSequence app = AppNames.label(this, packageName);
        getSystemService(NotificationManager.class).notify(packageName, Notifications.ID_HIDDEN,
                new NotificationCompat.Builder(this, Notifications.hiddenChannel(this))
                        .setSmallIcon(R.drawable.ic_lock)
                        .setContentTitle(app)
                        .setContentText(getString(R.string.hidden_notification))
                        // Opens the app as usual, which brings up the lock screen first.
                        .setContentIntent(original.contentIntent)
                        .setAutoCancel(true)
                        .build());
    }

    private boolean shouldHide(LockRules current, StatusBarNotification posted) {
        String packageName = posted.getPackageName();
        String category = posted.getNotification().category;
        return current.hideNotifications && current.protectionEnabled
                && posted.isClearable()
                && !Notification.CATEGORY_CALL.equals(category)
                && !Notification.CATEGORY_ALARM.equals(category)
                && current.lockedAppsNow().contains(packageName)
                && LockStateManager.getInstance().getState(packageName, SystemClock.elapsedRealtime(),
                current.relockTimeoutMs(packageName)) != LockStateManager.LockState.UNLOCKED;
    }
}
