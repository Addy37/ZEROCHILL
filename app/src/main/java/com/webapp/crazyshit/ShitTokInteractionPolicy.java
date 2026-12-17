package com.webapp.crazyshit;

/** Interaction-only values. Independent of playback, inventory and preload policies. */
final class ShitTokInteractionPolicy {
    static final long PREVIEW_INTERVAL_MS = 100L;
    static final long PREVIEW_TIMEOUT_MS = 1_500L;
    static final int PREVIEW_CACHE_SIZE = 4;
    static final int PREVIEW_WIDTH_PX = 180, PREVIEW_HEIGHT_PX = 320;

    private ShitTokInteractionPolicy() {}

    static boolean persistentProgress(long durationMs) { return durationMs > 0L; }

    static long targetTime(long durationMs, int progress, int max) {
        if (durationMs <= 0L || max <= 0) return 0L;
        long bounded = Math.max(0, Math.min(max, progress));
        return (durationMs / max) * bounded + ((durationMs % max) * bounded) / max;
    }

    // Accumulate fractional travel, clamping each step so reversing at either end responds immediately.
    static double scrubFraction(double fraction, float dx, int width, boolean rtl) {
        if (width <= 0) return fraction;
        double delta = (double) dx / width;
        return Math.max(0d, Math.min(1d, fraction + (rtl ? -delta : delta)));
    }
}
