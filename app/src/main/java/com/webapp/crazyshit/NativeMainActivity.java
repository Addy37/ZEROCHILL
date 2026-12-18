package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;

import androidx.media3.common.util.UnstableApi;
import androidx.core.widget.TextViewCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.badge.BadgeDrawable;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigation.NavigationBarView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@UnstableApi
public class NativeMainActivity extends Activity implements NativeMiniPlayer.Host {
    private static final int NAV_HOME = 1;
    private static final int NAV_SERIES = 2;
    @Deprecated private static final int NAV_CATEGORIES = 3;
    private static final int NAV_ONLYFAP = NAV_CATEGORIES;
    private static final int NAV_CHAOS = 4;
    private static final int NAV_MORE = 5;
    private static final int NAV_LIBRARY = 6;
    private static final int PLAYER_REQUEST = 3001;
    static final int FAVORITES_REQUEST = 3002;

    private enum Screen {
        HOME,
        SERIES,
        ONLYFAP,
        CHAOS,
        LIBRARY,
        SEARCH
    }

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final CrazyShitRepository repository = new CrazyShitRepository();

    private FrameLayout overlayRoot;
    private LinearLayout shell;
    private View topBar;
    private ShitTokCategoryStrip shitTokCategoryStrip;
    private boolean shitTokStripPinched;
    private HeaderProfileAvatar headerProfileAvatar;
    private TextView headerTitle;
    private TextView headerSubtitle;
    private RecyclerView recycler;
    private SwipeRefreshLayout swipeRefresh;
    private View progress;
    private TextView emptyView;
    private ZeroChillBottomNavigationView bottomNavigation;
    private DownloadProgressStrip downloadProgressStrip;
    private LiveDock liveDock;
    private NativeFeedAdapter feedAdapter;
    private NativeMiniPlayer miniPlayer;
    private FrameLayout legacyContent;
    private ViewPager2 primaryPager;
    private PrimaryTabReveal tabReveal;
    private MainPagerAdapter primaryPagerAdapter;
    private AppUpdater appUpdater;
    private boolean whatsNewPending;
    private boolean foregroundForGuidance;
    private boolean startupContentReady;
    private boolean chaosClearDisplay;
    private NavigationMotionController navigationMotion;
    private float contentDownX;
    private float contentDownY;
    private boolean contentTouchCandidate;
    private int contentTouchPage;

