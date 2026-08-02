#!/usr/bin/env bash
# UAT matrix for the notification path on the real Pixel.
# Criteria: pill appears, is tappable, and works with any app foreground.
#
# Requires heads-up banners off, otherwise the system's own banner draws
# ABOVE our overlay (system windows outrank TYPE_APPLICATION_OVERLAY) and
# steals both the pixels and the touch:
#   adb shell settings put global heads_up_notifications_enabled 0
set -uo pipefail
ADB="$HOME/Android/Sdk/platform-tools/adb"
DEV="${DEV:-$("$ADB" devices | awk 'NR>1 && $2=="device"{print $1; exit}')}"
a() { "$ADB" -s "$DEV" "$@"; }

pass=0; fail=0; failed=()

reset_island() {
  a shell input keyevent KEYCODE_BACK >/dev/null 2>&1   # dismiss expanded card
  a shell input tap 540 1600 >/dev/null 2>&1            # outside tap -> hide peek
  for _ in $(seq 1 30); do
    a shell dumpsys window windows | grep -q 'Window{.*dev.kaif.island}' || return 0
    sleep 0.3
  done
}

case_in() {
  local label="$1"
  reset_island
  a logcat -c
  a shell cmd notification post -S bigtext -t "'T $label'" "tag_$label" "'body'" >/dev/null
  local seen=1
  for _ in $(seq 1 30); do
    a shell dumpsys window windows | grep -q 'Window{.*dev.kaif.island}' && { seen=0; break; }
    sleep 0.3
  done
  if [ $seen -ne 0 ]; then
    echo "FAIL  $label (pill never appeared)"; fail=$((fail+1)); failed+=("$label:no-pill"); return
  fi
  a shell input tap 540 160
  sleep 1.5
  if a logcat -d -s IslandService 2>/dev/null | grep -q 'expand() tapped'; then
    echo "PASS  $label"; pass=$((pass+1))
  else
    echo "FAIL  $label (pill shown but tap did not expand)"; fail=$((fail+1)); failed+=("$label:no-tap")
  fi
}

a shell settings put global island_peek_ms 10000 >/dev/null

a shell input keyevent KEYCODE_HOME; sleep 1;                       case_in launcher
a shell am start -a android.intent.action.VIEW -d https://example.com >/dev/null 2>&1; sleep 4; case_in browser
a shell am start -n com.google.android.deskclock/com.android.deskclock.DeskClock >/dev/null 2>&1; sleep 3; case_in clock
a shell monkey -p org.telegram.messenger -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 4; case_in telegram
a shell monkey -p com.whatsapp -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 4; case_in whatsapp
a shell monkey -p com.google.android.youtube -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 5; case_in youtube
# Settings is a known OS-enforced exception: sensitive screens suppress app
# overlays as tapjacking protection. Tested last, non-fatal.
a shell am start -n com.android.settings/.Settings >/dev/null 2>&1; sleep 3; case_in settings

reset_island
a shell settings delete global island_peek_ms >/dev/null
a shell input keyevent KEYCODE_HOME >/dev/null

echo "== $pass passed, $fail failed ${failed[*]:-} =="
[ $fail -eq 0 ]
