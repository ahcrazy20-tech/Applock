package com.ahcrazy.applock;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.UserManager;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Prototype: lets Android itself stop or hide an app instead of covering it. Works only on a phone
 * where AppLock was made the device owner from a computer, and does nothing on any other:
 * {@code adb shell dpm set-device-owner com.ahcrazy.applock/.AppLockDeviceAdminReceiver}
 *
 * <p>No screen turns it on yet. The way out ({@link #undoEverything}) is reachable from
 * {@link RecoveryActivity} and, when AppLock's screens cannot be used, from
 * {@link OwnerRecoveryReceiver}.
 */
final class OwnerMode {

    private static final String TAG = "OwnerMode";

    private OwnerMode() {
    }

    static boolean isActive(Context context) {
        DevicePolicyManager dpm = context.getSystemService(DevicePolicyManager.class);
        return dpm != null && dpm.isDeviceOwnerApp(context.getPackageName());
    }

    /** A suspended app keeps its icon and data but cannot be opened. False when Android refused. */
    static boolean setSuspended(Context context, String packageName, boolean suspended) {
        if (!isActive(context) || (suspended && !canRestrict(context, packageName))) {
            return false;
        }
        try {
            return policy(context).setPackagesSuspended(
                    admin(context), new String[]{packageName}, suspended).length == 0;
        } catch (RuntimeException e) {
            Log.e(TAG, "Could not change suspension", e);
            return false;
        }
    }

    /** A hidden app keeps its data but looks uninstalled. False when Android refused. */
    static boolean setHidden(Context context, String packageName, boolean hidden) {
        if (!isActive(context) || (hidden && !canRestrict(context, packageName))) {
            return false;
        }
        try {
            return policy(context).setApplicationHidden(admin(context), packageName, hidden);
        } catch (RuntimeException e) {
            Log.e(TAG, "Could not change hiding", e);
            return false;
        }
    }

    /** Safe mode starts the phone without AppLock's own screens. */
    static boolean setSafeModeBlocked(Context context, boolean blocked) {
        if (!isActive(context) || (blocked && !AppLockSettings.keepRecoveryCodeReadable(context))) {
            return false;
        }
        if (blocked) {
            policy(context).addUserRestriction(admin(context), UserManager.DISALLOW_SAFE_BOOT);
        } else {
            policy(context).clearUserRestriction(admin(context), UserManager.DISALLOW_SAFE_BOOT);
        }
        return true;
    }

    /** Never without a working recovery code, and never AppLock itself. */
    private static boolean canRestrict(Context context, String packageName) {
        return !context.getPackageName().equals(packageName)
                && AppLockSettings.keepRecoveryCodeReadable(context);
    }

    /**
     * Restores every app, lifts every restriction and gives up device ownership. Asks Android what
     * is restricted instead of trusting AppLock's own records, so it works even if those are lost.
     *
     * @return the apps that are still stopped or hidden. Ownership is kept while there are any,
     * because without it AppLock could not try again.
     */
    static List<String> undoEverything(Context context) {
        List<String> left = new ArrayList<>();
        if (!isActive(context)) {
            return left;
        }
        DevicePolicyManager dpm = policy(context);
        ComponentName admin = admin(context);
        // MATCH_UNINSTALLED_PACKAGES is what makes hidden apps appear in the list.
        for (ApplicationInfo app : context.getPackageManager().getInstalledApplications(
                PackageManager.MATCH_UNINSTALLED_PACKAGES)) {
            if (!restore(dpm, admin, app.packageName)) {
                left.add(app.packageName);
            }
        }
        Bundle restrictions = dpm.getUserRestrictions(admin);
        for (String restriction : restrictions.keySet()) {
            try {
                dpm.clearUserRestriction(admin, restriction);
            } catch (RuntimeException e) {
                // Giving up ownership lifts it as well.
                Log.w(TAG, "Could not clear " + restriction, e);
            }
        }
        if (left.isEmpty()) {
            giveUpOwnership(context, dpm);
        }
        return left;
    }

    private static boolean restore(DevicePolicyManager dpm, ComponentName admin, String packageName) {
        try {
            // Hidden first: Android cannot find a hidden app to resume it.
            if (dpm.isApplicationHidden(admin, packageName)
                    && !dpm.setApplicationHidden(admin, packageName, false)
                    && dpm.isApplicationHidden(admin, packageName)) {
                return false;
            }
            return !dpm.isPackageSuspended(admin, packageName)
                    || dpm.setPackagesSuspended(admin, new String[]{packageName}, false).length == 0;
        } catch (PackageManager.NameNotFoundException e) {
            return true; // Only the data of an uninstalled app is left.
        } catch (RuntimeException e) {
            Log.e(TAG, "Could not restore " + packageName, e);
            return false;
        }
    }

    // Deprecated because companies should reset their phones; for an owner's own phone it is right.
    @SuppressWarnings("deprecation")
    private static void giveUpOwnership(Context context, DevicePolicyManager dpm) {
        dpm.clearDeviceOwnerApp(context.getPackageName());
    }

    private static DevicePolicyManager policy(Context context) {
        return context.getSystemService(DevicePolicyManager.class);
    }

    private static ComponentName admin(Context context) {
        return AppLockDeviceAdminReceiver.getComponentName(context);
    }
}
