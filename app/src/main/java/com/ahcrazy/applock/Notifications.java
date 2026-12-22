package com.ahcrazy.applock;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;

/** Notification channels. */
final class Notifications {

    static final int ID_HEALTH = 1002;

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

    private static String channel(Context context, String id, int name, int importance) {
        context.getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(id, context.getString(name), importance));
        return id;
    }
}
