package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Creator identity and favorite action shared by the gallery header. */
final class CreatorProfileHeader extends LinearLayout {
    private final NativeContentItem creator;
    private final CreatorCatalog.FavoriteGroup artworkGroup;
    private final TextView favorite;
    private final LinearLayout actions;
    private final GradientDrawable wash = new GradientDrawable();
    private final int accent;
    static final int HERO_HEIGHT_DP = 336;
    static final int OVERLAY_HEIGHT_DP = 56;
    private final ImageView banner;
    private boolean swipeBannerSeeded;
    private SmartCacheIndicator cacheRing, compactCacheRing;
    private TextView cacheChip;
    private LinearLayout creatorMeta;
    private boolean plainCreator, cacheChipStart;
    private boolean cacheChipStyled;
    private String cacheProgressKey="";
    void bindCacheProgress(String key) { cacheProgressKey=key; if(cacheRing!=null)cacheRing.bind(key); if(compactCacheRing!=null)compactCacheRing.bind(key); }
    private final CreatorGalleryHero rotation;
    private final ExecutorService heroIo = Executors.newSingleThreadExecutor();
    private boolean detached;
    private boolean resumed;
    private FrameLayout compactFavorite;
    private ImageView compactAvatar;
    private ImageView compactFavoriteBadge;
    private android.content.SharedPreferences favoritePreferences;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener favoriteListener =
            (prefs, key) -> refresh();

    private final View.AccessibilityDelegate favoriteToggle = new View.AccessibilityDelegate() {
        @Override public void onInitializeAccessibilityNodeInfo(
                View host, android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setClassName(android.widget.ToggleButton.class.getName());
            info.setCheckable(true);
            info.setChecked(host.isSelected());
        }
    };

    CreatorProfileHeader(Context context, String title, String query, String url) {
        this(context, title, query, url, "");
    }

    CreatorProfileHeader(
            Context context,
            String title,
            String query,
            String url,
            String galleryCacheKey
    ) {
        this(context, title, query, url, galleryCacheKey, java.util.Collections.emptyList());
    }

    CreatorProfileHeader(Context context, String title, String query, String url,
                         String galleryCacheKey, java.util.List<String> aliases) {
        this(context, title, query, url, galleryCacheKey, aliases, false);
    }

