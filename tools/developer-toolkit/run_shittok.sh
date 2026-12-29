#!/usr/bin/env bash
set -euo pipefail

toolkit=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
apk=${1:?Usage: run_shittok.sh toolkit.apk output-directory}
output=${2:?Provide an evidence directory}
serial=${ANDROID_SERIAL:?Set ANDROID_SERIAL to the disposable Android emulator}
pkg=com.addy37.crazyshitunofficial.dev.toolkit
device=(adb -s "$serial")
[[ $serial == emulator-* && $("${device[@]}" shell getprop ro.kernel.qemu) == 1 ]]
[[ $(apkanalyzer manifest application-id "$apk") == "$pkg" ]]
permissions=$(apkanalyzer manifest permissions "$apk")
[[ $permissions != *android.permission.INTERNET* ]]

mkdir -p "$output/screens" "$output/maestro-debug"
output=$(cd "$output" && pwd)
export MAESTRO_CLI_NO_ANALYTICS=true MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=true
trace="/data/misc/perfetto-traces/zerochill-shittok-$$.pftrace"
trace_pid=
app_pid=
stop_trace() {
  local result=0
  if [[ -n $trace_pid ]]; then
    "${device[@]}" shell kill -TERM "$trace_pid" 2>/dev/null || true
    for attempt in {1..10}; do
      "${device[@]}" shell kill -0 "$trace_pid" 2>/dev/null || break
      sleep 1
    done
    "${device[@]}" pull "$trace" "$output/shittok.pftrace" || result=1
    "${device[@]}" shell rm -f "$trace" || true
    trace_pid=
    if [[ -n ${TRACE_PROCESSOR:-} ]]; then
      bash "$toolkit/trace_report.sh" "$output/shittok.pftrace" "$output/perfetto" || result=1
    fi
  fi
  return "$result"
}
finish() {
  local result=$?
  trap - EXIT
  set +e
  if ! timeout 8s "${device[@]}" get-state | grep -qx device; then
    echo "Emulator disconnected during the offline journey. See the saved Maestro commands." >&2
    exit 1
  fi
  stop_trace || result=1
  if [[ -n $app_pid ]]; then
    timeout 12s "${device[@]}" logcat -d --pid="$app_pid" > "$output/app-logcat.txt"
    timeout 12s "${device[@]}" shell dumpsys gfxinfo "$pkg" > "$output/gfxinfo.txt"
    if (( result != 0 )); then
      grep -E 'ShitTokToolkit|AndroidRuntime' "$output/app-logcat.txt" | tail -35
    fi
  fi
  if (( result != 0 )); then "${device[@]}" exec-out screencap -p > "$output/screens/failure.png"; fi
  exit "$result"
}
trap finish EXIT

if [[ ${GITHUB_ACTIONS:-} == true ]]; then
  "${device[@]}" shell wm size 720x1600
  "${device[@]}" shell wm density 280
fi
"${device[@]}" install -r "$apk"
# Exercise the production grid with delayed local Glide images before the playback trace.
"${device[@]}" shell am start -S -W -n "$pkg/com.webapp.crazyshit.OnlyFapGalleryLayoutProbeActivity"
app_pid=$("${device[@]}" shell pidof -s "$pkg")
for attempt in {1..60}; do
  timeout 12s "${device[@]}" logcat -d --pid="$app_pid" -s ZeroChillGalleryLayout:I AndroidRuntime:E > "$output/gallery.log"
  if grep -Eq 'PASS mixed ratios|FAIL stage|FATAL EXCEPTION' "$output/gallery.log"; then break; fi
  sleep 1
