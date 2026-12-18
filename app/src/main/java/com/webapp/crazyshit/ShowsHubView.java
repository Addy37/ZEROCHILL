package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.view.ViewAnimationUtils;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.MultiTransformation;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.load.resource.bitmap.CenterCrop;
import com.bumptech.glide.signature.ObjectKey;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Nuvio-inspired proof-of-concept landing page for the Shows tab. */
final class ShowsHubView extends FrameLayout {
    interface Listener {
        void onOpen(NativeContentItem item);

        default void onOpen(NativeContentItem item, View sourceView) {
            onOpen(item);
        }
    }

    interface ContinueListener {
        void onResume(PlaybackHistoryStore.Item item);

        default void onResume(PlaybackHistoryStore.Item item, View sourceView) {
            onResume(item);
        }
    }

    interface PrewarmListener {
        void onPrewarm(NativeContentItem item);
    }

    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";
    private static final long HERO_ROTATION_MS = 6_000L;
    private static final int HERO_MAX_ITEMS = 8;

    private static final int MATERIAL_SURFACE = 0xff17191f;
    private static final int MATERIAL_OUTLINE = 0xff383c46;
    private final int shelfTitleHeight;
    private boolean brandedTitles;
    private InterfaceStyle interfaceStyle = InterfaceStyle.ZEROCHILL;
    private final Listener listener;
    private final Listener weeklyListener;
    private final ContinueListener continueListener;
    private final PrewarmListener prewarmListener;
    private final ShowsContinueFrameStore.Listener continueFrameListener =
            this::onContinueFrameUpdated;
    private final Handler heroHandler = new Handler(Looper.getMainLooper());
    private int heroShuffleSeed = new java.util.Random().nextInt();
    private final Set<String> rejectedHeroImages = new HashSet<>();
    private final ScrollView scroll;
    private final ColdTabSnapshot snapshot;
    private final HorizontalSwipeFrameLayout heroSwipe;
    private final MaterialCardView heroArtworkCard;
    private final TextView heroBrand;
    private final Drawable defaultHeroScrim;
    private final LinearLayout content;
    private final LinearLayout body;
    private final MaterialCardView heroCard;
    private final ImageView heroBackdrop;
    private ImageView heroImage;
    private final LinearLayout heroCopy;
    private final LinearLayout heroControls;
    private final View heroShade;
    private boolean heroOnScreen = true;
    private Target<Drawable> heroPreload;
    private String heroPreloadKey;
    private final ImageView heroSearch;
    private final ImageView heroMore;
    private ImageView heroPrevious;
    private final TextView heroSource;
    private final TextView heroTitle;
    private final ImageView heroTitleLogo;
    private final TextView heroHint;
    private final TextView heroAction;
    private final LinearLayout heroDots;
    private final TextView loadingLabel;
    private final TextView directoryStatus;
    private final java.util.Map<String, Runnable> failedDirectories = new java.util.LinkedHashMap<>();
    private final ContinueShelf continueShelf;
    private final Shelf thisWeekShelf;
    private final Shelf crazyShelf;
    private final Shelf efuktShelf;
    private final Shelf categoryShelf;
    private final Shelf kaoticCategoryShelf;
    private final Shelf baddieHubCategoryShelf;
    private final Shelf xMegaDriveCategoryShelf;
    private final List<Shelf> categoryRails;
    private View.OnScrollChangeListener navigationScroll;
    private Shelf touchedShelf, plannedShelf;
    private int plannedStart;
    private boolean planPosted, waitingForShelfIndex;
    private OnlyFapArtworkQueue shelfQueue;
    private final Runnable artworkPlan = this::planCategoryArtwork;

    private List<NativeContentItem> thisWeekItems = Collections.emptyList();
    private List<NativeContentItem> crazyItems = Collections.emptyList();
    private List<NativeContentItem> efuktItems = Collections.emptyList();
    private List<NativeContentItem> categoryItems = Collections.emptyList();
    private List<NativeContentItem> kaoticCategoryItems = Collections.emptyList();
    private List<NativeContentItem> baddieHubCategoryItems = Collections.emptyList();
    private List<NativeContentItem> xMegaDriveCategoryItems = Collections.emptyList();
    private boolean waitingForBundledHero;
    private List<NativeContentItem> heroItems = Collections.emptyList();
    private NativeContentItem heroItem;
    private int heroIndex = -1;
    private int heroArtworkRequest;
    private Animator heroRevealAnimator;
    private boolean active;
    private ShowsCategoryLoader categoryLoader;
    private boolean xMegaFallbackLoading;
    private Bundle pendingRestoreState;
    private final Bundle lateRailOffsets = new Bundle();

    ShowsHubView(
            Context context,
            Listener listener,
            ContinueListener continueListener,
            PrewarmListener prewarmListener
    ) {
        this(context, listener, continueListener, prewarmListener, listener);
    }

    ShowsHubView(
            Context context,
            Listener listener,
            ContinueListener continueListener,
            PrewarmListener prewarmListener,
            Listener weeklyListener
    ) {
        super(context);
        TextView titleMeasure = text("", 12f, Color.WHITE);
        styleThumbnailCaption(titleMeasure);
        shelfTitleHeight = Math.max(dp(43), titleMeasure.getLineHeight() * 2 + dp(9));
        this.listener = listener;
        this.weeklyListener = weeklyListener;
        this.continueListener = continueListener;
        this.prewarmListener = prewarmListener;
        setBackgroundColor(ZeroChillUi.background(context));

        scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        // Shows owns its header inside the hero, so no shared-header underlap is needed.
        setClipChildren(false);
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
        ZeroChillMotion.installPressFeedback(heroCard);

        FrameLayout heroFrame = new FrameLayout(context);
        heroCard.addView(heroFrame, new MaterialCardView.LayoutParams(-1, -1));

        heroBackdrop = new ImageView(context);
        heroBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        heroBackdrop.setBackground(new ColorDrawable(Color.rgb(13, 16, 19)));
        heroBackdrop.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        heroBackdrop.setScaleX(1.08f);
        heroBackdrop.setScaleY(1.08f);
        heroBackdrop.setAlpha(0.46f);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            heroBackdrop.setRenderEffect(RenderEffect.createBlurEffect(
                    dp(18),
                    dp(18),
                    Shader.TileMode.CLAMP
            ));
        }
        heroFrame.addView(heroBackdrop, new FrameLayout.LayoutParams(-1, -1));

        View backdropDim = new View(context);
        backdropDim.setBackgroundColor(Color.argb(92, 0, 0, 0));
        backdropDim.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        heroFrame.addView(backdropDim, new FrameLayout.LayoutParams(-1, -1));

