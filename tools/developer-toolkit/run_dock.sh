#!/usr/bin/env bash
set -euo pipefail

toolkit=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
apk=${1:?Usage: run_dock.sh toolkit.apk output-directory}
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
scenario=${SCENARIO:-dock}
[[ $scenario == dock || $scenario == welcome ]]
trace="/data/misc/perfetto-traces/zerochill-$scenario-$$.pftrace"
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
  "${device[@]}" pull "$trace" "$output/$scenario.pftrace" || return 1
  "${device[@]}" shell rm -f "$trace" || true
  if [[ -n ${TRACE_PROCESSOR:-} ]]; then
    bash "$toolkit/trace_report.sh" "$output/$scenario.pftrace" "$output/perfetto"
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
  # first-boot ANR dialog can obscure the dock activity.
  for launcher in com.android.launcher3 com.google.android.apps.nexuslauncher; do
    if "${device[@]}" shell pm list packages "$launcher" | grep -Fxq "package:$launcher"; then
      "${device[@]}" shell am force-stop "$launcher"
      "${device[@]}" shell pm disable-user --user 0 "$launcher"
    fi
  done
  "${device[@]}" shell wm size 720x1600
  "${device[@]}" shell wm density 280
fi
"${device[@]}" install -r "$apk"
options=()
if [[ $scenario == welcome ]]; then
  # Let PackageManager produce distinct firstInstallTime and lastUpdateTime on
  # the disposable offline package. Both installs use this one toolkit APK.
  sleep 2
  "${device[@]}" install -r "$apk"
  options=(--ez welcome true)
fi
"${device[@]}" shell am start -S -W -n "$component" --ez fresh true "${options[@]}"
app_pid=$("${device[@]}" shell pidof -s "$pkg")
dock_log() { "${device[@]}" logcat -d --pid="$app_pid" -s DockToolkit:I; }
if [[ $scenario == welcome ]]; then
  cp "$toolkit/maestro/welcome.yaml" "$output/welcome.yaml"
else
  # The two-second Debug clip loops. Include only runs in which Media3 really advanced.
  for attempt in {1..40}; do
    dock_log > "$output/playback.log"
    y=$(sed -n 's/.*Media3 playing rowY=\([0-9]*\).*/\1/p' "$output/playback.log" | tail -1)
    [[ -n $y ]] && break
    sleep 1
  done
  (( y > 65 && y < 96 ))
  # Maestro parses percentages before processing variables.
  sed "s/\${ROW_Y}/$y/g" "$toolkit/maestro/dock.yaml" > "$output/dock.yaml"
fi
sed 's/^duration_ms: 90000$/duration_ms: 240000/' "$toolkit/perfetto/shows.pbtxt" > "$output/dock.pbtxt"
trace_pid=$("${device[@]}" shell perfetto --background-wait --txt -c - -o "$trace" \
  < "$output/dock.pbtxt" 2> "$output/perfetto-start.log")
[[ $trace_pid =~ ^[0-9]+$ ]]
timeout --kill-after=20s 360s "${MAESTRO:-maestro}" --device "$serial" test \
  --format junit --output "$output/$scenario.xml" --debug-output "$output/maestro-debug" \
  --test-output-dir "$output/screens" "$output/$scenario.yaml" | tee "$output/maestro.log"
stop_trace
if [[ $scenario == welcome ]]; then
  dock_log > "$output/welcome.log"
  grep -q 'PASS offline upgrade eligible' "$output/welcome.log"
else
  dock_log > "$output/playback.log"
  cat "$output/playback.log"
  grep -q 'PASS undo' "$output/playback.log"
  grep -q 'PASS paused return' "$output/playback.log"
  grep -q 'PASS applied and saved' "$output/playback.log"
fi
"${device[@]}" shell dumpsys gfxinfo "$pkg" > "$output/gfxinfo.txt"
"${device[@]}" shell dumpsys meminfo "$pkg" > "$output/meminfo.txt"
"${device[@]}" logcat -d --pid="$app_pid" > "$output/app-logcat.txt"

# Reopen the configured dock in a new process and exercise an action via MCP.
"${device[@]}" shell am start -S -W -n "$component" "${options[@]}"
app_pid=$("${device[@]}" shell pidof -s "$pkg")
mcp=(timeout 90s python3 "$toolkit/maestro_mcp.py")
if [[ $scenario == welcome ]]; then
  expected="Download update"
  flow="appId: $pkg
---
- tapOn: Sample alert
- waitForAnimationToEnd:
    timeout: 700
- tapOn: View
- tapOn: Later
- assertNotVisible: Download update
- tapOn: Sample alert
- waitForAnimationToEnd:
    timeout: 700
- tapOn: View
- assertVisible: Download update"
else
  expected="Alpine passage"
  flow="appId: $pkg
---
- assertVisible: '(?s).*Alpine passage.*'
- tapOn: Pause
- assertVisible: Play"
fi
arg=$(python3 -c 'import json,sys;print(json.dumps(dict(device_id=sys.argv[1],yaml=sys.argv[2])))' "$serial" "$flow")
"${mcp[@]}" run "$arg" > "$output/mcp-run.json"
dock_log > "$output/restored.log"
if [[ $scenario == dock ]]; then grep -q 'PASS applied and saved' "$output/restored.log"; fi
device_arg=$(python3 -c 'import json,sys;print(json.dumps(dict(device_id=sys.argv[1])))' "$serial")
"${mcp[@]}" inspect_screen "$device_arg" > "$output/mcp-hierarchy.json"
grep -q "$expected" "$output/mcp-hierarchy.json"
"${mcp[@]}" take_screenshot "$device_arg" --image "$output/screens/mcp-restored.jpg" > "$output/mcp-screenshot.json"
test -s "$output/screens/mcp-restored.jpg"
