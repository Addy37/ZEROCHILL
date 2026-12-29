package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions;
import com.bumptech.glide.request.FutureTarget;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.google.android.material.card.MaterialCardView;
import com.webapp.crazyshit.OnlyFapEditorial.Format;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Cinematic creator-discovery landing page for OnlyFap.
 *
 * Creator cards always open the existing unified creator gallery. The hero prefers
 * high-resolution creator gallery artwork, with wide headers and avatars as fallbacks.
 */
final class OnlyFapHubView extends FrameLayout {
    interface Listener {
        void onOpenCreator(NativeContentItem creator);

        default void onOpenCreator(NativeContentItem creator, View anchor) { onOpenCreator(creator); }

        default void onOpenFavoriteCreator(CreatorCatalog.FavoriteGroup group, View anchor) {
            onOpenFavoriteCreator(group);
        }

        default void onOpenFavoriteCreator(CreatorCatalog.FavoriteGroup group) {
            if (group != null) onOpenCreator(group.item);
        }

        void onSearch();

        default void onSearch(View anchor) { onSearch(); }

        default void onMore() {
        }

        default void onMore(View anchor) {
            onMore();
        }

        void onViewAllFavorites();
    }

    private HeaderProfileAvatar profileAvatar;
    private TextView preferenceSelector;
    private Runnable preferenceChanged;
    private ContentPreference discoveryPreference = ContentPreference.ALL;
    private ContentPreference publishedPreference;

    void setPreferenceChanged(Runnable changed) { preferenceChanged = changed; }

    void preparePreference(ContentPreference mode) {
        if (discoveryPreference != mode) {
            cancelHeroMorphForSelection();
            // A source selection must never leave the last source's artwork on the new page.
            preferenceHeroPending = !mode.onlyFapSource() && (preferenceHeroPending || heroArtworkReady);
            rememberFilteredHeroPool();
            discoveryPreference = mode;
            recent.clear();
            pendingRestoreState = null;
            scroll.scrollTo(0, 0);
            for (CreatorShelf shelf : new CreatorShelf[]{trendingShelf, newShelf, hotShelf, popularShelf, recentShelf})
                ((LinearLayoutManager) shelf.rail.getLayoutManager()).scrollToPositionWithOffset(0, 0);
            ContentPreferenceUi.clearPresentation(this);
            clear();
        }
        bindSelector();
        pulsePreferenceSelector();
        if (trendingShelf != null) {
            if (mode == ContentPreference.ALL) {
                shelfCopy(trendingShelf, "Discover", "Fresh picks each visit");
                shelfCopy(newShelf, "New Creators", null);
                shelfCopy(hotShelf, "Hot", null);
                shelfCopy(popularShelf, "Popular", null);
            } else if (mode.onlyFapSource()) {
                shelfCopy(trendingShelf, "Discover", mode.label);
                shelfCopy(newShelf, "Popular", mode.label);
                shelfCopy(hotShelf, "Explore", mode.label);
            } else if (mode == ContentPreference.PAWCHIVE) {
                shelfCopy(trendingShelf, "Popular", "Most favorited on Pawchive");
                shelfCopy(newShelf, "Patreon", null);
                shelfCopy(hotShelf, "Fanbox", null);
                shelfCopy(popularShelf, "Explore", "A rotating selection of creators");
            } else {
                shelfCopy(trendingShelf, "Featured " + mode.label, "OnlyHaven · " + mode.label);
                shelfCopy(newShelf, "Explore " + mode.label, null);
                shelfCopy(hotShelf, "More " + mode.label, null);
            }
        }
    }

    private void shelfCopy(CreatorShelf shelf, String title, String subtitle) {
        OnlyFapShelfHeading.bind((TextView) shelf.container.getChildAt(0), title, interfaceStyle);
        shelf.rail.invalidateItemDecorations();
        shelf.subtitle = subtitle;
        bindShelfSubtitle(shelf, title);
        shelf.rail.setContentDescription(title.equals("New Creators") ? "New creators shelf" : title + " creators shelf");
    }

    private void bindShelfSubtitle(CreatorShelf shelf, String title) {
        String subtitle = shelf.subtitle;
        if (interfaceStyle == InterfaceStyle.CLASSIC && TextUtils.isEmpty(subtitle)) {
            switch (title) {
                case "New Creators": subtitle = "Recently added creators"; break;
                case "Hot": subtitle = "Creators getting attention right now"; break;
                case "Popular": subtitle = "Popular across OnlyFap sources"; break;
            }
        }
        TextView hint = (TextView) shelf.container.getChildAt(1);
        hint.setText(subtitle);
        hint.setVisibility(TextUtils.isEmpty(subtitle) ? GONE : VISIBLE);
    }

    private void presentPreference() {
        if (active && heroMorph == null && heroArtworkReady && !preferenceHeroPending
                && discoveryPreference == ContentPreference.getOnlyFap(getContext()))
            ContentPreferenceUi.present(this, false, preferenceSelector);
    }

    // Compatibility entry point for a complete single category batch, including existing hero probes.
    void setPreferenceCreators(List<NativeContentItem> items) {
        setPreferenceShelf(discoveryPreference, 0, items, false);
        finishPreferenceShelves(discoveryPreference, false);
    }

    void setPreferenceShelf(ContentPreference mode, int index, List<NativeContentItem> items, boolean failed) {
        if (closed || mode == ContentPreference.ALL || mode != discoveryPreference
                || mode != ContentPreference.getOnlyFap(getContext())) return;
        if (index < 0 || index >= OnlyFapCategoryLoader.shelfCount(mode) || failed) return;
        List<NativeContentItem> result = safe(items);
        if (mode.onlyFapSource()) {
            result = new ArrayList<>(result);
            result.removeIf(item -> !OnlyFapSourceShelves.accepts(mode, item));
        }
        CreatorShelf shelf;
        if (index == 0) { trendingItems = result; shelf = trendingShelf; }
        else if (index == 1) { newItems = result; shelf = newShelf; }
        else if (index == 2) { hotItems = result; shelf = hotShelf; }
        else { popularItems = result; shelf = popularShelf; }
        presentShelf(shelf, result);
        // A same-mode background refresh may overlap the previous page boundaries.
        Set<String> visible = new HashSet<>();
        trendingItems = uniquePreferenceShelf(trendingItems, trendingShelf, visible);
        newItems = uniquePreferenceShelf(newItems, newShelf, visible);
        hotItems = uniquePreferenceShelf(hotItems, hotShelf, visible);
        if (mode == ContentPreference.PAWCHIVE)
            popularItems = uniquePreferenceShelf(popularItems, popularShelf, visible);
        // Hero membership grows without clearing qualified slots or restarting Liquid Rift.
        List<NativeContentItem> category = new ArrayList<>(trendingItems);
        category.addAll(newItems);
        category.addAll(hotItems);
        if (mode == ContentPreference.PAWCHIVE) category.addAll(popularItems);
        OnlyFapHeroPolicy.appendUniqueCreators(category, heroDiscoveryItems);
        discoverCandidates = category;
        heroCategoryRevision++;
        restoreFilteredHeroPool();
        if (!category.isEmpty()) {
            publishedPreference = mode;
            scroll.setSectionVisibility(loadingLabel, View.GONE);
            requestStartupHero();
            refreshHeroCandidates();
        }
        refreshFavorites();
    }

    private List<NativeContentItem> uniquePreferenceShelf(List<NativeContentItem> items,
            CreatorShelf shelf, Set<String> visible) {
        List<NativeContentItem> unique = new ArrayList<>();
        for (NativeContentItem item : items)
            if (visible.add(OnlyFapCategoryLoader.identity(item))) unique.add(item);
        if (unique.size() != items.size()) {
            presentShelf(shelf, unique);
        }
        return unique;
    }

    void finishPreferenceShelves(ContentPreference mode, boolean failed) {
        if (closed || mode == ContentPreference.ALL || mode != discoveryPreference
                || mode != ContentPreference.getOnlyFap(getContext())) return;
        shelvesFinished = true;
        heroCategoryRevision++;
        publishedPreference = mode;
        loadingLabel.setText(failed
                ? "Some creators could not load. Tap to retry."
                : "No creators available for " + mode.label + ". Tap to retry.");
        boolean canRetry = failed || itemCount() == 0;
        loadingLabel.setState(canRetry, false);
        scroll.setSectionVisibility(loadingLabel, canRetry ? View.VISIBLE : View.GONE);
        loadingLabel.setClickable(canRetry);
        loadingLabel.setFocusable(canRetry);
        refreshHeroCandidates();
        applyPendingRestoreState();
        if (discoverCandidates.isEmpty() && (!active || heroDiscoveryExhausted)) showPreferenceEmptyState();
        if (active) post(this::presentPreference);
    }

    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";
    private static final long HERO_ROTATION_MS = 13_000L;
    private static final int ROTATE_HERO = 1;
    private static final int HERO_MAX_ITEMS = 8;
    private static final int HERO_SEARCH_LIMIT = 180;
    private static final int HERO_DISCOVERY_FIRST_PAGE = 2;
    private static final int HERO_DISCOVERY_LAST_PAGE = 8;
    private static final int HERO_ORIGINAL_CHECKS_PER_PAGE = 4;
    private static final int HERO_ONLYHAVEN_MEDIA_SAMPLE = 24;
    // Shelf paging is independent of hero paging. Bound extra category work to 128 creators.
    private static final int HERO_CATEGORY_LAST_OFFSET = 160;
    private static final int HERO_CATEGORY_FIRST_OFFSET = OnlyFapCategoryLoader.PAGE_SIZE * OnlyFapCategoryLoader.SHELF_COUNT;

    interface CategoryHeroSource {
        OnlyHavenRepository.CategoryPage category(ContentPreference mode, int limit, int offset) throws IOException;
        OnlyHavenRepository.MediaPage media(OnlyHavenRepository.Creator creator, int page, int limit) throws IOException;
    }
    private CategoryHeroSource categoryHeroSource = new CategoryHeroSource() {
        private final OnlyHavenRepository repository = new OnlyHavenRepository();
        public OnlyHavenRepository.CategoryPage category(ContentPreference mode, int limit, int offset) throws IOException {
            return repository.fetchCategoryPage(getContext().getApplicationContext(), mode, limit, offset);
        }
        public OnlyHavenRepository.MediaPage media(OnlyHavenRepository.Creator creator, int page, int limit)
                throws IOException {
            return repository.fetchCreatorMediaPage(getContext().getApplicationContext(), creator, page, limit);
        }
    };
    private int heroCategoryOffset = HERO_CATEGORY_FIRST_OFFSET;
    private int heroCategoryRevision;
    // Metadata only. No resource/drawable survives its Glide owner in these mode-specific pools.
    private final java.util.EnumMap<ContentPreference, List<HeroCandidate>> filteredHeroPools =
            new java.util.EnumMap<>(ContentPreference.class);

    private final Listener listener;
    private final HomeScrollView scroll;
    private final ExecutorService shelfIo = Executors.newSingleThreadExecutor();
    private final LinearLayout content;
    private final LinearLayout body;
    private final MaterialCardView heroCard;
    private boolean brandedTitles;
    private InterfaceStyle interfaceStyle = InterfaceStyle.ZEROCHILL;
    private TextView heroBrand, favoriteAll, favoriteHint;
    private LinearLayout heroCopy;
    private ImageView heroImage;
    private ImageView preferenceImage;
    private boolean preferenceHeroPending;
    private boolean heroArtworkReady;
    private android.animation.ValueAnimator heroMorph;
    private android.graphics.drawable.TransitionDrawable heroCrossfade;
    private final Runnable crossfadeCleanup = this::completeHeroCrossfade;
    private int artworkRequestId;
    private android.animation.ValueAnimator selectorPulse;
    private float riftProgress;
    private int deferredHeroIndex = -1;
    private final android.animation.ArgbEvaluator selectorColors = new android.animation.ArgbEvaluator();
    private static final long LIQUID_RIFT_MS = 1040L;
    private android.widget.ProgressBar preferenceLoading;
    private TextView previousHeroTitle, previousHeroHint;
    private FrameLayout heroFrame, heroImages;
    private final TextView heroTitle;
    private final TextView heroHint;
    private final TextView heroAction;
    private final OnlyFapHeroIndicators heroDots;
    private OnlyFapHeroRippleView heroRipple;
    private android.animation.Animator heroCircularReveal;
    private ImageView heroRevealOutgoing;
    private final Runnable circularRevealCleanup = this::completeHeroCircularReveal;
    private final OnlyFapLoadingLabel loadingLabel;
    private final LinearLayout favoritesSection;
    private final LinearLayout favoritesRail;
    private final HorizontalScrollView favoriteScroll;
    private final CreatorShelf trendingShelf;
    private final CreatorShelf newShelf;
    private final CreatorShelf hotShelf;
    private final CreatorShelf popularShelf;
    private final CreatorShelf recentShelf;
    // Scoped to this hub and filter. Never persisted, included in discovery, or used to seed heroes.
    private final List<NativeContentItem> recent = new ArrayList<>();
    private final View heroShade;
    private boolean drifting;
    private final ColdTabSnapshot coldSnapshot;
    private long openStartedAt = -1;
    private boolean openedBefore;
    private String openTimingLabel;
    private boolean openDrawRecorded, openUsableRecorded, openFinishedRecorded;
    private final android.view.ViewTreeObserver.OnPreDrawListener openDrawListener = () -> {
        recordOpenProgress();
        return true;
    };

    private final Handler heroHandler = new Handler(Looper.getMainLooper(), this::rotateHero);
    private final Handler heroRefreshHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService metadataIo = Executors.newSingleThreadExecutor();
    // Startup must not queue behind catalog/favorite grouping or persistence.
    private final ExecutorService startupIo = Executors.newSingleThreadExecutor();
    private final ExecutorService heroIo = Executors.newSingleThreadExecutor();
    private final ExecutorService heroDiscoveryIo = Executors.newSingleThreadExecutor();
    private final Set<String> requestedHeroCreators = new HashSet<>();
    private final Set<String> rejectedHeroUrls = new HashSet<>();
    private final List<HeroCandidate> heroItems = new ArrayList<>();
    private final List<NativeContentItem> heroDiscoveryItems = new ArrayList<>();

    private List<NativeContentItem> discoverCandidates = Collections.emptyList();
    private List<NativeContentItem> trendingItems = Collections.emptyList();
    private List<NativeContentItem> newItems = Collections.emptyList();
    private List<NativeContentItem> hotItems = Collections.emptyList();
    private List<NativeContentItem> popularItems = Collections.emptyList();
    private boolean shelvesFinished;
    private HeroCandidate heroItem;
    private HeroCandidate pendingHero;
    private boolean pendingHeroAnimate;
    private volatile int heroDecodeWidth, heroDecodeHeight;
    private final Set<FutureTarget<Drawable>> qualificationTargets = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private HeroCandidate startupHero;
    private boolean startupRequested;
    private int heroIndex = -1;
    private int heroResolveInFlight;
    private int heroDiscoveryNextPage = HERO_DISCOVERY_FIRST_PAGE;
    private boolean heroDiscoveryLoading;
    private boolean heroDiscoveryExhausted;
    private volatile boolean active;
    private PrimaryTabWorkQueue.Scheduler work = (key, task) -> post(task);
    private boolean heroSelectionLoading;
    private boolean favoritesLoading;
    private boolean favoritesDirty = true;
    private List<String> favoriteInputs;
    private final List<android.content.SharedPreferences> favoritePreferences = new ArrayList<>();
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener favoriteInvalidation =
            (prefs, key) -> {
                this.favoritesDirty = true;
                if (this.active) work.schedule("favorite-refresh", this::refreshFavorites);
            };

    void setWorkScheduler(PrimaryTabWorkQueue.Scheduler scheduler) { work = scheduler; }
    private volatile boolean closed;
    private volatile int heroGeneration;
    private java.util.concurrent.Future<?> startupTask, selectionTask, resolutionTask, discoveryTask;
    private volatile boolean fapelloPostsBlocked;
    private Bundle pendingRestoreState;

    OnlyFapHubView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setBackgroundColor(ZeroChillUi.background(context));

