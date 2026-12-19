#!/usr/bin/env bash
set -euo pipefail

toolkit=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
apk=${1:?Usage: run_player.sh toolkit.apk output-directory}
output=${2:?Provide an evidence directory}
serial=${ANDROID_SERIAL:?Set ANDROID_SERIAL to the disposable Android emulator}
pkg=com.addy37.crazyshitunofficial.dev.toolkit
component=$pkg/com.webapp.crazyshit.DockToolkitActivity
device=(adb -s "$serial")
[[ $serial == emulator-* && $("${device[@]}" shell getprop ro.kernel.qemu) == 1 ]]
[[ $(apkanalyzer manifest application-id "$apk") == "$pkg" ]]
permissions=$(apkanalyzer manifest permissions "$apk")
[[ $permissions != *android.permission.INTERNET* ]]

mkdir -p "$output/screens" "$output/maestro-debug"
output=$(cd "$output" && pwd)
export MAESTRO_CLI_NO_ANALYTICS=true MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=true
trace="/data/misc/perfetto-traces/zerochill-player-$$.pftrace"
trace_name=player
report=perfetto
trace_pid=
app_pid=
stop_trace() {
  [[ -n $trace_pid ]] || return 0
  "${device[@]}" shell kill -TERM "$trace_pid" 2>/dev/null || true
  for attempt in {1..10}; do
    "${device[@]}" shell kill -0 "$trace_pid" 2>/dev/null || break
    sleep 1
  done
  trace_pid=
  "${device[@]}" pull "$trace" "$output/$trace_name.pftrace" || return 1
  "${device[@]}" shell rm -f "$trace" || true
  if [[ -n ${TRACE_PROCESSOR:-} ]]; then
    bash "$toolkit/trace_report.sh" "$output/$trace_name.pftrace" "$output/$report"
  fi
}
finish() {
  local result=$?
  trap - EXIT
  set +e
  if (( result != 0 )); then "${device[@]}" exec-out screencap -p > "$output/screens/failure.png"; fi
  stop_trace || result=1
  if [[ -n $app_pid ]]; then
    timeout 12s "${device[@]}" logcat -d --pid="$app_pid" >> "$output/app-logcat.txt"
  fi
  exit "$result"
}
trap finish EXIT

if [[ ${GITHUB_ACTIONS:-} == true ]]; then
  # Match the live Shows and upgrade checks on the disposable AVD. Quickstep's
  # first-boot ANR dialog can obscure the toolkit activity.
  for launcher in com.android.launcher3 com.google.android.apps.nexuslauncher; do
    if "${device[@]}" shell pm list packages "$launcher" | grep -Fxq "package:$launcher"; then
      "${device[@]}" shell am force-stop "$launcher"
      "${device[@]}" shell pm disable-user --user 0 "$launcher"
    fi
  done
  # Use the same one-time fullscreen tutorial setting as the Shows fixture.
  "${device[@]}" shell settings put secure immersive_mode_confirmations confirmed
  "${device[@]}" shell wm size 720x1600
  "${device[@]}" shell wm density 280
fi
"${device[@]}" install -r "$apk"
"${device[@]}" shell am start -S -W -n "$component" --ez player true --ez h264 "${PLAYER_H264:-false}"
app_pid=$("${device[@]}" shell pidof -s "$pkg")
player_log() { "${device[@]}" logcat -d --pid="$app_pid" -s PlayerToolkit:I > "$output/playback.log"; }
for attempt in {1..30}; do
  player_log
  grep -q "Fixtures ready" "$output/playback.log" && break
  sleep 1
done
grep -q "Fixtures ready" "$output/playback.log"

sed 's/^duration_ms: 90000$/duration_ms: 300000/' "$toolkit/perfetto/shows.pbtxt" > "$output/player.pbtxt"
trace_pid=$("${device[@]}" shell perfetto --background-wait --txt -c - -o "$trace" \
  < "$output/player.pbtxt" 2> "$output/perfetto-start.log")
[[ $trace_pid =~ ^[0-9]+$ ]]
timeout --kill-after=20s 270s "${MAESTRO:-maestro}" --device "$serial" test \
  --format junit --output "$output/player.xml" --debug-output "$output/maestro-debug" \
  --test-output-dir "$output/screens" "$toolkit/maestro/player.yaml" | tee "$output/maestro.log"
