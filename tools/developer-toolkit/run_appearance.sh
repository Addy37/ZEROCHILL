#!/usr/bin/env bash
set -euo pipefail

toolkit=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
apk=${1:?Provide the offline toolkit APK}
output=${2:?Provide an evidence directory}
package=com.addy37.crazyshitunofficial.dev.toolkit
activity=$package/com.webapp.crazyshit.AppearanceActivity
serial=$(adb get-serialno)
[[ $serial == emulator-* && $(adb shell getprop ro.kernel.qemu) == 1 ]]
[[ $(apkanalyzer manifest application-id "$apk") == "$package" ]]
permissions=$(apkanalyzer manifest permissions "$apk")
[[ $permissions != *android.permission.INTERNET* ]]
: "${MAESTRO:?Install the pinned Maestro CLI from Developer Toolkit}"
mkdir -p "$output/screens" "$output/maestro-debug"
export MAESTRO_CLI_NO_ANALYTICS=true MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=true
export MAESTRO_OPTS="-Duser.home=${RUNNER_TEMP:-$output}/android-toolkit"
device_arg=$(jq -cn --arg device "$serial" '{device_id:$device}')
mcp=(timeout 90s python3 "$toolkit/maestro_mcp.py")
trace=/data/misc/perfetto-traces/zc-appearance-studio.pftrace
trace_pid=
finish() {
  local result=$?
  trap - EXIT
  set +e
  if (( result != 0 )); then adb exec-out screencap -p > "$output/screens/appearance-failure.png"; fi
  adb shell cmd window user-rotation free
  if [[ $trace_pid =~ ^[0-9]+$ ]]; then
    adb shell kill -TERM "$trace_pid" 2>/dev/null
    for attempt in {1..10}; do
      adb shell kill -0 "$trace_pid" 2>/dev/null || break
      sleep 1
    done
    adb pull "$trace" "$output/appearance.pftrace"
    adb shell rm -f "$trace"
  fi
  if [[ -s "$output/appearance.pftrace" && -n ${TRACE_PROCESSOR:-} ]]; then
    bash "$toolkit/trace_report.sh" "$output/appearance.pftrace" "$output/perfetto" || result=1
  fi
  exit "$result"
}
trap finish EXIT

adb install -r "$apk"
adb root
adb wait-for-device
adb shell cmd window user-rotation lock 0
for launcher in com.android.launcher3 com.google.android.apps.nexuslauncher; do
  if adb shell pm list packages "$launcher" | grep -Fxq "package:$launcher"; then
    adb shell am force-stop "$launcher"
    adb shell pm disable-user --user 0 "$launcher"
  fi
done
adb shell am start -W -n "$activity"
sed "s/^duration_ms: 90000/duration_ms: 120000/" \
  "$toolkit/perfetto/shows.pbtxt" > "$output/appearance-studio.pbtxt"
trace_pid=$(adb shell perfetto --background-wait --txt -c - -o "$trace" \
  < "$output/appearance-studio.pbtxt" 2> "$output/appearance-perfetto-start.log") || true

timeout --kill-after=15s 150s "$MAESTRO" --device "$serial" test -e APP_ID="$package" \
  --format junit --output "$output/appearance-maestro.xml" \
  --debug-output "$output/maestro-debug" --test-output-dir "$output/screens" \
  "$toolkit/maestro/appearance.yaml" | tee "$output/appearance-maestro.log"

adb shell cmd window user-rotation lock 1
adb shell am start -W -n "$activity"
flow=$(printf 'appId: %s\n---\n- assertVisible: "Choose a theme"\n- tapOn: "^Advanced$"\n- assertVisible: "Motion & feedback"\n' "$package")
args=$(jq -cn --arg device "$serial" --arg yaml "$flow" '{device_id:$device,yaml:$yaml}')
"${mcp[@]}" run "$args" > "$output/appearance-mcp-run.json"
"${mcp[@]}" inspect_screen "$device_arg" > "$output/appearance-mcp-hierarchy.json"
grep -q 'Motion & feedback' "$output/appearance-mcp-hierarchy.json"
"${mcp[@]}" take_screenshot "$device_arg" --image "$output/screens/appearance-landscape.jpg" \
  > "$output/appearance-mcp-screenshot.json"
test -s "$output/screens/appearance-landscape.jpg"

adb exec-out screencap -p > "$output/screens/appearance-landscape.png"
python3 - "$output/screens/appearance-landscape.png" <<'PYTHON'
from pathlib import Path
import struct
import sys

with Path(sys.argv[1]).open('rb') as capture:
    header = capture.read(24)
width, height = struct.unpack('>II', header[16:24])
assert width > height, f'Appearance remained in portrait: {width} × {height}'
PYTHON
