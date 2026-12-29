#!/usr/bin/env bash
set -euo pipefail

toolkit=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
apk=${1:?Usage: run_shows.sh toolkit.apk output-directory}
output=${2:?Provide an evidence directory}
serial=${ANDROID_SERIAL:?Set ANDROID_SERIAL to the disposable Android emulator}
pkg=com.addy37.crazyshitunofficial.dev.toolkit
flow="$toolkit/maestro/shows-episode-picker.yaml"
device=(adb -s "$serial")

if [[ $serial != emulator-* || $("${device[@]}" shell getprop ro.kernel.qemu) != 1 ]]; then
  echo "Shows toolkit requires a disposable Android emulator." >&2
  exit 1
fi
# Verify the APK identity and network isolation before installing anything.
[[ $(apkanalyzer manifest application-id "$apk") == "$pkg" ]]
permissions=$(apkanalyzer manifest permissions "$apk")
if [[ $permissions == *android.permission.INTERNET* ]]; then
  echo "Toolkit APK declares internet access." >&2
  exit 1
fi

mkdir -p "$output/screens" "$output/maestro-debug"
output=$(cd "$output" && pwd)
trace_name=shows
if [[ ${SCENARIO:-} == shelves ]]; then trace_name=shelves; fi
device_trace="/data/misc/perfetto-traces/zerochill-shows-$$.pftrace"
trace_pid=
app_pid=
paused_launchers=()
export MAESTRO_CLI_NO_ANALYTICS=true MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=true

restore_launchers() {
  local launcher
  for launcher in "${paused_launchers[@]}"; do
    timeout 12s "${device[@]}" shell pm enable --user 0 "$launcher"
  done
  paused_launchers=()
}

finish() {
  local result=$? trace_result=0
  trap - EXIT
  set +e
  if ! timeout 8s "${device[@]}" get-state | grep -qx device; then
    echo "Emulator disconnected during the offline journey. See the saved Maestro commands." >&2
    exit 1
  fi
  if [[ -n $app_pid ]]; then
    timeout 12s "${device[@]}" logcat -d -t 1000 --pid="$app_pid" > "$output/app-logcat.txt" 2>&1
    timeout 12s "${device[@]}" shell dumpsys gfxinfo "$pkg" > "$output/gfxinfo.txt" 2>&1
    timeout 12s "${device[@]}" shell dumpsys meminfo "$pkg" > "$output/meminfo.txt" 2>&1
  fi
  if [[ -n $trace_pid ]]; then
    # Perfetto's background mode documents SIGTERM for a graceful flush.
    "${device[@]}" shell kill -TERM "$trace_pid" 2>/dev/null
    for attempt in {1..10}; do
      "${device[@]}" shell kill -0 "$trace_pid" 2>/dev/null || break
      sleep 1
    done
    "${device[@]}" pull "$device_trace" "$output/$trace_name.pftrace" &&
      bash "$toolkit/trace_report.sh" "$output/$trace_name.pftrace" "$output/perfetto" ||
      trace_result=$?
    "${device[@]}" shell rm -f "$device_trace"
  else
    trace_result=1
  fi
  restore_launchers
  if (( result != 0 )); then
    "${device[@]}" exec-out screencap -p > "$output/screens/failure.png"
    exit "$result"
  fi
  exit "$trace_result"
}
trap finish EXIT

# A first-boot Quickstep dialog can cover the picker even after dismissing it.
# Only pause the launchers on our disposable CI emulator, then restore them
# for the HOME and return check.
if [[ ${GITHUB_ACTIONS:-} == true ]]; then
  for launcher in com.android.launcher3 com.google.android.apps.nexuslauncher; do
    if "${device[@]}" shell pm list packages -e "$launcher" | grep -Fxq "package:$launcher"; then
      "${device[@]}" shell am force-stop "$launcher"
      "${device[@]}" shell pm disable-user --user 0 "$launcher"
      paused_launchers+=("$launcher")
    fi
  done
  "${device[@]}" shell settings put secure immersive_mode_confirmations confirmed
  "${device[@]}" shell wm size 720x1600
  "${device[@]}" shell wm density 280
fi
"${device[@]}" install -r "$apk"
"${device[@]}" shell am force-stop "$pkg"
extras=()
if [[ $trace_name == shelves ]]; then extras=(--ez journey true --ez shelves true); fi
"${device[@]}" shell am start -W -n "$pkg/com.webapp.crazyshit.ShowsToolkitActivity" "${extras[@]}"
app_pid=$("${device[@]}" shell pidof -s "$pkg")
"${device[@]}" shell dumpsys gfxinfo "$pkg" reset > /dev/null
"${device[@]}" shell getprop ro.build.fingerprint > "$output/android-build.txt"