stop_trace

# MCP independently expands the gallery from the real Live Dock, then starts the player.
mcp=(timeout 90s python3 "$toolkit/maestro_mcp.py")
run_mcp() {
  local flow="appId: $pkg
---
$1"
  local arg
  arg=$(python3 -c 'import json,sys;print(json.dumps(dict(device_id=sys.argv[1],yaml=sys.argv[2])))' "$serial" "$flow")
  "${mcp[@]}" run "$arg"
}
run_mcp "- tapOn: '(?s).*Night crossing.*'
- assertVisible: 'Play video'
- assertVisible: 'Minimize to Live Dock'" > "$output/mcp-reopen.json"
device_arg=$(python3 -c 'import json,sys;print(json.dumps(dict(device_id=sys.argv[1])))' "$serial")
"${mcp[@]}" inspect_screen "$device_arg" > "$output/mcp-hierarchy.json"
grep -q 'Minimize to Live Dock' "$output/mcp-hierarchy.json"
"${mcp[@]}" take_screenshot "$device_arg" --image "$output/screens/gallery-reopened.jpg" > "$output/mcp-screenshot.json"
test -s "$output/screens/gallery-reopened.jpg"
# The toolkit checks the Pause control while visible and verifies that Media3 advanced.
run_mcp "- tapOn: 'Show filmstrip, 1 of 1001'
- assertVisible: 'Video 1 of 1001'" > "$output/mcp-strip.json"
"${device[@]}" exec-out screencap -p > "$output/screens/strip-open.png"
"${device[@]}" shell uiautomator dump /sdcard/strip.xml
"${device[@]}" exec-out cat /sdcard/strip.xml > "$output/strip.xml"
y=$(python3 - "$output/strip.xml" <<'PYTHON'
import re, sys, xml.etree.ElementTree as ET
tile=next(x for x in ET.parse(sys.argv[1]).iter() if x.get('content-desc')=='Video 1 of 1001')
_,t,_,b=map(int,re.findall(r'\d+',tile.get("bounds")))
print(round((t+b)*50/1600))
PYTHON
)
trace_name=filmstrip
report=filmstrip-perfetto
trace="/data/misc/perfetto-traces/zerochill-filmstrip-$$.pftrace"
"${device[@]}" shell dumpsys meminfo "$pkg" > "$output/before-strip-meminfo.txt"
trace_pid=$("${device[@]}" shell perfetto --background-wait --txt -c - -o "$trace" \
  < "$toolkit/perfetto/shows.pbtxt" 2> "$output/filmstrip-perfetto-start.log")
[[ $trace_pid =~ ^[0-9]+$ ]]
run_mcp "- tapOn: 'Play video'
- swipe:
    start: 84%, ${y}%
    end: 14%, ${y}%
    duration: 250
- assertVisible: 'Pause video'
- assertNotVisible: 'Video 1 of 1001'" > "$output/mcp-play.json"
stop_trace
for attempt in {1..10}; do
  player_log
  grep -q 'PASS gallery playback advanced with Pause video visible' "$output/playback.log" && break
  sleep 1
done
"${device[@]}" exec-out screencap -p > "$output/screens/gallery-playing.png"
grep -q 'PASS playing during strip scroll' "$output/playback.log"
cat "$output/playback.log"
for route in gallery; do
  for stage in initial dock reopened; do
    grep -q "PASS $route $stage paused ms=9000" "$output/playback.log"
  done
done

grep -q 'PASS gallery playback advanced with Pause video visible' "$output/playback.log"
"${device[@]}" shell dumpsys gfxinfo "$pkg" > "$output/gfxinfo.txt"
"${device[@]}" shell dumpsys meminfo "$pkg" > "$output/meminfo.txt"

# A working clock can conceal a broken emulator graphics buffer. Check the captured pixels too.
frames=()
for name in gallery-portrait.png gallery-reopened.jpg gallery-playing.png; do
  frame=$(find "$output/screens" -type f -name "$name" -print -quit)
  test -s "$frame"
  frames+=("$frame")
done
java -Djava.awt.headless=true "$toolkit/CheckPlayerFrames.java" "${frames[@]}" | tee -a "$output/playback.log"
