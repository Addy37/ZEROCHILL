#!/usr/bin/env bash
set -euo pipefail

toolkit=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
apk=${1:?Usage: run_shows.sh toolkit.apk output-directory}
output=${2:?Provide an evidence directory}
serial=${ANDROID_SERIAL:?Set ANDROID_SERIAL to the disposable Android emulator}
pkg=com.addy37.crazyshitunofficial.dev.toolkit
flow="$toolkit/maestro/shows-episode-picker.yaml"
device=(timeout -k 5 40 adb -s "$serial")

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
device_trace="/data/misc/perfetto-traces/zerochill-shows-$$.pftrace"
trace_pid=
app_pid=
export MAESTRO_CLI_NO_ANALYTICS=true MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=true

finish() {
  local result=$? trace_result=0
  trap - EXIT
  set +e
  if [[ -n $app_pid ]]; then
    "${device[@]}" logcat -d -t 1000 --pid="$app_pid" > "$output/app-logcat.txt" 2>&1
    "${device[@]}" shell dumpsys gfxinfo "$pkg" > "$output/gfxinfo.txt" 2>&1
    "${device[@]}" shell dumpsys meminfo "$pkg" > "$output/meminfo.txt" 2>&1
  fi
  if [[ -n $trace_pid ]]; then
    # Perfetto's background mode documents SIGTERM for a graceful flush.
    "${device[@]}" shell kill -TERM "$trace_pid" 2>/dev/null
    for attempt in {1..10}; do
      "${device[@]}" shell kill -0 "$trace_pid" 2>/dev/null || break
      sleep 1
    done
    "${device[@]}" pull "$device_trace" "$output/shows.pftrace" &&
      bash "$toolkit/trace_report.sh" "$output/shows.pftrace" "$output/perfetto" ||
      trace_result=$?
    "${device[@]}" shell rm -f "$device_trace"
  else
    trace_result=1
  fi
  if (( result != 0 )); then
    "${device[@]}" exec-out screencap -p > "$output/screens/failure.png"
    exit "$result"
  fi
  exit "$trace_result"
}
trap finish EXIT

# This disposable AVD otherwise covers playback with Android's first-use tutorial,
# consuming Back instead of returning to the collection.
"${device[@]}" shell settings put secure immersive_mode_confirmations confirmed
"${device[@]}" install -r "$apk"
"${device[@]}" shell am force-stop "$pkg"
# The separate picker passed on both revisions. Start the production hub
# directly so Android cannot deliver the journey intent to an open picker.
mcp=(timeout 90s python3 "$toolkit/maestro_mcp.py")
device_arg=$(python3 -c 'import json, sys; print(json.dumps({"device_id": sys.argv[1]}))' "$serial")
"${device[@]}" shell getprop ro.build.fingerprint > "$output/android-build.txt"
"${device[@]}" shell am start -W -n "$pkg/com.webapp.crazyshit.ShowsToolkitActivity" --ez journey true
app_pid=$("${device[@]}" shell pidof -s "$pkg")
"${device[@]}" shell dumpsys gfxinfo "$pkg" reset > /dev/null
"${device[@]}" exec-out screencap -p > "$output/screens/hub-start.png"
echo "Starting capture"
trace_pid=$("${device[@]}" shell perfetto --background-wait --txt -c - -o "$device_trace" \
  < "$toolkit/perfetto/shows.pbtxt" 2> "$output/perfetto-start.log")
[[ $trace_pid =~ ^[0-9]+$ ]]
timeout -k 5 95 adb -s "$serial" shell screenrecord --size 720x1600 --bit-rate 1800000 --time-limit 85 /sdcard/shows.mp4 &
recorder=$!
echo "Running navigation"
journey_status=0
timeout -k 10 155 "${MAESTRO:-maestro}" --device "$serial" test --format junit --output "$output/journey.xml" \
  --debug-output "$output/maestro-debug" --test-output-dir "$output/screens" \
  "$toolkit/maestro/shows-journey.yaml" | tee "$output/journey.log" || journey_status=$?
"${device[@]}" shell pkill -INT screenrecord || true
wait "$recorder" || true
echo "Capture complete"
"${device[@]}" pull /sdcard/shows.mp4 "$output/shows.mp4" || true
if (( journey_status == 0 )); then
  "${device[@]}" logcat -d -s ShowsToolkit:I > "$output/playback.log"
  grep -q "Media3 playback advanced" "$output/playback.log"
  "${device[@]}" shell input keyevent HOME
  sleep 2
  "${device[@]}" shell am start -W --activity-reorder-to-front -n "$pkg/com.webapp.crazyshit.ShowsToolkitActivity"
  "${mcp[@]}" inspect_screen "$device_arg" > "$output/mcp-return.json"
  grep -q 'CrazyShit Categories' "$output/mcp-return.json"
fi
exit "$journey_status"
