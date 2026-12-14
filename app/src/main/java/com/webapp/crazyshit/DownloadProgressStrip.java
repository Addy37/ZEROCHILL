package com.webapp.crazyshit;

import android.app.Activity;
import android.app.DownloadManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/** A floating, lifecycle-bound download indicator anchored to the existing navigation dock. */
final class DownloadProgressStrip {
    private static final long POLL_MS = 500;
    private static final long TERMINAL_MS = 1800;
    private final Activity host;
    private final FrameLayout root;
    private final View nav;
    private final BooleanSupplier chromeAllowed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final FrameLayout bar;
    private final TextView message;
    private final TextView cancel;
    private final View track;
    private final View fill;
    private final View glow;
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
    private String rendered = "";

    DownloadProgressStrip(Activity host, FrameLayout root, View nav, BooleanSupplier chromeAllowed) {
        this.host = host;
        this.root = root;
        this.nav = nav;
        this.chromeAllowed = chromeAllowed;
        bar = new FrameLayout(host);
        bar.setVisibility(View.GONE);
        bar.setElevation(dp(4));
        bar.setClipToOutline(true);
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), 0, dp(4), dp(2));
        message = new TextView(host);
        message.setTextSize(13);
        message.setMaxLines(2);
        message.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(message, new LinearLayout.LayoutParams(0, -1, 1f));
        message.setGravity(Gravity.CENTER_VERTICAL);
        cancel = new TextView(host);
        cancel.setText("Cancel");
        cancel.setTextSize(13);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(dp(12), 0, dp(12), 0);
        cancel.setMinimumWidth(dp(64));
        cancel.setContentDescription("Cancel the displayed download");
        cancel.setOnClickListener(v -> cancelShown());
        row.addView(cancel, new LinearLayout.LayoutParams(-2, -1));
        bar.addView(row, new FrameLayout.LayoutParams(-1, -1));
        track = new View(host);
        track.setBackgroundColor(0x335F6875);
        bar.addView(track, new FrameLayout.LayoutParams(-1, dp(2), Gravity.BOTTOM));
        fill = new View(host);
        fill.setBackgroundColor(AppearanceTheme.accent(host));
        bar.addView(fill, new FrameLayout.LayoutParams(0, dp(2), Gravity.BOTTOM | Gravity.LEFT));
        glow = new View(host);
        glow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        glow.setClickable(false);
        glow.setFocusable(false);
        glow.setVisibility(View.GONE);
        int accent = AppearanceTheme.accent(host);
        GradientDrawable light = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{(accent & 0x00FFFFFF) | 0x66000000, accent & 0x00FFFFFF});
        light.setCornerRadius(dp(16));
        glow.setBackground(light);
        root.addView(glow, new FrameLayout.LayoutParams(0, dp(16), Gravity.TOP | Gravity.LEFT));
        root.addView(bar, new FrameLayout.LayoutParams(0, dp(48), Gravity.TOP | Gravity.LEFT));
        root.addOnLayoutChangeListener(layout);
        nav.addOnLayoutChangeListener(layout);
        style(false);
    }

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
        rendered = "";
        bar.animate().cancel();
        glow.animate().cancel();
        bar.setVisibility(View.GONE);
        glow.setVisibility(View.GONE);
    }

    void close() {
        pause();
        closed = true;
        main.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        root.removeOnLayoutChangeListener(layout);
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
        String key = label + "|" + percent + "|" + complete + "|" + cancellable + "|" + visibleToken
                + "|" + (cancelToken == visibleToken);
        boolean wasShowing = showing;
        boolean wasSuccess = success;
        showing = true;
        if (!key.equals(rendered)) {
            rendered = key;
            success = complete;
            progress = percent;
            message.setText(label);
            cancel.setVisibility(cancellable ? View.VISIBLE : View.GONE);
            boolean cancelReady = cancellable && cancelToken != visibleToken;
            cancel.setEnabled(cancelReady);
            cancel.setAlpha(cancelReady ? 1f : .5f);
            cancel.setText(cancelReady ? "Cancel" : "Canceling…");
            track.setVisibility(percent >= 0 && !complete ? View.VISIBLE : View.GONE);
            fill.setVisibility(percent >= 0 && !complete ? View.VISIBLE : View.GONE);
            style(complete);
        }
        syncChrome();
        if (!wasShowing) {
            glow.animate().cancel();
            glow.setAlpha(1f);
        }
        if (!wasShowing && bar.getVisibility() == View.VISIBLE && ZeroChillMotion.animationsEnabled(host)) {
            bar.animate().cancel();
            bar.setAlpha(0f);
            bar.animate().alpha(1f).setDuration(ZeroChillMotion.QUICK_MS).start();
        }
        if (complete && !wasSuccess && glow.getVisibility() == View.VISIBLE
                && ZeroChillMotion.animationsEnabled(host)) {
            glow.animate().cancel();
            glow.setAlpha(0f);
            glow.animate().alpha(1f).setDuration(ZeroChillMotion.STANDARD_MS).start();
        } else if (!complete) {
            glow.animate().cancel();
            glow.setAlpha(1f);
        }
    }

    private void style(boolean complete) {
        int accent = AppearanceTheme.accent(host);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(complete ? accent : AppearanceTheme.raised(host));
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), complete ? accent : AppearanceTheme.outline(host));
        bar.setBackground(bg);
        message.setTextColor(complete ? AppearanceTheme.onAccent(host) : AppearanceTheme.primaryText(host));
        cancel.setTextColor(AppearanceTheme.accent(host));
    }

    /** Keep geometry outside the measured shell; never move or resize the pager. */
    void syncChrome() {
        if (closed) return;
        boolean allowed = resumed && showing && nav.getVisibility() == View.VISIBLE
                && nav.getAlpha() > 0f && nav.getWidth() > 0 && chromeAllowed.getAsBoolean();
        if (!allowed) {
            bar.animate().cancel();
            bar.setAlpha(1f);
            bar.setVisibility(View.GONE);
            glow.animate().cancel();
            glow.setAlpha(1f);
            glow.setVisibility(View.GONE);
            return;
        }
        int[] dock = new int[2];
        int[] container = new int[2];
        nav.getLocationInWindow(dock);
        root.getLocationInWindow(container);
        int x = dock[0] - container[0];
        int y = dock[1] - container[1];
        int width = nav.getWidth();
        int height = Math.max(dp(48), (int) Math.ceil(message.getTextSize() * 2 + dp(10)));
        place(bar, x, Math.max(0, y - height - dp(4)), width, height);
        place(glow, x, y, width, Math.min(nav.getHeight(), dp(18)));
        FrameLayout.LayoutParams line = (FrameLayout.LayoutParams) fill.getLayoutParams();
        int filled = progress < 0 ? 0 : Math.round(width * progress / 100f);
        if (line.width != filled) { line.width = filled; fill.setLayoutParams(line); }
        bar.setVisibility(View.VISIBLE);
        glow.setVisibility(success ? View.VISIBLE : View.GONE);
    }

    private void place(View view, int left, int top, int width, int height) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (lp.leftMargin == left && lp.topMargin == top && lp.width == width && lp.height == height) return;
        lp.leftMargin = left; lp.topMargin = top; lp.width = width; lp.height = height;
        view.setLayoutParams(lp);
    }

    private void cancelShown() {
        if (!resumed || visibleToken == 0 || cancelToken == visibleToken) return;
        final long id = visibleId, token = visibleToken;
        if (!DownloadIndicatorState.current(id, token)) return;
        cancelToken = token;
        rendered = "";
        cancel.setEnabled(false);
        cancel.setText("Canceling…");
        VideoDownloadStore.cancelFromIndicatorAsync(host.getApplicationContext(), id, token, () ->
                main.post(() -> {
                    if (closed) return;
                    if (cancelToken == token) cancelToken = -1;
                    if (resumed) kick();
                }));
    }

    private void dismissTerminal() {
        if (terminalUntil == 0 || SystemClock.uptimeMillis() < terminalUntil) return;
        terminalUntil = 0;
        showing = false;
        rendered = "";
        if (glow.getVisibility() == View.VISIBLE && ZeroChillMotion.animationsEnabled(host)) {
            glow.animate().cancel();
            glow.animate().alpha(0f).setDuration(ZeroChillMotion.QUICK_MS).withEndAction(() -> {
                if (!showing) { glow.setVisibility(View.GONE); glow.setAlpha(1f); }
            }).start();
        } else {
            glow.setVisibility(View.GONE);
            glow.setAlpha(1f);
        }
        if (bar.getVisibility() == View.VISIBLE && ZeroChillMotion.animationsEnabled(host)) {
            bar.animate().alpha(0f).setDuration(ZeroChillMotion.QUICK_MS).withEndAction(() -> {
                if (!showing) { bar.setVisibility(View.GONE); bar.setAlpha(1f); }
            }).start();
        } else {
            bar.setVisibility(View.GONE);
            bar.setAlpha(1f);
        }
    }

    private int dp(float value) { return Math.round(value * host.getResources().getDisplayMetrics().density); }

    private static final class Observation {
        final long id, token;
        final VideoDownloadStore.Entry entry;
        Observation(long id, long token, VideoDownloadStore.Entry entry) {
            this.id = id; this.token = token; this.entry = entry;
        }
    }
}
