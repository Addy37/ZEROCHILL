# Overdrive field procedure · OnePlus CPH2655

Use [the progress log](OVERDRIVE_PROGRESS.md) for the baseline and decision gates. Keep raw captures on the test machine. A system trace can include other app names. Playback reports can include a page URL. Share only reviewed numeric results without titles, URLs, tokens, headers, account data or screenshots.

## Two separate tracks

1. **Real use.** Keep the approved production-signed 8.2 install and its data intact. Record version, Android/OxygenOS build, refresh setting and observed mode, resolution, battery, power saver, charging, thermal status, network type and strength, preload setting, mute, motion, Glass and cache conditions. Use an owner-approved comparable install for any future paired test. Never clear app data, install an older build over a newer one or seed the production package. For existing diagnostics use ShitTok → Share → Report, close it, leave and re-enter ShitTok to start window collection. After the block open Settings → Performance details. Keep the report private. Old builds lack the new fields. Use a fresh process per block, distinguish cold process from hot return and account for retained disk cache.
2. **Controlled replay.** Use only a disposable, empty `.dev` installation or emulator. Run the manual `shittok-startup.yml` workflow on the Overdrive branch, or use the commands below on an isolated portrait device with normal animations and networking off. The existing debug fixture changes debug preferences and feeds synthetic pages into the actual pager and playback owner. Each page uses a distinct cache key with identical bytes. It bypasses live discovery, admission, header challenges and network variability. It cannot detect a pixel identity swap or audible overlap. Do not treat debug costs as release performance.

```sh
gradle :app:assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
python3 tools/measure_shittok_swipes.py /tmp/zc-short
python3 tools/measure_shittok_swipes.py /tmp/zc-500 --cycles 25
```

One cycle injects 3 deliberate advances, 3 quick advances, 4 back/forward pairs and 6 returns. Each mode runs in a new process, Full first then Minimal, with the same 240×480 15 fps AVC fixture. Each cycle aims to end at index 0. CI uses `--slow-emulator` (2200/1800 ms deliberate advance/return versus 850/480 ms by default) to get multiple touch samples through software rendering. Rapid inputs remain 100/130 ms. Never pool these timing profiles. Check final page, gesture count, callbacks, retained, available, interrupted, sequence gaps and last playback state. 500 injected gestures may produce fewer selections. Count actual selections separately, inspect every discrepancy, repeat blocks until 500 successful changes are observed or record failure. Repeat short blocks three times per condition. Check temperature and allow cool-down. Do not automate likes, downloads, sharing, account actions or live provider load.

## Physical captures

Set `PKG=com.addy37.crazyshitunofficial` for real use or append `.dev` for the fixture. Start with a cool device, record the current refresh mode and leave its settings unchanged during the block. Repeat in normal and high-refresh modes if available. Use an external high-speed camera for true input-to-pixel time, including motion, shutter/poster and video. Count from first observed touch or first displacement past slop, state which, through first changed pixels. At 240 fps report ±1 captured frame (4.17 ms) per boundary. Record touch down, selection, settle, first correct video pixels and first motion separately. A slower drag is expected to have a longer down-to-selection interval.

```sh
adb shell dumpsys display | grep -Ei 'refreshRate|activeMode' | head
adb shell dumpsys battery | grep -Ei 'powered|level|temperature'
adb shell dumpsys thermalservice | grep -i 'Thermal Status'
adb shell dumpsys meminfo "$PKG" | grep -E 'Java Heap:|Native Heap:|Graphics:|TOTAL PSS:'
adb shell dumpsys gfxinfo "$PKG" framestats > frames-local.txt
```

For an Android 12+ trace, run the following from a second terminal while performing a **short** block. Use a debuggable/profileable build for app trace sections. Start early, keep 30 seconds of steady gestures and check trace loss. Match the package above.

