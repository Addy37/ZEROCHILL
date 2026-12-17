package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.json.JSONObject;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A local queue summary. Never starts preparation or walks the user's cache directory. */
final class LibraryCacheRow extends LinearLayout {
    private static final String EMPTY = "Manage gallery previews";
    private final SmartCacheProgressView progress;
    private final TextView title, status;
    private final ImageView arrow;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable refresh = this::refresh;
    private final SharedPreferences.OnSharedPreferenceChangeListener changed = (prefs, key) -> schedule();
    private boolean active, scheduled, reading, dirty;
    private int revision;

    LibraryCacheRow(Activity activity) {
        super(activity);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(12), dp(9), dp(12), dp(9));
        setMinimumHeight(dp(58));
        setFocusable(true);
        setOnClickListener(v -> GalleryIndexWorker.showQueue(activity));
        ZeroChillMotion.installPressFeedback(this);

        progress = new SmartCacheProgressView(activity);
        progress.setRing(true);
        progress.setCompactRing();
        addView(progress, new LayoutParams(dp(34), dp(34)));

        LinearLayout labels = new LinearLayout(activity);
        labels.setOrientation(VERTICAL);
        LayoutParams space = new LayoutParams(0, -2, 1);
        space.setMarginStart(dp(10));
        space.setMarginEnd(dp(8));
        addView(labels, space);
        title = new TextView(activity);
        title.setTag("library-cache-title");
        title.setText("Smart Cache");
        title.setTextSize(14);
        title.setTypeface(Typeface.create("sans-serif-medium", 0));
        labels.addView(title);
        status = new TextView(activity);
        status.setTextSize(12);
        status.setText(EMPTY);
        labels.addView(status);

        arrow = new ImageView(activity);
        arrow.setImageResource(R.drawable.ic_more_chevron);
        arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(arrow, new LayoutParams(dp(18), dp(18)));
        applyTheme();
    }

    void applyTheme() {
        int accent = AppearanceTheme.accent(getContext());
        title.setTextColor(accent);
        status.setTextColor(AppearanceTheme.secondaryText(getContext()));
        arrow.setColorFilter(AppearanceTheme.secondaryText(getContext()));
        progress.setBackground(BrowseUi.rounded(getContext(), ColorUtils.setAlphaComponent(accent, 28), 17));
        setBackground(BrowseUi.rounded(getContext(), ColorUtils.blendARGB(0xff0c0f14, accent, .05f), 16));
    }

    void setActive(boolean value) {
        if (active == value || worker.isShutdown()) return;
        active = value;
        revision++;
        Context app = getContext().getApplicationContext();
        if (active) {
            GalleryIndexWorker.preferences(app).registerOnSharedPreferenceChangeListener(changed);
            SmartCachePolicy.prefs(app).registerOnSharedPreferenceChangeListener(changed);
            refresh();
        } else {
            GalleryIndexWorker.preferences(app).unregisterOnSharedPreferenceChangeListener(changed);
            SmartCachePolicy.prefs(app).unregisterOnSharedPreferenceChangeListener(changed);
            main.removeCallbacks(refresh);
            dirty = scheduled = false;
            progress.resetProgress();
        }
    }

    // Coalesce preference bursts while keeping at most one read in flight and one trailing update.
    private void schedule() {
        if (!active || scheduled) return;
        if (reading) {
            dirty = true;
            return;
        }
        scheduled = true;
        main.postDelayed(refresh, 750);
    }

    private void refresh() {
        scheduled = false;
        if (!active) return;
        if (reading) {
            dirty = true;
            return;
        }
        reading = true;
        int ticket = revision;
        Context app = getContext().getApplicationContext();
        worker.execute(() -> {
            Summary result = summarize(GalleryIndexWorker.records(app), GalleryIndexWorker.paused(app));
            main.post(() -> {
                reading = false;
                if (active && revision == ticket) {
                    if (!result.label.contentEquals(status.getText())) status.setText(result.label);
                    progress.setBlocked(result.blocked);
                    progress.setComplete(result.complete);
                    progress.setProgress(result.fraction, result.moving);
                }
                if (dirty) {
                    dirty = false;
                    schedule();
                }
            });
        });
    }

    void close() {
        setActive(false);
        worker.shutdownNow();
    }

    record Summary(String label, float fraction, boolean moving, boolean blocked, boolean complete) {}

    static Summary summarize(List<JSONObject> tasks, boolean paused) {
        int active = 0, prepared = 0, incomplete = 0;
        JSONObject current = null;
        for (JSONObject task : tasks) {
            if (GalleryIndexWorker.active(task)) {
                active++;
                current = task;
            } else if (GalleryIndexWorker.fullyPrepared(task)) prepared++;
            else if (!"Cancelled".equals(task.optString("status"))) incomplete++;
        }
        if (active == 0) {
            String label = prepared > 0 ? prepared + (prepared == 1 ? " gallery ready" : " galleries ready") : "";
            if (incomplete > 0) label += (label.isEmpty() ? "" : " · ") + incomplete + " incomplete";
            return new Summary(label.isEmpty() ? EMPTY : label, -1, false, false, prepared > 0 && incomplete == 0);
        }
        if (active > 1) {
            return new Summary(active + (paused ? " paused" : " in queue"), -1, false, paused, false);
        }
        String state = current.optString("status");
        boolean refreshing = current.optBoolean("refreshPending");
        int ready = current.optInt("ready"), total = current.optInt("total");
        String label = SmartCachePresentation.label(state, current.optString("detail"), paused, refreshing, ready, total);
        boolean blocked = paused || "Waiting".equals(state) || "Cancelling".equals(state) || label.startsWith("Waiting for");
        String phase = current.optBoolean("paginationFinished") && !refreshing ? "Preparing thumbnails" : state;
        float fraction = SmartCachePresentation.visibleFraction(state, phase, ready, total, blocked);
        if (fraction >= 0) label += " · " + SmartCachePresentation.percent(ready, total) + "%";
        return new Summary(label, fraction, fraction < 0 && SmartCachePresentation.moving(state, blocked), blocked, false);
    }

    private int dp(int value) { return BrowseUi.dp(getContext(), value); }
}
