package com.ahcrazy.applock;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.Log;

/** The accessibility switch in the phone's settings, as opposed to whether the engine is connected. */
final class AccessibilitySwitch {

    private static final String TAG = "AccessibilitySwitch";

    private AccessibilitySwitch() {
    }

    static boolean isOn(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) {
            return false;
        }
        for (String name : enabled.split(":")) {
            if (component(context).equals(ComponentName.unflattenFromString(name))) {
                return true;
            }
        }
        return false;
    }

    /**
     * After "Stop" in the list of active apps the switch still says on, but Android does not connect
     * the engine again. Turning the component off and on makes it read its list of engines anew.
     */
    static void reconnectIfStuck(Context context) {
        if (AppLockAccessibilityService.isServiceConnected() || !isOn(context)) {
            return;
        }
        Log.w(TAG, "The accessibility engine is on but not connected; asking for it again");
        PackageManager packages = context.getPackageManager();
        packages.setComponentEnabledSetting(component(context),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        packages.setComponentEnabledSetting(component(context),
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
    }

    private static ComponentName component(Context context) {
        return new ComponentName(context, AppLockAccessibilityService.class);
    }
}