mcp=(timeout 90s python3 "$toolkit/maestro_mcp.py")
device_arg=$(python3 -c 'import json, sys; print(json.dumps({"device_id": sys.argv[1]}))' "$serial")
if [[ $trace_name == shelves ]]; then
  trace_pid=$("${device[@]}" shell perfetto --background-wait --txt -c - -o "$device_trace" \
    < "$toolkit/perfetto/shows.pbtxt" 2> "$output/perfetto-start.log")
  [[ $trace_pid =~ ^[0-9]+$ ]]
  timeout --kill-after=20s 240s "${MAESTRO:-maestro}" --device "$serial" test \
    --format junit --output "$output/maestro.xml" --debug-output "$output/maestro-debug" \
    --test-output-dir "$output/screens" "$toolkit/maestro/shows-shelves.yaml" | tee "$output/maestro.log"

  # Leave the weekly sheet via MCP, checking both the rail position and the removal.
  mcp_flow="appId: $pkg
---
- assertVisible: 'Open Low tide.*'
- pressKey: Back
- assertVisible: 'Open Blue hour.*'
- assertNotVisible: 'Open Low tide.*'
- assertVisible: 'Resume Dawn over the northern range.*'
- assertNotVisible: 'Resume Night crossing.*'"
  run_arg=$(python3 -c 'import json, sys; print(json.dumps({"device_id": sys.argv[1], "yaml": sys.argv[2]}))' "$serial" "$mcp_flow")
  "${mcp[@]}" run "$run_arg" > "$output/mcp-run.json"
  "${mcp[@]}" inspect_screen "$device_arg" > "$output/mcp-hierarchy.json"
  grep -q 'Open Blue hour' "$output/mcp-hierarchy.json"
  "${mcp[@]}" take_screenshot "$device_arg" --image "$output/screens/mcp-return.jpg" > "$output/mcp-screenshot.json"
  test -s "$output/screens/mcp-return.jpg"
  exit 0
fi

timeout --kill-after=20s 300s "${MAESTRO:-maestro}" --device "$serial" test --format junit --output "$output/maestro.xml" \
  --debug-output "$output/maestro-debug" --test-output-dir "$output/screens" "$flow" |
  tee "$output/maestro.log"

# The protocol client uses the same running emulator and verifies the resulting UI state.
"${mcp[@]}" > "$output/mcp-tools.json"
"${mcp[@]}" list_devices > "$output/mcp-devices.json"
printf -v mcp_flow 'appId: %s\n---\n- tapOn: Browse episodes\n- assertVisible: Jump to episodes\n' "$pkg"
run_arg=$(python3 -c 'import json, sys; print(json.dumps({"device_id": sys.argv[1], "yaml": sys.argv[2]}))' "$serial" "$mcp_flow")
"${mcp[@]}" run "$run_arg" > "$output/mcp-run.json"
"${mcp[@]}" inspect_screen "$device_arg" > "$output/mcp-hierarchy.json"
grep -q 'Jump to episodes' "$output/mcp-hierarchy.json"
"${mcp[@]}" take_screenshot "$device_arg" --image "$output/screens/mcp-picker.jpg" \
  > "$output/mcp-screenshot.json"
test -s "$output/screens/mcp-picker.jpg"

# Starting the same top activity otherwise only delivers onNewIntent to the picker.
"${device[@]}" shell am start -S -W -n "$pkg/com.webapp.crazyshit.ShowsToolkitActivity" --ez journey true
app_pid=$("${device[@]}" shell pidof -s "$pkg")
"${device[@]}" shell dumpsys gfxinfo "$pkg" reset > /dev/null
"${device[@]}" exec-out screencap -p > "$output/screens/hub-start.png"
trace_pid=$("${device[@]}" shell perfetto --background-wait --txt -c - -o "$device_trace" \
  < "$toolkit/perfetto/shows.pbtxt" 2> "$output/perfetto-start.log")
[[ $trace_pid =~ ^[0-9]+$ ]]
timeout 100s "${device[@]}" shell screenrecord --size 720x1600 --bit-rate 1800000 --time-limit 85 /sdcard/shows.mp4 &
recorder=$!
journey_status=0
timeout --kill-after=20s 300s "${MAESTRO:-maestro}" --device "$serial" test --format junit --output "$output/journey.xml" \
  --debug-output "$output/maestro-debug" --test-output-dir "$output/screens" \
  "$toolkit/maestro/shows-journey.yaml" | tee "$output/journey.log" || journey_status=$?
"${device[@]}" shell pkill -INT screenrecord || true
wait "$recorder" || true
"${device[@]}" pull /sdcard/shows.mp4 "$output/shows.mp4" || true
if (( journey_status == 0 )); then
  "${device[@]}" logcat -d -s ShowsToolkit:I > "$output/playback.log"
  grep -q "Media3 playback advanced" "$output/playback.log"
  restore_launchers
  "${device[@]}" shell input keyevent HOME
  sleep 2
  "${device[@]}" shell am start -W --activity-reorder-to-front -n "$pkg/com.webapp.crazyshit.ShowsToolkitActivity"
  "${mcp[@]}" inspect_screen "$device_arg" > "$output/mcp-return.json"
  grep -q 'CrazyShit Categories' "$output/mcp-return.json"
fi
exit "$journey_status"
