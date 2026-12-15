package com.webapp.crazyshit;

import android.app.Activity;
import android.app.DownloadManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/** Lifecycle-bound transfer observation. The existing Compose dock owns the visual presentation. */
final class DownloadProgressStrip {
    private static final long POLL_MS = 500;
    private static final long TERMINAL_MS = 1800;
    private final Activity host;
    private final ZeroChillBottomNavigationView nav;
    private final BooleanSupplier chromeAllowed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private LiveDock dock;
    private DockItem snapshot;
    void attach(LiveDock dock) { this.dock = dock; }
    private String label;
    private boolean cancellable;
    private final View.OnLayoutChangeListener layout = (v,l,t,r,b,ol,ot,or,ob) -> syncChrome();
    private final Runnable tick = this::poll;
    private final Runnable signal = () -> main.post(this::kick);
    private final Runnable dismiss = this::dismissTerminal;
    private boolean resumed;
    private boolean closed;
    private boolean initialScan = true;
    private boolean busy;
    private boolean showing;
    private boolean success;
    private long epoch;
    private long visibleId;
    private long visibleToken;
    private long cancelToken = -1;
    private int progress;
    private long terminalUntil;

    DownloadProgressStrip(Activity host, ZeroChillBottomNavigationView nav, BooleanSupplier chromeAllowed) {
        this.host = host;
        this.nav = nav;
        this.chromeAllowed = chromeAllowed;
        nav.addOnLayoutChangeListener(layout);
    }

    boolean canPresent() {
        return !closed && resumed && nav.getVisibility() == View.VISIBLE
                && nav.getAlpha() > .01f && nav.getWidth() > 0 && chromeAllowed.getAsBoolean();
    }

    boolean isPresenting() { return showing && canPresent() && dock.showingTransfer(); }

    void resume() {
        if (closed || resumed) return;
        resumed = true;
        epoch++;
        DownloadIndicatorState.listen(signal);
        if (initialScan && DownloadIndicatorState.snapshot().isEmpty()) main.postDelayed(tick, 1000);
        else kick();
    }

    void pause() {
        if (!resumed) return;
        resumed = false;
        epoch++;
        DownloadIndicatorState.unlisten(signal);
        main.removeCallbacks(tick);
        main.removeCallbacks(dismiss);
        showing = false;
        terminalUntil = 0;
        snapshot = null;
        dock.download(null, 0, false);
    }

    void close() {
        pause();
        closed = true;
        main.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        nav.removeOnLayoutChangeListener(layout);
    }

    private void kick() {
        if (!resumed || closed) return;
        main.removeCallbacks(tick);
        if (!busy) poll();
    }

    private void poll() {
        if (!resumed || closed || busy) return;
        final boolean restore = initialScan;
        if (!restore && DownloadIndicatorState.snapshot().isEmpty()) return;
        busy = true;
        final long request = epoch;
        worker.execute(() -> {
            List<Observation> observed = new ArrayList<>();
            boolean scanned = false;
            if (restore) {
                try {
                    for (VideoDownloadStore.Entry entry : VideoDownloadStore.entries(host.getApplicationContext())) {
                        if (DownloadIndicatorState.active(entry.id, entry.status)
                                && (entry.id >= 0 || AcceleratedDownloadService.isActive(entry.id)))
                            DownloadIndicatorState.restore(entry.id);
                    }
                    scanned = true;
                } catch (RuntimeException ignored) { }
            }
            for (Map.Entry<Long, Long> item : DownloadIndicatorState.snapshot().entrySet()) {
                try {
                    VideoDownloadStore.Entry entry = VideoDownloadStore.indicatorEntry(
                            host.getApplicationContext(), item.getKey());
                    observed.add(new Observation(item.getKey(), item.getValue(), entry));
                } catch (RuntimeException unavailable) {
                    // A transient query failure is not completion or cancellation.
                }
            }
            final boolean restored = scanned;
            main.post(() -> {
                busy = false;
                if (closed || !resumed) return;
                if (request != epoch) { kick(); return; }
                if (restored || restore) initialScan = false;
                render(observed);
                if (!DownloadIndicatorState.snapshot().isEmpty()) main.postDelayed(tick, POLL_MS);
            });
        });
    }

