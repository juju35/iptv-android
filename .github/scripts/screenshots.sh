#!/usr/bin/env bash
# Installs the app on the running emulator, opens each screen of the demo mode and takes its screenshot; fails when the
# app crashes or isn't running after a screen opened.
# Usage: screenshots.sh <apk> <output folder> <device name: phone, tablet or tv>
set -euo pipefail

APK=$1
OUT=$2
DEVICE=$3
PACKAGE=me.jstephan.iptv
mkdir -p "$OUT"

adb install -r -g "$APK" >/dev/null
adb logcat -c

if [ "$DEVICE" != tv ]; then
  # A steady status bar: same time, full battery and signal, no notifications.
  adb shell settings put global sysui_demo_allowed 1
  demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
  demo enter
  demo clock -e hhmm 0930
  demo battery -e level 100 -e plugged false
  demo network -e wifi show -e level 4 -e mobile hide
  demo notifications -e visible false
fi

shot() {
  local name=$1
  shift
  adb shell am force-stop "$PACKAGE"
  adb shell am start -W -n "$PACKAGE/.MainActivity" --ez demo true "$@" >/dev/null
  sleep 8
  if [ -z "$(adb shell pidof "$PACKAGE" | tr -d '\r')" ]; then
    echo "::error::the app is not running after opening $name"
    adb logcat -d -b crash | tail -60
    exit 1
  fi
  # A capture now and then comes back cut short: taken again until it is a whole PNG.
  local file="$OUT/$DEVICE-$name.png"
  for _ in 1 2 3; do
    adb exec-out screencap -p > "$file"
    if python3 -c "import sys; d = open(sys.argv[1], 'rb').read(); sys.exit(not (d[:8] == b'\x89PNG\r\n\x1a\n' and d[-8:-4] == b'IEND'))" "$file"; then
      break
    fi
    sleep 2
  done
  echo "::notice::$DEVICE-$name.png"
}

shot 1-home
shot 2-movies --es tab movies
shot 3-movie -d iptv://item/demo-movie-1
shot 4-series -d iptv://item/demo-series-0
shot 5-live --es tab live
shot 6-settings --es tab settings

if adb logcat -d -b crash | grep -q "$PACKAGE"; then
  echo "::error::the app crashed"
  adb logcat -d -b crash | tail -60
  exit 1
fi
