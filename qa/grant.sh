#!/usr/bin/env bash
# One-shot permission grants after (re)install — no UI clicking needed.
set -euo pipefail
ADB="$HOME/Android/Sdk/platform-tools/adb"
DEV="${1:-$("$ADB" devices | awk 'NR>1 && $2=="device"{print $1; exit}')}"
$ADB -s "$DEV" shell appops set dev.kaif.island SYSTEM_ALERT_WINDOW allow
$ADB -s "$DEV" shell cmd notification allow_listener dev.kaif.island/dev.kaif.island.NotifListener
$ADB -s "$DEV" shell pm grant dev.kaif.island android.permission.POST_NOTIFICATIONS
$ADB -s "$DEV" shell pm grant dev.kaif.cannon android.permission.POST_NOTIFICATIONS 2>/dev/null || true
$ADB -s "$DEV" shell am start -n dev.kaif.island/.SetupActivity   # auto-starts service
echo "granted + service started"
