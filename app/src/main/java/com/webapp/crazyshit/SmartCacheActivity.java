package com.webapp.crazyshit;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.graphics.Typeface;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.ProgressBar;
import android.widget.Toast;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Locale;

/** Live, theme-aware dashboard for explicitly prepared galleries. */
public final class SmartCacheActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newSingleThreadExecutor();
    private LinearLayout cards;
    private TextView usage, summary, limit, pauseAll;
    private String last = "";
    private int accent, ink, muted, surface;
    private boolean reading;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            ui.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ZeroChillUi.applySystemBars(this);
        accent = AppearanceTheme.accent(this);
        boolean light = AppearanceTheme.isLight(this);
        ink = light ? 0xff16181c : Color.WHITE;
        muted = light ? 0xff575e68 : 0xffa5aab5;
        surface = AppearanceTheme.surface(this);
        LinearLayout root = vertical();
        root.setBackgroundColor(ZeroChillUi.background(this));
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        LinearLayout header = horizontal();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), dp(8), dp(16), dp(8));
        TextView back = action("‹", () -> finish());
        back.setContentDescription("Back");
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(text("Smart Cache", 24, ink, true));
        root.addView(header);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout body = vertical();
        body.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(body);
        LinearLayout overview = card();
        overview.addView(text("CACHE STORAGE", 12, muted, true));
        usage = text("Checking storage…", 28, accent, true);
        overview.addView(usage);
        summary = text("", 14, muted, false);
        overview.addView(summary);
        limit = action("", this::chooseLimit);
        overview.addView(limit, new LinearLayout.LayoutParams(-1, dp(48)));
        overview.addView(text("Keeps 5 GB free on your phone. Prepared previews only.", 12, muted, false));
        body.addView(overview);
        LinearLayout controls = card();
        controls.addView(action("Preparation preferences", this::choosePreparationPreferences), new LinearLayout.LayoutParams(-1, dp(48)));
        pauseAll = action("", () -> {
            SmartCachePolicy.set(this, SmartCachePolicy.PAUSED, !SmartCachePolicy.enabled(this, SmartCachePolicy.PAUSED));
            refresh();
        });
        controls.addView(pauseAll, new LinearLayout.LayoutParams(-1, dp(48)));
        controls.addView(action("Automatic cleanup settings", () -> {
            android.content.SharedPreferences settings = getSharedPreferences("smart_cache_settings", 0);
            new android.app.AlertDialog.Builder(this).setTitle("Automatic cleanup")
                    .setSingleChoiceItems(new String[]{"On", "Off"}, settings.getBoolean("automatic_cleanup", true) ? 0 : 1, (dialog, which) -> {
                        settings.edit().putBoolean("automatic_cleanup", which == 0).apply();
                        dialog.dismiss();
                        if (which == 0) io.execute(() -> GalleryIndexWorker.cleanupIfIdle(getApplicationContext()));
                    }).setNegativeButton("Cancel", null).show();
        }), new LinearLayout.LayoutParams(-1, dp(48)));
        controls.addView(text("Paused work keeps its progress and resumes when Android schedules it.", 12, muted, false));
        body.addView(controls);
        TextView heading = text("Gallery queue", 19, ink, true);
        heading.setPadding(0, dp(24), 0, dp(10));
        body.addView(heading);
        cards = vertical();
        body.addView(cards);
        setContentView(root);
        ViewCompat.requestApplyInsets(root);
    }

    @Override protected void onResume() { super.onResume(); ui.removeCallbacks(tick); ui.post(tick); }
    @Override protected void onPause() { ui.removeCallbacks(tick); super.onPause(); }
    @Override protected void onDestroy() { io.shutdownNow(); super.onDestroy(); }

    private void chooseLimit() {
        new android.app.AlertDialog.Builder(this).setTitle("Maximum cache storage")
                .setSingleChoiceItems(SmartCacheStorage.LABELS, SmartCacheStorage.selected(this), (dialog, which) -> {
                    SmartCacheStorage.setLimit(this, which);
                    io.execute(() -> GalleryIndexWorker.cleanupIfIdle(getApplicationContext()));
                    dialog.dismiss();
                    refresh();
                }).setNegativeButton("Cancel", null).show();
    }

    private void choosePreparationPreferences() {
        String[] keys = {SmartCachePolicy.WIFI_ONLY, SmartCachePolicy.CHARGING_ONLY, SmartCachePolicy.PROTECT_BATTERY};
        boolean[] selected = new boolean[keys.length];
        for (int i = 0; i < keys.length; i++) selected[i] = SmartCachePolicy.enabled(this, keys[i]);
        new android.app.AlertDialog.Builder(this).setTitle("Preparation preferences")
                .setMultiChoiceItems(new String[]{"Wi-Fi only (disable to allow mobile data)", "Charging only", "Pause on low battery or Battery Saver"}, selected,
                        (dialog, which, checked) -> selected[which] = checked)
                .setPositiveButton("Save", (dialog, which) -> {
                    for (int i = 0; i < keys.length; i++) SmartCachePolicy.set(this, keys[i], selected[i]);
                    refresh();
                }).setNegativeButton("Cancel", null).show();
    }

    private void refresh() {
        pauseAll.setText(SmartCachePolicy.enabled(this, SmartCachePolicy.PAUSED) ? "Resume all" : "Pause all");
        limit.setText("Storage limit  ·  " + SmartCacheStorage.LABELS[SmartCacheStorage.selected(this)] + "  ›");
        if (!reading && !io.isShutdown()) {
            reading = true;
            io.execute(() -> {
                long used = SmartCacheStorage.used(this);
                runOnUiThread(() -> { reading = false; if (!isDestroyed()) usage.setText(formatBytes(used)); });
            });
        }
        ArrayList<JSONObject> tasks = GalleryIndexWorker.records(this);
        tasks.sort((a,b) -> {
            int order = Boolean.compare(GalleryIndexWorker.active(b), GalleryIndexWorker.active(a));
            return order != 0 ? order : Long.compare(b.optLong("created"), a.optLong("created"));
        });
        int active = 0, ready = 0, previews = 0;
        for (JSONObject task : tasks) {
            if (GalleryIndexWorker.active(task)) active++;
            if ("Ready".equals(task.optString("status"))) ready++;
            previews += task.optInt("ready");
        }
        summary.setText(ready + " ready  ·  " + active + " active or queued  ·  " + previews + " preview references");
        String version = tasks.toString();
        if (version.equals(last)) return;
        last = version;
        cards.removeAllViews();
        if (tasks.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text("Nothing queued", 16, ink, true));
            empty.addView(text("Open a creator gallery and select Load entire gallery to prepare it.", 14, muted, false));
            cards.addView(empty);
        }
        for (JSONObject task : tasks) addTask(task);
    }

    private void addTask(JSONObject task) {
        LinearLayout tile = card();
        LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(-1, -2);
        tileParams.bottomMargin = dp(12);
        cards.addView(tile, tileParams);
        String status = task.optString("status");
        boolean active = GalleryIndexWorker.active(task);
        boolean ready = "Ready".equals(status);
        int total = task.optInt("total"), done = task.optInt("ready");
        tile.addView(text(task.optString("title", "Gallery") + (task.optBoolean("pinned") ? "  ·  Pinned" : ""), 18, ink, true));
        if (task.optLong("lastUpdated") > 0) tile.addView(text("Updated " + android.text.format.DateUtils.getRelativeTimeSpanString(task.optLong("lastUpdated")), 12, muted, false));
        if (task.optInt("newItems") > 0) tile.addView(text("+" + task.optInt("newItems") + " recent items", 13, accent, true));
        TextView state = text(ready ? "READY" : active ? status.toUpperCase(Locale.ROOT)
                : "Partial".equals(status) ? "NEEDS ATTENTION" : status.toUpperCase(Locale.ROOT),
                12, ready || active ? accent : muted, true);
        state.setPadding(0, dp(6), 0, dp(6));
        tile.addView(state);
        tile.addView(text(task.optInt("items") + " items found  ·  " + done + " / " + total + " previews", 14, muted, false));
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setIndeterminateTintList(ColorStateList.valueOf(accent));
        bar.setIndeterminate(active && ("Fetching".equals(status) || total == 0));
        if (!bar.isIndeterminate()) { bar.setMax(Math.max(1,total)); bar.setProgress(Math.min(done,total)); }
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, dp(7));
        barParams.topMargin = dp(12); barParams.bottomMargin = dp(8);
        tile.addView(bar, barParams);
        if (!task.optString("detail").isEmpty()) tile.addView(text(task.optString("detail"), 13, muted, false));
        LinearLayout actions = horizontal();
        actions.addView(action("Open gallery", () -> GalleryIndexWorker.openGallery(this, task)), new LinearLayout.LayoutParams(0, dp(44), 1));
        if (active) actions.addView(action("Cancel", () -> { GalleryIndexWorker.cancel(this, task); refresh(); }), new LinearLayout.LayoutParams(0, dp(44), 1));
        else if (!ready) actions.addView(action("Retry", () -> {
            if (!GalleryIndexWorker.retry(this, task)) Toast.makeText(this, "Could not queue gallery", Toast.LENGTH_SHORT).show();
            refresh();
        }), new LinearLayout.LayoutParams(0, dp(44), 1));
        if (ready) actions.addView(action("Refresh recent", () -> {
            if (!GalleryIndexWorker.refresh(this, task)) Toast.makeText(this, "Could not queue refresh", Toast.LENGTH_SHORT).show();
            refresh();
        }), new LinearLayout.LayoutParams(0, dp(44), 1));
        tile.addView(actions);
        LinearLayout management = horizontal();
        management.addView(action(task.optBoolean("pinned") ? "Unpin" : "Pin", () -> {
            GalleryIndexWorker.setPinned(this, task.optString("key"), !task.optBoolean("pinned"));
            refresh();
        }), new LinearLayout.LayoutParams(0, dp(44), 1));
        if (!active && !task.optBoolean("pinned")) management.addView(action("Remove cache", () -> {
            new android.app.AlertDialog.Builder(this).setTitle("Remove prepared gallery?")
                    .setMessage("Only Smart Cache files are removed. Favorites, history and downloads stay.")
                    .setPositiveButton("Remove", (dialog, which) -> io.execute(() -> {
                        boolean removed = GalleryIndexWorker.remove(getApplicationContext(), task.optString("key"));
                        runOnUiThread(() -> { if (!isDestroyed()) {
                            if (!removed) Toast.makeText(this, "Finish active preparations or unpin first", Toast.LENGTH_SHORT).show();
                            refresh();
                        }});
                    })).setNegativeButton("Cancel", null).show();
        }), new LinearLayout.LayoutParams(0, dp(44), 1));
        tile.addView(management);
    }

    private LinearLayout vertical() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private LinearLayout horizontal() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.HORIZONTAL); return view; }
    private LinearLayout card() {
        LinearLayout card = vertical();
        GradientDrawable background = new GradientDrawable();
        background.setColor(surface); background.setCornerRadius(dp(18)); background.setStroke(dp(1), AppearanceTheme.outline(this));
        card.setBackground(background); card.setPadding(dp(16), dp(16), dp(16), dp(12));
        return card;
    }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(color);
        if (bold) view.setTypeface(null, Typeface.BOLD);
        return view;
    }
    private TextView action(String title, Runnable click) {
        TextView view = text(title, 14, accent, true);
        view.setGravity(Gravity.CENTER); view.setPadding(dp(8), 0, dp(8), 0);
        GradientDrawable mask = new GradientDrawable(); mask.setColor(Color.WHITE); mask.setCornerRadius(dp(12));
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x2244ccff), null, mask));
        view.setOnClickListener(v -> click.run());
        return view;
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static String formatBytes(long value) {
        return value >= SmartCacheStorage.GB ? String.format(Locale.US, "%.2f GB", value / (double) SmartCacheStorage.GB)
                : String.format(Locale.US, "%.1f MB", value / (1024.0 * 1024));
    }
}
