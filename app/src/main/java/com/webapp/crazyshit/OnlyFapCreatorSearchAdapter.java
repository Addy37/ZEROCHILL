package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Compact creator cards used by contextual OnlyFap search.
 *
 * The layout mirrors OnlyHaven's dense creator-result treatment while keeping
 * ZEROCHILL's black/electric-blue visual language.
 */
final class OnlyFapCreatorSearchAdapter
        extends RecyclerView.Adapter<OnlyFapCreatorSearchAdapter.Holder> {

    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";

    private final Consumer<NativeContentItem> open;
    private final SearchResultFades fades = new SearchResultFades();
    private boolean portraitGrid;
    void resetEntrance() { fades.reset(); }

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
        TextView handle = new TextView(context);
        handle.setTextColor(ZeroChillUi.color(context, R.color.zc_text_muted));
        handle.setTextSize(12f);
        handle.setSingleLine(true);
        handle.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(handle, new LinearLayout.LayoutParams(-1, -2));
        TextView meta = new TextView(context);
        meta.setTextColor(ZeroChillUi.color(context, R.color.zc_text_secondary));
        meta.setTextSize(12f);
        meta.setMaxLines(1);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(meta, new LinearLayout.LayoutParams(-1, -2));
        column.addView(copy, new LinearLayout.LayoutParams(-1, -2));
        TextView favorite = SearchResultFavorites.create(context);
        favorite.setVisibility(android.view.View.GONE);
        ImageView preview = new ImageView(context);
        preview.setVisibility(android.view.View.GONE);
        SearchTextContrast.apply(card);
        SmartCacheIndicator indicator = new SmartCacheIndicator(context,true);
        FrameLayout.LayoutParams ringParams=new FrameLayout.LayoutParams(dp(context,40),dp(context,40),Gravity.TOP|Gravity.END);
        ringParams.setMargins(0,dp(context,5),dp(context,5),0);
        portraitFrame.addView(indicator,ringParams);
        Holder holder = new Holder(card, portrait, preview, name, handle, meta, favorite);
        holder.cacheIndicator = indicator;
        holder.portrait = true;
        return holder;
    }

    private Holder createRow(ViewGroup parent) {
        Context context = parent.getContext();

        MaterialCardView card = new MaterialCardView(context);
        card.setCardBackgroundColor(Color.TRANSPARENT);
        card.setTag(R.id.zerochill_surface_styled, true);
        card.setCardElevation(0f);
        card.setForeground(new SearchResultDivider(context));
        card.setRadius(0);
        card.setStrokeWidth(0);
        card.setStrokeColor(ZeroChillUi.color(context, R.color.zc_divider));
        card.setRippleColor(android.content.res.ColorStateList.valueOf(
                ZeroChillUi.color(context, R.color.zc_cyan_container)));
        card.setClickable(true);
        card.setFocusable(true);

        RecyclerView.LayoutParams cardParams =
                new RecyclerView.LayoutParams(-1, -2);
        cardParams.setMargins(0, 0, 0, 0);
        card.setLayoutParams(cardParams);
        card.setMinimumHeight(dp(context, 104));

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setMinimumHeight(BrowseUi.dp(row.getContext(), 104));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(
                dp(context, 10),
                dp(context, 9),
                dp(context, 9),
                dp(context, 9)
        );
        card.addView(row, new MaterialCardView.LayoutParams(-1, -2));

        ImageView avatar = new ImageView(context);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackground(BrowseUi.rounded(context, ZeroChillUi.color(context, R.color.zc_surface_pressed), 36));
        avatar.setClipToOutline(true);
        avatar.setContentDescription(null);
        FrameLayout avatarFrame=new FrameLayout(context);
        avatarFrame.addView(avatar,new FrameLayout.LayoutParams(-1,-1));
        row.addView(avatarFrame,new LinearLayout.LayoutParams(dp(context,72),dp(context,72)));

        LinearLayout copy = new LinearLayout(context);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setGravity(Gravity.CENTER_VERTICAL);
        copy.setPadding(dp(context, 11), 0, dp(context, 8), 0);
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView badge = new TextView(context);
        badge.setText("OnlyFap");
        badge.setTextColor(AppearanceTheme.accent(context));
        badge.setTextSize(10.5f);
        badge.setTypeface(null, android.graphics.Typeface.BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(BrowseUi.rounded(context, UiPalette.RAISED, 8));
        LinearLayout.LayoutParams badgeParams =
                new LinearLayout.LayoutParams(-2, dp(context, 20));
        badgeParams.bottomMargin = dp(context, 4);
        badge.setPadding(dp(context, 6), 0, dp(context, 6), 0);
        copy.addView(badge, badgeParams);

        TextView name = new TextView(context);
        name.setTextColor(Color.WHITE);
        name.setTextSize(17f);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(name, new LinearLayout.LayoutParams(-1, -2));

        TextView handle = new TextView(context);
        handle.setTextColor(ZeroChillUi.color(context, R.color.zc_text_muted));
        handle.setTextSize(13.5f);
        handle.setSingleLine(true);
        handle.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(handle, new LinearLayout.LayoutParams(-1, -2));

        TextView meta = new TextView(context);
        meta.setTextColor(ZeroChillUi.color(context, R.color.zc_text_secondary));
        meta.setTextSize(13.5f);
        meta.setMaxLines(1);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
        metaParams.topMargin = dp(context, 3);
        copy.addView(meta, metaParams);

        FrameLayout previewFrame = new FrameLayout(context);
        previewFrame.setBackground(BrowseUi.rounded(context,
                ZeroChillUi.color(context, R.color.zc_surface_pressed), 12));
        LinearLayout.LayoutParams previewParams =
                new LinearLayout.LayoutParams(dp(context, 112), -1);
        previewFrame.setVisibility(android.view.View.GONE);
        row.addView(previewFrame, previewParams);

        ImageView preview = new ImageView(context);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        preview.setContentDescription(null);
        previewFrame.addView(preview, new FrameLayout.LayoutParams(-1, -1));

        TextView favorite = SearchResultFavorites.create(context);
        row.addView(favorite, new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));
        SearchTextContrast.apply(card);
        SmartCacheIndicator indicator = new SmartCacheIndicator(context,true);
        avatarFrame.addView(indicator,new FrameLayout.LayoutParams(-1,-1));
        Holder holder = new Holder(card, avatar, preview, name, handle, meta, favorite);
        holder.cacheIndicator = indicator;
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        NativeContentItem item = items.get(position);
        holder.bound = item;
        holder.cacheIndicator.bind(OnlyFapCreatorResults.unresolved(item) ? "" : CreatorGallerySpec.from(item).sessionKey);
        fades.bind(holder.card, creatorKey(item));
        holder.name.setText(item.title);
        holder.handle.setText(creatorHandle(item));
        String status = availabilityLabels.get(creatorKey(item));
        String metadata = metaText(item);
        holder.meta.setText(status == null || status.equals(metadata) ? metadata
                : status + " · " + metadata);
        holder.card.setContentDescription(item.title + ", OnlyFap creator");
        holder.card.setOnClickListener(v -> open.accept(item));
        SearchResultFavorites.bind(holder.favorite, holder.card, item);
        if (holder.warm != null) holder.card.removeCallbacks(holder.warm);
        holder.warm = () -> {
            if (holder.bound != item || !holder.card.isAttachedToWindow()
                    || OnlyFapCreatorResults.unresolved(item)) return;
            CreatorGalleryPreloader.warm(holder.card.getContext(), item,
                    position < 3 ? CreatorGalleryPreloader.PRIORITY_HIGH
                            : CreatorGalleryPreloader.PRIORITY_NORMAL);
        };
        // Do not launch speculative gallery setup in the category layout traversal.
        holder.card.postDelayed(holder.warm, 220L);

        if (holder.portrait && holder.avatar instanceof GlobalSearchAdapter.RatioImage) {
            holder.card.setRadius(0f);
            SearchCardStyle.clipThumbnail(holder.avatar, 16);
            float hinted = item.aspectRatioHint > 0f ? item.aspectRatioHint : 1f;
            ((GlobalSearchAdapter.RatioImage) holder.avatar).setRatio(hinted);
        }

        String binding = CreatorAvatarFallback.bindingKey(item);
        if (!binding.equals(holder.imageUrl)) {
            holder.imageUrl = binding;
            load(holder.avatar, item, !holder.portrait, () -> binding.equals(holder.imageUrl));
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
        holder.favorite.setOnClickListener(null);
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private void load(ImageView target, NativeContentItem item, boolean circle,
                      java.util.function.BooleanSupplier current) {
        CreatorAvatarOverrideStore.Override custom = CreatorCoverArtwork.localOverride(target.getContext(), item);
        CreatorCoverArtwork.bind(target, CreatorCoverArtwork.singleGroup(item), custom, circle, true,
                circle ? "creator-search-avatar" : "creator-search-preview", current, resource -> {
                    if (!circle && resource != null && target instanceof GlobalSearchAdapter.RatioImage) {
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
        if (!query.isEmpty() && !query.equalsIgnoreCase(item.title)) {
            return "@" + query.replace(" ", "");
        }
        return "Creator";
    }

    private String metaText(NativeContentItem item) {
        List<String> sources = OnlyFapSearchSource.labels(item);
        if (sources.size() > 1) return String.join(" · ", sources);
        String description = item.description == null ? "" : item.description.trim();
        if (!description.isEmpty()) return description;
        String views = item.views == null ? "" : item.views.trim();
        if (!views.isEmpty()) return views + " posts";
        return OnlyFapCreatorResults.unresolved(item) ? "Name match · Profile not confirmed" : "Open unified gallery";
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
        final TextView handle;
        final TextView meta;
        final TextView favorite;
        String imageUrl;
        Runnable warm;
        NativeContentItem bound;
        boolean portrait;
        SmartCacheIndicator cacheIndicator;

        Holder(
                MaterialCardView card,
                ImageView avatar,
                ImageView preview,
                TextView name,
                TextView handle,
                TextView meta,
                TextView favorite
        ) {
            super(card);
            this.card = card;
            this.avatar = avatar;
            this.preview = preview;
            this.name = name;
            this.handle = handle;
            this.meta = meta;
            this.favorite = favorite;
        }
    }
}
