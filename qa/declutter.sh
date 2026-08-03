#!/usr/bin/env bash
# Reclaim the status bar for the island.
#
# The island is already the notification surface -- make-permanent.sh killed the
# heads-up banners for that reason -- so the app notification icons crowding the
# strip beside the pill are the last redundant piece of the old UI.
#
# Settings.Secure.icon_blacklist cannot do this: it only covers the slots listed
# by `cmd statusbar get-status-icons`, and the notification icon area is not one
# of them. DISABLE_NOTIFICATION_ICONS is the only reach into it, and it needs the
# signature STATUS_BAR permission -- so this is adb-only for a sideloaded app.
#
# Extra flags may be passed to trim further, e.g.
#   qa/declutter.sh "" clock system-icons
# Revert with: adb shell cmd statusbar send-disable-flag none
set -euo pipefail
ADB="$HOME/Android/Sdk/platform-tools/adb"
DEV="${1:-$("$ADB" devices | awk 'NR>1 && $2=="device"{print $1; exit}')}"
shift || true
"$ADB" -s "$DEV" shell cmd statusbar send-disable-flag notification-icons "$@"
echo "Status bar decluttered: notification-icons $*"
