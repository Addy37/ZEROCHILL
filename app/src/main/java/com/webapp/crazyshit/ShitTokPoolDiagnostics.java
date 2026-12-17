package com.webapp.crazyshit;

import android.os.SystemClock;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded opt-in event ring. No production per-frame logging. */
final class ShitTokPoolDiagnostics {
    private static volatile boolean enabled = BuildConfig.DEBUG || BuildConfig.SHITTOK_POOL_DIAGNOSTICS;
    static boolean isEnabled() { return enabled; }
    private static final ArrayDeque<String> events = new ArrayDeque<>();
    private static long lastInventoryLog;
    private static String snapshot = "No ShitTok session captured yet.";
    private static final LinkedHashMap<String, LinkedHashMap<String, Integer>> admissionBySource = new LinkedHashMap<>();
    private static final LinkedHashMap<String, String> finalAdmissionOutcomes = new LinkedHashMap<String, String>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > 4096;
        }
    };
    private static final java.util.concurrent.atomic.AtomicLong fetched = new java.util.concurrent.atomic.AtomicLong();
    private static long modeGeneration, switchedAt;
    private static String selection = "all:all";
    private static final Map<String, Long> modeCounters = new LinkedHashMap<>();
    private static final Map<String, Map<String, Integer>> modeOutcomes = new LinkedHashMap<>();
    private static final java.util.Set<String> modeFinal = new java.util.HashSet<>();
    private static final Map<String, long[]> latency = new LinkedHashMap<>();

    static void timing(String phase, long milliseconds) {
        if (!enabled || milliseconds < 0) return;
        synchronized (ShitTokPoolDiagnostics.class) {
            if (latency.size() >= 40 && !latency.containsKey(phase)) return;
            long[] values = latency.computeIfAbsent(phase, ignored -> new long[3]);
            values[0]++;
            values[1] += milliseconds;
            values[2] = Math.max(values[2], milliseconds);
        }
    }

    private static String latencySummary() {
        StringBuilder report = new StringBuilder();
        latency.forEach((phase, values) -> report.append(phase)
                .append(" count=").append(values[0])
                .append(" avgMs=").append(values[1] / values[0])
                .append(" maxMs=").append(values[2]).append('\n'));
        return report.toString();
    }

    static synchronized long beginMode(ShitTokSourceMode sources, ContentPreference gender) {
        selection = sources.key(gender); modeGeneration++; switchedAt = SystemClock.elapsedRealtime();
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SHITTOK, ZeroChillDiagnostics.Event.MODE_CHANGED, 1);
        modeCounters.clear(); modeOutcomes.clear(); modeFinal.clear();
        return modeGeneration;
    }
    static synchronized long modeToken() { return modeGeneration; }
    static synchronized String failureMode() { return selection; }
    static synchronized void modeEvent(long token, String name, long count) {
        if (!enabled || token != modeGeneration || modeCounters.size() >= 24 && !modeCounters.containsKey(name)) return;
        modeCounters.put(name, modeCounters.getOrDefault(name, 0L) + count);
    }
    static synchronized String modeSummary() {
        return "currentMode=" + selection + " preferenceGeneration=" + modeGeneration
                + " switchAgeMs=" + Math.max(0, SystemClock.elapsedRealtime() - switchedAt)
                + " currentOutcomes=" + modeOutcomes + " currentWork=" + modeCounters;
    }
    static java.util.List<NativeContentItem> fetched(int provider, java.util.List<NativeContentItem> items) {
        fetched.addAndGet(items.size());
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SHITTOK, ZeroChillDiagnostics.Event.FEED_RESULTS, SmartCacheDiagnostics.Provider.UNKNOWN, items.size());
        record("listing", "source=" + provider + " raw=" + items.size());
        return items;
    }
    static long rawFetched() { return fetched.get(); }
    static synchronized void resetAdmissionOutcomes() {
        admissionBySource.clear();
        finalAdmissionOutcomes.clear();
    }
    static synchronized void admissionOutcome(NativeContentItem item, String outcome) {
        admissionOutcome(item, outcome, modeGeneration);
    }
    static synchronized void admissionOutcome(NativeContentItem item, String outcome, long token) {
        if (!enabled || item == null || item.url == null || item.url.isEmpty() || outcome == null || outcome.isEmpty()) return;
        String source = ShitTokAspectPriority.sourceKey(item);
        if (token == modeGeneration && modeFinal.add(item.url)) {
            if (modeFinal.size() > 4096) modeFinal.clear();
            Map<String, Integer> counts = modeOutcomes.computeIfAbsent(source, ignored -> new LinkedHashMap<>());
            counts.put(outcome, counts.getOrDefault(outcome, 0) + 1);
        }
        if (finalAdmissionOutcomes.containsKey(item.url)) return;
        finalAdmissionOutcomes.put(item.url, source + "|" + outcome);
        LinkedHashMap<String, Integer> counts = admissionBySource.computeIfAbsent(source, ignored -> new LinkedHashMap<>());
        counts.put(outcome, counts.getOrDefault(outcome, 0) + 1);
    }
    static synchronized String admissionSummary() {
        if (admissionBySource.isEmpty()) return "Admission outcomes: none yet";
        StringBuilder text = new StringBuilder("Admission outcomes by source: ");
        boolean firstSource = true;
        for (Map.Entry<String, LinkedHashMap<String, Integer>> source : admissionBySource.entrySet()) {
            if (!firstSource) text.append("; ");
            firstSource = false;
            text.append(source.getKey()).append("{");
            boolean firstOutcome = true;
            for (Map.Entry<String, Integer> outcome : source.getValue().entrySet()) {
                if (!firstOutcome) text.append(",");
                firstOutcome = false;
                text.append(outcome.getKey()).append("=").append(outcome.getValue());
            }
            text.append("}");
        }
        return text.toString();
    }
    static synchronized void snapshot(String value) { snapshot = redact(value); }
    static synchronized String sessionReport() {
        return "ZEROCHILL " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")"
                + "\nSource: " + BuildConfig.SOURCE_REVISION
                + "\nAndroid " + android.os.Build.VERSION.RELEASE + " / " + android.os.Build.MODEL
                + "\nCaptured: " + java.time.Instant.now()
                + "\n\nShitTok last session\n" + snapshot + "\n" + modeSummary()
                + "\n" + admissionSummary() + "\n\nShitTok session timings\n" + latencySummary();
    }
    static String userReport() {
        String session = sessionReport() + "\nRecent events\n" + redact(report());
        // AppPerformance can record a diagnostic while holding its own monitor. Never
        // acquire that monitor while holding the playback diagnostics monitor.
        return session + "\n\nGallery diagnostics (recent failures and navigation)\n"
                + GalleryDiagnostics.report() + "\n\nPlayback failure history (current process)\n"
                + PlaybackFailureHistory.report() + "\n\n" + AppPerformance.summary();
    }
    static String redact(String value) {
        return value.replaceAll("https?://\\S+", "[content]");
    }
    static void setEnabled(boolean value) { enabled = value; }
    static void record(String event, String detail) {
        if (enabled) recordAt(SystemClock.elapsedRealtime(), event, detail);
    }

    static synchronized void recordAt(long now, String event, String detail) {
        if (!enabled) return;
        if (events.size() >= 160) events.removeFirst();
        events.addLast(now + " " + event + " " + detail);
        // Short stress runs can collect counters without automating a private report screen.
        // This tag contains aggregate counters/provider IDs only, never content URLs.
        if (event.equals("runway") && now - lastInventoryLog >= 1000L) {
            lastInventoryLog = now;
            android.util.Log.i("ShitTokInventory", detail);
        }
    }
    static synchronized String report() { return String.join("\n", events); }
    private ShitTokPoolDiagnostics() { }
}
