package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.JSONObject;

/** Observes the existing Smart Cache queue while its host can show the dock. */
final class CacheDock {
    private static final long COALESCE_MS = 120;
    private static final Set<String> PRESENTED = new HashSet<>();

    private final Activity host;
    private final Context app;
    private final LiveDock dock;
    private final List<SharedPreferences> sources;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Runnable read = this::read;
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (prefs, key) -> refresh();
    private final SharedPreferences.OnSharedPreferenceChangeListener accountChanges = (prefs, key) -> {
        if (key == null || "account_owner".equals(key)) refresh();
    };
    private final SharedPreferences account;
    private boolean resumed, closed, reading, dirty, changing;
    private boolean indicator;
    private long epoch;
    private Manual shown;

    CacheDock(Activity host, LiveDock dock) {
        this.host = host;
        this.app = host.getApplicationContext();
        this.dock = dock;
        sources = java.util.Arrays.asList(GalleryIndexWorker.preferences(app), SmartCacheBatch.prefs(app),
                SmartCachePolicy.prefs(app));
        account = app.getSharedPreferences("creator_favorites", Context.MODE_PRIVATE);
    }

    void resume() {
        if (resumed || closed) return;
        resumed = true;
        for (SharedPreferences source : sources) source.registerOnSharedPreferenceChangeListener(changes);
        account.registerOnSharedPreferenceChangeListener(accountChanges);
        dirty = true;
        read();
    }

    void pause() {
        if (!resumed) return;
        resumed = false;
        epoch++;
        for (SharedPreferences source : sources) source.unregisterOnSharedPreferenceChangeListener(changes);
        account.unregisterOnSharedPreferenceChangeListener(accountChanges);
        main.removeCallbacks(read);
        shown = null;
        indicator = false;
        dock.cache(null, false, false);
    }

    void close() {
        pause();
        closed = true;
        io.shutdown();
    }

    private void refresh() {
        if (!resumed || closed) return;
        if (!dirty && !reading) main.postDelayed(read, COALESCE_MS);
        dirty = true;
    }

    private void read() {
        if (!resumed || closed || reading) return;
        reading = true;
        dirty = false;
        long request = epoch;
        io.execute(() -> {
            Observation observed = null;
            try {
                observed = observe();
            } catch (RuntimeException unavailable) {
                // Keep the last state when a queue snapshot is temporarily unavailable.
            } finally {
                Observation result = observed;
                main.post(() -> {
                    reading = false;
                    if (!resumed || closed) return;
                    if (request == epoch && result != null) render(result);
                    if (dirty) main.postDelayed(read, COALESCE_MS);
                });
            }
        });
    }

    private Observation observe() {
        boolean paused = GalleryIndexWorker.paused(app);
        SmartCacheBatch.Snapshot batch = SmartCacheBatch.snapshot(app);
        List<JSONObject> tasks = GalleryIndexWorker.records(app);
        Manual manual = manual(batch, tasks, paused);
        if (manual != null || paused) return new Observation(manual, manual != null);
        for (JSONObject task : tasks) {
            String automation = task.optString("automation");
            if (!automation.isEmpty() && GalleryIndexWorker.running(task)
                    && SmartCacheAutomation.allowed(app, automation, task.optString("automationOwner"))) {
                return new Observation(null, true);
            }
        }
        return new Observation(null, false);
    }

    static Manual manual(SmartCacheBatch.Snapshot batch, List<JSONObject> tasks, boolean paused) {
        if (batch != null && !batch.stopped && batch.pending + batch.running > 0) {
            int done = SmartCachePresentation.processed(batch.total, batch.pending, batch.running);
            return new Manual(batch.id, "", "Smart Cache · " + (paused ? "Paused" : "Scanning galleries"),
                    SmartCachePresentation.percent(done, batch.total), paused, false);
        }
        // Records are ordered by creation. Keep the newest individual request on the dock.
        for (int i = tasks.size() - 1; i >= 0; i--) {
            JSONObject task = tasks.get(i);
            if (!GalleryIndexWorker.active(task) || !task.optString("automation").isEmpty()
                    || !task.optString("batchId").isEmpty()) continue;
            String status = task.optString("status");
            String detail = task.optString("detail");
            int ready = task.optInt("ready"), total = task.optInt("total");
            String label = SmartCachePresentation.label(status, detail, paused,
                    task.optBoolean("refreshPending"), ready, total);
            float progress = SmartCachePresentation.visibleFraction(status, status, ready, total, paused);
            return new Manual(task.optString("token"), task.optString("key"), "Smart Cache · " + label,
                    progress < 0 ? -1 : Math.round(100 * progress), paused, "Cancelling".equals(status));
        }
        return null;
    }

    private void render(Observation observation) {
        Manual manual = observation.manual;
        if (Objects.equals(shown, manual) && indicator == observation.indicator) return;
        shown = manual;
        indicator = observation.indicator;
        if (manual == null) {
            dock.cache(null, indicator, false);
            return;
        }
        boolean controlling = !manual.stopping;
        dock.cache(new DockItem(manual.label, manual.percent,
                        controlling ? (manual.paused ? "Resume" : "Pause") : null,
                        controlling ? () -> change(manual, false) : null,
                        controlling ? "Stop" : null, controlling ? () -> stop(manual) : null,
                        null, () -> openDashboard("")),
                indicator, controlling && !manual.paused && firstPresentation(manual.token));
    }

    static boolean firstPresentation(String token) {
        return !token.isEmpty() && PRESENTED.add(token);
    }

    private void stop(Manual manual) {
        if (!canControl(manual)) return;
        if (manual.key.isEmpty()) openDashboard(manual.token);
        else change(manual, true);
    }

    private boolean canControl(Manual manual) {
        return resumed && !closed && !changing && shown != null && !shown.stopping
                && manual.token.equals(shown.token) && manual.paused == shown.paused;
    }

    private void change(Manual manual, boolean stop) {
        if (!canControl(manual)) return;
        changing = true;
        io.execute(() -> {
            try {
                if (manual.key.isEmpty()) {
                    SmartCacheBatch.Snapshot batch = SmartCacheBatch.snapshot(app);
                    if (batch == null || !manual.token.equals(batch.id) || batch.stopped
                            || batch.pending + batch.running == 0) return;
                } else {
                    JSONObject task = GalleryIndexWorker.record(app, manual.key);
                    if (!GalleryIndexWorker.active(task) || !manual.token.equals(task.optString("token"))
                            || "Cancelling".equals(task.optString("status"))) return;
                    if (stop) {
                        GalleryIndexWorker.cancel(app, task);
                        return;
                    }
                }
                if (GalleryIndexWorker.paused(app) == manual.paused)
                    GalleryIndexWorker.setPaused(app, !manual.paused);
            } finally {
                main.post(() -> {
                    changing = false;
                    refresh();
                });
            }
        });
    }

    private void openDashboard(String stopBatch) {
        if (!resumed || closed) return;
        Intent intent = new Intent(host, SmartCacheActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (!stopBatch.isEmpty()) intent.putExtra(GalleryIndexNotifications.EXTRA_STOP_BATCH, stopBatch);
        host.startActivity(intent);
    }

    record Manual(String token, String key, String label, int percent, boolean paused, boolean stopping) {}
    private record Observation(Manual manual, boolean indicator) {}
}
