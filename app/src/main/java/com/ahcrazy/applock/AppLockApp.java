package com.ahcrazy.applock;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Tracks whether one of AppLock's own screens, other than the lock screen, is visible. */
public class AppLockApp extends Application {

    private static volatile int visibleScreens;

    static boolean isOwnScreenVisible() {
        return visibleScreens > 0;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Appearance.applyNightMode(this);
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(@NonNull Activity activity) {
                if (!(activity instanceof UnlockActivity)) {
                    visibleScreens++;
                }
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
                if (!(activity instanceof UnlockActivity)) {
                    visibleScreens = Math.max(0, visibleScreens - 1);
                }
            }

            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) {
            }

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) {
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
            }
        });
    }
}