    CreatorProfileHeader(Context context, String title, String query, String url,
                         String galleryCacheKey, java.util.List<String> aliases, boolean swipePreview) {
        super(context);
        setOrientation(VERTICAL);
        setBackgroundColor(Color.BLACK);

        NativeContentItem found = new NativeContentItem(
                NativeContentItem.KIND_CREATOR,
                title,
                url,
                "",
                "",
                "",
                "",
                "",
                query
        );
        PawchiveRepository.Creator pawchive = PawchiveRepository.profile(url, title);
        if (pawchive != null) found = PawchiveRepository.creatorItem(pawchive);
        String profileKey = OnlyFapCreatorResults.profileKey(url);
        NativeContentItem matching = null;
        for (NativeContentItem item : CreatorCatalog.all(context)) {
            if (WikiFeetRepository.isRetiredItem(item)) continue;
            if (!profileKey.isEmpty()) {
                if (profileKey.equals(OnlyFapCreatorResults.profileKey(item.url))) {
                    matching = item;
                    break;
                }
            } else if (CreatorFavoriteStore.key(item).equals(CreatorFavoriteStore.key(found))) {
                if (matching != null && !OnlyFapCreatorResults.key(matching)
                        .equals(OnlyFapCreatorResults.key(item))) {
                    matching = null;
                    break;
                }
                matching = item;
            }
        }
        creator = matching == null ? found : matching;
        CreatorCatalog.FavoriteGroup mergedGroup =
                CreatorMergeUi.findManualGroup(context, galleryCacheKey);
        artworkGroup = mergedGroup == null ? CreatorCoverArtwork.singleGroup(creator) : mergedGroup;

        accent = AppearanceTheme.accent(context);
        FrameLayout hero = new FrameLayout(context);
        hero.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {ColorUtils.blendARGB(0xff181026, accent, .17f), 0xff180e2a, Color.BLACK}));

        banner = new ImageView(context);
        banner.setScaleType(ImageView.ScaleType.CENTER_CROP);
        banner.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout artwork = new FrameLayout(context);
        hero.addView(artwork, new FrameLayout.LayoutParams(-1, -1));
        artwork.addView(banner, new FrameLayout.LayoutParams(-1, -1));
        ImageView secondBanner = new ImageView(context);
        secondBanner.setScaleType(ImageView.ScaleType.CENTER_CROP);
        secondBanner.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        artwork.addView(secondBanner, new FrameLayout.LayoutParams(-1, -1));
        rotation = new CreatorGalleryHero(banner, secondBanner);

        View shade = new View(context);
        shade.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        wash.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        tintArtwork(null);
        shade.setBackground(wash);
        hero.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        // The avatar and actions straddle the artwork fade above a full-width name.
        // Even a shared, favorited profile gets the same space for its title.
        LinearLayout identity = new LinearLayout(context);
        identity.setOrientation(VERTICAL);
        identity.setPadding(dp(16), 0, dp(16), dp(6));
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        identity.addView(row, new LayoutParams(-1, -2));

        ImageView avatar = new CreatorAvatarImageView(context);
        avatar.setTag("creator_profile_avatar");
        avatar.setBackground(BrowseUi.rounded(context, BrowseUi.SURFACE, 36));
        avatar.setClipToOutline(true);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setImageResource(R.drawable.ic_more_account);
        avatar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout cacheAvatarFrame = new FrameLayout(context);
        // Reserve the outer 4dp for actual Smart Cache progress.
        cacheAvatarFrame.setBackground(BrowseUi.rounded(context, Color.BLACK, 42));
        View halo = new View(context);
        halo.setBackground(OnlyFapEditorial.ring(context));
        cacheAvatarFrame.addView(halo, new FrameLayout.LayoutParams(dp(76), dp(76), Gravity.CENTER));
        cacheAvatarFrame.addView(avatar, new FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER));
        cacheRing = new SmartCacheIndicator(context, true);
        cacheAvatarFrame.addView(cacheRing, new FrameLayout.LayoutParams(-1, -1));
        row.addView(cacheAvatarFrame, new LayoutParams(dp(84), dp(84)));

        actions = new LinearLayout(context);
        actions.setOrientation(HORIZONTAL);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        actions.setPaddingRelative(dp(8), 0, 0, 0);
        row.addView(actions, new LayoutParams(0, -2, 1f));

        TextView name = BrowseUi.text(context, title, 28, Color.WHITE);
        name.setTag("creator_profile_title");
        OnlyFapEditorial.name(name);
        name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        name.setPadding(dp(2), dp(6), dp(4), dp(2));
        name.setShadowLayer(dp(5), 0, dp(1), Color.BLACK);
        androidx.core.view.ViewCompat.setAccessibilityHeading(name, true);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        identity.addView(name, new LayoutParams(-1, -2));

        LinearLayout meta = new LinearLayout(context);
        meta.setOrientation(HORIZONTAL);
        meta.setGravity(Gravity.CENTER_VERTICAL);

        TextView subtitle = BrowseUi.text(
                context,
                mergedGroup == null
                        ? "Creator"
                        : "Merged from " + mergedGroup.members.size() + " profiles",
                12,
                Color.rgb(205, 209, 216)
        );
        subtitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        meta.addView(subtitle, new LayoutParams(-2, -2));

        if (mergedGroup != null) {
            TextView mergeBadge = CreatorMergeUi.badge(context);
            CreatorMergeUi.bind(
                    mergeBadge,
                    mergedGroup,
                    () -> CreatorMergeUi.showMembers(context, mergedGroup)
            );
            LayoutParams mergeParams = new LayoutParams(-2, dp(22));
            mergeParams.setMarginStart(dp(7));
            meta.addView(mergeBadge, mergeParams);
        }
        // Reserve the same height for loading metadata and the ready cache action.
        if (mergedGroup == null) meta.setMinimumHeight(dp(48));
        identity.addView(meta, new LayoutParams(-1, -2));
        creatorMeta=meta;
        plainCreator=mergedGroup==null;
        cacheChip=BrowseUi.text(context,"",12,AppearanceTheme.accent(context));
        cacheChip.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        cacheChip.setGravity(Gravity.CENTER);
        cacheChip.setMaxLines(1);
        cacheChip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cacheChip.setMinHeight(dp(48));
        cacheChip.setFocusable(true);
        cacheChip.setVisibility(GONE);
        identity.addView(cacheChip, new LayoutParams(-2, -2));
        ZeroChillMotion.installPressFeedback(cacheChip);

        favorite = BrowseUi.action(context, "", "Favorite creator", v -> toggleFavorite());
        favorite.setTextSize(13);
        favorite.setSingleLine(true);
        favorite.setEllipsize(android.text.TextUtils.TruncateAt.END);
        favorite.setTag("creator_favorite");
        favorite.setAccessibilityDelegate(favoriteToggle);
        actions.addView(favorite, new LayoutParams(-2, dp(48)));

        FrameLayout.LayoutParams identityParams = new FrameLayout.LayoutParams(-1, -2);
        identityParams.gravity = Gravity.BOTTOM;
        hero.addView(identity, identityParams);

        addView(hero, new LayoutParams(-1, -1));
        setMinimumHeight(dp(OVERLAY_HEIGHT_DP));

        if (swipePreview) {
            if (!creator.imageUrl.isEmpty()) {
                Glide.with(avatar).load(withReferer(creator.imageUrl, creator.url))
                        .onlyRetrieveFromCache(true).disallowHardwareConfig().circleCrop().dontAnimate().into(avatar);
                Glide.with(banner).load(withReferer(creator.imageUrl, creator.url))
                        .onlyRetrieveFromCache(true).disallowHardwareConfig().centerCrop().dontAnimate().into(banner);
            }
        } else {
            loadAvatar(avatar);
            showHero(creator.imageUrl, creator.url);
            if (pawchive == null) loadOnlyHavenHero(query, url, aliases);
        }
        refresh();
    }

    void bindShare() {
        if (SharedContentReference.fromItem(creator) == null) return;
        ImageView share = new ImageView(getContext());
        share.setImageResource(R.drawable.ic_action_share);
        share.setColorFilter(Color.WHITE);
        share.setBackground(floatingAction(false));
        share.setPadding(dp(12), dp(12), dp(12), dp(12));
        share.setContentDescription("Share creator gallery");
        share.setFocusable(true);
        share.setOnClickListener(v -> {
            if (getContext() instanceof android.app.Activity)
                ShitTokShareSheet.share((android.app.Activity) getContext(), creator);
        });
        ZeroChillMotion.installPressFeedback(share);
        LayoutParams shareParams = new LayoutParams(dp(48), dp(48));
        shareParams.setMarginEnd(dp(8));
        actions.addView(share, 0, shareParams);
    }

    private Drawable floatingAction(boolean selected) {
        int fill = selected ? accent : ColorUtils.setAlphaComponent(AppearanceTheme.surface(getContext()),
                Math.round(184 + 68 * AppearanceTheme.menuTint(getContext())));
        GradientDrawable shape = BrowseUi.rounded(getContext(), fill, 24);
        shape.setStroke(dp(1), selected ? accent : 0x48ffffff);
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33ffffff), shape, null);
    }

    /** Tint the scrim from the already bound avatar, leaving controls in the user's accent. */
    private void tintArtwork(Drawable artwork) {
        int tint = OnlyFapEditorial.tone(getContext(), artwork);
        int midnight = ColorUtils.blendARGB(0xff150b26, tint, .23f);
        wash.setColors(new int[] {0x50000000, Color.TRANSPARENT, 0x16000000,
                ColorUtils.setAlphaComponent(midnight, 108), 0xef040208, Color.BLACK});
    }

    TextView cacheAction(Runnable click) {
        cacheChip.setOnClickListener(v->click.run());
        return cacheChip;
    }

    void renderCacheChip(String label, boolean start, boolean visible) {
        if(cacheChip==null)return;
        cacheChip.setVisibility(visible?VISIBLE:GONE);
        if(plainCreator)creatorMeta.setVisibility(visible?GONE:VISIBLE);
        if(!visible)return;
        if(!label.contentEquals(cacheChip.getText()))cacheChip.setText(label);
        cacheChip.setContentDescription(start?"Prepare gallery in the background":label+", open Smart Cache");
        if(cacheChipStyled&&cacheChipStart==start)return;
        cacheChipStyled=true;cacheChipStart=start;
        Drawable bolt = getContext().getDrawable(R.drawable.ic_smart_cache_bolt).mutate();
        bolt.setBounds(0, 0, dp(18), dp(18));
        bolt.setTint(ColorUtils.blendARGB(accent, Color.WHITE, .48f));
        Drawable arrow = getContext().getDrawable(R.drawable.ic_more_chevron).mutate();
        arrow.setBounds(0, 0, dp(16), dp(16));
        cacheChip.setCompoundDrawablesRelative(bolt, null, arrow, null);
        cacheChip.setCompoundDrawablePadding(dp(5));
        cacheChip.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {
                ColorUtils.blendARGB(0xff120f1b, accent, start ? .43f : .24f), 0xff15111e});
        bg.setCornerRadius(dp(24));
        bg.setStroke(dp(1), ColorUtils.setAlphaComponent(accent, start ? 190 : 130));
        cacheChip.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33ffffff), bg, null));
        cacheChip.setPadding(dp(14), dp(4), dp(14), dp(4));
    }

    private void loadOnlyHavenHero(String query, String selectedUrl, java.util.List<String> aliases) {
        boolean verifiedTerm = aliases != null && !aliases.isEmpty();
        String cleanQuery = verifiedTerm ? aliases.get(0) : query == null ? "" : query.trim();
        String selectedOnlyHaven = OnlyHavenRepository.isOnlyHavenUrl(selectedUrl)
                ? OnlyFapCreatorResults.profileKey(selectedUrl) : "";
        if (cleanQuery.length() < 2) return;
        Context appContext = getContext().getApplicationContext();
        heroIo.execute(() -> {
            try {
                OnlyHavenRepository repository = new OnlyHavenRepository();
                List<OnlyHavenRepository.Creator> matches =
                        repository.searchGalleryCreators(appContext, cleanQuery, 6);
                if (matches == null) return;
                for (OnlyHavenRepository.Creator match : matches) {
                    if (!selectedOnlyHaven.isEmpty() && !selectedOnlyHaven.equals(
                            OnlyFapCreatorResults.profileKey(match.url))) continue;
                    if (selectedOnlyHaven.isEmpty() && verifiedTerm
                            && !CreatorGalleryMatch.handle(cleanQuery).isEmpty()
                            && CreatorGalleryMatch.onlyHavenRank(match, cleanQuery) != CreatorGalleryMatch.HANDLE) {
                        continue;
                    }
                    if (creator.imageUrl.isEmpty()) post(() -> showHero(match.imageUrl, match.url));
                    String heroUrl = repository.creatorHeaderUrl(match);
                    if (heroUrl.isEmpty()) return;
                    post(() -> showHero(heroUrl, match.url));
                    return;
                }
            } catch (IOException ignored) {
            }
        });
    }

    void seedSwipeBanner(ShitTokCreatorGalleryPreloader.Preview prepared) {
        if (swipeBannerSeeded || prepared == null || prepared.banner == null) return;
        swipeBannerSeeded = true;
        // The preview's cache-only banner request must not replace the chosen banner.
        Glide.with(banner).clear(banner);
        rotation.seed(prepared.artwork.get(prepared.banner.url), prepared.banner);
    }

    void setGalleryItems(List<NativeContentItem> items, boolean append) { rotation.items(items, append); }

    void setActive(boolean active) {
        resumed = active;
        rotation.active(active && getVisibility() == View.VISIBLE);
    }

    void setExpanded(boolean expanded) {
        setVisibility(expanded ? View.VISIBLE : View.INVISIBLE);
        rotation.active(resumed && expanded);
    }

    private void showHero(String heroUrl, String referer) {
        if (!detached) rotation.fallback(heroUrl, referer);
    }

    private GlideUrl withReferer(String imageUrl, String referer) {
        LazyHeaders.Builder headers = new LazyHeaders.Builder();
        if (referer != null && !referer.trim().isEmpty()) {
            headers.addHeader("Referer", referer);
        }
        return new GlideUrl(imageUrl, headers.build());
    }

    private void loadAvatar(ImageView avatar) {
        CreatorCoverArtwork.bind(avatar, artworkGroup,
                CreatorCoverArtwork.localOverride(getContext(), creator),
                true, true, "gallery-header-avatar", () -> !detached,
                avatar == compactAvatar ? null : this::tintArtwork);
    }

    void bindCompactFavorite(FrameLayout action,FrameLayout avatarAction) {
        compactFavorite = action;
        action.setFocusable(true);
        action.setAccessibilityDelegate(favoriteToggle);

        FrameLayout ring = new FrameLayout(getContext());
        ring.setTag("creator_favorite_ring");
        GradientDrawable outline = BrowseUi.rounded(getContext(), Color.BLACK, 18);
        outline.setStroke(dp(1), AppearanceTheme.accent(getContext()));
        ring.setBackground(outline);
        ring.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        avatarAction.addView(ring,new FrameLayout.LayoutParams(dp(36),dp(36),Gravity.CENTER));

        compactAvatar = new CreatorAvatarImageView(getContext());
        compactAvatar.setTag("creator_favorite_avatar");
        compactAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        compactAvatar.setBackground(BrowseUi.rounded(getContext(), BrowseUi.SURFACE, 16));
        compactAvatar.setClipToOutline(true);
        compactAvatar.setImageResource(R.drawable.ic_more_account);
        ring.addView(compactAvatar,new FrameLayout.LayoutParams(dp(30),dp(30),Gravity.CENTER));
        compactCacheRing=new SmartCacheIndicator(getContext(),true);
        ring.addView(compactCacheRing,new FrameLayout.LayoutParams(-1,-1));
        compactCacheRing.bind(cacheProgressKey);
        loadAvatar(compactAvatar);

        compactFavoriteBadge=new ImageView(getContext());
        compactFavoriteBadge.setTag("creator_favorite_badge");
        compactFavoriteBadge.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        action.addView(compactFavoriteBadge,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
        ZeroChillMotion.installPressFeedback(action);
        action.setOnClickListener(v -> toggleFavorite());
        refresh();
    }

    void toggleFavorite() {
        LibrarySaveActions.toggleCreator(getContext(), creator, this::refresh);
    }

    boolean isFavoriteOffscreen(int verticalOffset) {
        android.graphics.Rect bounds = new android.graphics.Rect();
        favorite.getDrawingRect(bounds);
        offsetDescendantRectToMyCoords(favorite, bounds);
        return favorite.getHeight() > 0 && bounds.bottom + verticalOffset <= 0;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        favoritePreferences = getContext().getSharedPreferences("creator_favorites", Context.MODE_PRIVATE);
        favoritePreferences.registerOnSharedPreferenceChangeListener(favoriteListener);
        refresh();
    }

    void refresh() {
        boolean saved = CreatorFavoriteStore.contains(getContext(), creator);
        favorite.setText(saved ? "★  Favorited" : "☆  Favorite");
        favorite.setTextColor(saved ? AppearanceTheme.onAccent(getContext()) : Color.WHITE);
        favorite.setBackground(floatingAction(saved));
        String description = (saved ? "Unfavorite " : "Favorite ") + creator.title;
        favorite.setContentDescription(description);
        favorite.setSelected(saved);
        if (compactFavorite != null) {
            compactFavoriteBadge.setImageResource(saved?R.drawable.ic_action_heart_filled:R.drawable.ic_action_heart_outline);
            compactFavoriteBadge.setColorFilter(AppearanceTheme.reaction(getContext(), saved));
            compactFavorite.setContentDescription(description);
            compactFavorite.setSelected(saved);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        detached = true;
        if (favoritePreferences != null) favoritePreferences.unregisterOnSharedPreferenceChangeListener(favoriteListener);
        heroIo.shutdownNow();
        if (compactAvatar != null) {
            CreatorCoverArtwork.cancel(compactAvatar);
            Glide.with(compactAvatar).clear(compactAvatar);
        }
        rotation.close();
        super.onDetachedFromWindow();
    }

    private int dp(int value) {
        return BrowseUi.dp(getContext(), value);
    }
}
