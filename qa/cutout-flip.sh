#!/usr/bin/env bash
# Cycle the built-in cutout emulation overlays to prove pill geometry
# derives from getCutoutPath() and isn't hardcoded to one device.
set -euo pipefail
ADB="$HOME/Android/Sdk/platform-tools/adb"
[ -x "$ADB" ] || ADB=adb
DEV="${1:-$("$ADB" devices | awk 'NR>1 && $2=="device"{print $1; exit}')}"
sh() { "$ADB" -s "$DEV" shell "$@"; }

VARIANTS=(hole corner double tall waterfall)
for v in "${VARIANTS[@]}"; do
  for o in "${VARIANTS[@]}"; do
    sh cmd overlay disable "com.android.internal.display.cutout.emulation.$o" >/dev/null 2>&1 || true
  done
  sh cmd overlay enable "com.android.internal.display.cutout.emulation.$v"
  echo "=== cutout: $v — posting test notification, check pill position ==="
  sh cmd notification post -t "'Cutout $v'" "tag_cut_$v" "'pill should hug this cutout'"
  sleep 8
done

# restore default centered hole
for o in "${VARIANTS[@]}"; do
  sh cmd overlay disable "com.android.internal.display.cutout.emulation.$o" >/dev/null 2>&1 || true
done
sh cmd overlay enable com.android.internal.display.cutout.emulation.hole
echo "restored: hole"
