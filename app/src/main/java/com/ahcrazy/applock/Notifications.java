package com.ahcrazy.applock;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;

/** Notification channels. */
final class Notifications {

    static final int ID_HEALTH = 1002;
    static final int ID_HIDDEN = 1003;
    static final int ID_NEW_APP = 1004;
    static final int ID_UPDATE = 1005;

    private Notifications() {
    }

    static String serviceChannel(Context context) {
        return channel(context, "applock_service_channel", R.string.channel_service,
                NotificationManager.IMPORTANCE_LOW);
    }

    static String alertChannel(Context context) {
        return channel(context, "applock_alerts", R.string.channel_alerts,
                NotificationManager.IMPORTANCE_HIGH);
    }

    static String hiddenChannel(Context context) {
        return channel(context, "applock_hidden", R.string.channel_hidden,
                NotificationManager.IMPORTANCE_DEFAULT);
    }

    static String newAppChannel(Context context) {
        return channel(context, "applock_new_apps", R.string.channel_new_apps,
                NotificationManager.IMPORTANCE_DEFAULT);
    }

    static String updateChannel(Context context) {
        return channel(context, "applock_updates", R.string.channel_updates,
                NotificationManager.IMPORTANCE_LOW);
    }

    private static String channel(Context context, String id, int name, int importance) {
        context.getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(id, context.getString(name), importance));
        return id;
    }
}
