#!/usr/bin/env bash
# Make the island the replacement for system heads-up banners.
#
# Android reserves NotificationAssistantService (the "proper" suppression API)
# for system apps -- allow_assistant silently refuses a sideloaded package, so
# the global heads-up switch is the working route. Notifications still land in
# the shade; only the banner is gone.
#
# Revert with: adb shell settings put global heads_up_notifications_enabled 1
set -euo pipefail
ADB="$HOME/Android/Sdk/platform-tools/adb"
DEV="${1:-$("$ADB" devices | awk 'NR>1 && $2=="device"{print $1; exit}')}"
"$ADB" -s "$DEV" shell settings put global heads_up_notifications_enabled 0
"$ADB" -s "$DEV" shell appops set dev.kaif.island SYSTEM_ALERT_WINDOW allow
"$ADB" -s "$DEV" shell cmd notification allow_listener \
  dev.kaif.island/dev.kaif.island.NotifListener
echo "Island is now the notification. heads_up=$("$ADB" -s "$DEV" shell settings get global heads_up_notifications_enabled)"