```sh
adb shell perfetto --txt -c - -o /data/misc/perfetto-traces/zc.pftrace <<EOF_TRACE
buffers { size_kb: 65536 fill_policy: RING_BUFFER }
duration_ms: 30000
data_sources { config { name: "android.surfaceflinger.frametimeline" } }
data_sources { config {
  name: "linux.ftrace"
  ftrace_config {
    ftrace_events: "sched/sched_switch"
    ftrace_events: "sched/sched_waking"
    atrace_categories: "gfx"
    atrace_categories: "view"
    atrace_categories: "input"
    atrace_categories: "video"
    atrace_apps: "$PKG"
  }
} }
data_sources { config { name: "linux.process_stats" process_stats_config { scan_all_processes_on_start: true } } }
EOF_TRACE
adb pull /data/misc/perfetto-traces/zc.pftrace .
```

In Perfetto filter to this process and app layer. Compare Expected and Actual FrameTimeline by token, exclude other windows, separate app misses from SurfaceFlinger delays, inspect CPU runnable waits, main thread, RenderThread, GC and codec threads. Cross-check `zc.shittok.page_selected`, `pool_select`, `holder_bind`, `prepare`, `surface_handoff`, `refill_apply`, `batch_fetch`, `resolve_bg`, `detach` and `release` with the same prefix. Use allocation profiling in a separate short pass for `Bitmap`, category/gallery captures, codecs and allocator lifetime. Count decoder initializations/releases separately from ExoPlayer creations. A 15/24/30 fps clip can play correctly while the UI updates at 120 Hz. Do not count repeated source frames as late UI frames.

## Stress matrix

| Block | Procedure | Check |
| --- | --- | --- |
| Vertical | 10 slow, 10 rapid, 10 immediate reversals, 10 partial/canceled drags. Repeat with auto progression and explicit pause. | No stale controls, double playback, black flash, skipped pause or wrong adjacent identity. Include failures and tail hits. |
| Feed and navigation | Cycle Chaos → Following → OnlyFap → back ten times with different saved positions. Reverse a horizontal drag mid-flight. Tap creator, return, open comments, Search and Focus, pinch, rotate both ways. | Exact title, poster, frame, progress, action target, independent feed and mute state. Gallery remains tap-only. |
| Lifecycle and pressure | Home and return 20 times, including during buffering, after pause and in gallery. Repeat reduced motion on/off and Glass low/high. Repeat on a low-memory phone. | No offscreen audio, duplicate owner or lost state. Track foreground-to-correct-frame and background teardown. Observe natural OS memory/thermal signals, stop on thermal warnings. |
| Network | On a test access point compare stable Wi-Fi, a documented throttled link, offline mid-load and reconnection/change of network. Include real failures and authorized local 404, timeout and range fixtures when available. | Count stalls and total stalled ms per playing minute, initial wait separately. Check bounded retry, recovery, correct identity and provider limits. Never replay private credentials. |
| Smart Cache | With consent and an existing opted-in job, pair paused vs active indexing × muted vs audible. Repeat with and without external power, same provider and network. Include Following on the same creator. | Compare page throughput, waits, selected buffers, real rebuffer time, tail hits, deadlines and temperature. Respect storage, thermal and charging stops. Restore original state. |
| Endurance | Repeat equivalent 10-minute blocks for 120 min. Alternate normal viewing, reversals, tabs and gallery returns. Sample PSS and thermal at 0, 5, 10, then every 10 min and 5 min after idle. | Compare matched post-warm idle points, retained objects/bitmaps, GC, player and decoder counts. A single PSS increase cannot establish a leak. Record crashes, ANRs, heat, battery delta and all interruptions. |

Use the same source mix and separate cached bytes, READY leases, rendered surfaces and uncached requests. Report sample count and nearest-rank P50/P95/P99, lost reports, longest observed late streak, missing/failed selections, timeouts, retries and success fraction. No percentile on an empty group. An interrupted or retained frame is never a zero-ms fresh render. A timed-out request stays in the denominator even if its retry succeeds. Reproduce any proposed win on matched hardware before rollout.