        heroArtworkCard = new MaterialCardView(context);
        heroArtworkCard.setRadius(0f);
        heroArtworkCard.setCardElevation(0f);
        heroArtworkCard.setStrokeWidth(0);
        heroArtworkCard.setCardBackgroundColor(Color.TRANSPARENT);
        heroArtworkCard.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int heroArtworkHeight = Math.max(dp(180), Math.min(dp(320),
                Math.round(getResources().getDisplayMetrics().widthPixels * 9f / 16f)));
        FrameLayout.LayoutParams heroArtworkParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                heroArtworkHeight,
                Gravity.TOP
        );
        heroArtworkParams.topMargin = 0;
        heroFrame.addView(heroArtworkCard, heroArtworkParams);

        heroPrevious = new FeaturedImage(context);
        heroPrevious.setVisibility(View.GONE);
        heroPrevious.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        heroArtworkCard.addView(heroPrevious, new MaterialCardView.LayoutParams(-1, -1));

        heroImage = new FeaturedImage(context);

        heroImage.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        heroArtworkCard.addView(heroImage, new MaterialCardView.LayoutParams(-1, -1));

        int heroBackground = ZeroChillUi.background(context);
        heroShade = new View(context);
        // Fade over the artwork itself, reaching the control-bar color at its edge.
        android.graphics.drawable.ShapeDrawable heroScrim =
                new android.graphics.drawable.ShapeDrawable(
                        new android.graphics.drawable.shapes.RectShape());
        heroScrim.setShaderFactory(new android.graphics.drawable.ShapeDrawable.ShaderFactory() {
            @Override public Shader resize(int width, int height) {
                return new android.graphics.LinearGradient(0, 0, 0, Math.max(1, height),
                        new int[] {
                                Color.argb(128, 0, 0, 0), Color.argb(88, 0, 0, 0), Color.TRANSPARENT,
                                Color.argb(161, Color.red(heroBackground),
                                        Color.green(heroBackground), Color.blue(heroBackground)),
                                heroBackground
                        }, new float[] {0f, 0.30f, 0.53f, 0.77f, 1f}, Shader.TileMode.CLAMP);
            }
        });
        defaultHeroScrim = heroScrim;
        heroShade.setBackground(heroScrim);
        heroShade.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        heroFrame.addView(heroShade, new FrameLayout.LayoutParams(-1, heroArtworkHeight));

        LinearLayout heroBar = new LinearLayout(context);
        heroBar.setOrientation(LinearLayout.HORIZONTAL);
        heroBar.setGravity(Gravity.CENTER_VERTICAL);
        heroBar.setPadding(dp(20), dp(15), dp(20), dp(15));

        heroBrand = text("Shows", 28f, Color.WHITE);
        ZeroChillTypography.apply(heroBrand, ZeroChillTypography.Role.DISPLAY);
        heroBrand.setTextSize(28f);
        heroBrand.setTypeface(null, android.graphics.Typeface.BOLD);
        AppearanceFont.heading(heroBrand);
        heroBrand.setGravity(Gravity.CENTER_VERTICAL);
        heroBrand.setSingleLine(true);
        heroBrand.setShadowLayer(dp(8), 0f, dp(2), Color.argb(150, 0, 0, 0));
        heroBar.addView(heroBrand, new LinearLayout.LayoutParams(0, -1, 1f));
        heroSearch = heroHeaderAction(R.drawable.ic_nav_search, "Search Shows");
        heroBar.addView(heroSearch, new LinearLayout.LayoutParams(dp(48), dp(48)));
        heroMore = heroHeaderAction(R.drawable.ic_more_overflow, "More Shows options");
        LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        moreParams.setMarginStart(dp(4));
        heroBar.addView(heroMore, moreParams);

        heroFrame.addView(heroBar, new FrameLayout.LayoutParams(-1, dp(78), Gravity.TOP));

        heroDots = new LinearLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                // Leave room for the selected marker on narrow phones and at large font scales.
                int count = getChildCount();
                if (count > 0 && MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                    int slot = Math.min(dp(24), MeasureSpec.getSize(widthSpec) / count);
                    for (int i = 0; i < count; i++) getChildAt(i).getLayoutParams().width = slot;
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        heroDots.setVisibility(View.GONE);
        heroDots.setContentDescription("Featured show position");

        heroCopy = new LinearLayout(context);
        heroCopy.setOrientation(LinearLayout.VERTICAL);
        heroCopy.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        heroCopy.setPadding(dp(20), 0, dp(20), dp(5));
        FrameLayout.LayoutParams heroCopyParams =
                new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        heroCopyParams.bottomMargin = dp(60);
        heroFrame.addView(heroCopy, heroCopyParams);

        heroSource = text("FEATURED", 10f, Color.WHITE);
        heroSource.setShadowLayer(dp(4), 0, dp(1), Color.BLACK);
        heroSource.setTypeface(null, android.graphics.Typeface.BOLD);
        heroSource.setLetterSpacing(0.2f);
        heroSource.setGravity(Gravity.CENTER);
        heroCopy.addView(heroSource);

        heroTitle = new ShowsWordmark.Label(context);
        heroTitle.setText(R.string.shows_featured);
        heroTitle.setTextColor(Color.WHITE);
        heroTitle.setTextSize(24f);
        heroTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        heroTitle.setGravity(Gravity.START);
        heroTitle.setTextAlignment(TEXT_ALIGNMENT_GRAVITY);
        heroTitle.setShadowLayer(dp(8), 0f, dp(2), Color.argb(160, 0, 0, 0));
        heroTitle.setMaxLines(2);
        heroTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams heroTitleParams = new LinearLayout.LayoutParams(-1, -2);
        heroTitleParams.topMargin = dp(4);
        heroCopy.addView(heroTitle, heroTitleParams);
        heroTitleLogo = new ImageView(context);
        heroTitleLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        heroTitleLogo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        heroTitleLogo.setVisibility(View.GONE);
        heroCopy.addView(heroTitleLogo, new LinearLayout.LayoutParams(-1, dp(52)));

        heroHint = text(
                "CrazyShit, EFukt and Kaotic together in one media hub.",
                13f,
                ZeroChillUi.color(context, R.color.zc_text_secondary)
        );
        heroHint.setGravity(Gravity.START);
        heroHint.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
        heroHint.setVisibility(View.GONE);
        heroHint.setMaxLines(2);
        heroHint.setLineSpacing(0f, 1.05f);
        LinearLayout.LayoutParams heroHintParams = new LinearLayout.LayoutParams(-1, -2);
        heroHintParams.topMargin = dp(5);
        heroCopy.addView(heroHint, heroHintParams);

        heroAction = text("VIEW SHOW", 12f, Color.WHITE);
        heroAction.setTypeface(null, android.graphics.Typeface.BOLD);
        AppearanceFont.body(heroAction);
        heroAction.setGravity(Gravity.CENTER);
        heroAction.setMaxLines(1);
        heroAction.setMinWidth(dp(128));
        heroAction.setVisibility(View.GONE);
        GradientDrawable actionBackground = new GradientDrawable();
        actionBackground.setColor(themeAccent());
        actionBackground.setCornerRadius(dp(24));
        heroAction.setTextColor(AppearanceTheme.onAccent(context));
        heroAction.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.argb(75, 255, 255, 255)),
                actionBackground, null));
        android.graphics.drawable.Drawable play =
                androidx.appcompat.content.res.AppCompatResources.getDrawable(
                        context, R.drawable.ic_player_play).mutate();
        play.setTint(AppearanceTheme.onAccent(context));
        play.setBounds(0, 0, dp(19), dp(19));
        heroAction.setCompoundDrawablesRelative(play, null, null, null);
        heroAction.setCompoundDrawablePadding(dp(7));
        heroAction.setPadding(dp(18), 0, dp(18), 0);
        heroAction.setIncludeFontPadding(false);
        heroAction.setContentDescription("Open featured show");
        heroControls = new LinearLayout(context);
        heroControls.setGravity(Gravity.CENTER_VERTICAL);
        heroControls.setPadding(dp(16), dp(6), dp(16), dp(6));
        heroControls.setBackgroundColor(heroBackground);
        heroFrame.addView(heroControls, new FrameLayout.LayoutParams(-1, dp(60), Gravity.BOTTOM));
        heroControls.addView(heroAction, new LinearLayout.LayoutParams(-2, dp(48)));
        LinearLayout.LayoutParams heroDotsParams =
                new LinearLayout.LayoutParams(0, dp(44), 1f);
        heroDots.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        heroControls.addView(heroDots, heroDotsParams);

        heroSwipe = new HorizontalSwipeFrameLayout(context);
        heroSwipe.setListener(new HorizontalSwipeFrameLayout.Listener() {
            @Override public void onSwipeLeft() {
                if (heroItems.size() > 1) {
                    showHero(heroIndex + 1, true);
                    scheduleHeroRotation();
                }
            }

            @Override public void onSwipeRight() {
                if (heroItems.size() > 1) {
                    showHero(heroIndex - 1, true);
                    scheduleHeroRotation();
                }
            }
        });
        heroSwipe.addView(heroCard, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout.LayoutParams heroParams = new LinearLayout.LayoutParams(
                -1, heroArtworkHeight + dp(60));
        content.addView(heroSwipe, heroParams);

        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(12), dp(16), 0);
        content.addView(body, new LinearLayout.LayoutParams(-1, -2));

        loadingLabel = text(
                "Loading Shows…",
                12f,
                ZeroChillUi.color(context, R.color.zc_text_muted)
        );
        loadingLabel.setGravity(Gravity.CENTER);
        loadingLabel.setMinHeight(dp(56));
        loadingLabel.setTextSize(14f);
        loadingLabel.setPadding(dp(16), dp(12), dp(16), dp(12));
        loadingLabel.setBackground(ZeroChillUi.rounded(context, ZeroChillUi.color(context,
                R.color.zc_surface_glass_strong), ZeroChillUi.color(context, R.color.zc_edge),
                R.dimen.zc_radius_medium));
        ZeroChillMotion.installPressFeedback(loadingLabel);
        loadingLabel.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout.LayoutParams loadingParams = new LinearLayout.LayoutParams(-1, -2);
        loadingParams.setMargins(0, 0, 0, dp(10));
        body.addView(loadingLabel, loadingParams);

        continueShelf = addContinueShelf();
        thisWeekShelf = addShelf(ShowsShelfHeading.WEEK);
        thisWeekShelf.rail.setId(R.id.shows_weekly_rail);
        crazyShelf = addShelf(ShowsShelfHeading.CRAZY_SHOWS);
        efuktShelf = addShelf(ShowsShelfHeading.EFUKT);
        categoryShelf = addShelf(ShowsShelfHeading.CRAZY_CATEGORIES);
        kaoticCategoryShelf = addShelf(ShowsShelfHeading.KAOTIC);
        baddieHubCategoryShelf = addShelf(ShowsShelfHeading.BADDIEHUB);
        xMegaDriveCategoryShelf = addShelf(ShowsShelfHeading.XMEGA);

        directoryStatus = text("", 14f, themeAccent());
        directoryStatus.setGravity(Gravity.CENTER);
        directoryStatus.setPadding(dp(14), dp(14), dp(14), dp(14));
        directoryStatus.setMinHeight(dp(52));
        directoryStatus.setVisibility(GONE);
        directoryStatus.setBackground(ZeroChillUi.rounded(context,
                ZeroChillUi.color(context, R.color.zc_surface_glass_strong),
                Color.TRANSPARENT, R.dimen.zc_radius_medium));
        directoryStatus.setOnClickListener(v -> {
            if (!v.isEnabled()) return;
            java.util.List<Runnable> actions = new ArrayList<>(failedDirectories.values());
            failedDirectories.clear();
            updateDirectoryStatus();
            for (Runnable retry : actions) retry.run();
        });
        ZeroChillMotion.installPressFeedback(directoryStatus);
        body.addView(directoryStatus, new LinearLayout.LayoutParams(-1, -2));

        categoryRails = Arrays.asList(categoryShelf, kaoticCategoryShelf,
                baddieHubCategoryShelf, xMegaDriveCategoryShelf);
        for (Shelf shelf : categoryRails) {
            shelf.rail.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override public void onScrolled(@NonNull RecyclerView rail, int dx, int dy) {
                    if (dx != 0) {
                        touchedShelf = shelf;
                        shelf.direction = (dx > 0) != (rail.getLayoutDirection() == LAYOUT_DIRECTION_RTL) ? 1 : -1;
                    }
                    requestCategoryArtwork();
                }
            });
        }
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            boolean visible = y < heroSwipe.getBottom();
            if (heroOnScreen != visible) {
                heroOnScreen = visible;
                if (visible) prewarmNextHero(); else clearHeroPreload();
                scheduleHeroRotation();
            }
            if (navigationScroll != null) navigationScroll.onScrollChange(v, x, y, oldX, oldY);
            requestCategoryArtwork();
        });
        body.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> requestCategoryArtwork());

        heroCard.setOnClickListener(v -> openHero());
        ShitTokShareSheet.attach(heroCard, () -> heroItem);
        heroAction.setOnClickListener(v -> openHero());
        ZeroChillMotion.installPressFeedback(heroAction);
        refreshContinueWatching();
        InterfaceStyle savedStyle = AppearanceTheme.interfaceStyle(context);
        brandedTitles = AppearanceTheme.brandedTitles(context);
        if (savedStyle != interfaceStyle || brandedTitles) {
            interfaceStyle = savedStyle;
            applyInterfaceStyle();
        }
        snapshot = ColdTabSnapshot.installShows(this, scroll, heroImage,
                () -> heroItem != null && itemCount() > 0,
                () -> heroItem != null || itemCount() > 0);
    }

    void setInterfaceStyle(InterfaceStyle style) {
        boolean titles = AppearanceTheme.brandedTitles(getContext());
        if (style == interfaceStyle && titles == brandedTitles) return;
        brandedTitles = titles;
        if (snapshot != null) snapshot.discardForStyleChange();
        int scrollY = scroll.getScrollY();
        View anchor = null;
        for (int i = 0; scrollY >= body.getTop() && i < body.getChildCount(); i++) {
            View candidate = body.getChildAt(i);
            if (candidate.getVisibility() == VISIBLE && body.getTop() + candidate.getBottom() > scrollY) {
                anchor = candidate;
                break;
            }
        }
        interfaceStyle = style;
        applyInterfaceStyle();
        if (anchor != null) {
            View retained = anchor;
            int offset = scrollY - body.getTop() - retained.getTop();
            body.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View view, int l, int t, int r, int b,
                        int oldL, int oldT, int oldR, int oldB) {
                    body.removeOnLayoutChangeListener(this);
                    scroll.scrollTo(0, body.getTop() + retained.getTop() + offset);
                }
            });
        }
    }

    private void applyInterfaceStyle() {
        boolean classic = interfaceStyle == InterfaceStyle.CLASSIC;
        boolean material = interfaceStyle == InterfaceStyle.MATERIAL_3;
        int accent = themeAccent();
        if (material && !brandedTitles) {
            heroBrand.setTextSize(22f);
            heroBrand.setTypeface(android.graphics.Typeface.DEFAULT);
        } else {
            ZeroChillTypography.apply(heroBrand, ZeroChillTypography.Role.DISPLAY);
            heroBrand.setTextSize(28f);
            heroBrand.setTypeface(null, android.graphics.Typeface.BOLD);
        }
        heroBrand.setTextColor(brandedTitles ? ShowsWordmark.titleInk(accent) : AppearanceTheme.primaryText(getContext()));
        heroTitleLogo.setColorFilter(brandedTitles ? ShowsWordmark.titleFilter(accent) : null);
        AppearanceFont.heading(heroBrand);
        heroBrand.setLetterSpacing(material && !brandedTitles ? 0f : -.015f);
        heroBrand.setShadowLayer(material ? 0 : dp(8), 0f, dp(2), Color.argb(150, 0, 0, 0));
        heroCopy.setGravity(Gravity.BOTTOM | (classic || material ? Gravity.START : Gravity.CENTER_HORIZONTAL));
        heroSource.setGravity(classic || material ? Gravity.START : Gravity.CENTER);
        heroSource.setTextColor(classic || material ? accent : Color.WHITE);
        heroSource.setLetterSpacing(material ? .04f : .2f);
        heroControls.setBackgroundColor(material ? MATERIAL_SURFACE : ZeroChillUi.background(getContext()));
        heroControls.setPadding(dp(16), dp(classic ? 8 : 6), dp(16), dp(classic ? 8 : 6));
        heroCard.setRadius(dp(material ? 24 : 0));
        heroCard.setClipToOutline(material);
        heroCard.setStrokeWidth(dp(material ? 1 : 0));
        if (material) heroCard.setStrokeColor(MATERIAL_OUTLINE);
        LinearLayout.LayoutParams heroLayout = (LinearLayout.LayoutParams) heroSwipe.getLayoutParams();
        heroLayout.setMargins(dp(material ? 16 : 0), dp(material ? 8 : 0), dp(material ? 16 : 0), 0);
        heroSwipe.setLayoutParams(heroLayout);
        heroArtworkCard.setCardBackgroundColor(classic ? Color.rgb(13, 16, 19) : Color.TRANSPARENT);
        heroBackdrop.setVisibility(material ? INVISIBLE : VISIBLE);
        ((FeaturedImage) heroImage).updatePresentation();
        ((FeaturedImage) heroPrevious).updatePresentation();
        ((FeaturedImage) heroImage).updatePattern(heroImage.getWidth(), heroImage.getHeight());
        ((FeaturedImage) heroPrevious).updatePattern(heroPrevious.getWidth(), heroPrevious.getHeight());
        heroShade.setBackground(material ? new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0xaf000000, 0x00000000, 0xd9000000})
                : classic ? new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0x64000000, 0x00000000, 0x00000000, 0xa1000000, Color.BLACK})
                : defaultHeroScrim);
        styleHeroHeaderAction(heroSearch);
        styleHeroHeaderAction(heroMore);
        styleHeroTitle();
        heroAction.getLayoutParams().height = dp(classic || material ? 44 : 48);
        heroAction.setText(material ? "View show" : "VIEW SHOW");
        heroAction.setTypeface(material ? android.graphics.Typeface.create("sans-serif-medium", 0)
                : android.graphics.Typeface.DEFAULT_BOLD);
        AppearanceFont.body(heroAction);
        int actionInk = classic ? Color.WHITE : AppearanceTheme.onAccent(getContext());
        heroAction.setTextColor(actionInk);
        heroAction.getCompoundDrawablesRelative()[0].setTint(actionInk);
        GradientDrawable action = new GradientDrawable();
        action.setColor(classic ? androidx.core.graphics.ColorUtils.compositeColors(
                androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 33),
                Color.argb(219, 28, 40, 51)) : accent);
        action.setCornerRadius(dp(classic ? 17 : 24));
        if (classic) action.setStroke(dp(1), 0x1fffffff);
        heroAction.setBackground(new RippleDrawable(ColorStateList.valueOf(0x4bffffff), action, null));
        heroAction.setPadding(dp(18), 0, dp(18), 0);
        for (Shelf shelf : Arrays.asList(thisWeekShelf, crazyShelf, efuktShelf, categoryShelf,
                kaoticCategoryShelf, baddieHubCategoryShelf, xMegaDriveCategoryShelf)) {
            styleShelfHeading(shelf.container, shelf.adapter.name);
            LinearLayoutManager layout = (LinearLayoutManager) shelf.rail.getLayoutManager();
            int first = layout.findFirstVisibleItemPosition();
            View firstView = first == RecyclerView.NO_POSITION ? null : layout.findViewByPosition(first);
            int startOffset = firstView == null ? 0 : shelf.rail.getLayoutDirection() == LAYOUT_DIRECTION_RTL
                    ? shelf.rail.getWidth() - shelf.rail.getPaddingRight() - layout.getDecoratedRight(firstView)
                    : layout.getDecoratedLeft(firstView) - shelf.rail.getPaddingLeft();
            shelf.rail.getLayoutParams().height = 2 * (shelf.adapter.cardHeight() + dp(6));
            for (int i = 0; i < shelf.rail.getChildCount(); i++) {
                RailHolder holder = (RailHolder) shelf.rail.getChildViewHolder(shelf.rail.getChildAt(i));
                shelf.adapter.styleHolder(holder);
            }
            if (firstView != null) layout.scrollToPositionWithOffset(first, startOffset);
            shelf.rail.requestLayout();
        }
        styleShelfHeading(continueShelf.container, ShowsShelfHeading.CONTINUE);
        for (int i = 0; i < continueShelf.rail.getChildCount(); i++) {
            ContinueHolder holder = (ContinueHolder) continueShelf.rail.getChildViewHolder(continueShelf.rail.getChildAt(i));
            continueShelf.adapter.styleHolder(holder);
        }
        requestLayout();
    }

    private void styleHeroTitle() {
        String title = heroItem == null ? getContext().getString(R.string.shows_featured) : heroItem.title;
        ((ShowsWordmark.Label) heroTitle).themeTitle(brandedTitles);
        heroTitle.setShadowLayer(dp(8), 0f, dp(2), brandedTitles
                ? androidx.core.graphics.ColorUtils.setAlphaComponent(themeAccent(), 130) : 0xa0000000);
        if ((interfaceStyle == InterfaceStyle.ZEROCHILL || brandedTitles) && heroItem != null) {
            ShowsTitleArt.header(heroTitle, title, ShowsTitleArt.custom(heroItem),
                    24f, heroItem.url, true);
            if (brandedTitles) heroTitle.setTextColor(ShowsWordmark.titleInk(themeAccent()));
            AppearanceFont.heading(heroTitle);
            return;
        }
        boolean material = interfaceStyle == InterfaceStyle.MATERIAL_3;
        ((ShowsWordmark.Label) heroTitle).design(0);
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeWithDefaults(heroTitle,
                androidx.core.widget.TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE);
        heroTitle.setText(title);
        heroTitle.setTextColor(Color.WHITE);
        heroTitle.setTextSize(material ? 22f : 24f);
        heroTitle.setTypeface(material ? android.graphics.Typeface.create("sans-serif-medium", 0)
                : android.graphics.Typeface.DEFAULT_BOLD);
        AppearanceFont.heading(heroTitle);
        heroTitle.setGravity(Gravity.START);
        heroTitle.setIncludeFontPadding(true);
        heroTitle.setMaxLines(2);
        heroTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heroTitle.getLayoutParams().height = LayoutParams.WRAP_CONTENT;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec), h = MeasureSpec.getSize(heightSpec);
        if (w > 0 && h > 0) {
            boolean classic = interfaceStyle == InterfaceStyle.CLASSIC;
            boolean material = interfaceStyle == InterfaceStyle.MATERIAL_3;
            int artWidth = material ? Math.max(1, w - dp(32)) : w;
            int height = classic ? Math.min(Math.round(w * 9f / 16f), Math.round(h * .73f))
                    : Math.max(dp(180), Math.min(Math.round(artWidth * 9f / 16f),
                            Math.min(dp(320), Math.round(h * .57f))));
            // MATCH_PARENT children use the rail's padded width. Let the next card peek
            // through the padding only while there is more than one resume item.
            RecyclerView resume = continueShelf.rail;
            boolean several = continueShelf.adapter.getItemCount() > 1;
            int railWidth = w - body.getPaddingLeft() - body.getPaddingRight();
            int peek = several ? Math.max(Math.round(railWidth * .18f), railWidth - dp(374)) : 0;
            int endPadding = classic ? 0 : peek;
            if (resume.getPaddingEnd() != endPadding) resume.setPaddingRelative(0, 0, endPadding, 0);
            int resumeWidth = railWidth - peek - (several ? dp(10) : 0);
            int minHeight = dp(getResources().getConfiguration().fontScale > 1.25f ? 172 : 138);
            resume.getLayoutParams().height = classic ? dp(97) + classicCaptionHeight()
                    : Math.max(minHeight, Math.min(dp(284), Math.round(resumeWidth * .5625f)));
            heroArtworkCard.getLayoutParams().height = height;
            heroShade.getLayoutParams().height = height;
            heroSwipe.getLayoutParams().height = heroItem == null ? dp(78) : height + dp(60);
            heroCopy.setVisibility(heroItem == null ? GONE : VISIBLE);
            heroControls.setVisibility(heroCopy.getVisibility());
            // Keep the wordmark below the app bar and above the controls in split screen too.
            if (heroItem != null) {
                int available = height - dp(78) - heroSource.getLineHeight();
                int titleHeight = Math.min(dp(124), Math.max(dp(52), available));
                heroTitle.getLayoutParams().height = (classic || material) && !brandedTitles ? LayoutParams.WRAP_CONTENT : titleHeight;
                heroTitleLogo.getLayoutParams().height = classic || material ? dp(52) : titleHeight;
            }
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    void clear() {
        stopCategoryArtwork();
        failedDirectories.clear();
        updateDirectoryStatus();
        lateRailOffsets.clear();
        thisWeekItems = Collections.emptyList();
        crazyItems = Collections.emptyList();
        efuktItems = Collections.emptyList();
        categoryItems = Collections.emptyList();
        kaoticCategoryItems = Collections.emptyList();
        baddieHubCategoryItems = Collections.emptyList();
        xMegaDriveCategoryItems = Collections.emptyList();
        heroHandler.removeCallbacksAndMessages(null);
        heroCard.animate().cancel();
        heroImage.animate().cancel();
        heroTitle.animate().cancel();
        heroArtworkRequest++;
        cancelHeroReveal();
        clearPrevious();
        clearHeroPreload();
        heroCard.setAlpha(1f);
        heroImage.setAlpha(1f);
        heroImage.setVisibility(View.VISIBLE);
        heroTitle.setAlpha(1f);
        heroItems = Collections.emptyList();
        heroItem = null;
        heroIndex = -1;
        heroCard.setContentDescription(null);
        heroDots.setVisibility(View.GONE);
        thisWeekShelf.adapter.replace(Collections.emptyList());
        crazyShelf.adapter.replace(Collections.emptyList());
        efuktShelf.adapter.replace(Collections.emptyList());
        categoryShelf.adapter.replace(Collections.emptyList());
        kaoticCategoryShelf.adapter.replace(Collections.emptyList());
        baddieHubCategoryShelf.adapter.replace(Collections.emptyList());
        xMegaDriveCategoryShelf.adapter.replace(Collections.emptyList());
        thisWeekShelf.container.setVisibility(View.GONE);
        crazyShelf.container.setVisibility(View.GONE);
        efuktShelf.container.setVisibility(View.GONE);
        categoryShelf.container.setVisibility(View.GONE);
        kaoticCategoryShelf.container.setVisibility(View.GONE);
        baddieHubCategoryShelf.container.setVisibility(View.GONE);
        xMegaDriveCategoryShelf.container.setVisibility(View.GONE);
        loadingLabel.setEnabled(false);
        loadingLabel.setTextColor(AppearanceTheme.secondaryText(getContext()));
        loadingLabel.setText("Loading Shows…");
        loadingLabel.setVisibility(View.VISIBLE);
        heroSource.setText("FEATURED");
        ShowsTitleArt.header(heroTitle, "Featured Shows", false, 24f);
        SeriesArtwork.bindLogo(heroTitleLogo, heroTitle, "", "");
        heroHint.setText("CrazyShit, EFukt and Kaotic together in one media hub.");
        heroAction.setVisibility(View.GONE);
        EmbeddedBrowseArtwork.cancel(heroBackdrop);
        Glide.with(heroBackdrop).clear(heroBackdrop);
        Glide.with(heroImage).clear(heroImage);
        heroImage.setTag(R.id.shows_watch_source_page, null);
        heroBackdrop.setImageDrawable(new ColorDrawable(Color.rgb(13, 16, 19)));
        heroImage.setImageDrawable(new ColorDrawable(Color.rgb(13, 16, 19)));
        if (categoryLoader != null) categoryLoader.invalidate();
    }

    /** Reuse loaded shelf metadata when opening the watch page. */
    List<NativeContentItem> watchItems() {
        return new ArrayList<>(thisWeekItems);
    }

    void setThisWeek(List<NativeContentItem> items) {
        thisWeekItems = safe(items);
        thisWeekShelf.adapter.replace(thisWeekItems);
        thisWeekShelf.container.setVisibility(
                thisWeekItems.isEmpty() ? View.GONE : View.VISIBLE
        );
        updateDirectoryStatus();
        if (!thisWeekItems.isEmpty()) {
            loadingLabel.setVisibility(View.GONE);
            restoreRailState(lateRailOffsets, "this_week", thisWeekShelf.rail);
        }
    }

    void setCrazyShit(List<NativeContentItem> items) {
        crazyItems = safe(items);
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SHOWS, ZeroChillDiagnostics.Event.SHELF_RESULTS, SmartCacheDiagnostics.Provider.CRAZYSHIT, crazyItems.size());
        crazyShelf.adapter.replace(crazyItems);
        crazyShelf.container.setVisibility(crazyItems.isEmpty() ? View.GONE : View.VISIBLE);
        rebuildHeroCandidates();
    }

    void setEfukt(List<NativeContentItem> items) {
        efuktItems = safe(items);
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SHOWS, ZeroChillDiagnostics.Event.SHELF_RESULTS, SmartCacheDiagnostics.Provider.EFUKT, efuktItems.size());
        efuktShelf.adapter.replace(efuktItems);
        efuktShelf.container.setVisibility(efuktItems.isEmpty() ? View.GONE : View.VISIBLE);
        rebuildHeroCandidates();
    }

    void setCategories(List<NativeContentItem> items) {
        categoryItems = safe(items);
        categoryShelf.adapter.replace(categoryItems);
        categoryShelf.container.setVisibility(categoryItems.isEmpty() ? View.GONE : View.VISIBLE);
        rebuildHeroCandidates();
    }

    void setKaoticCategories(List<NativeContentItem> items) {
        kaoticCategoryItems = safe(items);
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SHOWS, ZeroChillDiagnostics.Event.SHELF_RESULTS, SmartCacheDiagnostics.Provider.KAOTIC, kaoticCategoryItems.size());
        kaoticCategoryShelf.adapter.replace(kaoticCategoryItems);
        kaoticCategoryShelf.container.setVisibility(
                kaoticCategoryItems.isEmpty() ? View.GONE : View.VISIBLE
        );
        rebuildHeroCandidates();
    }

    void setBaddieHubCategories(List<NativeContentItem> items) {
        baddieHubCategoryItems = safe(items);
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SHOWS, ZeroChillDiagnostics.Event.SHELF_RESULTS, SmartCacheDiagnostics.Provider.BADDIEHUB, baddieHubCategoryItems.size());
        baddieHubCategoryShelf.adapter.replace(baddieHubCategoryItems);
        baddieHubCategoryShelf.container.setVisibility(
                baddieHubCategoryItems.isEmpty() ? View.GONE : View.VISIBLE
        );
        rebuildHeroCandidates();
    }

    void setXMegaDriveCategories(List<NativeContentItem> items) {
        directoryResult("XMegaDrive", null);
        xMegaDriveCategoryItems = new ArrayList<>();
        if (items != null) {
            for (NativeContentItem item : items) {
                if (item != null && !item.url.trim().isEmpty()) {
                    xMegaDriveCategoryItems.add(item);
                }
            }
        }
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SHOWS, ZeroChillDiagnostics.Event.SHELF_RESULTS, SmartCacheDiagnostics.Provider.XMEGADRIVE, xMegaDriveCategoryItems.size());
        xMegaDriveCategoryShelf.adapter.replace(xMegaDriveCategoryItems);
        xMegaDriveCategoryShelf.container.setVisibility(
                xMegaDriveCategoryItems.isEmpty() ? View.GONE : View.VISIBLE
        );
        updateDirectoryStatus();
        if (!xMegaDriveCategoryItems.isEmpty()) {
            loadingLabel.setVisibility(View.GONE);
            restoreRailState(lateRailOffsets, "xmegadrive_categories", xMegaDriveCategoryShelf.rail);
        }
        rebuildHeroCandidates();
    }

    void directoryResult(String name, Runnable retry) {
        if (retry != null) failedDirectories.put(name, retry);
        else failedDirectories.remove(name);
        updateDirectoryStatus();
    }

    private void updateDirectoryStatus() {
        boolean visible = itemCount() > 0 && !failedDirectories.isEmpty();
        directoryStatus.setVisibility(visible ? VISIBLE : GONE);
        directoryStatus.setEnabled(visible);
        if (visible) directoryStatus.setText("Couldn’t load "
                + android.text.TextUtils.join(", ", failedDirectories.keySet()) + ". Tap to retry");
    }

    void setRetry(Runnable retry) {
        loadingLabel.setOnClickListener(v -> {
            if (itemCount() != 0 || !loadingLabel.isEnabled()) return;
            loadingLabel.setEnabled(false);
            loadingLabel.setTextColor(AppearanceTheme.secondaryText(getContext()));
            loadingLabel.setText("Loading Shows…");
            retry.run();
        });
        loadingLabel.setEnabled(false);
    }

    void finishLoading() {
        loadingLabel.setVisibility(itemCount() == 0 ? View.VISIBLE : View.GONE);
        if (itemCount() == 0) {
            loadingLabel.setText("Couldn’t load Shows. Check your connection.\nTap to retry");
            loadingLabel.setEnabled(true);
            loadingLabel.setTextColor(themeAccent());
        }
        applyPendingRestoreState();
    }

    void saveState(Bundle out) {
        if (out == null) return;
        out.putAll(lateRailOffsets);
        out.putInt("scroll_y", scroll.getScrollY());
        out.putInt("hero_index", heroIndex);
        out.putInt("hero_seed", heroShuffleSeed);
        out.putString("hero_page", heroItem == null ? "" : heroItem.url);
        saveRailState(out, "continue", continueShelf.rail);
        saveRailState(out, "this_week", thisWeekShelf.rail);
        saveRailState(out, "crazy", crazyShelf.rail);
        saveRailState(out, "efukt", efuktShelf.rail);
        saveRailState(out, "categories", categoryShelf.rail);
        saveRailState(out, "kaotic_categories", kaoticCategoryShelf.rail);
        saveRailState(out, "baddiehub_categories", baddieHubCategoryShelf.rail);
        saveRailState(out, "xmegadrive_categories", xMegaDriveCategoryShelf.rail);
    }

    void restoreState(Bundle state) {
        if (state != null) heroShuffleSeed = state.getInt("hero_seed", heroShuffleSeed);
        pendingRestoreState = state == null ? null : new Bundle(state);
    }

    int itemCount() {
        return thisWeekItems.size() + crazyItems.size() + efuktItems.size()
                + categoryItems.size() + kaoticCategoryItems.size()
                + baddieHubCategoryItems.size()
                + xMegaDriveCategoryItems.size();
    }

    void setNavigationScrollListener(View.OnScrollChangeListener listener) {
        navigationScroll = listener;
    }

    void refreshContinueWatching() {
        // A newly visible Continue shelf pushes every lower card down. Hold the
        // existing visible shelf at the same screen position on the first draw.
        final boolean preserveAnchor = scroll.isLaidOut() && thisWeekShelf.container.isLaidOut() &&
                thisWeekShelf.container.getVisibility() == View.VISIBLE;
        int[] before = new int[2];
        int[] viewport = new int[2];
        if (preserveAnchor) {
            thisWeekShelf.container.getLocationOnScreen(before);
            scroll.getLocationOnScreen(viewport);
        }
        final boolean anchorVisible = preserveAnchor && before[1] < viewport[1] + scroll.getHeight();
        List<PlaybackHistoryStore.Item> items =
                PlaybackHistoryStore.continueWatchingShows(getContext());
        thisWeekShelf.adapter.refreshHistory();
        continueShelf.adapter.replace(items);
        continueShelf.container.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        if (anchorVisible) {
            final int top = before[1];
            scroll.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                    if (!scroll.isAttachedToWindow()) return true;
                    int[] after = new int[2];
                    thisWeekShelf.container.getLocationOnScreen(after);
                    int delta = after[1] - top;
                    if (delta == 0) return true;
                    scroll.scrollBy(0, delta);
                    return false;
                }
            });
        }
    }

    void setCategoryLoader(ShowsCategoryLoader loader) {
        categoryLoader = loader;
        if (loader != null) loader.onFailure(() -> directoryResult("XMegaDrive", loader::invalidate));
    }

    void closeCategoryLoader() {
        if (categoryLoader != null) categoryLoader.close();
    }

    void setActive(boolean active) {
        if (this.active == active) return;
        this.active = active;
        if (categoryLoader != null) android.util.Log.i("XMegaDrive",
                "showsCategories active=" + active + " attached=" + isAttachedToWindow());
        if (categoryLoader != null) categoryLoader.setActive(active && isAttachedToWindow());
        if (!active) {
            stopCategoryArtwork();
            clearHeroPreload();
            heroHandler.removeCallbacksAndMessages(null);
            heroCard.animate().cancel();
            heroCard.setAlpha(1f);
            return;
        }
        requestCategoryArtwork();
        prewarmNextHero();
        scheduleHeroRotation();
    }

    private List<List<NativeContentItem>> heroProviderPools() {
        ArrayList<NativeContentItem> crazy = new ArrayList<>(crazyItems);
        crazy.addAll(categoryItems);
        // V2's round-robin provider order. All collections are already loaded by Shows.
        return Arrays.asList(crazy, kaoticCategoryItems, efuktItems, xMegaDriveCategoryItems,
                baddieHubCategoryItems);
    }

    private void rebuildHeroCandidates() {
        List<NativeContentItem> next = ShowsHeroPicks.mixed(
                heroProviderPools(), rejectedHeroImages, heroShuffleSeed, HERO_MAX_ITEMS);

        if (next.isEmpty()) {
            if (waitingForBundledHero) return;
            waitingForBundledHero = EmbeddedBrowseArtwork.deferUntilLoaded(getContext(), () -> {
                waitingForBundledHero = false;
                rebuildHeroCandidates();
            });
            if (waitingForBundledHero) return;
            // When every CDN rejects its images, keep a real locally bundled
            // collection cover instead of repeatedly rotating through blank slides.
            ArrayList<NativeContentItem> bundled = new ArrayList<>();
            for (List<NativeContentItem> provider : heroProviderPools()) {
                for (NativeContentItem item : provider) {
                    if (item == null || item.title.trim().isEmpty()
                            || (item.isSeries() && SeriesArtwork.applies(item.url))
                            || !EmbeddedBrowseArtwork.has(item.url)) continue;
                    bundled.add(item);
                    break;
                }
                if (bundled.size() >= HERO_MAX_ITEMS) break;
            }
            next = bundled;
        }

        String currentUrl = heroItem == null ? "" : heroItem.url;
        heroItems = next;
        heroIndex = indexOfUrl(heroItems, currentUrl);
        if (heroItems.isEmpty()) {
            heroArtworkRequest++;
            cancelHeroReveal();
            clearPrevious();
            clearHeroPreload();
            heroImage.setVisibility(View.VISIBLE);
            heroItem = null;
            heroIndex = -1;
            heroCard.setContentDescription(null);
            heroDots.setVisibility(View.GONE);
            heroSource.setText("FEATURED");
            ShowsTitleArt.header(heroTitle, "Featured Shows", false, 24f);
            SeriesArtwork.bindLogo(heroTitleLogo, heroTitle, "", "");
            heroAction.setVisibility(View.GONE);
            heroImage.setTag(R.id.shows_watch_source_page, null);
            Glide.with(heroImage).clear(heroImage);
            EmbeddedBrowseArtwork.cancel(heroBackdrop);
            Glide.with(heroBackdrop).clear(heroBackdrop);
            heroImage.setImageDrawable(artworkPlaceholder());
            heroBackdrop.setImageDrawable(artworkPlaceholder());
        } else if (heroIndex < 0 || heroItem == null
                || !heroItems.get(heroIndex).title.equals(heroItem.title)
                || !heroItems.get(heroIndex).imageUrl.equals(heroItem.imageUrl)
                || !seriesLogo(heroItems.get(heroIndex)).equals(seriesLogo(heroItem))) {
            showHero(Math.max(0, heroIndex), false);
        } else {
            updateHeroDots();
            prewarmNextHero();
        }
        updateDirectoryStatus();
        if (itemCount() > 0) loadingLabel.setVisibility(View.GONE);
        scheduleHeroRotation();
    }

    private static String seriesLogo(NativeContentItem item) {
        return item.seriesArtwork == null ? "" : item.seriesArtwork.logo;
    }

    private int indexOfUrl(List<NativeContentItem> items, String url) {
        if (url == null || url.isEmpty() || items == null) return -1;
        for (int index = 0; index < items.size(); index++) {
            NativeContentItem item = items.get(index);
            if (item != null && url.equals(item.url)) return index;
        }
        return -1;
    }

    private void showHero(int requestedIndex, boolean animate) {
        if (heroItems.isEmpty()) return;
        int index = Math.floorMod(requestedIndex, heroItems.size());
        NativeContentItem next = heroItems.get(index);
        if (next == heroItem && heroIndex == index && animate) return;
        boolean reveal = animate && ZeroChillMotion.animationsEnabled(getContext())
                && heroItem != null;
        heroTitle.animate().cancel();
        heroIndex = index;
        heroItem = next;
        heroSource.setText("FEATURED");
        styleHeroTitle();
        SeriesArtwork.bindLogo(heroTitleLogo, heroTitle,
                next.seriesArtwork == null ? "" : next.seriesArtwork.logo, next.url);
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SHOWS, ZeroChillDiagnostics.Event.ARTWORK_READY,
                SmartCacheDiagnostics.Provider.UNKNOWN, ShowsTitleArt.custom(next) ? 1 : 0);
        if (heroCopy.getVisibility() == GONE) requestLayout();
        heroCard.setContentDescription(next.title);
        heroAction.setContentDescription("Open " + next.title);
        heroAction.setVisibility(View.VISIBLE);
        loadHeroArtwork(next, reveal);
        updateHeroDots();
        loadingLabel.setVisibility(View.GONE);
        prewarmNextHero();
        if (reveal && active && isAttachedToWindow()) {
            heroTitle.setAlpha(.82f);
            heroTitle.animate().alpha(1f).setDuration(220L).start();
        } else {
            heroTitle.setAlpha(1f);
        }
    }

    /** The two layers keep their own Glide requests until the reveal completes. */
    private final class FeaturedImage extends androidx.appcompat.widget.AppCompatImageView {
        private boolean titleLed;
        private final android.graphics.Paint screen = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path pattern = new android.graphics.Path();

        FeaturedImage(Context context) {
            super(context);
            setScaleType(ScaleType.CENTER_CROP);
        }

        @Override public void setImageDrawable(Drawable drawable) {
            super.setImageDrawable(drawable);
            if (heroImage != null) updatePresentation();
        }

        private void updatePresentation() {
            boolean branded = interfaceStyle == InterfaceStyle.ZEROCHILL;
            boolean official = heroItem != null && SeriesArtwork.applies(heroItem.url);
            setScaleType(branded || (!official && interfaceStyle == InterfaceStyle.MATERIAL_3)
                    ? ScaleType.CENTER_CROP : ScaleType.FIT_CENTER);
            if (!branded) {
                titleLed = false;
                if (this == heroImage) {
                    heroBackdrop.setImageDrawable(null);
                    heroBackdrop.setBackgroundColor(Color.rgb(13, 16, 19));
                }
                invalidate();
                return;
            }
            if (this != heroImage) return;
            Drawable drawable = getDrawable();
            // A catalogue poster can have type anywhere. Use its color and light behind the
            // separate wordmark. Ordinary directory photographs can fill the frame directly.
            titleLed = official || drawable == null || drawable.getIntrinsicWidth() <= 1;
            Drawable.ConstantState state = official && drawable != null
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && isHardwareAccelerated()
                    ? drawable.getConstantState() : null;
            heroBackdrop.setImageDrawable(state == null ? null : state.newDrawable(getResources()));
            if (titleLed) {
                int hue = heroItem == null ? 210 : Math.floorMod(heroItem.title.hashCode(), 360);
                if (official && drawable instanceof android.graphics.drawable.BitmapDrawable) {
                    ShowsTitleArt.Sample color = ShowsTitleArt.sample(
                            ((android.graphics.drawable.BitmapDrawable) drawable).getBitmap());
                    if (color != null && color.ink != 0) {
                        float[] hsv = new float[3];
                        Color.colorToHSV(color.ink, hsv);
                        hue = (int) hsv[0];
                    }
                }
                int light = Color.HSVToColor(new float[]{hue, .77f, .83f});
                int shadow = Color.HSVToColor(new float[]{(hue + 44) % 360, .84f, .39f});
                heroBackdrop.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                        new int[]{shadow, light, shadow}));
            }
        }

        @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
            super.onSizeChanged(w, h, oldWidth, oldHeight);
            updatePattern(w, h);
        }

        private void updatePattern(int w, int h) {
            if (interfaceStyle != InterfaceStyle.ZEROCHILL) return;
            // Taper the screen print toward the centre so the title stays clear.
            pattern.rewind();
            float pitch = Math.max(dp(6), w / 80f);
            for (int i = 0; i < 12; i++) {
                float x = i * pitch, radius = pitch * .31f * (1 - i / 12f);
                for (float y = 0; y < h; y += pitch) {
                    float offset = y * .19f;
                    pattern.addCircle(x - offset, y, radius, android.graphics.Path.Direction.CW);
                    pattern.addCircle(w - x + h * .19f - offset, y, radius, android.graphics.Path.Direction.CW);
                }
            }
            screen.setColor(0x32ffffff);
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            if (titleLed) canvas.drawPath(pattern, screen);
            else super.onDraw(canvas);
        }
    }

    private void loadHeroArtwork(NativeContentItem item, boolean reveal) {
        int request = ++heroArtworkRequest;
        cancelHeroReveal();
        // The title-led backdrop is shared. Never leave a different show in front of it.
        boolean hasPrevious = reveal && !SeriesArtwork.applies(item.url)
                && !((FeaturedImage) heroImage).titleLed && heroImage.getVisibility() == VISIBLE
                && heroImage.getDrawable() instanceof android.graphics.drawable.BitmapDrawable;
        if (hasPrevious) {
            ImageView outgoing = heroImage;
            heroImage = heroPrevious;
            heroPrevious = outgoing;
            heroImage.bringToFront();
            if (snapshot != null) snapshot.setHero(heroImage);
        } else clearPrevious();
        heroImage.setTag(R.id.shows_watch_source_page, item.url);
        heroImage.setVisibility(hasPrevious ? INVISIBLE : VISIBLE);
        boolean remote = ShowsHeroPicks.hasRemoteArtwork(item)
                && !rejectedHeroImages.contains(ShowsHeroPicks.imageKey(item));
        RequestBuilder<Drawable> builder = featuredRequest(item, remote);
        if (builder == null) {
            Glide.with(heroImage).clear(heroImage);
            heroImage.setImageDrawable(artworkPlaceholder());
            finishHeroReveal(request, false);
            return;
        }
        // A quick A → B → A can reuse a completed request with a stale generation listener.
        Glide.with(heroImage).clear(heroImage);
        builder.placeholder(artworkPlaceholder()).error(artworkPlaceholder())
                .listener(heroArtworkListener(request, item, remote, hasPrevious)).into(heroImage);
    }

    private RequestBuilder<Drawable> featuredRequest(NativeContentItem item, boolean remote) {
        Object model;
        if (remote) {
            String imageUrl = item.imageUrl.trim();
            LazyHeaders.Builder headers = new LazyHeaders.Builder()
                    .addHeader("User-Agent", artworkAgent(imageUrl, item.url));
            if (item.url.startsWith("http")) headers.addHeader("Referer", item.url);
            addXMegaDriveArtworkHeaders(headers, imageUrl, item.url);
            model = new GlideUrl(imageUrl, headers.build());
        } else model = SeriesArtwork.applies(item.url) ? null : EmbeddedBrowseArtwork.get(item.url);
        if (model == null) return null;
        return Glide.with(this).load(model)
                .diskCacheStrategy(remote ? DiskCacheStrategy.ALL : DiskCacheStrategy.NONE)
                .disallowHardwareConfig().override(1080, 1080).dontTransform();
    }

    private RequestListener<android.graphics.drawable.Drawable> heroArtworkListener(
            int request, NativeContentItem item, boolean remote, boolean hasPrevious
    ) {
        return new RequestListener<android.graphics.drawable.Drawable>() {
            @Override public boolean onLoadFailed(
                    GlideException error, Object source,
                    Target<android.graphics.drawable.Drawable> target,
                    boolean firstResource
            ) {
                heroImage.post(() -> {
                    if (remote) rejectHeroArtwork(request, item);
                    else finishHeroReveal(request, false);
                });
                return false;
            }

            @Override public boolean onResourceReady(
                    android.graphics.drawable.Drawable resource, Object source,
                    Target<android.graphics.drawable.Drawable> target,
                    DataSource dataSource, boolean firstResource
            ) {
                if (remote && !ShowsHeroPicks.usableArtworkSize(
                        resource.getIntrinsicWidth(), resource.getIntrinsicHeight())) {
                    heroImage.post(() -> rejectHeroArtwork(request, item));
                    // Do not briefly display a rejected low-resolution poster.
                    return true;
                }
                heroImage.post(() -> finishHeroReveal(request, hasPrevious));
                return false;
            }
        };
    }

    private void rejectHeroArtwork(int request, NativeContentItem item) {
        if (request != heroArtworkRequest || heroItem == null
                || !heroItem.url.equals(item.url)) return;
        String image = ShowsHeroPicks.imageKey(item);
        if (!image.isEmpty() && rejectedHeroImages.add(image)) {
            rebuildHeroCandidates();
        } else {
            finishHeroReveal(request, false);
        }
    }

    private void clearPrevious() {
        heroPrevious.setVisibility(GONE);
        heroPrevious.setTag(R.id.shows_watch_source_page, null);
        Glide.with(getContext().getApplicationContext()).clear(heroPrevious);
        heroPrevious.setImageDrawable(null);
    }

    private void finishHeroReveal(int request, boolean reveal) {
        if (request != heroArtworkRequest) return;
        heroImage.setVisibility(View.VISIBLE);
        if (!reveal || !active || !isAttachedToWindow() || heroImage.getWidth() <= 0 || heroImage.getHeight() <= 0) {
            clearPrevious();
            return;
        }
        int centerX = heroImage.getWidth() / 2;
        int centerY = heroImage.getHeight() / 2;
        float radius = (float) Math.hypot(centerX, centerY);
        Animator ripple = ViewAnimationUtils.createCircularReveal(
                heroImage, centerX, centerY, 0f, radius);
        heroRevealAnimator = ripple;
        ripple.setDuration(420L);
        ripple.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (heroRevealAnimator == animation) heroRevealAnimator = null;
                if (request == heroArtworkRequest) {
                    clearPrevious();
                }
            }
        });
        ripple.start();
    }

    private void cancelHeroReveal() {
        if (heroRevealAnimator != null) {
            Animator running = heroRevealAnimator;
            heroRevealAnimator = null;
            running.cancel();
        }
    }

    private void updateHeroDots() {
        if (heroItems.size() <= 1 || heroIndex < 0) {
            heroDots.setVisibility(View.GONE);
            return;
        }
        if (heroDots.getChildCount() != heroItems.size()) {
            heroDots.removeAllViews();
            for (int index = 0; index < heroItems.size(); index++) {
                final int destination = index;
                FrameLayout target = new FrameLayout(getContext());
                heroDots.addView(target, new LinearLayout.LayoutParams(dp(24), dp(44)));
                target.setFocusable(true);
                target.setOnClickListener(v -> {
                    if (destination != heroIndex) showHero(destination, true);
                    scheduleHeroRotation();
                });
                target.addView(new View(getContext()),
                        new FrameLayout.LayoutParams(dp(6), dp(6), Gravity.CENTER));
            }
        }
        for (int index = 0; index < heroItems.size(); index++) {
            FrameLayout target = (FrameLayout) heroDots.getChildAt(index);
            target.setContentDescription("Show " + heroItems.get(index).title);
            boolean selected = index == heroIndex;
            View mark = target.getChildAt(0);
            if (target.isSelected() == selected && mark.getBackground() != null) continue;
            target.setSelected(selected);
            GradientDrawable pill = new GradientDrawable();
            pill.setColor(selected ? themeAccent() : Color.argb(180, 255, 255, 255));
            pill.setCornerRadius(dp(3));
            mark.setBackground(pill);
            FrameLayout.LayoutParams markParams = (FrameLayout.LayoutParams) mark.getLayoutParams();
            int markWidth = dp(selected ? 16 : 6);
            if (markParams.width != markWidth) {
                markParams.width = markWidth;
                mark.setLayoutParams(markParams);
            }
        }
        heroDots.setContentDescription(
                "Featured show " + (heroIndex + 1) + " of " + heroItems.size()
        );
        heroDots.setVisibility(View.VISIBLE);
    }

    private void scheduleHeroRotation() {
        heroHandler.removeCallbacksAndMessages(null);
        if (!active || !heroOnScreen || heroItems.size() <= 1 || !isAttachedToWindow()
                || !ZeroChillMotion.animationsEnabled(getContext())) return;
        heroHandler.postDelayed(this::rotateHero, HERO_ROTATION_MS);
    }

    private void rotateHero() {
        if (!active || !isAttachedToWindow() || getWindowVisibility() != View.VISIBLE
                || heroItems.size() <= 1) {
            scheduleHeroRotation();
            return;
        }
        int next = (Math.max(0, heroIndex) + 1) % heroItems.size();
        showHero(next, true);
        scheduleHeroRotation();
    }

    private void clearHeroPreload() {
        if (heroPreload != null) Glide.with(getContext().getApplicationContext()).clear(heroPreload);
        heroPreload = null;
        heroPreloadKey = null;
    }

    private void prewarmNextHero() {
        if (!active || !heroOnScreen || !isAttachedToWindow() || heroItems.size() <= 1 || heroIndex < 0
                || !ZeroChillMotion.animationsEnabled(getContext())) {
            clearHeroPreload();
            return;
        }
        NativeContentItem next = heroItems.get((heroIndex + 1) % heroItems.size());
        String key = next.url + "\n" + next.imageUrl;
        if (key.equals(heroPreloadKey)) return;
        clearHeroPreload();
        if (!ShowsHeroPicks.hasRemoteArtwork(next) || rejectedHeroImages.contains(ShowsHeroPicks.imageKey(next))) return;
        RequestBuilder<Drawable> builder = featuredRequest(next, true);
        if (builder != null) {
            heroPreloadKey = key;
            heroPreload = builder.priority(com.bumptech.glide.Priority.LOW).preload();
        }
    }

    private void saveRailState(Bundle out, String key, RecyclerView rail) {
        if (out == null || rail == null) return;
        RecyclerView.LayoutManager manager = rail.getLayoutManager();
        if (!(manager instanceof LinearLayoutManager)) return;
        LinearLayoutManager linear = (LinearLayoutManager) manager;
        int position = linear.findFirstVisibleItemPosition();
        if (position < 0) return;
        View child = linear.findViewByPosition(position);
        int offset = child == null ? 0 : rail.getLayoutDirection() == LAYOUT_DIRECTION_RTL
                ? rail.getWidth() - rail.getPaddingRight() - child.getRight()
                : child.getLeft() - rail.getPaddingLeft();
        out.putInt(key + "_position", position);
        out.putInt(key + "_offset", offset);
    }

    private void restoreRailState(Bundle state, String key, RecyclerView rail) {
        if (state == null || rail == null || !state.containsKey(key + "_position")) return;
        RecyclerView.LayoutManager manager = rail.getLayoutManager();
        if (!(manager instanceof LinearLayoutManager)) return;
        int position = state.getInt(key + "_position", 0);
        int offset = state.getInt(key + "_offset", 0);
        LinearLayoutManager linear = (LinearLayoutManager) manager;
        // Weekly and XMegaDrive can arrive after the five core providers have completed.
        if (linear.getItemCount() == 0 && (rail == thisWeekShelf.rail || rail == xMegaDriveCategoryShelf.rail)) {
            lateRailOffsets.putInt(key + "_position", position);
            lateRailOffsets.putInt(key + "_offset", offset);
            return;
        }
        lateRailOffsets.remove(key + "_position");
        lateRailOffsets.remove(key + "_offset");
        rail.post(() -> {
            if (linear.getItemCount() > 0)
                linear.scrollToPositionWithOffset(Math.min(position, linear.getItemCount() - 1), offset);
        });
    }

    private void applyPendingRestoreState() {
        Bundle state = pendingRestoreState;
        if (state == null) return;
        pendingRestoreState = null;

        int restoredHero = indexOfUrl(heroItems, state.getString("hero_page", ""));
        if (restoredHero < 0) restoredHero = state.getInt("hero_index", -1);
        if (restoredHero >= 0 && restoredHero < heroItems.size() && restoredHero != heroIndex) {
            showHero(restoredHero, false);
        }

        restoreRailState(state, "continue", continueShelf.rail);
        restoreRailState(state, "this_week", thisWeekShelf.rail);
        restoreRailState(state, "crazy", crazyShelf.rail);
        restoreRailState(state, "efukt", efuktShelf.rail);
        restoreRailState(state, "categories", categoryShelf.rail);
        restoreRailState(state, "kaotic_categories", kaoticCategoryShelf.rail);
        restoreRailState(state, "baddiehub_categories", baddieHubCategoryShelf.rail);
        restoreRailState(state, "xmegadrive_categories", xMegaDriveCategoryShelf.rail);

        int y = Math.max(0, state.getInt("scroll_y", 0));
        if (scroll.isLayoutRequested()) {
            scroll.addOnLayoutChangeListener(new OnLayoutChangeListener() {
                @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                        int oldL, int oldT, int oldR, int oldB) {
                    scroll.removeOnLayoutChangeListener(this);
                    scroll.scrollTo(0, y);
                }
            });
        } else scroll.post(() -> scroll.scrollTo(0, y));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (heroItem != null) SeriesArtwork.bindLogo(heroTitleLogo, heroTitle, seriesLogo(heroItem), heroItem.url);
        if (categoryLoader != null) categoryLoader.setActive(active);
        ShowsContinueFrameStore.addListener(continueFrameListener);
        requestCategoryArtwork();
        refreshContinueWatching();
        prewarmNextHero();
        scheduleHeroRotation();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (categoryLoader != null) categoryLoader.setActive(false);
        stopCategoryArtwork();
        ShowsContinueFrameStore.removeListener(continueFrameListener);
        heroHandler.removeCallbacksAndMessages(null);
        heroCard.animate().cancel();
        heroArtworkRequest++;
        cancelHeroReveal();
        heroImage.setVisibility(View.VISIBLE);
        clearPrevious();
        clearHeroPreload();
        SeriesArtwork.bindLogo(heroTitleLogo, heroTitle, "", "");
        super.onDetachedFromWindow();
    }

    private void onContinueFrameUpdated(String pageUrl) {
        if (!isAttachedToWindow()) return;
        continueShelf.rail.post(() -> {
            if (isAttachedToWindow()) continueShelf.adapter.refreshArtwork(pageUrl);
        });
    }

    private void openHero() {
        if (heroItem != null && listener != null) listener.onOpen(heroItem);
    }

    void setHeaderActions(View.OnClickListener onSearch, View.OnClickListener onMore) {
        heroSearch.setOnClickListener(onSearch);
        heroMore.setOnClickListener(onMore);
    }

    private ImageView heroHeaderAction(int icon, String description) {
        ImageView action = new ImageView(getContext());
        action.setImageResource(icon);
        action.setColorFilter(Color.WHITE);
        action.setContentDescription(description);
        action.setClickable(true);
        action.setFocusable(true);
        styleHeroHeaderAction(action);
        ZeroChillMotion.installPressFeedback(action);
        return action;
    }

    private void styleHeroHeaderAction(ImageView action) {
        GradientDrawable film = new GradientDrawable();
        film.setShape(GradientDrawable.OVAL);
        film.setColor(interfaceStyle == InterfaceStyle.MATERIAL_3 ? 0xff272a33
                : AppearanceTheme.glassPreset(getContext()) == AppearanceTheme.GlassPreset.OFF
                        ? Color.rgb(18, 22, 27) : Color.argb(145, 0, 0, 0));
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.WHITE);
        int accent = themeAccent();
        action.setBackground(new android.graphics.drawable.InsetDrawable(new RippleDrawable(
                ColorStateList.valueOf(Color.argb(65, Color.red(accent), Color.green(accent),
                        Color.blue(accent))), film, mask), dp(3)));
        // Android background setters can overwrite ImageView padding.
        action.setPadding(dp(15), dp(15), dp(15), dp(15));
    }

    private static String nameSubtitle(ShowsShelfHeading name) {
        switch (name) {
            case CONTINUE: return "Pick up where you stopped";
            case WEEK: return "Videos from the source homepages";
            case CRAZY_SHOWS: return "Series and recurring collections";
            case EFUKT: return "Browse EFukt by series";
            case CRAZY_CATEGORIES: return "Jump into a type of content";
            case KAOTIC: return "Browse Kaotic by category";
            case BADDIEHUB: return "Browse BaddieHub by category";
            case XMEGA: return "Browse XMegaDrive by category";
            default: throw new AssertionError(name);
        }
    }

    private void styleShelfHeading(LinearLayout block, ShowsShelfHeading name) {
        boolean classic = interfaceStyle == InterfaceStyle.CLASSIC;
        boolean material = interfaceStyle == InterfaceStyle.MATERIAL_3;
        LinearLayout heading = (LinearLayout) block.getChildAt(0);
        ShowsWordmark.Label label = (ShowsWordmark.Label) heading.getChildAt(0);
        label.setTextSize(material && !brandedTitles ? 22f : 19f);
        label.themeTitle(brandedTitles);
        label.setTextColor(brandedTitles ? ShowsWordmark.titleInk(themeAccent())
                : AppearanceTheme.primaryText(getContext()));
        label.setTypeface(android.graphics.Typeface.create("sans-serif", material && !brandedTitles ? 0
                : android.graphics.Typeface.BOLD));
        if (classic) {
            ZeroChillTypography.apply(label, ZeroChillTypography.Role.SECTION);
            label.setTextSize(19f);
            label.setTypeface(null, android.graphics.Typeface.BOLD);
        }
        AppearanceFont.heading(label);
        label.setMinHeight((classic || material) && !brandedTitles ? 0 : Math.round(label.getTextSize() * 34f / 19f));
        label.designHeading((brandedTitles || (!classic && !material))
                && getResources().getConfiguration().fontScale <= 1.3f ? name.artwork : 0);
        TextView subtitle = (TextView) (name == ShowsShelfHeading.CONTINUE
                ? heading.getChildAt(1) : block.getChildAt(1));
        subtitle.setVisibility(classic ? VISIBLE : GONE);
        subtitle.setPadding(0, dp(2), 0, name == ShowsShelfHeading.CONTINUE ? 0 : dp(12));
        heading.setPadding(0, 0, 0, dp(classic ? (name == ShowsShelfHeading.CONTINUE ? 12 : 0)
                : material ? 10 : name == ShowsShelfHeading.WEEK ? 0 : 7));
        ((LinearLayout.LayoutParams) block.getLayoutParams()).bottomMargin = dp(classic ? 20 : material ? 24 : 16);
    }

    private ContinueShelf addContinueShelf() {
        LinearLayout block = new LinearLayout(getContext());
        block.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams blockParams = new LinearLayout.LayoutParams(-1, -2);
        blockParams.setMargins(0, 0, 0, dp(16));
        body.addView(block, blockParams);

        LinearLayout heading = new LinearLayout(getContext());
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setPadding(0, 0, 0, dp(7));

        heading.addView(ShowsShelfHeading.CONTINUE.create(getContext()), new LinearLayout.LayoutParams(-1, -2));
        TextView subtitle = text(nameSubtitle(ShowsShelfHeading.CONTINUE), 11f,
                AppearanceTheme.secondaryText(getContext()));
        subtitle.setVisibility(GONE);
        heading.addView(subtitle);
        block.addView(heading);

        RecyclerView rail = new RecyclerView(getContext());
        rail.setClipToPadding(false);
        rail.setHorizontalScrollBarEnabled(false);
        rail.setOverScrollMode(OVER_SCROLL_NEVER);
        LinearLayoutManager manager =
                new LinearLayoutManager(getContext(), RecyclerView.HORIZONTAL, false);
        manager.setInitialPrefetchItemCount(4);
        rail.setLayoutManager(manager);

        ContinueAdapter adapter = new ContinueAdapter();
        rail.setAdapter(adapter);
        rail.setItemAnimator(null);
        block.addView(rail, new LinearLayout.LayoutParams(-1, dp(180)));

        block.setVisibility(View.GONE);
        return new ContinueShelf(block, rail, adapter);
    }

    private Shelf addShelf(ShowsShelfHeading name) {
        boolean showSource = name == ShowsShelfHeading.WEEK;
        LinearLayout block = new LinearLayout(getContext());
        block.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams blockParams = new LinearLayout.LayoutParams(-1, -2);
        blockParams.setMargins(0, 0, 0, dp(16));
        body.addView(block, blockParams);

        LinearLayout heading = new LinearLayout(getContext());
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setPadding(0, 0, 0, dp(7));

        if (showSource) {
            heading.setOrientation(LinearLayout.HORIZONTAL);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            heading.setPadding(0, 0, 0, 0);
            heading.addView(name.create(getContext()), new LinearLayout.LayoutParams(0, -2, 1f));
            TextView viewAll = text("View all", 14f, themeAccent());
            viewAll.setGravity(Gravity.CENTER);
            viewAll.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
            AppearanceFont.body(viewAll);
            viewAll.setMinHeight(dp(48));
            viewAll.setPadding(dp(12), 0, dp(4), 0);
            viewAll.setContentDescription("View all This Week videos");
            viewAll.setOnClickListener(v -> showWeek());
            ZeroChillMotion.installPressFeedback(viewAll);
            heading.addView(viewAll);
        } else {
            heading.addView(name.create(getContext()), new LinearLayout.LayoutParams(-1, -2));
        }
        block.addView(heading);
        TextView subtitle = text(nameSubtitle(name), 11f, AppearanceTheme.secondaryText(getContext()));
        subtitle.setVisibility(GONE);
        block.addView(subtitle);

        RecyclerView rail = new RecyclerView(getContext());
        rail.setClipToPadding(false);
        rail.setHorizontalScrollBarEnabled(false);
        rail.setOverScrollMode(OVER_SCROLL_NEVER);
        GridLayoutManager manager =
                new GridLayoutManager(getContext(), 2, RecyclerView.HORIZONTAL, false);
        manager.setInitialPrefetchItemCount(4);
        rail.setLayoutManager(manager);

        RailAdapter adapter = new RailAdapter(name);
        rail.setAdapter(adapter);
        rail.setPadding(0, 0, dp(16), 0);
        block.addView(rail, new LinearLayout.LayoutParams(
                -1,
                2 * (adapter.height + 2 * dp(3))
        ));

        block.setVisibility(View.GONE);
        return new Shelf(block, rail, adapter);
    }

    // A second presentation of the exact same ranked list. The home rail stays
    // attached at its original column and the sheet never fetches another page.
    private void showWeek() {
        android.app.Activity activity = ShitTokShareSheet.activity(this);
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || thisWeekItems.isEmpty()) return;
        List<NativeContentItem> videos = thisWeekItems;
        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(12), dp(12), 0);
        root.setBackground(ZeroChillUi.rounded(activity, Color.rgb(9, 11, 16),
                ZeroChillUi.color(activity, R.color.zc_edge), R.dimen.zc_radius_large));
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            v.setPadding(dp(12) + bars.left, dp(12), dp(12) + bars.right, bars.bottom);
            return insets;
        });
        LinearLayout heading = new LinearLayout(activity);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPadding(dp(4), 0, dp(4), dp(9));
        heading.addView(ShowsShelfHeading.WEEK.create(activity), new LinearLayout.LayoutParams(0, -2, 1f));
        heading.addView(text(videos.size() + (videos.size() == 1 ? " video" : " videos"),
                14f, AppearanceTheme.secondaryText(activity)));
        root.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        // Size the cells before the first layout, including after a window resize.
        RecyclerView grid = new RecyclerView(activity) {
            private int lastWidth;

            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int space = MeasureSpec.getSize(widthSpec);
                if (space > 0 && space != lastWidth) {
                    lastWidth = space;
                    int columns = Math.max(1, space / dp(144));
                    int width = space / columns - dp(8);
                    setLayoutManager(new GridLayoutManager(activity, columns));
                    RailAdapter adapter = new RailAdapter(ShowsShelfHeading.WEEK, width, item -> {
                        if (!dialog.isShowing()) return;
                        dialog.dismiss();
                        if (weeklyListener != null) weeklyListener.onOpen(item);
                    });
                    adapter.replace(videos);
                    setAdapter(adapter);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        grid.setPadding(0, 0, 0, dp(16));
        grid.setClipToPadding(false);
        int rows = (videos.size() + 1) / 2;
        int sheetHeight = Math.min(dp(620), Math.max(dp(192), rows * dp(176)));
        root.addView(grid, new LinearLayout.LayoutParams(-1, sheetHeight, 1f));
        dialog.setContentView(root);
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.setOnDismissListener(ignored -> grid.setAdapter(null));
        dialog.show();
    }

    private void requestCategoryArtwork() {
        if (!active || !isAttachedToWindow() || planPosted) return;
        planPosted = true;
        postOnAnimation(artworkPlan);
    }

    private void stopCategoryArtwork() {
        removeCallbacks(artworkPlan);
        planPosted = false;
        plannedShelf = touchedShelf = null;
        if (shelfQueue != null) shelfQueue.clear();
    }

    // One low-priority decode for the rail under the finger, or the most visible category.
    // Replan at a column boundary. Never preload all offscreen rails in the outer ScrollView.
    private void planCategoryArtwork() {
        planPosted = false;
        if (!active || !isAttachedToWindow()) return;
        requestVisibleXMegaFallback();
        if (waitingForShelfIndex) return;
        int top = scroll.getScrollY() - body.getTop();
        int bottom = top + scroll.getHeight();
        int largest = 0;
        Shelf selected = null;
        for (Shelf shelf : categoryRails) {
            if (shelf.container.getVisibility() != VISIBLE || shelf.rail.getChildCount() == 0) continue;
            int y = shelf.container.getTop() + shelf.rail.getTop();
            int overlap = Math.min(bottom, y + shelf.rail.getHeight()) - Math.max(top, y);
            if (overlap <= 0) continue;
            if (shelf == touchedShelf) { selected = shelf; break; }
            if (overlap > largest) { largest = overlap; selected = shelf; }
        }
        if (selected == null) {
            plannedShelf = touchedShelf = null;
            if (shelfQueue != null) shelfQueue.prioritize(Collections.emptyList(), 0);
            return;
        }
        if (selected != touchedShelf) touchedShelf = null;
        GridLayoutManager layout = (GridLayoutManager) selected.rail.getLayoutManager();
        int direction = selected.direction;
        int edge = direction > 0 ? layout.findLastVisibleItemPosition() : layout.findFirstVisibleItemPosition();
        if (edge == RecyclerView.NO_POSITION) return;
        int start = edge + direction;
        if (plannedShelf == selected && plannedStart == start) return;
        waitingForShelfIndex = EmbeddedBrowseArtwork.deferUntilLoaded(getContext(), () -> {
            waitingForShelfIndex = false;
            requestCategoryArtwork();
        });
        if (waitingForShelfIndex) return;
        plannedShelf = selected;
        plannedStart = start;
        RequestManager manager = Glide.with(this);
        if (shelfQueue == null) shelfQueue = new OnlyFapArtworkQueue(manager);
        int width = selected.adapter.width;
        int height = selected.adapter.height;
        int count = Math.min(10, 2 * ((selected.rail.getWidth() + width - 1) / width));
        List<NativeContentItem> items = selected.adapter.items;
        List<OnlyFapArtworkQueue.Artwork> plan = new ArrayList<>(count);
        for (int i = 0, pos = start; i < count && pos >= 0 && pos < items.size(); i++, pos += direction) {
            NativeContentItem item = items.get(pos);
            if (item.imageUrl.trim().isEmpty() && ((item.isSeries() && SeriesArtwork.applies(item.url))
                    || !EmbeddedBrowseArtwork.has(item.url))) continue;
            String key = item.url + "\n" + item.imageUrl + "\n" + width;
            plan.add(new OnlyFapArtworkQueue.Artwork(key,
                    () -> shelfRequest(manager, item, width, height)));
        }
        shelfQueue.prioritize(plan, 1);
    }

    private void requestVisibleXMegaFallback() {
        RecyclerView rail = xMegaDriveCategoryShelf.rail;
        if (xMegaFallbackLoading) return;
        android.graphics.Rect visible = new android.graphics.Rect();
        if (!rail.getLocalVisibleRect(visible)) return;
        for (int i = 0; i < rail.getChildCount(); i++) {
            RailHolder holder = (RailHolder) rail.getChildViewHolder(rail.getChildAt(i));
            if (!holder.needsXMegaFallback || holder.bound == null
                    || !holder.image.getLocalVisibleRect(visible)) continue;
            NativeContentItem category = holder.bound;
            int binding = holder.artworkBinding;
            holder.needsXMegaFallback = false;
            xMegaFallbackLoading = true;
            ShowsCollectionWarmCache.request(getContext(), category, (url, items) -> {
                xMegaFallbackLoading = false;
                if (holder.artworkBinding == binding) {
                    if (active && holder.image.isAttachedToWindow() && holder.image.getLocalVisibleRect(visible)) {
                        loadXMegaFallback(holder, category, items);
                    } else {
                        holder.needsXMegaFallback = !items.isEmpty();
                    }
                }
                requestCategoryArtwork();
            });
            return;
        }
    }

    private void loadXMegaFallback(RailHolder holder, NativeContentItem category, List<NativeContentItem> items) {
        // Only provider-owned HTTPS image URLs from the category listing participate.
        // The second candidate covers an individual thumbnail failing to decode or download.
        List<NativeContentItem> candidates = new ArrayList<>(2);
        for (NativeContentItem item : items) {
            if (item.imageUrl.equals(category.imageUrl)
                    || !XMegaDriveRepository.isPreviewThumbnail(item.imageUrl)) continue;
            if (!candidates.isEmpty() && item.imageUrl.equals(candidates.get(0).imageUrl)) continue;
            candidates.add(item);
            if (candidates.size() == 2) break;
        }
        if (candidates.isEmpty()) {
            traceXMegaFallback(false);
            return;
        }

        ImageView image = holder.image;
        RequestManager manager = Glide.with(image);
        RequestBuilder<Drawable> request = null;
        Drawable placeholder = artworkPlaceholder();
        for (int i = candidates.size() - 1; i >= 0; i--) {
            RequestBuilder<Drawable> candidate = shelfRequest(manager, candidates.get(i),
                    holder.artworkWidth, holder.artworkHeight)
                    .priority(com.bumptech.glide.Priority.LOW)
                    .transition(SharedArtworkReveal.showsShelfArtwork(category.url, () -> !active))
                    .placeholder(placeholder).error(placeholder);
            boolean last = request == null;
            candidate.listener(new RequestListener<Drawable>() {
                @Override public boolean onLoadFailed(GlideException error, Object model,
                        Target<Drawable> target, boolean first) {
                    if (last) traceXMegaFallback(false);
                    return false;
                }
                @Override public boolean onResourceReady(Drawable resource, Object model,
                        Target<Drawable> target, DataSource source, boolean first) {
                    traceXMegaFallback(true);
                    return false;
                }
            });
            request = last ? candidate : candidate.error(request);
        }
        request.into(image);
    }

    private static void traceXMegaFallback(boolean ready) {
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SHOWS,
                ready ? ZeroChillDiagnostics.Event.ARTWORK_READY : ZeroChillDiagnostics.Event.ARTWORK_OMITTED,
                SmartCacheDiagnostics.Provider.XMEGADRIVE, 1);
    }

    private void loadArtwork(ImageView view, NativeContentItem item, boolean hero) {
        loadArtwork(view, item, hero, false);
    }

    private void loadArtwork(ImageView view, NativeContentItem item, boolean hero, boolean trimLetterbox) {
        loadArtwork(view, item, hero, trimLetterbox, null);
    }

    private void loadArtwork(ImageView view, NativeContentItem item, boolean hero, boolean trimLetterbox,
                             RailHolder holder) {
        boolean shelf = !hero && !trimLetterbox;
        boolean official = item.isSeries() && SeriesArtwork.applies(item.url);
        // BaddieHub already supplied the cover in its directory. Bind it immediately,
        // even while the unrelated CrazyShit artwork index is still loading.
        boolean directoryCover = holder != null && holder.getBindingAdapter() == baddieHubCategoryShelf.adapter;
        boolean xMegaCover = holder != null && holder.getBindingAdapter() == xMegaDriveCategoryShelf.adapter
                && XMegaDriveRepository.isCategoryUrl(item.url);
        if (shelf) SharedArtworkReveal.finishNow(view);
        // Only CrazyShit categories use the bundled index. A recycled target must
        // also forget any deferred operation before binding a direct URL or frame.
        if (official || directoryCover || !item.isCategory() || !item.url.contains("crazyshit.com/category/"))
            EmbeddedBrowseArtwork.cancel(view);
        else if (EmbeddedBrowseArtwork.deferUntilLoaded(view, artworkPlaceholder(),
                () -> loadArtwork(view, item, hero, trimLetterbox, holder))) return;
        RequestBuilder<Drawable> request = holder != null
                ? shelfRequest(Glide.with(view), item, holder.artworkWidth, holder.artworkHeight)
                : artworkRequest(Glide.with(view), item, hero);
        if (request == null) {
            if (shelf) AppPerformance.record("Shows shelf missing artwork metadata", 0L);
            if (directoryCover) traceDirectoryCover(false);
            Glide.with(view).clear(view);
            if (WebVideoSourceRepository.isKaoticUrl(item.url)) {
                view.setImageDrawable(new GradientDrawable(
                        GradientDrawable.Orientation.BR_TL,
                        new int[] {
                                Color.rgb(4, 7, 9),
                                Color.rgb(7, 42, 55),
                                Color.rgb(4, 7, 9)
                        }
                ));
            } else {
                view.setImageDrawable(artworkPlaceholder());
            }
            if (xMegaCover) {
                holder.needsXMegaFallback = true;
                requestCategoryArtwork();
            }
            return;
        }

        if (shelf) {
            request = request.priority(com.bumptech.glide.Priority.HIGH)
                    .transition(SharedArtworkReveal.showsShelfArtwork(item.url, () -> !active))
                    .listener(new RequestListener<Drawable>() {
                        private final long start = android.os.SystemClock.elapsedRealtime();
                        @Override public boolean onLoadFailed(GlideException error, Object model,
                                Target<Drawable> target, boolean first) {
                            AppPerformance.record("Shows shelf request failed", android.os.SystemClock.elapsedRealtime() - start);
                            if (directoryCover) traceDirectoryCover(false);
                            if (xMegaCover && holder.bound == item) {
                                holder.needsXMegaFallback = true;
                                requestCategoryArtwork();
                            }
                            return false;
                        }
                        @Override public boolean onResourceReady(Drawable resource, Object model,
                                Target<Drawable> target, DataSource source, boolean first) {
                            AppPerformance.record("Shows shelf ready " + source.name(), android.os.SystemClock.elapsedRealtime() - start);
                            if (directoryCover) traceDirectoryCover(true);
                            if (holder != null && holder.bound == item
                                    && ShowsTitleArt.hidePosterCaption(item, resource.getIntrinsicWidth(), resource.getIntrinsicHeight())) {
                                ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SHOWS,
                                        ZeroChillDiagnostics.Event.ARTWORK_READY, SmartCacheDiagnostics.Provider.CRAZYSHIT, 1);
                            }
                            return false;
                        }
                    });
        } else {
            request = request.transition(SharedArtworkReveal.artwork(hero ? "shows-hero" : "shows-shelf", item.url, false));
        }
        if (trimLetterbox) request = request.transform(continueWatchingFill());
        else if (holder == null) request = request.centerCrop();
        Drawable placeholder = artworkPlaceholder();
        request.placeholder(placeholder).error(placeholder).into(view);
    }

    private static void traceDirectoryCover(boolean ready) {
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SHOWS,
                ready ? ZeroChillDiagnostics.Event.ARTWORK_READY : ZeroChillDiagnostics.Event.ARTWORK_OMITTED,
                SmartCacheDiagnostics.Provider.BADDIEHUB, 1);
    }

    private RequestBuilder<Drawable> shelfRequest(RequestManager manager, NativeContentItem item, int w, int h) {
        RequestBuilder<Drawable> request = artworkRequest(manager, item, false);
        if (request == null) return null;
        request = request.override(w, h);
        return item.isSeries() && SeriesArtwork.applies(item.url) ? request.fitCenter() : request.centerCrop();
    }

    // Warm and bound requests must agree on the model, headers, transform and decode options.
    private RequestBuilder<Drawable> artworkRequest(RequestManager manager, NativeContentItem item, boolean hero) {
        // The legacy /series bundle maps episode thumbnails by ordinal, not by series.
        byte[] embedded = item.isSeries() && SeriesArtwork.applies(item.url) ? null : EmbeddedBrowseArtwork.get(item.url);
        if (embedded != null) {
            return manager.load(embedded).diskCacheStrategy(DiskCacheStrategy.NONE)
                    .skipMemoryCache(false).disallowHardwareConfig().dontAnimate();
        }
        String imageUrl = item.imageUrl.trim();
        if (imageUrl.isEmpty() && item.isSeries() && SeriesArtwork.applies(item.url)) imageUrl = seriesLogo(item);
        if (imageUrl.isEmpty()) return null;
        LazyHeaders.Builder headers = new LazyHeaders.Builder()
                .addHeader("User-Agent", artworkAgent(imageUrl, item.url));
        if (item.url != null && item.url.startsWith("http")) {
            headers.addHeader("Referer", item.url);
        }
        addXMegaDriveArtworkHeaders(headers, imageUrl, item.url);
        return manager.load(new GlideUrl(imageUrl, headers.build()))
                .disallowHardwareConfig()
                .diskCacheStrategy(hero ? DiskCacheStrategy.ALL : DiskCacheStrategy.AUTOMATIC)
                .dontAnimate();
    }

    private static MultiTransformation<Bitmap> continueWatchingFill() {
        return new MultiTransformation<>(new ShowsContinueFrameCrop(), new CenterCrop());
    }

    private static String artworkAgent(String imageUrl, String pageUrl) {
        if (isXMegaDriveHost(imageUrl) || isXMegaDriveHost(pageUrl)) {
            String session = XMegaDriveBrowserFetch.sessionUserAgent();
            if (session != null && !session.trim().isEmpty()) return session.trim();
        }
        return USER_AGENT;
    }

    private static void addXMegaDriveArtworkHeaders(
            LazyHeaders.Builder headers,
            String imageUrl,
            String pageUrl
    ) {
        if (!isXMegaDriveHost(imageUrl) && !isXMegaDriveHost(pageUrl)) return;
        headers.addHeader("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8");
        try {
            String lookup = imageUrl != null && imageUrl.startsWith("http") ? imageUrl : pageUrl;
            String cookies = CookieManager.getInstance().getCookie(lookup);
            if (cookies == null || cookies.trim().isEmpty()) {
                cookies = CookieManager.getInstance().getCookie("https://www.xmegadrive.com/");
            }
            if (cookies != null && !cookies.trim().isEmpty()) headers.addHeader("Cookie", cookies);
        } catch (Exception ignored) {
        }
    }

    private static boolean isXMegaDriveHost(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            String host = java.net.URI.create(value.trim()).getHost();
            if (host == null) return false;
            host = host.toLowerCase(java.util.Locale.US);
            return "xmegadrive.com".equals(host) || host.endsWith(".xmegadrive.com");
        } catch (Exception ignored) {
            return false;
        }
    }

    private void loadContinueArtwork(
            ImageView view,
            NativeContentItem item,
            String pageUrl
    ) {
        EmbeddedBrowseArtwork.cancel(view);
        java.io.File savedFrame = ShowsContinueFrameStore.find(getContext(), pageUrl);
        if (savedFrame == null) {
            loadArtwork(view, item, false, true);
            return;
        }
        Glide.with(view)
                .load(savedFrame)
                .signature(new ObjectKey(
                        savedFrame.lastModified() + ":" + savedFrame.length()
                ))
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .skipMemoryCache(false)
                .disallowHardwareConfig()
                .transform(continueWatchingFill())
                .dontAnimate()
                .transition(SharedArtworkReveal.artwork("shows-continue", pageUrl, false))
                .placeholder(artworkPlaceholder())
                .error(artworkPlaceholder())
                .into(view);
    }

    private List<NativeContentItem> safe(List<NativeContentItem> items) {
        if (items == null || items.isEmpty()) return Collections.emptyList();
        return new ArrayList<>(items);
    }

    private String formatTimeRemaining(long positionMs, long durationMs) {
        if (durationMs <= 0L) return "";
        long remainingMs = Math.max(0L, durationMs - Math.max(0L, positionMs));
        long totalMinutes = Math.max(1L, (remainingMs + 59_999L) / 60_000L);
        long hours = totalMinutes / 60L;
        long minutes = totalMinutes % 60L;
        if (hours > 0L && minutes > 0L) {
            return String.format(java.util.Locale.US, "%dh %dm left", hours, minutes);
        }
        if (hours > 0L) {
            return String.format(java.util.Locale.US, "%dh left", hours);
        }
        return String.format(java.util.Locale.US, "%dm left", minutes);
    }

    private TextView text(String value, float size, int color) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private void styleCardTitle(TextView title, android.graphics.Typeface standard, int color) {
        title.setTypeface(brandedTitles ? android.graphics.Typeface.create("sans-serif-condensed",
                android.graphics.Typeface.BOLD) : standard);
        title.setTextColor(brandedTitles ? ShowsWordmark.titleInk(themeAccent()) : color);
        AppearanceFont.heading(title);
    }

    private void styleThumbnailCaption(TextView title) {
        title.setTextSize(13f);
        styleCardTitle(title, android.graphics.Typeface.create("sans-serif-medium", 0),
                AppearanceTheme.primaryText(getContext()));
        title.setIncludeFontPadding(false);
        androidx.core.widget.TextViewCompat.setLineHeight(title, Math.round(
                17f * getResources().getDisplayMetrics().scaledDensity));
        title.setGravity(Gravity.TOP | Gravity.START);
        title.setPadding(0, dp(6), 0, 0);
        title.setBackground(null);
    }

    private int classicCaptionHeight() {
        return Math.max(dp(38), shelfTitleHeight - dp(5));
    }

    private int themeAccent() {
        return AppearanceTheme.accent(getContext());
    }

    private GradientDrawable artworkPlaceholder() {
        return new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {
                        Color.rgb(27, 40, 51),
                        Color.rgb(16, 26, 34),
                        Color.rgb(10, 16, 21)
                });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class ContinueAdapter extends RecyclerView.Adapter<ContinueHolder> {
        private final List<PlaybackHistoryStore.Item> items = new ArrayList<>();

        ContinueAdapter() {
            setHasStableIds(true);
        }

        void replace(List<PlaybackHistoryStore.Item> next) {
            int count = next == null ? 0 : Math.min(12, next.size());
            if (count == items.size()) {
                int i = 0;
                while (i < count) {
                    PlaybackHistoryStore.Item a = items.get(i), b = next.get(i);
                    if (!a.pageUrl.equals(b.pageUrl) || !a.title.equals(b.title)
                            || !a.posterUrl.equals(b.posterUrl) || a.durationMs != b.durationMs
                            || a.positionMs != b.positionMs || a.lastWatched != b.lastWatched) break;
                    i++;
                }
                if (i == count) return;
            }
            items.clear();
            if (next != null) {
                items.addAll(next.subList(0, count));
            }
            notifyDataSetChanged();
        }

        void refreshArtwork(String pageUrl) {
            if (pageUrl == null || pageUrl.isEmpty()) return;
            for (int i = 0; i < items.size(); i++) {
                if (pageUrl.equals(items.get(i).pageUrl)) {
                    notifyItemChanged(i);
                    return;
                }
            }
        }

        @Override
        public long getItemId(int position) {
            return items.get(position).pageUrl.hashCode();
        }

        @NonNull
        @Override
        public ContinueHolder onCreateViewHolder(
                @NonNull android.view.ViewGroup parent,
                int viewType
        ) {
            MaterialCardView card = new MaterialCardView(getContext());
            ZeroChillUi.styleMediaCard(card, R.dimen.zc_radius_medium);
            card.setRadius(dp(10));
            card.setCardBackgroundColor(Color.rgb(16, 19, 26));
            card.setCardElevation(0f);
            card.setClickable(true);
            card.setFocusable(true);
            ZeroChillMotion.installPressFeedback(card);
            card.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));

            ImageView image = new ImageView(getContext());
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(image, new FrameLayout.LayoutParams(-1, -1));

            LinearLayout copy = new LinearLayout(getContext());
            copy.setOrientation(LinearLayout.VERTICAL);
            copy.setGravity(Gravity.BOTTOM);
            copy.setPadding(dp(13), 0, dp(13), dp(4));
            copy.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x00040810, 0x12040810, 0x72040810, 0xd9040810, 0xf5040810}));
            copy.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            card.addView(copy, new FrameLayout.LayoutParams(-1, -1));

            TextView title = text("", 17f, Color.WHITE);
            styleCardTitle(title, android.graphics.Typeface.DEFAULT_BOLD, Color.WHITE);
            title.setIncludeFontPadding(false);
            title.setShadowLayer(dp(3), 0, dp(1), 0xff000000);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            copy.addView(title, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout actions = new LinearLayout(getContext());
            actions.setGravity(Gravity.CENTER_VERTICAL);
            actions.setPadding(0, dp(8), 0, dp(6));
            TextView action = text("Resume", 13f, AppearanceTheme.onAccent(getContext()));
            action.setTypeface(null, android.graphics.Typeface.BOLD);
            AppearanceFont.body(action);
            action.setMaxLines(1);
            action.setIncludeFontPadding(false);
            action.setGravity(Gravity.CENTER);
            action.setPadding(dp(7), dp(5), dp(13), dp(5));
            action.setBackground(BrowseUi.rounded(getContext(), themeAccent(), 24));
            Drawable play = getContext().getDrawable(R.drawable.ic_player_play).mutate();
            play.setTint(action.getCurrentTextColor());
            play.setBounds(0, 0, dp(20), dp(20));
            action.setCompoundDrawables(play, null, null, null);
            action.setCompoundDrawablePadding(dp(2));
            actions.addView(action);
            TextView meta = text("", 12f, 0xfff0f1f6);
            meta.setTypeface(null, android.graphics.Typeface.BOLD);
            AppearanceFont.body(meta);
            meta.setPaddingRelative(dp(10), 0, 0, 0);
            meta.setMaxLines(2);
            actions.addView(meta, new LinearLayout.LayoutParams(0, -2, 1));
            copy.addView(actions, new LinearLayout.LayoutParams(-1, -2));

            ResumeProgress progress = new ResumeProgress(getContext());
            copy.addView(progress, new LinearLayout.LayoutParams(-1, dp(11)));
            ContinueHolder holder = new ContinueHolder(card, image, title, meta, progress, action);
            styleHolder(holder);
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull ContinueHolder holder, int position) {
            styleHolder(holder);
            PlaybackHistoryStore.Item history = items.get(position);
            RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) holder.card.getLayoutParams();
            params.setMarginEnd(interfaceStyle == InterfaceStyle.CLASSIC ? dp(12)
                    : items.size() > 1 ? dp(10) : 0);
            holder.card.setLayoutParams(params);
            holder.card.setOnLongClickListener(view -> {
                android.app.Activity activity = ShitTokShareSheet.activity(view);
                if (activity == null) return false;
                ShitTokShareSheet.share(activity, SharedContentReference.fromHistory(history),
                        VideoActionSheet.section("Continue Watching", VideoActionSheet.action(
                                R.drawable.ic_action_hide, "Remove from Continue Watching",
                                "Keep history and saved position", () -> {
                                    PlaybackHistoryStore.dismissFromShowsShelf(getContext(), history);
                                    refreshContinueWatching();
                                })));
                return true;
            });
            holder.image.setTag(R.id.shows_watch_source_page, history.pageUrl);
            NativeContentItem item = new NativeContentItem(
                    NativeContentItem.KIND_MEDIA,
                    history.title,
                    history.pageUrl,
                    history.posterUrl,
                    "",
                    "",
                    ""
            );
            holder.title.setText(history.title);
            String remaining = formatTimeRemaining(history.positionMs, history.durationMs);
            holder.meta.setText(remaining.isEmpty() ? "At " + FullscreenPlayerStyle.time(history.positionMs) : remaining);
            holder.card.setContentDescription("Resume " + history.title + ", " + holder.meta.getText());
            float progress = history.durationMs <= 0L
                    ? 0f
                    : Math.max(0f, Math.min(1f,
                    history.positionMs / (float) history.durationMs));
            holder.progress.bind(progress, history.durationMs > 0L);
            holder.card.setOnClickListener(v -> {
                if (continueListener != null) continueListener.onResume(history, holder.image);
            });
            loadContinueArtwork(holder.image, item, history.pageUrl);
        }

        @Override public void onViewAttachedToWindow(@NonNull ContinueHolder holder) {
            styleHolder(holder);
        }

        private void styleHolder(ContinueHolder holder) {
            if (holder.style == interfaceStyle && holder.brandedTitles == brandedTitles) return;
            boolean material = interfaceStyle == InterfaceStyle.MATERIAL_3;
            styleCardTitle(holder.title, material ? android.graphics.Typeface.create("sans-serif-medium", 0)
                    : android.graphics.Typeface.DEFAULT_BOLD, Color.WHITE);
            holder.brandedTitles = brandedTitles;
            if (holder.style == interfaceStyle) return;
            holder.style = interfaceStyle;
            boolean classic = interfaceStyle == InterfaceStyle.CLASSIC;
            holder.card.setRadius(dp(classic ? 17 : material ? 20 : 10));
            holder.card.setCardBackgroundColor(material ? MATERIAL_SURFACE : Color.rgb(16, 19, 26));
            holder.card.setStrokeWidth(dp(material ? 1 : 0));
            if (material) holder.card.setStrokeColor(MATERIAL_OUTLINE);
            RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) holder.card.getLayoutParams();
            params.width = classic ? dp(160) : LayoutParams.MATCH_PARENT;
            params.setMarginEnd(classic ? dp(12) : items.size() > 1 ? dp(10) : 0);
            holder.card.setLayoutParams(params);
            holder.title.setTextSize(classic ? 12f : material ? 16f : 17f);
            holder.action.setVisibility(classic ? GONE : VISIBLE);
        }

        @Override
        public void onViewRecycled(@NonNull ContinueHolder holder) {
            SharedArtworkReveal.finishNow(holder.image);
            EmbeddedBrowseArtwork.cancel(holder.image);
            Glide.with(holder.image).clear(holder.image);
            holder.image.setTag(R.id.shows_watch_source_page, null);
            holder.card.setOnClickListener(null);
            holder.card.setOnLongClickListener(null);
            super.onViewRecycled(holder);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private final class RailAdapter extends RecyclerView.Adapter<RailHolder> {
        private final int width, height;
        private final Listener clickListener;
        private final boolean collection;
        private final ShowsShelfHeading name;
        private final List<NativeContentItem> items = new ArrayList<>();

        private final boolean grid;
        private java.util.Map<String, PlaybackHistoryStore.Item> watched;

        RailAdapter(ShowsShelfHeading name) {
            this(name, 0, null);
        }

        RailAdapter(ShowsShelfHeading name, int gridWidth, Listener selection) {
            this.name = name;
            collection = name != ShowsShelfHeading.WEEK;
            grid = gridWidth > 0;
            int window = getResources().getConfiguration().screenWidthDp;
            int weeklyWidth = Math.min(220, Math.max(168, (window - 42) / 2));
            width = grid ? gridWidth : dp(collection ? (window >= 600 ? 164 : 148) : weeklyWidth);
            height = collection ? Math.round(width * 178f / 128f) : Math.round(width * .5625f) + shelfTitleHeight;
            clickListener = grid ? selection : collection ? listener : weeklyListener;
            if (!collection) watched = PlaybackHistoryStore.cachedForArtwork();
            setHasStableIds(true);
        }

        void refreshHistory() {
            java.util.Map<String, PlaybackHistoryStore.Item> previous = watched;
            watched = PlaybackHistoryStore.cachedForArtwork();
            for (int i = 0; i < items.size(); i++) {
                String page = items.get(i).url;
                if (previous.get(page) != watched.get(page)) notifyItemChanged(i, Boolean.TRUE);
            }
        }

        @Override public void onBindViewHolder(@NonNull RailHolder holder, int position,
                                                @NonNull List<Object> payloads) {
            if (!collection && !payloads.isEmpty() && holder.bound == items.get(position)) {
                bindHistory(holder, holder.bound);
            } else onBindViewHolder(holder, position);
        }

        private void bindHistory(RailHolder holder, NativeContentItem item) {
            PlaybackHistoryStore.Item state = watched.get(item.url);
            ((WatchArtwork) holder.image).bindHistory(state);
            String status = state == null ? "" : state.complete ? ", watched" : state.durationMs > 0
                    ? ", " + state.progressPercent() + "% played" : ", at " + FullscreenPlayerStyle.time(state.positionMs);
            holder.card.setContentDescription("Open " + item.title + ", " +
                    WeeklyShowsFeed.sourceLabel(item) + status);
        }

        void replace(List<NativeContentItem> next) {
            if (items.equals(next)) return;
            if (plannedShelf != null && plannedShelf.adapter == this) {
                plannedShelf = null;
                requestCategoryArtwork();
            }
            items.clear();
            if (next != null) items.addAll(next);
            notifyDataSetChanged();
        }

        @Override
        public long getItemId(int position) {
            NativeContentItem item = items.get(position);
            return (item.kind + "\n" + item.url + "\n" + item.title).hashCode();
        }

        @NonNull
        @Override
        public RailHolder onCreateViewHolder(@NonNull android.view.ViewGroup parent, int viewType) {
            MaterialCardView card = new MaterialCardView(getContext());
            ZeroChillUi.styleMediaCard(card, R.dimen.zc_radius_medium);
            card.setRadius(dp(collection ? 6 : 0));
            card.setCardBackgroundColor(Color.TRANSPARENT);
            card.setCardElevation(0f);
            card.setClickable(true);
            card.setFocusable(true);
            ZeroChillMotion.installPressFeedback(card);
            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(width, height);
            params.setMargins(0, dp(3), 0, dp(3));
            if (grid) params.setMargins(dp(4), dp(3), dp(4), dp(3));
            else params.setMarginEnd(dp(collection ? 7 : 10));
            card.setLayoutParams(params);

            ImageView image = collection ? new ShowsPosterImage(getContext()) : new WatchArtwork(getContext(), null);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable corners = new GradientDrawable();
            corners.setColor(Color.rgb(17, 26, 34));
            corners.setCornerRadius(dp(6));
            image.setBackground(corners);
            image.setClipToOutline(true);
            card.addView(image, new MaterialCardView.LayoutParams(-1, collection ? -1 : Math.round(width * 9f / 16f)));
            if (collection) {
                TextView title = text("", 12f, AppearanceTheme.primaryText(getContext()));
                AppearanceFont.heading(title);
                title.setMaxLines(2);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                title.setVisibility(GONE);
                card.addView(title, new FrameLayout.LayoutParams(-1, shelfTitleHeight, Gravity.BOTTOM));
                RailHolder holder = new RailHolder(card, image, null, title, width, height);
                styleHolder(holder);
                return holder;
            }

            ImageView source = new ImageView(getContext());
            source.setScaleType(ImageView.ScaleType.FIT_CENTER);
            source.setBackground(BrowseUi.rounded(getContext(), 0xda090d15, 7));
            source.setPadding(dp(3), dp(3), dp(3), dp(3));
            source.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams sourceParams = new FrameLayout.LayoutParams(dp(25), dp(25), Gravity.TOP | Gravity.START);
            sourceParams.setMargins(dp(6), dp(6), dp(6), 0);
            card.addView(source, sourceParams);
            TextView title = text("", 13f, AppearanceTheme.primaryText(getContext()));
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            styleThumbnailCaption(title);
            card.addView(title, new FrameLayout.LayoutParams(-1, shelfTitleHeight, Gravity.BOTTOM));
            RailHolder holder = new RailHolder(card, image, source, title, width, Math.round(width * 9f / 16f));
            styleHolder(holder);
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull RailHolder holder, int position) {
            NativeContentItem item = items.get(position);
            styleHolder(holder);
            ShitTokShareSheet.attach(holder.card, () -> item);
            holder.artworkBinding++;
            holder.needsXMegaFallback = false;
            holder.bound = item;
            if (collection) {
                bindPosterTitle(holder);
                holder.title.setText(item.title);
                holder.card.setContentDescription("Open " + item.title);
            } else {
                holder.title.setText(item.title);
                String provider = WeeklyShowsFeed.sourceLabel(item);
                holder.source.setImageResource("KAOTIC".equals(provider) ? R.drawable.ic_source_kaotic
                        : "EFUKT".equals(provider) ? R.drawable.ic_source_efukt : R.drawable.ic_source_crazyshit);
                bindHistory(holder, item);
            }
            holder.card.setOnClickListener(v -> {
                if (clickListener != null) clickListener.onOpen(item, holder.image);
            });
            holder.image.setTag(R.id.shows_watch_source_page, item.url);
            loadArtwork(holder.image, item, false, false, holder);
        }

        @Override public void onViewAttachedToWindow(@NonNull RailHolder holder) {
            styleHolder(holder);
            if (holder.needsXMegaFallback) requestCategoryArtwork();
        }

        private boolean classicPortrait() {
            return name == ShowsShelfHeading.BADDIEHUB || name == ShowsShelfHeading.XMEGA;
        }

        private boolean classicSeriesPoster() {
            return name == ShowsShelfHeading.CRAZY_SHOWS;
        }

        private int cardWidth() {
            return !grid && interfaceStyle == InterfaceStyle.CLASSIC
                    ? dp(classicPortrait() || classicSeriesPoster() ? 128 : 160) : width;
        }

        private int cardHeight() {
            if (grid) return height;
            if (interfaceStyle == InterfaceStyle.CLASSIC) {
                if (classicSeriesPoster()) return dp(192) + classicCaptionHeight();
                return classicPortrait() ? dp(178) : dp(91) + classicCaptionHeight();
            }
            if (interfaceStyle == InterfaceStyle.MATERIAL_3 && collection) {
                return Math.round(width * 178f / 128f) + shelfTitleHeight;
            }
            return height;
        }

        private void styleHolder(RailHolder holder) {
            InterfaceStyle style = grid ? InterfaceStyle.ZEROCHILL : interfaceStyle;
            boolean titlesChanged = holder.brandedTitles != brandedTitles;
            if (titlesChanged) {
                holder.brandedTitles = brandedTitles;
                styleCardTitle(holder.title, android.graphics.Typeface.create("sans-serif-medium", 0),
                        AppearanceTheme.primaryText(getContext()));
            }
            if (holder.style == style && !(collection && titlesChanged)) return;
            holder.style = style;
            boolean classic = style == InterfaceStyle.CLASSIC;
            boolean material = style == InterfaceStyle.MATERIAL_3;
            boolean portrait = classic && classicPortrait();
            int frameWidth = cardWidth();
            int caption = classic ? classicCaptionHeight() : shelfTitleHeight;
            RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) holder.card.getLayoutParams();
            params.width = frameWidth;
            params.height = cardHeight();
            if (!grid) params.setMarginEnd(dp(classic || material ? 12 : collection ? 7 : 10));
            holder.card.setLayoutParams(params);
            holder.card.setRadius(dp(material ? 16 : portrait ? 17 : classic ? 0 : collection ? 6 : 0));
            holder.card.setClipToOutline(material);
            holder.card.setCardBackgroundColor(material ? MATERIAL_SURFACE : Color.TRANSPARENT);
            holder.card.setStrokeWidth(dp(material ? 1 : 0));
            if (material) holder.card.setStrokeColor(MATERIAL_OUTLINE);
            boolean posterTitles = collection && usesPosterTitles(style);
            int imageHeight = Math.round(frameWidth * 9f / 16f);
            if (posterTitles) imageHeight = LayoutParams.MATCH_PARENT;
            else if (classic && classicSeriesPoster()) imageHeight = params.height - caption;
            else if (collection && (!classic || portrait)) imageHeight = material ? params.height - caption : -1;
            holder.image.getLayoutParams().height = imageHeight;
            GradientDrawable corners = new GradientDrawable();
            corners.setColor(Color.rgb(17, 26, 34));
            corners.setCornerRadius(dp(classic ? 17 : material ? 16 : 6));
            holder.image.setBackground(corners);
            holder.title.setVisibility(posterTitles ? GONE : VISIBLE);
            styleThumbnailCaption(holder.title);
            holder.title.getLayoutParams().height = caption;
            if (classic) {
                holder.title.setTextSize(portrait ? 14.5f : 12f);
                androidx.core.widget.TextViewCompat.setLineHeight(holder.title, Math.round(
                        16f * getResources().getDisplayMetrics().scaledDensity));
                if (portrait) {
                    holder.title.setGravity(Gravity.BOTTOM | Gravity.START);
                    holder.title.setPadding(dp(10), 0, dp(10), dp(9));
                    holder.title.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                            new int[]{Color.TRANSPARENT, 0xe6000000}));
                }
            } else if (material) {
                holder.title.setTextSize(14f);
                holder.title.setPadding(dp(12), dp(6), dp(12), 0);
            }
            if (collection && holder.bound != null) bindPosterTitle(holder);
        }

        private boolean usesPosterTitles(InterfaceStyle style) {
            return ShowsPosterImage.usesTitleArtwork(style, brandedTitles,
                    getResources().getConfiguration().fontScale);
        }

        private void bindPosterTitle(RailHolder holder) {
            int artworkHeight = holder.image.getLayoutParams().height;
            if (artworkHeight == LayoutParams.MATCH_PARENT) artworkHeight = cardHeight();
            boolean titleArtwork = usesPosterTitles(holder.style);
            ((ShowsPosterImage) holder.image).bind(holder.bound, cardWidth(), artworkHeight,
                    titleArtwork, titleArtwork && brandedTitles ? themeAccent() : null);
        }

        @Override
        public void onViewRecycled(@NonNull RailHolder holder) {
            SharedArtworkReveal.finishNow(holder.image);
            EmbeddedBrowseArtwork.cancel(holder.image);
            Glide.with(holder.image).clear(holder.image);
            holder.image.setTag(R.id.shows_watch_source_page, null);
            holder.artworkBinding++;
            holder.needsXMegaFallback = false;
            holder.bound = null;
            if (collection) ((ShowsPosterImage) holder.image).reset();
            holder.card.setOnClickListener(null);
            holder.card.setOnLongClickListener(null);
            super.onViewRecycled(holder);
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private final class Shelf {
        final LinearLayout container;
        final RecyclerView rail;
        final RailAdapter adapter;
        int direction = 1;

        Shelf(LinearLayout container, RecyclerView rail, RailAdapter adapter) {
            this.container = container;
            this.rail = rail;
            this.adapter = adapter;
        }
    }

    private final class ContinueShelf {
        final LinearLayout container;
        final RecyclerView rail;
        final ContinueAdapter adapter;

        ContinueShelf(LinearLayout container, RecyclerView rail, ContinueAdapter adapter) {
            this.container = container;
            this.rail = rail;
            this.adapter = adapter;
        }
    }

    private static final class ResumeProgress extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int accent;
        private float fraction;

        ResumeProgress(Context context) {
            super(context);
            accent = AppearanceTheme.accent(context);
        }

        void bind(float value, boolean knownDuration) {
            fraction = value;
            setVisibility(knownDuration ? VISIBLE : INVISIBLE);
            invalidate();
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            float y = getHeight() / 2f;
            float r = 1.5f * getResources().getDisplayMetrics().density;
            float end = Math.max(r, getWidth() * fraction);
            paint.setColor(0x60ffffff);
            canvas.drawRoundRect(0, y - r, getWidth(), y + r, r, r, paint);
            paint.setColor(accent);
            paint.setAlpha(45);
            canvas.drawRoundRect(0, y - 2*r, end, y + 2*r, 2*r, 2*r, paint);
            paint.setAlpha(255);
            canvas.drawRoundRect(0, y - r, end, y + r, r, r, paint);
        }
    }

    private static final class ContinueHolder extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final ImageView image;
        final TextView title;
        final TextView meta;
        final ResumeProgress progress;
        final TextView action;
        InterfaceStyle style = InterfaceStyle.ZEROCHILL;
        boolean brandedTitles;

        ContinueHolder(
                MaterialCardView card,
                ImageView image,
                TextView title,
                TextView meta,
                ResumeProgress progress,
                TextView action
        ) {
            super(card);
            this.card = card;
            this.image = image;
            this.title = title;
            this.meta = meta;
            this.progress = progress;
            this.action = action;
        }
    }

    private static final class RailHolder extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final ImageView image;
        final ImageView source;
        final TextView title;
        final int artworkWidth, artworkHeight;
        NativeContentItem bound;
        int artworkBinding;
        boolean needsXMegaFallback;
        InterfaceStyle style = InterfaceStyle.ZEROCHILL;
        boolean brandedTitles;

        RailHolder(MaterialCardView card, ImageView image, ImageView source, TextView title,
                   int artworkWidth, int artworkHeight) {
            super(card);
            this.card = card;
            this.image = image;
            this.source = source;
            this.title = title;
            this.artworkWidth = artworkWidth;
            this.artworkHeight = artworkHeight;
        }
    }
}
