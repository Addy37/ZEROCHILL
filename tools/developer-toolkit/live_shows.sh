#!/usr/bin/env bash
# Fresh, unsigned-in Debug install on the disposable GitHub emulator only.
set -euo pipefail
pkg=com.addy37.crazyshitunofficial.dev
apk=app/build/outputs/apk/debug/app-debug.apk
[[ ${ANDROID_SERIAL:?} == emulator-* && $(adb shell getprop ro.kernel.qemu) == 1 ]]
[[ $(apkanalyzer manifest application-id "$apk") == "$pkg" ]]
apkanalyzer manifest permissions "$apk" | grep android.permission.INTERNET
mkdir -p "$EVIDENCE"
export MAESTRO_CLI_NO_ANALYTICS=true MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=true
# Preserve only non-content diagnostics from this unsigned-in AVD.
trap 'adb logcat -b events -d -s am_anr am_crash > "$EVIDENCE/app-events.txt" || true' EXIT
adb install "$apk"
# Same fresh-emulator onboarding setup as measure_shittok_cold_start.sh.
adb shell run-as "$pkg" mkdir -p shared_prefs
printf '%s\n' '<?xml version="1.0" encoding="utf-8"?><map><boolean name="startup_wizard_v1_complete" value="true"/><boolean name="access_notice_2_8_3_accepted" value="true"/></map>' | adb shell run-as "$pkg" sh -c '"cat > shared_prefs/app_prefs.xml"'
adb shell am start -W -n "$pkg/com.webapp.crazyshit.SplashActivity"
sleep 6
mcp=(timeout 110s python3 tools/developer-toolkit/maestro_mcp.py)
flow=$(python3 - "$ANDROID_SERIAL" "$pkg" <<'PY'
import json, sys
print(json.dumps(dict(device_id=sys.argv[1], yaml=f"""appId: {sys.argv[2]}
---
- tapOn:
    text: "Wait"
    optional: true
- tapOn:
    text: "NOT NOW"
    optional: true
- runFlow:
    when:
      visible: "Wait"
    commands:
      - tapOn: "Wait"
- extendedWaitUntil:
    visible: "Shows tab|Shows"
    timeout: 30000
- tapOn: "Shows tab|Shows"
- assertVisible: "Search Shows"
""")))
PY
)
device="{\"device_id\":\"$ANDROID_SERIAL\"}"
"${mcp[@]}" run "$flow" > "$EVIDENCE/navigation.json" || echo 'Check MCP navigation'
if grep -q '"isError": true' "$EVIDENCE/navigation.json"; then
  "${mcp[@]}" run "$flow" > "$EVIDENCE/navigation-retry.json" || echo 'Check MCP retry'
fi
sleep 12
"${mcp[@]}" inspect_screen "$device" > "$EVIDENCE/hierarchy.json" || echo 'Check MCP hierarchy'
"${mcp[@]}" take_screenshot "$device" --image "$EVIDENCE/home.jpg" > "$EVIDENCE/capture.json"
if [[ ${LIVE_MODE:-shelves} == interactions ]]; then
  python3 tools/developer-toolkit/live_interactions.py
else
  python3 tools/developer-toolkit/live_shelves.py "$EVIDENCE"
fi
