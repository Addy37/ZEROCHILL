package com.webapp.crazyshit;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.webapp.crazyshit.SearchPanel.Scope;
import com.webapp.crazyshit.ZeroChillTypography.Role;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bounded, progressive previews. Source tabs own the full lists and their pagination. */
final class SpotlightResults {
    interface Listener {
        void open(Scope scope, NativeContentItem item);
        void more(Scope scope);
        void retry(String name);
        void actions(Scope scope, NativeContentItem item);
        void collection(MediaCollectionStore.Preview preview);
    }

    static final class Section {
        final String name;
        final Scope scope;
        final List<NativeContentItem> items;
        final boolean pending, failed;
        final List<MediaCollectionStore.Preview> collections;

        Section(String name, Scope scope, List<NativeContentItem> items, boolean pending, boolean failed) {
            this(name, scope, items, pending, failed, Collections.emptyList());
        }

        Section(String name, Scope scope, List<NativeContentItem> items, boolean pending, boolean failed,
                List<MediaCollectionStore.Preview> collections) {
            this.name = name;
            this.scope = scope;
            this.items = items;
            this.pending = pending;
            this.failed = failed;
            this.collections = collections;
        }

        int count() { return items.size() + collections.size(); }
    }

    static final class Hit {
        final Section source;
        final NativeContentItem item;
        final int rank;

        Hit(Section source, NativeContentItem item, int rank) {
            this.source = source;
            this.item = item;
            this.rank = rank;
        }
    }

    static final class Row {
        final String key;
        final Scope scope;
        final List<Hit> hits = new ArrayList<>();
        final List<Hit> categories = new ArrayList<>();
        final List<MediaCollectionStore.Preview> collections = new ArrayList<>();
        int count;

        Row(String key, Scope scope) { this.key = key; this.scope = scope; }

        String label() {
            if (scope == Scope.SHOWS) return "Shows";
            if (scope == Scope.ONLYFAP) return "Creators";
            if (!hits.isEmpty()) return hits.get(0).source.name;
            if (!categories.isEmpty()) return categories.get(0).source.name;
            return "Library";
        }

        boolean samePreviews(Row other) {
            return !key.equals("status") && collections.equals(other.collections)
                    && sameHits(hits, other.hits) && sameHits(categories, other.categories);
        }

        private static boolean sameHits(List<Hit> a, List<Hit> b) {
            if (a.size() != b.size()) return false;
            for (int i = 0; i < a.size(); i++) {
                if (a.get(i).item != b.get(i).item || !a.get(i).source.name.equals(b.get(i).source.name)) return false;
            }
            return true;
        }
    }

    // Keep the highest-ranked previews in provider order for ties, plus a spare for the hero.
    static List<Row> plan(String query, List<Section> sources, Map<NativeContentItem, Integer> scores) {
        Map<Scope, Row> groups = new LinkedHashMap<>();
        SpotlightMatch.Query match = new SpotlightMatch.Query(query);
        Hit best = null;
        for (Section source : sources) {
            if (source.count() == 0) continue;
            Row row = groups.computeIfAbsent(source.scope, s -> new Row(s.name(), s));
            row.count += source.count();
            for (MediaCollectionStore.Preview preview : source.collections) {
                if (row.collections.size() == 2) break;
                row.collections.add(preview);
            }
            for (NativeContentItem item : source.items) {
                int rank = scores.computeIfAbsent(item, it -> match.score(it.title));
                List<Hit> list = item.isCategory() ? row.categories : row.hits;
                int limit = item.isCategory() ? 2 : row.scope == Scope.ONLYFAP ? 6 : 4;
                int index = 0;
                while (index < list.size() && list.get(index).rank <= rank) index++;
                if (index > limit) continue;
                Hit hit = new Hit(source, item, rank);
                if (rank < Integer.MAX_VALUE && (best == null || rank < best.rank)) best = hit;
                list.add(index, hit);
                if (list.size() > limit + 1) list.remove(limit + 1);
            }
        }
        List<Row> rows = new ArrayList<>();
        rows.add(new Row("status", null));
        if (best != null) {
            Row hero = new Row("best", best.source.scope);
            hero.hits.add(best);
            rows.add(hero);
        }
        // Keep compact discovery sections above the taller saved collection cards.
        if (groups.containsKey(Scope.LIBRARY)) groups.put(Scope.LIBRARY, groups.remove(Scope.LIBRARY));
        for (Row row : groups.values()) {
            row.hits.remove(best);
            row.categories.remove(best);
            if (row.hits.size() > (row.scope == Scope.ONLYFAP ? 6 : 4)) row.hits.remove(row.hits.size() - 1);
            if (row.categories.size() > 2) row.categories.remove(2);
            if (!row.hits.isEmpty() || !row.categories.isEmpty() || !row.collections.isEmpty()) rows.add(row);
        }
        return rows;
    }

