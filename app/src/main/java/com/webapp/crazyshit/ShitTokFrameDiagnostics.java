package com.webapp.crazyshit;

import android.app.Activity;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.FrameMetrics;
import android.view.Window;

/** Opt-in window metrics. Video output buffers and lost listener reports are not UI frames. */
final class ShitTokFrameDiagnostics {
    private HandlerThread thread;
    private Window window;
    private Window.OnFrameMetricsAvailableListener listener;
    private final Stats stats = new Stats();
    private long budgetNs;

    void start(Activity activity) {
        if (thread != null || !ShitTokPoolDiagnostics.isEnabled()) return;
        float refresh = activity.getWindowManager().getDefaultDisplay().getRefreshRate();
        budgetNs = (long)(1_000_000_000d / Math.max(30f, refresh));
        thread = new HandlerThread("ShitTokFrames"); thread.start();
        window = activity.getWindow();
        listener = new Window.OnFrameMetricsAvailableListener() {
            @Override public void onFrameMetricsAvailable(Window w, FrameMetrics metrics, int lost) {
                long deadline = android.os.Build.VERSION.SDK_INT >= 31 ? metrics.getMetric(FrameMetrics.DEADLINE) : 0L;
                synchronized (stats) {
                    if (this != listener) return;
                    stats.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION), deadline, budgetNs, lost);
                }
            }
        };
        window.addOnFrameMetricsAvailableListener(listener, new Handler(thread.getLooper()));
    }
    void stop() {
        if (window != null) window.removeOnFrameMetricsAvailableListener(listener);
        synchronized (stats) {
            listener = null;
            stats.streak = 0;
        }
        window = null;
        if (thread != null) thread.quitSafely();
        thread = null;
    }
    // Debug fixture excludes startup and cache seeding before the first gesture.
    void resetWindow() {
        synchronized (stats) { stats.reset(); }
    }
    String summary() {
        synchronized (stats) { return stats.summary() + " budgetMs=" + (budgetNs/1_000_000d); }
    }

    /** Fixed storage even on a two-hour run. Upper bounds use 0.1 ms bins to 100 ms, then 1 ms. */
    static final class Stats {
        private static final int LIMIT = 2900; // 1000 fine bins + 1900 whole ms bins
        private int[] bins;
        private int frames, late, fallback, dropped, invalid, streak, longest;
        private long worst;

        private void reset() {
            frames = late = fallback = dropped = invalid = streak = longest = 0;
            worst = 0;
            bins = null;
        }

        void add(long duration, long deadline, long fallbackNs, int lost) {
            dropped += lost;
            if (lost > 0) streak = 0;
            if (duration < 0) { invalid++; streak = 0; return; }
            if (bins == null) bins = new int[LIMIT + 2];
            long bucket = duration > 100_000_000L ? 901 + (duration - 1) / 1_000_000
                    : duration == 0 ? 0 : 1 + (duration - 1) / 100_000;
            bins[(int) Math.min(LIMIT + 1, bucket)]++;
            frames++;
            worst = Math.max(worst, duration);
            if (deadline <= 0) { fallback++; deadline = fallbackNs; }
            if (duration > deadline) {
                late++;
                longest = Math.max(longest, ++streak);
            } else streak = 0;
        }
        private String percentile(int p) {
            if (frames == 0) return "NA";
            long rank = (p * (long) frames + 99) / 100;
            for (int i = 0; i <= LIMIT; i++) {
                rank -= bins[i];
                if (rank <= 0) return i <= 1000 ? Double.toString(i / 10d) : Integer.toString(i - 900);
            }
            return ">2000";
        }
        String summary() {
            return "frames=" + frames + " overBudget=" + late + " worstMs=" + (worst/1_000_000d)
                    + " droppedMetricReports=" + dropped + " fallbackBudgets=" + fallback
                    + " invalid=" + invalid + " longestLateRun=" + longest
                    + " p50Ms=" + percentile(50) + " p95Ms=" + percentile(95) + " p99Ms=" + percentile(99);
        }
    }
}
