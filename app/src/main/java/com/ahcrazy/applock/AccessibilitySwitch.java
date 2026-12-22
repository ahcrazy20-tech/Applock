package com.ahcrazy.applock;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;

/** The accessibility switch in the phone's settings, as opposed to whether the engine is connected. */
final class AccessibilitySwitch {

    private AccessibilitySwitch() {
    }

    /**
     * After "Stop" in the list of active apps the switch still says on, but Android connects the
     * engine again only when the owner turns the switch off and on, or after a restart.
     */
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

    private static ComponentName component(Context context) {
        return new ComponentName(context, AppLockAccessibilityService.class);
    }
}
