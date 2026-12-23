#!/usr/bin/env bash
# Owner mode prototype: Android itself stops and hides one app, it comes back with its data, and the
# recovery code undoes everything. Needs a fresh emulator without accounts on which adb root works.
set -u
PKG=com.ahcrazy.applock
ADMIN=$PKG/.AppLockDeviceAdminReceiver
CODE=2345-6789-ABCD-EFGH
failed=0

boot_done() {
  adb wait-for-device
  until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done
  adb root > /dev/null; sleep 3; adb wait-for-device
  sleep 15
  adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard
}
check() { # check "name" command...
  local name=$1; shift
  if "$@"; then echo "RESULT ok: $name"; else echo "RESULT FAILED: $name"; failed=1; fi
}
no() { ! "$@"; }
step() {
  local out
  out=$(adb shell am instrument -w -e class "$PKG.OwnerModeSetup#$1" -e target $TARGET -e code $CODE \
    $PKG.test/androidx.test.runner.AndroidJUnitRunner)
  grep -q '^OK (1 test)' <<< "$out" || { echo "$out"; return 1; }
}
front() { adb shell dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'; }
opens() {
  adb shell input keyevent KEYCODE_HOME; sleep 2
  adb shell am start -n "$ACTIVITY" 2>&1 | sed 's/^/  /'
  for _ in 1 2 3 4 5 6 7 8; do sleep 1; front | grep -q "$TARGET/" && return 0; done
  echo "  in front: $(front)"; return 1
}
in_launcher() {
  adb shell cmd package query-activities --brief -a android.intent.action.MAIN \
    -c android.intent.category.LAUNCHER | grep -q "$TARGET/"
}
in_recents() { adb shell dumpsys activity recents | grep -E '^ *\* Recent' | grep -q "$TARGET"; }
running() { [ -n "$(adb shell pidof $TARGET | tr -d '\r')" ]; }
data_kept() { adb shell cat /data/data/$TARGET/files/applock-marker 2>/dev/null | grep -q keep-me; }
is_owner() { adb shell dumpsys device_policy | grep -A4 'Device Owner' | grep -q $PKG; }
# Android tells the admin first and removes it a moment later.
admin_removed() {
  for _ in $(seq 20); do
    adb shell dumpsys device_policy | sed -n '/Enabled Device Admins/,/^ *$/p' | grep -q "$PKG/" || return 0
    sleep 1
  done
  adb shell dumpsys device_policy | grep -n "$PKG"; return 1
}
restricted() { adb shell dumpsys user | grep -q "no_safe_boot"; }
safe_mode() { adb shell dumpsys window | grep -oE 'mSafeMode=(true|false)' | grep -q true; }
applock_pid() { adb shell pidof $PKG | tr -d '\r'; }
stop_applock() {
  adb shell am force-stop $PKG; sleep 2
  # Android 15 does not force-stop a device owner, so end its process the way low memory would.
  [ -z "$(applock_pid)" ] || { echo "  Android refused to force-stop AppLock"; adb shell kill -9 $(applock_pid); sleep 1; }
  [ -z "$(applock_pid)" ]
}
undo_by_adb() {
  local out
  out=$(adb shell am broadcast -n $PKG/.OwnerRecoveryReceiver --es code "$1")
  echo "  $out"; grep -q "$2" <<< "$out"
}
picture() { # the log is the only way to see the screen
  adb exec-out screencap -p > screen.png
  python3 - "$1" <<'P'
import base64, io, sys
from PIL import Image
im = Image.open('screen.png').convert('RGB'); im.thumbnail((540, 1170))
b = io.BytesIO(); im.save(b, 'JPEG', quality=60)
d = base64.b64encode(b.getvalue()).decode()
for i in range(0, len(d), 4000): print('IMG', sys.argv[1], d[i:i+4000])
P
}

pip install -q --break-system-packages pillow 2>&1 | tail -n 1
boot_done
adb shell svc power stayon true
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
for TARGET in com.google.android.contacts com.android.contacts com.google.android.deskclock com.android.deskclock; do
  adb shell pm path $TARGET | grep -q package: && break
done
ACTIVITY=$(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN \
  -c android.intent.category.LAUNCHER $TARGET | tail -n 1 | tr -d '\r')
echo "Android $(adb shell getprop ro.build.version.release), app under test: $ACTIVITY"

# On Android 17 the app asks for permissions when it opens, and that dialog would be in front of it.
for permission in $(adb shell dumpsys package $TARGET | tr -d '\r' | sed -n '/requested permissions:/,/install permissions:/p' |
    grep -oE 'android\.permission\.[A-Z_0-9]+' | sort -u); do
  adb shell pm grant $TARGET $permission > /dev/null 2>&1 < /dev/null
done

echo "== before owner mode"
check "the app opens" opens
adb shell "mkdir -p /data/data/$TARGET/files; echo keep-me > /data/data/$TARGET/files/applock-marker"
check "test data was written" data_kept
check "nothing can be stopped while AppLock is a normal app" step saveCode
adb shell dpm set-device-owner $ADMIN
check "AppLock is the device owner" is_owner
check "refuses to stop an app when there is no recovery code" step refuseWithoutCode

echo "== suspended"
check "the app opens" opens
check "it is in the open-apps list" in_recents
check "Android stops the app" step suspend
check "it does not open" no opens
sleep 1; picture suspended
check "it is gone from the open-apps list" no in_recents
adb shell input keyevent KEYCODE_APP_SWITCH; sleep 3; picture suspended-recents
check "its icon stays" in_launcher
echo "  process still running in the background: $(running && echo yes || echo no)"
check "AppLock is stopped" stop_applock
check "it does not open while AppLock is not running" no opens
check "Android resumes it" step resume
check "it opens again" opens
check "its data is still there" data_kept

echo "== hidden"
check "Android hides the app" step hide
check "it is gone from the launcher" no in_launcher
check "it does not open" no opens
check "Android shows it again" step show
check "it is back in the launcher" in_launcher
check "it opens again" opens
check "its data is still there" data_kept

echo "== restart in safe mode, everything on"
check "stop, hide and block safe mode" step suspendHideAndBlockSafeMode
check "safe mode is blocked" restricted
check "AppLock cannot be uninstalled" no eval "adb shell pm uninstall $PKG 2>&1 | grep -q Success"
adb shell setprop persist.sys.safemode 1; adb reboot; sleep 10; boot_done
check "the phone did not enter safe mode" no safe_mode
check "AppLock is still the owner" is_owner
check "the app is still hidden" no in_launcher
check "the app does not open" no opens

echo "== recovery code from a computer, after AppLock lost its encryption keys"
check "keys deleted" step loseKeys
check "a wrong code is refused" undo_by_adb AAAA-AAAA-AAAA-AAAA refused
check "and changes nothing" is_owner
check "the right code works" undo_by_adb $CODE "everything undone"
check "AppLock is no longer the owner" no is_owner
check "nor a device admin" admin_removed
check "safe mode is allowed" no restricted
check "the app is back in the launcher" in_launcher
check "the app opens" opens
check "its data is still there" data_kept

echo "== recovery code on the screen"
check "new code" step saveCode
adb shell dpm set-device-owner $ADMIN
check "stop, hide and block safe mode again" step suspendHideAndBlockSafeMode
check "the app does not open" no opens
check "undone on the screen" step undoOnScreen
check "AppLock is no longer the owner" no is_owner
check "safe mode is allowed" no restricted
check "the app opens" opens
check "its data is still there" data_kept

echo "== the phone is normal again"
adb shell setprop persist.sys.safemode 1; adb reboot; sleep 10; boot_done
check "safe mode works again" safe_mode
check "AppLock can be uninstalled" eval "adb shell pm uninstall $PKG 2>&1 | grep -q Success"
adb logcat -d -v brief -s OwnerMode AndroidRuntime | tail -n 40
exit $failed
