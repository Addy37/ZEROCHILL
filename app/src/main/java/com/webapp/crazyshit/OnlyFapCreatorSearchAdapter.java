package com.webapp.crazyshit;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.InsetDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Creator rows and natural-ratio grid tiles for Spotlight's OnlyFap scope. */
final class OnlyFapCreatorSearchAdapter
        extends RecyclerView.Adapter<OnlyFapCreatorSearchAdapter.Holder> {

    private static final Object HIGHLIGHT = new Object();
    private final Consumer<NativeContentItem> open;
    private final SearchResultFades fades = new SearchResultFades();
    private String query = "";
    private boolean portraitGrid;
    void resetEntrance() { fades.reset(); }

    void setQuery(String value) {
        String next = value == null ? "" : value.trim();
        if (query.equals(next)) return;
        query = next;
        if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), HIGHLIGHT);
    }

    void setPortraitGrid(boolean grid) {
        if (portraitGrid == grid) return;
        portraitGrid = grid;
        notifyDataSetChanged();
    }
    private List<NativeContentItem> items = new ArrayList<>();
    private java.util.Map<String, String> availabilityLabels = java.util.Collections.emptyMap();

    OnlyFapCreatorSearchAdapter(Consumer<NativeContentItem> open) {
        this.open = open;
        setHasStableIds(true);
    }

    void replace(List<NativeContentItem> next) {
        replace(next, java.util.Collections.emptyMap());
    }

    void replace(List<NativeContentItem> next, java.util.Map<String, String> labels) {
        java.util.Map<String, String> previousLabels = availabilityLabels;
        availabilityLabels = labels;
        List<NativeContentItem> replacement =
                next == null ? new ArrayList<>() : new ArrayList<>(next);
        List<NativeContentItem> old = items;
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return old.size();
            }

            @Override
            public int getNewListSize() {
                return replacement.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPosition, int newPosition) {
                NativeContentItem a = old.get(oldPosition);
                NativeContentItem b = replacement.get(newPosition);
                return creatorKey(a).equals(creatorKey(b));
            }

            @Override
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                // A source can return a better result ahead of an already visible creator.
                if (!portraitGrid && (oldPosition == 0) != (newPosition == 0)) return false;
                NativeContentItem a = old.get(oldPosition);
                NativeContentItem b = replacement.get(newPosition);
                return a.title.equals(b.title) && a.url.equals(b.url) &&
                        a.imageUrl.equals(b.imageUrl) && a.uploader.equals(b.uploader) &&
                        a.description.equals(b.description) &&
                        a.views.equals(b.views) && a.searchQuery.equals(b.searchQuery)
                        && a.creatorAliases.equals(b.creatorAliases)
                        && a.creatorProfileUrls.equals(b.creatorProfileUrls)
                        && java.util.Objects.equals(previousLabels.get(creatorKey(a)), labels.get(creatorKey(b)));
            }
        });
        items = replacement;
        diff.dispatchUpdatesTo(this);
    }

    void switchSource(List<NativeContentItem> next) {
        items = next == null ? new ArrayList<>() : next;
        // These are already-published results, not a new search entrance.
        for (NativeContentItem item : items) fades.markRevealed(creatorKey(item));
        notifyDataSetChanged();
    }

    boolean isEmpty() {
        return items.isEmpty();
    }

    @Override
    public long getItemId(int position) {
        return creatorKey(items.get(position)).hashCode();
    }

    @Override
    public int getItemViewType(int position) {
        return portraitGrid ? 1 : 0;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return viewType == 1 ? createPortrait(parent) : createRow(parent);
    }

    private Holder createPortrait(ViewGroup parent) {
        Context context = parent.getContext();
        MaterialCardView card = new MaterialCardView(context);
        card.setCardBackgroundColor(Color.TRANSPARENT);
        card.setTag(R.id.zerochill_surface_styled, true);
        card.setCardElevation(0f);
        card.setRadius(0f);
        card.setStrokeWidth(0);
        card.setClickable(true);
        card.setFocusable(true);
        card.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        card.addView(column, new MaterialCardView.LayoutParams(-1, -2));

        GlobalSearchAdapter.RatioImage portrait = new GlobalSearchAdapter.RatioImage(context);
        portrait.setRatio(1f);
        SearchCardStyle.clipThumbnail(portrait, 16);
        FrameLayout portraitFrame=new FrameLayout(context);
        portraitFrame.addView(portrait,new FrameLayout.LayoutParams(-1,-2));
        column.addView(portraitFrame,new LinearLayout.LayoutParams(-1,-2));

        LinearLayout copy = new LinearLayout(context);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 10));
        TextView name = new TextView(context);
        name.setTextColor(Color.WHITE);
        name.setTextSize(14f);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(name, new LinearLayout.LayoutParams(-1, -2));
        TextView badge = sourceBadge(copy);
        TextView handle = new TextView(context);
        handle.setTextColor(ZeroChillUi.color(context, R.color.zc_text_muted));
        handle.setTextSize(12f);
        handle.setSingleLine(true);
        handle.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(handle, new LinearLayout.LayoutParams(-1, -2));
        TextView meta = new TextView(context);
        meta.setTextColor(ZeroChillUi.color(context, R.color.zc_text_secondary));
        meta.setTextSize(12f);
        meta.setMaxLines(2);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(meta, new LinearLayout.LayoutParams(-1, -2));
        column.addView(copy, new LinearLayout.LayoutParams(-1, -2));
        TextView favorite = SearchResultFavorites.create(context);
        favorite.setBackground(new InsetDrawable(BrowseUi.rounded(context, 0xC0000000, 18),
                dp(context, 6)));
        favorite.setPadding(0, 0, 0, 0);
        portraitFrame.addView(favorite, new FrameLayout.LayoutParams(dp(context, 48), dp(context, 48),
                Gravity.BOTTOM | Gravity.END));
        ImageView preview = new ImageView(context);
        preview.setVisibility(android.view.View.GONE);
        SearchTextContrast.apply(card);
        SmartCacheIndicator indicator = new SmartCacheIndicator(context,true);
        FrameLayout.LayoutParams ringParams=new FrameLayout.LayoutParams(dp(context,40),dp(context,40),Gravity.TOP|Gravity.END);
        ringParams.setMargins(0,dp(context,5),dp(context,5),0);
        portraitFrame.addView(indicator,ringParams);
        Holder holder = new Holder(card, portrait, preview, name, badge, handle, meta, favorite);
        holder.cacheIndicator = indicator;
        holder.portrait = true;
        return holder;
    }

    private Holder createRow(ViewGroup parent) {
        Context context = parent.getContext();
        MaterialCardView card = new MaterialCardView(context);
        LinearLayout row = new LinearLayout(context);
        SpotlightChrome.cardRow(card, row);
        card.setMinimumHeight(dp(context, 108));
        card.addView(row, new MaterialCardView.LayoutParams(-1, -2));

        FrameLayout artwork = new FrameLayout(context);
        artwork.setBackground(BrowseUi.rounded(context, AppearanceTheme.raised(context), 10));
        artwork.setClipToOutline(true);
        row.addView(artwork, new LinearLayout.LayoutParams(dp(context, 72), dp(context, 96)));
        ImageView fallback = new ImageView(context);
        fallback.setImageResource(R.drawable.ic_nav_onlyfap);
        fallback.setColorFilter(AppearanceTheme.mutedText(context));
        artwork.addView(fallback, new FrameLayout.LayoutParams(dp(context, 24), dp(context, 24), Gravity.CENTER));
        ImageView cover = new CreatorAvatarImageView(context);
        cover.setBackground(BrowseUi.rounded(context, Color.TRANSPARENT, 10));
        cover.setClipToOutline(true);
        artwork.addView(cover, new FrameLayout.LayoutParams(-1, -1));

        TextView favorite = SearchResultFavorites.create(context);
        favorite.setBackground(new InsetDrawable(BrowseUi.rounded(context, 0xC0000000, 18), dp(context, 6)));
        favorite.setPadding(0, 0, 0, 0);
        artwork.addView(favorite, new FrameLayout.LayoutParams(dp(context, 48), dp(context, 48),
                Gravity.TOP | Gravity.END));
        SmartCacheIndicator indicator = new SmartCacheIndicator(context, true);
        indicator.setCompactRing();
        indicator.setBackground(BrowseUi.rounded(context, 0xB0000000, 15));
        FrameLayout.LayoutParams ring = new FrameLayout.LayoutParams(dp(context, 30), dp(context, 30),
                Gravity.BOTTOM | Gravity.START);
        ring.setMarginStart(dp(context, 4));
        ring.bottomMargin = dp(context, 4);
        artwork.addView(indicator, ring);

        LinearLayout copy = new LinearLayout(context);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setGravity(Gravity.CENTER_VERTICAL);
        copy.setPaddingRelative(dp(context, 12), dp(context, 2), dp(context, 4), dp(context, 2));
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView lead = SpotlightChrome.matchLabel(context);
        copy.addView(lead, new LinearLayout.LayoutParams(-1, -2));
        TextView name = new TextView(context);
        ZeroChillTypography.apply(name, ZeroChillTypography.Role.CONTENT);
        name.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(name, new LinearLayout.LayoutParams(-1, -2));

        TextView handle = new TextView(context);
        ZeroChillTypography.apply(handle, ZeroChillTypography.Role.SUPPORT);
        handle.setSingleLine(true);
        handle.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(handle, new LinearLayout.LayoutParams(-1, -2));
        TextView badge = sourceBadge(copy);
        TextView meta = new TextView(context);
        ZeroChillTypography.apply(meta, ZeroChillTypography.Role.META);
        meta.setMaxLines(2);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(meta, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout previewFrame = new FrameLayout(context);
        previewFrame.setVisibility(View.GONE);
        row.addView(previewFrame);
        ImageView preview = new ImageView(context);
        previewFrame.addView(preview);
        Holder holder = new Holder(card, cover, preview, name, badge, handle, meta, favorite);
        holder.cacheIndicator = indicator;
        holder.row = row;
        holder.lead = lead;
        return holder;
    }

    private void describe(Holder holder, NativeContentItem item, Map<OnlyFapSearchSource, String> profiles) {
        holder.card.setContentDescription(item.title + ", OnlyFap creator"
                + (profiles.isEmpty() ? "" : ", " + SpotlightCreators.sources(profiles))
                + (holder.meta.length() == 0 ? "" : ", " + holder.meta.getText())
                + (!holder.portrait && holder.lead.getVisibility() == View.VISIBLE ? ", Best match" : ""));
    }

    private void bindTitle(Holder holder, NativeContentItem item, int position) {
        Context context = holder.name.getContext();
        holder.name.setText(SpotlightMatch.highlight(context, item.title, query));
        if (holder.portrait) return;
        boolean featured = position == 0 && SpotlightChrome.best(query, item);
        SpotlightChrome.bindRow(holder.row, holder.lead, holder.name, featured);
        Configuration config = context.getResources().getConfiguration();
        boolean compact = config.screenWidthDp < 360 || config.fontScale > 1.25f;
        int width = dp(context, featured ? (compact ? 80 : 96) : 72);
        int height = dp(context, featured ? (compact ? 110 : 132) : 96);
        View artwork = (View) holder.avatar.getParent();
        ViewGroup.LayoutParams params = artwork.getLayoutParams();
        if (params.width != width || params.height != height) {
            params.width = width;
            params.height = height;
            artwork.setLayoutParams(params);
        }
    }

    private static TextView sourceBadge(LinearLayout copy) {
        Context context = copy.getContext();
        TextView badge = BrowseUi.text(context, "", 12, AppearanceTheme.accent(context));
        badge.setTypeface(null, android.graphics.Typeface.BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setMaxLines(2);
        badge.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(badge, new LinearLayout.LayoutParams(-2, -2));
        return badge;
    }

    private void bindSource(TextView badge, NativeContentItem item,
                            Map<OnlyFapSearchSource, String> profiles) {
        Context context = badge.getContext();
        boolean multiple = profiles.size() > 1;
        badge.setText(SpotlightCreators.badge(profiles));
        badge.setContentDescription(multiple ? "Choose source for " + item.title : null);
        badge.setOnClickListener(multiple ? v -> SpotlightCreators.showSources(
                ShitTokShareSheet.activity(v), item, open) : null);
        badge.setClickable(multiple);
        badge.setFocusable(multiple);
        // Expand the hit area without making the visual chip compete with the title.
        int inset = dp(context, multiple ? 10 : 3);
        badge.setMinHeight(dp(context, multiple ? 48 : 28));
        badge.setTextColor(multiple ? AppearanceTheme.accent(context) : AppearanceTheme.secondaryText(context));
        InsetDrawable chip = new InsetDrawable(BrowseUi.rounded(context,
                AppearanceTheme.raised(context), 8), 0, inset, 0, inset);
        badge.setBackground(multiple ? ZeroChillUi.ripple(context, chip, R.dimen.zc_radius_small) : chip);
        badge.setPadding(dp(context, 8), inset, dp(context, 8), inset);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.get(0) == HIGHLIGHT && holder.bound == items.get(position)) {
            bindTitle(holder, holder.bound, position);
            describe(holder, holder.bound, SpotlightCreators.choices(holder.bound));
        } else {
            onBindViewHolder(holder, position);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        NativeContentItem item = items.get(position);
        holder.bound = item;
        Map<OnlyFapSearchSource, String> profiles = SpotlightCreators.choices(item);
        holder.cacheIndicator.bind(profiles.isEmpty() ? "" : CreatorGallerySpec.from(item).sessionKey);
        String key = creatorKey(item);
        fades.bind(holder.card, key);
        bindTitle(holder, item, position);
        bindSource(holder.badge, item, profiles);
        String handle = creatorHandle(item);
        holder.handle.setText(handle);
        holder.handle.setVisibility(handle.isEmpty() ? View.GONE : View.VISIBLE);
        String status = availabilityLabels.get(key);
        String metadata = metaText(item, profiles);
        if (status != null && !status.equals(metadata))
            metadata = metadata.isEmpty() ? status : status + " · " + metadata;
        holder.meta.setText(metadata);
        holder.meta.setVisibility(metadata.isEmpty() ? View.GONE : View.VISIBLE);
        describe(holder, item, profiles);
        holder.card.setOnClickListener(v -> open.accept(item));
        SearchResultFavorites.bind(holder.favorite, holder.card, item, () -> open.accept(item));
        if (holder.warm != null) holder.card.removeCallbacks(holder.warm);
        holder.warm = () -> {
            if (holder.bound != item || !holder.card.isAttachedToWindow()
                    || profiles.isEmpty()) return;
            CreatorGalleryPreloader.warm(holder.card.getContext(), item,
                    position < 3 ? CreatorGalleryPreloader.PRIORITY_HIGH
                            : CreatorGalleryPreloader.PRIORITY_NORMAL);
        };
        // Do not launch speculative gallery setup in the category layout traversal.
        holder.card.postDelayed(holder.warm, 220L);

        String binding = CreatorAvatarFallback.bindingKey(item);
        if (!binding.equals(holder.imageUrl)) {
            if (holder.portrait && holder.avatar instanceof GlobalSearchAdapter.RatioImage) {
                float hinted = item.aspectRatioHint > 0f ? item.aspectRatioHint : 1f;
                ((GlobalSearchAdapter.RatioImage) holder.avatar).setRatio(hinted);
            }
            holder.imageUrl = binding;
            load(holder.avatar, item, holder.portrait, () -> binding.equals(holder.imageUrl));
        }
    }

    @Override
    public void onViewAttachedToWindow(@NonNull Holder holder) {
        super.onViewAttachedToWindow(holder);
        if (holder.bound != null) fades.show(holder.card, creatorKey(holder.bound));
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull Holder holder) {
        SearchResultFades.recycle(holder.card);
        super.onViewDetachedFromWindow(holder);
    }

    @Override
    public void onViewRecycled(@NonNull Holder holder) {
        if (holder.warm != null) holder.card.removeCallbacks(holder.warm);
        holder.warm = null;
        CreatorGalleryPreloader.cancelQueued(holder.bound);
        holder.bound = null;
        holder.cacheIndicator.bind("");
        SearchResultFades.recycle(holder.card);
        CreatorCoverArtwork.cancel(holder.avatar);
        Glide.with(holder.avatar).clear(holder.avatar);
        Glide.with(holder.preview).clear(holder.preview);
        holder.imageUrl = null;
        holder.card.setOnClickListener(null);
        holder.card.setOnLongClickListener(null);
        holder.badge.setOnClickListener(null);
        holder.favorite.setOnClickListener(null);
        holder.favorite.setTag(null);
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private void load(ImageView target, NativeContentItem item, boolean grid,
                      java.util.function.BooleanSupplier current) {
        CreatorAvatarOverrideStore.Override custom = CreatorCoverArtwork.localOverride(target.getContext(), item);
        // Both layouts use rectangular covers. The row already has a centered fallback under its image.
        CreatorCoverArtwork.bind(target, CreatorCoverArtwork.singleGroup(item), custom, false, grid,
                "creator-search-preview", current, resource -> {
                    if (resource != null && target instanceof GlobalSearchAdapter.RatioImage) {
                        float ratio = BunkrGalleryAdapter.displayedTileAspect(item.url, item.aspectRatioHint,
                                resource.getIntrinsicWidth(), resource.getIntrinsicHeight());
                        if (ratio > 0f && current.getAsBoolean())
                            ((GlobalSearchAdapter.RatioImage) target).setRatio(ratio);
                    }
                });
    }

    private String creatorHandle(NativeContentItem item) {
        if (OnlyHavenRepository.isOnlyHavenUrl(item.url)) {
            try {
                Uri uri = Uri.parse(item.url);
                List<String> parts = uri.getPathSegments();
                if (!parts.isEmpty()) {
                    String id = parts.get(parts.size() - 1);
                    if (!id.trim().isEmpty()) return "@" + id;
                }
            } catch (Exception ignored) {
            }
        }
        String query = item.searchQuery == null ? "" : item.searchQuery.trim();
        if (!query.isEmpty() && !query.startsWith("pawchive:") && !query.equalsIgnoreCase(item.title)) {
            return "@" + query.replace(" ", "");
        }
        return "";
    }

    private String metaText(NativeContentItem item, Map<OnlyFapSearchSource, String> profiles) {
        if (profiles.isEmpty()) return "Name match · Profile not confirmed";
        String description = item.description == null ? "" : item.description.trim();
        for (OnlyFapSearchSource source : profiles.keySet())
            if (source.label.equalsIgnoreCase(description)) description = "";
        if (!description.isEmpty()) return description;
        String views = item.views == null ? "" : item.views.trim();
        if (!views.isEmpty()) return views + " posts";
        return "";
    }

    private String creatorKey(NativeContentItem item) {
        if (item == null) return "";
        return OnlyFapCreatorResults.key(item);
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final ImageView avatar;
        final ImageView preview;
        final TextView name;
        final TextView badge;
        final TextView handle;
        final TextView meta;
        final TextView favorite;
        String imageUrl;
        Runnable warm;
        NativeContentItem bound;
        boolean portrait;
        LinearLayout row;
        TextView lead;
        SmartCacheIndicator cacheIndicator;

        Holder(
                MaterialCardView card,
                ImageView avatar,
                ImageView preview,
                TextView name,
                TextView badge,
                TextView handle,
                TextView meta,
                TextView favorite
        ) {
            super(card);
            this.card = card;
            this.avatar = avatar;
            this.preview = preview;
            this.name = name;
            this.badge = badge;
            this.handle = handle;
            this.meta = meta;
            this.favorite = favorite;
        }
    }
}
