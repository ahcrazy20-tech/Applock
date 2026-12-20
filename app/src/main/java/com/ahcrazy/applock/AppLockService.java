package com.ahcrazy.applock;

import android.app.Service;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

public class AppLockService extends Service {

    private boolean isRunning = false;
    private Handler handler;
    private Runnable monitorRunnable;
    private String lastPackage = "";

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        isRunning = true;

        monitorRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isRunning) return;
                String currentApp = getForegroundApp();
                if (currentApp != null && !currentApp.equals(getPackageName()) && !currentApp.equals(lastPackage)) {
                    // Here we can trigger lock or check if app is in locked list
                    lastPackage = currentApp;
                }
                handler.postDelayed(this, 1000);
            }
        };
        handler.post(monitorRunnable);
    }

    private String getForegroundApp() {
        UsageStatsManager usageStatsManager = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        long time = System.currentTimeMillis();
        List<UsageStats> appList = usageStatsManager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, time - 1000 * 10, time);
        if (appList != null && appList.size() > 0) {
            SortedMap<Long, UsageStats> mySortedMap = new TreeMap<>();
            for (UsageStats usageStats : appList) {
                mySortedMap.put(usageStats.getLastTimeUsed(), usageStats);
            }
            if (!mySortedMap.isEmpty()) {
                return mySortedMap.get(mySortedMap.lastKey()).getPackageName();
            }
        }
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        isRunning = false;
        if (handler != null && monitorRunnable != null) {
            handler.removeCallbacks(monitorRunnable);
        }
    }

    @Nullable
    @Binding
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
