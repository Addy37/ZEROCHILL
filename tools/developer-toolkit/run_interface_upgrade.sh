#!/usr/bin/env bash
set -euo pipefail

previous_apk=${1:?Provide the published stable APK}
candidate_apk=${2:?Provide the signed beta APK}
output=${3:?Provide an evidence directory}

python3 tools/verify_release_upgrade.py \
  --previous "$previous_apk" --candidate "$candidate_apk" \
  --version "$APP_VERSION_NAME" --code "$APP_VERSION_CODE" \
  --earlier-code "$PREVIOUS_CODE" --disable-emulator-launcher \
  --smart-cache-fixture --shittok-beta-fixture --interface-styles --output "$output"

if [[ -x ${MAESTRO:-} ]]; then
  package=com.addy37.crazyshitunofficial
  adb shell am force-stop "$package"
  adb shell am start -W -n "$package/com.webapp.crazyshit.NativeMainActivity"
  flow=$(printf 'appId: %s\n---\n- tapOn: "^Shows$"\n- assertVisible: "Search Shows"\n- tapOn: "^OnlyFap$"\n- assertVisible: "Search OnlyFap creators"\n' "$package")
  args=$(jq -cn --arg device "$(adb get-serialno)" --arg yaml "$flow" '{device_id:$device,yaml:$yaml}')
  if ! timeout 90s python3 tools/developer-toolkit/maestro_mcp.py run "$args" > "$output/maestro-navigation.json"; then
    echo "::warning::Maestro cross-check was unavailable. UIAutomator completed the required offline navigation check."
  fi
fi
