package com.webapp.crazyshit;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Local saved media. Filtering never calls providers or changes membership of a list. */
public final class LibraryMediaActivity extends Activity {
    private static final String[] MODES = {"Masonry", "Grid", "Immersive"};
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<LibraryMedia.Entry> visible = new ArrayList<>();
    private List<LibraryMedia.Entry> all = Collections.emptyList();
    private final List<TextView> filters = new ArrayList<>();
    private final Cards cards = new Cards();
    private Future<?> filtering;
    private RenderedThumbnailResolver thumbnails;
    private final java.util.Map<String, String> resolved = new java.util.HashMap<>();
    private final java.util.Set<String> requested = new java.util.HashSet<>();
    private int type, source, mode, generation;
    private String owner = "";
    private boolean ready;
    private RecyclerView grid;
    private TextView summary, origin, layout, status;
    private ZeroChillEditText input;
    private LibraryDestinationChrome.SearchController search;
    private final SharedPreferences.OnSharedPreferenceChangeListener session = (prefs, key) -> runOnUiThread(() -> {
        if (!owner.equals(ZeroChillSessionStore.currentUserId(this)) && !isFinishing()) {
            generation++;
            grid.setVisibility(View.INVISIBLE);
            finish();
        }
    });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LibraryDestinationChrome.prepareWindow(this);
        LibraryPrivacy.protectDestination(this);
        owner = ZeroChillSessionStore.currentUserId(this);
        type = state == null ? getIntent().getIntExtra("type", 0) : state.getInt("type");
        source = state == null ? 0 : state.getInt("source");
        mode = getSharedPreferences("app_prefs", 0).getInt("library_media_layout", 0);
        if (mode < 0 || mode >= MODES.length) mode = 0;
        LinearLayout root = BrowseUi.screen(this);
        LinearLayout header = new LinearLayout(this);
        header.addView(LibraryDestinationChrome.iconAction(this, R.drawable.ic_player_back,
                "Back", false, v -> finish()), new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = BrowseUi.text(this, "Your Media", 24, AppearanceTheme.primaryText(this));
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LibraryDestinationChrome.attachHeader(root, header, title);
        input = new ZeroChillEditText(this);
        input.setHint("Search your media");
        search = LibraryDestinationChrome.attachInlineSearch(this, header, title, input);
        if (state != null) input.setText(state.getString("query", ""));
        search.restore(state);
        input.addTextChangedListener(BrowseUi.onText(value -> filter(true)));

        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(dp(12), 0, dp(12), 0);
        strip.addView(chips);
        for (String name : LibraryMedia.TYPES) {
            int index = filters.size();
            TextView chip = button(name);
            chip.setPadding(dp(16), dp(9), dp(16), dp(9));
            chip.setOnClickListener(v -> { type = index; filter(true); });
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, -2);
            size.setMargins(dp(3), dp(3), dp(3), dp(3));
            chips.addView(chip, size);
            filters.add(chip);
        }
        root.addView(strip, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout tools = new LinearLayout(this);
        tools.setPadding(dp(14), 0, dp(14), 0);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        origin = button("");
        origin.setOnClickListener(v -> menu(v, LibraryMedia.SOURCES, source, index -> {
            source = index;
            filter(true);
        }));
        tools.addView(origin);
        summary = BrowseUi.text(this, "", 12, AppearanceTheme.secondaryText(this));
        summary.setGravity(Gravity.CENTER);
        tools.addView(summary, new LinearLayout.LayoutParams(0, -2, 1));
        layout = button("");
        layout.setOnClickListener(v -> menu(v, MODES, mode, this::setMode));
        tools.addView(layout);
        root.addView(tools, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout panel = new FrameLayout(this);
        grid = new RecyclerView(this);
        grid.setItemAnimator(null);
        thumbnails = new RenderedThumbnailResolver(this, (page, art) -> {
            if (isDestroyed() || isFinishing() || art == null || art.isEmpty()) return;
            resolved.put(page, art);
            for (int i = 0; i < grid.getChildCount(); i++) {
                Holder holder = (Holder) grid.getChildViewHolder(grid.getChildAt(i));
                if (page.equals(holder.image.getTag())) holder.showArt(art, page);
            }
        }, false);
        grid.setPadding(dp(8), 0, dp(8), dp(24));
        grid.setClipToPadding(false);
        grid.setAdapter(cards);
        cards.setStateRestorationPolicy(RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        grid.setId(R.id.library_media_grid);
        panel.addView(grid, new FrameLayout.LayoutParams(-1, -1));
        setMode(mode);
        status = BrowseUi.text(this, "Loading your media…", 16, AppearanceTheme.secondaryText(this));
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(24), dp(24), dp(24), dp(24));
        panel.addView(status, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        root.addView(panel, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        updateControls();
        ZeroChillSessionStore.preferences(this).registerOnSharedPreferenceChangeListener(session);
    }

    private int dp(int value) { return BrowseUi.dp(this, value); }

    private TextView button(String name) {
        TextView view = BrowseUi.text(this, name, 14, AppearanceTheme.accent(this));
        view.setMinimumHeight(dp(44));
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(4), 0, dp(4), 0);
        ZeroChillMotion.installPressFeedback(view);
        return view;
    }

    private void menu(View anchor, String[] names, int selected, java.util.function.IntConsumer action) {
        ZeroChillMenu menu = new ZeroChillMenu(this, anchor);
        for (int i = 0; i < names.length; i++)
            menu.getMenu().add(0, i + 1, i, names[i]).setCheckable(true).setChecked(i == selected);
        menu.setOnMenuItemClickListener(item -> { action.accept(item.getItemId() - 1); return true; });
        menu.show();
    }

    private void setMode(int index) {
        int first = grid.getChildCount() == 0 ? 0 : grid.getChildAdapterPosition(grid.getChildAt(0));
        if (index != mode) {
            getSharedPreferences("app_prefs", 0).edit().putInt("library_media_layout", index).apply();
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.LIBRARY, ZeroChillDiagnostics.Event.MODE_CHANGED, index);
        }
        mode = index;
        boolean wide = getResources().getConfiguration().screenWidthDp >= 600;
        int columns = mode == 2 ? 1 : mode == 1 ? (wide ? 5 : 3) : (wide ? 3 : 2);
        grid.setLayoutManager(new StaggeredGridLayoutManager(columns, RecyclerView.VERTICAL));
        cards.notifyDataSetChanged();
        if (first > 0) grid.scrollToPosition(first);
        layout.setText(MODES[index] + " ▾");
        layout.setContentDescription("Change layout, " + MODES[index]);
    }

    private void updateControls() {
        for (int i = 0; i < filters.size(); ++i) {
            TextView chip = filters.get(i);
            chip.setSelected(type == i);
            chip.setTextColor(type == i ? AppearanceTheme.onAccent(this) : AppearanceTheme.primaryText(this));
            chip.setBackground(BrowseUi.rounded(this, type == i ? AppearanceTheme.accent(this) : 0xff171a23, 22));
        }
        origin.setText(LibraryMedia.SOURCES[source] + " ▾");
        origin.setContentDescription("Filter by source, " + LibraryMedia.SOURCES[source]);
    }

    @Override protected void onResume() {
        super.onResume();
        thumbnails.setActive(true);
        load();
    }

    @Override protected void onPause() {
        thumbnails.setActive(false);
        super.onPause();
    }

    private void load() {
        int token = ++generation;
        ready = false;
        if (visible.isEmpty()) status.setText("Loading your media…");
        status.setOnClickListener(null);
        worker.execute(() -> {
            try {
                List<LibraryMedia.Entry> items = LibraryMedia.load(this, owner);
                runOnUiThread(() -> {
                    if (!current(token)) return;
                    all = items;
                    ready = true;
                    filter(false);
                });
            } catch (RuntimeException error) {
                ZeroChillDiagnostics.failure(ZeroChillDiagnostics.Area.LIBRARY, SmartCacheDiagnostics.Provider.LOCAL,
                        SmartCacheDiagnostics.Stage.STORAGE, error);
                runOnUiThread(() -> {
                    if (!current(token)) return;
                    status.setVisibility(View.VISIBLE);
                    status.setText("Couldn’t load your media. Tap to retry.");
                    status.setOnClickListener(v -> load());
                });
            }
        });
    }

    private boolean current(int token) {
        return token == generation && !isFinishing() && !isDestroyed()
                && owner.equals(ZeroChillSessionStore.currentUserId(this));
    }

    private void filter(boolean reset) {
        updateControls();
        if (!ready) return;
        int token = ++generation, selected = type, origin = source;
        String query = input.getText().toString().trim();
        List<LibraryMedia.Entry> rows = all;
        if (filtering != null) filtering.cancel(true);
        filtering = worker.submit(() -> {
            List<LibraryMedia.Entry> result = new ArrayList<>();
            for (LibraryMedia.Entry row : rows) {
                if (Thread.interrupted()) return;
                if (row.matches(selected, origin, query)) result.add(row);
            }
            runOnUiThread(() -> {
                if (!current(token)) return;
                visible.clear();
                visible.addAll(result);
                cards.notifyDataSetChanged();
                if (reset && !visible.isEmpty()) grid.scrollToPosition(0);
                summary.setText(result.size() + (result.size() == 1 ? " item" : " items"));
                status.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
                status.setText(rows.isEmpty() ? "Save, like or download media to see it here."
                        : "No matches. Tap to clear filters.");
                status.setOnClickListener(rows.isEmpty() ? null : v -> {
                    type = source = 0;
                    input.setText("");
                });
            });
        });
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        search.save(state);
        state.putString("query", input.getText().toString());
        state.putInt("type", type);
        state.putInt("source", source);
    }

    @Override public void onBackPressed() {
        if (!search.close()) super.onBackPressed();
    }

    @Override protected void onDestroy() {
        generation++;
        ZeroChillSessionStore.preferences(this).unregisterOnSharedPreferenceChangeListener(session);
        thumbnails.close();
        worker.shutdownNow();
        super.onDestroy();
    }

    private final class Cards extends RecyclerView.Adapter<Holder> {
        @Override public int getItemCount() { return visible.size(); }
        @Override public Holder onCreateViewHolder(ViewGroup parent, int type) { return new Holder(new Poster()); }
        @Override public void onBindViewHolder(Holder holder, int index) { holder.bind(visible.get(index)); }
        @Override public void onViewRecycled(Holder holder) { Glide.with(holder.image).clear(holder.image); }
    }

    private final class Poster extends FrameLayout {
        float ratio = .75f;
        Poster() {
            super(LibraryMediaActivity.this);
            setBackground(BrowseUi.rounded(getContext(), 0xff19202e, 12));
            setClipToOutline(true);
            StaggeredGridLayoutManager.LayoutParams size = new StaggeredGridLayoutManager.LayoutParams(-1, -2);
            size.setMargins(dp(4), dp(4), dp(4), dp(4));
            setLayoutParams(size);
            ZeroChillMotion.installPressFeedback(this);
        }
        @Override protected void onMeasure(int w, int h) {
            int height = Math.round(MeasureSpec.getSize(w) / ratio);
            int max = (int) (getResources().getDisplayMetrics().heightPixels * .8);
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(Math.min(max, Math.max(dp(124), height)), MeasureSpec.EXACTLY));
        }
    }

