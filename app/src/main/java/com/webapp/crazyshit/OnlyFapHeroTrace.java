package com.webapp.crazyshit;

import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicInteger;

/** Correlates the source/qualification/display pipeline without logging media URLs. */
final class OnlyFapHeroTrace {
    private static final AtomicInteger NEXT = new AtomicInteger();
    final int id = NEXT.incrementAndGet();
    private final long start = SystemClock.elapsedRealtime();
    private long last = start;

    synchronized void mark(String phase) { mark(phase, "-"); }

    /** Fixed diagnostic categories only; never include exception messages or URLs. */
    static String qualificationFailure(Throwable error) {
        if (error == null) return "unknown";
        Throwable cause = error;
        for (int depth = 0; cause != null && depth < 8; depth++, cause = cause.getCause()) {
            if (cause instanceof OnlyFapHeroCrop.RejectedDimensions) return "dimensions";
            if (cause instanceof java.util.concurrent.CancellationException
                    || cause instanceof InterruptedException) return "cancelled";
            if (cause instanceof com.bumptech.glide.load.engine.GlideException) {
                String result = "decode_or_load";
                for (Throwable root : ((com.bumptech.glide.load.engine.GlideException) cause).getRootCauses()) {
                    if (root instanceof OnlyFapHeroCrop.RejectedDimensions) return "dimensions";
                    if (root instanceof com.bumptech.glide.load.HttpException) result = "http";
                    else if (root instanceof java.io.IOException && !"http".equals(result)) result = "io";
                }
                return result;
            }
            if (cause instanceof com.bumptech.glide.load.HttpException) return "http";
            if (cause instanceof java.io.IOException) return "io";
        }
        return "other";
    }
    synchronized void mark(String phase, String source) {
        long now = SystemClock.elapsedRealtime();
        AppPerformance.heroEvent(id, phase, now - start, now - last, source);
        last = now;
    }
}
