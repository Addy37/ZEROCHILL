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
    private TextView usage, summary, pauseAll, headline;
    private SmartCacheProgressView storage;
    private String last = "";
    private int showReady = 6;
    private boolean selecting;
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
        header.addView(text("Smart Cache", 24, ink, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView gear = action("⚙", this::showSettings);
        gear.setTextSize(24);
        gear.setContentDescription("Smart Cache settings");
        header.addView(gear, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout body = vertical();
        body.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(body);
        LinearLayout overview = card();
        headline = text("Smart Cache", 21, accent, true);
        overview.addView(headline);
        overview.addView(text("Less waiting. More watching.", 14, muted, false));
        storage = new SmartCacheProgressView(this);
        LinearLayout.LayoutParams storageParams = new LinearLayout.LayoutParams(-1, dp(14));
        storageParams.topMargin = dp(10);
        overview.addView(storage, storageParams);
        usage = text("Checking storage…", 12, muted, false);
        overview.addView(usage);
        summary = text("", 14, ink, true);
        summary.setPadding(0, dp(10), 0, 0);
        overview.addView(summary);
        pauseAll = action("", () -> {
            SmartCachePolicy.set(this, SmartCachePolicy.PAUSED, !SmartCachePolicy.enabled(this, SmartCachePolicy.PAUSED));
            refresh();
        });
        overview.addView(pauseAll, new LinearLayout.LayoutParams(-1, dp(42)));
        body.addView(overview);
        cards = vertical();
        body.addView(cards);
        TextView add = action("+  Add galleries", this::chooseGalleries);
        add.setTextSize(16);
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(-1, dp(52));
        addParams.topMargin = dp(16);
        body.addView(add, addParams);
        setContentView(root);
        ViewCompat.requestApplyInsets(root);
    }

    @Override protected void onResume() { super.onResume(); ui.removeCallbacks(tick); ui.post(tick); }
    @Override protected void onPause() { ui.removeCallbacks(tick); super.onPause(); }
    @Override protected void onDestroy() { io.shutdownNow(); super.onDestroy(); }

    private void showSettings() {
        new android.app.AlertDialog.Builder(this).setTitle("Smart Cache settings")
                .setItems(new String[]{"Prepare automatically", "Storage limit", "Connection and battery", "Automatic cleanup"}, (dialog, which) -> {
                    if (which == 0) chooseAutomation();
                    else if (which == 1) chooseLimit();
                    else if (which == 2) choosePreparationPreferences();
                    else chooseCleanup();
                }).setNegativeButton("Close", null).show();
    }

    private void chooseAutomation() {
        String[] keys={SmartCacheAutomation.FAVORITES,SmartCacheAutomation.RECENT,SmartCacheAutomation.REFRESH};
        boolean[] selected=new boolean[keys.length];
        for(int i=0;i<keys.length;i++) selected[i]=SmartCacheAutomation.enabled(this,keys[i]);
        new android.app.AlertDialog.Builder(this).setTitle("Prepare automatically")
                .setMultiChoiceItems(new String[]{"Favorite creators","Creators I visit often","Check for new content"},selected,
                        (dialog,which,checked)->selected[which]=checked)
                .setPositiveButton("Save",(dialog,which)->{
                    android.content.SharedPreferences.Editor edit=getSharedPreferences("smart_cache_settings",0).edit();
                    for(int i=0;i<keys.length;i++)edit.putBoolean(keys[i],selected[i]);
                    edit.apply();
                    if(!selected[1])SmartCacheAutomation.clearRecent(this);
                    SmartCacheAutomation.schedule(this,true);
                    refresh();
                }).setNegativeButton("Cancel",null).show();
    }

    private void chooseCleanup() {
        android.content.SharedPreferences settings = getSharedPreferences("smart_cache_settings", 0);
        new android.app.AlertDialog.Builder(this).setTitle("Automatic cleanup")
                .setSingleChoiceItems(new String[]{"On", "Off"}, settings.getBoolean("automatic_cleanup", true) ? 0 : 1, (dialog, which) -> {
                    settings.edit().putBoolean("automatic_cleanup", which == 0).apply();
                    dialog.dismiss();
                    if (which == 0) io.execute(() -> GalleryIndexWorker.cleanupIfIdle(getApplicationContext()));
                }).setNegativeButton("Cancel", null).show();
    }

    private void chooseGalleries() {
        if (selecting || io.isShutdown()) return;
        selecting = true;
        io.execute(() -> {
            ArrayList<CreatorGallerySpec> options = new ArrayList<>();
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            try {
                for (CreatorCatalog.FavoriteGroup group : CreatorCatalog.favoriteGroups(this)) {
                    CreatorGallerySpec spec = CreatorGallerySpec.from(group);
                    if (!OnlyFapCreatorResults.unresolved(spec.item) && seen.add(spec.sessionKey)
                            && GalleryIndexWorker.record(this, spec.sessionKey) == null) options.add(spec);
                }
            } catch (RuntimeException ignored) {}
            runOnUiThread(() -> {
                selecting = false;
                if (isFinishing() || isDestroyed()) return;
                if (options.isEmpty()) {
                    new android.app.AlertDialog.Builder(this).setTitle("Add galleries")
                            .setMessage("Open any creator gallery and tap Prepare gallery, or save creators to your favorites.")
                            .setPositiveButton("Favorite creators", (dialog, which) -> startActivity(new android.content.Intent(this, CreatorsActivity.class)))
                            .setNegativeButton("Close", null).show();
                    return;
                }
                String[] labels = new String[options.size()];
                boolean[] chosen = new boolean[options.size()];
                for (int i = 0; i < labels.length; i++) labels[i] = options.get(i).item.title;
                new android.app.AlertDialog.Builder(this).setTitle("Choose galleries")
                        .setMultiChoiceItems(labels, chosen, (dialog, which, checked) -> chosen[which] = checked)
                        .setPositiveButton("Prepare", (dialog, which) -> {
                            if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                                    != android.content.pm.PackageManager.PERMISSION_GRANTED)
                                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 9423);
                            io.execute(() -> {
                                int queued = 0, requested = 0;
                                for (int i = 0; i < chosen.length; i++) if (chosen[i]) {
                                    requested++;
                                    if (GalleryIndexWorker.prepareFavorite(getApplicationContext(), options.get(i))) queued++;
                                }
                                final String message = queued + " of " + requested + " galleries queued";
                                runOnUiThread(() -> { if (!isDestroyed()) {
                                    Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); refresh();
                                }});
                            });
                        }).setNegativeButton("Cancel", null).show();
            });
        });
    }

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
        boolean paused = SmartCachePolicy.enabled(this, SmartCachePolicy.PAUSED);
        headline.setText(paused ? "Smart Cache paused" : "Smart Cache is on");
        pauseAll.setText(paused ? "Resume" : "Pause");
        if (!reading && !io.isShutdown()) {
            reading = true;
            io.execute(() -> {
                long used = SmartCacheStorage.used(this), cap = SmartCacheStorage.limit(this);
                runOnUiThread(() -> {
                    reading = false;
                    if (isDestroyed()) return;
                    usage.setText(formatBytes(used) + " used" + (cap == 0 ? " · No limit" : " · " + formatBytes(cap) + " limit"));
                    storage.setProgress(cap == 0 ? 0f : Math.min(1f, used / (float) cap), false);
                });
            });
        }
        ArrayList<JSONObject> tasks = GalleryIndexWorker.records(this);
        tasks.sort((a,b) -> {
            int order = Boolean.compare(b.optBoolean("pinned"), a.optBoolean("pinned"));
            return order != 0 ? order : Long.compare(b.optLong("lastAccess", b.optLong("created")), a.optLong("lastAccess", a.optLong("created")));
        });
        ArrayList<JSONObject> active = new ArrayList<>(), ready = new ArrayList<>(), other = new ArrayList<>();
        StringBuilder version = new StringBuilder().append(showReady);
        for (JSONObject task : tasks) {
            String status = task.optString("status");
            if (GalleryIndexWorker.active(task)) active.add(task);
            else if ("Ready".equals(status)) ready.add(task);
            else other.add(task);
            // Do not recreate artwork and animations on every progress event.
            version.append('|').append(task.optString("key")).append(':')
                    .append(GalleryIndexWorker.active(task) ? "active" : status)
                    .append(':').append(task.optBoolean("pinned")).append(':').append(task.optInt("newItems"));
        }
        summary.setText(ready.size() + " ready  ·  " + active.size() + " getting ready");
        if (last.equals(version.toString())) return;
        last = version.toString();
        cards.removeAllViews();
        if (!active.isEmpty()) {
            section("Getting ready");
            for (JSONObject task : active) addActive(task);
        }
        section("Ready to browse");
        if (ready.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text("Nothing ready yet", 16, ink, true));
            empty.addView(text("Tap Prepare gallery on a creator, or add your favorites below.", 14, muted, false));
            cards.addView(empty);
        } else {
            LinearLayout row = null;
            int shown = Math.min(showReady, ready.size());
            for (int i = 0; i < shown; i++) {
                if (i % 3 == 0) { row = horizontal(); cards.addView(row, new LinearLayout.LayoutParams(-1, -2)); }
                JSONObject task = ready.get(i);
                LinearLayout tile = readyTile(task);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
                params.setMargins(dp(3), dp(3), dp(3), dp(5));
                row.addView(tile, params);
            }
            if (row != null) for (int i = shown % 3; i != 0 && i < 3; i++)
                row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            if (shown < ready.size()) cards.addView(action("Show more", () -> { showReady += 12; refresh(); }), new LinearLayout.LayoutParams(-1, dp(44)));
        }
        if (!other.isEmpty()) {
            section("Needs attention");
            for (JSONObject task : other) addActive(task);
        }
    }

    private void section(String title) {
        TextView heading = text(title, 19, ink, true);
        heading.setPadding(0, dp(24), 0, dp(10));
        cards.addView(heading);
    }

    private void addActive(JSONObject task) {
        LinearLayout tile = card();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(9);
        cards.addView(tile, params);
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView avatar = avatar(task, true);
        row.addView(avatar, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout copy = vertical();
        copy.setPadding(dp(12), 0, dp(4), 0);
        TextView name = text(task.optString("title", "Gallery"), 16, ink, true);
        name.setMaxLines(2);
        copy.addView(name);
        if (GalleryIndexWorker.active(task)) {
            SmartCacheIndicator indicator = new SmartCacheIndicator(this);
            copy.addView(indicator, new LinearLayout.LayoutParams(-1, -2));
            indicator.bind(task.optString("key"));
        } else copy.addView(text(GalleryIndexWorker.displayStatus(this, task), 13, muted, false));
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView more = action("⋮", () -> taskMenu(task.optString("key")));
        more.setTextSize(22);
        more.setContentDescription("Gallery options");
        row.addView(more, new LinearLayout.LayoutParams(dp(44), dp(48)));
        tile.addView(row);
        tile.setOnClickListener(v -> open(task.optString("key")));
    }

    private LinearLayout readyTile(JSONObject task) {
        LinearLayout tile = vertical();
        android.widget.ImageView image = avatar(task, false);
        tile.addView(image, new LinearLayout.LayoutParams(-1, dp(108)));
        TextView name = text(task.optString("title", "Gallery"), 13, ink, true);
        name.setMaxLines(2); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tile.addView(name, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout footer = horizontal();
        footer.setGravity(Gravity.CENTER_VERTICAL);
        String label = task.optInt("newItems") > 0 ? "+" + task.optInt("newItems") + " new" : task.optBoolean("pinned") ? "Kept ready" : "Ready";
        TextView state = text(label, 11, accent, true);
        state.setSingleLine(true);
        footer.addView(state, new LinearLayout.LayoutParams(0, -2, 1));
        TextView more = action("⋮", () -> taskMenu(task.optString("key")));
        more.setContentDescription("Gallery options");
        footer.addView(more, new LinearLayout.LayoutParams(dp(36), dp(44)));
        tile.addView(footer);
        tile.setOnClickListener(v -> open(task.optString("key")));
        return tile;
    }

    private android.widget.ImageView avatar(JSONObject task, boolean circle) {
        android.widget.ImageView image = new android.widget.ImageView(this);
        image.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(surface);
        mask.setCornerRadius(dp(circle ? 26 : 14));
        image.setBackground(mask);
        image.setClipToOutline(true);
        image.setImageResource(R.drawable.ic_more_account);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        String session = task.optString("session");
        // Use saved artwork only; opening the dashboard never triggers extra provider requests.
        io.execute(() -> {
            BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.restore(getApplicationContext(), session);
            java.io.File result = null;
            if (snapshot != null) for (int i = 0; i < Math.min(100, snapshot.items.size()); i++) {
                result = PreparedGalleryThumbnails.cached(getApplicationContext(), snapshot.items.get(i));
                if (result != null) break;
            }
            final java.io.File file = result;
            runOnUiThread(() -> {
                if (isDestroyed() || !image.isAttachedToWindow()) return;
                if (file != null) {
                    com.bumptech.glide.Glide.with(image).load(file).centerCrop().dontAnimate().into(image);
                    return;
                }
                org.json.JSONArray images = task.optJSONArray("images");
                if (images == null) return;
                org.json.JSONArray urls = task.optJSONArray("urls");
                for (int i = 0; i < images.length(); i++) {
                    String url = images.optString(i);
                    if (!url.startsWith("https://")) continue;
                    String referer = urls == null ? task.optString("profile") : urls.optString(i, task.optString("profile"));
                    com.bumptech.glide.Glide.with(image).load(CreatorAvatarFallback.model(url, referer))
                            .onlyRetrieveFromCache(true).centerCrop().dontAnimate().error(R.drawable.ic_more_account).into(image);
                    break;
                }
            });
        });
        return image;
    }

    private void open(String key) {
        JSONObject current = GalleryIndexWorker.record(this, key);
        if (current != null) GalleryIndexWorker.openGallery(this, current);
    }

    private void taskMenu(String key) {
        JSONObject task = GalleryIndexWorker.record(this, key);
        if (task == null) return;
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        labels.add("Open gallery"); actions.add(() -> open(key));
        labels.add(task.optBoolean("pinned") ? "Stop keeping ready" : "Keep ready");
        actions.add(() -> { GalleryIndexWorker.setPinned(this, key, !task.optBoolean("pinned")); refresh(); });
        if (GalleryIndexWorker.active(task)) {
            labels.add("Stop preparing"); actions.add(() -> { GalleryIndexWorker.cancel(this, task); refresh(); });
        } else {
            boolean ready = "Ready".equals(task.optString("status"));
            labels.add(ready ? "Check for new content" : "Try again");
            actions.add(() -> {
                boolean queued = ready ? GalleryIndexWorker.refresh(this, task) : GalleryIndexWorker.retry(this, task);
                if (!queued) Toast.makeText(this, "Could not prepare gallery", Toast.LENGTH_SHORT).show();
                refresh();
            });
            if (!task.optBoolean("pinned")) {
                labels.add("Remove cache"); actions.add(() -> confirmRemove(key));
            }
        }
        new android.app.AlertDialog.Builder(this).setTitle(task.optString("title", "Gallery"))
                .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .setNegativeButton("Close", null).show();
    }

    private void confirmRemove(String key) {
        new android.app.AlertDialog.Builder(this).setTitle("Remove prepared gallery?")
                .setMessage("Only prepared previews and gallery data are removed. Favorites, history and downloads stay.")
                .setPositiveButton("Remove", (dialog, which) -> io.execute(() -> {
                    boolean removed = GalleryIndexWorker.remove(getApplicationContext(), key);
                    runOnUiThread(() -> { if (!isDestroyed()) {
                        if (!removed) Toast.makeText(this, "Finish active preparations or stop keeping this gallery ready first", Toast.LENGTH_SHORT).show();
                        refresh();
                    }});
                })).setNegativeButton("Cancel", null).show();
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
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 34)), null, mask));
        view.setOnClickListener(v -> click.run());
        view.setFocusable(true);
        ZeroChillMotion.installPressFeedback(view);
        return view;
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static String formatBytes(long value) {
        return value >= SmartCacheStorage.GB ? String.format(Locale.US, "%.2f GB", value / (double) SmartCacheStorage.GB)
                : String.format(Locale.US, "%.1f MB", value / (1024.0 * 1024));
    }
}