    private final class Holder extends RecyclerView.ViewHolder {
        final Poster poster;
        final ImageView image;
        final TextView badge, title;
        final android.widget.ProgressBar progress;
        Holder(Poster poster) {
            super(poster);
            this.poster = poster;
            image = new ImageView(LibraryMediaActivity.this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            poster.addView(image, new FrameLayout.LayoutParams(-1, -1));
            View shade = new View(LibraryMediaActivity.this);
            shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x00000000, 0x06000000, 0xe9000000}));
            poster.addView(shade, new FrameLayout.LayoutParams(-1, -1));
            badge = BrowseUi.text(LibraryMediaActivity.this, "", 11, 0xffffffff);
            badge.setBackground(BrowseUi.rounded(LibraryMediaActivity.this, 0xbf06090e, 10));
            badge.setPadding(dp(7), dp(4), dp(7), dp(4));
            FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            corner.setMargins(dp(7), dp(7), dp(7), 0);
            poster.addView(badge, corner);
            title = LibraryDestinationChrome.mediaCaption(LibraryMediaActivity.this, "");
            title.setMinLines(1);
            title.setTextColor(0xffffffff);
            title.setShadowLayer(4, 0, 1, 0xff000000);
            FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
            bottom.setMargins(dp(10), 0, dp(10), dp(12));
            poster.addView(title, bottom);
            progress = new android.widget.ProgressBar(LibraryMediaActivity.this, null, android.R.attr.progressBarStyleHorizontal);
            progress.setProgressTintList(android.content.res.ColorStateList.valueOf(AppearanceTheme.accent(LibraryMediaActivity.this)));
            poster.addView(progress, new FrameLayout.LayoutParams(-1, dp(5), Gravity.BOTTOM));
        }

        void bind(LibraryMedia.Entry row) {
            NativeContentItem item = row.item;
            float hint = item.aspectRatioHint > 0 ? item.aspectRatioHint :
                    "Shows".equals(row.source) ? 1.5f : row.photo() ? .8f : .68f;
            poster.ratio = mode == 1 ? .75f : Math.max(.58f, Math.min(1.78f, hint));
            poster.requestLayout();
            title.setText(OnlyFapVideoMetadata.displayTitle(item));
            title.setTextSize(mode == 2 ? 19 : mode == 1 ? 13 : 15);
            badge.setText(row.label());
            progress.setVisibility(row.duration > 0 && row.position > 0 ? View.VISIBLE : View.GONE);
            progress.setProgress((int) (100 * row.position / Math.max(1, row.duration)));
            poster.setContentDescription(title.getText() + ", " + row.label());
            poster.setOnClickListener(v -> row.open(LibraryMediaActivity.this));
            poster.setOnLongClickListener(null);
            if (!item.url.isEmpty()) ShitTokShareSheet.attach(poster, () -> item);
            Glide.with(image).clear(image);
            image.setImageDrawable(null);
            image.setTag(item.url);
            String art = row.artwork();
            if (art.isEmpty() && !row.retired()) art = resolved.getOrDefault(item.url, "");
            if (!art.isEmpty()) {
                String referer = WikiFeetRepository.imageReferer(item);
                showArt(art, referer.isEmpty() ? item.url : referer);
            } else if (!row.retired() && !item.url.isEmpty() && requested.add(item.url)) {
                thumbnails.request(item.url);
            }
        }

        void showArt(String art, String referer) {
            var request = Glide.with(image).load(LibraryHubView.remoteImage(art, referer)).dontAnimate();
            boolean full = mode == 2;
            image.setScaleType(full ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
            if (full) request.fitCenter().into(image);
            else request.centerCrop().into(image);
        }
    }
}
