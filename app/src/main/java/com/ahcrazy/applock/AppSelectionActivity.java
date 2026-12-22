package com.ahcrazy.applock;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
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
        private final ApplicationInfo source;
        private final String searchName;
        boolean locked;

        AppInfo(String name, ApplicationInfo source, boolean locked) {
            this.name = name;
            this.packageName = source.packageName;
            this.source = source;
            this.searchName = name.toLowerCase(Locale.getDefault());
            this.locked = locked;
        }
    }

    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final AppAdapter adapter = new AppAdapter();
    private List<AppInfo> apps;
    private AppIcons icons;
    private MaterialToolbar toolbar;
    private RecyclerView list;
    private View emptyText;
    private EditText search;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (isFinishing()) {
            return;
        }
        setContentView(R.layout.activity_app_selection);
        icons = new AppIcons(this, getResources().getDimensionPixelSize(R.dimen.app_icon));
        toolbar = findViewById(R.id.toolbar);
        emptyText = findViewById(R.id.emptyText);
        search = findViewById(R.id.searchInput);
        list = findViewById(R.id.appList);
        list.setHasFixedSize(true);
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
            List<AppInfo> loaded = loadApps(app);
            runOnUiThread(() -> {
                findViewById(R.id.loading).setVisibility(View.GONE);
                apps = loaded;
                showMatches();
                showLockedCount();
            });
        });
    }

    @Override
    protected void onDestroy() {
        loader.shutdown();
        if (icons != null) {
            icons.close();
        }
        super.onDestroy();
    }

    private void showMatches() {
        if (apps == null) {
            return;
        }
        String wanted = search.getText().toString().trim().toLowerCase(Locale.getDefault());
        List<AppInfo> matches = new ArrayList<>();
        for (AppInfo app : apps) {
            if (app.searchName.contains(wanted)) {
                matches.add(app);
            }
        }
        boolean first = adapter.getItemCount() == 0 && wanted.isEmpty();
        adapter.submitList(matches, () -> {
            list.scrollToPosition(0);
            if (first) {
                list.setAlpha(0f);
                list.setTranslationY(24 * getResources().getDisplayMetrics().density);
                list.animate().alpha(1f).translationY(0f).setDuration(220L);
            }
        });
        emptyText.setVisibility(matches.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showLockedCount() {
        int locked = 0;
        for (AppInfo app : apps) {
            if (app.locked) {
                locked++;
            }
        }
        toolbar.setSubtitle(getResources().getQuantityString(R.plurals.apps_locked, locked, locked));
    }

    /** Names only: icons are slow to load, so each one is loaded when its row appears. */
    static List<AppInfo> loadApps(Context context) {
        PackageManager packages = context.getPackageManager();
        Set<String> locked = AppLockSettings.getLockedApps(context);
        Set<String> seen = new HashSet<>();
        seen.add(context.getPackageName());
        List<AppInfo> apps = new ArrayList<>();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo info : packages.queryIntentActivities(launcher, 0)) {
            ApplicationInfo app = info.activityInfo.applicationInfo;
            if (seen.add(app.packageName)) {
                apps.add(new AppInfo(app.loadLabel(packages).toString(), app,
                        locked.contains(app.packageName)));
            }
        }
        Collator collator = Collator.getInstance();
        apps.sort((a, b) -> a.locked != b.locked ? (a.locked ? -1 : 1) : collator.compare(a.name, b.name));
        return apps;
    }

    private static final class SameApp extends DiffUtil.ItemCallback<AppInfo> {
        @Override
        public boolean areItemsTheSame(@NonNull AppInfo a, @NonNull AppInfo b) {
            return a == b;
        }

        @Override
        public boolean areContentsTheSame(@NonNull AppInfo a, @NonNull AppInfo b) {
            return true; // Filtering never changes an app, only which ones are listed.
        }
    }

    private final class Row extends RecyclerView.ViewHolder {
        private final ImageView icon;
        private final TextView name;
        private final MaterialSwitch locked;
        private final View relock;
        private AppInfo app;

        Row(View view) {
            super(view);
            icon = view.findViewById(R.id.appIcon);
            name = view.findViewById(R.id.appName);
            locked = view.findViewById(R.id.appSwitch);
            relock = view.findViewById(R.id.appRelock);
            view.setOnClickListener(v -> locked.toggle());
            locked.setOnCheckedChangeListener((button, checked) -> setLocked(checked));
            relock.setOnClickListener(v -> chooseRelock());
        }

        void bind(AppInfo next) {
            app = next;
            icons.show(icon, next.source);
            name.setText(next.name);
            locked.setContentDescription(next.name);
            locked.setChecked(next.locked);
            // Without this, rows play the switch animation while they scroll into view.
            locked.jumpDrawablesToCurrentState();
            relock.setVisibility(next.locked ? View.VISIBLE : View.GONE);
        }

        private void setLocked(boolean checked) {
            if (app.locked == checked) {
                return; // Only showing another app in this row.
            }
            app.locked = checked;
            AppLockSettings.setAppLocked(AppSelectionActivity.this, app.packageName, checked);
            relock.setVisibility(checked ? View.VISIBLE : View.GONE);
            showLockedCount();
        }

        private void chooseRelock() {
            Context context = AppSelectionActivity.this;
            String packageName = app.packageName;
            RelockChoice.show(context, app.name, true,
                    AppLockSettings.getRelockByApp(context).get(packageName),
                    timeoutMs -> AppLockSettings.setRelockForApp(context, packageName, timeoutMs));
        }
    }

    private final class AppAdapter extends ListAdapter<AppInfo, Row> {

        AppAdapter() {
            super(new SameApp());
        }

        @NonNull
        @Override
        public Row onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Row(getLayoutInflater().inflate(R.layout.item_app, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Row row, int position) {
            row.bind(getItem(position));
        }
    }
}
