package com.webapp.crazyshit;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Mixed native search results for videos, Series, Categories and the local Library. */
final class GlobalSearchAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    interface Listener {
        void onOpen(NativeContentItem item);
    }

    static final int SOURCE_REMOTE = 0;
    static final int SOURCE_LIBRARY = 1;
    static final int SOURCE_ALBUM = 2;
    static final int ALBUM_ROW_HEIGHT_DP = 136;

    private static final int TYPE_SECTION = 0;
    private static final int TYPE_RESULT = 1;
    private static final int TYPE_CARD = 2;
    private static final int TYPE_COLLECTION = 3;
    private static final String QUERY_PAYLOAD = "query";
    private static final String SITE = "https://crazyshit.com/";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";

    static final class Entry {
        final boolean section;
        final String sectionTitle;
        final NativeContentItem item;
        final int source;
        final String provider;
        final MediaCollectionStore.Preview collection;
        final View.OnClickListener openCollection;

        private Entry(boolean section, String sectionTitle, NativeContentItem item, int source, String provider,
                      MediaCollectionStore.Preview collection, View.OnClickListener openCollection) {
            this.collection = collection;
            this.openCollection = openCollection;
            this.section = section;
            this.sectionTitle = sectionTitle == null ? "" : sectionTitle;
            this.item = item;
            this.source = source;
            this.provider = provider == null ? "" : provider;
        }

        static final Entry NO_MATCH = section("Nothing found");

        static Entry section(String title) {
            return new Entry(true, title, null, SOURCE_REMOTE, "", null, null);
        }

        static Entry collection(MediaCollectionStore.Preview collection, View.OnClickListener open) {
            return new Entry(false, "", null, SOURCE_LIBRARY, "", collection, open);
        }

        static Entry item(NativeContentItem item, int source) {
            return item(item, source, "");
        }

        static Entry item(NativeContentItem item, int source, String provider) {
            return new Entry(false, "", item, source, provider, null, null);
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    private final Listener listener;
    private final SearchResultFades fades = new SearchResultFades();
    private SearchCardStyle style = SearchCardStyle.LIST;
    private String query = "";
    private int featuredPosition = RecyclerView.NO_POSITION;
    private SearchPanel.Scope scope = SearchPanel.Scope.SHOWS;

    void setScope(SearchPanel.Scope scope) { this.scope = scope; }

    // Keep the provider's result order and full scroll range. Never promote a random fallback
    // or call an unrelated first result a match.
    private int lead(List<Entry> ordered) {
        for (int i = 0; i < ordered.size(); i++) {
            Entry entry = ordered.get(i);
            if (entry == Entry.NO_MATCH) break;
            if (entry.item != null)
                return SpotlightChrome.best(query, entry.item) ? i : RecyclerView.NO_POSITION;
        }
        return RecyclerView.NO_POSITION;
    }

    private final List<String> sectionOrder = new ArrayList<>();
    private final Map<String, List<String>> itemOrder = new java.util.LinkedHashMap<>();
    void resetOrder() { sectionOrder.clear(); itemOrder.clear(); }
    void resetEntrance() {
        fades.reset();
        resetOrder();
        if (showsResults) failedDirectThumbnails.clear();
    }

    void setStyle(SearchCardStyle next) {
        SearchCardStyle value = next == null ? SearchCardStyle.LIST : next;
        if (style == value) return;
        style = value;
        notifyDataSetChanged();
    }

    void setQuery(String next) {
        String value = next == null ? "" : next.trim();
        if (query.equals(value)) return;
        query = value;
        featuredPosition = lead(entries);
        // Incremental results can retain identical rows for two different searches.
        if (!entries.isEmpty()) notifyItemRangeChanged(0, entries.size(), QUERY_PAYLOAD);
    }

    boolean isFullSpan(int position) {
        return position >= 0 && position < entries.size() && (entries.get(position).section || entries.get(position).collection != null);
    }

    void saveOrder(android.os.Bundle state) {
        state.putStringArrayList("search.sections", new ArrayList<>(sectionOrder));
        android.os.Bundle groups = new android.os.Bundle();
        for (Map.Entry<String, List<String>> entry : itemOrder.entrySet())
            groups.putStringArrayList(entry.getKey(), new ArrayList<>(entry.getValue()));
        state.putBundle("search.items", groups);
    }

    void restoreOrder(android.os.Bundle state) {
        resetOrder();
        ArrayList<String> sections = state.getStringArrayList("search.sections");
        if (sections != null) sectionOrder.addAll(sections);
        android.os.Bundle groups = state.getBundle("search.items");
        if (groups != null) for (String key : groups.keySet()) {
            ArrayList<String> items = groups.getStringArrayList(key);
            if (items != null) itemOrder.put(key, new ArrayList<>(items));
        }
    }

    private List<Entry> stableOrder(List<Entry> next) {
        Map<String, Entry> headings = new java.util.LinkedHashMap<>();
        Map<String, Map<String, Entry>> groups = new java.util.LinkedHashMap<>();
        String section = "";
        for (Entry entry : next) {
            if (entry.section) {
                section = sectionKey(entry);
                headings.put(section, entry);
                groups.putIfAbsent(section, new java.util.LinkedHashMap<>());
                if (!sectionOrder.contains(section)) sectionOrder.add(section);
            } else {
                groups.computeIfAbsent(section, k -> new java.util.LinkedHashMap<>()).put(itemKey(entry), entry);
                if (!sectionOrder.contains(section)) sectionOrder.add(section);
            }
        }
        ArrayList<Entry> ordered = new ArrayList<>();
        for (String key : sectionOrder) {
            Map<String, Entry> group = groups.get(key);
            if (group == null) continue;
            if (headings.containsKey(key)) ordered.add(headings.get(key));
            List<String> identities = itemOrder.computeIfAbsent(key, k -> new ArrayList<>());
            for (String identity : group.keySet()) if (!identities.contains(identity)) identities.add(identity);
            for (String identity : identities) if (group.containsKey(identity)) ordered.add(group.get(identity));
        }
        return ordered;
    }

    private static String itemKey(Entry entry) {
        if (entry.collection != null) return "collection:" + entry.collection.group.id;
        return entry.item.kind + ":" + entry.source + ":" + (entry.item.isCreator()
                ? OnlyFapCreatorResults.key(entry.item) : entry.item.url);
    }
    private final Map<String, String> resolvedThumbnails = new HashMap<>();
    private final Map<String, Float> naturalAspects = new HashMap<>();
    private final Set<String> requestedThumbnails = new HashSet<>();
    private final Set<String> failedDirectThumbnails = new HashSet<>();
    private final Map<String, RenderedThumbnailResolver> thumbnailJobs = new HashMap<>();
    private RenderedThumbnailResolver[] thumbnailResolvers;
    private Context appContext;
    private int resolverCursor;

    GlobalSearchAdapter(Listener listener) {
        this.listener = listener;
        setHasStableIds(true);
    }

    void replace(List<Entry> next) {
        replace(next, false);
    }

    private boolean showsResults;

    void replace(List<Entry> next, boolean shows) {
        boolean presentationChanged = showsResults != shows;
        showsResults = shows;
        List<Entry> old = new ArrayList<>(entries);
        List<Entry> incoming = next == null ? new ArrayList<>() : next;
        List<Entry> ordered = shows ? incoming : stableOrder(incoming);
        int previousLead = featuredPosition;
        featuredPosition = lead(ordered);
        androidx.recyclerview.widget.DiffUtil.DiffResult diff = androidx.recyclerview.widget.DiffUtil.calculateDiff(
                new androidx.recyclerview.widget.DiffUtil.Callback() {
                    public int getOldListSize() { return old.size(); }
                    public int getNewListSize() { return ordered.size(); }
                    public boolean areItemsTheSame(int a, int b) {
                        Entry x = old.get(a), y = ordered.get(b);
                        if (x.section != y.section) return false;
                        if (x.section) return sectionKey(x).equals(sectionKey(y));
                        return itemKey(x).equals(itemKey(y));
                    }
                    public boolean areContentsTheSame(int a, int b) {
                        if (presentationChanged || (a == previousLead) != (b == featuredPosition)) return false;
                        Entry x = old.get(a), y = ordered.get(b);
                        if (x.section) return x.sectionTitle.equals(y.sectionTitle);
                        if (x.collection != null) return x.collection == y.collection;
                        return x.provider.equals(y.provider) && x.item.url.equals(y.item.url) && x.item.searchQuery.equals(y.item.searchQuery)
                                && x.item.title.equals(y.item.title) && x.item.imageUrl.equals(y.item.imageUrl)
                                && x.item.views.equals(y.item.views) && x.item.uploader.equals(y.item.uploader)
                                && x.item.comments.equals(y.item.comments) && x.item.description.equals(y.item.description);
                    }
                });
        entries.clear();
        entries.addAll(ordered);
        diff.dispatchUpdatesTo(this);
        preloadDirectThumbnails();
    }

    private static String sectionKey(Entry entry) {
        return entry.sectionTitle.replaceFirst("\\s+•\\s+\\d+$", "");
    }

    void close() {
        if (thumbnailResolvers != null) {
            for (RenderedThumbnailResolver resolver : thumbnailResolvers) {
                if (resolver != null) resolver.close();
            }
        }
        thumbnailResolvers = null;
        appContext = null;
        requestedThumbnails.clear();
        failedDirectThumbnails.clear();
        thumbnailJobs.clear();
    }

    @Override
    public long getItemId(int position) {
        Entry entry = entries.get(position);
        if (entry.section) return ("section:" + sectionKey(entry)).hashCode();
        return itemKey(entry).hashCode();
    }

    @Override
    public int getItemViewType(int position) {
        if (entries.get(position).section) return TYPE_SECTION;
        if (entries.get(position).collection != null) return TYPE_COLLECTION;
        return style == SearchCardStyle.LIST ? TYPE_RESULT : TYPE_CARD;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Context context = parent.getContext();
        if (viewType == TYPE_COLLECTION) return new CollectionHolder(new FrameLayout(context));
        if (viewType == TYPE_SECTION) {
            TextView title = new TextView(context);
            title.setGravity(Gravity.CENTER_VERTICAL);
            title.setPadding(dp(parent, 14), dp(parent, 6), dp(parent, 14), dp(parent, 6));
            title.setMinimumHeight(dp(parent, 46));
            title.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
            return new SectionHolder(title);
        }
        if (viewType == TYPE_CARD) return createCard(parent);

        MaterialCardView card = new MaterialCardView(context);
        LinearLayout row = new LinearLayout(context);
        SpotlightChrome.cardRow(card, row);
        card.addView(row, new MaterialCardView.LayoutParams(-1, -2));

        FrameLayout art = new FrameLayout(context);
        row.addView(art, new LinearLayout.LayoutParams(-2, -2));
        ImageView image = new SpotlightAlbumArt.Cover(context);
        image.setBackground(BrowseUi.rounded(context, AppearanceTheme.raised(context), 10));
        art.addView(image, new FrameLayout.LayoutParams(dp(parent, 108), dp(parent, 62)));
        TextView duration = BrowseUi.text(context, "", 11, Color.WHITE);
        duration.setBackground(BrowseUi.rounded(context, 0xCC000000, 6));
        duration.setPadding(dp(parent, 5), dp(parent, 2), dp(parent, 5), dp(parent, 2));
        duration.setSingleLine();
        FrameLayout.LayoutParams clock = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        clock.setMarginEnd(dp(parent, 4));
        clock.bottomMargin = dp(parent, 4);
        art.addView(duration, clock);
        ImageView favorite = SearchResultFavorites.create(context);
        LinearLayout text = new LinearLayout(context);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setGravity(Gravity.CENTER_VERTICAL);
        text.setPaddingRelative(dp(parent, 12), dp(parent, 2), dp(parent, 4), dp(parent, 2));
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView match = SpotlightChrome.matchLabel(context);
        text.addView(match);
        TextView title = new TextView(context);
        ZeroChillTypography.apply(title, ZeroChillTypography.Role.CONTENT);
        title.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView provider = new TextView(context);
        ZeroChillTypography.apply(provider, ZeroChillTypography.Role.META);
        provider.setTextColor(AppearanceTheme.secondaryText(context));
        provider.setCompoundDrawablePadding(dp(parent, 5));
        provider.setPadding(0, dp(parent, 4), 0, 0);
        provider.setMaxLines(2);
        provider.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(provider, new LinearLayout.LayoutParams(-1, -2));
        TextView meta = new TextView(context);
        ZeroChillTypography.apply(meta, ZeroChillTypography.Role.META);
        meta.setPadding(0, dp(parent, 4), 0, 0);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(meta, new LinearLayout.LayoutParams(-1, -2));
        row.addView(favorite, new LinearLayout.LayoutParams(dp(parent, 48), dp(parent, 48)));
        return new ResultHolder(card, row, image, match, title, meta, favorite, provider, duration);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        bind(holder, position);
    }

    @Override
    public void onBindViewHolder(
            @NonNull RecyclerView.ViewHolder holder,
            int position,
            @NonNull List<Object> payloads
    ) {
        Entry entry = entries.get(position);
        if (payloads.isEmpty() || !payloads.contains(QUERY_PAYLOAD) && !payloads.contains("thumbnail")) {
            bind(holder, position);
            return;
        }
        if (entry.item == null) return;
        boolean row = holder instanceof ResultHolder;
        if (payloads.contains(QUERY_PAYLOAD)) {
            if (row && (((ResultHolder) holder).match.getVisibility() == View.VISIBLE)
                    != (position == featuredPosition)) {
                bind(holder, position);
                return;
            }
            TextView title = row ? ((ResultHolder) holder).title : ((CardHolder) holder).title;
            title.setText(SpotlightMatch.highlight(title.getContext(), entry.item.title, query));
        }
        if (payloads.contains("thumbnail")) {
            loadImage(row ? ((ResultHolder) holder).image : ((CardHolder) holder).image, entry.item);
        }
    }

    private RecyclerView.ViewHolder createCard(ViewGroup parent) {
        Context context = parent.getContext();
        MaterialCardView card = new MaterialCardView(context);
        card.setCardBackgroundColor(Color.TRANSPARENT);
        card.setTag(R.id.zerochill_surface_styled, true);
        card.setCardElevation(0f);
        card.setRadius(dp(parent, 16));
        card.setStrokeWidth(0);
        card.setClickable(true);
        card.setFocusable(true);
        ZeroChillMotion.installPressFeedback(card);
        RecyclerView.LayoutParams cardParams = new RecyclerView.LayoutParams(-1, -2);
        card.setLayoutParams(cardParams);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        card.addView(column, new MaterialCardView.LayoutParams(-1, -2));

        FrameLayout art = new FrameLayout(context);
        RatioImage image = new RatioImage(context);
        image.setRatio(style.widthOverHeight());
        image.setScaleType(style.thumbnailScale());
        image.setBackgroundColor(Color.rgb(20, 20, 23));
        art.addView(image, new FrameLayout.LayoutParams(-1, -2));
        TextView provider = providerLabel(parent);
        FrameLayout.LayoutParams mark = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        mark.setMargins(dp(parent, 7), dp(parent, 7), dp(parent, 7), 0);
        art.addView(provider, mark);
        TextView duration = new TextView(context);
        duration.setTextColor(Color.WHITE);
        duration.setTextSize(11f);
        duration.setTypeface(null, android.graphics.Typeface.BOLD);
        duration.setPadding(dp(parent, 6), dp(parent, 2), dp(parent, 6), dp(parent, 2));
        duration.setBackground(BrowseUi.rounded(context, 0xCC000000, 8));
        duration.setVisibility(View.GONE);
        FrameLayout.LayoutParams durationParams = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        durationParams.setMargins(dp(parent, 8), dp(parent, 8), dp(parent, 8), dp(parent, 8));
        art.addView(duration, durationParams);
        column.addView(art, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout copy = new LinearLayout(context);
        copy.setOrientation(LinearLayout.HORIZONTAL);
        copy.setGravity(Gravity.CENTER_VERTICAL);
        copy.setPadding(dp(parent, 6), dp(parent, 7), dp(parent, 4), dp(parent, 10));
        TextView title = new TextView(context);
        title.setTextColor(Color.WHITE);
        title.setTextSize(14f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView meta = new TextView(context);
        meta.setTextColor(AppearanceTheme.secondaryText(context));
        meta.setTextSize(12f);
        meta.setMaxLines(2);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
        metaParams.topMargin = dp(parent, 2);
        words.addView(meta, metaParams);
        copy.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView favorite = SearchResultFavorites.create(context);
        favorite.setVisibility(View.GONE);
        copy.addView(favorite, new LinearLayout.LayoutParams(dp(parent, 48), dp(parent, 48)));
        column.addView(copy, new LinearLayout.LayoutParams(-1, -2));
        SearchTextContrast.apply(card);
        return new CardHolder(card, image, title, meta, favorite, duration, provider);
    }

    private void bindCard(CardHolder holder, Entry entry) {
        NativeContentItem item = entry.item;
        if (item == null) return;
        ensureContext(holder.image.getContext());
        holder.boundUrl = item.url == null ? "" : item.url;
        holder.image.setTag(R.id.shows_watch_source_page, holder.boundUrl);
        holder.entranceKey = itemKey(entry);
        holder.image.setRatio(style.naturalAspect()
                ? naturalRatio(item)
                : style.widthOverHeight());
        holder.image.setScaleType(style.thumbnailScale());
        if (style.naturalAspect()) {
            holder.card.setRadius(0f);
            SearchCardStyle.clipThumbnail(holder.image, 16);
        } else {
            holder.card.setRadius(dp(holder.card, 16));
            holder.image.setClipToOutline(false);
            holder.image.setBackgroundColor(Color.rgb(20, 20, 23));
        }
        holder.title.setText(SpotlightMatch.highlight(holder.title.getContext(), item.title, query));
        bindProvider(holder.provider, entry);
        String duration = GalleryDuration.label(item);
        holder.duration.setText(duration);
        holder.duration.setVisibility(duration.isEmpty() ? View.GONE : View.VISIBLE);
        String meta = metaText(entry, holder.provider, duration);
        holder.meta.setText(meta);
        holder.card.setContentDescription(description(item, holder.provider, duration, meta));
        holder.card.setOnClickListener(v -> listener.onOpen(item));
        SearchResultFavorites.bind(holder.favorite, holder.card, item,
                () -> listener.onOpen(item), entry.source == SOURCE_LIBRARY);
        fades.bind(holder.card, itemKey(entry));
        loadImage(holder.image, item);
        requestRenderedThumbnail(item);
    }

    private static TextView providerLabel(View parent) {
        Context context = parent.getContext();
        TextView label = new TextView(context);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setTextSize(11f);
        label.setTypeface(null, android.graphics.Typeface.BOLD);
        label.setTextColor(AppearanceTheme.primaryText(context));
        label.setGravity(Gravity.CENTER_VERTICAL);
        label.setIncludeFontPadding(false);
        label.setPadding(dp(parent, 6), dp(parent, 3), dp(parent, 6), dp(parent, 3));
        label.setCompoundDrawablePadding(dp(parent, 4));
        label.setBackground(BrowseUi.rounded(context,
                androidx.core.graphics.ColorUtils.setAlphaComponent(AppearanceTheme.surface(context), 220), 8));
        return label;
    }

    private static void bindProvider(TextView label, Entry entry) {
        ShitTokSourceMark.Provider mark = ShitTokSourceMark.of(entry.item);
        String name = mark == null || mark.name.equalsIgnoreCase(entry.provider) ? entry.provider : mark.name;
        // Library is already identified in the metadata.
        if (mark == null && entry.source == SOURCE_LIBRARY) name = "";
        Drawable icon = null;
        if (mark != null && mark.iconRes != 0) {
            icon = androidx.appcompat.content.res.AppCompatResources.getDrawable(label.getContext(), mark.iconRes);
            if (icon != null) icon.setBounds(0, 0, dp(label, 14), dp(label, 14));
        }
        label.setCompoundDrawablesRelative(icon, null, null, null);
        label.setText(name);
        label.setVisibility(name.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static String description(NativeContentItem item, TextView provider, String duration, String meta) {
        String result = item.title;
        if (provider.length() > 0) result += ", " + provider.getText();
        if (!duration.isEmpty()) result += ", " + duration;
        if (!meta.isEmpty()) result += ", " + meta;
        return result;
    }

    private void bind(RecyclerView.ViewHolder holder, int position) {
        Entry entry = entries.get(position);
        if (holder instanceof SectionHolder) {
            TextView title = ((SectionHolder) holder).title;
            int icon = entry.sectionTitle.startsWith("Categories") ? R.drawable.ic_more_view_style
                    : entry.sectionTitle.startsWith("My Collections") ? R.drawable.ic_gallery_strip
                    : SpotlightChrome.icon(scope);
            SpotlightChrome.heading(title, icon);
            title.setText(entry.sectionTitle);
            markFullSpan(holder.itemView, true);
            return;
        }
        if (holder instanceof CollectionHolder) {
            markFullSpan(holder.itemView, true);
            ((CollectionHolder) holder).bind(entry);
            return;
        }
        markFullSpan(holder.itemView, false);
        if (holder instanceof CardHolder) {
            bindCard((CardHolder) holder, entry);
            return;
        }

        ResultHolder result = (ResultHolder) holder;
        NativeContentItem item = entry.item;
        if (item == null) return;
        ensureContext(result.image.getContext());
        result.boundUrl = item.url == null ? "" : item.url;
        result.entranceKey = itemKey(entry);
        fades.bind(result.card, result.entranceKey);
        boolean album = entry.source == SOURCE_ALBUM && item.isSeries() || SpotlightAlbumArt.isAlbum(scope, item);
        boolean featured = position == featuredPosition;
        SpotlightChrome.bindRow(result.row, result.match, result.title, featured);
        Configuration config = result.image.getResources().getConfiguration();
        boolean compact = config.screenWidthDp < 360 || config.fontScale > 1.25f;
        int width, height;
        if (album) {
            android.util.Size dimensions = SpotlightAlbumArt.rowSize(result.image.getContext(), scope, item, featured);
            width = dimensions.getWidth();
            height = dimensions.getHeight();
        } else if (item.isCreator() || item.isImage() || item.isSeries()) {
            width = featured ? (compact ? 80 : 96) : item.isCreator() ? 72 : 80;
            height = featured ? (compact ? 110 : 132) : item.isCreator() ? 96 : 102;
        } else if (item.isCategory()) {
            width = height = featured ? 92 : 70;
        } else {
            width = featured ? (compact ? 92 : 124) : compact ? 88 : 108;
            height = featured ? (compact ? 74 : 94) : compact ? 54 : 62;
        }
        ViewGroup.LayoutParams size = result.image.getLayoutParams();
        size.width = dp(result.image, width);
        size.height = dp(result.image, height);
        result.image.setLayoutParams(size);
        result.image.setScaleType(album ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
        int rowHeight = dp(result.card, height + (featured ? 20 : 12));
        result.card.setMinimumHeight(rowHeight);
        result.row.setMinimumHeight(rowHeight);
        result.title.setText(SpotlightMatch.highlight(result.title.getContext(), item.title, query));
        bindProvider(result.provider, entry);
        String duration = GalleryDuration.label(item);
        result.duration.setText(duration);
        result.duration.setVisibility(duration.isEmpty() ? View.GONE : View.VISIBLE);
        String meta = metaText(entry, result.provider, duration);
        // Use the same compact source line as All. Keep album counts and longer descriptions
        // on their own line so a long uploader cannot push them out of view.
        String name = result.provider.getText().toString();
        if (!name.isEmpty() && (!album || entry.source == SOURCE_LIBRARY)) {
            int split = meta.indexOf('\n');
            result.provider.setText(name + "  ·  " + (split < 0 ? meta : meta.substring(0, split)));
            meta = split < 0 ? "" : meta.substring(split + 1);
        } else if (album && entry.source != SOURCE_LIBRARY) {
            result.provider.setVisibility(View.GONE);
            result.provider.setText("");
        }
        result.meta.setText(meta);
        result.meta.setMaxLines(album ? 3 : 2);
        result.meta.setVisibility(meta.isEmpty() ? View.GONE : View.VISIBLE);
        result.card.setContentDescription(description(item, result.provider, duration, meta)
                + (featured ? ", Best match" : ""));
        result.card.setOnClickListener(v -> listener.onOpen(item));
        SearchResultFavorites.bind(result.favorite, result.card, item,
                () -> listener.onOpen(item), entry.source == SOURCE_LIBRARY);
        if (item.isCreator()) {
            CreatorGalleryPreloader.warm(
                    result.card.getContext(),
                    item,
                    position < 6
                            ? CreatorGalleryPreloader.PRIORITY_HIGH
                            : CreatorGalleryPreloader.PRIORITY_NORMAL
            );
        }
        loadImage(result.image, item);
        requestRenderedThumbnail(item);
    }

    private float naturalRatio(NativeContentItem item) {
        if (item == null || item.url == null) return 1f;
        Float cached = naturalAspects.get(item.url);
        if (cached != null && cached > 0f) return cached;
        return BunkrGalleryAdapter.initialTileAspect(
                item.url, item.aspectRatioHint, 0f, item.imageUrl);
    }

    private static void markFullSpan(View itemView, boolean full) {
        ViewGroup.LayoutParams params = itemView.getLayoutParams();
        if (params instanceof StaggeredGridLayoutManager.LayoutParams) {
            ((StaggeredGridLayoutManager.LayoutParams) params).setFullSpan(full);
        }
    }

    private String metaText(Entry entry, TextView label, String duration) {
        NativeContentItem item = entry.item;
        String provider = label.getText().toString();
        StringBuilder meta;
        if (entry.source == SOURCE_LIBRARY && style != SearchCardStyle.LIST) {
            meta = new StringBuilder("Library");
        } else if (item.isCreator()) {
            meta = new StringBuilder("Creator");
        } else if (item.isSeries()) {
            meta = new StringBuilder(BunkrRepository.isAlbumUrl(item.url) || scope == SearchPanel.Scope.BUNKR_ALBUMS
                    ? "Bunkr album" : EromeRepository.isAlbumUrl(item.url) || entry.source == SOURCE_ALBUM
                    ? "Erome album" : "Series");
        } else if (item.isCategory()) {
            meta = new StringBuilder("Category");
        } else {
            meta = new StringBuilder(item.isImage() ? "Photo" : "Video");
        }
        if (item.isVideo()) {
            String count = ZeroChillSocialRepository.videoViewsLabel(item.url);
            if (!count.isEmpty()) meta.append("  •  ").append(count);
        }
        String uploader = item.uploader.trim();
        if (!uploader.isEmpty() && !uploader.contains("://") && !uploader.equalsIgnoreCase(provider)
                && !uploader.equalsIgnoreCase(meta.toString())
                && !(entry.source == SOURCE_LIBRARY && "Library".equalsIgnoreCase(uploader))) {
            meta.append("  •  ").append(uploader);
        }
        // Gallery videos carry the runtime in description. It has its own placement in both layouts.
        String description = duration.isEmpty() ? SpotlightAlbumArt.description(item) : "";
        String prefix = provider + " · ";
        if (item.isCreator() && !provider.isEmpty() && description.regionMatches(true, 0, prefix, 0, prefix.length()))
            description = description.substring(prefix.length()).trim();
        if (!description.isEmpty() && !description.equalsIgnoreCase(provider)
                && !description.equalsIgnoreCase(meta.toString()) && !description.equalsIgnoreCase(uploader)) {
            if ((entry.source == SOURCE_ALBUM || scope == SearchPanel.Scope.BUNKR_ALBUMS) && item.isSeries()) {
                // Counts come first so a long uploader name cannot hide them.
                meta.insert(0, description + "\n");
            } else {
                meta.append('\n').append(description);
            }
        }
        return meta.toString();
    }

    private void ensureContext(Context context) {
        if (appContext != null || context == null) return;
        appContext = context.getApplicationContext();
        preloadDirectThumbnails();
    }

    /** Search starts rendered-page workers only after direct artwork is missing or fails. */
    private void ensureResolvers() {
        if (thumbnailResolvers != null || appContext == null) return;
        thumbnailResolvers = new RenderedThumbnailResolver[] {
                new RenderedThumbnailResolver(appContext, this::setResolvedThumbnail),
                new RenderedThumbnailResolver(appContext, this::setResolvedThumbnail),
                new RenderedThumbnailResolver(appContext, this::setResolvedThumbnail)
        };
    }

    private void requestRenderedThumbnail(NativeContentItem item) {
        requestRenderedThumbnail(item, "");
    }

    private void requestRenderedThumbnail(NativeContentItem item, String rejectedUrl) {
        if (item == null || item.isSection() || WikiFeetRepository.isRetiredItem(item)) return;
        if ((item.isSeries() || item.isCategory()) && !BunkrRepository.isAlbumUrl(item.url)) return;
        if (item.url == null || item.url.isEmpty()) return;
        if ((rejectedUrl == null || rejectedUrl.isEmpty()) &&
                item.imageUrl != null && !item.imageUrl.trim().isEmpty() &&
                !failedDirectThumbnails.contains(item.url)) return;
        String rejected = rejectedUrl == null ? "" : rejectedUrl;
        if (rejected.isEmpty() && failedDirectThumbnails.contains(item.url)) rejected = item.imageUrl;
        if (thumbnailJobs.containsKey(item.url) || resolvedThumbnails.containsKey(item.url)) return;
        ensureResolvers();
        if (thumbnailResolvers == null || thumbnailResolvers.length == 0) {
            requestedThumbnails.remove(item.url);
            return;
        }
        RenderedThumbnailResolver resolver = thumbnailJobs.get(item.url);
        if (resolver == null) {
            resolver = thumbnailResolvers[resolverCursor++ % thumbnailResolvers.length];
            thumbnailJobs.put(item.url, resolver);
        }
        if (!rejected.isEmpty()) {
            requestedThumbnails.add(item.url);
            resolver.request(item.url, rejected);
        } else if (requestedThumbnails.add(item.url)) {
            resolver.request(item.url);
        }
    }

    private void setResolvedThumbnail(String pageUrl, String thumbnailUrl) {
        if (pageUrl == null || pageUrl.isEmpty()) return;
        thumbnailJobs.remove(pageUrl);
        if (thumbnailUrl == null || thumbnailUrl.isEmpty()) {
            // A failed first pass should not poison this SearchActivity for the rest of its life.
            requestedThumbnails.remove(pageUrl);
            return;
        }
        resolvedThumbnails.put(pageUrl, thumbnailUrl);
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (entry.section || entry.item == null) continue;
            if (pageUrl.equals(entry.item.url)) {
                notifyItemChanged(i, "thumbnail");
            }
        }
    }

    private void loadImage(ImageView image, NativeContentItem item) {
        image.setTag(R.id.shows_watch_source_page, item.url);
        EmbeddedBrowseArtwork.cancel(image);
        Drawable placeholder = new ColorDrawable(AppearanceTheme.raised(image.getContext()));
        if (style == SearchCardStyle.LIST) {
            int mark = item.isCreator() ? R.drawable.ic_nav_onlyfap : item.isCategory()
                    ? R.drawable.ic_more_view_style : SpotlightChrome.icon(scope);
            Drawable icon = image.getContext().getDrawable(mark).mutate();
            icon.setTint(AppearanceTheme.mutedText(image.getContext()));
            android.graphics.drawable.LayerDrawable fallback =
                    new android.graphics.drawable.LayerDrawable(new Drawable[]{icon});
            fallback.setLayerSize(0, dp(image, 24), dp(image, 24));
            fallback.setLayerGravity(0, Gravity.CENTER);
            // Size the drawable to the reserved artwork area so centerCrop cannot enlarge the mark.
            int width = image.getLayoutParams().width, height = image.getLayoutParams().height;
            fallback.setLayerInset(0, (width - dp(image, 24)) / 2, (height - dp(image, 24)) / 2,
                    (width - dp(image, 24)) / 2, (height - dp(image, 24)) / 2);
            placeholder = fallback;
        }
        boolean bundled = item.isSeries() || item.isCategory();
        if (bundled && EmbeddedBrowseArtwork.deferUntilLoaded(image, placeholder, () -> loadImage(image, item))) return;
        Glide.with(image).clear(image);
        image.setImageDrawable(placeholder);
        if (WikiFeetRepository.isRetiredItem(item) && !item.imageUrl.startsWith("file://")) return;

        byte[] embedded = bundled ? EmbeddedBrowseArtwork.get(item.url) : null;
        if (embedded != null && embedded.length > 512) {
            com.bumptech.glide.RequestBuilder<Drawable> embeddedRequest = Glide.with(image)
                    .load(embedded)
                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                    .skipMemoryCache(false)
                    .dontAnimate()
                    .transition(SharedArtworkReveal.artwork("spotlight", item.url, false))
                    .placeholder(placeholder)
                    .error(placeholder);
            applyCoverFit(embeddedRequest, image).into(image);
            return;
        }

        String resolved = resolvedThumbnails.get(item.url);
        boolean usingDirect = (resolved == null || resolved.isEmpty()) &&
                item.imageUrl != null && !item.imageUrl.isEmpty() &&
                !failedDirectThumbnails.contains(item.url);
        String imageUrl = usingDirect ? item.imageUrl : resolved;
        if (imageUrl == null || imageUrl.isEmpty()) return;

        Object source = imageUrl.startsWith("file://")
                ? imageUrl
                : withSiteHeaders(imageUrl, imageReferer(item));
        com.bumptech.glide.RequestBuilder<Drawable> request = Glide.with(image)
                .load(source)
                .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                .dontAnimate()
                .transition(SharedArtworkReveal.artwork("spotlight", item.url, false))
                .placeholder(placeholder)
                .error(placeholder);
        final String attemptedUrl = imageUrl;
        request.listener(new RequestListener<Drawable>() {
            @Override
            public boolean onLoadFailed(
                    GlideException error,
                    Object model,
                    Target<Drawable> target,
                    boolean firstResource
            ) {
                if (sameUrl(attemptedUrl, item.imageUrl)) failedDirectThumbnails.add(item.url);
                String alternate = resolvedThumbnails.get(item.url);
                if (sameUrl(alternate, attemptedUrl)) resolvedThumbnails.remove(item.url);
                image.post(() -> {
                    if (appContext == null || !item.url.equals(image.getTag(R.id.shows_watch_source_page))) return;
                    requestRenderedThumbnail(item, attemptedUrl);
                    notifyThumbnailChanged(item.url);
                });
                return false;
            }

            @Override
            public boolean onResourceReady(
                    Drawable resource,
                    Object model,
                    Target<Drawable> target,
                    DataSource dataSource,
                    boolean firstResource
            ) {
                if (style.naturalAspect() && resource != null && image instanceof RatioImage) {
                    float ratio = BunkrGalleryAdapter.displayedTileAspect(
                            item.url,
                            item.aspectRatioHint,
                            resource.getIntrinsicWidth(),
                            resource.getIntrinsicHeight()
                    );
                    if (ratio > 0f && Float.isFinite(ratio)) {
                        naturalAspects.put(item.url, ratio);
                        image.post(() -> {
                            if (image instanceof RatioImage
                                    && item.url != null
                                    && item.url.equals(((RatioImage) image).getTag(R.id.shows_watch_source_page))) {
                                ((RatioImage) image).setRatio(ratio);
                            }
                        });
                    }
                }
                return false;
            }
        });
        applyCoverFit(request, image).into(image);
    }

    private static com.bumptech.glide.RequestBuilder<Drawable> applyCoverFit(
            com.bumptech.glide.RequestBuilder<Drawable> request, ImageView image) {
        return image.getScaleType() == ImageView.ScaleType.FIT_CENTER
                ? request.fitCenter() : request.centerCrop();
    }

    private void notifyThumbnailChanged(String pageUrl) {
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (!entry.section && entry.item != null && pageUrl.equals(entry.item.url)) {
                notifyItemChanged(i, "thumbnail");
            }
        }
    }

    private boolean sameUrl(String first, String second) {
        if (first == null || second == null) return false;
        return first.trim().replace("&amp;", "&")
                .equals(second.trim().replace("&amp;", "&"));
    }

    private void preloadDirectThumbnails() {
        // List rows already load at their measured size. The old landscape preload
        // would request all 18 again on each page, including portrait album covers.
        if (style == SearchCardStyle.LIST || showsResults || appContext == null) return;
        int loaded = 0;
        for (Entry entry : entries) {
            if (entry.section || entry.item == null) continue;
            NativeContentItem item = entry.item;
            if (item.imageUrl == null || item.imageUrl.trim().isEmpty()) continue;
            if (!item.imageUrl.startsWith("file://") && WikiFeetRepository.isRetiredItem(item)) continue;
            Object source = item.imageUrl.startsWith("file://")
                    ? item.imageUrl
                    : withSiteHeaders(item.imageUrl, imageReferer(item));
            Glide.with(appContext)
                    .load(source)
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .dontAnimate()
                    .preload(480, 270);
            if (++loaded >= 18) break;
        }
    }

    static GlideUrl withSiteHeaders(String imageUrl, String pageUrl) {
        LazyHeaders.Builder headers = new LazyHeaders.Builder()
                .addHeader("User-Agent", USER_AGENT)
                .addHeader("Referer", pageUrl == null || pageUrl.isEmpty() ? SITE : pageUrl)
                .addHeader("Accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8");

        try {
            String cookies = CookieManager.getInstance().getCookie(imageUrl);
            if (cookies == null || cookies.trim().isEmpty()) {
                cookies = CookieManager.getInstance().getCookie(pageUrl == null ? SITE : pageUrl);
            }
            if (cookies == null || cookies.trim().isEmpty()) {
                cookies = CookieManager.getInstance().getCookie(SITE);
            }
            if (cookies != null && !cookies.trim().isEmpty()) headers.addHeader("Cookie", cookies);
        } catch (Exception ignored) {
        }

        return new GlideUrl(imageUrl, headers.build());
    }

    static String imageReferer(NativeContentItem item) {
        String eromeReferer = EromeRepository.imageReferer(item);
        if (!eromeReferer.isEmpty()) return eromeReferer;
        String wikiFeetReferer = WikiFeetRepository.imageReferer(item);
        if (!wikiFeetReferer.isEmpty()) return wikiFeetReferer;
        return item == null ? null : item.url;
    }

    @Override
    public void onViewAttachedToWindow(@NonNull RecyclerView.ViewHolder holder) {
        super.onViewAttachedToWindow(holder);
        if (holder instanceof ResultHolder) {
            ResultHolder result = (ResultHolder) holder;
            if (!result.entranceKey.isEmpty()) fades.show(result.card, result.entranceKey);
        } else if (holder instanceof CardHolder) {
            CardHolder card = (CardHolder) holder;
            if (!card.entranceKey.isEmpty()) fades.show(card.card, card.entranceKey);
        }
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull RecyclerView.ViewHolder holder) {
        if (holder instanceof ResultHolder) SearchResultFades.recycle(((ResultHolder) holder).card);
        if (holder instanceof CardHolder) SearchResultFades.recycle(((CardHolder) holder).card);
        super.onViewDetachedFromWindow(holder);
    }

    @Override
    public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
        if (holder instanceof CollectionHolder) ((CollectionHolder) holder).clear();
        if (holder instanceof ResultHolder) {
            ResultHolder result = (ResultHolder) holder;
            result.boundUrl = "";
            result.entranceKey = "";
            SearchResultFades.recycle(result.card);
            result.image.setTag(R.id.shows_watch_source_page, null);
            EmbeddedBrowseArtwork.cancel(result.image);
            Glide.with(result.image).clear(result.image);
            result.card.setOnClickListener(null);
            result.card.setOnLongClickListener(null);
            result.favorite.setTag(null);
            result.favorite.setOnClickListener(null);
        } else if (holder instanceof CardHolder) {
            CardHolder card = (CardHolder) holder;
            card.boundUrl = "";
            card.entranceKey = "";
            SearchResultFades.recycle(card.card);
            card.image.setTag(R.id.shows_watch_source_page, null);
            EmbeddedBrowseArtwork.cancel(card.image);
            Glide.with(card.image).clear(card.image);
            card.card.setOnClickListener(null);
            card.card.setOnLongClickListener(null);
            card.favorite.setTag(null);
            card.favorite.setOnClickListener(null);
        }
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return entries.size();
    }

    private static int dp(View view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    // Collections are local destinations. They must never enter the media resolver or a playback queue.
    private static final class CollectionHolder extends RecyclerView.ViewHolder {
        private final FrameLayout frame;
        private LibraryCollectionStack tile;

        CollectionHolder(FrameLayout frame) {
            super(frame);
            this.frame = frame;
            frame.setPadding(dp(frame, 14), 0, dp(frame, 14), dp(frame, 8));
            frame.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
        }

        void bind(Entry entry) {
            clear();
            LibraryCollectionStack stack = new LibraryCollectionStack(frame.getContext(), entry.collection, true);
            tile = stack;
            stack.applyTheme();
            stack.setOnClickListener(entry.openCollection);
            ZeroChillMotion.installPressFeedback(stack);
            stack.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> stack.loadArtwork());
            frame.addView(stack, new FrameLayout.LayoutParams(-1, -2));
        }

        void clear() {
            if (tile != null) tile.release();
            frame.removeAllViews();
            tile = null;
        }
    }

    static final class SectionHolder extends RecyclerView.ViewHolder {
        final TextView title;

        SectionHolder(TextView title) {
            super(title);
            this.title = title;
        }
    }

    static final class ResultHolder extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final ImageView image;
        final TextView title;
        final TextView meta;
        final ImageView favorite;
        String boundUrl = "";
        String entranceKey = "";

        final TextView provider;

        final LinearLayout row;
        final TextView match, duration;

        ResultHolder(MaterialCardView card, LinearLayout row, ImageView image, TextView match, TextView title,
                     TextView meta, ImageView favorite, TextView provider, TextView duration) {
            super(card);
            this.row = row;
            this.match = match;
            this.duration = duration;
            this.card = card;
            this.image = image;
            this.title = title;
            this.meta = meta;
            this.favorite = favorite;
            this.provider = provider;
        }
    }

    static final class CardHolder extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final RatioImage image;
        final TextView title;
        final TextView meta;
        final ImageView favorite;
        final TextView duration;
        final TextView provider;
        String boundUrl = "";
        String entranceKey = "";

        CardHolder(MaterialCardView card, RatioImage image, TextView title, TextView meta,
                   ImageView favorite, TextView duration, TextView provider) {
            super(card);
            this.card = card;
            this.image = image;
            this.title = title;
            this.meta = meta;
            this.favorite = favorite;
            this.duration = duration;
            this.provider = provider;
        }
    }

    static final class RatioImage extends ImageView {
        private float ratio = 16f / 9f;

        RatioImage(Context context) { super(context); }

        void setRatio(float widthOverHeight) {
            ratio = widthOverHeight > 0f ? widthOverHeight : 1f;
            requestLayout();
        }

        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            int height = Math.max(1, Math.round(width / ratio));
            setMeasuredDimension(width, height);
        }
    }
}
