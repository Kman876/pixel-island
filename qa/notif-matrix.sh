#!/usr/bin/env bash
# Fire the notification test matrix through `cmd notification post`.
# RemoteInput / actions / progress shapes need the cannon app instead —
# the shell command can't attach those.
set -euo pipefail
ADB="$HOME/Android/Sdk/platform-tools/adb"
[ -x "$ADB" ] || ADB=adb
DEV="${1:-$("$ADB" devices | awk 'NR>1 && $2=="device"{print $1; exit}')}"
sh() { "$ADB" -s "$DEV" shell "$@"; }
pause() { echo "--- $1"; sleep "${2:-6}"; }

echo "Each post should: grow pill from cutout -> peek ~4s -> retract to nothing."
echo

sh cmd notification post -t "'Plain title'" tag_plain "'Short body'"
pause "plain: pill shows title, times out to HIDDEN"

sh cmd notification post -S bigtext -t "'BigText title'" tag_big "'A much longer body that only fully fits in the EXPANDED card. Tap the pill within 4s to verify expansion shows all of this text.'"
pause "bigtext: tap pill -> EXPANDED shows full body" 10

sh cmd notification post -t "'Update v1'" tag_upd "'first'"
sleep 2
sh cmd notification post -t "'Update v2'" tag_upd "'second (same tag = update, not a second pill)'"
pause "update: pill content swaps in place, no double-show"

sh cmd notification post -t "'Burst 1'" tag_b1 "'one'"
sh cmd notification post -t "'Burst 2'" tag_b2 "'two'"
sh cmd notification post -t "'Burst 3'" tag_b3 "'three'"
pause "burst: queued one-at-a-time, no overlapping windows" 20

echo "--- idle check: no island window should exist now"
sh dumpsys window windows | grep -i island || echo "OK: no island window in HIDDEN"
