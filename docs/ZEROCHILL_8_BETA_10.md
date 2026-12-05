# ZEROCHILL 8.0 Beta 10 release checks

## ShitTok frame cost and memory

Creator swipe takeover and gallery handoff capture synchronously on the UI
thread. `ShitTokTransitionSnapshotStore.beginCapture` allocates an ARGB_8888
bitmap at the viewport size and draws the view hierarchy. When the selected
texture is available and visible, `TextureView.getBitmap()` adds a readback and
a temporary bitmap at the texture size. The texture bitmap is recycled after it
is composited. At 1080 × 2400, a viewport bitmap alone is about 9.9 MiB before
padding. The actual cost depends on the viewport, texture bounds and device.

Creator preview preparation can draw a preview again when late artwork arrives.
Category transitions use a capture with a 384 px maximum edge for retained
category frames. These frames can still issue a texture readback. The snapshot
store holds up to three transition entries, and views can hold a snapshot
while they display it. Removing the entry drops its store reference. Gallery
previews and full-size captures can therefore overlap until the owning view
releases its image and Android reclaims the bitmap. The selected playback pool
holds up to three players and reduces its prepare budget in response to decoder
initialization pressure.

There is no measured physical 120 Hz frame time or extended-session memory
result for this candidate. An optimization would need a trace tying repeatable
missed frames to capture.

### OnePlus CPH2655 acceptance

1. Install the verified Beta 10 APK over the current installation. Sample
   favorites, history, an existing download, a collection, settings and a
   prepared gallery. Confirm the current version in Settings.
2. Set the display to High refresh and check the active refresh rate in
   Developer options while ShitTok is open. Record the rate with each trace.
   At 120 Hz the nominal frame period is 8.33 ms.
3. In Android System Tracing or Perfetto, capture FrameTimeline,
   SurfaceFlinger, UI/render scheduling and CPU frequency. Capture 30 seconds
   of continuous playback, then a separate 60-second trace with repeated
   category swipes and creator gallery entry and return. Note the time of each
   gesture and which clip was playing. Compare the two runs for missed
   frame deadlines and inspect the main and RenderThread slices at the gesture.
   Use a Java or native call-stack capture when available to attribute stalls
   to bitmap allocation, view drawing or texture readback.
4. Return from portrait and landscape clips and rotate once in the gallery.
   Repeat while paused, with a slow or unavailable first frame and after an
   interrupted swipe. Open and dismiss the same gallery rapidly. Watch for a
   frozen frame, fit or position changes, black flashes, the old header and
   incorrect audio ownership.
5. For 15 minutes, switch feeds, swipe through creators and revisit galleries.
   Capture `adb shell dumpsys meminfo com.addy37.crazyshitunofficial` before
   and after, and again after 30 seconds idle. Compare native, graphics and
   total PSS across repeated runs. Record codec activity through
   `adb shell dumpsys media.metrics` where available and compare it with the
   app’s ShitTok pool diagnostics.
6. With live access, open an OnlyHaven favorite whose early posts have no
   eligible attachments. Check gallery and Following delivery, then verify a
   genuinely new upload produces one inbox notification, including distinct
   attachments when present. Repeat the check. Start and stop Smart Cache for
   a favorite while Following has another healthy creator. Confirm the healthy
   creator keeps loading and the deferred creator returns when available.

## EFukt source triage

In the Beta 9 CI sample, the EFukt listing, search and series URLs returned HTTP
200 HTML at the requested URLs. The audit extracted no canonical links. The
detail check had no listing item to inspect. Android uses the same canonical
video URL pattern with its native HTTP client and a series fallback. Cloud
egress denied a local comparison. This leaves an Android failure, a regional response and a runner
response unresolved. EFukt stays available. Reopen the release decision for
this source if testing on a representative phone reproduces a new failure
against the same URLs while the approved candidate still works.
[Beta 9 CI evidence](https://github.com/Addy37/ZEROCHILL/actions/runs/47556460202/artifacts/15947429920)

## Findings deferred to 8.1

| Finding | Evidence that would warrant reconsideration |
| --- | --- |
| ZC8-10 Older direct message pagination | A repeatable loss of access to messages needed for a supported conversation workflow |
| ZC8-11 Messaging polling optimization | A measured increase in battery use, network load or server traffic against the approved app |
| ZC8-13 Follow-request push retries | Repeated loss of accepted follow-request events on working production devices |
| ZC8-14 Extended ShitTok session retention | Reproducible memory growth, decoder exhaustion or playback loss during a normal extended session |
| ZC8-15 Backup restore interruption recovery | A supported interrupted restore reproducibly corrupts or loses user data |