    private final Activity activity;
    private final Listener listener;
    private final RecyclerView list;
    private final LinearLayoutManager layout;
    private final ResultsAdapter adapter = new ResultsAdapter();
    private final Map<NativeContentItem, Integer> scores = new IdentityHashMap<>();
    private final int accent;
    private List<Row> rows = Collections.emptyList();
    private List<Section> sources = Collections.emptyList();
    private String query = "";
    private Bundle pendingScroll;
    private int creatorX, statusX;

    SpotlightResults(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
        accent = SpotlightChrome.accent(activity);
        list = new RecyclerView(activity);
        layout = new LinearLayoutManager(activity);
        list.setLayoutManager(layout);
        list.setClipToPadding(false);
        list.setPadding(0, dp(4), 0, dp(16));
        list.setItemAnimator(null);
        list.setAdapter(adapter);
    }

    View view() { return list; }

    void clear() {
        query = "";
        pendingScroll = null;
        scores.clear();
        sources = Collections.emptyList();
        int size = rows.size();
        rows = Collections.emptyList();
        if (size > 0) adapter.notifyItemRangeRemoved(0, size);
    }

    void render(String nextQuery, List<Section> sections) {
        boolean changed = !query.equals(nextQuery);
        if (changed) {
            scores.clear();
            creatorX = statusX = 0;
            if (!query.isEmpty()) pendingScroll = null;
        }
        query = nextQuery;
        sources = sections;
        List<Row> previous = rows;
        rows = plan(query, sources, scores);
        DiffUtil.calculateDiff(new DiffUtil.Callback() {
            public int getOldListSize() { return previous.size(); }
            public int getNewListSize() { return rows.size(); }
            public boolean areItemsTheSame(int i, int j) { return previous.get(i).key.equals(rows.get(j).key); }
            public boolean areContentsTheSame(int i, int j) {
                return !changed && previous.get(i).count == rows.get(j).count && previous.get(i).samePreviews(rows.get(j));
            }
            public Object getChangePayload(int i, int j) {
                // New pages may only increase the section count. Keep visible image requests alive.
                return !changed && previous.get(i).samePreviews(rows.get(j)) ? "count" : null;
            }
        }).dispatchUpdatesTo(adapter);
        if (changed) layout.scrollToPositionWithOffset(0, 0);
        if (pendingScroll != null) restoreScroll(pendingScroll);
    }

    Parcelable saveScroll() {
        if (pendingScroll != null) return pendingScroll;
        Bundle state = new Bundle();
        state.putInt("creator", creatorX);
        state.putInt("status", statusX);
        int first = layout.findFirstVisibleItemPosition();
        View anchor = layout.findViewByPosition(first);
        if (first >= 0 && first < rows.size() && anchor != null) {
            state.putString("key", rows.get(first).key);
            state.putInt("offset", anchor.getTop() - list.getPaddingTop());
        }
        return state;
    }

    void restoreScroll(Parcelable parcel) {
        if (!(parcel instanceof Bundle)) return;
        Bundle state = (Bundle) parcel;
        creatorX = state.getInt("creator");
        statusX = state.getInt("status");
        pendingScroll = null;
        String key = state.getString("key");
        if (key == null) return;
        for (int i = 0; i < rows.size(); i++) {
            if (!key.equals(rows.get(i).key)) continue;
            layout.scrollToPositionWithOffset(i, state.getInt("offset"));
            return;
        }
        if (rows.isEmpty() || sources.stream().anyMatch(s -> s.pending)) pendingScroll = state;
    }