    private Screen screen = Screen.CHAOS;
    private int renderedPrimaryPage = -1;
    private final Runnable ratingPromptCheck = () -> {
        if (!startupContentReady || !WhatsNewPolicy.allowsAutomaticDisplay(getIntent())
                || this.searchPanel != null || hasPendingStartupNotice() || WhatsNewDialog.visible(this)) return;
        if (screen != Screen.CHAOS || primaryPager == null
                || currentPrimaryPage() != MainPagerAdapter.PAGE_CHAOS
                || chaosClearDisplay
                || (miniPlayer != null && miniPlayer.isVisible())) return;
        GuidedPopups.offer(this, () -> RatingFeedbackPrompt.maybeShow(this));
    };
    private String feedBaseUrl = CrazyShitRepository.HOME;
    private String feedTitle = "Home";
    private int currentPage;
    private String appliedAppearanceColors;
    private InterfaceStyle appliedInterfaceStyle;
    private boolean appliedBrandedTitles;
    private boolean loading;
    private boolean endReached;
    private int generation;
    private int restoredPrimaryPage = -1;
    private int portraitInsetLeft = -1;
    private int portraitInsetTop = -1;
    private int portraitInsetRight = -1;
    private int portraitInsetBottom = -1;
    private boolean restoringPortraitFromFullscreen;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.LIFECYCLE, ZeroChillDiagnostics.Event.APP_CREATED, state == null ? 0 : 1);
        SourceConfig activeConfig = RemoteSourceConfigManager.snapshotOrNull();
        if (activeConfig != null) ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.CONFIG, ZeroChillDiagnostics.Event.CONFIG_VERSION, (int) Math.min(Integer.MAX_VALUE, activeConfig.configVersion));
        whatsNewPending = WhatsNewPolicy.pending(this);
        appliedAppearanceColors = AppearanceTheme.colorSignature(this);
        appliedInterfaceStyle = AppearanceTheme.interfaceStyle(this);
        appliedBrandedTitles = AppearanceTheme.brandedTitles(this);
        long activityStartedAt = android.os.SystemClock.elapsedRealtime();
        AppPerformance.startup("main");
        android.os.Trace.beginSection("zc.startup.main_activity");
        NotificationCoordinator.clearContentNotifications(this);
        if (state != null) restoredPrimaryPage = state.getInt("primary_page", -1);
        ZeroChillUi.applySystemBars(this);
        FeedViewStyleController.prepareVisualRefresh(this);
        buildUi();
        if (state != null && primaryPagerAdapter != null) {
            primaryPagerAdapter.restoreState(state);
        }
        appUpdater = new AppUpdater(this);
        configureBack();
        Intent dockPlayback = DockPlayback.take(getIntent());
        if (dockPlayback == null && state != null && state.containsKey("search_panel")) {
            overlayRoot.post(() -> openContextualSearch(state.getBundle("search_panel")));
        }

        if (!AccessNoticeDialog.isAccepted(this)) {
            AccessNoticeDialog.show(this, this::startAppContent);
        } else {
            if (dockPlayback != null) restoredPrimaryPage = DockPlayback.destination(dockPlayback);
            startAppContent();
            // Restore after the selected tab establishes who owns playback.
            if (dockPlayback != null) {
                acceptDockPlayback(dockPlayback);
            } else if (getLastNonConfigurationInstance() instanceof NativeMiniPlayer.RetainedPlayback playback
                    && playback.account() == ZeroChillSessionStore.accountEpoch()) {
                miniPlayer.start(playback.data());
            }
        }
        android.os.Trace.endSection();
        AppPerformance.record("Main activity creation", android.os.SystemClock.elapsedRealtime() - activityStartedAt);
    }

    private void startAppContent() {
        int startPage = restoredPrimaryPage;
        if (primaryPagerAdapter == null || !MainPagerAdapter.isPrimaryPage(startPage)) {
            startPage = MainPagerAdapter.PAGE_CHAOS;
        }
        showPrimaryPage(startPage);
        dispatchLauncherShortcut();

        startupContentReady = true;
        overlayRoot.post(this::offerStartupGuidance);
    }

    private boolean hasPendingStartupNotice() {
        return WhatsNewPolicy.allowsAutomaticDisplay(getIntent())
                && (ZeroChillAccountMigrationNotice.shouldShow(this)
                || (!BuildConfig.ZEROCHILL_V7_TRAFFIC && ZeroChillIdUpgradeAnnouncement.shouldShow(this))
                || shouldOfferWhatsNew());
    }

    private void offerStartupGuidance() {
        if (!startupContentReady || !foregroundForGuidance || !AccessNoticeDialog.isAccepted(this)
                || !WhatsNewPolicy.allowsAutomaticDisplay(getIntent())
                || !GuidedPopups.canOffer(this) || searchPanel != null
                || WhatsNewDialog.visible(this)) return;
        if (ZeroChillAccountMigrationNotice.shouldShow(this)
                && GuidedPopups.offer(this, () -> ZeroChillAccountMigrationNotice.maybeShow(this, () -> {}))) return;
        if (!BuildConfig.ZEROCHILL_V7_TRAFFIC && ZeroChillIdUpgradeAnnouncement.shouldShow(this)
                && GuidedPopups.offer(this, () -> ZeroChillIdUpgradeAnnouncement.maybeShow(this, () -> {}))) return;
        if (shouldOfferWhatsNew()) {
            // Retry from the dock's idle callback if it is busy or not laid out yet.
            GuidedPopups.offer(this, () -> LiveDock.whatsNew(this, () -> {
                if (foregroundForGuidance && searchPanel == null && shouldOfferWhatsNew()) {
                    WhatsNewDialog.show(this, true);
                }
            }));
            return;
        }
        GuidedPopups.offer(this, () -> NotificationCoordinator.maybeOfferPermission(this));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (DockPlayback.ACTION.equals(intent.getAction())) {
            acceptDockPlayback(DockPlayback.take(intent));
            return;
        }
        setIntent(intent);
        if (!WhatsNewPolicy.allowsAutomaticDisplay(intent)) {
            if (liveDock != null) liveDock.deferWhatsNew();
            WhatsNewDialog.deferAutomatic(this);
            GuidedPopups.defer(this);
        }
        if (!AccessNoticeDialog.isAccepted(this)) {
            return;
        }
        showPrimaryPage(MainPagerAdapter.PAGE_CHAOS);
        dispatchLauncherShortcut();
        offerStartupGuidance();
    }

    private boolean shouldOfferWhatsNew() {
        return whatsNewPending && !WhatsNewPolicy.acknowledged(this) && !WhatsNewPolicy.announced(this)
                && WhatsNewPolicy.allowsAutomaticDisplay(getIntent())
                && AccessNoticeDialog.isAccepted(this) && !StartupWizardPolicy.shouldShow(this);
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        foregroundForGuidance = true;
        if (WhatsNewDialog.visible(this)) GuidedPopups.recordInterruption();
        offerStartupGuidance();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && overlayRoot != null) overlayRoot.post(this::offerStartupGuidance);
    }

    void onWhatsNewAcknowledged() {
        whatsNewPending = false;
    }

    private void buildUi() {
        overlayRoot = new FrameLayout(this);
        overlayRoot.setBackgroundColor(ZeroChillUi.background(this));

        shell = new FrostedNavigationLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(ZeroChillUi.background(this));
        shell.setOnApplyWindowInsetsListener((view, insets) -> {
            boolean landscape = getResources().getConfiguration().orientation ==
                    android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            if (!(restoringPortraitFromFullscreen && landscape)) {
                applyShellInsets(view, insets, false);
            }
            return insets;
        });
        overlayRoot.addView(shell, new FrameLayout.LayoutParams(-1, -1));

        topBar = new GlassHeaderView(this, buildTopBar());
        ((FrostedNavigationLayout) shell).setFrostedHeaderView((GlassHeaderView) topBar);
        shell.addView(topBar, new LinearLayout.LayoutParams(
                -1,
                ZeroChillUi.dimension(this, R.dimen.zc_top_bar_height)
        ));
        shitTokCategoryStrip = new ShitTokCategoryStrip(this);
        shitTokCategoryStrip.setVisibility(View.GONE);
        shitTokCategoryStrip.setOnSearchClickListener(v -> {
            haptic(v);
            openContextualSearchFrom(v);
        });
        shitTokCategoryStrip.setOnFollowingRefreshClickListener(v -> {
            if (primaryPagerAdapter == null) return;
            haptic(v);
            primaryPagerAdapter.refresh(MainPagerAdapter.PAGE_CHAOS);
        });
        shitTokCategoryStrip.setOnMoreClickListener(v -> {
            haptic(v);
            showMoreSheet(v);
        });
        // An overlay instead of a LinearLayout row: the active ShitTok video reaches
        // the Android status bar while the tabs render on top without reserving height.
        FrameLayout.LayoutParams categoryOverlay = new FrameLayout.LayoutParams(
                -1, dp(48), Gravity.TOP);
        overlayRoot.addView(shitTokCategoryStrip, categoryOverlay);

        FrameLayout content = new FrameLayout(this);
        legacyContent = content;
        legacyContent.setVisibility(View.GONE);
        shell.addView(content, new LinearLayout.LayoutParams(-1, 0, 0f));

        primaryPagerAdapter = new MainPagerAdapter(this, new MainPagerAdapter.Host() {
            @Override
            public void onOpenItem(NativeContentItem item) {
                haptic(primaryPager);
                openNativeItem(item);
            }

            @Override
            public void onOpenItemWithPlaybackIdent(NativeContentItem item) {
                haptic(primaryPager);
                openNativeItem(item, true);
            }

            @Override
            public void onLongPressItem(NativeContentItem item, View anchor) {
                haptic(anchor);
                showItemMenu(item, anchor);
            }

            @Override
            public void onOpenComments(NativeContentItem item) {
                openComments(item);
            }

            @Override public void onSearch(View anchor) {
                openContextualSearchFrom(anchor);
            }

            @Override
            public void onOpenMore(View anchor) {
                showMoreSheet(anchor);
            }

            @Override
            public void onChaosClearDisplayChanged(boolean clear) {
                setChaosClearDisplay(clear);
            }

            @Override
            public void onShitTokSourceSelectorVisibilityChanged(boolean visible) {
                setShitTokSourceSelectorVisible(visible);
            }

            @Override
            public void onChaosTemporaryPinchChanged(boolean pinching) {
                // Alpha preserves the fitted viewport and shell insets during the gesture.
                if (topBar != null) topBar.setAlpha(pinching ? 0f : 1f);
                shitTokStripPinched = pinching;
                // Since the tabs no longer reserve layout height, fully hide them
                // during pinch so transparent controls cannot steal video touches.
                updateShitTokCategoryStrip();
                if (bottomNavigation != null) bottomNavigation.setAlpha(pinching ? 0f : 1f);
                if (downloadProgressStrip != null) downloadProgressStrip.syncChrome();
            }

            @Override
            public void onPrimarySettled(int page) {
                if (page == MainPagerAdapter.PAGE_LIBRARY) markLibraryUpdatesSeen();
            }

            @Override
            public void onNavigationScroll(int sourcePage, int dy, boolean atTop, boolean userDriven) {
                if (navigationMotion != null) {
                    navigationMotion.onScroll(sourcePage, dy, atTop, userDriven);
                }
            }
        });

        primaryPagerAdapter.bindShitTokCategoryStrip(shitTokCategoryStrip);
        primaryPager = new ViewPager2(this);
        primaryPager.setOrientation(ViewPager2.ORIENTATION_HORIZONTAL);
        primaryPager.setClipChildren(false);
        primaryPager.setClipToPadding(false);
        ((ViewGroup) primaryPager.getChildAt(0)).setClipChildren(false);
        ((ViewGroup) primaryPager.getChildAt(0)).setClipToPadding(false);
        ((FrostedNavigationLayout) shell).setHeaderUnderlayView(primaryPager);
        // Content gestures belong to content. Primary tab swipes are handled only by the
        // bottom navigation pill so shelves, galleries and scrubbers never fight the pager.
        primaryPager.setUserInputEnabled(false);
        primaryPager.setOffscreenPageLimit(MainPagerAdapter.PAGE_COUNT - 1);
        primaryPager.setAdapter(primaryPagerAdapter);
        primaryPager.setCurrentItem(
                MainPagerAdapter.pagerPositionForPage(MainPagerAdapter.PAGE_CHAOS),
                false
        );
        tabReveal = new PrimaryTabReveal(primaryPager);
        primaryPager.setPageTransformer(tabReveal);
        primaryPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {
                tabReveal.onPageScrolled(position + positionOffset);
                if (bottomNavigation != null) {
                    bottomNavigation.setPagerPosition(position + positionOffset);
                }
            }

            @Override
            public void onPageScrollStateChanged(int state) {
                boolean idle = state == ViewPager2.SCROLL_STATE_IDLE;
                if (bottomNavigation != null) {
                    bottomNavigation.setPagerInMotion(!idle, primaryPager.getCurrentItem());
                }
                if (idle) tabReveal.finishDrag();
                primaryPagerAdapter.onPrimaryMotionChanged(idle);
            }

            @Override
            public void onPageSelected(int position) {
                if (bottomNavigation != null && primaryPager.getScrollState() == ViewPager2.SCROLL_STATE_IDLE) {
                    bottomNavigation.setPagerPosition(position);
                }
                showPagerChrome(MainPagerAdapter.pageForPagerPosition(position));
                primaryPagerAdapter.onPrimaryMotionChanged(
                        primaryPager.getScrollState() == ViewPager2.SCROLL_STATE_IDLE);
            }
        });
        shell.addView(primaryPager, new LinearLayout.LayoutParams(-1, 0, 1f));

        swipeRefresh = new ZeroChillRefreshLayout(this);
        swipeRefresh.setColorSchemeColors(AppearanceTheme.accent(this));
        swipeRefresh.setOnRefreshListener(this::refreshCurrentScreen);
        content.addView(swipeRefresh, new FrameLayout.LayoutParams(-1, -1));

        recycler = new RecyclerView(this);
        recycler.setBackgroundColor(ZeroChillUi.background(this));
        recycler.setClipToPadding(false);
        recycler.setPadding(0, dp(5), 0, dp(18));
        recycler.setItemAnimator(null);
        swipeRefresh.addView(recycler, new SwipeRefreshLayout.LayoutParams(-1, -1));

        progress = new ZeroChillLoadingView(this, null);
        progress.setVisibility(View.GONE);
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(dp(72), dp(72));
        progressParams.gravity = Gravity.CENTER;
        content.addView(progress, progressParams);

        emptyView = new TextView(this);
        ZeroChillUi.styleEmpty(emptyView);
        emptyView.setVisibility(View.GONE);
        emptyView.setOnClickListener(v -> openFallback(feedBaseUrl));
        content.addView(emptyView, new FrameLayout.LayoutParams(-1, -1));

        feedAdapter = new NativeFeedAdapter(this, new NativeFeedAdapter.Listener() {
            @Override
            public void onOpen(NativeContentItem item) {
                haptic(recycler);
                openNativeItem(item);
            }

            @Override
            public void onLongPress(NativeContentItem item, View anchor) {
                haptic(anchor);
                showItemMenu(item, anchor);
            }

            @Override
            public void onComments(NativeContentItem item) {
                haptic(recycler);
                openComments(item);
            }
        });

        recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView view, int dx, int dy) {
                if (!isFeedScreen()) return;
                if (navigationMotion != null) navigationMotion.onScroll(
                        MainPagerAdapter.PAGE_HOME, dy, !view.canScrollVertically(-1), true);
                RecyclerView.LayoutManager lm = view.getLayoutManager();
                if (!(lm instanceof LinearLayoutManager)) return;
                int first = ((LinearLayoutManager) lm).findFirstVisibleItemPosition();
                int last = ((LinearLayoutManager) lm).findLastVisibleItemPosition();
                feedAdapter.preloadVisible(first, last);
                if (dy > 0 && !loading && !endReached &&
                        last >= Math.max(0, feedAdapter.getItemCount() - 5)) {
                    loadFeed(true);
                }
            }
        });

        bottomNavigation = new ZeroChillBottomNavigationView(this);
        bottomNavigation.setPagerPosition(primaryPager.getCurrentItem());
        navigationMotion = new NavigationMotionController(
                compact -> bottomNavigation.setCollapsed(compact, true),
                dp(10), MainPagerAdapter.PAGE_CHAOS);
        bottomNavigation.setBackground(ZeroChillUi.navigationGlass(this));
        bottomNavigation.setElevation(ZeroChillUi.dimension(this, R.dimen.zc_elevation_navigation));
        bottomNavigation.setLabelVisibilityMode(NavigationBarView.LABEL_VISIBILITY_LABELED);
        Menu menu = bottomNavigation.getMenu();
        menu.add(Menu.NONE, NAV_SERIES, 0, "Shows").setIcon(R.drawable.ic_nav_series);
        menu.add(Menu.NONE, NAV_CHAOS, 1, "ShitTok").setIcon(R.drawable.ic_nav_chaos);
        menu.add(Menu.NONE, NAV_ONLYFAP, 2, "OnlyFap").setIcon(R.drawable.ic_nav_onlyfap);
        menu.add(Menu.NONE, NAV_LIBRARY, 3, "Library").setIcon(R.drawable.ic_more_library);
        bottomNavigation.setOnNavigationDragListener(
                new ZeroChillBottomNavigationView.OnNavigationDragListener() {
                    private int dragOrigin;

                    @Override
                    public boolean onNavigationDragStart() {
                        if (primaryPager == null ||
                                primaryPager.getVisibility() != View.VISIBLE ||
                                primaryPager.isFakeDragging()) {
                            return false;
                        }
                        dragOrigin = primaryPager.getCurrentItem();
                        if (!primaryPager.beginFakeDrag()) return false;
                        tabReveal.startDrag();
                        return true;
                    }

                    @Override
                    public void onNavigationDragBy(float deltaPageFraction) {
                        if (primaryPager != null && primaryPager.isFakeDragging()) {
                            float pageWidth = Math.max(1f, primaryPager.getWidth());
                            // The capsule moves toward the destination icon while the page
                            // content moves in the opposite direction underneath it.
                            float direction = primaryPager.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 1f : -1f;
                            primaryPager.fakeDragBy(direction * deltaPageFraction * pageWidth);
                        }
                    }

                    @Override
                    public void onNavigationDragEnd(boolean canceled) {
                        if (primaryPager == null || !primaryPager.isFakeDragging()) return;
                        float releasePosition = bottomNavigation == null
                                ? primaryPager.getCurrentItem()
                                : bottomNavigation.pagerPositionForTest();
                        int target = canceled ? dragOrigin : Math.max(
                                0,
                                Math.min(MainPagerAdapter.PAGE_COUNT - 1, Math.round(releasePosition))
                        );
                        primaryPager.endFakeDrag();
                        primaryPager.setCurrentItem(
                                target,
                                ZeroChillMotion.animationsEnabled(NativeMainActivity.this)
                        );
                    }
                }
        );
        bottomNavigation.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == NAV_SERIES) {
                showPrimaryTabFromDock(MainPagerAdapter.PAGE_SERIES);
                return true;
            }
            if (id == NAV_ONLYFAP) {
                showPrimaryTabFromDock(MainPagerAdapter.PAGE_ONLYFAP);
                return true;
            }
            if (id == NAV_CHAOS) {
                showPrimaryTabFromDock(MainPagerAdapter.PAGE_CHAOS);
                return true;
            }
            if (id == NAV_LIBRARY) {
                showPrimaryTabFromDock(MainPagerAdapter.PAGE_LIBRARY);
                return true;
            }
            return false;
        });
        shell.addView(bottomNavigation, new LinearLayout.LayoutParams(
                -1,
                ZeroChillUi.dimension(this, R.dimen.zc_bottom_nav_height)
        ));
        bottomNavigation.post(() -> {
            refreshLibraryUpdateIndicator();
            View chaosItem = bottomNavigation.findViewById(NAV_CHAOS);
            if (chaosItem != null) {
                chaosItem.setContentDescription("ShitTok featured tab");
            }
        });

        downloadProgressStrip = new DownloadProgressStrip(this, bottomNavigation,
                () -> !shitTokStripPinched && searchPanel == null);
        liveDock = new LiveDock(this, bottomNavigation, downloadProgressStrip,
                () -> {
                    if (appUpdater != null) appUpdater.offerDockUpdate();
                    if (whatsNewPending && shouldOfferWhatsNew()) offerStartupGuidance();
                });
        downloadProgressStrip.attach(liveDock);
        miniPlayer = new NativeMiniPlayer(this, this);
        miniPlayer.setCompetingPlayback(currentPrimaryPage() == MainPagerAdapter.PAGE_CHAOS);
        setContentView(overlayRoot);
        headerSearchControl.setContentDescription("Global Search");
    }

    boolean canPresentDownloadDock() {
        return downloadProgressStrip != null && downloadProgressStrip.canPresent();
    }

    boolean isPresentingDownloadDock() {
        return downloadProgressStrip != null && downloadProgressStrip.isPresenting();
    }

    private ShitTokSourceControl shitTokSourceSelector;
    private boolean shitTokSourceSelectorVisible = true;

    void setShitTokSourceSelectorVisible(boolean visible) {
        shitTokSourceSelectorVisible = visible;
        if (shitTokSourceSelector == null) return;
        shitTokSourceSelector.refresh(false);
        // The former All / OnlyFap source selector is retired from ShitTok.
        // Source selection now belongs to the five category tabs in the overlay.
        boolean showSelector = false;
        shitTokSourceSelector.setVisibility(showSelector ? View.VISIBLE : View.GONE);
        if (headerProfileAvatar != null) headerProfileAvatar.setReserveSpaceWhenSignedOut(showSelector);
    }

    private void updateShitTokCategoryStrip() {
        if (shitTokCategoryStrip == null) return;
        // Keep categories pinned at a constant height during all normal video swipes.
        // Only the existing immersive/landscape/pinch flows may hide this row.
        boolean show = screen == Screen.CHAOS
                && !chaosClearDisplay && !shitTokStripPinched
                && primaryPager != null && primaryPager.getVisibility() == View.VISIBLE
                && (primaryPagerAdapter == null || !primaryPagerAdapter.chaosFullscreenInputLocked());
        shitTokCategoryStrip.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            shitTokCategoryStrip.refresh(false);
            shitTokCategoryStrip.setAlpha(1f);
        }
    }

    private View buildTopBar() {
        int actionWidth = dp(44);
        int sourceWidth = dp(120);
        int sourceGap = dp(4);
        int moreGap = dp(2);
        LinearLayout bar = new LinearLayout(this) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                if (headerProfileAvatar != null) {
                    int avatarWidth = actionWidth;
                    if (headerProfileAvatar.getVisibility() == View.INVISIBLE
                            && MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
                        // Narrow signed-out headers can use a smaller gap to leave room for the title.
                        int actionAreaWidth = getPaddingEnd() + 2 * actionWidth + moreGap;
                        int availableGap = (MeasureSpec.getSize(widthMeasureSpec) - sourceWidth) / 2
                                - actionAreaWidth;
                        avatarWidth = Math.max(0, Math.min(actionWidth, availableGap));
                    }
                    headerProfileAvatar.getLayoutParams().width = avatarWidth;
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        };
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(18), 0, dp(12), 0);
        bar.setBackgroundColor(ZeroChillUi.background(this));
        bar.setElevation(0f);
        bar.setContentDescription("Primary top bar");

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPadding(0, 0, dp(8), 0);

        headerTitle = new TextView(this);
        ZeroChillUi.styleTitle(headerTitle);
        headerTitle.setTextSize(28f);
        headerTitle.setSingleLine(true);
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                headerTitle, 14, 28, 1, TypedValue.COMPLEX_UNIT_SP);
        labels.addView(headerTitle);

        headerSubtitle = new TextView(this);
        headerSubtitle.setText(R.string.zerochill_tagline);
        ZeroChillUi.styleSecondary(headerSubtitle);
        headerSubtitle.setTextSize(11);
        labels.addView(headerSubtitle);
        headerSubtitle.setVisibility(View.GONE);
        bar.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));

        shitTokSourceSelector = new ShitTokSourceControl(this);
        LinearLayout.LayoutParams sourceParams = new LinearLayout.LayoutParams(sourceWidth, dp(40));
        sourceParams.setMarginEnd(sourceGap);
        bar.addView(shitTokSourceSelector, sourceParams);

        libraryPrivacy = LibraryDestinationChrome.iconAction(this, R.drawable.ic_action_hide,
                "Hide Library and enable discreet mode", false, v -> {
                    if (primaryPagerAdapter != null) primaryPagerAdapter.hideLibrary();
                });
        libraryPrivacy.setVisibility(View.GONE);
        bar.addView(libraryPrivacy, new LinearLayout.LayoutParams(actionWidth, dp(48)));

        ImageView search = new ImageView(this);
        headerSearchControl = search;
        search.setImageResource(R.drawable.ic_nav_search);
        search.setPadding(dp(10), dp(10), dp(10), dp(10));
        search.setContentDescription("Search");
        search.setColorFilter(AppearanceTheme.primaryText(this));
        search.setClickable(true);
        search.setFocusable(true);
        ZeroChillMotion.installPressFeedback(search);
        search.setOnClickListener(v -> {
            haptic(v);
            openContextualSearch();
        });
        bar.addView(search, new LinearLayout.LayoutParams(actionWidth, dp(48)));

        headerProfileAvatar = new HeaderProfileAvatar(this);
        bar.addView(headerProfileAvatar, new LinearLayout.LayoutParams(actionWidth, dp(48)));

        ImageView more = new ImageView(this);
        more.setImageResource(R.drawable.ic_more_overflow);
        more.setPadding(dp(10), dp(10), dp(10), dp(10));
        more.setContentDescription("More");
        more.setColorFilter(AppearanceTheme.primaryText(this));
        more.setClickable(true);
        more.setFocusable(true);
        ZeroChillMotion.installPressFeedback(more);
        more.setOnClickListener(v -> {
            haptic(v);
            showMoreSheet(v);
        });
        LinearLayout.LayoutParams moreParams =
                new LinearLayout.LayoutParams(actionWidth, dp(48));
        moreParams.setMarginStart(moreGap);
        bar.addView(more, moreParams);
        setShitTokSourceSelectorVisible(shitTokSourceSelectorVisible);
        return bar;
    }

    private void showHome() {
        showPrimaryPage(MainPagerAdapter.PAGE_CHAOS);
    }

    boolean isOnlyFapSearchContext() {
        return primaryPager != null &&
                primaryPager.getVisibility() == View.VISIBLE &&
                currentPrimaryPage() == MainPagerAdapter.PAGE_ONLYFAP;
    }

    private SearchPanel searchPanel;
    private View headerSearchControl;
    private ImageView libraryPrivacy;
    private boolean searchClosing;
    private Bundle minimizedSearch;
    private long minimizedSearchAccount;
    private int minimizedSearchPage;
    private View searchOrigin;
    private View searchOriginBar;
    private int searchSoftInputMode;

    void openContextualSearch() {
        openContextualSearch((Bundle) null);
    }

    boolean ownsHeaderSearch() {
        return headerSearchControl != null;
    }

    private void openContextualSearchFrom(View anchor) {
        if (searchPanel != null) return;
        searchOrigin = anchor;
        openContextualSearch((Bundle) null);
    }

    private View visibleSearchControl(View root) {
        String description = showsOwnsHeader() ? "Search Shows" : "Search OnlyFap creators";
        if (root.isShown() && description.contentEquals(
                root.getContentDescription() == null ? "" : root.getContentDescription())) return root;
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = visibleSearchControl(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private void openContextualSearch(Bundle restored) {
        if (searchPanel != null) return;
        if (restored == null && minimizedSearch != null && minimizedSearchPage == currentPrimaryPage()
                && minimizedSearchAccount == ZeroChillSessionStore.accountEpoch()
                && (!"LIBRARY".equals(minimizedSearch.getString("scope")) || !LibraryPrivacy.enabled(this)))
            restored = minimizedSearch;
        minimizedSearch = null;
        Intent intent = isOnlyFapSearchContext()
                ? SearchActivity.createBunkrSearch(this)
                : new Intent(this, SearchActivity.class);
        if (currentPrimaryPage() == MainPagerAdapter.PAGE_LIBRARY) intent.putExtra("scope", "library");
        if (searchOrigin == null) searchOrigin = isOnlyFapSearchContext() || showsOwnsHeader()
                ? visibleSearchControl(shell) : headerSearchControl;
        if (searchOrigin == null) searchOrigin = headerSearchControl;
        searchOriginBar = (View) searchOrigin.getParent();
        searchSoftInputMode = getWindow().getAttributes().softInputMode;
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        searchPanel = new SearchPanel(this, intent, true, this::closeSearch);
        if (restored != null) intent.putExtra("scope", restored.getString("scope", ""));
        searchPanel.create(restored);
        searchPanel.setEmptyBackdrop(((FrostedNavigationLayout) shell).pageBackdropForOverlay());
        overlayRoot.addView(searchPanel.view, new FrameLayout.LayoutParams(-1, -1));
        if (downloadProgressStrip != null) downloadProgressStrip.syncChrome();
        shell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        topBar.setAlpha(0f);
        searchOriginBar.setAlpha(0f);
        if (primaryPagerAdapter != null) primaryPagerAdapter.onSearchOpened();
        searchPanel.morph(searchOrigin, true, () -> {});
    }

    private void closeSearch() {
        if (searchPanel == null || searchClosing) return;
        searchClosing = true;
        SearchPanel closing = searchPanel;
        closing.morph(searchOrigin, false, () -> {
            overlayRoot.removeView(closing.view);
            closing.close();
            searchPanel = null;
            searchClosing = false;
            if (downloadProgressStrip != null) downloadProgressStrip.syncChrome();
            topBar.setAlpha(1f);
            searchOriginBar.setAlpha(1f);
            searchOrigin = null;
            searchOriginBar = null;
            shell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            getWindow().setSoftInputMode(searchSoftInputMode);
            if (primaryPagerAdapter != null) primaryPagerAdapter.onSearchClosed();
        });
    }

    private int currentPrimaryPage() {
        if (primaryPager == null || primaryPagerAdapter == null) {
            return MainPagerAdapter.PAGE_CHAOS;
        }
        return MainPagerAdapter.pageForPagerPosition(primaryPager.getCurrentItem());
    }

    private void showPrimaryTabFromDock(int page) {
        if (primaryPager.isFakeDragging()) bottomNavigation.endSquareDrag(true);
        boolean animate = tabReveal.startTap(MainPagerAdapter.pagerPositionForPage(page), bottomNavigation);
        showPrimaryPage(page);
        if (animate) tabReveal.startArmedTap();
    }

    private void showPrimaryPage(int position) {
        if (primaryPager == null) return;
        int pagerPosition = MainPagerAdapter.pagerPositionForPage(position);
        if (pagerPosition < 0) return;
        if (primaryPager.getCurrentItem() == pagerPosition &&
                primaryPager.getVisibility() == View.VISIBLE) {
            showPagerChrome(position);
            primaryPagerAdapter.onPrimaryMotionChanged(
                    primaryPager.getScrollState() == ViewPager2.SCROLL_STATE_IDLE);
            return;
        }
        primaryPagerAdapter.onPrimaryRequested(position);
        int navId = position == MainPagerAdapter.PAGE_SERIES ? NAV_SERIES
                : position == MainPagerAdapter.PAGE_CHAOS ? NAV_CHAOS
                : position == MainPagerAdapter.PAGE_ONLYFAP ? NAV_ONLYFAP : NAV_LIBRARY;
        selectNavSilently(navId);
        // A tap or Back selects an already retained screen. Do not gate its
        // activation on ViewPager2's smooth-scroll duration. Navbar drags keep
        // their own fake-drag/settling path above.
        primaryPager.setCurrentItem(pagerPosition, false);
        // Chrome also restores the pager when returning from legacy secondary screens.
        showPagerChrome(position);
        primaryPagerAdapter.onPrimaryMotionChanged(
                primaryPager.getScrollState() == ViewPager2.SCROLL_STATE_IDLE);
    }

    private void showPagerChrome(int position) {
        // setCurrentItem dispatches onPageSelected synchronously; the explicit
        // restore below can reach here again for the same destination.
        if (renderedPrimaryPage == position && primaryPager != null
                && primaryPager.getVisibility() == View.VISIBLE
                && (legacyContent == null || legacyContent.getVisibility() == View.GONE)) {
            // Rotation can cause late shared-style callbacks without a page change.
            // Reassert the headerless ShitTok layout on this idempotent path.
            syncRetiredShitTokHeader();
            return;
        }
        if (renderedPrimaryPage >= 0 && renderedPrimaryPage != position) ZeroChillDiagnostics.navigation();
        renderedPrimaryPage = position;
        if (libraryPrivacy != null) libraryPrivacy.setVisibility(
                position == MainPagerAdapter.PAGE_LIBRARY ? View.VISIBLE : View.GONE);
        // Library already presents the current account in its profile header.
        if (headerProfileAvatar != null) headerProfileAvatar.setProfileInContent(
                position == MainPagerAdapter.PAGE_LIBRARY);
        setPrimaryHeaderMaterial(position);
        // Preserve the current compact/expanded nav state across tab switches.
        // Vertical content movement, not primary-tab selection, owns this animation.
        if (navigationMotion != null) navigationMotion.setActivePage(position);
        if (legacyContent != null) {
            legacyContent.setVisibility(View.GONE);
            LinearLayout.LayoutParams old = (LinearLayout.LayoutParams) legacyContent.getLayoutParams();
            if (old.weight != 0f || old.height != 0) {
                old.weight = 0f;
                old.height = 0;
                legacyContent.setLayoutParams(old);
            }
        }
        if (primaryPager != null) {
            primaryPager.setVisibility(View.VISIBLE);
            LinearLayout.LayoutParams pp = (LinearLayout.LayoutParams) primaryPager.getLayoutParams();
            if (pp.weight != 1f || pp.height != 0) {
                pp.weight = 1f;
                pp.height = 0;
                primaryPager.setLayoutParams(pp);
            }
        }

        if (position == MainPagerAdapter.PAGE_SERIES) {
            screen = Screen.SERIES;
            feedBaseUrl = CrazyShitRepository.HOME;
            feedTitle = "Shows";
            selectNavSilently(NAV_SERIES);
        } else if (position == MainPagerAdapter.PAGE_ONLYFAP) {
            screen = Screen.ONLYFAP;
            feedBaseUrl = CrazyShitRepository.HOME;
            feedTitle = "OnlyFap";
            selectNavSilently(NAV_ONLYFAP);
        } else if (position == MainPagerAdapter.PAGE_CHAOS) {
            screen = Screen.CHAOS;
            feedBaseUrl = CrazyShitRepository.HOME;
            feedTitle = "ShitTok";
            selectNavSilently(NAV_CHAOS);
        } else if (position == MainPagerAdapter.PAGE_LIBRARY) {
            screen = Screen.LIBRARY;
            feedBaseUrl = CrazyShitRepository.HOME;
            feedTitle = "Library";
            selectNavSilently(NAV_LIBRARY);
        } else {
            screen = Screen.HOME;
            feedBaseUrl = CrazyShitRepository.HOME;
            feedTitle = "Home";
            selectNavSilently(NAV_HOME);
        }

        if (position != MainPagerAdapter.PAGE_CHAOS) chaosClearDisplay = false;
        if (miniPlayer != null) miniPlayer.setCompetingPlayback(position == MainPagerAdapter.PAGE_CHAOS);
        if (primaryPagerAdapter != null) primaryPagerAdapter.setPrimaryActive(position);
        if (headerTitle != null) {
            if (position == MainPagerAdapter.PAGE_HOME) {
                setZeroChillWordmark();
            } else if (position == MainPagerAdapter.PAGE_SERIES) {
                setShowsWordmark();
            } else if (position == MainPagerAdapter.PAGE_CHAOS) {
                headerTitle.setText(ZeroChillUi.sectionTitle(this, "ShitTok", 4, 7));
            } else if (position == MainPagerAdapter.PAGE_LIBRARY) {
                headerTitle.setText(ZeroChillUi.sectionTitle(this, "Library", 3, 7));
            } else {
                headerTitle.setText(feedTitle);
                headerTitle.setTextColor(ZeroChillUi.color(this, R.color.zc_text_primary));
            }
        }
        if (headerSubtitle != null) headerSubtitle.setVisibility(View.GONE);
        applyChaosFullscreenChrome();
        setShitTokSourceSelectorVisible(shitTokSourceSelectorVisible);
        if (position == MainPagerAdapter.PAGE_CHAOS) scheduleRatingPromptCheck();
    }

    /** ShitTok uses no traditional header; other pages retain approved glass. */
    private void setPrimaryHeaderMaterial(int position) {
        if (!(topBar instanceof GlassHeaderView)) return;
        boolean glass = position == MainPagerAdapter.PAGE_SERIES
                || position == MainPagerAdapter.PAGE_LIBRARY;
        ((GlassHeaderView) topBar).setGlassEnabled(glass, position == MainPagerAdapter.PAGE_LIBRARY);
    }

    private void setZeroChillWordmark() {
        SpannableString wordmark = new SpannableString("ZEROCHILL");
        wordmark.setSpan(
                new ForegroundColorSpan(ZeroChillUi.color(this, R.color.zc_text_primary)),
                0,
                4,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        );
        wordmark.setSpan(
                new ForegroundColorSpan(ZeroChillUi.color(this, R.color.zc_cyan)),
                4,
                wordmark.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        );
        headerTitle.setText(wordmark);
    }

    private void setShowsWordmark() {
        headerTitle.setText(ZeroChillUi.sectionTitle(this, "ZEROCHILL Shows", 4, 9));
    }

    private void scheduleRatingPromptCheck() {
        if (overlayRoot == null) return;
        overlayRoot.removeCallbacks(ratingPromptCheck);
        overlayRoot.postDelayed(ratingPromptCheck, 1400L);
    }

    boolean showsOwnsHeader() {
        return screen == Screen.SERIES && primaryPager != null
                && primaryPager.getVisibility() == View.VISIBLE;
    }

    boolean ownsChaosLandscapePlayer() {
        return screen == Screen.CHAOS && primaryPagerAdapter != null
                && primaryPagerAdapter.chaosLandscapePlayerVisible();
    }

    private void applyChaosFullscreenChrome() {
        setChaosFullscreenChrome(ownsChaosLandscapePlayer() || (screen == Screen.CHAOS && chaosClearDisplay));
    }

    void onShitTokLandscapePlayerExited() {
        applyChaosFullscreenChrome();
        LandscapeUiController.apply(this);
    }

    private void setChaosClearDisplay(boolean clear) {
        chaosClearDisplay = clear && screen == Screen.CHAOS;
        applyChaosFullscreenChrome();
    }

    private void syncRetiredShitTokHeader() {
        if (topBar == null) return;
        ViewGroup.LayoutParams params = topBar.getLayoutParams();
        if (params == null) return;
        int height = screen == Screen.CHAOS ? 0
                : ZeroChillUi.dimension(this, R.dimen.zc_top_bar_height);
        if (params.height != height) {
            params.height = height;
            topBar.setLayoutParams(params);
        }
        if (screen == Screen.CHAOS) topBar.setVisibility(View.GONE);
    }

    private void setChaosFullscreenChrome(boolean fullscreen) {
        boolean immersiveOnlyFap =
                !fullscreen &&
                screen == Screen.ONLYFAP &&
                primaryPager != null &&
                primaryPager.getVisibility() == View.VISIBLE;
        // ShitTok has its own over-video navigation, so its retired header must
        // occupy zero height even if another lifecycle/style pass makes it visible.
        // Other primary tabs retain their existing header geometry.
        syncRetiredShitTokHeader();
        if (topBar != null) {
            topBar.setVisibility(
                    fullscreen || screen == Screen.CHAOS ||
                            immersiveOnlyFap || showsOwnsHeader() ? View.GONE : View.VISIBLE
            );
        }
        if (bottomNavigation != null) {
            bottomNavigation.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        }
        if (downloadProgressStrip != null) downloadProgressStrip.syncChrome();
        updateShitTokCategoryStrip();

        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                int types = WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars();
                if (fullscreen) {
                    controller.hide(types);
                    controller.setSystemBarsBehavior(
                            android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    );
                } else {
                    controller.show(types);
                    restoreShellInsetsAfterFullscreen();
                }
            }
        } else {
            if (fullscreen) {
                getWindow().getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_FULLSCREEN |
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                );
            } else {
                getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
                restoreShellInsetsAfterFullscreen();
            }
        }
    }

    private void applyShellInsets(View view, WindowInsets insets, boolean includeHiddenSystemBars) {
        if (view == null || insets == null) return;
        int left;
        int top;
        int right;
        int bottom;
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets safe = safeShellInsets(insets, includeHiddenSystemBars);
            left = safe.left;
            top = safe.top;
            right = safe.right;
            bottom = safe.bottom;
        } else {
            left = insets.getSystemWindowInsetLeft();
            top = insets.getSystemWindowInsetTop();
            right = insets.getSystemWindowInsetRight();
            bottom = insets.getSystemWindowInsetBottom();
        }
        view.setPadding(left, top, right, bottom);
        updateShitTokOverlayInsets(left, top, right);
        cachePortraitShellInsets(left, top, right, bottom);
    }

    private void updateShitTokOverlayInsets(int left, int top, int right) {
        if (shitTokCategoryStrip == null ||
                !(shitTokCategoryStrip.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) shitTokCategoryStrip.getLayoutParams();
        // Position the labels close to the status icons without putting text
        // into the status bar. Relative to the original overlay this is 18dp up.
        int desiredTop = Math.max(0, top - dp(14));
        if (lp.topMargin == desiredTop && lp.leftMargin == left && lp.rightMargin == right) return;
        lp.topMargin = desiredTop;
        lp.leftMargin = left;
        lp.rightMargin = right;
        shitTokCategoryStrip.setLayoutParams(lp);
    }

    private void cachePortraitShellInsets(int left, int top, int right, int bottom) {
        boolean portrait = getResources().getConfiguration().orientation !=
                android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        if (!portrait || top <= 0) return;
        portraitInsetLeft = left;
        portraitInsetTop = top;
        portraitInsetRight = right;
        portraitInsetBottom = bottom;
    }

    int cachedPortraitInsetTop() {
        return portraitInsetTop;
    }

    private boolean restoreCachedPortraitInsets() {
        if (shell == null || portraitInsetTop < 0) return false;
        shell.setPadding(
                portraitInsetLeft,
                portraitInsetTop,
                portraitInsetRight,
                portraitInsetBottom
        );
        return true;
    }

    static android.graphics.Insets safeShellInsets(
            WindowInsets insets,
            boolean includeHiddenSystemBars
    ) {
        int types = WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout();
        return includeHiddenSystemBars
                ? insets.getInsetsIgnoringVisibility(types)
                : insets.getInsets(types);
    }

    private void restoreShellInsetsAfterFullscreen() {
        if (shell == null) return;
        restoringPortraitFromFullscreen = true;
        boolean restored = restoreCachedPortraitInsets();
        if (!restored && Build.VERSION.SDK_INT >= 30) {
            WindowInsets current = shell.getRootWindowInsets();
            if (current != null) applyShellInsets(shell, current, true);
        }
        shell.requestApplyInsets();
    }

    private void exitChaosFullscreenChrome() {
        setChaosFullscreenChrome(false);
    }

    private void showLegacyContent() {
        ((GlassHeaderView) topBar).setGlassEnabled(false);
        exitChaosFullscreenChrome();
        if (navigationMotion != null) navigationMotion.setActivePage(MainPagerAdapter.PAGE_HOME);
        if (primaryPager != null) {
            primaryPager.setVisibility(View.GONE);
            LinearLayout.LayoutParams pp = (LinearLayout.LayoutParams) primaryPager.getLayoutParams();
            pp.weight = 0f;
            pp.height = 0;
            primaryPager.setLayoutParams(pp);
        }
        if (legacyContent != null) {
            legacyContent.setVisibility(View.VISIBLE);
            LinearLayout.LayoutParams old = (LinearLayout.LayoutParams) legacyContent.getLayoutParams();
            old.weight = 1f;
            old.height = 0;
            legacyContent.setLayoutParams(old);
        }
        updateShitTokCategoryStrip();
    }

    private void showSearch(String query) {
        showLegacyContent();
        screen = Screen.SEARCH;
        feedBaseUrl = repository.searchUrl(query);
        feedTitle = "Search: " + query;
        prepareFeed();
        loadFeed(false);
    }

    private void prepareFeed() {
        generation++;
        currentPage = 0;
        endReached = false;
        loading = false;
        headerTitle.setText(feedTitle);
        headerSubtitle.setText("Search results  •  " + viewModeLabel(currentViewMode()));
        applyFeedLayout();
        recycler.setAdapter(feedAdapter);
        feedAdapter.replace(new ArrayList<>());
        emptyView.setVisibility(View.GONE);
        progress.setVisibility(View.VISIBLE);
        recycler.scrollToPosition(0);
    }

    private void loadFeed(boolean append) {
        if (loading || endReached || !isLegacyFeedScreen()) return;
        loading = true;
        int requestPage = append ? currentPage + 1 : 1;
        String requestBase = feedBaseUrl;
        int requestGeneration = generation;
        if (!append && feedAdapter.getItemCount() == 0) progress.setVisibility(View.VISIBLE);

        io.execute(() -> {
            try {
                List<NativeContentItem> result = repository.fetchFeed(this, requestBase, requestPage);
                runOnUiThread(() -> {
                    if (requestGeneration != generation || !requestBase.equals(feedBaseUrl)) return;
                    loading = false;
                    progress.setVisibility(View.GONE);
                    swipeRefresh.setRefreshing(false);
                    if (append) feedAdapter.append(result); else feedAdapter.replace(result);
                    if (!result.isEmpty()) currentPage = requestPage;
                    if (result.isEmpty()) endReached = true;
                    emptyView.setVisibility(View.GONE);
                    if (feedAdapter.getItemCount() == 0) {
                        showNativeEmpty("This feed couldn't be rendered natively.\nTap to open the website fallback.");
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (requestGeneration != generation) return;
                    loading = false;
                    progress.setVisibility(View.GONE);
                    swipeRefresh.setRefreshing(false);
                    if (feedAdapter.getItemCount() == 0) {
                        showNativeEmpty("Couldn't load this feed.\nTap to open the website fallback.");
                    } else {
                        ZeroChillToast.makeText(this, "Couldn't load more right now.", ZeroChillToast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void refreshCurrentScreen() {
        if (!isLegacyFeedScreen()) return;
        generation++;
        currentPage = 0;
        endReached = false;
        loading = false;
        loadFeed(false);
    }

    private boolean isLegacyFeedScreen() {
        return screen == Screen.SEARCH && legacyContent != null && legacyContent.getVisibility() == View.VISIBLE;
    }

    private boolean isFeedScreen() {
        return isLegacyFeedScreen();
    }

    private void openNativeItem(NativeContentItem item) {
        openNativeItem(item, false);
    }

    private void openNativeItem(NativeContentItem item, boolean playbackIdent) {
        if (item == null || item.url.isEmpty()) return;
        progress.setVisibility(View.VISIBLE);
        final int requestGeneration = generation;
        io.execute(() -> {
            CrazyShitRepository.StreamInfo stream = null;
            try {
                stream = PlayableSourceRouter.resolve(this, item);
            } catch (Exception ignored) {
            }
            CrazyShitRepository.StreamInfo resolved = stream;
            runOnUiThread(() -> {
                if (requestGeneration != generation) return;
                progress.setVisibility(View.GONE);
                if (resolved != null && resolved.mediaUrl != null && !resolved.mediaUrl.isEmpty()) {
                    openVideoDetail(resolved, item, playbackIdent);
                } else {
                    ZeroChillToast.makeText(
                            this,
                            "Couldn't resolve this video natively right now.",
                            ZeroChillToast.LENGTH_SHORT
                    ).show();
                }
            });
        });
    }

    private void openVideoDetail(
            CrazyShitRepository.StreamInfo stream,
            NativeContentItem item,
            boolean playbackIdent
    ) {
        Intent intent = new Intent(this, VideoDetailActivity.class);
        intent.putExtra(PlayerActivity.EXTRA_MEDIA_URL, stream.mediaUrl);
        intent.putExtra(PlayerActivity.EXTRA_PAGE_URL, OnlyFapVideoMetadata.applies(item)
                ? item.url : stream.pageUrl);
        intent.putExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER, stream.requestReferer);
        if (playbackIdent) {
            intent.putExtra(VideoDetailActivity.EXTRA_PLAYBACK_IDENT, true);
        }
        intent.putExtra(VideoDetailActivity.EXTRA_SOURCE, EfuktRepository.isEfuktUrl(stream.pageUrl)
                ? "efukt" : FapelloRepository.isFapelloUrl(stream.pageUrl) ? "bunkr" : "crazyshit");
        intent.putExtra(PlayerActivity.EXTRA_TITLE,
                item != null && item.title != null && !item.title.trim().isEmpty()
                        ? item.title : stream.title);
        if (item != null) {
            OnlyFapVideoMetadata.put(intent, item);
            intent.putExtra(VideoDetailActivity.EXTRA_VIEWS, item.views);
            intent.putExtra(VideoDetailActivity.EXTRA_UPLOADER, item.uploader);
            intent.putExtra(VideoDetailActivity.EXTRA_COMMENTS, item.comments);
            if (item.imageUrl != null && !item.imageUrl.trim().isEmpty()) {
                intent.putExtra(VideoDetailActivity.EXTRA_POSTER_URL, item.imageUrl);
            }
        }
        try {
            intent.putExtra(PlayerActivity.EXTRA_USER_AGENT, WebSettings.getDefaultUserAgent(this));
        } catch (Exception ignored) {
        }
        try {
            String cookies = CookieManager.getInstance().getCookie(stream.mediaUrl);
            if ((cookies == null || cookies.isEmpty()) && stream.pageUrl != null) {
                cookies = CookieManager.getInstance().getCookie(stream.pageUrl);
            }
            if (cookies != null) intent.putExtra(PlayerActivity.EXTRA_COOKIES, cookies);
        } catch (Exception ignored) {
        }
        miniPlayer.stop();
        startActivityForResult(intent, PLAYER_REQUEST);
    }

    private void openFallback(String url) {
        Intent intent = new Intent(this, WebFallbackActivity.class);
        intent.putExtra(
                WebFallbackActivity.EXTRA_URL,
                url == null || url.isEmpty() ? CrazyShitRepository.HOME : url
        );
        startActivity(intent);
    }

    private void openComments(NativeContentItem item) {
        if (item == null || item.url == null || item.url.isEmpty()) return;
        SocialContentContextStore.remember(this, item);
        new InlineCommentsDialog(
                this,
                item.url,
                item.title,
                item.comments,
                null
        ).show();
    }

    private String viewPreferenceKey() {
        if (screen == Screen.SEARCH) return "native_view_search";
        return "native_view_home";
    }

    private int currentViewMode() {
        if (primaryPager != null && primaryPager.getVisibility() == View.VISIBLE && primaryPagerAdapter != null) {
            return primaryPagerAdapter.viewMode(currentPrimaryPage());
        }
        return getSharedPreferences("app_prefs", MODE_PRIVATE)
                .getInt(viewPreferenceKey(), NativeFeedAdapter.VIEW_LIST);
    }

    private String viewModeLabel(int mode) {
        if (mode == NativeFeedAdapter.VIEW_LIST) return "List";
        if (mode == NativeFeedAdapter.VIEW_GRID) return "Grid";
        if (mode == NativeFeedAdapter.VIEW_POSTERS) return "Posters";
        return "Cards";
    }

    private void applyFeedLayout() {
        int mode = currentViewMode();
        if (primaryPager != null && primaryPager.getVisibility() == View.VISIBLE && primaryPagerAdapter != null) {
            primaryPagerAdapter.setViewMode(currentPrimaryPage(), mode);
            return;
        }
        feedAdapter.setViewMode(mode);
        if (mode == NativeFeedAdapter.VIEW_GRID || mode == NativeFeedAdapter.VIEW_POSTERS) {
            recycler.setLayoutManager(new GridLayoutManager(this, 2));
        } else {
            recycler.setLayoutManager(new LinearLayoutManager(this));
        }
    }

    private void showViewStyleDialog() {
        if (!isFeedScreen()) {
            ZeroChillToast.makeText(this, "View styles apply to feeds.", ZeroChillToast.LENGTH_SHORT).show();
            return;
        }
        String[] choices = {"Cards", "List", "Grid", "Posters"};
        int selected = currentViewMode();
        AlertDialog dialog = new ZeroChillDialog.Builder(this)
                .setTitle("View style")
                .setSingleChoiceItems(choices, selected, null)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int checked = dialog.getListView().getCheckedItemPosition();
            if (checked < NativeFeedAdapter.VIEW_CARDS || checked > NativeFeedAdapter.VIEW_POSTERS) {
                checked = NativeFeedAdapter.VIEW_LIST;
            }
            if (primaryPager != null && primaryPager.getVisibility() == View.VISIBLE && primaryPagerAdapter != null) {
                primaryPagerAdapter.setViewMode(currentPrimaryPage(), checked);
            } else {
                getSharedPreferences("app_prefs", MODE_PRIVATE)
                        .edit()
                        .putInt(viewPreferenceKey(), checked)
                        .apply();
                feedAdapter.setViewMode(checked);
                applyFeedLayout();
            }
            headerSubtitle.setText("Home  •  " + viewModeLabel(checked));
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void showItemMenu(NativeContentItem item, View anchor) {
        if (!item.isVideo()) {
            ShitTokShareSheet.share(this, item, null, VideoActionSheet.section("ACTIONS",
                    VideoActionSheet.action(android.R.drawable.ic_menu_view, "Open", "", () -> openNativeItem(item)),
                    VideoActionSheet.action(R.drawable.ic_more_website, "Open source website", "", () -> openFallback(item.url))));
            return;
        }
        String saveTitle = FavoriteStore.contains(this, item.url)
                ? "Remove from Watch Later"
                : "Watch Later";
        ArrayList<VideoActionSheet.Action> actions = new ArrayList<>();
        if (item.isVideo() && item.url != null && !item.url.isEmpty()) {
            actions.add(VideoActionSheet.action(
                    R.drawable.ic_action_comments,
                    "Comments",
                    "Join the ZeroChill conversation",
                    () -> openComments(item)
            ));
        }
        actions.add(VideoActionSheet.action(
                R.drawable.ic_player_play,
                "Video details",
                "Open the ZEROCHILL player, actions, and related videos",
                () -> openNativeItem(item)
        ));
        actions.add(VideoActionSheet.action(
                R.drawable.ic_more_website,
                "Open source website",
                "Open the original video page",
                () -> openFallback(item.url)
        ));

        ShitTokShareSheet.share(
                this, item, null,
                VideoActionSheet.section(
                        "SAVE",
                        VideoActionSheet.action(
                                R.drawable.ic_action_download,
                                "Download",
                                "Save this video for offline playback",
                                () -> VideoDownloadStore.downloadPage(this, item)
                        ),
                        VideoActionSheet.action(
                                R.drawable.ic_more_library,
                                saveTitle,
                                "Keep this video in your library",
                                () -> toggleWatchLater(item)
                        )
                ),
                VideoActionSheet.section(
                        "ACTIONS",
                        actions.toArray(new VideoActionSheet.Action[0])
                )
        );
    }

    private void toggleWatchLater(NativeContentItem item) {
        LibrarySaveActions.toggleWatchLater(this, item, null);
    }

    private void showSearchDialog() {
        EditText input = new ZeroChillEditText(this);
        input.setHint("Search ZeroChill");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        int pad = dp(18);
        FrameLayout wrapper = new FrameLayout(this);
        wrapper.setPadding(pad, 0, pad, 0);
        wrapper.addView(input, new FrameLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new ZeroChillDialog.Builder(this)
                .setTitle("Search")
                .setView(wrapper)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Search", (d, which) -> {
                    String query = input.getText().toString().trim();
                    if (!query.isEmpty()) showSearch(query);
                })
                .create();
        dialog.setOnShowListener(d -> {
            input.requestFocus();
            if (dialog.getWindow() != null) {
                dialog.getWindow().setSoftInputMode(
                        android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                );
            }
        });
        dialog.show();
    }

    private void showMoreSheet() {
        LandscapeMoreDialog.show(this, null);
    }

    private void showMoreSheet(View anchor) {
        LandscapeMoreDialog.show(this, anchor);
    }

    private void dispatchLauncherShortcut() {
        Intent launchIntent = getIntent();
        String action = launchIntent == null ? null : launchIntent.getAction();
        if (!AppShortcuts.isShortcutAction(action)) return;
        if (launchIntent.getBooleanExtra(AppShortcuts.EXTRA_SHORTCUT_ROUTED, false)) return;

        launchIntent.putExtra(AppShortcuts.EXTRA_SHORTCUT_ROUTED, true);
        AppShortcuts.reportUsed(this, action);
        if (AppShortcuts.ACTION_CHAOS.equals(action)) {
            showPrimaryPage(MainPagerAdapter.PAGE_CHAOS);
            return;
        }
        if (AppShortcuts.ACTION_SEARCH.equals(action)) {
            overlayRoot.post(this::openContextualSearch);
            return;
        }

        int startTab = AppShortcuts.ACTION_WATCH_LATER.equals(action)
                ? FavoritesActivity.START_WATCH_LATER
                : FavoritesActivity.START_CONTINUE;
        Intent library = new Intent(this, FavoritesActivity.class);
        library.putExtra(FavoritesActivity.EXTRA_START_TAB, startTab);
        overlayRoot.post(() -> startActivityForResult(library, FAVORITES_REQUEST));
    }

    private void showNativeEmpty(String text) {
        emptyView.setText(text);
        emptyView.setVisibility(View.VISIBLE);
    }

    private void checkForUpdates(boolean manual) {
        if (appUpdater != null) appUpdater.check(manual);
    }

    private void configureBack() {
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    this::handleBackNavigation
            );
        }
    }

    private void handleBackNavigation() {
        if (bottomNavigation != null) bottomNavigation.endSquareDrag(true);
        if (tabReveal != null) tabReveal.cancel();
        if (searchPanel != null) { searchPanel.back(); return; }
        boolean hadLandscapePlayer = ownsChaosLandscapePlayer();
        if (screen == Screen.CHAOS && primaryPagerAdapter != null
                && primaryPagerAdapter.exitChaosFullscreenForBack()) {
            if (hadLandscapePlayer) onShitTokLandscapePlayerExited();
            return;
        }
        if (legacyContent != null && legacyContent.getVisibility() == View.VISIBLE) {
            showPrimaryPage(MainPagerAdapter.PAGE_CHAOS);
            return;
        }
        if (primaryPager != null && currentPrimaryPage() != MainPagerAdapter.PAGE_CHAOS) {
            showPrimaryPage(MainPagerAdapter.PAGE_CHAOS);
            return;
        }
        finish();
    }

    private void selectNavSilently(int id) {
        if (bottomNavigation == null || bottomNavigation.getSelectedItemId() == id) return;
        android.view.MenuItem item = bottomNavigation.getMenu().findItem(id);
        if (item != null) item.setChecked(true);
    }

    private java.util.concurrent.Future<?> libraryBadgeRead;
    private int libraryBadgeRevision;

    private void refreshLibraryUpdateIndicator() {
        if (bottomNavigation == null || isFinishing() || isDestroyed()) return;
        int revision = ++libraryBadgeRevision;
        String owner = ZeroChillSessionStore.currentUserId(this);
        if (libraryBadgeRead != null) libraryBadgeRead.cancel(false);
        // Counting groups decodes local notification/catalog data and can wait
        // for the history lock. Never put that work on a tab or Back dispatch.
        libraryBadgeRead = io.submit(() -> {
            int unread = UpdateInboxStore.unreadCount(getApplicationContext());
            runOnUiThread(() -> {
                if (revision != libraryBadgeRevision || isFinishing() || isDestroyed()
                        || !owner.equals(ZeroChillSessionStore.currentUserId(this))) return;
                applyLibraryUpdateIndicator(unread);
            });
        });
    }

    private void applyLibraryUpdateIndicator(int unread) {
        bottomNavigation.setLibraryUnread(unread > 0);
        if (unread <= 0) {
            bottomNavigation.removeBadge(NAV_LIBRARY);
            return;
        }

        BadgeDrawable badge = bottomNavigation.getOrCreateBadge(NAV_LIBRARY);
        badge.clearNumber();
        badge.setBadgeGravity(BadgeDrawable.TOP_END);
        badge.setBackgroundColor(AppearanceTheme.accent(this));
        badge.setVisible(true);
    }

    private void markLibraryUpdatesSeen() {
        // Visiting Library does not mean the user has read each social conversation.
        refreshLibraryUpdateIndicator();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        if (tabReveal != null) tabReveal.cancel();
        super.onConfigurationChanged(newConfig);
        // NativeMain owns uiMode changes; Android does not recreate it automatically.
        if (!AppearanceTheme.colorSignature(this).equals(appliedAppearanceColors)) {
            recreate();
            return;
        }
        if (primaryPagerAdapter != null) primaryPagerAdapter.onConfigurationChanged();
        if (newConfig.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
                && restoringPortraitFromFullscreen) {
            restoreCachedPortraitInsets();
            restoringPortraitFromFullscreen = false;
            if (shell != null) {
                shell.requestApplyInsets();
                shell.post(shell::requestApplyInsets);
            }
        }
        applyChaosFullscreenChrome();
    }

    @Override
    public void onBackPressed() {
        handleBackNavigation();
    }

    private void acceptDockPlayback(Intent data) {
        if (data == null || !AccessNoticeDialog.isAccepted(this)) return;
        // Search covers the dock. Reuse its private-mode-aware snapshot on the next open.
        if (searchPanel != null && !searchClosing) {
            minimizedSearch = new Bundle();
            minimizedSearchAccount = ZeroChillSessionStore.accountEpoch();
            minimizedSearchPage = currentPrimaryPage() == MainPagerAdapter.PAGE_CHAOS
                    ? DockPlayback.destination(data) : currentPrimaryPage();
            searchPanel.save(minimizedSearch);
            closeSearch();
        }
        if (currentPrimaryPage() == MainPagerAdapter.PAGE_CHAOS)
            showPrimaryPage(DockPlayback.destination(data));
        miniPlayer.start(data);
        if (downloadProgressStrip != null) downloadProgressStrip.syncChrome();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PLAYER_REQUEST) {
            if (resultCode == RESULT_OK && data != null &&
                    data.getBooleanExtra(PlayerActivity.EXTRA_MINIMIZED, false)) {
                acceptDockPlayback(DockPlayback.take(data));
                return;
            }
            if (data != null) {
                String fallback = data.getStringExtra(PlayerActivity.EXTRA_FALLBACK_PAGE);
                if (fallback != null && !fallback.isEmpty()) openFallback(fallback);
            }
            return;
        }

        if (requestCode == FAVORITES_REQUEST && resultCode == RESULT_OK && data != null) {
            String selected = data.getStringExtra(FavoritesActivity.EXTRA_SELECTED_URL);
            if (selected != null && !selected.isEmpty()) {
                NativeContentItem item = new NativeContentItem(
                        NativeContentItem.KIND_MEDIA,
                        data.getStringExtra(FavoritesActivity.EXTRA_SELECTED_TITLE) == null
                                ? "Saved video"
                                : data.getStringExtra(FavoritesActivity.EXTRA_SELECTED_TITLE),
                        selected,
                        "",
                        "",
                        "",
                        ""
                );
                if (primaryPagerAdapter != null && data.getIntExtra(
                        FavoritesActivity.EXTRA_SELECTED_TAB, -1)
                        == FavoritesActivity.START_WATCH_LATER) {
                    primaryPagerAdapter.openLibraryVideo(item);
                } else if (primaryPagerAdapter != null) {
                    primaryPagerAdapter.openLibraryHistory(item);
                } else {
                    openNativeItem(item);
                }
            }
        }
    }

    @Override public void onMiniDock(DockItem item) { liveDock.player(item); }

    @Override public Object onRetainNonConfigurationInstance() {
        if (miniPlayer == null || isFinishing()
                || AppearanceTheme.colorSignature(this).equals(appliedAppearanceColors)) return null;
        return miniPlayer.retainPlayback();
    }

    @Override
    public void reopenMiniPlayer(Intent intent) {
        startActivityForResult(intent, PLAYER_REQUEST);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        if (searchPanel != null) {
            Bundle searchState = new Bundle();
            searchState.putString("scope", isOnlyFapSearchContext() ? "bunkr" : "");
            searchPanel.save(searchState);
            state.putBundle("search_panel", searchState);
        }
        if (primaryPager != null) state.putInt("primary_page", currentPrimaryPage());
        if (primaryPagerAdapter != null) primaryPagerAdapter.saveState(state);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onPause() {
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.LIFECYCLE, ZeroChillDiagnostics.Event.APP_PAUSED, 1);
        if (bottomNavigation != null) bottomNavigation.endSquareDrag(true);
        if (tabReveal != null) tabReveal.cancel();
        foregroundForGuidance = false;
        if (liveDock != null) liveDock.pause();
        super.onPause();
        if (headerProfileAvatar != null) headerProfileAvatar.pause();
        if (overlayRoot != null) overlayRoot.removeCallbacks(ratingPromptCheck);
        if (miniPlayer != null) miniPlayer.onPause();
        if (primaryPagerAdapter != null) primaryPagerAdapter.onHostPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.LIFECYCLE, ZeroChillDiagnostics.Event.APP_RESUMED, 1);
        setShitTokSourceSelectorVisible(shitTokSourceSelectorVisible);
        if (shitTokCategoryStrip != null) shitTokCategoryStrip.refresh(false);
        // Rebuild native colors once after returning from Appearance, never per glass slider tick.
        // The existing adapter saves the selected page when the Activity is recreated.
        if (!AppearanceTheme.colorSignature(this).equals(appliedAppearanceColors)) {
            recreate();
            return;
        }
        if (headerProfileAvatar != null) headerProfileAvatar.resume();
        if (liveDock != null) liveDock.resume();
        if (miniPlayer != null) miniPlayer.onResume();
        if (searchPanel != null) searchPanel.resume();
        if (primaryPagerAdapter != null) {
            InterfaceStyle style = AppearanceTheme.interfaceStyle(this);
            boolean titles = AppearanceTheme.brandedTitles(this);
            if (style != appliedInterfaceStyle || titles != appliedBrandedTitles) {
                appliedBrandedTitles = titles;
                primaryPagerAdapter.setInterfaceStyle(style);
                appliedInterfaceStyle = style;
            }
            primaryPagerAdapter.onHostResume();
        }
        if (appUpdater != null) {
            appUpdater.onHostResume();
            appUpdater.offerDockUpdate();
        }
        if (currentPrimaryPage() == MainPagerAdapter.PAGE_LIBRARY) {
            markLibraryUpdatesSeen();
        } else {
            refreshLibraryUpdateIndicator();
        }
        ZeroChillMessageBadgeStore.refresh(this);
        applyChaosFullscreenChrome();
        scheduleRatingPromptCheck();
    }

    @Override
    protected void onDestroy() {
        if (liveDock != null) liveDock.close();
        if (searchPanel != null) searchPanel.close();
        if (headerProfileAvatar != null) headerProfileAvatar.close();
        if (miniPlayer != null) miniPlayer.stop();
        if (primaryPagerAdapter != null) primaryPagerAdapter.close();
        if (feedAdapter != null) feedAdapter.close();
        if (appUpdater != null) appUpdater.close();
        io.shutdownNow();
        super.onDestroy();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (screen == Screen.CHAOS && primaryPagerAdapter != null
                && primaryPagerAdapter.chaosFullscreenInputLocked()) {
            contentTouchCandidate = false;
            if (navigationMotion != null) navigationMotion.endGesture();
            return super.dispatchTouchEvent(event);
        }
        boolean finishGesture = false;
        if (navigationMotion != null && event != null) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                Rect contentBounds = new Rect();
                View activeContent = primaryPager != null &&
                        primaryPager.getVisibility() == View.VISIBLE ? primaryPager : legacyContent;
                contentTouchCandidate = activeContent != null &&
                        activeContent.getVisibility() == View.VISIBLE &&
                        activeContent.getGlobalVisibleRect(contentBounds) &&
                        contentBounds.contains((int) event.getRawX(), (int) event.getRawY());
                if (contentTouchCandidate && bottomNavigation != null
                        && bottomNavigation.downloadExtensionHeight() > 0
                        && bottomNavigation.isShown() && bottomNavigation.getAlpha() > .01f) {
                    Rect dockBounds = new Rect();
                    if (bottomNavigation.getGlobalVisibleRect(dockBounds)
                            && dockBounds.contains((int) event.getRawX(), (int) event.getRawY()))
                        contentTouchCandidate = false;
                }
                contentTouchPage = activeContent == primaryPager
                        ? currentPrimaryPage() : MainPagerAdapter.PAGE_HOME;
                contentDownX = event.getRawX();
                contentDownY = event.getRawY();
                navigationMotion.endGesture();
            } else if (action == MotionEvent.ACTION_MOVE && contentTouchCandidate) {
                float dx = event.getRawX() - contentDownX;
                float dy = event.getRawY() - contentDownY;
                int slop = ViewConfiguration.get(this).getScaledTouchSlop();
                if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx) * 1.25f) {
                    navigationMotion.beginGesture(contentTouchPage);
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                contentTouchCandidate = false;
                finishGesture = true;
            }
        }
        boolean handled = super.dispatchTouchEvent(event);
        if (finishGesture) navigationMotion.endGesture();
        return handled;
    }

    private void haptic(View view) {
        if (view == null) return;
        if (!getSharedPreferences("app_prefs", MODE_PRIVATE)
                .getBoolean("haptics_enabled", true)) return;
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
