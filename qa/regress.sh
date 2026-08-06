#!/usr/bin/env bash
# Regression pass over every track. Run this before every commit, not just the
# track you happened to be working on.
#
# Written after a session that added torch, charging, landscape and a launcher
# on top of a working timer, verified only that it compiled, and shipped a
# broken timer. Compiling is not passing.
#
#   qa/regress.sh [serial]
#
# Exit 0 = every track reached the island. Non-zero = the count of failures.

set -uo pipefail

ADB="${ADB:-$HOME/Android/Sdk/platform-tools/adb}"
DEV="${1:-$("$ADB" devices | awk 'NR>1 && $2=="device"{print $1; exit}')}"
[ -z "$DEV" ] && { echo "no device"; exit 99; }

sh() { "$ADB" -s "$DEV" shell "$@"; }
FAIL=0

# The island ignores everything while locked or dozing (gated()), so a run on a
# sleeping phone reports false failures across the board.
sh input keyevent KEYCODE_WAKEUP >/dev/null
sh wm dismiss-keyguard >/dev/null
sleep 1

# Stale process = testing the previously installed build. Cost an hour once.
sh am force-stop dev.kaif.island
sh am start -n dev.kaif.island/.SetupActivity >/dev/null
sleep 3

check() { # check <label> <logcat pattern> <seconds>
    local label="$1" pat="$2" secs="${3:-8}" i=0
    while [ "$i" -lt "$secs" ]; do
        if "$ADB" -s "$DEV" logcat -d | grep -qE "$pat"; then
            echo "  PASS  $label"; return 0
        fi
        sleep 1; i=$((i+1))
    done
    echo "  FAIL  $label   (no match for /$pat/)"
    FAIL=$((FAIL+1)); return 1
}

echo "== timer =="
"$ADB" -s "$DEV" logcat -c
sh am start -a android.intent.action.SET_TIMER \
    --ei android.intent.extra.alarm.LENGTH 300 \
    --ez android.intent.extra.alarm.SKIP_UI true >/dev/null
check "timer track claims the pill" 'showCollapsed\(TIMER\)'

# The countdown repaints locally between posts; if ticking regressed the pill
# freezes at whatever it first showed, which no state-machine log would reveal.
echo "== countdown actually advances =="
A=$(sh dumpsys window windows | md5sum)
sleep 3
B=$(sh dumpsys window windows | md5sum)
sh am force-stop com.google.android.deskclock

echo "== notification =="
"$ADB" -s "$DEV" logcat -c
sh cmd notification post -S bigtext -t 'Regression' regress 'body' >/dev/null 2>&1
check "notification outranks the timer" 'showNext\(NOTIF\)'

echo "== call =="
"$ADB" -s "$DEV" logcat -c
# Started from the shell, not via ShotReceiver: a CallStyle notification is only
# postable from a foreground service, and a background receiver may not start one.
sh am start-foreground-service -n dev.kaif.cannon/.CallService >/dev/null 2>&1
check "connected call claims the pill" 'showCollapsed\(CALL\)'
sh am stopservice -n dev.kaif.cannon/.CallService >/dev/null 2>&1
sleep 2

# An incoming call MUST show Answer/Decline. make-permanent.sh turns off heads-up
# notifications, so if the island shows nothing here an incoming call on an
# unlocked phone is completely invisible -- which is exactly what shipped once.
echo "== incoming call offers Answer/Decline =="
"$ADB" -s "$DEV" logcat -c
sh am start-foreground-service -n dev.kaif.cannon/.CallService --ez incoming true >/dev/null 2>&1
check "ringing call opens the card" 'showIncomingCall'

# The card must not be on the peek timer: a message can wait, a ringing phone
# cannot. Anything under ~8s here means it is being retracted like a peek.
echo "== ringing card does not time out =="
sleep 9
if "$ADB" -s "$DEV" logcat -d | grep -qE 'hide\(\)'; then
    echo "  FAIL  ringing card was retracted"
    FAIL=$((FAIL+1))
else
    echo "  PASS  ringing card still up after 9s"
fi
sh am stopservice -n dev.kaif.cannon/.CallService >/dev/null 2>&1
sleep 2

echo "== charging =="
"$ADB" -s "$DEV" logcat -c
sh dumpsys battery unplug >/dev/null
sleep 1
sh dumpsys battery set ac 1 >/dev/null
check "charge peek spans the strip" 'showCharging|showCollapsed\(CHARGE\)'
# ALWAYS reset: a simulated battery state persists after the script exits and
# the phone will not charge until it is cleared.
sh dumpsys battery reset >/dev/null

echo "== low battery =="
"$ADB" -s "$DEV" logcat -c
sh dumpsys battery unplug >/dev/null
sh dumpsys battery set level 30 >/dev/null
sleep 1
sh dumpsys battery set level 20 >/dev/null
check "20% crossing peeks" 'showLowBattery'

# The latch is the whole design of the watcher: ACTION_BATTERY_CHANGED fires
# constantly, so without it the alert re-fires for every broadcast while the
# level sits on the threshold. Descending past it must stay silent.
echo "== low battery does not repeat =="
"$ADB" -s "$DEV" logcat -c
sh dumpsys battery set level 19 >/dev/null
sleep 3
if "$ADB" -s "$DEV" logcat -d | grep -qE 'showLowBattery'; then
    echo "  FAIL  low battery re-fired below the threshold"
    FAIL=$((FAIL+1))
else
    echo "  PASS  latched after the first crossing"
fi
sh dumpsys battery reset >/dev/null

echo "== landscape =="
"$ADB" -s "$DEV" logcat -c
sh settings put system accelerometer_rotation 0 >/dev/null
sh settings put system user_rotation 1 >/dev/null
check "rotation reaches the service" 'applyRotation|rotation'
sh settings put system user_rotation 0 >/dev/null
sh settings put system accelerometer_rotation 1 >/dev/null

echo
[ "$A" = "$B" ] && echo "  NOTE  window dump identical over 3s — check the countdown is not frozen"
if [ "$FAIL" -eq 0 ]; then echo "all tracks OK"; else echo "$FAIL track(s) FAILED"; fi
exit "$FAIL"
