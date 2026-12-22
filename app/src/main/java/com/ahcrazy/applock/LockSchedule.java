package com.ahcrazy.applock;

/** Daily hours during which the chosen apps are locked. Phone settings stay guarded all day. */
final class LockSchedule {

    final boolean enabled;
    /** Minutes after midnight. The end may be before the start, meaning the next morning. */
    final int startMinute;
    final int endMinute;

    LockSchedule(boolean enabled, int startMinute, int endMinute) {
        this.enabled = enabled;
        this.startMinute = startMinute;
        this.endMinute = endMinute;
    }

    boolean isActive(int minuteOfDay) {
        if (!enabled || startMinute == endMinute) {
            return true;
        }
        return startMinute < endMinute
                ? minuteOfDay >= startMinute && minuteOfDay < endMinute
                : minuteOfDay >= startMinute || minuteOfDay < endMinute;
    }
}
