#!/usr/bin/env bash
# Boot the QA emulator (host SDK AVD) and wait for Android.
#
# NOTE: the original Docker rig (docker-compose.yml, budtmo/docker-android) is
# dead on this machine: its bundled emulator's qemu wedges and crashes on the
# 6.18 Kali kernel regardless of KVM/cores/seccomp/headless. The host SDK
# emulator works fine. Compose file kept for reference only.
#
# Usage: qa-up.sh [--gui]   (--gui shows the emulator window on the laptop)
set -euo pipefail

export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export ANDROID_AVD_HOME="$HOME/.config/.android/avd"   # where avdmanager put it
ADB="$ANDROID_HOME/platform-tools/adb"
AVD=qa34

WINDOW="-no-window"
[ "${1:-}" = "--gui" ] && WINDOW=""

if ! ls "$ANDROID_AVD_HOME/$AVD.ini" >/dev/null 2>&1; then
  echo "Creating AVD $AVD (pixel_6 profile, Android 14)..."
  echo no | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd -f \
    -n "$AVD" -k "system-images;android-34;google_apis;x86_64" -d pixel_6
fi

if "$ADB" -s emulator-5554 shell getprop sys.boot_completed 2>/dev/null | grep -q 1; then
  echo "Emulator already running."
  exit 0
fi

nohup "$ANDROID_HOME/emulator/emulator" "@$AVD" $WINDOW \
  -no-audio -no-boot-anim -no-metrics -memory 2048 -cores 2 \
  > /tmp/island-qa-emu.log 2>&1 &
echo "Emulator starting (pid $!, log /tmp/island-qa-emu.log)"

echo -n "Waiting for boot"
until [ "$("$ADB" -s emulator-5554 shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; do
  echo -n .
  sleep 5
done
echo
echo "Booted. Device: emulator-5554 (also reachable as localhost:5555)"
echo "Install: ./gradlew assembleDebug && $ADB -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk"
