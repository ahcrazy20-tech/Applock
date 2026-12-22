package com.ahcrazy.applock;

import android.app.LocaleManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.LocaleList;
import android.os.SystemClock;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** The names under which a launcher may show the locked apps. Used from one thread. */
final class LockedAppLabels {

    private static final long REFRESH_MS = 10 * 60_000L;

    private final Context context;
    private Set<String> forApps = Collections.emptySet();
    private LocaleList forLocales;
    private long loadedAtMs;
    private Map<String, String> labels = Collections.emptyMap();

    LockedAppLabels(Context context) {
        this.context = context.getApplicationContext();
    }

    /** Normalized name to package name. */
    Map<String, String> get(Set<String> lockedApps) {
        long now = SystemClock.elapsedRealtime();
        LocaleList locales = systemLocales();
        if (!lockedApps.equals(forApps) || !locales.equals(forLocales) || now - loadedAtMs > REFRESH_MS) {
            Map<String, String> loaded = new HashMap<>();
            for (String packageName : lockedApps) {
                load(packageName, locales, loaded);
            }
            labels = loaded;
            forApps = lockedApps;
            forLocales = locales;
            loadedAtMs = now;
        }
        return labels;
    }

    private void load(String packageName, LocaleList locales, Map<String, String> into) {
        PackageManager packages = context.getPackageManager();
        try {
            ApplicationInfo app = packages.getApplicationInfo(packageName, 0);
            add(into, packages.getApplicationLabel(app), packageName);
            Configuration configuration = new Configuration(context.getResources().getConfiguration());
            configuration.setLocales(locales);
            Resources resources = context.createPackageContext(packageName, 0)
                    .createConfigurationContext(configuration).getResources();
            add(into, text(resources, app.labelRes), packageName);
            // Cards are often named after the screen that started the app, not the app itself.
            Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setPackage(packageName);
            for (ResolveInfo info : packages.queryIntentActivities(launch, 0)) {
                add(into, info.loadLabel(packages), packageName);
                add(into, text(resources, info.activityInfo.labelRes), packageName);
            }
        } catch (PackageManager.NameNotFoundException e) {
            // A locked app that is not installed right now has no preview either.
        }
    }

    private static CharSequence text(Resources resources, int id) {
        try {
            return id == 0 ? null : resources.getText(id);
        } catch (Resources.NotFoundException e) {
            return null;
        }
    }

    private static void add(Map<String, String> into, CharSequence label, String packageName) {
        String name = label == null ? "" : RecentsScanner.normalize(label);
        if (!name.isEmpty()) {
            into.put(name, packageName);
        }
    }

    /** The launcher follows the phone's language even when AppLock was set to another one. */
    private LocaleList systemLocales() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LocaleManager manager = context.getSystemService(LocaleManager.class);
            if (manager != null) {
                return manager.getSystemLocales();
            }
        }
        return Resources.getSystem().getConfiguration().getLocales();
    }
}
