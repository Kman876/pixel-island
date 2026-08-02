#!/usr/bin/env bash
set -euo pipefail
ADB="$HOME/Android/Sdk/platform-tools/adb"
"$ADB" -s emulator-5554 emu kill 2>/dev/null || echo "no emulator running"
