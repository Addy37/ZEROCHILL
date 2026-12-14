package com.webapp.crazyshit;

import android.os.SystemClock;
import org.json.JSONObject;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Process-local estimates of the current preparation pass, never persisted or uploaded. */
final class SmartCacheFeedback {
    private static final long MIN_SAMPLE_MS = 8000, STALE_MS = 30000, NETWORK_WINDOW_MS = 45000;
    private static final Map<String, Sample> LIVE = new HashMap<>();
    private SmartCacheFeedback() {}

    static final class Sample {
        int count = -1, offset, startOffset, errors, successes;
        long start, lastProgress, lastError = -1, limitedUntil;
        double rate;
        String reported = "";
        SmartCacheDiagnostics.Failure failure;

        void resetEstimate() { count = -1; rate = 0; }

        void observe(boolean known, int total, int processed, long now) {
            if (!known || total <= 0 || processed < 0 || processed > total) {
                resetEstimate(); return;
            }
            if (count != total || processed < offset || now - lastProgress > STALE_MS) {
                count = total; startOffset = offset = processed; start = lastProgress = now; rate = 0;
                return;
            }
            if (processed == offset) return;
            long elapsed = now - start;
            offset = processed;
            lastProgress = now;
            if (elapsed >= MIN_SAMPLE_MS && processed - startOffset >= 3) {
                double measured = (processed - startOffset) * 1000.0 / elapsed;
                rate = rate == 0 ? measured : rate * .65 + measured * .35;
                start = now; startOffset = processed;
            }
        }

        long seconds(long now) {
            if (count <= 0 || offset >= count || rate <= 0 || now - lastProgress > STALE_MS) return -1;
            return Math.max(1, (long) Math.ceil((count - offset) / rate));
        }

        void failed(boolean limited, long now) {
            if (limited) { limitedUntil = now + 30000; return; }
            if (lastError < 0 || now - lastError > NETWORK_WINDOW_MS) errors = 0;
            lastError = now;
            errors++;
            successes = 0;
        }

        void succeeded() {
            if (++successes >= 3) { errors = 0; successes = 0; }
        }

        String connection(long now) {
            if (limitedUntil > now) return "Source rate limited";
            if (errors >= 2 && lastError >= 0 && now - lastError <= NETWORK_WINDOW_MS)
                return "Slow or unstable source connection";
            return "";
        }
    }

    static synchronized void begin(String token) { LIVE.put(token, new Sample()); }
    static synchronized void end(String token) { LIVE.remove(token); }
    static synchronized void resetEstimate(String token) {
        Sample sample = LIVE.get(token);
        if (sample != null) sample.resetEstimate();
    }
    static synchronized void resetAllEstimates() { for (Sample s : LIVE.values()) s.resetEstimate(); }
    static synchronized void progress(String token, boolean known, int count, int offset) {
        Sample sample = LIVE.get(token);
        if (sample != null) sample.observe(known, count, offset, SystemClock.elapsedRealtime());
    }
    static void diagnose(String token, SmartCacheDiagnostics.Provider provider,
                         SmartCacheDiagnostics.Stage stage, Throwable error) {
        SmartCacheDiagnostics.Failure next = SmartCacheDiagnostics.classify(provider, stage, error);
        synchronized (SmartCacheFeedback.class) {
            Sample sample = LIVE.get(token);
            if (sample != null) sample.failure = SmartCacheDiagnostics.prefer(sample.failure, next);
        }
    }

    static synchronized SmartCacheDiagnostics.Failure diagnostic(String token) {
        Sample sample = LIVE.get(token);
        return sample == null ? null : sample.failure;
    }

    static synchronized void success(String token) {
        Sample sample = LIVE.get(token);
        if (sample != null) sample.succeeded();
    }
    static synchronized void failure(String token, Throwable error) {
        Sample sample = LIVE.get(token);
        if (sample == null) return;
        boolean limited = PreparedGalleryThumbnails.isRateLimited(error);
        if (limited || networkFailure(error, 0)) sample.failed(limited, SystemClock.elapsedRealtime());
    }

    static boolean networkFailure(Throwable error, int depth) {
        if (error == null || depth >= 12) return false;
        if (error instanceof SocketTimeoutException || error instanceof ConnectException || error instanceof UnknownHostException)
            return true;
        if (error instanceof com.bumptech.glide.load.engine.GlideException)
            for (Throwable root : ((com.bumptech.glide.load.engine.GlideException) error).getRootCauses())
                if (root != error && networkFailure(root, depth + 1)) return true;
        return error.getCause() != error && networkFailure(error.getCause(), depth + 1);
    }

    private static boolean running(JSONObject task, boolean paused) {
        return !paused && task != null && SmartCacheNotificationState.running(task.optString("status"));
    }

    private static long estimate(JSONObject task, Sample sample, long now) {
        if (sample == null || !"Preparing thumbnails".equals(task.optString("status"))
                || !task.optBoolean("paginationFinished") || task.optBoolean("refreshPending")
                || !sample.connection(now).isEmpty()) return -1;
        return sample.seconds(now);
    }

    static String duration(long seconds) {
        if (seconds < 60) return "Less than a minute";
        if (seconds < 3600) return "About " + ((seconds + 59) / 60) + " min";
        if (seconds < 24 * 3600) return "About " + ((seconds + 3599) / 3600) + " hr";
        return "Over a day";
    }

    static synchronized String label(JSONObject task, boolean paused) {
        if (!running(task, paused)) return "";
        long now = SystemClock.elapsedRealtime();
        Sample sample = LIVE.get(task.optString("token"));
        if (sample == null) return "";
        String connection = sample.connection(now);
        if (!connection.isEmpty()) return connection;
        long seconds = estimate(task, sample, now);
        return seconds < 0 ? ("Preparing thumbnails".equals(task.optString("status"))
                ? "Calculating time left" : "") : duration(seconds) + " left this pass";
    }

    static synchronized boolean changed(JSONObject task, boolean paused) {
        Sample sample = LIVE.get(task.optString("token"));
        if (sample == null) return false;
        String next = label(task, paused);
        if (next.equals(sample.reported)) return false;
        sample.reported = next;
        return true;
    }

    static synchronized String summary(List<JSONObject> tasks, boolean paused) {
        if (paused) return "";
        long now = SystemClock.elapsedRealtime(), longest = 0;
        int active = 0;
        boolean allKnown = true, slow = false, limited = false;
        for (JSONObject task : tasks) {
            if (!GalleryIndexWorker.active(task)) continue;
            active++;
            Sample s = LIVE.get(task.optString("token"));
            if (!running(task, false) || s == null) { allKnown = false; continue; }
            String connection = s.connection(now);
            limited |= "Source rate limited".equals(connection);
            slow |= "Slow or unstable source connection".equals(connection);
            long seconds = estimate(task,s,now);
            if (seconds < 0) allKnown = false;
            else longest = Math.max(longest,seconds);
        }
        if (limited && slow) return "Source delays and connection issues";
        if (limited) return "Source rate limited";
        if (slow) return "Slow or unstable source connection";
        return active > 0 && allKnown && longest > 0 ? duration(longest) + " left this pass" : "";
    }
}