done
cat "$output/gallery.log"
if grep -Eq 'FAIL stage|FATAL EXCEPTION' "$output/gallery.log"; then exit 1; fi
grep -q 'PASS filtered gallery restore' "$output/gallery.log"
grep -q 'PASS mixed ratios' "$output/gallery.log"
"${device[@]}" exec-out screencap -p > "$output/screens/gallery-restored.png"
"${device[@]}" shell am start -S -W -n "$pkg/com.webapp.crazyshit.ShitTokToolkitActivity"
app_pid=$("${device[@]}" shell pidof -s "$pkg")
wait_for_log() {
  for attempt in {1..30}; do
    timeout 12s "${device[@]}" logcat -d --pid="$app_pid" -s ShitTokToolkit:I > "$output/playback.log"
    if grep -q "$1" "$output/playback.log"; then return 0; fi
    sleep 1
  done
  echo "Missing player evidence: $1" >&2
  return 1
}
wait_for_log 'READY'
grep -q 'PASS Following rotation A0 B A1' "$output/playback.log"
y=$(sed -n 's/.*scrubY=\([0-9]*\).*/\1/p' "$output/playback.log" | tail -1)
(( y > 65 && y < 100 ))
# Maestro validates swipe points before expanding environment variables.
sed -e "s/\${SCRUB_Y}/$y/g" -e "s/\${END_Y}/$((y - 6))/g" \
  "$toolkit/maestro/shittok-gestures.yaml" > "$output/shittok-gestures.yaml"
# The existing trace config follows the isolated toolkit package regardless of the mounted tab.
trace_pid=$("${device[@]}" shell perfetto --background-wait --txt -c - -o "$trace" \
  < "$toolkit/perfetto/shows.pbtxt" 2> "$output/perfetto-start.log")
[[ $trace_pid =~ ^[0-9]+$ ]]
timeout --kill-after=20s 300s "${MAESTRO:-maestro}" --device "$serial" test \
  --format junit --output "$output/gestures.xml" --debug-output "$output/maestro-debug" \
  --test-output-dir "$output/screens" "$output/shittok-gestures.yaml" | tee "$output/maestro.log"
wait_for_log 'PASS paused return'
grep -q 'PASS relative seek' "$output/playback.log"
grep -q 'PASS cancelled pull' "$output/playback.log"
cat "$output/playback.log"

# After Back, the first vertical swipe must reach late-arriving Blue Ridge ahead of Nova Arc's second clip.
# Travel well over half a page even when the emulator coalesces the first few moves.
mcp=(timeout 90s python3 "$toolkit/maestro_mcp.py")
printf -v flow 'appId: %s\n---\n- swipe:\n    start: 42%%, 74%%\n    end: 42%%, 11%%\n    duration: 650\n    waitToSettleTimeoutMs: 1000\n- assertVisible: "Open Blue Ridge gallery"\n' "$pkg"
arg=$(python3 -c 'import json,sys;print(json.dumps(dict(device_id=sys.argv[1],yaml=sys.argv[2])))' "$serial" "$flow")
"${mcp[@]}" run "$arg" > "$output/mcp-run.json"
wait_for_log 'PASS Following swipe to second creator'
stop_trace
device_arg=$(python3 -c 'import json,sys;print(json.dumps(dict(device_id=sys.argv[1])))' "$serial")
"${mcp[@]}" inspect_screen "$device_arg" > "$output/mcp-hierarchy.json"
grep -q 'Open Blue Ridge gallery' "$output/mcp-hierarchy.json"
"${mcp[@]}" take_screenshot "$device_arg" --image "$output/screens/mcp-next.jpg" > "$output/mcp-screenshot.json"
test -s "$output/screens/mcp-next.jpg"

# Separate optional recording on the second clip. Keep encoder work outside the trace.
if [[ ${GITHUB_ACTIONS:-} == true ]]; then
  video="/sdcard/zerochill-shittok-$$.mp4"
  timeout 20s "${device[@]}" shell screenrecord --size 720x1600 --bit-rate 2500000 \
    --time-limit 9 "$video" > "$output/recorder.log" 2>&1 &
  recorder=$!
  sleep 1
  "${device[@]}" shell input swipe 324 "$((16 * y))" 540 "$((16 * (y - 6)))" 1450
  sleep 1
  "${device[@]}" shell input swipe 590 480 150 480 950
  sleep 2
  "${device[@]}" shell input keyevent BACK
  if wait "$recorder"; then
    "${device[@]}" pull "$video" "$output/shittok.mp4" || echo 'Screen recording unavailable' >&2
  else
    echo 'Emulator recorder unavailable, see recorder.log' >&2
  fi
  "${device[@]}" shell rm -f "$video" || true
fi
