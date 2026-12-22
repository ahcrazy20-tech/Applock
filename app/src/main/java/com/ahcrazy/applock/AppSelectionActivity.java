package com.ahcrazy.applock;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.materialswitch.MaterialSwitch;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Searchable list of installed apps; locked apps come first. */
public class AppSelectionActivity extends SecureActivity {

    static final class AppInfo {
        final String name;
        final String packageName;
        final Drawable icon;
        boolean locked;

        AppInfo(String name, String packageName, Drawable icon, boolean locked) {
            this.name = name;
            this.packageName = packageName;
            this.icon = icon;
            this.locked = locked;
        }
    }

    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final AppAdapter adapter = new AppAdapter();
    private View emptyText;
    private EditText search;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (isFinishing()) {
            return;
        }
        setContentView(R.layout.activity_app_selection);
        emptyText = findViewById(R.id.emptyText);
        search = findViewById(R.id.searchInput);
        RecyclerView list = findViewById(R.id.appList);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                showMatches();
            }
        });

        Context app = getApplicationContext();
        loader.execute(() -> {
            List<AppInfo> apps = loadApps(app);
            runOnUiThread(() -> {
                findViewById(R.id.loading).setVisibility(View.GONE);
                adapter.all = apps;
                showMatches();
            });
        });
    }

    @Override
    protected void onDestroy() {
        loader.shutdown();
        super.onDestroy();
    }

    private void showMatches() {
        adapter.filter(search.getText().toString());
        boolean loaded = findViewById(R.id.loading).getVisibility() == View.GONE;
        emptyText.setVisibility(loaded && adapter.shown.isEmpty() ? View.VISIBLE : View.GONE);
    }

    static List<AppInfo> loadApps(Context context) {
        PackageManager packages = context.getPackageManager();
        Set<String> locked = AppLockSettings.getLockedApps(context);
        Set<String> seen = new HashSet<>();
        seen.add(context.getPackageName());
        List<AppInfo> apps = new ArrayList<>();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo info : packages.queryIntentActivities(launcher, 0)) {
            String packageName = info.activityInfo.packageName;
            if (seen.add(packageName)) {
                apps.add(new AppInfo(info.activityInfo.applicationInfo.loadLabel(packages).toString(),
                        packageName, info.activityInfo.applicationInfo.loadIcon(packages),
                        locked.contains(packageName)));
            }
        }
        Collator collator = Collator.getInstance();
        apps.sort((a, b) -> a.locked != b.locked ? (a.locked ? -1 : 1) : collator.compare(a.name, b.name));
        return apps;
    }

    private static final class AppAdapter extends RecyclerView.Adapter<AppAdapter.Row> {
        private List<AppInfo> all = new ArrayList<>();
        private List<AppInfo> shown = new ArrayList<>();

        static final class Row extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView name;
            final MaterialSwitch locked;
            final View relock;

            Row(View view) {
                super(view);
                icon = view.findViewById(R.id.appIcon);
                name = view.findViewById(R.id.appName);
                locked = view.findViewById(R.id.appSwitch);
                relock = view.findViewById(R.id.appRelock);
            }
        }

        @android.annotation.SuppressLint("NotifyDataSetChanged") // The whole list changes.
        void filter(String query) {
            String wanted = query.trim().toLowerCase(Locale.getDefault());
            shown = new ArrayList<>();
            for (AppInfo app : all) {
                if (app.name.toLowerCase(Locale.getDefault()).contains(wanted)) {
                    shown.add(app);
                }
            }
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Row onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Row(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_app, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Row row, int position) {
            AppInfo app = shown.get(position);
            row.icon.setImageDrawable(app.icon);
            row.name.setText(app.name);
            row.locked.setOnCheckedChangeListener(null);
            row.locked.setChecked(app.locked);
            row.locked.setContentDescription(app.name);
            row.locked.setOnCheckedChangeListener((button, checked) -> {
                app.locked = checked;
                AppLockSettings.setAppLocked(button.getContext(), app.packageName, checked);
                row.relock.setVisibility(checked ? View.VISIBLE : View.GONE);
            });
            row.relock.setVisibility(app.locked ? View.VISIBLE : View.GONE);
            row.relock.setOnClickListener(v -> {
                Context context = v.getContext();
                RelockChoice.show(context, app.name, true,
                        AppLockSettings.getRelockByApp(context).get(app.packageName),
                        timeoutMs -> AppLockSettings.setRelockForApp(context, app.packageName, timeoutMs));
            });
            row.itemView.setOnClickListener(v -> row.locked.toggle());
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }
    }
}
