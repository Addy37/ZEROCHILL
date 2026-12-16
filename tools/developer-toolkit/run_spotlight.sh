#!/usr/bin/env bash
set -euo pipefail

toolkit=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
apk=${1:?Usage: run_spotlight.sh toolkit.apk output-directory}
output=${2:?Provide an evidence directory}
serial=${ANDROID_SERIAL:?Set ANDROID_SERIAL to the disposable Android emulator}
pkg=com.addy37.crazyshitunofficial.dev.toolkit
component=$pkg/com.webapp.crazyshit.SpotlightToolkitActivity
device=(adb -s "$serial")
[[ $serial == emulator-* && $("${device[@]}" shell getprop ro.kernel.qemu) == 1 ]]
[[ $(apkanalyzer manifest application-id "$apk") == "$pkg" ]]
permissions=$(apkanalyzer manifest permissions "$apk")
[[ $permissions != *android.permission.INTERNET* ]]

mkdir -p "$output/screens" "$output/maestro-debug"
output=$(cd "$output" && pwd)
export MAESTRO_CLI_NO_ANALYTICS=true MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=true
trace="/data/misc/perfetto-traces/zerochill-spotlight-$$.pftrace"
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
  "${device[@]}" pull "$trace" "$output/spotlight.pftrace" || return 1
  "${device[@]}" shell rm -f "$trace" || true
  if [[ -n ${TRACE_PROCESSOR:-} ]]; then
    bash "$toolkit/trace_report.sh" "$output/spotlight.pftrace" "$output/perfetto"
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
  # first-boot ANR dialog can obscure a healthy Spotlight activity.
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
"${device[@]}" shell am start -S -W -n "$component"
app_pid=$("${device[@]}" shell pidof -s "$pkg")
# Include the extra favorite and album steps without changing the Shows profile.
sed 's/^duration_ms: 90000$/duration_ms: 180000/' "$toolkit/perfetto/shows.pbtxt" > "$output/spotlight.pbtxt"
trace_pid=$("${device[@]}" shell perfetto --background-wait --txt -c - -o "$trace" \
  < "$output/spotlight.pbtxt" 2> "$output/perfetto-start.log")
[[ $trace_pid =~ ^[0-9]+$ ]]
# Give the exit trap a chance to collect the current screen and trace if Maestro hangs.
timeout --kill-after=20s 360s "${MAESTRO:-maestro}" --device "$serial" test \
  --format junit --output "$output/spotlight.xml" --debug-output "$output/maestro-debug" \
  --test-output-dir "$output/screens" "$toolkit/maestro/spotlight.yaml" | tee "$output/maestro.log"
stop_trace
"${device[@]}" shell dumpsys gfxinfo "$pkg" > "$output/gfxinfo.txt"
"${device[@]}" shell dumpsys meminfo "$pkg" > "$output/meminfo.txt"
"${device[@]}" logcat -d --pid="$app_pid" > "$output/app-logcat.txt"

# A fresh process must replay the pinned All query and omit the private one.
"${device[@]}" shell am start -S -W -n "$component"
app_pid=$("${device[@]}" shell pidof -s "$pkg")
mcp=(timeout 90s python3 "$toolkit/maestro_mcp.py")
flow="appId: $pkg
---
- assertVisible: Unpin search ridge
- assertNotVisible: Search again for dusk
- tapOn: Search again for ridge
- assertVisible: Ridge after rain
- assertVisible: View all Shows"
arg=$(python3 -c 'import json,sys;print(json.dumps(dict(device_id=sys.argv[1],yaml=sys.argv[2])))' "$serial" "$flow")
"${mcp[@]}" run "$arg" > "$output/mcp-run.json"
device_arg=$(python3 -c 'import json,sys;print(json.dumps(dict(device_id=sys.argv[1])))' "$serial")
"${mcp[@]}" inspect_screen "$device_arg" > "$output/mcp-hierarchy.json"
grep -q 'View all Shows' "$output/mcp-hierarchy.json"
"${mcp[@]}" take_screenshot "$device_arg" --image "$output/screens/mcp-restored.jpg" > "$output/mcp-screenshot.json"
test -s "$output/screens/mcp-restored.jpg"