        scroll = new HomeScrollView(context);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 0, 0, dp(36));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));

        heroCard = new MaterialCardView(context);
        ZeroChillUi.styleMediaCard(heroCard, R.dimen.zc_radius_large);
        heroCard.setRadius(0f);
        heroCard.setStrokeWidth(0);
        heroCard.setCardElevation(0f);
        heroCard.setClickable(true);
        heroCard.setFocusable(true);
        heroCard.setContentDescription("OnlyFap featured creator");
        ZeroChillMotion.installPressFeedback(heroCard);

        heroFrame = new FrameLayout(context);
        heroCard.addView(heroFrame, new MaterialCardView.LayoutParams(-1, -1));

        heroImages = new FrameLayout(context);
        heroFrame.addView(heroImages, new FrameLayout.LayoutParams(-1, -1));
        heroImage = new LiquidRiftImageView(context);
        heroImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        heroImage.setBackground(new ColorDrawable(0xff140e1c));
        heroImage.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        heroImages.addView(heroImage, new FrameLayout.LayoutParams(-1, -1));
        preferenceImage = new LiquidRiftImageView(context);
        preferenceImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        preferenceImage.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        preferenceImage.setAlpha(0f);
        heroImages.addView(preferenceImage, new FrameLayout.LayoutParams(-1, -1));

        heroRipple = new OnlyFapHeroRippleView(context);
        heroFrame.addView(heroRipple, new FrameLayout.LayoutParams(-1, -1));

        heroShade = new View(context);
        heroShade.setBackground(OnlyFapEditorial.shade(context, null));
        heroShade.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        heroFrame.addView(heroShade, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout heroBar = new LinearLayout(context);
        heroBar.setOrientation(LinearLayout.HORIZONTAL);
        heroBar.setGravity(Gravity.CENTER_VERTICAL);
        heroBar.setPadding(dp(20), dp(5), dp(12), 0);

        heroBrand = text("OnlyFap", 28f, Color.WHITE);
        heroBrand.setText(ZeroChillUi.sectionTitle(context, "OnlyFap", 4, 7));
        ZeroChillTypography.apply(heroBrand, ZeroChillTypography.Role.DISPLAY);
        heroBrand.setSingleLine(true);
        heroBrand.setShadowLayer(dp(8), 0f, dp(2), Color.argb(150, 0, 0, 0));
        heroBar.addView(heroBrand, new LinearLayout.LayoutParams(0, dp(58), 1f));

        ImageView heroSearch = new ImageView(context);
        heroSearch.setImageResource(R.drawable.ic_nav_search);
        heroSearch.setPadding(dp(10), dp(10), dp(10), dp(10));
        heroSearch.setColorFilter(Color.WHITE);
        heroSearch.setClickable(true);
        heroSearch.setFocusable(true);
        heroSearch.setContentDescription("Search OnlyFap creators");
        heroSearch.setOnClickListener(v -> listener.onSearch(v));
        ZeroChillMotion.installPressFeedback(heroSearch);
        heroBar.addView(heroSearch, new LinearLayout.LayoutParams(dp(48), dp(48)));

        if (context instanceof android.app.Activity) {
            profileAvatar = new HeaderProfileAvatar((android.app.Activity) context);
            heroBar.addView(profileAvatar, new LinearLayout.LayoutParams(dp(48), dp(48)));
        }

        ImageView heroMore = new ImageView(context);
        heroMore.setImageResource(R.drawable.ic_more_overflow);
        heroMore.setPadding(dp(10), dp(10), dp(10), dp(10));
        heroMore.setColorFilter(Color.WHITE);
        heroMore.setClickable(true);
        heroMore.setFocusable(true);
        heroMore.setContentDescription("OnlyFap More");
        heroMore.setOnClickListener(v -> listener.onMore(v));
        ZeroChillMotion.installPressFeedback(heroMore);
        LinearLayout.LayoutParams heroMoreParams =
                new LinearLayout.LayoutParams(dp(48), dp(48));
        heroMoreParams.setMarginStart(dp(2));
        heroBar.addView(heroMore, heroMoreParams);

        preferenceSelector = text("", 13f, AppearanceTheme.accent(getContext()));
        preferenceSelector.setGravity(Gravity.CENTER);
        preferenceSelector.setPadding(dp(8), dp(8), dp(8), dp(8));
        preferenceSelector.setMinimumHeight(dp(48));
        preferenceSelector.setClickable(true);
        preferenceSelector.setFocusable(true);
        bindSelector();
        preferenceSelector.setOnClickListener(v -> ContentPreferenceUi.chooseAnchored(preferenceSelector, () -> {
            bindSelector();
            if (preferenceChanged != null) preferenceChanged.run();
            pulsePreferenceSelector(); // Refresh may synchronously clear the hub a second time.
        }));
        ZeroChillMotion.installPressFeedback(preferenceSelector);

        heroFrame.addView(heroBar, new FrameLayout.LayoutParams(
                -1,
                dp(64),
                Gravity.TOP
        ));

        heroDots = new OnlyFapHeroIndicators(context);
        heroDots.setListener(position -> {
            if (active && !closed && !preferenceHeroPending) showHero(position, true);
        });
        heroDots.setVisibility(View.GONE);

        heroCopy = new LinearLayout(context);
        heroCopy.setOrientation(LinearLayout.VERTICAL);
        heroCopy.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        heroCopy.setPadding(dp(12), dp(16), dp(12), dp(4));
        heroFrame.addView(heroCopy,
                new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        heroTitle = text("Discover creators", 35f, Color.WHITE);
        OnlyFapEditorial.name(heroTitle);
        heroTitle.setPadding(dp(4), 0, dp(4), dp(3));
        heroTitle.setTextAlignment(TEXT_ALIGNMENT_CENTER);
        heroTitle.setShadowLayer(dp(8), 0f, dp(2), Color.argb(160, 0, 0, 0));
        heroTitle.setMaxLines(2);
        heroTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams heroTitleParams = new LinearLayout.LayoutParams(-1, -2);
        heroTitleParams.topMargin = dp(4);
        FrameLayout titleLayers = new FrameLayout(context);
        titleLayers.addView(heroTitle, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        previousHeroTitle = text("", 35f, Color.WHITE);
        OnlyFapEditorial.name(previousHeroTitle);
        previousHeroTitle.setPadding(dp(4), 0, dp(4), dp(3));
        previousHeroTitle.setMaxLines(2);
        previousHeroTitle.setEllipsize(TextUtils.TruncateAt.END);
        previousHeroTitle.setShadowLayer(dp(8), 0f, dp(2), Color.argb(160, 0, 0, 0));
        previousHeroTitle.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        previousHeroTitle.setVisibility(View.GONE);
        titleLayers.addView(previousHeroTitle, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        heroCopy.addView(titleLayers, heroTitleParams);

        heroHint = text(
                "Your next favorite creator.",
                13f,
                ZeroChillUi.color(context, R.color.zc_text_secondary)
        );
        heroHint.setGravity(Gravity.CENTER);
        heroHint.setTextAlignment(TEXT_ALIGNMENT_CENTER);
        heroHint.setMaxLines(2);
        heroHint.setLineSpacing(0f, 1.05f);
        heroHint.setTextColor(0xfff0eaf6);
        LinearLayout.LayoutParams heroHintParams = new LinearLayout.LayoutParams(-1, -2);
        heroHintParams.topMargin = dp(3);
        FrameLayout hintLayers = new FrameLayout(context);
        hintLayers.addView(heroHint, new FrameLayout.LayoutParams(-1, -2));
        previousHeroHint = text("", 13f, ZeroChillUi.color(context, R.color.zc_text_secondary));
        previousHeroHint.setGravity(Gravity.CENTER);
        previousHeroHint.setMaxLines(2);
        previousHeroHint.setLineSpacing(0f, 1.05f);
        previousHeroHint.setTextColor(0xfff0eaf6);
        previousHeroHint.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        previousHeroHint.setVisibility(View.GONE);
        hintLayers.addView(previousHeroHint, new FrameLayout.LayoutParams(-1, -2));
        heroCopy.addView(hintLayers, heroHintParams);

        LinearLayout heroActions = new LinearLayout(context);
        heroActions.setOrientation(LinearLayout.HORIZONTAL);
        heroActions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams heroActionsParams = new LinearLayout.LayoutParams(-2, -2);
        heroActionsParams.topMargin = dp(13);
        heroActionsParams.gravity = Gravity.CENTER_HORIZONTAL;
        heroCopy.addView(heroActions, heroActionsParams);

        heroAction = text("VIEW GALLERY", 13f, Color.WHITE);
        heroAction.setTypeface(null, android.graphics.Typeface.BOLD);
        heroAction.setGravity(Gravity.CENTER);
        heroAction.setVisibility(View.GONE);
        applyHeroActionAccent();
        heroAction.setMinimumHeight(dp(48));
        heroAction.setLetterSpacing(.055f);
        heroAction.setMaxLines(1);
        heroAction.setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1, android.util.TypedValue.COMPLEX_UNIT_DIP);
        ZeroChillMotion.installPressFeedback(heroAction);
        heroAction.setContentDescription("Open featured creator gallery");
        // Balance the selector's reserved loading slot so the pair stays centered while switching.
        heroActions.setPaddingRelative(dp(26), 0, 0, 0);
        heroActions.addView(heroAction, new LinearLayout.LayoutParams(dp(150), dp(48)));
        LinearLayout.LayoutParams selectorParams = new LinearLayout.LayoutParams(dp(72), dp(48));
        selectorParams.setMarginStart(dp(8));
        heroActions.addView(preferenceSelector, selectorParams);
        preferenceLoading = new android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleSmall);
        preferenceLoading.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(
                ZeroChillUi.color(context, R.color.zc_cyan)));
        preferenceLoading.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams busyParams = new LinearLayout.LayoutParams(dp(18), dp(18));
        busyParams.setMarginStart(dp(8));
        heroActions.addView(preferenceLoading, busyParams);

        LinearLayout.LayoutParams heroDotsParams =
                new LinearLayout.LayoutParams(-2, dp(28));
        heroDotsParams.topMargin = dp(6);
        heroDotsParams.gravity = Gravity.CENTER_HORIZONTAL;
        heroCopy.addView(heroDots, heroDotsParams);

        HorizontalSwipeFrameLayout heroSwipe = new HorizontalSwipeFrameLayout(context);
        heroSwipe.setListener(new HorizontalSwipeFrameLayout.Listener() {
            @Override public void onSwipeLeft() {
                if (heroItems.size() > 1) showHero(heroIndex + 1, true);
            }

            @Override public void onSwipeRight() {
                if (heroItems.size() > 1) showHero(heroIndex - 1, true);
            }
        });
        heroSwipe.addView(heroCard, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout.LayoutParams heroParams = new LinearLayout.LayoutParams(-1, dp(OnlyFapEditorial.HERO_HEIGHT_DP));
        content.addView(heroSwipe, heroParams);

        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(12), dp(16), 0);
        content.addView(body, new LinearLayout.LayoutParams(-1, -2));

        favoritesSection = new LinearLayout(context);
        favoritesSection.setOrientation(LinearLayout.VERTICAL);
        favoritesSection.setVisibility(View.GONE);

        LinearLayout favoriteHeading = new LinearLayout(context);
        favoriteHeading.setOrientation(LinearLayout.HORIZONTAL);
        favoriteHeading.setGravity(Gravity.CENTER_VERTICAL);

        TextView favoriteTitle = OnlyFapShelfHeading.create(context, "Favorite Creators");
        favoriteHeading.addView(favoriteTitle, new LinearLayout.LayoutParams(0, -2, 1f));

        favoriteAll = text("View all", 13f, AppearanceTheme.accent(getContext()));
        favoriteAll.setGravity(Gravity.CENTER);
        favoriteAll.setMinHeight(dp(48));
        favoriteAll.setMinWidth(dp(48));
        favoriteAll.setPadding(dp(10), dp(6), dp(4), dp(6));
        ZeroChillMotion.installPressFeedback(favoriteAll);
        favoriteAll.setClickable(true);
        favoriteAll.setFocusable(true);
        favoriteAll.setContentDescription("View all favorite creators");
        favoriteAll.setOnClickListener(v -> listener.onViewAllFavorites());
        favoriteHeading.addView(favoriteAll);
        favoritesSection.addView(favoriteHeading);

        favoriteHint = text("Your saved creators", 11.5f,
                ZeroChillUi.color(context, R.color.zc_text_muted));
        favoriteHint.setVisibility(View.GONE);
        LinearLayout.LayoutParams favoriteHintParams = new LinearLayout.LayoutParams(-1, -2);
        favoriteHintParams.topMargin = dp(1);
        favoritesSection.addView(favoriteHint, favoriteHintParams);

        favoriteScroll = new HorizontalScrollView(context);
        favoriteScroll.setHorizontalScrollBarEnabled(false);
        favoriteScroll.setClipToPadding(false);
        favoriteScroll.setFillViewport(false);
        favoriteScroll.setContentDescription("Favorite creators shelf");
        favoriteScroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> requestShelfArtwork());

        favoritesRail = new LinearLayout(context);
        favoritesRail.setOrientation(LinearLayout.HORIZONTAL);
        favoritesRail.setGravity(Gravity.TOP);
        favoritesRail.setPadding(0, dp(10), dp(6), 0);
        favoriteScroll.addView(favoritesRail,
                new HorizontalScrollView.LayoutParams(-2, -2));
        favoritesSection.addView(favoriteScroll,
                new LinearLayout.LayoutParams(-1, -2));

        LinearLayout.LayoutParams favoriteSectionParams =
                new LinearLayout.LayoutParams(-1, -2);
        favoriteSectionParams.setMargins(0, 0, 0, dp(12));
        body.addView(favoritesSection, favoriteSectionParams);

        loadingLabel = new OnlyFapLoadingLabel(context);
        loadingLabel.setOnClickListener(v -> {
            if (shelvesFinished && preferenceChanged != null)
                preferenceChanged.run();
        });
        loadingLabel.setClickable(false);
        loadingLabel.setFocusable(false);
        LinearLayout.LayoutParams loadingParams = new LinearLayout.LayoutParams(-1, -2);
        loadingParams.setMargins(0, 0, 0, dp(10));
        body.addView(loadingLabel, 0, loadingParams);

        trendingShelf = addCreatorShelf(Format.DISCOVER,
                "Discover",
                "Fresh picks each visit",
                "Discover creators shelf"
        );
        newShelf = addCreatorShelf(Format.NEW,
                "New Creators",
                null,
                "New creators shelf"
        );
        hotShelf = addCreatorShelf(Format.HOT,
                "Hot",
                null,
                "Hot creators shelf"
        );
        popularShelf = addCreatorShelf(Format.POPULAR,
                "Popular",
                null,
                "Popular creators shelf"
        );

        recentShelf = addCreatorShelf(Format.RECENT, "Recently Viewed",
                "Opened this session", "Recently viewed creators shelf");

        heroCard.setOnClickListener(v -> openHero());
        heroCard.setOnLongClickListener(v -> {
            HeroCandidate candidate = heroItem == null ? startupHero : heroItem;
            return candidate != null && OnlyFapEditorial.preview(heroImage, candidate.creator);
        });
        heroAction.setOnClickListener(v -> openHero());

        for (String name : new String[] {"creator_favorites", "creator_catalog_v1",
                "creator_avatar_overrides_v1", "manual_creator_merges_v1"}) {
            android.content.SharedPreferences prefs =
                    context.getSharedPreferences(name, Context.MODE_PRIVATE);
            favoritePreferences.add(prefs);
            prefs.registerOnSharedPreferenceChangeListener(favoriteInvalidation);
        }
        refreshFavorites();
        availabilityWatch.start(context);
        setInterfaceStyle(AppearanceTheme.interfaceStyle(context));
        coldSnapshot = ColdTabSnapshot.install(this, scroll, heroImage, "onlyfap",
                () -> shelvesFinished && (heroItem != null || startupHero != null),
                this::isUsableContentReady);
    }

    /** Restyle the retained page and attached cards without replacing artwork targets or rails. */
    void setInterfaceStyle(InterfaceStyle style) {
        boolean titles = AppearanceTheme.brandedTitles(getContext());
        if (style == null || (style == interfaceStyle && titles == brandedTitles)) return;
        brandedTitles = titles;
        if (coldSnapshot != null) coldSnapshot.discardForStyleChange();
        int oldScrollY = scroll.getScrollY();
        int oldHeroHeight = content.getChildAt(0).getHeight();
        LinearLayout.LayoutParams oldHeroParams = (LinearLayout.LayoutParams) content.getChildAt(0).getLayoutParams();
        int oldHeroMargins = oldHeroParams.topMargin + oldHeroParams.bottomMargin;
        interfaceStyle = style;
        boolean classic = style == InterfaceStyle.CLASSIC;
        boolean material = style == InterfaceStyle.MATERIAL_3;
        setBackgroundColor(ZeroChillUi.background(getContext()));
        LinearLayout.LayoutParams heroParams = (LinearLayout.LayoutParams) content.getChildAt(0).getLayoutParams();
        heroParams.height = dp(classic ? 640 : OnlyFapEditorial.HERO_HEIGHT_DP);
        heroParams.setMargins(material ? dp(16) : 0, material ? dp(12) : 0,
                material ? dp(16) : 0, material ? dp(8) : 0);
        content.getChildAt(0).setLayoutParams(heroParams);
        heroCard.setRadius(material ? dp(28) : 0f);
        heroCard.setClipToOutline(material);
        heroCard.setCardBackgroundColor(material ? 0xff1b1d25
                : ZeroChillUi.color(getContext(), R.color.zc_surface_glass));
        heroShade.setBackground(classic ? classicHeroShade()
                : material ? materialHeroShade() : OnlyFapEditorial.shade(getContext(), heroImage.getDrawable()));
        heroImage.setBackground(new ColorDrawable(heroPlaceholder()));
        if (heroImage.getDrawable() instanceof ColorDrawable) {
            heroImage.setImageDrawable(new ColorDrawable(heroPlaceholder()));
        }
        heroCopy.setPadding(dp(classic ? 24 : material ? 20 : 12), dp(classic ? 28 : 16),
                dp(classic ? 24 : material ? 20 : 12), dp(classic ? 20 : material ? 18 : 4));
        for (TextView title : new TextView[]{heroTitle, previousHeroTitle}) {
            title.setTextSize(brandedTitles ? 35f : classic ? 29f : material ? 32f : 35f);
            title.setTextColor(brandedTitles ? ShowsWordmark.titleInk(AppearanceTheme.accent(getContext())) : Color.WHITE);
            title.setMinLines(classic ? 2 : 0);
            title.setPadding(classic ? 0 : dp(4), 0, classic ? 0 : dp(4), classic ? 0 : dp(3));
            if ((classic || material) && !brandedTitles) {
                title.setTypeface(material ? android.graphics.Typeface.create("sans-serif-medium", 0)
                        : android.graphics.Typeface.DEFAULT_BOLD);
                title.setLetterSpacing(0f);
                title.setIncludeFontPadding(classic);
            } else OnlyFapEditorial.name(title);
            title.setGravity(classic || material ? Gravity.CENTER : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        }
        for (TextView hint : new TextView[]{heroHint, previousHeroHint}) {
            hint.setMinLines(classic ? 2 : 0);
            hint.setTextColor(classic ? ZeroChillUi.color(getContext(), R.color.zc_text_secondary)
                    : material ? 0xffd3d6e0 : 0xfff0eaf6);
        }
        if (material && !brandedTitles) {
            heroBrand.setText("OnlyFap");
            heroBrand.setTextSize(26f);
            heroBrand.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
            heroBrand.setLetterSpacing(0f);
            heroBrand.setTextColor(0xffe6eaf3);
        } else {
            heroBrand.setText(ZeroChillUi.sectionTitle(getContext(), "OnlyFap", 4, 7));
            ZeroChillTypography.apply(heroBrand, ZeroChillTypography.Role.DISPLAY);
            if (brandedTitles) heroBrand.setTextColor(ShowsWordmark.titleInk(AppearanceTheme.accent(getContext())));
        }
        AppearanceFont.heading(heroBrand);
        if (!brandedTitles) {
            AppearanceFont.heading(heroTitle);
            AppearanceFont.heading(previousHeroTitle);
        }
        ((LinearLayout.LayoutParams) heroCopy.getChildAt(1).getLayoutParams()).topMargin = dp(classic ? 5 : 3);
        ((LinearLayout.LayoutParams) heroDots.getLayoutParams()).topMargin = dp(classic ? 8 : 6);
        LinearLayout heroActions = (LinearLayout) heroCopy.getChildAt(2);
        heroActions.setPaddingRelative(classic ? 0 : dp(26), 0, 0, 0);
        ((LinearLayout.LayoutParams) heroActions.getLayoutParams()).topMargin = dp(classic ? 10 : 13);
        heroAction.setText(material ? "View gallery" : "VIEW GALLERY");
        heroAction.setTypeface(material ? android.graphics.Typeface.create("sans-serif-medium", 0)
                : android.graphics.Typeface.DEFAULT_BOLD);
        AppearanceFont.body(heroAction);
        LinearLayout.LayoutParams actionParams = (LinearLayout.LayoutParams) heroAction.getLayoutParams();
        actionParams.width = dp(classic ? 136 : 150);
        heroAction.setLayoutParams(actionParams);
        heroAction.setLetterSpacing(classic ? 0f : .055f);
        favoriteAll.setTextColor(classic ? AppearanceTheme.secondaryText(getContext())
                : AppearanceTheme.accent(getContext()));
        favoriteAll.setBackground(material ? roundedSurface(0xff262a35, 20) : null);
        favoriteHint.setVisibility(classic ? VISIBLE : GONE);
        for (TextView title : new TextView[]{(TextView) ((LinearLayout) favoritesSection.getChildAt(0)).getChildAt(0),
                (TextView) trendingShelf.container.getChildAt(0), (TextView) newShelf.container.getChildAt(0),
                (TextView) hotShelf.container.getChildAt(0), (TextView) popularShelf.container.getChildAt(0),
                (TextView) recentShelf.container.getChildAt(0)})
            OnlyFapShelfHeading.bind(title, title.getText().toString(), style);
        for (CreatorShelf shelf : new CreatorShelf[]{trendingShelf, newShelf, hotShelf, popularShelf, recentShelf}) {
            TextView title = (TextView) shelf.container.getChildAt(0);
            bindShelfSubtitle(shelf, title.getText().toString());
            shelf.container.setBackground(material ? roundedSurface(0xff191b22, 24) : null);
            shelf.container.setPadding(material ? dp(12) : 0, material ? dp(12) : 0,
                    material ? dp(12) : 0, material ? dp(8) : 0);
            shelf.adapter.restyleGeometryAndCards();
        }
        for (int i = 0; i < favoritesRail.getChildCount(); i++) {
            View view = favoritesRail.getChildAt(i);
            styleFavoriteCard(view);
        }
        preferenceSelector.setBackground(material ? roundedSurface(0xff30343f, 24)
                : ContentPreferenceUi.heroButtonBackground(getContext()));
        if (style != InterfaceStyle.ZEROCHILL) preferenceSelector.setForeground(null);
        applyHeroActionAccent();
        if (oldScrollY > oldHeroHeight && oldHeroHeight > 0) {
            int change = heroParams.height - oldHeroHeight + heroParams.topMargin + heroParams.bottomMargin
                    - oldHeroMargins;
            scroll.post(() -> scroll.scrollTo(0, Math.max(0, oldScrollY + change)));
        }
    }

    private GradientDrawable roundedSurface(int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private void styleFavoriteCard(View view) {
        FavoriteCard card = (FavoriteCard) view.getTag();
        boolean material = interfaceStyle == InterfaceStyle.MATERIAL_3;
        card.name.setTextColor(material ? 0xffe6eaf3 : AppearanceTheme.primaryText(getContext()));
        FrameLayout wrap = (FrameLayout) ((LinearLayout) view).getChildAt(0);
        if (interfaceStyle == InterfaceStyle.CLASSIC) wrap.setBackground(null);
        else if (material) {
            GradientDrawable ring = roundedSurface(0xff252934, 42);
            ring.setStroke(dp(2), AppearanceTheme.accent(getContext()));
            wrap.setBackground(ring);
        } else wrap.setBackground(OnlyFapEditorial.ring(getContext()));
    }

    private static GradientDrawable classicHeroShade() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{
                Color.argb(6, 0, 0, 0), Color.argb(24, 0, 0, 0),
                Color.argb(92, 0, 0, 0), Color.argb(218, 0, 0, 0), Color.BLACK});
    }

    private static GradientDrawable materialHeroShade() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{
                0x22000000, 0x00000000, 0x44000000, 0xe9101116});
    }

    void onOpenRequested() {
        if (closed || openStartedAt >= 0) return;
        // Wait for the host to resume. Never start thumbnail work on a gallery tap.
        if (!recent.isEmpty()) presentShelf(recentShelf, recent);
        openStartedAt = android.os.SystemClock.elapsedRealtime();
        openTimingLabel = openedBefore ? "OnlyFap return" : "OnlyFap first open";
        openedBefore = true;
        openDrawRecorded = openUsableRecorded = openFinishedRecorded = false;
        getViewTreeObserver().removeOnPreDrawListener(openDrawListener);
        getViewTreeObserver().addOnPreDrawListener(openDrawListener);
    }

    void onOpenCancelled() {
        openStartedAt = -1;
        if (getViewTreeObserver().isAlive())
            getViewTreeObserver().removeOnPreDrawListener(openDrawListener);
    }

    private boolean isUsableContentReady() {
        com.bumptech.glide.request.Request request =
                new com.bumptech.glide.request.target.DrawableImageViewTarget(heroImage).getRequest();
        return (heroItem != null || startupHero != null) && request != null && request.isComplete()
                && (favoritesRail.getChildCount() > 0 || itemCount() > 0);
    }

    private void recordOpenProgress() {
        if (openStartedAt < 0 || closed || !isShown()
                || !getGlobalVisibleRect(new android.graphics.Rect())) return;
        long elapsed = android.os.SystemClock.elapsedRealtime() - openStartedAt;
        if (!openDrawRecorded) {
            openDrawRecorded = true;
            AppPerformance.record(openTimingLabel + " -> screen drawn", elapsed);
        }
        if (!openUsableRecorded && isUsableContentReady()
                && (coldSnapshot == null || !coldSnapshot.isCoverVisible())) {
            openUsableRecorded = true;
            AppPerformance.record(openTimingLabel + " -> usable content", elapsed);
        }
        if (!openFinishedRecorded && shelvesFinished) {
            openFinishedRecorded = true;
            AppPerformance.record(openTimingLabel + " -> all shelves finished", elapsed);
        }
        if (openUsableRecorded && openFinishedRecorded) onOpenCancelled();
    }

    private boolean allocatedDiscovery;

    void beginRefresh() {
        // Keep committed Discover visible until all replacement shelves have completed.
        shelvesFinished = false;
    }

    void clear() {
        deferredHeroIndex = -1;
        finishHeroMorph();
        allocatedDiscovery = false;
        publishedPreference = null;
        heroGeneration++;
        artworkRequestId++;
        pendingHero = null;
        clearQualificationTargets();
        for (java.util.concurrent.Future<?> task : new java.util.concurrent.Future<?>[]{
                startupTask, selectionTask, resolutionTask, discoveryTask}) {
            if (task != null) task.cancel(true);
        }
        heroCard.animate().cancel();
        heroCard.setAlpha(1f);
        startupHero = null;
        startupRequested = false;
        heroSelectionLoading = false;
        discoverCandidates = Collections.emptyList();
        trendingItems = Collections.emptyList();
        newItems = Collections.emptyList();
        hotItems = Collections.emptyList();
        popularItems = Collections.emptyList();
        shelvesFinished = false;
        scroll.clearShelfAnchors();
        stopShelfArtwork();
        for (CreatorShelf shelf : new CreatorShelf[]{newShelf, hotShelf, popularShelf, trendingShelf})
            shelf.presented = null;
        trendingShelf.adapter.replace(Collections.emptyList());
        newShelf.adapter.replace(Collections.emptyList());
        hotShelf.adapter.replace(Collections.emptyList());
        popularShelf.adapter.replace(Collections.emptyList());
        trendingShelf.container.setVisibility(View.GONE);
        newShelf.container.setVisibility(View.GONE);
        hotShelf.container.setVisibility(View.GONE);
        popularShelf.container.setVisibility(View.GONE);
        presentShelf(recentShelf, recent);
        heroHandler.removeCallbacksAndMessages(null);
        heroRefreshHandler.removeCallbacksAndMessages(null);
        Glide.with(preferenceImage).clear(preferenceImage);
        preferenceImage.setAlpha(0f);
        if (!preferenceHeroPending) {
            Glide.with(heroImage).clear(heroImage);
            clearHeroArt();
        }
        stopDrift();
        heroArtworkReady = false;
        heroAction.setEnabled(!preferenceHeroPending);
        heroCard.setEnabled(!preferenceHeroPending);
        preferenceLoading.setContentDescription("Loading " + discoveryPreference.label);
        preferenceLoading.setVisibility(preferenceHeroPending ? View.VISIBLE : View.INVISIBLE);
        heroItems.clear();
        heroDiscoveryItems.clear();
        heroResolveInFlight = 0;
        heroDiscoveryNextPage = HERO_DISCOVERY_FIRST_PAGE;
        heroCategoryOffset = HERO_CATEGORY_FIRST_OFFSET;
        heroDiscoveryLoading = false;
        heroDiscoveryExhausted = false;
        requestedHeroCreators.clear();
        rejectedHeroUrls.clear();
        fapelloPostsBlocked = false;
        heroItem = null;
        heroIndex = -1;
        heroDots.setVisibility(View.INVISIBLE);
        if (!preferenceHeroPending) {
            heroTitle.setText("Discover creators");
            heroCard.setContentDescription("OnlyFap featured creator");
            heroHint.setText("Your next favorite creator.");
            heroAction.setVisibility(View.GONE);
        }
        loadingLabel.setState(false, active);
        loadingLabel.setClickable(false);
        loadingLabel.setFocusable(false);
        loadingLabel.setText("Loading creators…");
        loadingLabel.setVisibility(View.VISIBLE);
        refreshFavorites();
        if (active) {
            requestStartupHero();
            scheduleHeroSetRefresh();
        }
    }

    OnlyFapDiscovery.Rows currentDiscovery() {
        return itemCount() == 0 ? null : new OnlyFapDiscovery.Rows(newItems, hotItems, popularItems, trendingItems);
    }

    private final CreatorProfileAvailability.Watch availabilityWatch =
            new CreatorProfileAvailability.Watch(this::refreshAvailability);

    private void refreshAvailability() {
        if (closed) return;
        presentShelf(newShelf, newItems);
        presentShelf(hotShelf, hotItems);
        presentShelf(popularShelf, popularItems);
        presentShelf(trendingShelf, trendingItems);
        presentShelf(recentShelf, recent);
        for (int i = 0; i < favoritesRail.getChildCount(); i++) {
            View view = favoritesRail.getChildAt(i);
            ((FavoriteCard) view.getTag()).updateStatus(view);
        }
    }

    private void presentShelf(CreatorShelf shelf, List<NativeContentItem> source) {
        Map<String, CreatorProfileAvailability.Status> observed = CreatorProfileAvailability.snapshot(getContext());
        List<NativeContentItem> visible = new ArrayList<>(source);
        if (observed.containsValue(CreatorProfileAvailability.Status.MISSING))
            visible.removeIf(item -> CreatorProfileAvailability.hidden(observed, item));
        if (visible.equals(shelf.presented)) return;
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.SHELF_RESULTS, visible.size());
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.SHELF_HIDDEN, SmartCacheDiagnostics.Provider.UNKNOWN, source.size() - visible.size());
        shelf.presented = visible;
        shelf.adapter.replace(visible);
        scroll.setSectionVisibility(shelf.container, visible.isEmpty() ? GONE : VISIBLE);
    }

    void applyDiscovery(OnlyFapDiscovery.Rows rows) {
        if (discoveryPreference != ContentPreference.ALL) return;
        allocatedDiscovery = true;
        if (!newItems.equals(rows.recent)) setNewCreators(rows.recent);
        if (!hotItems.equals(rows.hot)) {
            hotItems = rows.hot;
            presentShelf(hotShelf, hotItems);
        }
        if (!popularItems.equals(rows.popular)) {
            popularItems = rows.popular;
            presentShelf(popularShelf, popularItems);
        }
        if (!trendingItems.equals(rows.discover)) {
            trendingItems = discoverCandidates = rows.discover;
            presentShelf(trendingShelf, trendingItems);
        }
        if (itemCount() > 0 && publishedPreference != discoveryPreference) {
            publishedPreference = discoveryPreference;
            scroll.setSectionVisibility(loadingLabel, GONE);
            if (active) post(this::presentPreference);
        }
        // All Content rows arrive independently. A newly excluded target must be
        // retired even when the last provider has not finished loading.
        refreshHeroCandidates();
    }

    void setTrending(List<NativeContentItem> items) {
        if ((items == null || items.isEmpty()) && !discoverCandidates.isEmpty()) return;
        discoverCandidates = safe(items);
        if (shelvesFinished) refreshDiscoverShelf();
        // Creator metadata is persisted by the loader before the final shelf publish.
        // Rebuild restored account favorites so newly learned artwork replaces placeholders.
        refreshFavorites();
    }

    void setNewCreators(List<NativeContentItem> items) {
        if ((items == null || items.isEmpty()) && !newItems.isEmpty()) return;
        newItems = safe(items);
        presentShelf(newShelf, newItems);
        if (active && heroItem == null && pendingHero == null && startupHero == null) {
            for (NativeContentItem creator : newItems) {
                loadStartupThumbnail(creator);
                if (startupHero != null) break;
            }
        }
        refreshFavorites();
    }

    void setHot(List<NativeContentItem> items) {
        if ((items == null || items.isEmpty()) && !hotItems.isEmpty()) return;
        hotItems = safe(items);
        presentShelf(hotShelf, hotItems);
        refreshFavorites();
    }

    void setPopular(List<NativeContentItem> items) {
        if ((items == null || items.isEmpty()) && !popularItems.isEmpty()) return;
        popularItems = safe(items);
        presentShelf(popularShelf, popularItems);
        refreshFavorites();
    }

    private void refreshDiscoverShelf() {
        trendingItems = FapzoneCreatorRepository.selectDiscoverItems(
                discoverCandidates,
                newItems,
                hotItems,
                popularItems
        );
        presentShelf(trendingShelf, trendingItems);
    }

    void refreshFavorites() {
        favoritesDirty = true;
        if (closed || !active || favoritesLoading) return;
        favoritesLoading = true;
        favoritesDirty = false;
        metadataIo.execute(() -> {
            List<String> inputs = new ArrayList<>();
            for (android.content.SharedPreferences prefs : favoritePreferences) {
                inputs.add(PreferenceSnapshot.key(prefs));
            }
            List<CreatorCatalog.FavoriteGroup> favorites = CreatorCatalog.favoriteGroups(getContext());
            List<CreatorAvatarOverrideStore.Override> avatars = CreatorAvatarOverrideStore.load(getContext());
            post(() -> work.schedule("favorite-publish", () -> {
                favoritesLoading = false;
                if (closed) return;
                boolean pawchive = discoveryPreference == ContentPreference.PAWCHIVE;
                inputs.add(pawchive || discoveryPreference.onlyFapSource()
                        ? discoveryPreference.value : ContentPreference.ALL.value);
                if (!inputs.equals(favoriteInputs)) {
                    favoriteInputs = inputs;
                    if (portraitRecovery != null) {
                        portraitRecovery.refreshLocal();
                        requestShelfArtwork();
                    }
                    favorites.removeIf(group -> discoveryPreference.onlyFapSource()
                            ? !OnlyFapSourceShelves.accepts(discoveryPreference, group.item)
                            : PawchiveRepository.isProfile(group.item.url) != pawchive);
                    updateFavoriteCards(favorites, avatars);
                    updatePortraitOverrides(avatars);
                    scroll.setSectionVisibility(favoritesSection, favorites.isEmpty() ? View.GONE : View.VISIBLE);
                    trendingShelf.adapter.refreshFavorites();
                    newShelf.adapter.refreshFavorites();
                    hotShelf.adapter.refreshFavorites();
                    popularShelf.adapter.refreshFavorites();
                    recentShelf.adapter.refreshFavorites();
                }
                refreshHeroCandidates();
                if (favoritesDirty) refreshFavorites();
            }));
        });
    }

    void finishLoading() {
        shelvesFinished = true;
        if (discoveryPreference != ContentPreference.ALL) return;
        publishedPreference = discoveryPreference;
        if (active) post(this::presentPreference);
        if (!allocatedDiscovery) refreshDiscoverShelf();
        refreshFavorites();
        refreshHeroCandidates();
        boolean empty = itemCount() == 0;
        scroll.setSectionVisibility(loadingLabel, empty ? View.VISIBLE : View.GONE);
        loadingLabel.setClickable(empty);
        loadingLabel.setFocusable(empty);
        if (empty) {
            loadingLabel.setState(true, false);
            loadingLabel.setText("OnlyFap creators could not load. Tap to retry.");
        }
        applyPendingRestoreState();
    }

    int itemCount() {
        return trendingItems.size() + newItems.size() + hotItems.size() + popularItems.size();
    }

    private void bindSelector() {
        ContentPreferenceUi.bindSelector(preferenceSelector);
        if (interfaceStyle == InterfaceStyle.ZEROCHILL) OnlyFapEditorial.glass(preferenceSelector);
        else {
            preferenceSelector.setForeground(null);
            if (interfaceStyle == InterfaceStyle.MATERIAL_3) {
                preferenceSelector.setBackground(roundedSurface(0xff30343f, 24));
            }
        }
    }

    private void applyHeroActionAccent() {
        android.graphics.drawable.GradientDrawable button = ContentPreferenceUi.heroButtonBackground(getContext());
        int accent = AppearanceTheme.accent(getContext());
        button.setColor(accent);
        if (interfaceStyle == InterfaceStyle.MATERIAL_3) {
            button.setCornerRadius(dp(24));
            button.setStroke(0, Color.TRANSPARENT);
        } else if (interfaceStyle == InterfaceStyle.CLASSIC) {
            button.setStroke(dp(1), accent);
        } else {
            button.setStroke(dp(1), androidx.core.graphics.ColorUtils.blendARGB(accent, Color.WHITE, .48f));
            OnlyFapEditorial.glass(preferenceSelector);
        }
        heroAction.setBackground(button);
        heroAction.setTextColor(AppearanceTheme.onAccent(getContext()));
    }

    private OnlyFapArtworkQueue shelfArtwork;
    private OnlyFapPortraitRecovery portraitRecovery;
    private Map<String, CreatorAvatarOverrideStore.Override> portraitOverrides = Collections.emptyMap();
    private final android.graphics.Rect portraitViewport = new android.graphics.Rect();
    private final Runnable planShelfArtwork = this::prepareShelfArtwork;
    private long portraitCheckAt;
    private final Runnable recheckPortraits = () -> {
        portraitCheckAt = 0;
        requestShelfArtwork();
    };
    private boolean shelfPlanPosted, shelfFramePosted;
    private long shelfFrameAt, nextRefreshRateSample;
    private long shelfSlowFrameNs = 25_000_000L;
    private final GalleryWorkload.FramePressure shelfPressure = new GalleryWorkload.FramePressure();
    private final android.graphics.Rect shelfViewport = new android.graphics.Rect();
    private final android.view.Choreographer.FrameCallback shelfFrame = this::sampleShelfFrame;

    private boolean shelfUnderPressure() {
        return shelfPressure.constrained(android.os.SystemClock.uptimeMillis());
    }

    private void sampleShelfFrame(long nanos) {
        shelfFramePosted = false;
        if (nanos - shelfFrameAt > 100_000_000L) shelfPressure.idle();
        shelfFrameAt = nanos;
        if (nanos >= nextRefreshRateSample) {
            android.view.Display display = getDisplay();
            float hz = display == null ? 60f : Math.max(30f, display.getRefreshRate());
            shelfSlowFrameNs = (long) (1_500_000_000d / hz);
            nextRefreshRateSample = nanos + 1_000_000_000L;
        }
        shelfPressure.sample(nanos, android.os.SystemClock.uptimeMillis(), shelfSlowFrameNs);
    }

    private void onShelfScroll() {
        requestShelfArtwork();
        if (active && isAttachedToWindow() && !shelfFramePosted) {
            shelfFramePosted = true;
            android.view.Choreographer.getInstance().postFrameCallback(shelfFrame);
        }
    }

    private void requestShelfArtwork() {
        if (!active || closed || !isAttachedToWindow() || shelfPlanPosted) return;
        shelfPlanPosted = true;
        postOnAnimation(planShelfArtwork);
    }

    private void schedulePortraitCheck(long delay) {
        if (!active || closed || !isAttachedToWindow()) return;
        long due = android.os.SystemClock.uptimeMillis() + delay;
        if (portraitCheckAt != 0 && portraitCheckAt <= due) return;
        removeCallbacks(recheckPortraits);
        portraitCheckAt = due;
        postDelayed(recheckPortraits, delay);
    }

    private void stopShelfArtwork() {
        removeCallbacks(recheckPortraits);
        portraitCheckAt = 0;
        removeCallbacks(planShelfArtwork);
        shelfPlanPosted = false;
        if (shelfFramePosted) android.view.Choreographer.getInstance().removeFrameCallback(shelfFrame);
        shelfFramePosted = false;
        shelfPressure.idle();
        if (shelfArtwork != null) shelfArtwork.clear();
        if (portraitRecovery != null) portraitRecovery.stop();
    }

    private Boolean lowShelfMemory;
    private boolean lowShelfMemory() {
        if (lowShelfMemory == null) {
            android.app.ActivityManager manager = getContext().getSystemService(android.app.ActivityManager.class);
            lowShelfMemory = manager != null && manager.isLowRamDevice();
        }
        return lowShelfMemory;
    }

    private void prepareShelfArtwork() {
        shelfPlanPosted = false;
        if (!active || closed || !isAttachedToWindow() || !scroll.getGlobalVisibleRect(shelfViewport)) return;
        if (shelfArtwork == null) shelfArtwork = new OnlyFapArtworkQueue(Glide.with(getContext()));
        boolean constrained = shelfUnderPressure() || shelfArtwork.serviceMs() > 600L || lowShelfMemory();
        int y = scroll.getScrollY() - body.getTop();
        ArrayList<OnlyFapArtworkQueue.Artwork> plan = new ArrayList<>();
        // Give the nearest visible shelf the queue first, with one approaching shelf behind it.
        ArrayList<CreatorShelf> nearest = new ArrayList<>(4);
        for (CreatorShelf shelf : new CreatorShelf[]{trendingShelf, newShelf, hotShelf, popularShelf, recentShelf}) {
            if (shelf.container.getVisibility() != VISIBLE || shelf.adapter.getItemCount() == 0) continue;
            if (shelf.container.getBottom() > y - scroll.getHeight() / 3
                    && shelf.container.getTop() < y + scroll.getHeight() * 3 / 2) nearest.add(shelf);
        }
        nearest.sort(java.util.Comparator.comparingInt(shelf -> Math.max(0, Math.max(
                y - shelf.container.getBottom(), shelf.container.getTop() - y - scroll.getHeight()))));
        for (int i = 0; i < Math.min(nearest.size(), constrained ? 1 : 2); i++)
            nearest.get(i).adapter.planArtwork(plan, constrained || i > 0);
        shelfArtwork.prioritize(plan, shelfUnderPressure() ? 0 : constrained ? 1 : 2);

        ArrayList<OnlyFapPortraitRecovery.Demand> recovery = new ArrayList<>();
        forEachPortrait(binding -> {
            if (!binding.needsRecovery() || !binding.image.getGlobalVisibleRect(portraitViewport)
                    || !android.graphics.Rect.intersects(shelfViewport, portraitViewport)) return;
            File ready = portraitRecovery().ready(binding.creator);
            if (ready != null) {
                binding.useRecovered(ready);
                return;
            }
            boolean pressure = shelfUnderPressure();
            if (pressure) schedulePortraitCheck(1_500L);
            else if (portraitRecovery.takePrimaryRetry(primaryKey(binding.creator))) {
                binding.missing = false;
                binding.loadPrimary(true);
                return;
            }
            recovery.add(new OnlyFapPortraitRecovery.Demand(binding.creator, !pressure));
        });
        if (!nearest.isEmpty()) nearest.get(0).adapter.planRecovery(recovery);
        if (portraitRecovery != null || !recovery.isEmpty()) portraitRecovery().prioritize(recovery);
    }

    private OnlyFapPortraitRecovery portraitRecovery() {
        if (portraitRecovery == null) {
            portraitRecovery = new OnlyFapPortraitRecovery(getContext().getApplicationContext(), (profile, file) -> {
                if (!active || closed || !isAttachedToWindow()) return;
                forEachPortrait(binding -> {
                    if (binding.needsRecovery() && profile.equals(binding.profile))
                        binding.useRecovered(file);
                });
            });
            portraitRecovery.onRecheck(this::schedulePortraitCheck);
        }
        return portraitRecovery;
    }

    private void forEachPortrait(java.util.function.Consumer<PortraitBinding> visitor) {
        if (favoritesSection.getVisibility() == VISIBLE) {
            for (int i = 0; i < favoritesRail.getChildCount(); i++)
                visitor.accept(((FavoriteCard) favoritesRail.getChildAt(i).getTag()).portrait);
        }
        for (CreatorShelf shelf : new CreatorShelf[]{trendingShelf, newShelf, hotShelf, popularShelf, recentShelf}) {
            if (shelf.container.getVisibility() != VISIBLE) continue;
            for (int i = 0; i < shelf.rail.getChildCount(); i++) {
                CreatorPortraitAdapter.Holder holder = (CreatorPortraitAdapter.Holder)
                        shelf.rail.getChildViewHolder(shelf.rail.getChildAt(i));
                if (holder.portrait != null && holder.getBindingAdapterPosition() != RecyclerView.NO_POSITION)
                    visitor.accept(holder.portrait);
            }
        }
    }

    private void updatePortraitOverrides(List<CreatorAvatarOverrideStore.Override> avatars) {
        Map<String, CreatorAvatarOverrideStore.Override> exact = new LinkedHashMap<>();
        for (CreatorAvatarOverrideStore.Override avatar : avatars) {
            String profile = OnlyFapCreatorResults.profileKey(avatar.referer);
            if (!profile.isEmpty()) exact.putIfAbsent(profile, avatar);
        }
        portraitOverrides = exact;
        forEachPortrait(binding -> {
            if (!binding.circle && binding.creator != null)
                binding.bind(binding.creator, portraitOverride(binding.creator));
        });
    }

    private CreatorAvatarOverrideStore.Override portraitOverride(NativeContentItem creator) {
        if (portraitOverrides.isEmpty()) return null;
        CreatorAvatarOverrideStore.Override avatar = portraitOverrides.get(CreatorAvatarFallback.homeProfile(creator));
        if (avatar == null) return null;
        return avatar.keys.contains(CreatorFavoriteStore.key(creator))
                || !Collections.disjoint(avatar.keys, CreatorFavoriteStore.linkedKeys(creator)) ? avatar : null;
    }

    void setProfileActive(boolean active) {
        if (profileAvatar == null) return;
        if (active) profileAvatar.resume();
        else profileAvatar.pause();
    }

    void setActive(boolean active) {
        if (active) { updateHeroDots(); applyHeroActionAccent(); }
        else ContentPreferenceUi.dismissAnchored(preferenceSelector);
        setProfileActive(active);
        if (this.active == active) return;
        this.active = active;
        if (!active) {
            loadingLabel.stopMotion();
            stopDrift();
            stopShelfArtwork();
            clearQualificationTargets();
            pendingHero = null;
            artworkRequestId++;
            finishHeroMorph();
            Glide.with(preferenceImage).clear(preferenceImage);
            preferenceImage.setAlpha(0f);
            heroCard.animate().cancel(); heroCard.setAlpha(1f);
            ContentPreferenceUi.clearPresentation(this);
            heroHandler.removeCallbacksAndMessages(null);
            heroRefreshHandler.removeCallbacksAndMessages(null);
            return;
        }
        startDrift();
        if (!shelvesFinished && loadingLabel.getVisibility() == VISIBLE) loadingLabel.setState(false, true);
        if (portraitRecovery != null) portraitRecovery.refreshLocal();
        requestShelfArtwork();
        if (publishedPreference == discoveryPreference) post(this::presentPreference);
        restoreFilteredHeroPool();
        if (heroItem == null && !heroItems.isEmpty()) showHero(0, false);
        else if (preferenceHeroPending && heroItem != null) loadHeroArtwork(heroItem);
        requestStartupHero();
        requestHeroCandidates();
        refreshFavorites();
        scheduleHeroRotation();
        scheduleHeroSetRefresh();
    }

    void setNavigationScrollListener(View.OnScrollChangeListener listener) {
        scroll.navigationListener = listener;
    }

    void saveState(Bundle out) {
        if (out == null) return;
        out.putString("content_preference", discoveryPreference.value);
        out.putInt("scroll_y", scroll.getScrollY());
        out.putInt("hero_index", heroIndex);
        saveRailState(out, "trending", trendingShelf.rail);
        saveRailState(out, "new", newShelf.rail);
        saveRailState(out, "hot", hotShelf.rail);
        saveRailState(out, "popular", popularShelf.rail);
    }

    void restoreState(Bundle state) {
        pendingRestoreState = state != null && discoveryPreference.value.equals(
                state.getString("content_preference", "")) ? new Bundle(state) : null;
    }

    /** Preserve the section at the top of the viewport during asynchronous shelf publication. */
    final class HomeScrollView extends ScrollView {
        private View sectionAnchor;
        private int anchorTop;
        private long lastScrollAt = -1L;
        private boolean pointerDown, compensatingLayout;
        private View.OnScrollChangeListener navigationListener;
        private final java.util.LinkedHashMap<View, Integer> deferredSections = new java.util.LinkedHashMap<>();
        private final Runnable applyDeferred = this::applyDeferredSections;

        HomeScrollView(Context context) { super(context); }

        private void clearShelfAnchors() {
            sectionAnchor = null;
            deferredSections.clear();
            removeCallbacks(applyDeferred);
        }

        private View visibleSection() {
            if (body == null || getScrollY() < body.getTop()) return null;
            int local = getScrollY() - body.getTop();
            for (int i = 0; i < body.getChildCount(); i++) {
                View child = body.getChildAt(i);
                if (child.getVisibility() == VISIBLE && child.getHeight() > 0 && child.getBottom() > local)
                    return child;
            }
            return null;
        }

        void setSectionVisibility(View section, int visibility) {
            if (section.getVisibility() == visibility) {
                deferredSections.remove(section);
                return;
            }
            View visible = visibleSection();
            if (visible != null && body.indexOfChild(section) <= body.indexOfChild(visible)) {
                long now = android.os.SystemClock.uptimeMillis();
                if (active && (pointerDown || lastScrollAt >= 0 && now - lastScrollAt < 120L)) {
                    deferredSections.put(section, visibility);
                    removeCallbacks(applyDeferred);
                    postDelayed(applyDeferred, 120L);
                    return;
                }
                if (sectionAnchor == null) {
                    sectionAnchor = visible;
                    if (visible == section && visibility == GONE) {
                        sectionAnchor = null;
                        for (int i = body.indexOfChild(visible) + 1; i < body.getChildCount(); i++) {
                            View candidate = body.getChildAt(i);
                            if (candidate.getVisibility() == VISIBLE && candidate.getHeight() > 0) {
                                sectionAnchor = candidate;
                                break;
                            }
                        }
                    }
                    if (sectionAnchor != null) anchorTop = body.getTop() + sectionAnchor.getTop();
                }
            }
            deferredSections.remove(section);
            section.setVisibility(visibility);
        }

        private void applyDeferredSections() {
            if (pointerDown && active) return;
            var pending = new java.util.LinkedHashMap<>(deferredSections);
            deferredSections.clear();
            pending.forEach(this::setSectionVisibility);
        }

        @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) pointerDown = true;
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                pointerDown = false;
                if (!deferredSections.isEmpty()) postDelayed(applyDeferred, 120L);
            }
            return super.dispatchTouchEvent(event);
        }

        @Override protected void onScrollChanged(int x, int y, int oldX, int oldY) {
            super.onScrollChanged(x, y, oldX, oldY);
            if (y != oldY && !compensatingLayout) {
                if (navigationListener != null) navigationListener.onScrollChange(this, x, y, oldX, oldY);
                int boundary = heroCard.getHeight();
                if (y >= boundary && oldY < boundary) stopDrift();
                else if (y < boundary && oldY >= boundary) startDrift();
                lastScrollAt = android.os.SystemClock.uptimeMillis();
                onShelfScroll();
            }
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int savedScroll = getScrollY();
            View keep = sectionAnchor;
            sectionAnchor = null;
            compensatingLayout = keep != null;
            try {
                super.onLayout(changed, left, top, right, bottom);
                if (keep != null && keep.getVisibility() == VISIBLE)
                    scrollTo(getScrollX(), savedScroll + body.getTop() + keep.getTop() - anchorTop);
            } finally {
                compensatingLayout = false;
            }
            requestShelfArtwork();
        }
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        // Observe the actual pointer before the child invokes its gallery click.
        // Leave swipe detection, nested scrolling and press feedback with their owners.
        CreatorGalleryTransition.recordTap(getContext(), event);
        return super.dispatchTouchEvent(event);
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        CreatorGalleryTransition.clearTap(getContext());
        return super.dispatchKeyEvent(event);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) stopDrift();
        if (!focused || !active || closed) return;
        startDrift();
        if (portraitRecovery != null) portraitRecovery.refreshLocal();
        requestShelfArtwork();
    }

    @Override protected void onDetachedFromWindow() {
        stopShelfArtwork();
        stopDrift();
        finishHeroMorph();
        ContentPreferenceUi.clearPresentation(this);
        super.onDetachedFromWindow();
    }

    void close() {
        ContentPreferenceUi.dismissAnchored(preferenceSelector);
        onOpenCancelled();
        if (profileAvatar != null) profileAvatar.close();
        closed = true;
        loadingLabel.stopMotion();
        stopDrift();
        availabilityWatch.stop();
        stopShelfArtwork();
        artworkRequestId++;
        pendingHero = null;
        clearQualificationTargets();
        finishHeroMorph();
        ContentPreferenceUi.clearPresentation(this);
        Glide.with(preferenceImage).clear(preferenceImage);
        active = false;
        heroHandler.removeCallbacksAndMessages(null);
        heroRefreshHandler.removeCallbacksAndMessages(null);
        for (android.content.SharedPreferences prefs : favoritePreferences) {
            prefs.unregisterOnSharedPreferenceChangeListener(favoriteInvalidation);
        }
        metadataIo.shutdownNow();
        shelfIo.shutdownNow();
        startupIo.shutdownNow();
        heroIo.shutdownNow();
        heroDiscoveryIo.shutdownNow();
        Glide.with(heroImage).clear(heroImage);
        trendingShelf.adapter.close();
        newShelf.adapter.close();
        hotShelf.adapter.close();
        popularShelf.adapter.close();
        recentShelf.adapter.close();
        recent.clear();
    }

    private CreatorShelf addCreatorShelf(Format format, String title, String subtitle, String description) {
        LinearLayout section = new LinearLayout(getContext());
        section.setOrientation(LinearLayout.VERTICAL);
        section.setVisibility(View.GONE);

        TextView titleView = OnlyFapShelfHeading.create(getContext(), title);
        section.addView(titleView, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitleView = text(
                subtitle,
                11.5f,
                ZeroChillUi.color(getContext(), R.color.zc_text_muted)
        );
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, -2);
        subtitleParams.topMargin = dp(1);
        subtitleView.setVisibility(TextUtils.isEmpty(subtitle) ? GONE : VISIBLE);
        section.addView(subtitleView, subtitleParams);

        RecyclerView rail = new RecyclerView(getContext());
        rail.setLayoutManager(new GridLayoutManager(
                getContext(),
                format.rows,
                RecyclerView.HORIZONTAL,
                false
        ));
        rail.setHorizontalScrollBarEnabled(false);
        rail.setClipToPadding(false);
        rail.setPadding(0, dp(10), dp(8), dp(2));
        rail.setItemAnimator(null);
        rail.setContentDescription(description);

        CreatorPortraitAdapter adapter = new CreatorPortraitAdapter(rail, format);
        if (format == Format.POPULAR || format == Format.DISCOVER)
            adapter.editorialDecoration = new OnlyFapEditorial.Positions(titleView);
        if (format == Format.HOT)
            adapter.editorialDecoration = new OnlyFapEditorial.EmberEdge(titleView, adapter.cardWidth);
        if (adapter.editorialDecoration != null) rail.addItemDecoration(adapter.editorialDecoration);
        rail.setAdapter(adapter);
        int railHeight = format.rows * (OnlyFapEditorial.height(adapter.cardWidth) + dp(10))
                + rail.getPaddingTop() + rail.getPaddingBottom();
        section.addView(rail, new LinearLayout.LayoutParams(-1, railHeight));

        LinearLayout.LayoutParams sectionParams = new LinearLayout.LayoutParams(-1, -2);
        sectionParams.setMargins(0, 0, 0, dp(14));
        body.addView(section, sectionParams);

        CreatorShelf shelf = new CreatorShelf(section, rail, adapter);
        shelf.subtitle = subtitle;
        return shelf;
    }

    private void updateFavoriteCards(List<CreatorCatalog.FavoriteGroup> groups,
            List<CreatorAvatarOverrideStore.Override> avatars) {
        java.util.LinkedHashMap<String, CreatorCatalog.FavoriteGroup> desired = new java.util.LinkedHashMap<>();
        for (int i = 0; i < Math.min(10, groups.size()); i++) {
            CreatorCatalog.FavoriteGroup group = groups.get(i);
            desired.put(CreatorCatalog.key(group.item), group);
        }
        java.util.LinkedHashMap<String, View> retained = new java.util.LinkedHashMap<>();
        View anchor = null;
        int offset = 0;
        int oldX = favoriteScroll.getScrollX();
        for (int i = 0; i < favoritesRail.getChildCount(); i++) {
            View child = favoritesRail.getChildAt(i);
            FavoriteCard binding = (FavoriteCard) child.getTag();
            if (oldX > 0 && anchor == null && child.getRight() > oldX
                    && desired.containsKey(binding.key)) {
                anchor = child;
                offset = child.getLeft() - oldX;
            }
            retained.put(binding.key, child);
        }
        // Reconcile the small rail by key. Keep browsing order while horizontally offset.
        if (oldX > 0) {
            java.util.LinkedHashMap<String, CreatorCatalog.FavoriteGroup> stable = new java.util.LinkedHashMap<>();
            for (String key : retained.keySet()) if (desired.containsKey(key)) stable.put(key, desired.remove(key));
            stable.putAll(desired);
            desired = stable;
        }
        for (String key : retained.keySet()) {
            if (desired.containsKey(key)) continue;
            View obsolete = retained.get(key);
            ((FavoriteCard) obsolete.getTag()).portrait.reset();
            favoritesRail.removeView(obsolete);
        }
        int index = 0;
        for (var entry : desired.entrySet()) {
            View view = retained.get(entry.getKey());
            if (view == null) {
                view = favoriteCreatorCard(entry.getValue(), avatars);
                favoritesRail.addView(view, index, new LinearLayout.LayoutParams(dp(102), -2));
            } else {
                ((FavoriteCard) view.getTag()).bind(view, entry.getValue(), avatars);
                int previous = favoritesRail.indexOfChild(view);
                if (previous != index) {
                    favoritesRail.removeViewAt(previous);
                    favoritesRail.addView(view, index);
                }
            }
            index++;
        }
        if (anchor != null) {
            View keep = anchor;
            int keptOffset = offset;
            androidx.core.view.OneShotPreDrawListener.add(favoriteScroll, () -> {
                if (keep.getParent() == favoritesRail && favoriteScroll.getScrollX() == oldX)
                    favoriteScroll.scrollTo(keep.getLeft() - keptOffset, 0);
            });
        }
    }

    private final class FavoriteCard {
        final String key;
        final CreatorAvatarImageView image;
        final TextView initials, name, mergeBadge;
        CreatorCatalog.FavoriteGroup group;
        final PortraitBinding portrait;

        FavoriteCard(String key, CreatorAvatarImageView image, TextView initials, TextView name, TextView mergeBadge) {
            this.key = key;
            this.image = image;
            this.initials = initials;
            this.name = name;
            this.mergeBadge = mergeBadge;
            this.portrait = new PortraitBinding(image, 0);
        }

        void updateStatus(View view) {
            String title = group.item.title;
            boolean missing = CreatorProfileAvailability.confirmedMissing(getContext(), group.item.url);
            name.setText(missing ? "404 · " + title : title);
            view.setContentDescription("Open " + title + " gallery" + (missing ? ", primary profile unavailable (404)" : ""));
        }

        void bind(View view, CreatorCatalog.FavoriteGroup next, List<CreatorAvatarOverrideStore.Override> avatars) {
            if (group == null || !group.item.title.equals(next.item.title)) {
                initials.setText(initials(next.item.title));
            }
            boolean badgeChanged = group == null || group.manual != next.manual
                    || group.members.size() != next.members.size();
            group = next;
            updateStatus(view);
            if (badgeChanged) CreatorMergeUi.bind(mergeBadge, group, () -> CreatorMergeUi.showMembers(getContext(), group));
            CreatorAvatarOverrideStore.Override crop = group.customAvatar
                    ? CreatorAvatarOverrideStore.find(avatars, group.relationshipKeys) : null;
            NativeContentItem primary = group.item;
            if (crop != null) {
                String profile = CreatorAvatarFallback.homeProfile(primary);
                for (NativeContentItem member : group.members.values()) {
                    if (!profile.isEmpty() && profile.equals(CreatorAvatarFallback.homeProfile(member))
                            && CreatorAvatarFallback.homePortraitUrl(member.imageUrl.trim())) {
                        primary = member;
                        break;
                    }
                }
            }
            portrait.bind(primary, crop);
        }
    }

    private View favoriteCreatorCard(
            CreatorCatalog.FavoriteGroup group,
            List<CreatorAvatarOverrideStore.Override> avatarOverrides
    ) {
        NativeContentItem creator = group.item;
        LinearLayout wrapper = new LinearLayout(getContext());
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setGravity(Gravity.CENTER_HORIZONTAL);
        wrapper.setClickable(true);
        wrapper.setFocusable(true);
        wrapper.setContentDescription("Open " + creator.title + " gallery");
        ZeroChillMotion.installPressFeedback(wrapper);

        MaterialCardView avatar = new MaterialCardView(getContext());
        avatar.setRadius(dp(40));
        avatar.setCardElevation(0f);
        avatar.setStrokeWidth(0);
        avatar.setClipToOutline(true);
        avatar.setCardBackgroundColor(
                ZeroChillUi.color(getContext(), R.color.zc_surface_pressed));

        FrameLayout frame = new FrameLayout(getContext());
        avatar.addView(frame, new MaterialCardView.LayoutParams(-1, -1));

        TextView initials = text(
                initials(creator.title),
                20f,
                portraitInitialsColor(getContext())
        );
        initials.setTypeface(null, android.graphics.Typeface.BOLD);
        initials.setGravity(Gravity.CENTER);
        frame.addView(initials, new FrameLayout.LayoutParams(-1, -1));

        CreatorAvatarImageView image = new CreatorAvatarImageView(getContext());
        image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        image.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        image.setClipToOutline(true);
        frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
        // Bind the current group through the retained card below.

        FrameLayout avatarWrap = new FrameLayout(getContext());
        FrameLayout.LayoutParams avatarParams =
                new FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER);
        avatarWrap.setBackground(OnlyFapEditorial.ring(getContext()));
        avatar.setStrokeWidth(dp(2));
        avatar.setStrokeColor(Color.BLACK);
        avatarWrap.addView(avatar, avatarParams);

        TextView mergeBadge = CreatorMergeUi.badge(getContext());

        FrameLayout.LayoutParams mergeBadgeParams =
                new FrameLayout.LayoutParams(-2, dp(22), Gravity.BOTTOM | Gravity.END);
        mergeBadgeParams.setMargins(0, 0, 0, 0);
        avatarWrap.addView(mergeBadge, mergeBadgeParams);

        wrapper.addView(avatarWrap, new LinearLayout.LayoutParams(dp(84), dp(84)));

        TextView name = text(
                creator.title,
                11.5f,
                ZeroChillUi.color(getContext(), R.color.zc_text_primary)
        );
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(dp(90), -2);
        nameParams.topMargin = dp(7);
        name.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        wrapper.addView(name, nameParams);
        FavoriteCard binding = new FavoriteCard(CreatorCatalog.key(creator), image, initials, name, mergeBadge);
        wrapper.setTag(binding);
        binding.bind(wrapper, group, avatarOverrides);
        styleFavoriteCard(wrapper);
        wrapper.setOnClickListener(v -> {
            listener.onOpenFavoriteCreator(binding.group, image);
            // Merged favorites must keep their grouped entry route.
            if (binding.group.members.size() <= 1 && !binding.group.manual) rememberVisit(binding.group.item);
        });
        wrapper.setOnLongClickListener(v -> OnlyFapEditorial.preview(image, binding.group.item));
        return wrapper;
    }

    private boolean startupAllowed(HeroCandidate candidate) {
        if (candidate == null) return false;
        if (discoveryPreference != ContentPreference.ALL)
            return OnlyFapHeroPolicy.inCategory(candidate.creator, discoverCandidates);
        return !OnlyFapHeroPolicy.excluded(
                CreatorFavoriteStore.names(getContext()), trendingItems, hotItems, popularItems)
                .contains(heroCreatorKey(candidate.creator));
    }

    private void requestStartupHero() {
        if (closed || !active || heroItem != null || pendingHero != null || startupRequested) return;
        if (discoveryPreference == ContentPreference.PAWCHIVE) return;
        if (discoveryPreference != ContentPreference.ALL) {
            for (NativeContentItem creator : discoverCandidates) {
                loadStartupThumbnail(creator);
                if (startupHero != null) { startupRequested = true; break; }
            }
            return;
        }
        startupRequested = true;
        final long requestedAt = android.os.SystemClock.elapsedRealtime();
        final int generation = heroGeneration;
        startupTask = startupIo.submit(() -> {
            OnlyFapHeroMemory.Entry remembered = OnlyFapHeroMemory.read(getContext());
            List<NativeContentItem> known = remembered != null ? Collections.emptyList() : OnlyFapHeroPolicy.select(Collections.emptyList(),
                    CreatorCatalog.all(getContext()), CreatorFavoriteStore.names(getContext()),
                    Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), 1);
            post(() -> {
                if (closed || generation != heroGeneration || heroItem != null || pendingHero != null) return;
                if (!active) { startupRequested = false; return; }
                AppPerformance.record("OnlyFap hero -> startup metadata ready",
                        android.os.SystemClock.elapsedRealtime() - requestedAt);
                HeroCandidate cached = remembered == null ? null : new HeroCandidate(
                        remembered.creator, remembered.imageUrl, remembered.referer);
                NativeContentItem fallback = known.isEmpty() ? null : known.get(0);
                if (startupAllowed(cached)) loadStartupHero(cached, true, fallback);
                else loadStartupThumbnail(fallback);
            });
        });
    }

    private void loadStartupThumbnail(NativeContentItem creator) {
        if (creator == null || !OnlyFapHeroMemory.isRemoteImage(creator.imageUrl)) return;
        HeroCandidate thumbnail = new HeroCandidate(creator, creator.imageUrl, creator.url);
        if (startupAllowed(thumbnail)) loadStartupHero(thumbnail, false, null);
    }

    private void loadStartupHero(HeroCandidate candidate, boolean cacheOnly,
            NativeContentItem fallback) {
        if (closed || heroItem != null || pendingHero != null || !startupAllowed(candidate)) return;
        startupHero = candidate;
        final long imageStartedAt = android.os.SystemClock.elapsedRealtime();
        if (preferenceHeroPending) {
            loadPreferenceArtwork(candidate, true, cacheOnly, fallback);
            return;
        }
        finishHeroCrossfade();
        final int requestId = ++artworkRequestId;
        final ImageView targetView = preferenceImage;
        Glide.with(targetView).clear(targetView);
        Glide.with(targetView).load(remoteImage(candidate.currentImageUrl(), candidate.currentReferer()))
                .centerCrop().diskCacheStrategy(DiskCacheStrategy.ALL)
                .onlyRetrieveFromCache(cacheOnly).dontAnimate()
                .listener(new RequestListener<Drawable>() {
                    @Override public boolean onLoadFailed(GlideException error, Object model,
                            Target<Drawable> target, boolean first) {
                        post(() -> {
                            if (closed || requestId != artworkRequestId || startupHero != candidate || heroItem != null) return;
                            retryStartupHero(candidate, cacheOnly, fallback);
                        });
                        return false;
                    }
                    @Override public boolean onResourceReady(Drawable resource, Object model,
                            Target<Drawable> target, DataSource source, boolean first) {
                        if (closed || requestId != artworkRequestId || heroItem != null
                                || startupHero != candidate || !startupAllowed(candidate)) {
                            if (startupHero == candidate) startupHero = null;
                            return true;
                        }
                        post(() -> {
                            if (startupHero == candidate && heroItem == null && startupAllowed(candidate)
                                    && commitHeroArtwork(requestId, targetView, source, false)) {
                                heroArtworkReady = true;
                                showStartupCopy(candidate);
                                AppPerformance.record("OnlyFap hero -> " + (cacheOnly ? "cached" : "known remote")
                                                + " artwork visible",
                                        android.os.SystemClock.elapsedRealtime() - imageStartedAt);
                                presentPreference();
                            }
                        });
                        return false;
                    }
                }).into(artworkTarget(targetView));
    }

    private void retryStartupHero(HeroCandidate candidate, boolean cacheOnly,
            NativeContentItem fallback) {
        startupHero = null;
        if (cacheOnly) {
            // A disk-cache miss does not invalidate known artwork. Fetch it directly.
            loadStartupHero(candidate, false, fallback);
        } else {
            metadataIo.execute(() -> OnlyFapHeroMemory.forget(getContext(), candidate.currentImageUrl()));
            NativeContentItem thumbnail = OnlyFapHeroMemory.isRemoteImage(candidate.creator.imageUrl)
                    && !candidate.currentImageUrl().equals(candidate.creator.imageUrl)
                    ? candidate.creator : fallback;
            loadStartupThumbnail(thumbnail);
        }
    }

    private void showStartupCopy(HeroCandidate candidate) {
        bindHeroCopy(candidate.creator);
        heroAction.setVisibility(View.VISIBLE);
    }

    /** Reject stale work before coalescing, so it cannot replace a new generation's queue entry. */
    private void postHeroWork(int generation, String key, Runnable task) {
        post(() -> {
            if (closed || generation != heroGeneration) return;
            work.schedule(key, () -> {
                if (!closed && generation == heroGeneration) task.run();
            });
        });
    }

    private void requestHeroCandidates() {
        if (closed || !active || heroSelectionLoading || heroResolveInFlight > 0 ||
                heroItems.size() >= HERO_MAX_ITEMS) return;
        heroSelectionLoading = true;
        final int generation = heroGeneration;
        final ContentPreference mode = discoveryPreference;
        final int categoryRevision = heroCategoryRevision;
        final List<NativeContentItem> category = new ArrayList<>(discoverCandidates);
        ArrayList<NativeContentItem> discoveryFirst = new ArrayList<>(newItems);
        discoveryFirst.addAll(heroDiscoveryItems);
        List<NativeContentItem> trending = new ArrayList<>(trendingItems);
        List<NativeContentItem> hot = new ArrayList<>(hotItems);
        List<NativeContentItem> popular = new ArrayList<>(popularItems);
        boolean finished = shelvesFinished;
        selectionTask = heroIo.submit(() -> {
            if (closed || generation != heroGeneration) return;
            List<NativeContentItem> candidates = mode != ContentPreference.ALL
                    ? OnlyFapHeroPolicy.selectCategory(category, HERO_SEARCH_LIMIT)
                    : OnlyFapHeroPolicy.select(
                    discoveryFirst, finished ? CreatorCatalog.all(getContext()) : Collections.emptyList(),
                    CreatorFavoriteStore.names(getContext()), trending, hot, popular,
                    OnlyFapHeroHistory.recent(getContext()), HERO_SEARCH_LIMIT);
            postHeroWork(generation, "hero-selection", () -> {
                if (closed || generation != heroGeneration) return;
                heroSelectionLoading = false;
                if (!active) return;
                // Shelf completion may have been coalesced while this snapshot was busy.
                // Retry current inputs rather than treating an old, partial pool as exhausted.
                if (categoryRevision != heroCategoryRevision) {
                    requestHeroCandidates();
                    return;
                }
                List<NativeContentItem> replacements = OnlyFapHeroPolicy.nextUnrequested(
                        candidates, requestedHeroCreators, 1, mode != ContentPreference.ALL);
                for (NativeContentItem creator : replacements) {
                    if (!requestedHeroCreators.add(heroCreatorKey(creator))) continue;
                    heroResolveInFlight++;
                    resolveHeroAsync(creator);
                }
                if (finished && replacements.isEmpty()) {
                    requestMoreHeroDiscovery();
                }
            });
        });
    }

    private void requestMoreHeroDiscovery() {
        if (discoveryPreference != ContentPreference.ALL) {
            requestMoreCategoryHeroes();
            return;
        }
        if (closed || !active || heroDiscoveryLoading || heroDiscoveryExhausted ||
                heroDiscoveryNextPage > HERO_DISCOVERY_LAST_PAGE) {
            if (heroDiscoveryExhausted && !heroDiscoveryLoading && heroItems.isEmpty() && !heroSelectionLoading && heroResolveInFlight == 0)
                showPreferenceEmptyState();
            if (heroDiscoveryNextPage > HERO_DISCOVERY_LAST_PAGE) {
                heroDiscoveryExhausted = true;
                if (!heroDiscoveryLoading && heroItems.isEmpty() && heroResolveInFlight == 0) showPreferenceEmptyState();
            }
            return;
        }

        final int generation = heroGeneration;
        final int page = heroDiscoveryNextPage++;
        heroDiscoveryLoading = true;
        discoveryTask = heroDiscoveryIo.submit(() -> {
            List<NativeContentItem> discovered = Collections.emptyList();
            boolean failed = false;
            try {
                FapelloRepository repository = new FapelloRepository();
                List<FapelloRepository.Model> models = repository.fetchModelListing(
                        getContext().getApplicationContext(),
                        FapelloRepository.LIST_NEW,
                        page
                );
                ArrayList<NativeContentItem> items = new ArrayList<>();
                if (models != null) {
                    for (FapelloRepository.Model model : models) {
                        if (model != null && FapelloRepository.isModelUrl(model.url)) {
                            items.add(CreatorCatalog.fromModel(model));
                        }
                    }
                }
                discovered = items;
            } catch (IOException ignored) {
                failed = true;
            }

            final List<NativeContentItem> result = discovered;
            final boolean pageFailed = failed;
            postHeroWork(generation, "hero-discovery", () -> {
                if (closed || generation != heroGeneration) return;
                heroDiscoveryLoading = false;
                if (pageFailed) {
                    heroDiscoveryExhausted = true;
                    return;
                }

                OnlyFapHeroPolicy.appendUniqueCreators(heroDiscoveryItems, result);
                heroCategoryRevision++;
                if (result.isEmpty() || heroDiscoveryNextPage > HERO_DISCOVERY_LAST_PAGE) {
                    heroDiscoveryExhausted = result.isEmpty();
                }
                requestHeroCandidates();
            });
        });
    }

    private void requestMoreCategoryHeroes() {
        if (closed || !active || !shelvesFinished || heroDiscoveryLoading || heroResolveInFlight > 0
                || heroItems.size() >= HERO_MAX_ITEMS) return;
        if (discoveryPreference == ContentPreference.PAWCHIVE || discoveryPreference.onlyFapSource()) {
            heroDiscoveryExhausted = true;
            if (heroItems.isEmpty()) showPreferenceEmptyState();
            return;
        }
        if (heroDiscoveryExhausted || heroCategoryOffset > HERO_CATEGORY_LAST_OFFSET) {
            heroDiscoveryExhausted = true;
            if (heroItems.isEmpty()) showPreferenceEmptyState();
            return;
        }
        final int generation = heroGeneration;
        final ContentPreference mode = discoveryPreference;
        final int offset = heroCategoryOffset;
        heroCategoryOffset += OnlyFapCategoryLoader.PAGE_SIZE;
        heroDiscoveryLoading = true;
        discoveryTask = heroDiscoveryIo.submit(() -> {
            OnlyHavenRepository.CategoryPage batch = null;
            try { batch = categoryHeroSource.category(mode, OnlyFapCategoryLoader.PAGE_SIZE, offset); }
            catch (IOException ignored) { }
            final OnlyHavenRepository.CategoryPage result = batch;
            postHeroWork(generation, "hero-category-discovery", () -> {
                heroDiscoveryLoading = false;
                if (mode != discoveryPreference) return;
                if (result == null) { heroDiscoveryExhausted = true; return; }
                List<NativeContentItem> discovered = new ArrayList<>();
                for (OnlyHavenRepository.Creator creator : result.creators)
                    discovered.add(OnlyHavenRepository.creatorItem(creator));
                OnlyFapHeroPolicy.appendUniqueCreators(heroDiscoveryItems, discovered);
                List<NativeContentItem> category = new ArrayList<>(discoverCandidates);
                OnlyFapHeroPolicy.appendUniqueCreators(category, discovered);
                discoverCandidates = category;
                heroCategoryRevision++;
                heroDiscoveryExhausted = !result.hasMore;
                restoreFilteredHeroPool();
                android.util.Log.i("ZeroChillHero", "pool mode=" + mode.value + " offset=" + offset
                        + " candidates=" + category.size() + " qualified=" + heroItems.size()
                        + " exhausted=" + heroDiscoveryExhausted);
                requestHeroCandidates();
            });
        });
    }

    private void rememberFilteredHeroPool() {
        if (discoveryPreference == ContentPreference.ALL) return;
        List<HeroCandidate> saved = new ArrayList<>();
        for (HeroCandidate item : heroItems) saved.add(new HeroCandidate(item.creator, new ArrayList<>(item.artwork)));
        if (!saved.isEmpty()) filteredHeroPools.put(discoveryPreference, saved);
    }

    private void restoreFilteredHeroPool() {
        if (!active) return;
        List<HeroCandidate> cached = filteredHeroPools.get(discoveryPreference);
        if (cached == null) return;
        for (HeroCandidate item : cached) {
            if (OnlyFapHeroPolicy.inCategory(item.creator, discoverCandidates)) {
                addHeroCandidate(new HeroCandidate(item.creator, new ArrayList<>(item.artwork)));
                if (findHeroCandidate(heroCreatorKey(item.creator)) != null)
                    requestedHeroCreators.add(heroCreatorKey(item.creator));
            }
        }
    }

    private void refreshHeroCandidates() {
        if (closed) return;
        // The All Content worker snapshots shelf exclusions, completion and favorites.
        // Coalesce changes during selection into one fresh pass, as for filtered rows.
        if (discoveryPreference == ContentPreference.ALL) heroCategoryRevision++;
        Set<String> excluded = discoveryPreference == ContentPreference.ALL
                ? OnlyFapHeroPolicy.excluded(CreatorFavoriteStore.names(getContext()),
                        trendingItems, hotItems, popularItems) : new HashSet<>();
        if (discoveryPreference != ContentPreference.ALL) {
            for (HeroCandidate item : heroItems)
                if (!OnlyFapHeroPolicy.inCategory(item.creator, discoverCandidates))
                    excluded.add(heroCreatorKey(item.creator));
            if (startupHero != null && !startupAllowed(startupHero))
                excluded.add(heroCreatorKey(startupHero.creator));
        }
        boolean keepOutgoing = discoveryPreference == ContentPreference.ALL && heroArtworkReady
                && !preferenceHeroPending && heroImage.getDrawable() != null;
        if (startupHero != null && excluded.contains(heroCreatorKey(startupHero.creator)) && !keepOutgoing) {
            startupHero = null;
            if (heroItem == null) {
                Glide.with(heroImage).clear(heroImage);
                clearHeroArt();
                heroTitle.setText("Discover creators");
                heroAction.setVisibility(View.GONE);
            }
        }
        boolean pendingRemoved = pendingHero != null && excluded.contains(heroCreatorKey(pendingHero.creator));
        if (pendingRemoved) {
            pendingHero = null;
            artworkRequestId++;
            Glide.with(preferenceImage).clear(preferenceImage);
        }
        boolean selectedRemoved = heroItem != null &&
                excluded.contains(heroCreatorKey(heroItem.creator));
        heroItems.removeIf(item -> excluded.contains(heroCreatorKey(item.creator)));
        if (selectedRemoved) {
            // The displayed creator and click target stay together until the replacement
            // commits. The outgoing creator is no longer eligible for rotation.
            if (keepOutgoing) startupHero = heroItem;
            heroItem = null;
            heroIndex = -1;
            heroDots.setVisibility(View.GONE);
            if (heroItems.isEmpty() && !preferenceHeroPending && !keepOutgoing) {
                Glide.with(heroImage).clear(heroImage);
                clearHeroArt();
                heroTitle.setText("Discover creators");
                heroAction.setVisibility(View.GONE);
            }
        } else if (heroItem != null) {
            heroIndex = heroItems.indexOf(heroItem);
            updateHeroDots();
        }
        if ((pendingRemoved || selectedRemoved) && active && heroItem == null
                && pendingHero == null && !heroItems.isEmpty()) showHero(0, false);
        scheduleHeroRotation();
        requestHeroCandidates();
    }

    private void resolveHeroAsync(NativeContentItem creator) {
        final int generation = heroGeneration;
        final ContentPreference mode = discoveryPreference;
        final OnlyFapHeroTrace trace = new OnlyFapHeroTrace();
        trace.mark("candidate_selected");
        captureHeroDecodeSize();
        resolutionTask = heroIo.submit(() -> {
            if (closed || generation != heroGeneration) return;

            ArrayList<OnlyFapHeroPolicy.Artwork> portraitArtwork = new ArrayList<>();
            ArrayList<OnlyFapHeroPolicy.Artwork> videoPosters = new ArrayList<>();

            if (mode == ContentPreference.PAWCHIVE) {
                try {
                    PawchiveRepository.Creator profile = PawchiveRepository.profile(creator.url, creator.title);
                    if (profile != null && active && !closed && generation == heroGeneration) {
                        List<NativeContentItem> media = new PawchiveRepository().galleryPage(profile, 0, false).items;
                        ArrayList<OnlyFapHeroPolicy.Artwork> candidates = new ArrayList<>();
                        OnlyFapHeroPolicy.addPreviews(candidates,
                                OnlyFapHeroPolicy.originalResolutionCandidates(media, 3), PawchiveRepository.ORIGIN);
                        for (OnlyFapHeroPolicy.Artwork choice : candidates) {
                            if (!active || closed || generation != heroGeneration || !portraitArtwork.isEmpty()) break;
                            qualifyPortraitArtwork(generation, creator, portraitArtwork, choice, trace);
                        }
                    }
                } catch (IOException ignored) { }
                postHeroWork(generation, "hero-resolution", () -> finishHeroResolution(generation, creator, portraitArtwork));
                return;
            }

            // Use a selected OnlyHaven profile directly. A cross-source lookup can block
            // artwork for a creator whose exact profile is already on the card.
            if ((mode == ContentPreference.ALL || mode.onlyFapSource())
                    && !OnlyHavenRepository.isOnlyHavenUrl(creator.url)) try {
                FapelloRepository fapello = new FapelloRepository();
                FapelloRepository.Model model = null;
                if (FapelloRepository.isModelUrl(creator.url)) {
                    model = new FapelloRepository.Model(
                            creator.title,
                            creator.url,
                            creator.imageUrl
                    );
                } else {
                    String query = heroIdentityQuery(creator);
                    List<FapelloRepository.Model> matches = fapello.searchGalleryModels(
                            getContext().getApplicationContext(), query, 6);
                    if (!matches.isEmpty() && (!heroHasVerifiedHandle(creator, query)
                            || CreatorGalleryMatch.fapelloRank(matches.get(0), query) == CreatorGalleryMatch.HANDLE)) {
                        model = matches.get(0);
                    }
                }

                if (model != null) {
                    for (int mediaPage = 1;
                            active && !closed && generation == heroGeneration &&
                                    mediaPage <= 2 && portraitArtwork.isEmpty();
                            mediaPage++) {
                        List<NativeContentItem> media = fapello.fetchGalleryModelMediaPage(
                                getContext().getApplicationContext(), model, mediaPage).items;
                        // Gallery previews are cropped to a different aspect ratio on the
                        // device. Qualify the original, never the thumbnail. Bound post-page
                        // requests to preserve the fast shelf and gallery loading path.
                        List<NativeContentItem> originals =
                                OnlyFapHeroPolicy.originalResolutionCandidates(
                                        media, HERO_ORIGINAL_CHECKS_PER_PAGE);
                        for (NativeContentItem item : originals) {
                            if (!active || closed || generation != heroGeneration ||
                                    !portraitArtwork.isEmpty()) break;
                            String directOriginal =
                                    FapelloRepository.originalUrlFromPreview(item.imageUrl);
                            if (!directOriginal.isEmpty()) {
                                OnlyFapHeroPolicy.Artwork directChoice =
                                        new OnlyFapHeroPolicy.Artwork(
                                                directOriginal, model.url, false);
                                if (qualifyPortraitArtwork(generation, creator, portraitArtwork, directChoice, trace)) {
                                    continue;
                                }
                            }
                            if (fapelloPostsBlocked) continue;
                            try {
                                CrazyShitRepository.StreamInfo full = fapello.resolvePlayable(
                                        getContext().getApplicationContext(),
                                        item.url
                                );
                                OnlyFapHeroPolicy.Artwork choice =
                                        new OnlyFapHeroPolicy.Artwork(
                                                full.mediaUrl,
                                                full.requestReferer,
                                                false
                                        );
                                qualifyPortraitArtwork(generation, creator, portraitArtwork, choice, trace);
                            } catch (IOException error) {
                                if (error instanceof FapelloSourceException &&
                                        ((FapelloSourceException) error).reason ==
                                                FapelloSourceException.Reason.BLOCKED) {
                                    if (generation == heroGeneration) fapelloPostsBlocked = true;
                                }
                            }
                        }
                    }
                }
            } catch (IOException ignored) { }

            // Fill the next creator slot as soon as this creator has one usable portrait.
            if (active && !closed && generation == heroGeneration && portraitArtwork.isEmpty()
                    && (!mode.onlyFapSource() || OnlyHavenRepository.isOnlyHavenUrl(creator.url))) {
                try {
                    OnlyHavenRepository repository = new OnlyHavenRepository();
                    String query = heroIdentityQuery(creator);
                    OnlyHavenRepository.Creator best = null;
                    if (mode != ContentPreference.ALL || OnlyHavenRepository.isOnlyHavenUrl(creator.url)) {
                        // Use the selected source profile when the card supplies one.
                        java.util.regex.Matcher profile = RemoteSourceConfigManager.snapshot()
                                .onlyHaven.creatorUrlPattern.matcher(creator.url);
                        best = profile.find() && profile.groupCount() >= 2
                                ? new OnlyHavenRepository.Creator(profile.group(1), profile.group(2),
                                        creator.title, creator.url, creator.imageUrl) : null;
                    } else {
                        List<OnlyHavenRepository.Creator> matches = repository.searchGalleryCreators(
                                getContext().getApplicationContext(), query, 6);
                        if (!matches.isEmpty() && (!heroHasVerifiedHandle(creator, query)
                                || CreatorGalleryMatch.onlyHavenRank(matches.get(0), query) == CreatorGalleryMatch.HANDLE)) {
                            best = matches.get(0);
                        }
                    }
                    if (best != null) {
                        for (int page = 1; page <= 2 && portraitArtwork.isEmpty()
                                && active && !closed && generation == heroGeneration; page++) {
                            OnlyHavenRepository.MediaPage media = mode == ContentPreference.ALL
                                    ? repository.fetchCreatorMediaPage(getContext().getApplicationContext(),
                                            best, page, HERO_ONLYHAVEN_MEDIA_SAMPLE)
                                    : categoryHeroSource.media(best, page, HERO_ONLYHAVEN_MEDIA_SAMPLE);
                            OnlyFapHeroPolicy.addVideoPosters(videoPosters, media.items, best.url);
                            ArrayList<OnlyFapHeroPolicy.Artwork> candidates = new ArrayList<>();
                            OnlyFapHeroPolicy.addDirectImages(candidates,
                                    OnlyFapHeroPolicy.originalResolutionCandidates(
                                            media.items, HERO_ORIGINAL_CHECKS_PER_PAGE), best.url);
                            for (OnlyFapHeroPolicy.Artwork choice : candidates) {
                                if (!active || closed || generation != heroGeneration || !portraitArtwork.isEmpty()) break;
                                qualifyPortraitArtwork(generation, creator, portraitArtwork, choice, trace);
                            }
                            if (!media.hasNext) break;
                        }
                    }
                } catch (IOException ignored) { }
            }

            // Video-heavy pages can still provide a full-size portrait poster.
            // Apply the same dimension and ownership checks as gallery photos.
            for (OnlyFapHeroPolicy.Artwork poster : videoPosters) {
                if (!active || closed || generation != heroGeneration || !portraitArtwork.isEmpty()) break;
                qualifyPortraitArtwork(generation, creator, portraitArtwork, poster, trace);
            }

            List<OnlyFapHeroPolicy.Artwork> choices =
                    OnlyFapHeroPolicy.distinctArtwork(portraitArtwork);
            boolean interruptedByNavigation = !active;
            postHeroWork(generation, "hero-resolution", () -> {
                if (closed || generation != heroGeneration) return;
                if (interruptedByNavigation) requestedHeroCreators.remove(heroCreatorKey(creator));
                finishHeroResolution(generation, creator, choices);
            });
        });
    }

    private void finishHeroResolution(
            int generation,
            NativeContentItem creator,
            List<OnlyFapHeroPolicy.Artwork> choices
    ) {
        if (closed || generation != heroGeneration) return;
        heroResolveInFlight = Math.max(0, heroResolveInFlight - 1);

        // A rejected portrait candidate does not consume a hero slot. Keep searching deeper
        // into the discovery pool until all eight slots are filled or candidates are exhausted.
        choices = availableHeroArtwork(creator, choices);
        if (!choices.isEmpty()) {
            HeroCandidate existing = findHeroCandidate(heroCreatorKey(creator));
            if (existing == null) addHeroCandidate(new HeroCandidate(creator, choices));
            else existing.artwork = choices; // Append validated alternatives without restarting the hero.
        }
        requestHeroCandidates();
    }

    private void captureHeroDecodeSize() {
        heroDecodeWidth = Math.max(1, heroImage.getWidth() > 0 ? heroImage.getWidth()
                : getResources().getDisplayMetrics().widthPixels);
        heroDecodeHeight = Math.max(1, heroImage.getHeight() > 0 ? heroImage.getHeight()
                : dp(OnlyFapEditorial.HERO_HEIGHT_DP));
    }

    private com.bumptech.glide.RequestBuilder<Drawable> heroArtworkRequest(
            com.bumptech.glide.RequestManager manager, String image, String referer, boolean qualify,
            int width, int height) {
        com.bumptech.glide.RequestBuilder<Drawable> request = manager.load(remoteImage(image, referer))
                .centerCrop().override(Math.max(1, width), Math.max(1, height))
                .diskCacheStrategy(DiskCacheStrategy.ALL).dontAnimate();
        // Pawchive supplies a bounded preview. The original-size requirement applies to
        // sources that supply original artwork, and the existing target still checks decode success.
        return qualify && !PawchiveRepository.isThumbnail(image)
                ? request.downsample(OnlyFapHeroCrop.NO_UPSCALE).transform(new OnlyFapHeroCrop()) : request;
    }

    private void releaseQualification(FutureTarget<Drawable> target) {
        qualificationTargets.remove(target);
        target.cancel(true);
        Glide.with(getContext().getApplicationContext()).clear(target);
    }

    private void clearQualificationTargets() {
        for (FutureTarget<Drawable> target : new ArrayList<>(qualificationTargets)) releaseQualification(target);
    }

    private boolean qualifyPortraitArtwork(int generation, NativeContentItem creator,
            List<OnlyFapHeroPolicy.Artwork> choices, OnlyFapHeroPolicy.Artwork choice, OnlyFapHeroTrace pipeline) {
        final OnlyFapHeroTrace trace = choices.isEmpty() ? pipeline : new OnlyFapHeroTrace();
        final int width = choices.isEmpty() ? heroDecodeWidth : 360, height = choices.isEmpty() ? heroDecodeHeight : 540;
        trace.mark("original_resolved");
        trace.mark("qualification_started");
        FutureTarget<Drawable> target = heroArtworkRequest(Glide.with(getContext().getApplicationContext()),
                choice.url, choice.referer, true, width, height)
                .listener(new RequestListener<Drawable>() {
                    @Override public boolean onLoadFailed(GlideException e, Object model, Target<Drawable> t, boolean first) { return false; }
                    @Override public boolean onResourceReady(Drawable d, Object model, Target<Drawable> t, DataSource source, boolean first) {
                        trace.mark("qualification_completed", source.name()); return false;
                    }
                }).submit(width, height);
        qualificationTargets.add(target);
        boolean handedOff = false;
        try {
            target.get(); // Source aspect is checked before the exact display crop, in Glide's transform.
            if (closed || generation != heroGeneration || !active) return false;
            boolean first = choices.isEmpty();
            choices.add(choice);
            if (first) {
                handedOff = true;
                postHeroWork(generation, "hero-first-artwork", () -> {
                    try {
                        trace.mark("first_published");
                        if (active && findHeroCandidate(heroCreatorKey(creator)) == null) {
                            HeroCandidate candidate = new HeroCandidate(creator, Collections.singletonList(choice));
                            candidate.trace = trace;
                            addHeroCandidate(candidate);
                        }
                    } finally { releaseQualification(target); }
                });
            }
            return true;
        } catch (Exception failure) {
            trace.mark("qualification_failed", OnlyFapHeroTrace.qualificationFailure(failure));
            return false;
        }
        finally { if (!handedOff) releaseQualification(target); }
    }

    private String heroIdentityQuery(NativeContentItem creator) {
        if (!creator.creatorAliases.isEmpty()) return creator.creatorAliases.get(0);
        return clean(creator.searchQuery).isEmpty() ? creator.title : creator.searchQuery;
    }

    private boolean heroHasVerifiedHandle(NativeContentItem creator, String query) {
        return !creator.creatorAliases.isEmpty() && !CreatorGalleryMatch.handle(query).isEmpty();
    }

    private void addHeroCandidate(HeroCandidate candidate) {
        if (closed || candidate == null || heroItems.size() >= HERO_MAX_ITEMS) return;
        candidate.artwork = availableHeroArtwork(candidate.creator, candidate.artwork);
        if (candidate.artwork.isEmpty()) return;
        String key = heroCreatorKey(candidate.creator);
        if (key.isEmpty() || findHeroCandidate(key) != null || !startupAllowed(candidate)) return;
        heroItems.add(candidate);
        if (discoveryPreference != ContentPreference.ALL)
            android.util.Log.i("ZeroChillHero", "pool mode=" + discoveryPreference.value
                    + " qualified=" + heroItems.size() + " requested=" + requestedHeroCreators.size());
        if (discoveryPreference == ContentPreference.ALL)
            OnlyFapHeroHistory.remember(getContext(), candidate.creator);
        if (heroItem == null && pendingHero == null) {
            showHero(0, false);
        } else {
            if (pendingHero == null) updateHeroDots();
            scheduleHeroRotation();
        }
    }

    private List<OnlyFapHeroPolicy.Artwork> availableHeroArtwork(NativeContentItem creator,
            List<OnlyFapHeroPolicy.Artwork> choices) {
        List<OnlyFapHeroPolicy.Artwork> unique = OnlyFapHeroPolicy.distinctArtwork(choices);
        String key = heroCreatorKey(creator);
        unique.removeIf(choice -> rejectedHeroUrls.contains(choice.url) || heroItems.stream().anyMatch(item ->
                !heroCreatorKey(item.creator).equals(key)
                        && item.artwork.stream().anyMatch(owned -> owned.url.equals(choice.url))));
        return unique;
    }

    private String heroCreatorKey(NativeContentItem creator) {
        return discoveryPreference == ContentPreference.ALL ? CreatorFavoriteStore.key(creator)
                : OnlyFapCategoryLoader.identity(creator);
    }

    private HeroCandidate findHeroCandidate(String key) {
        if (key == null || key.isEmpty()) return null;
        for (HeroCandidate candidate : heroItems) {
            if (key.equals(heroCreatorKey(candidate.creator))) {
                return candidate;
            }
        }
        return null;
    }

    private void showHero(int requestedIndex, boolean animate) {
        if (heroItems.isEmpty()) return;
        if (heroMorph != null) { deferredHeroIndex = requestedIndex; return; }
        int index = Math.floorMod(requestedIndex, heroItems.size());
        HeroCandidate next = heroItems.get(index);
        while (rejectedHeroUrls.contains(next.currentImageUrl()) && next.advance()) { }
        if (rejectedHeroUrls.contains(next.currentImageUrl())) {
            rejectHero(next);
            return;
        }

        finishHeroMorph();
        heroCard.animate().cancel();
        heroCard.setAlpha(1f);
        pendingHero = next;
        pendingHeroAnimate = animate;
        heroHandler.removeCallbacksAndMessages(null);
        next.trace.mark("show_requested");
        captureHeroDecodeSize();
        loadHeroArtwork(next);
    }

    private void commitHeroIdentity(HeroCandidate candidate) {
        heroItem = candidate;
        heroIndex = heroItems.indexOf(candidate);
        pendingHero = null;
        bindHeroCopy(candidate.creator);
        heroAction.setVisibility(View.VISIBLE);
        updateHeroDots();
    }

    private void traceVisible(HeroCandidate candidate, ImageView image) {
        final long committedAt = android.os.SystemClock.uptimeMillis();
        image.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (closed || heroItem != candidate || heroImage != image) {
                    image.getViewTreeObserver().removeOnPreDrawListener(this); return true;
                }
                if (image.isShown() && image.getAlpha() > 0f
                        && image.getGlobalVisibleRect(new android.graphics.Rect())
                        && android.os.SystemClock.uptimeMillis() > committedAt) {
                    image.getViewTreeObserver().removeOnPreDrawListener(this);
                    Runnable visible = () -> {
                        if (!closed && heroItem == candidate && heroImage == image && image.isShown())
                            candidate.trace.mark("image_visible");
                    };
                    if (android.os.Build.VERSION.SDK_INT >= 29 && image.isHardwareAccelerated())
                        image.getViewTreeObserver().registerFrameCommitCallback(visible);
                    else image.postOnAnimation(visible);
                } else image.postInvalidateOnAnimation();
                return true;
            }
        });
        image.invalidate();
    }

    private void loadHeroArtwork(HeroCandidate candidate) {
        if (closed || candidate == null || !startupAllowed(candidate)) return;
        if (pendingHero == null && heroItem == candidate) pendingHero = candidate;
        if (pendingHero != candidate) return;
        if (preferenceHeroPending) {
            loadPreferenceArtwork(candidate);
            return;
        }
        captureHeroDecodeSize();
        final String imageUrl = candidate.currentImageUrl();
        final String referer = candidate.currentReferer();
        if (clean(imageUrl).isEmpty()) {
            handleHeroArtworkFailure(candidate, imageUrl);
            return;
        }
        try {
            finishHeroCrossfade();
            final int requestId = ++artworkRequestId;
            final ImageView targetView = preferenceImage;
            Glide.with(targetView).clear(targetView);
            final boolean startupCrossfade = startupHero != null && heroImage.getDrawable() != null;
            candidate.trace.mark("display_started");
            com.bumptech.glide.RequestBuilder<Drawable> request = heroArtworkRequest(Glide.with(targetView),
                    imageUrl, referer, !candidate.usingAvatar(), heroDecodeWidth, heroDecodeHeight)
                    .listener(new RequestListener<Drawable>() {
                        @Override
                        public boolean onLoadFailed(
                                GlideException e,
                                Object model,
                                Target<Drawable> target,
                                boolean first
                        ) {
                            post(() -> {
                                if (!closed && requestId == artworkRequestId)
                                    handleHeroArtworkFailure(candidate, imageUrl);
                            });
                            return false;
                        }

                        @Override
                        public boolean onResourceReady(
                                Drawable resource,
                                Object model,
                                Target<Drawable> target,
                                DataSource dataSource,
                                boolean first
                        ) {
                            if (closed || requestId != artworkRequestId || pendingHero != candidate || !startupAllowed(candidate)
                                    || !imageUrl.equals(candidate.currentImageUrl())) return true;
                            {
                                candidate.trace.mark("resource_ready", dataSource.name());
                                post(() -> {
                                    if (pendingHero != candidate || !imageUrl.equals(candidate.currentImageUrl())
                                            || !startupAllowed(candidate) || !ownsPendingArtwork(requestId, targetView)) return;
                                    if (commitHeroArtwork(requestId, targetView, dataSource, startupCrossfade)) {
                                        commitHeroIdentity(candidate);
                                        heroArtworkReady = true;
                                        startupHero = null;
                                        candidate.trace.mark("commit_completed", dataSource.name());
                                        traceVisible(candidate, targetView);
                                        scheduleHeroRotation();
                                        presentPreference();
                                    }
                                });
                                if (discoveryPreference == ContentPreference.ALL && !candidate.usingAvatar()) metadataIo.execute(() ->
                                        OnlyFapHeroMemory.remember(getContext(), candidate.creator, imageUrl, referer));
                            }
                            return false;
                        }
                    });
            request.into(artworkTarget(targetView));
        } catch (Exception ignored) {
            handleHeroArtworkFailure(candidate, imageUrl);
        }
    }

    private com.bumptech.glide.request.target.DrawableImageViewTarget artworkTarget(ImageView view) {
        return new com.bumptech.glide.request.target.DrawableImageViewTarget(view) {
            @Override public void onLoadCleared(Drawable placeholder) {
                // Glide can clear either owner during teardown. Drop transition references
                // before that owner's EngineResource is released, without recursively clearing it.
                if (heroCrossfade != null || heroCircularReveal != null)
                    finishHeroCrossfade(view != preferenceImage);
                super.onLoadCleared(placeholder);
            }
        };
    }

    /** Never move a drawable away from its owning Glide request. Swap the live targets instead. */
    private boolean ownsPendingArtwork(int requestId, ImageView targetView) {
        com.bumptech.glide.request.Request request =
                new com.bumptech.glide.request.target.DrawableImageViewTarget(targetView).getRequest();
        return !closed && requestId == artworkRequestId && targetView == preferenceImage
                && request != null && request.isComplete() && !request.isCleared()
                && targetView.getDrawable() != null;
    }

    private boolean commitHeroArtwork(int requestId, ImageView targetView, DataSource source,
            boolean startupCrossfade) {
        if (!ownsPendingArtwork(requestId, targetView)) return false;
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.ARTWORK_READY, SmartCacheDiagnostics.Provider.UNKNOWN, 1);
        ImageView outgoing = heroImage;
        // Normal replacement previously kept the same view/background. Preserve those
        // background roles when swapping the two live targets (preference rifts still swap normally).
        Drawable incomingBackground = targetView.getBackground();
        targetView.setBackground(outgoing.getBackground());
        outgoing.setBackground(incomingBackground);
        heroImage = targetView;
        styleHeroArtwork();
        preferenceImage = outgoing;
        heroImage.setAlpha(1f);
        heroImage.bringToFront();
        if (coldSnapshot != null) coldSnapshot.setHero(heroImage);
        com.bumptech.glide.request.Request outgoingRequest =
                new com.bumptech.glide.request.target.DrawableImageViewTarget(outgoing).getRequest();
        boolean outgoingReady = outgoingRequest != null && outgoingRequest.isComplete()
                && !outgoingRequest.isCleared() && outgoing.getDrawable() != null;
        boolean circle = pendingHeroAnimate && heroItem != null && heroArtworkReady
                && !startupCrossfade && active && isAttachedToWindow()
                && ZeroChillMotion.animationsEnabled(getContext()) && outgoingReady
                && heroImage.isHardwareAccelerated() && heroImage.getWidth() > 0 && heroImage.getHeight() > 0;
        if (circle && startHeroCircularReveal(outgoing)) {
            // Keep both original Glide request owners alive through the reveal.
        } else if (ZeroChillMotion.animationsEnabled(getContext()) && outgoingReady) {
            final int duration = startupCrossfade ? 350 : 240;
            preferenceImage.setAlpha(0f); // A is drawn only inside the original crossfade.
            // The bounded reveal wrapper is tied to its own view; crossfade the owned frame itself.
            if (outgoing.getDrawable() instanceof ThumbnailFades.FadeDrawable)
                ((ThumbnailFades.FadeDrawable) outgoing.getDrawable()).finish();
            // Keep Glide's original 350 ms crossfade, and keep A's owning target alive.
            Drawable incoming = heroImage.getDrawable();
            heroImage.setImageDrawable(outgoing.getDrawable());
            new com.bumptech.glide.request.transition.DrawableCrossFadeTransition(duration, true)
                    .transition(incoming, new com.bumptech.glide.request.target.DrawableImageViewTarget(heroImage));
            heroCrossfade = (android.graphics.drawable.TransitionDrawable) heroImage.getDrawable();
            postDelayed(crossfadeCleanup, duration);
        } else {
            // Preserve the normal 240 ms new-image reveal and its eligibility rules.
            if (ZeroChillMotion.animationsEnabled(getContext()))
                new com.bumptech.glide.request.target.DrawableImageViewTarget(heroImage).onResourceReady(
                        heroImage.getDrawable(), ThumbnailFades.heroTransition(source));
            preferenceImage.setAlpha(0f);
            Glide.with(preferenceImage).clear(preferenceImage);
        }
        return true;
    }

    /** Reveal the new live Glide target inside a growing circle over the previous target. */
    private boolean startHeroCircularReveal(ImageView outgoing) {
        final ImageView incoming = heroImage;
        int cx = incoming.getWidth() / 2;
        int cy = Math.round(incoming.getHeight() * .47f);
        float outerX = Math.max(cx, incoming.getWidth() - cx);
        float outerY = Math.max(cy, incoming.getHeight() - cy);
        float endRadius = (float) Math.hypot(outerX, outerY);
        try {
            android.animation.Animator reveal = android.view.ViewAnimationUtils.createCircularReveal(
                    incoming, cx, cy, 0f, endRadius);
            reveal.setDuration(650L);
            reveal.setInterpolator(new android.view.animation.DecelerateInterpolator());
            heroRevealOutgoing = outgoing;
            heroCircularReveal = reveal;
            outgoing.setAlpha(1f);
            incoming.setAlpha(1f);
            reveal.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    if (heroCircularReveal == animation) completeHeroCircularReveal();
                }
            });
            heroRipple.setAccent(AppearanceTheme.accent(getContext()));
            heroRipple.reveal();
            reveal.start();
            postDelayed(circularRevealCleanup, 650L);
            return true;
        } catch (RuntimeException ignored) {
            // If an unusual device cannot do hardware circular reveals, use the
            // original Glide crossfade path instead of breaking the hero.
            heroRevealOutgoing = null;
            heroCircularReveal = null;
            heroRipple.reset();
            return false;
        }
    }

    private void completeHeroCircularReveal() {
        finishHeroCircularReveal(true);
        if (heroItem != null) heroItem.trace.mark("transition_finished");
    }

    private void finishHeroCircularReveal(boolean clearOutgoing) {
        removeCallbacks(circularRevealCleanup);
        android.animation.Animator animation = heroCircularReveal;
        heroCircularReveal = null;
        if (animation != null) {
            animation.removeAllListeners();
            animation.cancel();
        }
        ImageView outgoing = heroRevealOutgoing;
        heroRevealOutgoing = null;
        heroRipple.reset();
        if (outgoing != null && outgoing != heroImage) {
            outgoing.setAlpha(0f);
            if (clearOutgoing) Glide.with(outgoing).clear(outgoing);
        }
    }

    private void completeHeroCrossfade() {
        finishHeroCrossfade();
        if (heroItem != null) heroItem.trace.mark("transition_finished");
    }

    private void finishHeroCrossfade() {
        finishHeroCrossfade(true);
    }

    private void finishHeroCrossfade(boolean clearOutgoing) {
        finishHeroCircularReveal(clearOutgoing);
        if (heroCrossfade == null) return;
        removeCallbacks(crossfadeCleanup);
        com.bumptech.glide.request.Request request =
                new com.bumptech.glide.request.target.DrawableImageViewTarget(heroImage).getRequest();
        // A lifecycle clear may already have released B. Never reinstall it in that case.
        if (heroImage.getDrawable() == heroCrossfade && request != null
                && request.isComplete() && !request.isCleared())
            heroImage.setImageDrawable(heroCrossfade.getDrawable(1));
        heroCrossfade = null;
        preferenceImage.setAlpha(0f);
        if (clearOutgoing) Glide.with(preferenceImage).clear(preferenceImage);
    }

    /** A separate Glide target retains ownership of the outgoing image until the fade ends. */
    private void loadPreferenceArtwork(HeroCandidate candidate) {
        loadPreferenceArtwork(candidate, false, false, null);
    }

    private boolean currentPreferenceArtwork(int generation, HeroCandidate candidate, String url,
            boolean startup) {
        return !closed && generation == heroGeneration && preferenceHeroPending
                && (startup ? heroItem == null && startupHero == candidate : pendingHero == candidate)
                && url.equals(candidate.currentImageUrl()) && startupAllowed(candidate);
    }

    private void loadPreferenceArtwork(HeroCandidate candidate, boolean startup, boolean cacheOnly,
            NativeContentItem fallback) {
        finishHeroCrossfade();
        final int requestId = ++artworkRequestId;
        final int generation = heroGeneration;
        final String url = candidate.currentImageUrl();
        final ImageView targetView = preferenceImage;
        Glide.with(targetView).clear(targetView);
        if (clean(url).isEmpty()) { handleHeroArtworkFailure(candidate, url); return; }
        captureHeroDecodeSize();
        candidate.trace.mark("display_started");
        heroArtworkRequest(Glide.with(targetView), url, candidate.currentReferer(),
                !startup && !candidate.usingAvatar(), heroDecodeWidth, heroDecodeHeight)
                .onlyRetrieveFromCache(cacheOnly)
                .listener(new RequestListener<Drawable>() {
                    @Override public boolean onLoadFailed(GlideException error, Object model,
                            Target<Drawable> target, boolean first) {
                        post(() -> {
                            if (requestId != artworkRequestId || !currentPreferenceArtwork(generation, candidate, url, startup)) return;
                            if (!startup) { handleHeroArtworkFailure(candidate, url); return; }
                            retryStartupHero(candidate, cacheOnly, fallback);
                        });
                        return false;
                    }
                    @Override public boolean onResourceReady(Drawable resource, Object model,
                            Target<Drawable> target, DataSource source, boolean first) {
                        if (requestId != artworkRequestId || !currentPreferenceArtwork(generation, candidate, url, startup)) return true;
                        candidate.trace.mark("resource_ready", source.name());
                        post(() -> {
                            if (ownsPendingArtwork(requestId, targetView)
                                    && currentPreferenceArtwork(generation, candidate, url, startup))
                                commitPreferenceArtwork(generation, candidate);
                        });
                        return false;
                    }
                }).into(artworkTarget(targetView));
    }

    private void commitPreferenceArtwork(int generation, HeroCandidate candidate) {
        if (closed || generation != heroGeneration || !preferenceHeroPending
                || (pendingHero != candidate && (heroItem != null || startupHero != candidate))
                || !startupAllowed(candidate)) return;
        boolean startup = pendingHero != candidate;
        previousHeroTitle.setText(heroTitle.getText());
        previousHeroTitle.setContentDescription(heroCard.getContentDescription());
        previousHeroHint.setText(heroHint.getText());
        previousHeroTitle.setVisibility(View.VISIBLE);
        previousHeroHint.setVisibility(View.VISIBLE);
        previousHeroTitle.setAlpha(1f); previousHeroHint.setAlpha(1f);
        if (startup) bindHeroCopy(candidate.creator);
        else commitHeroIdentity(candidate);
        heroTitle.setAlpha(0f); heroHint.setAlpha(0f);
        ImageView outgoing = heroImage;
        heroImage = preferenceImage;
        styleHeroArtwork();
        preferenceImage = outgoing;
        // Glide already installed the resource on this target; its request stays attached.
        heroImage.setAlpha(0f);
        heroImage.bringToFront(); // Reorder only the stable image host, never detach a live Glide target.
        if (coldSnapshot != null) coldSnapshot.setHero(heroImage);
        preferenceHeroPending = false;
        heroArtworkReady = true;
        if (!startup) startupHero = null;
        heroAction.setEnabled(true); heroCard.setEnabled(true);
        heroAction.setVisibility(View.VISIBLE);
        preferenceLoading.setVisibility(View.INVISIBLE);
        updateHeroDots();
        if (!startup && discoveryPreference == ContentPreference.ALL && !candidate.usingAvatar()) {
            String image = candidate.currentImageUrl(), referer = candidate.currentReferer();
            metadataIo.execute(() -> OnlyFapHeroMemory.remember(getContext(), candidate.creator, image, referer));
        }
        candidate.trace.mark("commit_completed");
        traceVisible(candidate, heroImage);
        ContentPreference.acknowledge(getContext(), "onlyfap");
        if (!active || !isAttachedToWindow() || !ZeroChillMotion.animationsEnabled(getContext())) {
            settleHeroMorph();
            return;
        }
        heroMorph = android.animation.ValueAnimator.ofFloat(0f, 1f);
        heroMorph.setDuration(LIQUID_RIFT_MS);
        heroMorph.setInterpolator(new android.view.animation.LinearInterpolator());
        heroMorph.addUpdateListener(animation -> applyLiquidRift((float) animation.getAnimatedValue()));
        heroMorph.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) { settleHeroMorph(); }
        });
        applyLiquidRift(0f);
        heroMorph.start();
    }

    private static float phase(float p, float start, float end) {
        float t = Math.max(0f, Math.min(1f, (p - start) / (end - start)));
        return t * t * (3f - 2f * t);
    }

    private void applyLiquidRift(float p) {
        riftProgress = p;
        float collapse = phase(p, .08f, .35f);
        float reveal = phase(p, .35f, .82f);
        preferenceImage.setAlpha(1f - collapse);
        preferenceImage.setScaleX(1f + .03f * collapse);
        preferenceImage.setScaleY(1f + .03f * collapse);
        ((LiquidRiftImageView) preferenceImage).rift(1f, collapse);
        heroImage.setAlpha(p < .35f ? 0f : 1f);
        heroImage.setScaleX(1.03f - .03f * reveal);
        heroImage.setScaleY(1.03f - .03f * reveal);
        ((LiquidRiftImageView) heroImage).rift(reveal, 1f - reveal);
        float title = phase(p, .72f, .92f), hint = phase(p, .79f, .98f);
        heroTitle.setAlpha(title); heroHint.setAlpha(hint);
        heroTitle.setTranslationY(dp(5) * (1f - title));
        heroHint.setTranslationY(dp(4) * (1f - hint));
        float oldCopy = 1f - phase(p, .02f, .25f);
        previousHeroTitle.setAlpha(oldCopy); previousHeroHint.setAlpha(oldCopy);
        // Controls stay in place and usable. Only the gallery ink settles last.
        heroAction.setAlpha(phase(p, .84f, 1f));
    }

    private void pulsePreferenceSelector() {
        if (selectorPulse != null) { selectorPulse.cancel(); selectorPulse = null; }
        preferenceSelector.setTextColor(AppearanceTheme.accent(getContext()));
        if (!active || !ZeroChillMotion.animationsEnabled(getContext())) return;
        final int accent = AppearanceTheme.accent(getContext());
        selectorPulse = android.animation.ValueAnimator.ofFloat(0f, 1f);
        selectorPulse.setDuration(150L);
        selectorPulse.addUpdateListener(a -> {
            float pulse = (float) Math.sin(Math.PI * (float) a.getAnimatedValue());
            preferenceSelector.setTextColor((int) selectorColors.evaluate(
                    pulse * .7f, accent, accent));
        });
        selectorPulse.start();
    }

    /** Cancel without ending the animator, which would flash a superseded incoming hero. */
    private void cancelHeroMorphForSelection() {
        if (heroMorph == null) return;
        heroMorph.removeAllListeners(); heroMorph.removeAllUpdateListeners(); heroMorph.cancel(); heroMorph = null;
        deferredHeroIndex = -1;
        if (riftProgress < .35f) {
            ImageView incoming = heroImage; heroImage = preferenceImage; preferenceImage = incoming;
            heroTitle.setText(previousHeroTitle.getText()); heroHint.setText(previousHeroHint.getText());
            heroCard.setContentDescription(previousHeroTitle.getContentDescription());
            heroImage.bringToFront();
            updateHeroShade();
            if (coldSnapshot != null) coldSnapshot.setHero(heroImage);
        }
        settleHeroMorph();
    }

    private void finishHeroMorph() {
        finishHeroCrossfade();
        if (heroMorph != null) heroMorph.end();
        if (selectorPulse != null) { selectorPulse.cancel(); selectorPulse = null; }
        preferenceSelector.setTextColor(AppearanceTheme.accent(getContext()));
    }

    private void settleHeroMorph() {
        if (heroMorph != null) {
            heroMorph.removeAllUpdateListeners(); heroMorph.removeAllListeners(); heroMorph = null;
        }
        ((LiquidRiftImageView) heroImage).resetRift();
        ((LiquidRiftImageView) preferenceImage).resetRift();
        heroTitle.setTranslationY(0f); heroHint.setTranslationY(0f); heroAction.setAlpha(1f);
        heroImage.setAlpha(1f); heroTitle.setAlpha(1f); heroHint.setAlpha(1f);
        previousHeroTitle.setVisibility(View.GONE); previousHeroHint.setVisibility(View.GONE);
        preferenceImage.setAlpha(0f);
        Glide.with(preferenceImage).clear(preferenceImage);
        scheduleHeroRotation();
        if (deferredHeroIndex >= 0) {
            final int index = deferredHeroIndex, generation = heroGeneration;
            deferredHeroIndex = -1;
            post(() -> { if (!closed && active && generation == heroGeneration) showHero(index, false); });
        }
    }

    private void showPreferenceEmptyState() {
        if (!preferenceHeroPending) return;
        preferenceHeroPending = false;
        heroArtworkReady = false;
        Glide.with(heroImage).clear(heroImage);
        Glide.with(preferenceImage).clear(preferenceImage);
        clearHeroArt();
        preferenceImage.setAlpha(0f);
        heroTitle.setText("No featured creator");
        heroHint.setText("No usable portrait for " + discoveryPreference.label + ". Pull down to retry.");
        heroAction.setVisibility(View.GONE);
        heroCard.setEnabled(true);
        heroCard.setContentDescription("No featured creator for " + discoveryPreference.label);
        preferenceLoading.setVisibility(View.INVISIBLE);
        heroDots.setVisibility(View.GONE);
    }

    private void handleHeroArtworkFailure(
            HeroCandidate candidate,
            String failedUrl
    ) {
        if (closed || candidate == null || !heroItems.contains(candidate) ||
                !failedUrl.equals(candidate.currentImageUrl())) return;
        if (!clean(failedUrl).isEmpty()) rejectedHeroUrls.add(failedUrl);
        if (candidate.advance()) {
            if (candidate == pendingHero || candidate == heroItem) loadHeroArtwork(candidate);
            return;
        }
        rejectHero(candidate);
    }

    private void rejectHero(HeroCandidate candidate) {
        if (closed || candidate == null) return;
        int removed = heroItems.indexOf(candidate);
        if (removed >= 0) heroItems.remove(removed);
        if (pendingHero == candidate) pendingHero = null;
        if (heroItem != null && heroItem != candidate) {
            heroIndex = heroItems.indexOf(heroItem);
            updateHeroDots(); scheduleHeroRotation(); requestHeroCandidates();
            return;
        }
        if (heroItems.isEmpty()) {
            heroItem = null;
            if (preferenceHeroPending) {
                requestHeroCandidates();
                return;
            }
            heroIndex = -1;
            heroDots.setVisibility(View.GONE);
            heroAction.setVisibility(View.GONE);
            heroTitle.setText("Discover creators");
            heroCard.setContentDescription("OnlyFap featured creator");
            heroHint.setText("Loading featured creator artwork…");
            if (startupAllowed(startupHero)) showStartupCopy(startupHero);
            requestHeroCandidates();
            return;
        }
        int next = Math.min(Math.max(0, removed), heroItems.size() - 1);
        showHero(next, false);
        requestHeroCandidates();
    }

    private void bindHeroCopy(NativeContentItem creator) {
        heroTitle.setText(creator.title);
        String detail = clean(creator.description);
        // Fapzone lists lookup providers, not four verified galleries. Preserve arbitrary
        // creator descriptions and keep the full source names available to TalkBack.
        boolean combined = "Bunkr + Fapello + OnlyHaven + WikiFeet X".equals(detail);
        heroHint.setText(combined ? "Searches 4 sources" : detail.isEmpty() ? "Pictures + videos" : detail);
        heroCard.setContentDescription("Open " + creator.title + " gallery" +
                (combined ? ". Searches " + detail.replace(" + ", ", ") : ""));
    }

    private void updateHeroDots() {
        heroDots.show(heroIndex, heroItems.size(), AppearanceTheme.accent(getContext()),
                active && !preferenceHeroPending && heroItems.size() > 1
                        && ZeroChillMotion.animationsEnabled(getContext()));
        if (preferenceHeroPending || heroItems.size() <= 1) {
            heroDots.setVisibility(View.INVISIBLE);
            return;
        }
        heroDots.setVisibility(View.VISIBLE);
    }

    private void refreshHeroSet() {
        if (!active || closed) return;
        if (discoveryPreference != ContentPreference.ALL) {
            requestHeroCandidates();
            scheduleHeroSetRefresh();
            return;
        }
        // Retain a usable hero until a replacement is available. No blank refresh interval.
        if (heroResolveInFlight == 0 && !heroSelectionLoading && !heroDiscoveryLoading
                && pendingHero == null && heroMorph == null) {
            heroGeneration++;
            clearQualificationTargets();
            if (heroItem != null) {
                heroItems.clear();
                heroItems.add(heroItem);
                heroIndex = 0;
            } else heroItems.clear();
            heroDiscoveryItems.clear();
            heroDiscoveryNextPage = HERO_DISCOVERY_FIRST_PAGE;
            heroDiscoveryExhausted = false;
            requestedHeroCreators.clear();
            if (heroItem != null) requestedHeroCreators.add(heroCreatorKey(heroItem.creator));
            rejectedHeroUrls.clear();
            requestHeroCandidates();
        }
        scheduleHeroSetRefresh();
    }

    private void scheduleHeroSetRefresh() {
        heroRefreshHandler.removeCallbacksAndMessages(null);
        if (!active || closed) return;
        heroRefreshHandler.postDelayed(
                this::refreshHeroSet,
                OnlyFapRefreshPolicy.REFRESH_AFTER_MS
        );
    }

    private boolean rotateHero(android.os.Message message) {
        if (message.what != ROTATE_HERO) return false;
        if (canRotateHero()) showHero(heroIndex + 1, true);
        return true;
    }

    private boolean canRotateHero() {
        return active && !closed && heroItem != null && pendingHero == null
                && !preferenceHeroPending && heroMorph == null && heroItems.size() > 1;
    }

    private void scheduleHeroRotation() {
        // New candidates must not postpone a deadline already owned by the displayed hero.
        if (!canRotateHero()) heroHandler.removeMessages(ROTATE_HERO);
        else if (!heroHandler.hasMessages(ROTATE_HERO)) {
            heroHandler.sendEmptyMessageDelayed(ROTATE_HERO, HERO_ROTATION_MS);
            heroItem.trace.mark("rotation_scheduled", "pool_" + heroItems.size());
        }
    }

    private int heroPlaceholder() {
        if (interfaceStyle == InterfaceStyle.CLASSIC) return 0xff0d1013;
        if (interfaceStyle == InterfaceStyle.MATERIAL_3) return 0xff1b1d25;
        return 0xff140e1c;
    }

    private void clearHeroArt() {
        stopDrift();
        heroImage.setImageDrawable(new ColorDrawable(heroPlaceholder()));
        updateHeroShade();
    }

    private void styleHeroArtwork() {
        updateHeroShade();
        stopDrift();
        post(this::startDrift);
    }

    private void updateHeroShade() {
        heroShade.setBackground(interfaceStyle == InterfaceStyle.CLASSIC ? classicHeroShade()
                : interfaceStyle == InterfaceStyle.MATERIAL_3 ? materialHeroShade()
                : OnlyFapEditorial.shade(getContext(), heroImage.getDrawable()));
    }

    private void startDrift() {
        if (drifting || !active || closed || !heroArtworkReady || !isAttachedToWindow()
                || scroll.getScrollY() >= heroCard.getHeight() || !hasWindowFocus()
                || !ZeroChillMotion.animationsEnabled(getContext()) || lowShelfMemory()) return;
        // Animate only the common image layer. The two live target views still own filter morphs.
        drifting = true;
        heroImages.animate().scaleX(1.036f).scaleY(1.036f).setDuration(HERO_ROTATION_MS)
                .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator()).start();
    }

    private void stopDrift() {
        drifting = false;
        heroImages.animate().cancel();
        heroImages.setScaleX(1f);
        heroImages.setScaleY(1f);
    }

    private void openHero() {
        if (preferenceHeroPending) return;
        finishHeroMorph();
        HeroCandidate selected = heroItem != null ? heroItem : startupHero;
        if (selected != null && selected.creator != null) openCreator(selected.creator, heroImage);
    }

    private void openCreator(NativeContentItem creator, View anchor) {
        listener.onOpenCreator(creator, anchor);
        rememberVisit(creator);
    }

    private void rememberVisit(NativeContentItem creator) {
        if (closed) return;
        String key = OnlyFapCategoryLoader.identity(creator);
        if (key.isEmpty()) return;
        recent.removeIf(item -> OnlyFapCategoryLoader.identity(item).equals(key));
        recent.add(0, creator);
        if (recent.size() > 8) recent.remove(8);
    }

    private static int portraitInitialsColor(Context context) {
        return androidx.core.graphics.ColorUtils.setAlphaComponent(AppearanceTheme.accent(context), 112);
    }

    private final class PortraitBinding {
        final CreatorAvatarImageView image;
        final boolean circle;
        NativeContentItem creator;
        String signature, profile;
        boolean missing;
        int revision;

        final int width;

        PortraitBinding(CreatorAvatarImageView image, int width) {
            this.width = width;
            this.image = image;
            this.circle = width == 0;
        }

        void bind(NativeContentItem item, CreatorAvatarOverrideStore.Override custom) {
            String key = primaryKey(item);
            if (custom != null) key += "\n" + custom.imageUrl + "\n" + custom.referer + "\n"
                    + custom.focusX + ":" + custom.focusY + ":" + custom.zoom;
            creator = item;
            if (key.equals(signature)) {
                if (needsRecovery()) requestShelfArtwork();
                return;
            }
            reset();
            signature = key;
            profile = CreatorAvatarFallback.homeProfile(item);
            int token = revision;
            if (custom == null) loadPrimary(false);
            else {
                image.setAvatarCrop(custom.focusX, custom.focusY, custom.zoom);
                show(Glide.with(image).load(portraitModel(custom.imageUrl, custom.referer)).dontTransform(),
                        error -> { if (revision == token && !closed) loadPrimary(false); });
            }
        }

        void reset() {
            revision++;
            signature = null;
            missing = false;
            SharedArtworkReveal.finishNow(image);
            Glide.with(image).clear(image);
            image.setImageDrawable(null);
            image.clearAvatarCrop();
        }

        boolean needsRecovery() {
            return missing && !profile.isEmpty();
        }

        private void loadPrimary(boolean retry) {
            image.clearAvatarCrop();
            String url = creator.imageUrl.trim();
            int token = revision;
            String key = primaryKey(creator);
            if (!preparePrimary(creator)) {
                recover();
                return;
            }
            show(portraitRequest(Glide.with(image), portraitModel(url, portraitReferer(creator)), width),
                    error -> {
                        if (revision != token || closed) return;
                        AppPerformance.record(retry ? "OnlyFap portrait retry failed" : "OnlyFap portrait primary failed", 0);
                        portraitRecovery().primaryFailed(key, retry ? null : error);
                        recover();
                    });
        }

        private void recover() {
            missing = true;
            File ready = portraitRecovery == null ? null : portraitRecovery.ready(creator);
            if (ready != null) useRecovered(ready);
            else requestShelfArtwork();
        }

        void useRecovered(File art) {
            missing = false;
            int token = revision;
            show(portraitRequest(Glide.with(image), art, width), error -> {
                if (revision != token) return;
                portraitRecovery().forget(creator, art);
                missing = true;
                requestShelfArtwork();
            });
        }

        private void show(com.bumptech.glide.RequestBuilder<Drawable> request,
                java.util.function.Consumer<GlideException> failed) {
            request.priority(com.bumptech.glide.Priority.HIGH)
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .transition(SharedArtworkReveal.homeArtwork(circle ? "onlyfap-avatar" : "onlyfap-shelf",
                            OnlyFapCategoryLoader.identity(creator), circle, OnlyFapHubView.this::shelfUnderPressure))
                    .listener(new RequestListener<Drawable>() {
                        @Override public boolean onLoadFailed(GlideException error, Object model,
                                Target<Drawable> target, boolean first) {
                            post(() -> failed.accept(error));
                            return false;
                        }
                        @Override public boolean onResourceReady(Drawable resource, Object model,
                                Target<Drawable> target, DataSource source, boolean first) { return false; }
                    }).into(image);
        }
    }

    private com.bumptech.glide.RequestBuilder<Drawable> portraitRequest(
            com.bumptech.glide.RequestManager manager, Object model, int width) {
        if (width == 0) return manager.load(model).circleCrop();
        return manager.load(model).override(width, OnlyFapEditorial.height(width)).centerCrop();
    }

    private GlideUrl portraitModel(String url, String referer) {
        if (PawchiveRepository.isArtwork(url) || PawchiveRepository.isDeliveryFor(referer, url))
            return CreatorAvatarFallback.model(url, referer);
        return remoteImage(url, referer);
    }

    private GlideUrl remoteImage(String imageUrl, String referer) {
        LazyHeaders.Builder headers = new LazyHeaders.Builder()
                .addHeader("User-Agent", USER_AGENT);
        if (PawchiveRepository.isArtwork(imageUrl)) headers.setHeader("Referer", PawchiveRepository.ORIGIN);
        else if (!clean(referer).isEmpty()) headers.addHeader("Referer", referer);
        return new GlideUrl(imageUrl, headers.build());
    }

    private List<NativeContentItem> safe(List<NativeContentItem> items) {
        return items == null
                ? Collections.emptyList()
                : new ArrayList<>(items);
    }

    private TextView text(String value, float size, int color) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private String initials(String value) {
        String clean = clean(value);
        if (clean.isEmpty()) return "?";
        String[] parts = clean.split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, 1).toUpperCase(java.util.Locale.US);
        }
        return (parts[0].substring(0, 1) +
                parts[parts.length - 1].substring(0, 1))
                .toUpperCase(java.util.Locale.US);
    }

    private String clean(String value) {
        return value == null ? "" : value.replace('\u00a0', ' ').trim();
    }

    private void saveRailState(Bundle out, String key, RecyclerView rail) {
        RecyclerView.LayoutManager manager = rail.getLayoutManager();
        if (!(manager instanceof LinearLayoutManager)) return;
        LinearLayoutManager linear = (LinearLayoutManager) manager;
        int position = linear.findFirstVisibleItemPosition();
        if (position < 0) return;
        View child = linear.findViewByPosition(position);
        int offset = child == null ? 0 : child.getLeft() - rail.getPaddingLeft();
        out.putInt(key + "_position", position);
        out.putInt(key + "_offset", offset);
    }

    private void restoreRailState(Bundle state, String key, RecyclerView rail) {
        if (state == null || !state.containsKey(key + "_position")) return;
        RecyclerView.LayoutManager manager = rail.getLayoutManager();
        if (!(manager instanceof LinearLayoutManager)) return;
        int position = state.getInt(key + "_position", 0);
        int offset = state.getInt(key + "_offset", 0);
        int generation = heroGeneration;
        rail.post(() -> {
            if (!closed && generation == heroGeneration)
                ((LinearLayoutManager) manager).scrollToPositionWithOffset(position, offset);
        });
    }

    private void applyPendingRestoreState() {
        Bundle state = pendingRestoreState;
        if (state == null) return;
        pendingRestoreState = null;

        int restoredHero = state.getInt("hero_index", -1);
        if (restoredHero >= 0 && restoredHero < heroItems.size()) {
            showHero(restoredHero, false);
        }

        restoreRailState(state, "trending", trendingShelf.rail);
        restoreRailState(state, "new", newShelf.rail);
        restoreRailState(state, "hot", hotShelf.rail);
        restoreRailState(state, "popular", popularShelf.rail);

        int y = Math.max(0, state.getInt("scroll_y", 0));
        int generation = heroGeneration;
        scroll.post(() -> {
            if (!closed && generation == heroGeneration) scroll.scrollTo(0, y);
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static final class HeroCandidate {
        final NativeContentItem creator;
        OnlyFapHeroTrace trace = new OnlyFapHeroTrace();
        List<OnlyFapHeroPolicy.Artwork> artwork;
        int artworkIndex;

        HeroCandidate(NativeContentItem creator, List<OnlyFapHeroPolicy.Artwork> artwork) {
            this.creator = creator;
            this.artwork = artwork;
        }

        // Kept for the rotation regression fixture, which only needs one image.
        HeroCandidate(NativeContentItem creator, String imageUrl, String referer) {
            this(creator, Collections.singletonList(
                    new OnlyFapHeroPolicy.Artwork(imageUrl, referer, true)));
        }

        boolean advance() {
            if (artworkIndex + 1 >= artwork.size()) return false;
            artworkIndex++;
            return true;
        }

        boolean usingAvatar() {
            return artwork.get(artworkIndex).avatar;
        }

        String currentImageUrl() {
            return artwork.get(artworkIndex).url;
        }

        String currentReferer() {
            return artwork.get(artworkIndex).referer;
        }
    }

    private static final Object FAVORITE_PAYLOAD = new Object();
    private long nextShelfId;

    private static boolean sameCreator(NativeContentItem first, NativeContentItem second) {
        return first == second || (first.title.equals(second.title) && first.url.equals(second.url)
                && first.imageUrl.equals(second.imageUrl) && first.uploader.equals(second.uploader)
                && first.description.equals(second.description) && first.searchQuery.equals(second.searchQuery)
                && java.util.Objects.equals(first.sourceMediaUrl, second.sourceMediaUrl)
                && java.util.Objects.equals(first.sourcePageUrl, second.sourcePageUrl)
                && java.util.Objects.equals(first.galleryDetail, second.galleryDetail) && first.creatorAliases.equals(second.creatorAliases)
                && first.creatorProfileUrls.equals(second.creatorProfileUrls));
    }

    private static String portraitArtworkKey(NativeContentItem creator) {
        return creator.imageUrl.trim() + "\n" + portraitReferer(creator);
    }

    private static String primaryKey(NativeContentItem creator) {
        return OnlyFapCategoryLoader.identity(creator) + "\n" + portraitArtworkKey(creator);
    }

    private boolean preparePrimary(NativeContentItem creator) {
        String url = creator.imageUrl.trim();
        return CreatorAvatarFallback.homePortraitUrl(url)
                && !PreparedGalleryThumbnails.hostCoolingDown(java.net.URI.create(url).getHost())
                && (portraitRecovery == null || !portraitRecovery.primaryCoolingDown(primaryKey(creator)));
    }

    private static String portraitReferer(NativeContentItem creator) {
        return creator.uploader.trim().isEmpty() ? creator.url : creator.uploader;
    }

    private static final class CreatorShelf {
        String subtitle;
        final LinearLayout container;
        final RecyclerView rail;
        List<NativeContentItem> presented;
        final CreatorPortraitAdapter adapter;

        CreatorShelf(
                LinearLayout container,
                RecyclerView rail,
                CreatorPortraitAdapter adapter
        ) {
            this.container = container;
            this.rail = rail;
            this.adapter = adapter;
        }
    }

    private final class CreatorPortraitAdapter extends RecyclerView.Adapter<CreatorPortraitAdapter.Holder> {
        private final RecyclerView rail;
        private final java.util.HashMap<String, Long> stableIds = new java.util.HashMap<>();
        private final Set<String> favorites = new HashSet<>();
        private List<NativeContentItem> items = Collections.emptyList();
        private List<String> identities = Collections.emptyList();
        private List<NativeContentItem> deferredItems;
        private volatile int editRevision;
        private int artworkDirection = 1;
        private long lastHorizontalScroll;
        private float screensPerSecond;

        private final Format format;
        private final int cardWidth;
        private int layoutCardWidth;
        private RecyclerView.ItemDecoration editorialDecoration;

        CreatorPortraitAdapter(RecyclerView rail, Format format) {
            this.format = format;
            cardWidth = dp(format.widthDp);
            layoutCardWidth = cardWidth;
            this.rail = rail;
            setHasStableIds(true);
            rail.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override public void onScrolled(@NonNull RecyclerView view, int dx, int dy) {
                    if (dx != 0) {
                        long now = android.os.SystemClock.uptimeMillis();
                        artworkDirection = dx < 0 ? -1 : 1;
                        long elapsed = Math.max(8L, Math.min(50L, now - lastHorizontalScroll));
                        lastHorizontalScroll = now;
                        screensPerSecond = Math.abs(dx) * 1000f / Math.max(1, view.getWidth()) / elapsed;
                        onShelfScroll();
                    }
                }
                @Override public void onScrollStateChanged(@NonNull RecyclerView view, int state) {
                    if (state == RecyclerView.SCROLL_STATE_IDLE) {
                        screensPerSecond = 0f;
                        requestShelfArtwork();
                    }
                    if (state == RecyclerView.SCROLL_STATE_IDLE && deferredItems != null) {
                        List<NativeContentItem> next = deferredItems;
                        deferredItems = null;
                        replace(next);
                    }
                }
            });
        }

        void restyleGeometryAndCards() {
            GridLayoutManager layout = (GridLayoutManager) rail.getLayoutManager();
            int first = layout.findFirstVisibleItemPosition();
            View anchor = layout.findViewByPosition(first);
            int offset = anchor == null ? 0 : layout.getDecoratedLeft(anchor) - rail.getPaddingLeft();
            int rows = interfaceStyle == InterfaceStyle.CLASSIC ? 2 : format.rows;
            int width = interfaceStyle == InterfaceStyle.CLASSIC ? dp(128) : cardWidth;
            if (layout.getSpanCount() != rows) layout.setSpanCount(rows);
            layoutCardWidth = width;
            int height = rows * (OnlyFapEditorial.height(width) + dp(10))
                    + rail.getPaddingTop() + rail.getPaddingBottom();
            ViewGroup.LayoutParams railParams = rail.getLayoutParams();
            if (railParams.height != height) {
                railParams.height = height;
                rail.setLayoutParams(railParams);
            }
            if (editorialDecoration != null) {
                boolean attached = false;
                for (int i = 0; i < rail.getItemDecorationCount(); i++)
                    attached |= rail.getItemDecorationAt(i) == editorialDecoration;
                if (interfaceStyle == InterfaceStyle.ZEROCHILL && !attached)
                    rail.addItemDecoration(editorialDecoration);
                else if (interfaceStyle != InterfaceStyle.ZEROCHILL && attached)
                    rail.removeItemDecoration(editorialDecoration);
            }
            for (int i = 0; i < rail.getChildCount(); i++) {
                RecyclerView.ViewHolder child = rail.getChildViewHolder(rail.getChildAt(i));
                if (child instanceof Holder) styleCard((Holder) child);
            }
            if (first >= 0) layout.scrollToPositionWithOffset(first, offset);
        }

        private void styleCard(Holder holder) {
            if (holder.style == interfaceStyle) return;
            holder.style = interfaceStyle;
            boolean classic = interfaceStyle == InterfaceStyle.CLASSIC;
            boolean material = interfaceStyle == InterfaceStyle.MATERIAL_3;
            holder.card.setRadius(dp(classic ? 14 : material ? 20 : 8));
            RecyclerView.LayoutParams cardParams = (RecyclerView.LayoutParams) holder.card.getLayoutParams();
            int cardHeight = OnlyFapEditorial.height(layoutCardWidth);
            if (cardParams.width != layoutCardWidth || cardParams.height != cardHeight) {
                cardParams.width = layoutCardWidth;
                cardParams.height = cardHeight;
                holder.card.setLayoutParams(cardParams);
            }
            holder.card.setCardBackgroundColor(material ? 0xff292c36 : classic
                    ? ZeroChillUi.color(getContext(), R.color.zc_surface_pressed) : 0xff171220);
            holder.title.setTextSize(classic ? 14.5f : material ? 16f
                    : format == Format.HOT ? 19f : cardWidth <= dp(124) ? 14f : 15.5f);
            holder.title.setLetterSpacing(classic || material ? 0f : -.018f);
            int inset = classic ? dp(12) : layoutCardWidth <= dp(124) ? dp(9) : dp(12);
            holder.title.setPadding(inset, 0, inset, classic ? dp(4) : inset);
            holder.title.setMinLines(classic ? 2 : 0);
            holder.title.setTypeface(material
                    ? android.graphics.Typeface.create("sans-serif-medium", 0)
                    : android.graphics.Typeface.DEFAULT_BOLD);
            AppearanceFont.heading(holder.title);
            holder.initials.setTextSize(classic ? 34f : material ? 26f : 24f);
            holder.initials.setTextColor(classic ? 0x48ffffff : portraitInitialsColor(getContext()));
            View shade = ((ViewGroup) holder.card.getChildAt(0)).getChildAt(2);
            FrameLayout.LayoutParams shadeParams = (FrameLayout.LayoutParams) shade.getLayoutParams();
            int shadeHeight = classic ? dp(92) : Math.max(dp(104), layoutCardWidth * 4 / 5);
            if (shadeParams.height != shadeHeight) {
                shadeParams.height = shadeHeight;
                shade.setLayoutParams(shadeParams);
            }
            if (classic) shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.TRANSPARENT, 0x20000000, 0xee000000}));
            else if (material) shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.TRANSPARENT, 0x33000000, 0xe9161820}));
            else shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x00040109, 0x18040109, 0x50040109, 0xab040109, 0xf6040109}));
            holder.favorite.setColorFilter(classic || material ? AppearanceTheme.accent(getContext())
                    : OnlyFapEditorial.FAVORITE_PINK);
            styleCardOutline(holder, holder.favorite.getVisibility() == VISIBLE);
        }

        private void styleCardOutline(Holder holder, boolean saved) {
            boolean branded = interfaceStyle == InterfaceStyle.ZEROCHILL;
            boolean material = interfaceStyle == InterfaceStyle.MATERIAL_3;
            holder.card.setStrokeColor(branded ? 0xc4ff83c1 : saved ? AppearanceTheme.accent(getContext())
                    : 0xff383c46);
            holder.card.setStrokeWidth(saved || material ? dp(1) : 0);
        }

        void replace(List<NativeContentItem> next) {
            int revision = ++editRevision;
            deferredItems = null;
            java.util.LinkedHashMap<String, NativeContentItem> incoming = new java.util.LinkedHashMap<>();
            if (next != null) for (NativeContentItem item : next)
                if (item != null) incoming.putIfAbsent(OnlyFapCategoryLoader.identity(item), item);

            if (!incoming.isEmpty() && rail.getScrollState() != RecyclerView.SCROLL_STATE_IDLE) {
                deferredItems = new ArrayList<>(incoming.values());
                return;
            }
            if (format != Format.RECENT && rail.canScrollHorizontally(-1)) {
                java.util.LinkedHashMap<String, NativeContentItem> retained = new java.util.LinkedHashMap<>();
                for (String key : identities) if (incoming.containsKey(key)) retained.put(key, incoming.remove(key));
                retained.putAll(incoming);
                incoming = retained;
            }

            List<NativeContentItem> oldItems = items;
            List<String> oldKeys = identities;
            List<NativeContentItem> updated = new ArrayList<>(incoming.values());
            List<String> keys = new ArrayList<>(incoming.keySet());
            if (oldItems.isEmpty() || updated.isEmpty()) {
                installItems(updated, keys);
                if (!oldItems.isEmpty()) notifyItemRangeRemoved(0, oldItems.size());
                if (!updated.isEmpty()) notifyItemRangeInserted(0, updated.size());
                return;
            }
            Runnable diffWork = () -> {
                if (editRevision != revision) return;
                androidx.recyclerview.widget.DiffUtil.DiffResult diff =
                        androidx.recyclerview.widget.DiffUtil.calculateDiff(new androidx.recyclerview.widget.DiffUtil.Callback() {
                    @Override public int getOldListSize() { return oldItems.size(); }
                    @Override public int getNewListSize() { return updated.size(); }
                    @Override public boolean areItemsTheSame(int old, int next) {
                        return oldKeys.get(old).equals(keys.get(next));
                    }
                    @Override public boolean areContentsTheSame(int old, int next) {
                        return sameCreator(oldItems.get(old), updated.get(next));
                    }
                });
                Runnable apply = () -> {
                    if (editRevision != revision) return;
                    if (rail.getScrollState() != RecyclerView.SCROLL_STATE_IDLE || rail.isComputingLayout()) {
                        if (rail.isComputingLayout()) rail.post(() -> {
                            if (editRevision == revision) replace(updated);
                        });
                        else deferredItems = updated;
                        return;
                    }
                    LinearLayoutManager layout = (LinearLayoutManager) rail.getLayoutManager();
                    int first = layout.findFirstVisibleItemPosition();
                    View child = layout.findViewByPosition(first);
                    int keep = first >= 0 && first < oldKeys.size() ? keys.indexOf(oldKeys.get(first)) : -1;
                    int offset = child == null ? 0 : layout.getDecoratedLeft(child) - rail.getPaddingLeft();
                    boolean anchor = child != null && keep >= 0 && rail.canScrollHorizontally(-1);
                    installItems(updated, keys);
                    diff.dispatchUpdatesTo(this);
                    if (anchor && keep != first) layout.scrollToPositionWithOffset(keep, offset);
                    requestShelfArtwork();
                };
                if (Looper.myLooper() == Looper.getMainLooper()) apply.run();
                else new Handler(Looper.getMainLooper()).post(apply);
            };
            if (active && !closed) shelfIo.execute(diffWork);
            else diffWork.run();
        }

        private void installItems(List<NativeContentItem> next, List<String> keys) {
            items = next;
            identities = keys;
            stableIds.keySet().retainAll(keys);
            for (String key : keys)
                if (!stableIds.containsKey(key)) stableIds.put(key, ++nextShelfId);
            updateFavorites(false);
            requestShelfArtwork();
        }

        void refreshFavorites() { updateFavorites(true); }

        private void updateFavorites(boolean dispatch) {
            Context context = rail.getContext();
            Set<String> latest = new HashSet<>();
            for (int i = 0; i < items.size(); i++) {
                String key = identities.get(i);
                boolean saved = CreatorFavoriteStore.contains(context, items.get(i));
                if (saved) latest.add(key);
                if (dispatch && saved != favorites.contains(key)) notifyItemChanged(i, FAVORITE_PAYLOAD);
            }
            favorites.clear();
            favorites.addAll(latest);
        }

        void close() {
            editRevision++;
            deferredItems = null;
        }

        @Override public long getItemId(int position) { return stableIds.get(identities.get(position)); }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position, @NonNull List<Object> payloads) {
            if (!payloads.isEmpty() && payloads.stream().allMatch(payload -> payload == FAVORITE_PAYLOAD)) {
                bindFavorite(holder, position, true);
            } else onBindViewHolder(holder, position);
        }

        private void bindFavorite(Holder holder, int position, boolean animate) {
            boolean saved = favorites.contains(identities.get(position));
            holder.card.setContentDescription("Open " + items.get(position).title + " gallery" + (saved ? ", favorite" : ""));
            styleCardOutline(holder, saved);
            ImageView heart = holder.favorite;
            boolean added = saved && heart.getVisibility() != VISIBLE;
            heart.animate().cancel();
            heart.setVisibility(saved ? VISIBLE : GONE);
            heart.setScaleX(1f);
            heart.setScaleY(1f);
            if (animate && added && ZeroChillMotion.animationsEnabled(getContext())) {
                heart.setScaleX(.56f);
                heart.setScaleY(.56f);
                heart.animate().scaleX(1f).scaleY(1f).setDuration(230)
                        .setInterpolator(new android.view.animation.OvershootInterpolator()).start();
            }
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context context = parent.getContext();
            MaterialCardView card = new MaterialCardView(context);
            ZeroChillUi.styleMediaCard(card, R.dimen.zc_radius_medium);
            card.setRadius(dp(8));
            card.setCardBackgroundColor(0xff171220);
            card.setClipToOutline(true);
            card.setCardElevation(0f);
            card.setStrokeWidth(0);
            card.setClickable(true);
            card.setFocusable(true);
            ZeroChillMotion.installPressFeedback(card);

            RecyclerView.LayoutParams cardParams = new RecyclerView.LayoutParams(
                    layoutCardWidth, OnlyFapEditorial.height(layoutCardWidth)
            );
            cardParams.setMargins(
                    0,
                    0,
                    BrowseUi.dp(context, 10),
                    BrowseUi.dp(context, 10)
            );
            card.setLayoutParams(cardParams);

            FrameLayout frame = new FrameLayout(context);
            card.addView(frame, new MaterialCardView.LayoutParams(-1, -1));

            TextView initials = new TextView(context);
            initials.setGravity(Gravity.CENTER);
            initials.setTextColor(portraitInitialsColor(context));
            initials.setTextSize(24f);
            initials.setTypeface(null, android.graphics.Typeface.BOLD);
            frame.addView(initials, new FrameLayout.LayoutParams(-1, -1));

            CreatorAvatarImageView image = new CreatorAvatarImageView(context);
            image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            frame.addView(image, new FrameLayout.LayoutParams(-1, -1));

            View shade = new View(context);
            shade.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{
                            0x00040109, 0x18040109, 0x50040109, 0xab040109, 0xf6040109
                    }
            ));
            FrameLayout.LayoutParams shadeParams =
                    new FrameLayout.LayoutParams(-1, Math.max(dp(104), cardWidth * 4 / 5), Gravity.BOTTOM);
            frame.addView(shade, shadeParams);

            ImageView favorite = OnlyFapEditorial.favoriteMark(context);
            FrameLayout.LayoutParams favoriteParams =
                    new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP | Gravity.END);
            favoriteParams.topMargin = dp(8);
            favoriteParams.setMarginEnd(dp(8));
            frame.addView(favorite, favoriteParams);

            TextView title = new TextView(context);
            title.setTextColor(Color.WHITE);
            title.setTextSize(format == Format.HOT ? 19f : cardWidth <= dp(124) ? 14f : 15.5f);
            title.setLetterSpacing(-.018f);
            title.setGravity(Gravity.BOTTOM | Gravity.START);
            int inset = cardWidth <= dp(124) ? dp(9) : dp(12);
            title.setPadding(inset, 0, inset, inset);
            title.setShadowLayer(dp(4), 0f, dp(1), 0xdd000000);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            AppearanceFont.heading(title);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);
            title.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
            frame.addView(title, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

            return new Holder(card, image, initials, title, favorite);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            NativeContentItem creator = items.get(position);
            Context context = holder.card.getContext();
            styleCard(holder);
            holder.title.setText(creator.title);
            holder.initials.setText(initialsStatic(creator.title));
            bindFavorite(holder, position, false);
            holder.card.setOnClickListener(v -> openCreator(creator, holder.image));
            holder.card.setOnLongClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                Activity activity = ShitTokShareSheet.activity(v);
                if (activity == null) return false;
                boolean saved = CreatorFavoriteStore.contains(context, creator);
                return OnlyFapEditorial.preview(holder.image, creator, VideoActionSheet.section("CREATOR",
                        VideoActionSheet.action(saved ? R.drawable.ic_action_heart_filled : R.drawable.ic_action_heart_outline,
                                saved ? "Unfavorite" : "Favorite", "", () -> {
                                    LibrarySaveActions.toggleCreator(activity, creator, () -> {
                                        int bound = holder.getBindingAdapterPosition();
                                        if (bound >= 0 && bound < identities.size()
                                                && identities.get(bound).equals(OnlyFapCategoryLoader.identity(creator))) {
                                            refreshFavorites();
                                        }
                                    });
                                })));
            });

            if (holder.portrait == null) holder.portrait = new PortraitBinding(holder.image, cardWidth);
            holder.portrait.bind(creator, portraitOverride(creator));
        }

        @Override
        public void onViewAttachedToWindow(@NonNull Holder holder) {
            super.onViewAttachedToWindow(holder);
            styleCard(holder);
            if (holder.portrait != null && holder.portrait.needsRecovery()) requestShelfArtwork();
        }

        @Override
        public void onViewRecycled(@NonNull Holder holder) {
            if (holder.portrait != null) holder.portrait.reset();
            holder.card.setOnClickListener(null);
            holder.card.setOnLongClickListener(null);
            super.onViewRecycled(holder);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        void planArtwork(List<OnlyFapArtworkQueue.Artwork> plan, boolean constrained) {
            LinearLayoutManager layout = (LinearLayoutManager) rail.getLayoutManager();
            int first = layout.findFirstVisibleItemPosition();
            int last = layout.findLastVisibleItemPosition();
            int rows = interfaceStyle == InterfaceStyle.CLASSIC ? 2 : format.rows;
            int visible = rows * Math.max(1, (rail.getWidth() + layoutCardWidth - 1) / layoutCardWidth);
            int ahead = constrained ? visible : Math.min(30,
                    Math.round(visible * (2f + Math.min(1f, screensPerSecond))));
            if (last < 0) last = -1;
            int position = artworkDirection > 0 ? last + 1 : first - 1;
            for (int i = 0; i < ahead && position >= 0 && position < items.size(); i++, position += artworkDirection) {
                NativeContentItem creator = items.get(position);
                if (preparePrimary(creator) && portraitOverride(creator) == null) {
                    String key = portraitArtworkKey(creator) + "\n" + cardWidth;
                    plan.add(new OnlyFapArtworkQueue.Artwork(key, () -> portraitRequest(Glide.with(getContext()),
                            portraitModel(creator.imageUrl.trim(), portraitReferer(creator)), cardWidth)
                            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)));
                }
            }
        }

        void planRecovery(List<OnlyFapPortraitRecovery.Demand> plan) {
            LinearLayoutManager layout = (LinearLayoutManager) rail.getLayoutManager();
            int position = artworkDirection > 0 ? layout.findLastVisibleItemPosition() + 1
                    : layout.findFirstVisibleItemPosition() - 1;
            int rows = interfaceStyle == InterfaceStyle.CLASSIC ? 2 : format.rows;
            int lookAhead = Math.min(12, Math.max(4, rail.getWidth() * rows * 2 / Math.max(1, layoutCardWidth)));
            for (int i = 0; i < lookAhead && position >= 0 && position < items.size(); i++, position += artworkDirection) {
                NativeContentItem item = items.get(position);
                if (!preparePrimary(item) && portraitOverride(item) == null)
                    plan.add(new OnlyFapPortraitRecovery.Demand(item, false));
            }
        }

        private static String initialsStatic(String value) {
            String clean = value == null ? "" : value.trim();
            if (clean.isEmpty()) return "?";
            String[] parts = clean.split("\\s+");
            if (parts.length == 1) {
                return parts[0].substring(0, 1).toUpperCase(java.util.Locale.US);
            }
            return (parts[0].substring(0, 1) +
                    parts[parts.length - 1].substring(0, 1))
                    .toUpperCase(java.util.Locale.US);
        }

        static final class Holder extends RecyclerView.ViewHolder {
            final MaterialCardView card;
            final CreatorAvatarImageView image;
            final TextView initials;
            final TextView title;
            final ImageView favorite;
            PortraitBinding portrait;
            InterfaceStyle style = InterfaceStyle.ZEROCHILL;

            Holder(
                    MaterialCardView card,
                    CreatorAvatarImageView image,
                    TextView initials,
                    TextView title,
                    ImageView favorite
            ) {
                super(card);
                this.card = card;
                this.image = image;
                this.initials = initials;
                this.title = title;
                this.favorite = favorite;
            }
        }
    }
}
