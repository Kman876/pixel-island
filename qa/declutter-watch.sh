#!/usr/bin/env bash
# Keep the status bar decluttered across reboots and reconnects.
#
# The disable flag lives against a binder token and is gone the moment the phone
# reboots. Nothing on the device can re-apply it -- STATUS_BAR is signature-level
# -- so the only durable answer is a watcher on this side of the cable.
#
# Leave it running in a terminal:
#   qa/declutter-watch.sh [serial]
#
# It waits for the device, applies the flag, then waits for it to go away and
# does it again. A reboot while tethered is therefore self-healing; a reboot
# while untethered is not, and the icons will be back until you plug in.
set -uo pipefail

ADB="${ADB:-$HOME/Android/Sdk/platform-tools/adb}"
DEV="${1:-}"
HERE="$(cd "$(dirname "$0")" && pwd)"

while true; do
    if [ -n "$DEV" ]; then
        "$ADB" -s "$DEV" wait-for-device
    else
        "$ADB" wait-for-device
        DEV=$("$ADB" devices | awk 'NR>1 && $2=="device"{print $1; exit}')
    fi

    # Boot can complete before SystemUI is ready to accept the flag.
    until [ "$("$ADB" -s "$DEV" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; do
        sleep 2
    done
    sleep 3

    if "$HERE/declutter.sh" "$DEV"; then
        echo "[$(date +%H:%M:%S)] applied to $DEV"
    else
        echo "[$(date +%H:%M:%S)] apply FAILED on $DEV -- will retry on next connect" >&2
    fi

    # Block until the device goes away, then loop round and wait for it back.
    while "$ADB" devices | grep -q "^$DEV[[:space:]]*device$"; do
        sleep 5
    done
    echo "[$(date +%H:%M:%S)] $DEV disconnected"
done
