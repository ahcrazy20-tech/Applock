package com.ahcrazy.applock;

import android.content.Context;
import android.content.pm.PackageManager;

/** Names of installed apps. */
final class AppNames {

    private AppNames() {
    }

    static CharSequence label(Context context, String packageName) {
        PackageManager packages = context.getPackageManager();
        try {
            return packages.getApplicationLabel(packages.getApplicationInfo(packageName, 0));
        } catch (PackageManager.NameNotFoundException e) {
            return packageName;
        }
    }
}
