package com.webapp.crazyshit;

import android.app.Activity;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Display;
import android.view.FrameMetrics;
import android.view.Window;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/** In-memory timings for this app session. No URLs or saved history. CrashReporter may attach a sanitized summary. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class AppPerformance {
    private static final long STARTED = SystemClock.elapsedRealtime();
    private static final Map<String, long[]> TIMINGS = new LinkedHashMap<>();
    private static final WeakHashMap<Activity, Window.OnFrameMetricsAvailableListener> LISTENERS = new WeakHashMap<>();
    private static final WeakHashMap<Window, ProfileWindow> PROFILE_WINDOWS = new WeakHashMap<>();
    private static final ProfileFrames PROFILE_FRAMES = new ProfileFrames();
    private static final ProfileFrames PROFILE_SCROLL_FRAMES = new ProfileFrames();
    private static int profileAttached, profileLoaded, profilePeakAttached;
    private static long profileLayouts, profileLayoutTotal, profileLayoutWorst;
    private static Handler frameHandler;
    private static long frames, slowFrames;
    private static boolean firstDraw;
    private AppPerformance() { }
    static void begin() {
        record("Application entry from process start", SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime());
    }

    private static final java.util.Set<String> STARTUP_EVENTS = new java.util.HashSet<>();

    static synchronized void startup(String event) {
        if (!STARTUP_EVENTS.add(event)) return;
        long elapsed = SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime();
        record("Process -> " + event, elapsed);
        android.os.Trace.beginSection("zc.startup." + event);
        android.os.Trace.endSection();
        if (ShitTokPoolDiagnostics.isEnabled())
            android.util.Log.i("ZeroChillStartup", event + " processMs=" + elapsed);
    }

    private static final Map<String, Integer> STARTUP_CLIPS = new LinkedHashMap<>();
    private static final java.util.Set<String> CLIP_EVENTS = new java.util.HashSet<>();

    /** Bounded, correlated cold-start phases. URLs remain on-device and never enter the report. */
    static synchronized void startupItem(String event, String url, String detail) {
        if (STARTUP_EVENTS.contains("frame") || CLIP_EVENTS.size() >= 200 || url == null) return;
        int clip = STARTUP_CLIPS.computeIfAbsent(url, ignored -> STARTUP_CLIPS.size() + 1);
        if (!CLIP_EVENTS.add(event + ":" + clip)) return;
        long elapsed = SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime();
        record("Startup clip " + clip + " " + event + " " + detail, elapsed);
        if (ShitTokPoolDiagnostics.isEnabled())
            android.util.Log.i("ZeroChillStartup", event + " clip=" + clip + " processMs=" + elapsed + " " + detail);
    }

    static void startupCost(String phase, long startedAt) {
        long elapsed = SystemClock.elapsedRealtime() - startedAt;
        record("Startup " + phase, elapsed);
        if (ShitTokPoolDiagnostics.isEnabled())
            android.util.Log.i("ZeroChillStartup", phase + " durationMs=" + elapsed);
    }

    static synchronized void record(String label, long milliseconds) {
        if (milliseconds < 0) return;
        if (milliseconds >= 700 && !label.startsWith("Process ->") && !label.startsWith("Startup clip"))
            ZeroChillDiagnostics.slow(ZeroChillDiagnostics.Event.SLOW_OPERATION, milliseconds);
        long[] totals = TIMINGS.computeIfAbsent(label, key -> new long[3]);
        totals[0]++; totals[1] += milliseconds; totals[2] = milliseconds;
    }

    private static final java.util.ArrayDeque<String> HERO_EVENTS = new java.util.ArrayDeque<>();

    static synchronized void heroEvent(int id, String phase, long elapsed, long delta, String source) {
        String line = "hero=" + id + " phase=" + phase + " elapsedMs=" + elapsed
                + " deltaMs=" + delta + " source=" + source;
        if (HERO_EVENTS.size() == 256) HERO_EVENTS.removeFirst();
        HERO_EVENTS.addLast(line);
        record("OnlyFap hero " + phase, elapsed);
        android.util.Log.i("ZeroChillHero", line);
    }

    static void started(Activity activity) {
        if (activity instanceof ZeroChillAccountActivity || activity instanceof ZeroChillPublicProfileActivity) {
            startProfileWindow(activity.getWindow());
            return;
        }
        if (!(activity instanceof NativeMainActivity || activity instanceof SearchActivity
                || activity instanceof NativeFeedBrowserActivity || activity instanceof DownloadedActivity)) return;
        if (activity instanceof NativeMainActivity && !firstDraw) {
            firstDraw = true;
            android.view.View decor = activity.getWindow().getDecorView();
            decor.getViewTreeObserver().addOnDrawListener(new android.view.ViewTreeObserver.OnDrawListener() {
                boolean recorded;
                @Override public void onDraw() {
                    if (recorded) return;
                    recorded = true;
                    record("Main screen first draw", SystemClock.elapsedRealtime() - STARTED);
                    decor.post(() -> decor.getViewTreeObserver().removeOnDrawListener(this));
                }
            });
        }
        float rate = activity.getWindowManager().getDefaultDisplay().getRefreshRate();
        long budget = (long) (1_000_000_000d / Math.max(30, rate));
        Window.OnFrameMetricsAvailableListener listener = (window, metrics, dropped) -> {
            if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1) return;
            synchronized (AppPerformance.class) {
                frames++;
                long duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION);
                if (duration > budget) slowFrames++;
                if (duration >= 700_000_000L) ZeroChillDiagnostics.slow(ZeroChillDiagnostics.Event.FRAME_STALL, duration / 1_000_000L);
            }
        };
        LISTENERS.put(activity, listener);
        activity.getWindow().addOnFrameMetricsAvailableListener(listener, frameHandler());
    }

    static void stopped(Activity activity) {
        stopProfileWindow(activity.getWindow());
        Window.OnFrameMetricsAvailableListener listener = LISTENERS.remove(activity);
        if (listener != null) activity.getWindow().removeOnFrameMetricsAvailableListener(listener);
    }

    private static Handler frameHandler() {
        if (frameHandler == null) {
            HandlerThread thread = new HandlerThread("app-frame-timings");
            thread.start();
            frameHandler = new Handler(thread.getLooper());
        }
        return frameHandler;
    }

    static void startProfileWindow(Window window) {
        if (window == null || PROFILE_WINDOWS.containsKey(window)) return;
        Display display = window.getDecorView().getDisplay();
        if (display == null) display = window.getWindowManager().getDefaultDisplay();
        ProfileWindow listener = new ProfileWindow(display);
        PROFILE_WINDOWS.put(window, listener);
        window.addOnFrameMetricsAvailableListener(listener, frameHandler());
    }

    static void stopProfileWindow(Window window) {
        ProfileWindow listener = PROFILE_WINDOWS.remove(window);
        if (listener == null) return;
        listener.closed = true;
        window.removeOnFrameMetricsAvailableListener(listener);
    }

    static void profileScrolled(Window window) {
        ProfileWindow listener = PROFILE_WINDOWS.get(window);
        if (listener != null) listener.scrollingUntil = SystemClock.elapsedRealtime() + 150;
    }

    static synchronized void profileGrid(int attached, int loaded, long elapsedNanos) {
        profileAttached = attached;
        profileLoaded = loaded;
        profilePeakAttached = Math.max(profilePeakAttached, attached);
        if (elapsedNanos > 0) {
            profileLayouts++;
            profileLayoutTotal += elapsedNanos;
            profileLayoutWorst = Math.max(profileLayoutWorst, elapsedNanos);
        }
    }

    private static final class ProfileWindow implements Window.OnFrameMetricsAvailableListener {
        final Display display;
        volatile boolean closed;
        volatile long scrollingUntil;
        long refreshSampleAt;
        float refreshRate, modeRate;

        ProfileWindow(Display display) { this.display = display; }

        @Override public void onFrameMetricsAvailable(Window window, FrameMetrics metrics, int dropped) {
            if (closed || metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1) return;
            long duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION);
            if (duration <= 0) return;
            long now = SystemClock.elapsedRealtime();
            if (refreshRate <= 0 || now - refreshSampleAt >= 500) {
                refreshSampleAt = now;
                refreshRate = display.getRefreshRate();
                modeRate = display.getMode().getRefreshRate();
            }
            long deadline = Build.VERSION.SDK_INT >= 31 ? metrics.getMetric(FrameMetrics.DEADLINE) : 0;
            long budget = deadline > 0 ? deadline : (long) (1_000_000_000d / Math.max(1, refreshRate));
            synchronized (AppPerformance.class) {
                if (closed) return;
                PROFILE_FRAMES.add(duration, budget, refreshRate, modeRate, dropped);
                if (now <= scrollingUntil) PROFILE_SCROLL_FRAMES.add(duration, budget, refreshRate, modeRate, dropped);
            }
        }
    }

    static final class ProfileFrames {
        private final long[] durations = new long[2048];
        private final long[] budgets = new long[durations.length];
        private final int[] droppedReports = new int[durations.length];
        private final float[] refreshRates = new float[durations.length];
        private int count, next;
        private float latestRate, modeRate;

        void add(long duration, long budget, float rate, float mode, int dropped) {
            durations[next] = duration;
            budgets[next] = budget;
            droppedReports[next] = dropped;
            refreshRates[next] = rate;
            next = (next + 1) % durations.length;
            count = Math.min(count + 1, durations.length);
            latestRate = rate;
            modeRate = mode;
        }

        String summary() {
            if (count == 0) return "No profile frames recorded yet.";
            int missed = 0, dropped = 0;
            float minRate = Float.POSITIVE_INFINITY, maxRate = 0;
            for (int i = 0; i < count; i++) {
                if (durations[i] > budgets[i]) missed++;
                dropped += droppedReports[i];
                minRate = Math.min(minRate, refreshRates[i]);
                maxRate = Math.max(maxRate, refreshRates[i]);
            }
            long[] sorted = Arrays.copyOf(durations, count);
            Arrays.sort(sorted);
            return String.format(Locale.ROOT,
                    "App-reported refresh %.1f Hz (sampled %.1f–%.1f Hz), display mode %.1f Hz\n"
                    + "Frame duration p50 %.2f ms, p95 %.2f ms, p99 %.2f ms, worst %.2f ms\n"
                    + "Over each frame's deadline %d / %d, last deadline %.2f ms, dropped metric reports %d",
                    latestRate, minRate, maxRate, modeRate, percentile(sorted, 50), percentile(sorted, 95),
                    percentile(sorted, 99), ms(sorted[count - 1]), missed, count,
                    ms(budgets[(next + budgets.length - 1) % budgets.length]), dropped);
        }

        private static double percentile(long[] sorted, int percentile) {
            return ms(sorted[(sorted.length * percentile + 99) / 100 - 1]);
        }
    }

    private static double ms(long nanos) { return nanos / 1_000_000d; }

    static synchronized String summary() {
        StringBuilder text = new StringBuilder("This app session\n\n");
        for (Map.Entry<String, long[]> entry : TIMINGS.entrySet()) {
            long[] totals = entry.getValue();
            text.append(entry.getKey()).append(": ").append(totals[2]).append(" ms last, ")
                    .append(totals[1] / Math.max(1, totals[0])).append(" ms average");
            if (entry.getKey().startsWith("Shows shelf ") || entry.getKey().startsWith("OnlyFap portrait "))
                text.append(" (").append(totals[0]).append(" events)");
            text.append('\n');
        }
        text.append("\nFrames over the display's timing budget: ").append(slowFrames).append(" / ").append(frames);
        text.append("\n\nProfile and collection performance (latest 2,048 frames)\n")
                .append(PROFILE_FRAMES.summary());
        if (PROFILE_SCROLL_FRAMES.count > 0) {
            text.append("\n\nProfile scrolling frames\n").append(PROFILE_SCROLL_FRAMES.summary());
        }
        if (profileLoaded > 0) {
            text.append(String.format(Locale.ROOT,
                    "\nLast grid: %d attached tiles / %d loaded items, peak attached %d"
                    + "\nGrid binding and layout: %.2f ms average, %.2f ms worst (%d updates)",
                    profileAttached, profileLoaded, profilePeakAttached,
                    ms(profileLayoutTotal) / Math.max(1, profileLayouts), ms(profileLayoutWorst), profileLayouts));
        }
        if (!HERO_EVENTS.isEmpty()) {
            text.append("\n\nOnlyFap hero pipeline (recent events)\n");
            for (String line : HERO_EVENTS) text.append(line).append('\n');
        }
        text.append("\n\nTimings reset when the app process restarts. Automatic crash reports may include sanitized timings.");
        return text.toString();
    }
}
