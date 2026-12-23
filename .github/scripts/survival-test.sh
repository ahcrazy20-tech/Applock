#!/usr/bin/env bash
# Locked apps must stay locked after AppLock is closed from outside: swiped away in the open-apps
# screen, killed by the phone, or stopped with the "Stop" button of the active-apps list.
# Runs against a connected emulator on which adb root works.
# Usage: survival-test.sh usage|accessibility|accessibility-only [max seconds]
set -u
engine=$1
MAX=${2:-60}
PKG=com.ahcrazy.applock
LOCKED=com.android.settings
SERVICE=$PKG/$PKG.AppLockAccessibilityService
failed=0

adb root > /dev/null; adb wait-for-device
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell svc power stayon true
adb shell appops set $PKG GET_USAGE_STATS $([ "$engine" = accessibility-only ] && echo ignore || echo allow)
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow

front() { adb shell dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'; }
pids() { adb shell pidof $PKG | tr -d '\r'; }
home() { adb shell input keyevent KEYCODE_HOME; sleep 1; }

# Opens the locked app like a stranger would; true when the lock screen comes up.
locked() {
  home
  adb shell am start -a android.settings.SETTINGS > /dev/null 2>&1
  for _ in 1 2 3 4 5 6; do sleep 1; front | grep -q UnlockActivity && return 0; done
  return 1
}

# The test runner stops the whole app, which also switches its accessibility service off.
prepare() {
  adb shell settings delete secure enabled_accessibility_services > /dev/null
  adb shell am instrument -w -e class $PKG.SurvivalSetup -e lock $LOCKED \
    $PKG.test/androidx.test.runner.AndroidJUnitRunner | grep -E '^OK|FAIL|Error'
  if [ "$1" != usage ]; then
    adb shell settings put secure enabled_accessibility_services $SERVICE
    adb shell settings put secure accessibility_enabled 1
  fi
  adb shell am start -n $PKG/.MainActivity > /dev/null
  # Pressing Home before a cold emulator has shown AppLock would mean it never started protection.
  local started=$SECONDS
  until adb shell dumpsys activity services $PKG | grep -q isForeground=true; do
    [ $((SECONDS - started)) -lt 60 ] || { echo "  protection did not start: $(front)"; break; }
    sleep 1
    # The end of the test runner can still take the app down right after it was opened.
    [ -n "$(pids)" ] || adb shell am start -n $PKG/.MainActivity > /dev/null
  done
  echo "  protection started after $((SECONDS - started)) s"
  sleep 3
  home
}

swipe_away() {
  # What the open-apps screen does when a card is swiped away.
  local task
  task=$(adb shell am stack list | tr -d '\r' | grep "$PKG/.*MainActivity" | sed -nE 's/.*taskId=([0-9]+).*/\1/p' | head -n 1)
  echo "  task: ${task:-not listed}"
  [ -z "$task" ] || adb shell am stack remove "$task"
}
kill_process() { adb shell kill -9 $(pids); }
stop_button() { adb shell cmd activity stop-app $PKG; }

diagnose() {
  adb shell date
  adb shell appops get $PKG | sed 's/^/  /'
  adb shell dumpsys window | grep -iE 'keyguardShowing|mCurrentFocus' | sed 's/^/  /'
  adb shell dumpsys usagestats | grep -E 'ACTIVITY_(RESUMED|PAUSED)' | tail -n 12
  adb shell dumpsys alarm | grep -A6 $PKG | head -n 40
  adb logcat -d -v time | grep -E 'ActivityTaskManager|ActivityManager.*applock|AndroidRuntime|Process.*applock' | tail -n 50
}

# Android does not connect a stopped accessibility service again. Without Usage Access AppLock
# cannot lock then, so the owner has to be told.
warned() { adb shell dumpsys notification --noredact | grep -q "pkg=$PKG .*id=1002"; }
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS

# Right after the first start of Android 14 its usage log can run more than 5 s behind, and the
# usage engine sees nothing sooner than that log. Start once app switches show up in it at once.
usage_log_keeps_up() {
  local seen
  for _ in $(seq 20); do
    home
    seen=$(adb shell dumpsys usagestats | grep -c 'ACTIVITY_RESUMED.*SettingsHomepageActivity')
    adb shell am start -W -a android.settings.SETTINGS > /dev/null 2>&1; sleep 1
    [ "$(adb shell dumpsys usagestats | grep -c 'ACTIVITY_RESUMED.*SettingsHomepageActivity')" -gt "$seen" ] && { home; return 0; }
    sleep 3
  done
  echo "the usage log never kept up"; return 1
}
[ "$engine" != usage ] || usage_log_keeps_up || failed=1

for how in swipe_away kill_process stop_button; do
  echo "== $engine, $how"
  prepare $engine
  if ! locked; then
    echo "RESULT $engine $how: NOT LOCKED BEFORE THE TEST ($(front))"
    diagnose
    failed=1
    continue
  fi
  home
  before=$(pids)
  start=$SECONDS
  $how
  result="NOT LOCKED within $MAX s"
  while [ $((SECONDS - start)) -lt "$MAX" ]; do
    if locked; then result="locked after $((SECONDS - start)) s"; break; fi
  done
  if [ "$engine $how" = "accessibility-only stop_button" ]; then
    warned && result="$result, but the owner was warned" || { result="$result and NO WARNING"; failed=1; }
  else
    case $result in NOT*) failed=1; diagnose;; esac
  fi
  echo "RESULT $engine $how: $result; process $before -> $(pids)"
  echo "  accessibility setting: $(adb shell settings get secure enabled_accessibility_services)"
  adb shell dumpsys activity services $PKG | grep -E 'ServiceRecord|isForeground' | sed 's/^/  /'
done
adb logcat -d -v time | grep -E 'AppLockService|ProtectionController|ForegroundService.*applock|FATAL|WATCHDOG' | tail -n 60
exit $failed
