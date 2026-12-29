# Android Developer Toolkit

Use the **Android Developer Toolkit** workflow from GitHub Actions for targeted Android checks. It uses standard Linux runners, the existing Android emulator action, JDK 17, Gradle 8.11.1 and the app’s Robolectric setup. Roborazzi uses the existing Java 21 test launcher. Fast Beta builds run on their existing workflow.

| Need | Tool | Evidence |
|---|---|---|
| Exercise taps, scrolling, gestures and Back | Maestro | JUnit XML, before/after PNGs, command log and failure screenshot |
| Explore the current Android screen and try a flow | Maestro MCP | Tool list, device list, view hierarchy, interaction result and screenshot |
| Detect unexpected changes to a stable UI state | Roborazzi | Reference pixels, current image, comparison image and JSON when pixels differ |
| Find frames with jank, inspect CPU scheduling or track memory | Perfetto | Raw trace, frame-duration percentiles, jank counts, process memory counters, CPU time and picker trace sections |

## Run the Shows checks

Once the workflow is registered on the default branch, choose **Actions → Android Developer Toolkit → Run workflow** and select the branch. The default `all` runs only `visual` and `device`. Use the evidence from the exact run under review. Offline evidence expires after seven days. Fast Beta uses its separate workflow.

- **visual** verifies the compact and featured title treatments, both shelf shapes, loading, retry, search, sharing, a real collection and two picker selections. The fixture supplies sample episodes and backgrounds to the production views. This job also checks the offline collection badges, portrait and landscape filmstrips, ShitTok controls, interface styles and Appearance Studio.
- **device** installs the separate `com.addy37.crazyshitunofficial.dev.toolkit` package on a disposable AVD. The runner checks that it has no Internet permission. Maestro exercises a 124-episode picker, then MCP reopens it, reads the hierarchy and captures the sheet. The second flow retries the production hub, browses a category via the existing warm cache, searches and selects a range, opens the watch activity with the local Debug video, checks Back and scrolls the shelf. Playback evidence comes from the Media3 player position. The plain application, activity, local data and test dependencies are kept out of Release.
- **compare-device** builds the same offline harness on both the Beta 18 production tree and the selected revision. The workflow uses separate disposable checkouts and the same emulator profile. Compare completed journeys only. See the trace and device artifacts for each matrix entry.
- **live-shelves** uses the ordinary Internet-enabled Debug build and real source configuration for both revisions. The runner uses the existing fresh-emulator startup setup, declines optional access setup, opens Shows via Maestro MCP and walks exposed cards by accessibility bounds. Consult the index and screenshots to check coverage. An unavailable directory cannot be verified by counting the reachable entries.
- **live-interactions** uses Maestro MCP for a signed-out search, menu, category, share sheet, range, playback and return. Opening the share sheet sends nothing. Review the resulting captures and hierarchy even when a command succeeded. A visible player alone does not prove a working stream.

Live jobs are separate from offline checks and may contain sensitive source imagery. Keep their captures in the scoped one-day Actions artifacts. Do not commit them as references. Both network and offline jobs require an accelerated disposable emulator. During the Shows PR the toolkit runs directly on the same-repository PR head.

## Roborazzi from Cloud Codex

Activate the workspace’s Android/Gradle toolchain and run:

```bash
gradle --no-daemon -PzerochillDeveloperToolkit=true -PzerochillVisualMode=verify \
  :app:testDebugUnitTest --tests '*.ShowsScreenshotTest'
```

- To run the full screenshot suite locally, omit the `--tests` selector. The toolkit Gradle filter limits the task to screenshot tests and Shows episode ranges.
- Use `verify` to fail on a visual change or a missing reference image. Review the checked-in PNGs in `app/src/toolkitTest/screenshots/` and generated evidence in `app/build/outputs/developer-toolkit/visual/`.
- Use `compare` to inspect changed pixels without making the difference itself fail the task.
- Use `record` to generate proposed reference images for an intentional design change. Review the image diff before committing PNGs and rerun `verify`. Actions uploads the proposed references as an artifact.
- Add new visual tests as `*ScreenshotTest` classes in the toolkit test source set. Use fixed synthetic data and stable theme, density, locale and dimensions. Capture distinct UI states separately and keep reference images free of personal data and live artwork.

## Maestro and Maestro MCP from Cloud Codex

Install the pinned CLI in the workspace and use the stdio client directly from the current Codex session:

```bash
export MAESTRO="$(bash tools/developer-toolkit/install.sh maestro "$PWD/.gradle/developer-toolkit")"
export MAESTRO_OPTS="-Duser.home=\"$PWD/.gradle/developer-toolkit\""
timeout 90s python3 tools/developer-toolkit/maestro_mcp.py
timeout 90s python3 tools/developer-toolkit/maestro_mcp.py list_devices
```

With a booted, disposable Android emulator and the toolkit fixture open, use its device ID from `list_devices`:

```bash
timeout 90s python3 tools/developer-toolkit/maestro_mcp.py inspect_screen \
  '{"device_id":"emulator-5554"}'
timeout 90s python3 tools/developer-toolkit/maestro_mcp.py run \
  '{"device_id":"emulator-5554","yaml":"appId: com.addy37.crazyshitunofficial.dev.toolkit\n---\n- tapOn: Browse episodes\n- assertVisible: Jump to episodes"}'
timeout 90s python3 tools/developer-toolkit/maestro_mcp.py take_screenshot \
  '{"device_id":"emulator-5554"}' --image /tmp/shows-picker.jpg
```

If the executor supports user-managed Codex CLI MCP servers, register Maestro before starting a new CLI session:

```bash
codex mcp add maestro --env "MAESTRO_OPTS=$MAESTRO_OPTS" \
  --env MAESTRO_CLI_NO_ANALYTICS=true --env MAESTRO_CLI_ANALYSIS_NOTIFICATION_DISABLED=true \
  -- "$MAESTRO" mcp --no-viewer --working-dir "$PWD"
```

Hosted Codex sessions can use the stdio client even when they cannot add native MCP tools to the current session. A Cloud machine without Android or KVM can run the host tools and analyze downloaded evidence. Use Actions for device interaction when the Cloud machine has no usable emulator. GitHub’s emulator is reachable only inside its running job.

## Perfetto

The device suite records a bounded Android trace during the Shows flow. It also collects app logcat, `gfxinfo` and `meminfo`. Read the Actions summary and open `shows.pftrace` in Perfetto UI to inspect janky frames, thread scheduling, picker trace markers and memory over time. Use the same API, device profile, workload and animation settings for comparisons. An emulator trace measures the fixture on that runner. Use the existing [Shows Macrobenchmark](../../baselineprofile/src/main/java/com/webapp/crazyshit/baselineprofile/ShowsWatchMotionBenchmark.kt) lane for the broader watch-and-return journey and record physical-device evidence for hardware performance claims.

To regenerate the CSVs from an Actions artifact in Cloud Codex:

```bash
export TRACE_PROCESSOR="$(bash tools/developer-toolkit/install.sh perfetto "$PWD/.gradle/developer-toolkit")"
bash tools/developer-toolkit/trace_report.sh path/to/shows.pftrace /tmp/shows-report
```

- `frames.csv` groups Shows surface frames and summarizes recorded durations and jank classifications.
- `memory.csv` summarizes sampled process memory counters. `meminfo.txt` adds an end-of-run memory breakdown.
- `scheduling.csv` shows CPU time by thread. `sections.csv` reports the toolkit markers for correlation with frame timing.
- Keep full traces and screenshots in scoped development artifacts. The pilot collects synthetic fixture activity and uses no backend credentials.

## Startup tour and update alerts

The `welcome` emulator scenario runs separately from Fast Beta. Use a fresh, disposable AVD and set `SCENARIO=welcome` when calling `run_dock.sh`. The driver installs the same offline toolkit APK twice, so Android supplies distinct install and update times. It seeds a previous acknowledgement and completed setup only in the isolated toolkit app. This exercises the production invitation and tour replay, not an installation over a signed public build.

Maestro opens the update alert, expands the transfer, returns to browsing and confirms the sample ready action. Sample byte counts replace the download. No installer is called. The ordinary launcher handoff then opens the main screen, where Maestro opens What’s New from the dock, changes highlights and tries the interactive tour. MCP checks the Later action and reopens the alert. The device evidence includes screenshots, a view hierarchy, a trace and command results. These are offline emulator checks.

## ShitTok gesture check

The `shittok` device scenario uses the isolated, offline toolkit package. With a disposable emulator, the same environment as the Shows device job and the toolkit Debug APK, run
`bash tools/developer-toolkit/run_shittok.sh app/build/outputs/apk/debug/app-debug.apk "$EVIDENCE"`.

Before the playback trace, the gallery fixture loads local artwork through Glide, scrolls, toggles favorites and reopens the grid. It saves a visible tile and offset, filters the list, switches from two columns to five and back, and verifies that the same tile returns at the saved offset. The runner saves `gallery.log` and `screens/gallery-restored.png`.

The host admits two clips from one creator. After the first frame, it pauses playback and adds a second creator through the production Following queue. It verifies the order A0, B, A1 and checks that the same player stays paused. Maestro then scrubs, cancels a short creator pull, opens a prepared gallery and returns. The host checks the actual Media3 position and pause state. MCP swipes to the second creator. The optional recording runs separately from the Perfetto trace. The trace describes this emulator and fixture only.

For the portrait playback, scrub and creator pull pixels, use the Roborazzi command above with `--tests '*.ShitTokScreenshotTest'`. The background is a synthetic gradient behind production controls. The preview can fall back to time alone when a frame cannot be extracted.
