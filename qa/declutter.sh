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
# The flag is held against a binder token, NOT persisted, so it is lost on every
# reboot and can be lost at any other time too. There is no way to fix that from
# inside the app: STATUS_BAR is signature-level and `pm grant` only handles
# runtime permissions. Re-run this while tethered, or run qa/declutter-watch.sh
# and let it re-apply on every reconnect.
#
# Extra flags may be passed to trim further, e.g.
#   qa/declutter.sh "" clock system-icons
# Revert with: adb shell cmd statusbar send-disable-flag none
set -euo pipefail
ADB="$HOME/Android/Sdk/platform-tools/adb"
DEV="${1:-$("$ADB" devices | awk 'NR>1 && $2=="device"{print $1; exit}')}"
shift || true
"$ADB" -s "$DEV" shell cmd statusbar send-disable-flag notification-icons "$@"

# Read it back rather than trusting the send. The command returns 0 even when the
# flag does not stick, which is how the icons came back once with no reboot and
# no error -- mDisabled1 had simply dropped 0x20000 and nothing said so.
DISABLED=$("$ADB" -s "$DEV" shell dumpsys statusbar 2>/dev/null \
    | grep -o 'mDisabled1=0x[0-9a-fA-F]*' | head -1 | cut -d= -f2)
if [ -z "$DISABLED" ]; then
    echo "WARN: could not read mDisabled1 -- flag sent but unverified" >&2
    exit 0
fi
# DISABLE_NOTIFICATION_ICONS
if [ $(( DISABLED & 0x20000 )) -ne 0 ]; then
    echo "Status bar decluttered: notification-icons $* (verified, mDisabled1=$DISABLED)"
else
    echo "FAIL: flag did not stick -- mDisabled1=$DISABLED, no 0x20000" >&2
    exit 1
fi
