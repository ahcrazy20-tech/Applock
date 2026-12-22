package com.ahcrazy.applock;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AppSelectionActivity extends AppCompatActivity {

    public static final String PREF_NAME = "AppLockPrefs";
    public static final String KEY_LOCKED_APPS = "locked_apps";

    private List<AppInfo> appList = new ArrayList<>();
    private AppAdapter adapter;
    private SharedPreferences prefs;

    public static class AppInfo {
        String name;
        String packageName;
        Drawable icon;
        boolean isLocked;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFlags(
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
                android.view.WindowManager.LayoutParams.FLAG_SECURE
        );
        setContentView(R.layout.activity_app_selection);

        prefs = AppLockSettings.prefs(this);
        ListView listView = findViewById(R.id.listViewApps);

        loadInstalledApps();

        adapter = new AppAdapter(this, appList);
        listView.setAdapter(adapter);

        listView.setOnItemClickListener((parent, view, position, id) -> {
            AppInfo info = appList.get(position);
            info.isLocked = !info.isLocked;
            saveLockedApps();
            adapter.notifyDataSetChanged();
        });
    }

    private void loadInstalledApps() {
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> packages = pm.getInstalledApplications(PackageManager.MATCH_ALL);
        Set<String> lockedSet = AppLockSettings.getLockedApps(this);

        for (ApplicationInfo appInfo : packages) {
            // Filter out system apps if desired, or keep all non-system / launchable apps
            if (pm.getLaunchIntentForPackage(appInfo.packageName) != null && !appInfo.packageName.equals(getPackageName())) {
                AppInfo info = new AppInfo();
                info.name = pm.getApplicationLabel(appInfo).toString();
                info.packageName = appInfo.packageName;
                try {
                    info.icon = pm.getApplicationIcon(appInfo.packageName);
                } catch (Exception e) {
                    info.icon = getDrawable(android.R.drawable.sym_def_app_icon);
                }
                info.isLocked = lockedSet.contains(appInfo.packageName);
                appList.add(info);
            }
        }

        // Sort alphabetically
        Collections.sort(appList, (a, b) -> a.name.compareToIgnoreCase(b.name));
    }

    private void saveLockedApps() {
        Set<String> lockedSet = new HashSet<>();
        for (AppInfo info : appList) {
            if (info.isLocked) {
                lockedSet.add(info.packageName);
            }
        }
        AppLockSettings.setLockedApps(this, lockedSet);
    }

    private static class AppAdapter extends BaseAdapter {
        private final Context context;
        private final List<AppInfo> apps;

        public AppAdapter(Context context, List<AppInfo> apps) {
            this.context = context;
            this.apps = apps;
        }

        @Override
        public int getCount() {
            return apps.size();
        }

        @Override
        public Object getItem(int position) {
            return apps.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (convertView == null) {
                convertView = LayoutInflater.from(context).inflate(R.layout.item_app, parent, false);
            }

            AppInfo info = apps.get(position);

            ImageView icon = convertView.findViewById(R.id.appIcon);
            TextView name = convertView.findViewById(R.id.appName);
            TextView pkg = convertView.findViewById(R.id.appPackage);
            CheckBox checkBox = convertView.findViewById(R.id.appCheckbox);

            icon.setImageDrawable(info.icon);
            name.setText(info.name);
            pkg.setText(info.packageName);
            checkBox.setChecked(info.isLocked);

            return convertView;
        }
    }
}
