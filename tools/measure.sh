#!/usr/bin/env bash
# Install the rig build on a device, beside the app, and print its frame, latency
# and sound figures, a line every 5 seconds. Nothing else touches the device while
# it measures: a screenshot alone costs frames.
#
#   tools/build.sh :app:assembleRig
#   tools/measure.sh <adb serial> <out dir> <ROMs .zip> [settings] [seconds]
#
# Settings are "key=value;key=value", such as "machine=Apple IIgs". The app imports
# the ROMs on its first start: choose Import ROMs then, once.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
serial="$1"; out="$2"; roms="$3"; set="${4:-}"; secs="${5:-40}"
app=online.fujinet.go.apple2.rig
main=online.fujinet.go.apple2.MainActivity
adb="${ADB:-${ANDROID_HOME:-$HOME/Android/Sdk}/platform-tools/adb}"
dev() { timeout "${T:-20}" "${adb}" -s "${serial}" "$@"; }
mkdir -p "${out}"

T=90 dev install -r -g app/build/outputs/apk/rig/app-rig.apk >/dev/null
dev shell setprop log.tag.apple2perf VERBOSE
dev shell am force-stop "${app}"
dev shell input keyevent KEYCODE_WAKEUP      # a sleeping device never shows the activity
if ! dev shell run-as "${app}" ls files/roms >/dev/null 2>&1; then
  dev shell am start -n "${app}/${main}" >/dev/null
  sleep 6
  dev push -q "${roms}" "/sdcard/Android/data/${app}/files/roms.zip"
  echo "choose Import ROMs on the device, then run this again"; exit 0
fi
dev logcat -c
dev shell "am start -W -n ${app}/${main} ${set:+--es set '${set}'}" | sed -n '/TotalTime/p' || true
sleep "${secs}"
dev logcat -d -v time -s apple2perf AndroidRuntime DEBUG > "${out}/log.txt"
dev exec-out screencap -p > "${out}/screen.png"
cut -d' ' -f2- "${out}/log.txt"