    void refresh() {
        for (int i = 0; i < list.getChildCount(); i++) {
            ((Holder) list.getChildViewHolder(list.getChildAt(i))).refresh();
        }
    }

    private final class ResultsAdapter extends RecyclerView.Adapter<Holder> {
        public int getItemCount() { return rows.size(); }

        @NonNull public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            LinearLayout body = column();
            body.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            body.setPadding(dp(14), 0, dp(14), dp(6));
            return new Holder(body);
        }

        public void onBindViewHolder(@NonNull Holder holder, int position, @NonNull List<Object> payloads) {
            if (holder.title != null && payloads.contains("count")) {
                Row row = rows.get(position);
                holder.title.setText(row.label() + "  ·  " + row.count);
            } else onBindViewHolder(holder, position);
        }

        public void onBindViewHolder(@NonNull Holder holder, int position) {
            holder.clear();
            Row row = rows.get(position);
            if ("status".equals(row.key)) status(holder.body);
            else if ("best".equals(row.key)) holder.body.addView(card(holder, row.hits.get(0), true));
            else section(holder, row);
            if (holder.itemView.isAttachedToWindow()) holder.refresh();
        }

        public void onViewAttachedToWindow(@NonNull Holder holder) { holder.refresh(); }
        public void onViewRecycled(@NonNull Holder holder) { holder.clear(); }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        final LinearLayout body;
        final List<Runnable> releases = new ArrayList<>();
        final List<Runnable> favorites = new ArrayList<>();
        TextView title;