    private void render(List<Observation> observed) {
        Observation active = null;
        Observation terminal = null;
        int count = 0;
        for (Observation item : observed) {
            if (!DownloadIndicatorState.current(item.id, item.token)) continue;
            if (item.entry != null && DownloadIndicatorState.active(item.id, item.entry.status)) {
                active = item;
                count++;
            } else if (DownloadIndicatorState.finish(item.id, item.token)) {
                terminal = item;
            }
        }
        if (active != null) {
            VideoDownloadStore.Entry entry = active.entry;
            visibleId = active.id;
            visibleToken = active.token;
            if (cancelToken != visibleToken) cancelToken = -1;
            terminalUntil = 0;
            main.removeCallbacks(dismiss);
            setContent(DownloadIndicatorState.label(entry.id, entry.status, entry.downloadedBytes,
                    entry.totalBytes, count), DownloadIndicatorState.percent(entry.status,
                    entry.downloadedBytes, entry.totalBytes), false, true);
        } else if (terminal != null && DownloadIndicatorState.snapshot().isEmpty()) {
            visibleToken = 0;
            cancelToken = -1;
            int status = terminal.entry == null ? 0 : terminal.entry.status;
            if (terminal.id >= 0 && status == DownloadManager.STATUS_FAILED)
                ZeroChillDiagnostics.download(terminal.entry.reason);
            boolean completed = status == DownloadManager.STATUS_SUCCESSFUL;
            String label = completed ? "Downloaded" : status == DownloadManager.STATUS_FAILED
                    ? "Download failed · See Library" : status == DownloadManager.STATUS_PAUSED
                    ? "Download paused" : "Download canceled";
            terminalUntil = SystemClock.uptimeMillis() + TERMINAL_MS;
            setContent(label, completed ? 100 : -1, completed, false);
            main.removeCallbacks(dismiss);
            main.postDelayed(dismiss, TERMINAL_MS);
        }
        // A failed query leaves the last known display intact until the next sample.
    }

    private void setContent(String label, int percent, boolean complete, boolean cancellable) {
        showing = true;
        this.label = label;
        success = complete;
        progress = percent;
        this.cancellable = cancellable;
        syncChrome();
    }

    /** Hidden navigation never captures input or leaves a visible extension. */
    void syncChrome() {
        if (closed) return;
        String action = !cancellable ? null : cancelToken == visibleToken ? "Canceling…" : "Cancel";
        if (!showing) snapshot = null;
        else if (snapshot == null || !label.equals(snapshot.title) || progress != snapshot.percent
                || !java.util.Objects.equals(action, snapshot.action) || snapshotToken != visibleToken) {
            snapshotToken = visibleToken;
            snapshot = new DockItem(label, progress, action,
                    cancellable && cancelToken != visibleToken ? this::cancelShown : null,
                    null, null, null, null);
        }
        dock.download(snapshot, visibleToken, success);
    }

    private long snapshotToken;

    private void cancelShown() {
        if (!resumed || visibleToken == 0 || cancelToken == visibleToken) return;
        final long id = visibleId, token = visibleToken;
        if (!DownloadIndicatorState.current(id, token)) return;
        cancelToken = token;
        syncChrome();
        VideoDownloadStore.cancelFromIndicatorAsync(host.getApplicationContext(), id, token, () ->
                main.post(() -> {
                    if (closed) return;
                    if (cancelToken == token) cancelToken = -1;
                    if (resumed) { syncChrome(); kick(); }
                }));
    }

    private void dismissTerminal() {
        if (terminalUntil == 0 || SystemClock.uptimeMillis() < terminalUntil) return;
        terminalUntil = 0;
        showing = false;
        syncChrome();
    }

    private static final class Observation {
        final long id, token;
        final VideoDownloadStore.Entry entry;
        Observation(long id, long token, VideoDownloadStore.Entry entry) {
            this.id = id; this.token = token; this.entry = entry;
        }
    }
}
