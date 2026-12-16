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
# Quickstep's first-boot ANR can cover a healthy foreground screen for minutes.
# Only do this on a fresh disposable runner, as in verify_release_upgrade.py.
if [[ ${GITHUB_ACTIONS:-} == true ]]; then
  for launcher in com.android.launcher3 com.google.android.apps.nexuslauncher; do
    if adb shell pm list packages "$launcher" | grep -Fxq "package:$launcher"; then
      adb shell am force-stop "$launcher"
      adb shell pm disable-user --user 0 "$launcher"
    fi
  done
fi
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell wm size 720x1600
adb shell wm density 280
adb install "$apk"
# Same fresh-emulator onboarding setup as measure_shittok_cold_start.sh.
adb shell run-as "$pkg" mkdir -p shared_prefs
printf '%s\n' '<?xml version="1.0" encoding="utf-8"?><map><boolean name="startup_wizard_v1_complete" value="true"/><boolean name="access_notice_2_8_3_accepted" value="true"/></map>' | adb shell run-as "$pkg" sh -c '"cat > shared_prefs/app_prefs.xml"'
adb shell am start -W -n "$pkg/com.webapp.crazyshit.LiveCheckActivity"
for i in {1..19}; do
  sleep 3
  output=$(timeout -k 2 5s adb -s "$ANDROID_SERIAL" logcat -d -s ShowsCheck:I)
  if grep -qE 'DONE|FAIL' <<<"$output"; then break; fi
  if [[ $((i%3)) == 2 ]]; then
    echo "$output"|tail -1
    timeout -k 2 5s adb -s "$ANDROID_SERIAL" exec-out run-as "$pkg" tar -cf - files/review | tar -xf - -C "$EVIDENCE" || true
  fi
done
echo "$output"
timeout -k 2 5s adb -s "$ANDROID_SERIAL" exec-out run-as "$pkg" tar -cf - files/review | tar -xf - -C "$EVIDENCE"
grep -q 'DONE' <<<"$output"