        Holder(LinearLayout body) { super(body); this.body = body; }
        void refresh() { for (Runnable action : favorites) action.run(); }
        void clear() {
            for (Runnable action : releases) action.run();
            releases.clear();
            favorites.clear();
            title = null;
            body.removeAllViews();
        }
    }

    private void status(LinearLayout body) {
        LinearLayout strip = line();
        boolean pending = false, failed = false;
        for (Section source : sources) {
            boolean retry = source.failed && !source.pending;
            pending |= source.pending;
            failed |= retry;
            String suffix = retry ? " · Retry" : source.pending ? "…" : "  " + source.count();
            TextView chip = text(source.name + suffix, Role.META, 1);
            chip.setTextColor(retry ? accent : AppearanceTheme.secondaryText(activity));
            chip.setPadding(dp(8), dp(4), dp(8), dp(4));
            chip.setGravity(Gravity.CENTER);
            chip.setContentDescription(retry ? "Retry " + source.name : source.name
                    + (source.pending ? " searching" : ", " + source.count() + " results"));
            if (retry) {
                chip.setBackground(ZeroChillUi.ripple(activity, BrowseUi.rounded(activity,
                        ColorUtils.setAlphaComponent(accent, 28), 12), R.dimen.zc_radius_small));
                chip.setOnClickListener(v -> listener.retry(source.name));
            }
            strip.addView(chip, retry ? 0 : -1, new LinearLayout.LayoutParams(-2, dp(44)));
        }
        body.addView(rail(strip, false));
        if (rows.size() > 1) return;
        if (pending) {
            ProgressBar progress = new ProgressBar(activity);
            ZeroChillUi.styleProgress(progress);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(28), dp(28));
            size.gravity = Gravity.CENTER_HORIZONTAL;
            size.topMargin = dp(32);
            body.addView(progress, size);
        }
        TextView title = text(pending ? "Searching…" : failed ? "Some sources are unavailable"
                : "No matches for “" + query + "”", Role.CONTENT, 3);
        title.setGravity(Gravity.CENTER);
        title.setPadding(dp(12), dp(20), dp(12), dp(8));
        body.addView(title);
        if (!pending) {
            TextView hint = text(failed ? "Tap a source above to retry." : "Try a shorter name or a different spelling.",
                    Role.SUPPORT, 3);
            hint.setGravity(Gravity.CENTER);
            body.addView(hint);
        }
    }

    private HorizontalScrollView rail(LinearLayout content, boolean creators) {
        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(content);
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            if (creators) creatorX = x; else statusX = x;
        });
        scroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                scroll.scrollTo(creators ? creatorX : statusX, 0));
        return scroll;
    }

    private void section(Holder holder, Row row) {
        LinearLayout body = holder.body;
        String label = row.label();
        LinearLayout header = line();
        header.addView(icon(SpotlightChrome.icon(row.scope), accent), dp(19), dp(19));
        holder.title = text(label + "  ·  " + row.count, Role.CONTENT, 2);
        holder.title.setPadding(dp(8), 0, 0, 0);
        header.addView(holder.title, weight());
        TextView more = text("View all  ›", Role.SUPPORT, 1);
        ZeroChillUi.styleIconTarget(more);
        more.setTextColor(accent);
        more.setGravity(Gravity.CENTER);
        more.setPadding(dp(8), 0, dp(4), 0);
        more.setContentDescription("View all " + label);
        more.setOnClickListener(v -> listener.more(row.scope));
        header.addView(more);
        body.addView(header);
        for (MediaCollectionStore.Preview preview : row.collections) {
            LibraryCollectionStack stack = new LibraryCollectionStack(activity, preview, true);
            stack.applyTheme();
            stack.setOnClickListener(v -> listener.collection(preview));
            stack.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> stack.loadArtwork());
            holder.releases.add(stack::release);
            body.addView(stack);
        }
        if (row.scope == Scope.ONLYFAP) {
            LinearLayout creators = line();
            int tileWidth = activity.getResources().getConfiguration().fontScale > 1.2f ? 152 : 136;
            for (Hit hit : row.hits) {
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(tileWidth), -2);
                params.setMarginEnd(dp(9));
                creators.addView(tile(holder, hit, tileWidth), params);
            }
            body.addView(rail(creators, true));
        } else if (row.scope == Scope.EROME || row.scope == Scope.BUNKR_ALBUMS) {
            for (int i = 0; i < row.hits.size(); i += 2) {
                LinearLayout pair = line();
                pair.setGravity(Gravity.TOP);
                pair.addView(tile(holder, row.hits.get(i), 0), weight());
                pair.addView(new View(activity), dp(8), 1);
                pair.addView(i + 1 < row.hits.size() ? tile(holder, row.hits.get(i + 1), 0)
                        : new View(activity), weight());
                addRow(body, pair);
            }
        } else {
            for (Hit hit : row.hits) addRow(body, card(holder, hit, false));
        }
        for (Hit hit : row.categories) addRow(body, card(holder, hit, false));
    }

    private void addRow(LinearLayout body, View child) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(7);
        body.addView(child, params);
    }

    private View card(Holder holder, Hit hit, boolean hero) {
        NativeContentItem item = hit.item;
        boolean portrait = item.isCreator() || item.isSeries();
        LinearLayout card = line();
        interactive(card, hit, hero);
        int inset = dp(hero ? 10 : 6);
        card.setPadding(inset, inset, inset, inset);
        FrameLayout art = artwork(holder, hit);
        int width = hero ? (portrait ? 96 : 124) : item.isCategory() || portrait ? 64 : 108;
        int height = hero ? (portrait ? 132 : 94) : portrait ? 82 : 62;
        boolean album = SpotlightAlbumArt.isAlbum(hit.source.scope, item);
        if (album) {
            android.util.Size size = SpotlightAlbumArt.rowSize(activity, hit.source.scope, item, hero);
            width = size.getWidth();
            height = size.getHeight();
        }
        android.content.res.Configuration config = activity.getResources().getConfiguration();
        if (hero && item.isCreator() && (config.screenWidthDp < 360 || config.fontScale > 1.25f)) {
            width = 80;
            height = 110;
        }
        card.addView(art, dp(width), dp(height));
        LinearLayout info = column();
        info.setPadding(dp(12), dp(2), item.isCreator() ? 0 : dp(4), dp(2));
        if (hero) {
            info.addView(SpotlightChrome.matchLabel(activity));
        }
        TextView title = text(SpotlightMatch.highlight(activity, item.title, query), Role.CONTENT, hero ? 3 : 2);
        if (hero) title.setTextSize(18);
        info.addView(title);
        if (item.isCreator()) {
            info.addView(creatorSource(hit, false));
        } else {
            String type = item.isCategory() ? "Category" : item.isSeries()
                    ? (album ? "Album" : "Series")
                    : item.isImage() ? "Image" : item.isMeme() ? "Meme" : "Video";
            String detail = !item.uploader.isEmpty() && !item.uploader.equalsIgnoreCase(hit.source.name)
                    ? item.uploader : type;
            TextView metadata = text(hit.source.name + "  ·  " + (item.isCategory() ? type : detail), Role.META, 1);
            metadata.setPadding(0, dp(4), 0, 0);
            info.addView(metadata);
        }
        card.addView(info, weight());
        if (item.isCreator()) card.addView(favorite(holder, item), dp(48), dp(48));
        return card;
    }

    private View tile(Holder holder, Hit hit, int portraitWidth) {
        boolean creator = portraitWidth > 0;
        LinearLayout tile = column();
        interactive(tile, hit, false);
        FrameLayout art = artwork(holder, hit);
        tile.addView(art, -1, creator ? dp(Math.round(portraitWidth * 1.28f)) : ViewGroup.LayoutParams.WRAP_CONTENT);
        TextView title = text(SpotlightMatch.highlight(activity, hit.item.title, query), Role.CONTENT, 2);
        title.setTextSize(14);
        title.setPadding(dp(9), dp(8), dp(9), dp(creator ? 0 : 7));
        tile.addView(title);
        if (creator) {
            LinearLayout actions = line();
            actions.addView(creatorSource(hit, true), weight());
            actions.addView(favorite(holder, hit.item), dp(48), dp(48));
            tile.addView(actions);
        } else {
            String description = SpotlightAlbumArt.description(hit.item);
            if (!description.isEmpty()) {
                TextView meta = text(description, Role.META, 1);
                meta.setPadding(dp(9), 0, dp(9), dp(9));
                tile.addView(meta);
            }
        }
        return tile;
    }

    private ImageView favorite(Holder holder, NativeContentItem item) {
        ImageView star = SearchResultFavorites.create(activity);
        holder.favorites.add(() -> SearchResultFavorites.update(star, item));
        star.setOnClickListener(v -> LibrarySaveActions.toggleCreator(activity, item, this::refresh));
        return star;
    }

    private TextView creatorSource(Hit hit, boolean tile) {
        Map<OnlyFapSearchSource, String> profiles = SpotlightCreators.choices(hit.item);
        boolean choose = profiles.size() > 1;
        TextView badge = text(SpotlightCreators.badge(profiles), Role.META, 2);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setTextColor(choose ? accent : AppearanceTheme.secondaryText(activity));
        badge.setPadding(tile ? dp(9) : 0, 0, 0, 0);
        badge.setMinHeight(dp(44));
        if (choose) {
            badge.setBackground(ZeroChillUi.ripple(activity, null, R.dimen.zc_radius_small));
            badge.setContentDescription("Choose source for " + hit.item.title);
            badge.setOnClickListener(v -> SpotlightCreators.showSources(activity, hit.item,
                    selected -> listener.open(hit.source.scope, selected)));
        }
        return badge;
    }

    private void interactive(LinearLayout view, Hit hit, boolean featured) {
        view.setBackground(SpotlightChrome.resultSurface(activity, featured));
        view.setClipToOutline(true);
        view.setForeground(ZeroChillUi.ripple(activity, null, R.dimen.zc_radius_medium));
        view.setFocusable(true);
        view.setContentDescription(hit.item.title);
        view.setOnClickListener(v -> listener.open(hit.source.scope, hit.item));
        view.setOnLongClickListener(v -> {
            listener.actions(hit.source.scope, hit.item);
            return true;
        });
    }

    private FrameLayout artwork(Holder holder, Hit hit) {
        NativeContentItem item = hit.item;
        boolean album = SpotlightAlbumArt.isAlbum(hit.source.scope, item);
        boolean pair = album && (hit.source.scope == Scope.BUNKR_ALBUMS || hit.source.scope == Scope.EROME);
        FrameLayout frame = pair ? SpotlightAlbumArt.tile(activity, SpotlightAlbumArt.ratio(hit.source.scope, item))
                : new FrameLayout(activity);
        if (!album) {
            frame.setBackground(BrowseUi.rounded(activity, AppearanceTheme.raised(activity), 10));
            frame.setClipToOutline(true);
        }
        frame.addView(icon(SpotlightChrome.icon(hit.source.scope), AppearanceTheme.mutedText(activity)),
                new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        ImageView image = album ? new SpotlightAlbumArt.Cover(activity) : new ImageView(activity);
        image.setScaleType(album ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
        image.setTag(R.id.shows_watch_source_page, item);
        frame.addView(image, -1, -1);
        if (item.isCreator()) {
            CreatorCoverArtwork.bind(image, CreatorCoverArtwork.singleGroup(item),
                    CreatorCoverArtwork.localOverride(activity, item), false, false, "creator-search-preview",
                    () -> image.getTag(R.id.shows_watch_source_page) == item, null);
            holder.releases.add(() -> CreatorCoverArtwork.cancel(image));
        } else {
            thumbnail(image, item);
            holder.releases.add(() -> {
                image.setTag(R.id.shows_watch_source_page, null);
                EmbeddedBrowseArtwork.cancel(image);
                Glide.with(image).clear(image);
            });
        }
        if (!item.isCreator()) {
            String duration = GalleryDuration.label(item);
            if (!duration.isEmpty()) {
                TextView label = text(duration, Role.MICRO, 1);
                label.setTextColor(Color.WHITE);
                label.setPadding(dp(6), dp(2), dp(6), dp(2));
                label.setBackground(BrowseUi.rounded(activity, 0xC0000000, 6));
                FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
                size.bottomMargin = dp(4);
                size.setMarginEnd(dp(4));
                frame.addView(label, size);
            }
        }
        return frame;
    }

    private void thumbnail(ImageView image, NativeContentItem item) {
        if (image.getTag(R.id.shows_watch_source_page) != item) return;
        boolean bundled = (item.isCategory() || item.isSeries()) && !item.imageUrl.startsWith("file://");
        if (bundled && EmbeddedBrowseArtwork.deferUntilLoaded(image, null, () -> thumbnail(image, item))) return;
        byte[] embedded = bundled ? EmbeddedBrowseArtwork.get(item.url) : null;
        Object model;
        if (embedded != null && embedded.length > 512) model = embedded;
        else if (item.imageUrl.startsWith("file://")) model = item.imageUrl;
        else if (item.imageUrl.isEmpty() || WikiFeetRepository.isRetiredItem(item)) return;
        else model = GlobalSearchAdapter.withSiteHeaders(item.imageUrl, GlobalSearchAdapter.imageReferer(item));
        // Glide follows the ImageView scale type for both the decode and display.
        Glide.with(image).load(model).dontAnimate()
                .transition(SharedArtworkReveal.artwork("spotlight", item.url, false)).into(image);
    }

    private ImageView icon(int resource, int tint) {
        ImageView image = new ImageView(activity);
        image.setImageResource(resource);
        image.setColorFilter(tint);
        return image;
    }

    private TextView text(CharSequence label, Role role, int lines) {
        TextView view = new TextView(activity);
        ZeroChillTypography.apply(view, role);
        view.setMaxLines(lines);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setText(label);
        return view;
    }

    private int dp(int value) { return BrowseUi.dp(activity, value); }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private LinearLayout line() {
        LinearLayout line = new LinearLayout(activity);
        line.setGravity(Gravity.CENTER_VERTICAL);
        return line;
    }

    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1f); }
}
