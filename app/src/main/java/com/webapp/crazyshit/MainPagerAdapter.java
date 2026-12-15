package com.webapp.crazyshit;

import android.app.Activity;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Keeps dormant Home compatibility plus Shows, ShitTok, OnlyFap and Library alive for paging.
 * Chaos itself owns a nested vertical ViewPager2 for Shorts/Reels-style playback.
 */
public final class MainPagerAdapter extends RecyclerView.Adapter<MainPagerAdapter.Holder> {
    public static final int PAGE_HOME = 0;
    public static final int PAGE_SERIES = 1;
    public static final int PAGE_CHAOS = 2;
    /** Stable slot 3 is preserved for upgrades; it hosts the public OnlyFap tab. */
    public static final int PAGE_ONLYFAP = 3;
    public static final int PAGE_LIBRARY = 4;
    @Deprecated public static final int PAGE_CATEGORIES = PAGE_ONLYFAP;
    public static final int PAGE_COUNT = 4;
    private static final int PAGE_ARRAY_COUNT = 4;
    private static final int SERIES_SOURCE_CRAZYSHIT = 0;
    private static final int SERIES_SOURCE_EFUKT = 1;
    private static final int SERIES_SOURCE_CATEGORIES = 3;
    private static final int SERIES_SOURCE_HUB = 4;
    private static final String PREF_SERIES_SOURCE = "native_series_source";

    public interface Host {
        default void onShitTokSourceSelectorVisibilityChanged(boolean visible) { }

        void onOpenItem(NativeContentItem item);

        default void onOpenItemWithPlaybackIdent(NativeContentItem item) {
            onOpenItem(item);
        }

        void onLongPressItem(NativeContentItem item, View anchor);
        void onOpenComments(NativeContentItem item);

        default void onSearch(View anchor) {}

        default void onOpenMore() {
        }

        default void onOpenMore(View anchor) {
            onOpenMore();
        }

        default void onChaosClearDisplayChanged(boolean clear) {
        }

        default void onChaosTemporaryPinchChanged(boolean pinching) {
        }

        default void onNavigationScroll(int sourcePage, int dy, boolean atTop, boolean userDriven) {
        }

        default void onPrimarySettled(int page) {
        }
    }

    private enum PageKind {
        FEED,
        SERIES,
        CATEGORIES,
        ONLYFAP
    }

    private final Activity activity;
    private final Host host;
    private HomeSourceRepository homeRepository = new HomeSourceRepository();
    private final CrazyShitRepository repository = new CrazyShitRepository();
    private final BrowseRepository browseRepository = new BrowseRepository();
    private final EfuktRepository efuktRepository = new EfuktRepository();
    private final WebVideoSourceRepository webVideoRepository = new WebVideoSourceRepository();
    private final BaddieHubRepository baddieHubRepository = new BaddieHubRepository();
    private final XMegaDriveRepository xMegaDriveRepository = new XMegaDriveRepository();
    private final BunkrRepository bunkrRepository = new BunkrRepository();
    private final FapzoneCreatorRepository fapzoneCreatorRepository =
            new FapzoneCreatorRepository();
    private ContentPreference onlyFapPreference;
    private final BrowseArtworkResolver browseArtworkResolver;
    private final ExecutorService io = Executors.newFixedThreadPool(5);
    private final ExecutorService baddieHubIo = Executors.newSingleThreadExecutor();
    private final ExecutorService xMegaDriveIo = Executors.newSingleThreadExecutor();
    private final Page[] pages = new Page[PAGE_ARRAY_COUNT];
    private final ChaosFeedView chaosView;
    private final LibraryHubView libraryView;
    private int primaryPage = -1;
    private boolean hostResumed = true;
    private boolean searchOpen;
    private boolean primarySettled;
    private final PrimaryTabWorkQueue primaryWork;

    public MainPagerAdapter(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
        primaryWork = new PrimaryTabWorkQueue(activity.getWindow().getDecorView());
        long stageAt = android.os.SystemClock.elapsedRealtime();
        this.browseArtworkResolver = new BrowseArtworkResolver(activity);
        AppPerformance.startupCost("artwork_resolver", stageAt);
        setHasStableIds(true);

        stageAt = android.os.SystemClock.elapsedRealtime();
        pages[PAGE_HOME] = buildFeedPage(PAGE_HOME, "native_view_home", CrazyShitRepository.HOME);
        AppPerformance.startupCost("home_shell", stageAt);
        stageAt = android.os.SystemClock.elapsedRealtime();
        pages[PAGE_SERIES] = buildBrowsePage(PAGE_SERIES, PageKind.SERIES);
        AppPerformance.startupCost("shows_shell", stageAt);
        stageAt = android.os.SystemClock.elapsedRealtime();
        pages[PAGE_ONLYFAP] = buildBrowsePage(PAGE_ONLYFAP, PageKind.ONLYFAP);
        AppPerformance.startupCost("onlyfap_shell", stageAt);
        stageAt = android.os.SystemClock.elapsedRealtime();

        chaosView = new ChaosFeedView(activity, new ChaosFeedView.Host() {
            @Override
            public void openDetails(NativeContentItem item) {
                host.onOpenItem(item);
            }

            @Override
            public void onClearDisplayChanged(boolean clear) {
                host.onChaosClearDisplayChanged(clear);
            }

            @Override
            public void onSourceSelectorVisibilityChanged(boolean visible) {
                host.onShitTokSourceSelectorVisibilityChanged(visible);
            }

            @Override
            public void onTemporaryPinchChanged(boolean pinching) {
                host.onChaosTemporaryPinchChanged(pinching);
            }

            @Override
            public void onVerticalPageChanged(int direction, boolean atTop, boolean userDriven) {
                host.onNavigationScroll(PAGE_CHAOS, direction * dp(24), atTop, userDriven);
            }
        });
        AppPerformance.startupCost("shittok_shell", stageAt);
        chaosView.getViewTreeObserver().addOnDrawListener(
                new android.view.ViewTreeObserver.OnDrawListener() {
                    private boolean recorded;
                    @Override public void onDraw() {
                        if (recorded || !chaosView.isShown()) return;
                        recorded = true;
                        AppPerformance.startup("shell");
                        chaosView.post(() -> chaosView.getViewTreeObserver().removeOnDrawListener(this));
                    }
                });
        chaosView.setActive(false);
        stageAt = android.os.SystemClock.elapsedRealtime();
        libraryView = new LibraryHubView(activity, new LibraryHubView.Listener() {
            @Override
            public void onOpenWatchLater(NativeContentItem item) {
                openLibraryVideo(item);
            }

            @Override
            public void onOpenHistory(PlaybackHistoryStore.Item item) {
                openLibraryHistoryItem(item);
            }

            @Override
            public void onOpenCreator(CreatorCatalog.FavoriteGroup group, View anchor) {
                openFavoriteCreator(group, anchor);
            }
        }, true);
        AppPerformance.startupCost("library_shell", stageAt);
        libraryView.setWorkScheduler((key, task) -> primaryWork.submit(PAGE_LIBRARY, key, task));
        pages[PAGE_ONLYFAP].onlyFapHub.setWorkScheduler(
                (key, task) -> primaryWork.submit(PAGE_ONLYFAP, key, task));
        libraryView.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) ->
                host.onNavigationScroll(PAGE_LIBRARY, scrollY - oldScrollY, scrollY <= dp(4), true));

    }

    public String titleFor(int position) {
        if (position == PAGE_SERIES) return "Shows";
        if (position == PAGE_ONLYFAP) return "OnlyFap";
        if (position == PAGE_LIBRARY) return "Library";
        if (position == PAGE_CHAOS) return "ShitTok";
        return "Home";
    }

    void bindShitTokCategoryStrip(ShitTokCategoryStrip strip) {
        chaosView.bindCategoryStrip(strip);
    }

    public int viewMode(int position) {
        if (position == PAGE_CHAOS) return NativeFeedAdapter.VIEW_CARDS;
        Page page = pageAt(position);
        if (page == null) return NativeFeedAdapter.VIEW_LIST;
        if (page.kind != PageKind.FEED) return NativeFeedAdapter.VIEW_GRID;
        return page.viewMode;
    }

    public void setViewMode(int position, int mode) {
        if (position == PAGE_CHAOS || position == PAGE_LIBRARY) return;
        Page page = pageAt(position);
        if (page == null || page.kind != PageKind.FEED) return;

        int safe = mode;
        if (safe < NativeFeedAdapter.VIEW_CARDS || safe > NativeFeedAdapter.VIEW_POSTERS) {
            safe = NativeFeedAdapter.VIEW_LIST;
        }
        page.viewMode = safe;
        activity.getSharedPreferences("app_prefs", Activity.MODE_PRIVATE)
                .edit()
                .putInt(page.preferenceKey, safe)
                .apply();
        applyFeedLayout(page);
    }

    public void refresh(int position) {
        if (position == PAGE_CHAOS) {
            chaosView.refresh();
            return;
        }
        if (position == PAGE_LIBRARY) return;
        Page page = pageAt(position);
        if (page == null) return;
        page.generation++;
        if (page.loadTask != null) page.loadTask.cancel(true);
        cancelShowsHubTasks(page);
        cancelOnlyFapHubTasks(page);
        if (page.kind == PageKind.SERIES &&
                page.seriesSource == SERIES_SOURCE_HUB &&
                page.showsHub != null) {
            page.showsHub.clear();
        }
        if (page.kind == PageKind.ONLYFAP && page.onlyFapHub != null) {
            page.onlyFapHub.preparePreference(ContentPreference.getOnlyFap(activity));
            page.onlyFapHub.clear();
            page.currentPage = 0;
            page.endReached = false;
            page.loading = false;
            loadOnlyFapHub(page);
            return;
        }
        page.empty.setVisibility(View.GONE);
        page.currentPage = 0;
        page.displayHomeSource = 0;
        page.endReached = false;
        page.loading = false;
        load(page, false);
    }

    void onPrimaryRequested(int position) {
        if (position == PAGE_ONLYFAP && primaryPage != PAGE_ONLYFAP)
            pages[PAGE_ONLYFAP].onlyFapHub.onOpenRequested();
    }

    public void setPrimaryActive(int position) {
        if (primaryPage == position) return;
        primaryPage = position;
        if (position == PAGE_ONLYFAP) pages[PAGE_ONLYFAP].onlyFapHub.onOpenRequested();
        else pages[PAGE_ONLYFAP].onlyFapHub.onOpenCancelled();
        if (position != PAGE_CHAOS) ChaosStartupPreloader.stopPreparation();
        primaryWork.select(position);
        // Playback/audio ownership still changes immediately through the approved path.
        chaosView.setActive(position == PAGE_CHAOS);
        deactivateHubs();
        schedulePrimaryRefresh();
    }

    public void onPrimaryMotionChanged(boolean settled) {
        if (primarySettled == settled) return;
        primarySettled = settled;
        primaryWork.setSettled(settled);
        if (!settled) deactivateHubs();
        else schedulePrimaryRefresh();
    }

    private void deactivateHubs() {
        libraryView.setSocialActive(false);
        pages[PAGE_SERIES].showsHub.setActive(false);
        pages[PAGE_ONLYFAP].onlyFapHub.setActive(false);
    }

    private void schedulePrimaryRefresh() {
        final int position = primaryPage;
        primaryWork.submit(position, "activation", () -> {
            if (!hostResumed || searchOpen || activity.isFinishing() || activity.isDestroyed()) return;
            host.onPrimarySettled(position);
            if (position == PAGE_LIBRARY) {
                libraryView.setSocialActive(true);
            } else if (position == PAGE_SERIES) {
                pages[PAGE_SERIES].showsHub.refreshContinueWatching();
            } else if (position == PAGE_ONLYFAP) {
                if (onlyFapPreference != ContentPreference.getOnlyFap(activity)) refresh(PAGE_ONLYFAP);
                pages[PAGE_ONLYFAP].onlyFapHub.setActive(true);
            }
            if (position == PAGE_CHAOS || position == PAGE_LIBRARY) return;
            Page page = pageAt(position);
            if (page == null) return;
            if (page.kind == PageKind.ONLYFAP && OnlyFapRefreshPolicy.shouldRefresh(
                    page.onlyFapLastLoadedElapsedMs,
                    android.os.SystemClock.elapsedRealtime(), page.loading)) {
                // Keep the existing hero and shelves while stale listings refresh.
                page.generation++;
                loadOnlyFapHub(page);
            } else if (page.itemCount() == 0 && !page.loading && !page.endReached) {
                load(page, false);
            }
            if (position == PAGE_SERIES) page.showsHub.setActive(true);
        });
    }

    public void onHostResume() {
        hostResumed = true;
        if (primaryPage == PAGE_ONLYFAP) pages[PAGE_ONLYFAP].onlyFapHub.onOpenRequested();
        chaosView.onHostResume();
        if (searchOpen) { suspendPrimaryWork(); return; }
        primaryWork.setResumed(true);
        schedulePrimaryRefresh();
    }

    public void saveState(android.os.Bundle out) {
        if (out == null) return;
        Page shows = pageAt(PAGE_SERIES);
        if (shows != null && shows.showsHub != null) {
            android.os.Bundle showsState = new android.os.Bundle();
            shows.showsHub.saveState(showsState);
            out.putBundle("shows_hub_state", showsState);
        }

        Page onlyFap = pageAt(PAGE_ONLYFAP);
        if (onlyFap != null && onlyFap.onlyFapHub != null) {
            android.os.Bundle onlyFapState = new android.os.Bundle();
            onlyFap.onlyFapHub.saveState(onlyFapState);
            out.putBundle("onlyfap_hub_state", onlyFapState);
        }
    }

    public void restoreState(android.os.Bundle state) {
        if (state == null) return;
        Page shows = pageAt(PAGE_SERIES);
        if (shows != null && shows.showsHub != null) {
            shows.showsHub.restoreState(state.getBundle("shows_hub_state"));
        }
        Page onlyFap = pageAt(PAGE_ONLYFAP);
        if (onlyFap != null && onlyFap.onlyFapHub != null) {
            onlyFap.onlyFapHub.restoreState(state.getBundle("onlyfap_hub_state"));
        }
    }

    public void onHostPause() {
        pauseHost();
    }

    public void onSearchOpened() {
        searchOpen = true;
        suspendPrimaryWork();
        chaosView.onSearchOpened();
    }

    public void onSearchClosed() {
        searchOpen = false;
        chaosView.onSearchClosed();
        // A closing animation can finish after Activity.onPause.
        if (!hostResumed) return;
        primaryWork.setResumed(true);
        schedulePrimaryRefresh();
    }

    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    private void pauseHost() {
        hostResumed = false;
        suspendPrimaryWork();
        chaosView.onHostPause();
    }

    /** Search can suspend hub work without changing the Activity/player lifecycle. */
    private void suspendPrimaryWork() {
        pages[PAGE_ONLYFAP].onlyFapHub.onOpenCancelled();
        primaryWork.setResumed(false);
        deactivateHubs();
        Page profilePage = pageAt(PAGE_ONLYFAP);
        if (profilePage != null && profilePage.onlyFapHub != null) profilePage.onlyFapHub.setProfileActive(false);
        libraryView.setSocialActive(false);
    }

    public void onConfigurationChanged() {
        chaosView.onConfigurationChanged();
    }

    boolean chaosLandscapePlayerVisible() {
        return chaosView.landscapePlayerVisible();
    }

    boolean chaosFullscreenInputLocked() {
        return chaosView.fullscreenInputLocked();
    }

    public boolean exitChaosFullscreenForBack() {
        return chaosView.exitSensorFullscreenForBack();
    }

    public void close() {
        primaryWork.close();
        chaosView.close();
        libraryView.close();
        browseArtworkResolver.close();
        for (Page page : pages) {
            if (page == null) continue;
            page.generation++;
            if (page.loadTask != null) page.loadTask.cancel(true);
            cancelShowsHubTasks(page);
            cancelOnlyFapHubTasks(page);
            if (page.showsHub != null) page.showsHub.closeCategoryLoader();
            if (page.onlyFapHub != null) page.onlyFapHub.close();
            if (page.browseAdapter != null) page.browseAdapter.close();
            if (page.feedAdapter != null) page.feedAdapter.close();
        }
        io.shutdownNow();
        baddieHubIo.shutdownNow();
        xMegaDriveIo.shutdownNow();
    }

    static int pagerPositionForPage(int page) {
        if (page == PAGE_SERIES) return 0;
        if (page == PAGE_CHAOS) return 1;
        if (page == PAGE_ONLYFAP) return 2;
        if (page == PAGE_LIBRARY) return 3;
        return -1;
    }

    static int pageForPagerPosition(int position) {
        if (position == 0) return PAGE_SERIES;
        if (position == 1) return PAGE_CHAOS;
        if (position == 2) return PAGE_ONLYFAP;
        if (position == 3) return PAGE_LIBRARY;
        return PAGE_CHAOS;
    }

    static boolean isPrimaryPage(int page) {
        return pagerPositionForPage(page) >= 0;
    }

    @Override
    public long getItemId(int position) {
        return 10_000L + pageForPagerPosition(position);
    }

    @Override
    public int getItemCount() {
        return PAGE_COUNT;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        FrameLayout container = new PrimaryTabReveal.Page(parent.getContext());
        container.setBackgroundColor(ZeroChillUi.background(activity));
        container.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
        return new Holder(container);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        int pageIndex = pageForPagerPosition(position);
        View pageView;
        if (pageIndex == PAGE_CHAOS) {
            pageView = chaosView;
        } else if (pageIndex == PAGE_LIBRARY) {
            pageView = libraryView;
        } else {
            Page page = pageAt(pageIndex);
            if (page == null) return;
            pageView = page.root;
        }
        if (pageView.getParent() instanceof ViewGroup) {
            ((ViewGroup) pageView.getParent()).removeView(pageView);
        }
        holder.container.setClipChildren(pageIndex == PAGE_ONLYFAP);
        holder.container.setClipToPadding(pageIndex == PAGE_ONLYFAP);
        if (pageIndex == PAGE_SERIES) ((ViewGroup) pageView).setClipChildren(false);
        holder.container.removeAllViews();
        FrameLayout.LayoutParams pageParams = new FrameLayout.LayoutParams(-1, -1);
        if (pageIndex == PAGE_LIBRARY) {
            int header = ZeroChillUi.dimension(activity, R.dimen.zc_top_bar_height);
            pageParams.topMargin = -header;
            pageView.setPadding(0, header, 0, 0);
        }
        holder.container.addView(pageView, pageParams);
    }

    private Page buildFeedPage(int index, String prefKey, String baseUrl) {
        Page page = createPageShell(index, PageKind.FEED, prefKey, baseUrl);
        page.feedAdapter = new NativeFeedAdapter(activity, new NativeFeedAdapter.Listener() {
            @Override
            public void onOpen(NativeContentItem item) {
                if (item == null || item.isSection()) return;
                host.onOpenItem(item);
            }

            @Override
            public void onLongPress(NativeContentItem item, View anchor) {
                if (item == null || item.isSection()) return;
                host.onLongPressItem(item, anchor);
            }

            @Override
            public void onComments(NativeContentItem item) {
                if (item == null || item.isSection()) return;
                host.onOpenComments(item);
            }
        }, true);
        page.recycler.setAdapter(page.feedAdapter);
        android.content.SharedPreferences homePrefs =
                activity.getSharedPreferences("app_prefs", Activity.MODE_PRIVATE);
        int savedHomeSource = homePrefs.getInt("home_source", 1);
        page.homeSource = savedHomeSource >= 1 && savedHomeSource <= 3 ? savedHomeSource : 1;
        if (savedHomeSource != page.homeSource) {
            homePrefs.edit().putInt("home_source", page.homeSource).apply();
        }
        android.widget.HorizontalScrollView scroll = new android.widget.HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        scroll.setBackground(ZeroChillUi.sourceRailGlass(activity));
        scroll.setElevation(ZeroChillUi.dimension(activity, R.dimen.zc_elevation_low));
        LinearLayout sources = new LinearLayout(activity);
        sources.setClipChildren(false);
        sources.setClipToPadding(false);
        sources.setGravity(Gravity.CENTER_VERTICAL);
        sources.setPadding(dp(12), dp(6), dp(12), dp(6));
        String[] names = {"CrazyShit", "EFukt", "Kaotic"};
        int[] sourceIds = {1, 2, 3};
        for (int chipIndex = 0; chipIndex < names.length; chipIndex++) {
            final int selected = sourceIds[chipIndex];
            TextView chip = BrowseUi.action(activity, names[chipIndex], names[chipIndex] + " Home feed", v -> {
                if (page.homeSource == selected) {
                    if (!page.loading && page.itemCount() == 0) refresh(page.index);
                    return;
                }
                page.homeSource = selected;
                page.displayHomeSource = 0;
                homePrefs.edit().putInt("home_source", selected).apply();
                styleHomeSources(page);
                page.feedAdapter.replace(java.util.Collections.emptyList());
                page.recycler.scrollToPosition(0);
                refresh(page.index);
            });
            chip.setTextSize(13);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(48));
            params.setMarginEnd(dp(6));
            sources.addView(chip, params);
            page.homeChips.add(chip);
        }
        scroll.addView(sources);
        page.recycler.setPadding(0, dp(65), 0, dp(18));
        FrameLayout.LayoutParams sourceParams = new FrameLayout.LayoutParams(-1, dp(56));
        sourceParams.setMargins(dp(8), dp(2), dp(8), dp(2));
        page.root.addView(scroll, sourceParams);
        ((FrostedOverlayLayout) page.root).setFrostedOverlay(scroll);
        FrameLayout.LayoutParams emptyParams = (FrameLayout.LayoutParams) page.empty.getLayoutParams();
        emptyParams.topMargin = dp(60);
        page.empty.setLayoutParams(emptyParams);
        page.empty.setOnClickListener(v -> refresh(page.index));
        page.empty.setContentDescription("Retry Home feed");
        styleHomeSources(page);
        page.viewMode = activity.getSharedPreferences("app_prefs", Activity.MODE_PRIVATE)
                .getInt(prefKey, NativeFeedAdapter.VIEW_CARDS);
        if (page.viewMode < NativeFeedAdapter.VIEW_CARDS || page.viewMode > NativeFeedAdapter.VIEW_POSTERS) {
            page.viewMode = NativeFeedAdapter.VIEW_LIST;
        }
        applyFeedLayout(page);

        page.recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView view, int dx, int dy) {
                RecyclerView.LayoutManager manager = view.getLayoutManager();
                if (!(manager instanceof LinearLayoutManager)) return;
                LinearLayoutManager positionManager = (LinearLayoutManager) manager;
                host.onNavigationScroll(
                        page.index,
                        dy,
                        positionManager.findFirstCompletelyVisibleItemPosition() <= 0 &&
                                !view.canScrollVertically(-1),
                        true
                );
                LinearLayoutManager lm = (LinearLayoutManager) manager;
                int first = lm.findFirstVisibleItemPosition();
                int last = lm.findLastVisibleItemPosition();
                page.feedAdapter.preloadVisible(first, last);
                if (dy > 0 && !page.loading && !page.endReached &&
                        last >= Math.max(0, page.feedAdapter.getItemCount() - 5)) {
                    load(page, true);
                }
            }
        });
        return page;
    }

    private void openBrowseItem(NativeContentItem item) { openBrowseItem(item, null); }

    private void openBrowseItem(NativeContentItem item, View anchor) {
        if (item == null) return;
        if (item.isCreator()) {
            CreatorGalleryTransition.start(activity,
                    NativeFeedBrowserActivity.createCreatorGallery(activity, item), anchor, item);
            return;
        }
        if (item.url == null || item.url.isEmpty()) return;
        String source = BunkrRepository.isAlbumUrl(item.url)
                ? NativeFeedBrowserActivity.SOURCE_BUNKR
                : EfuktRepository.isEfuktUrl(item.url)
                ? NativeFeedBrowserActivity.SOURCE_EFUKT
                : NativeFeedBrowserActivity.SOURCE_CRAZYSHIT;
        activity.startActivity(NativeFeedBrowserActivity.create(
                activity,
                item.title,
                item.url,
                false,
                source
        ));
    }

    private void openFavoriteCreator(CreatorCatalog.FavoriteGroup group) { openFavoriteCreator(group, null); }

    private void openFavoriteCreator(CreatorCatalog.FavoriteGroup group, View anchor) {
        if (group == null || group.item == null) return;
        CreatorGallerySpec spec = CreatorGallerySpec.from(group);
        CreatorGalleryPreloader.warm(
                activity,
                spec,
                CreatorGalleryPreloader.PRIORITY_HIGH
        );
        String sessionId = CreatorGalleryPreloader.sessionId(activity, spec.sessionKey);
        if (sessionId.isEmpty() && spec.grouped) {
            sessionId = CreatorGalleryPreloader.composeInMemoryMergedSession(activity, spec);
        }
        CreatorGalleryTransition.start(activity,
                NativeFeedBrowserActivity.createCreatorGallery(activity, spec, sessionId), anchor, group.item);
    }

    private void openShowDetails(NativeContentItem item) {
        if (item == null || item.url == null || item.url.isEmpty()) return;
        String source = WebVideoSourceRepository.isKaoticUrl(item.url)
                ? NativeFeedBrowserActivity.SOURCE_KAOTIC
                : BaddieHubRepository.isBaddieHubUrl(item.url)
                ? NativeFeedBrowserActivity.SOURCE_BADDIEHUB
                : XMegaDriveRepository.isXMegaDriveUrl(item.url)
                ? NativeFeedBrowserActivity.SOURCE_XMEGADRIVE
                : EfuktRepository.isEfuktUrl(item.url)
                ? NativeFeedBrowserActivity.SOURCE_EFUKT
                : NativeFeedBrowserActivity.SOURCE_CRAZYSHIT;
        activity.startActivity(NativeFeedBrowserActivity.createShowDetails(
                activity,
                item,
                source
        ));
    }

    void openLibraryVideo(NativeContentItem item) {
        dispatchLibrary(item, -1L, false, false);
    }

    void openLibraryHistory(NativeContentItem item) {
        dispatchLibrary(item, -1L, false, true);
    }

    void openLibraryHistoryItem(PlaybackHistoryStore.Item history) {
        if (history == null || history.pageUrl == null || history.pageUrl.trim().isEmpty()) return;
        NativeContentItem content = history.content != null ? history.content
                : OnlyFapVideoMetadata.basic(history.title, history.pageUrl, history.posterUrl);
        if ((content.imageUrl == null || content.imageUrl.isEmpty())
                && history.posterUrl != null && !history.posterUrl.isEmpty()) {
            content = content.merge(OnlyFapVideoMetadata.basic(
                    history.title, history.pageUrl, history.posterUrl));
        }
        dispatchLibrary(content, history.complete ? 0L : history.positionMs, true, true);
    }

    private void dispatchLibrary(NativeContentItem raw, long knownPosition, boolean positionKnown,
            boolean forceResume) {
        if (raw == null || raw.url == null || raw.url.trim().isEmpty()) return;
        io.execute(() -> {
            NativeContentItem item = LibraryPlayback.recover(activity, raw);
            LibraryPlayback.Route route = LibraryPlayback.route(item);
            long start = positionKnown ? knownPosition : -1L;
            if (!positionKnown && (forceResume || route != LibraryPlayback.Route.SHOWS)) {
                start = LibraryPlayback.resumePosition(activity, item.url);
            }
            long position = start;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                presentLibrary(item, position);
            });
        });
    }

    private void presentLibrary(NativeContentItem item, long start) {
        if (item == null) return;
        switch (LibraryPlayback.route(item)) {
            case SHOWS:
                if (start >= 0L) openShowsResume(libraryHistory(item, start), false);
                else openShowsVideo(item, false);
                return;
            default:
                LibraryPlayback.open(activity, item, start);
        }
    }

    private PlaybackHistoryStore.Item libraryHistory(NativeContentItem item, long start) {
        boolean complete = start == 0L;
        return new PlaybackHistoryStore.Item(
                item.title, item.url, item.imageUrl, Math.max(0L, start), 0L, 0L, complete, true, item);
    }

    private List<NativeContentItem> showsWatchItems(NativeContentItem selected) {
        java.util.ArrayList<NativeContentItem> items = new java.util.ArrayList<>();
        // Keep selected metadata even when this launch came from Library/history.
        if (selected != null) items.add(selected);
        for (Page page : pages) {
            if (page != null && page.showsHub != null) items.addAll(page.showsHub.watchItems());
        }
        return items;
    }

    private void openShowsVideo(NativeContentItem item) {
        openShowsVideo(item, true, null);
    }

    private void openShowsVideo(
            NativeContentItem item,
            boolean manualLandscapeFullscreen
    ) {
        openShowsVideo(item, manualLandscapeFullscreen, null);
    }

    private void openShowsVideo(
            NativeContentItem item,
            boolean manualLandscapeFullscreen,
            android.view.View sourceView
    ) {
        openShowsVideo(item, manualLandscapeFullscreen, sourceView, -1L, false);
    }

    private void openShowsVideo(
            NativeContentItem item,
            boolean manualLandscapeFullscreen,
            android.view.View sourceView,
            long startPosition,
            boolean suppressRelated
    ) {
        if (item == null || !item.isVideo() || item.url == null || item.url.trim().isEmpty()) {
            return;
        }

        final List<NativeContentItem> watchItems = showsWatchItems(item);
        if (manualLandscapeFullscreen) {
            launchDeferredShowsVideo(item, watchItems, -1L, sourceView, false);
            return;
        }
        io.execute(() -> {
            NativeContentItem libraryContent = OnlyFapVideoMetadata.restore(activity, item);
            CrazyShitRepository.StreamInfo stream = null;
            Exception resolveError = null;
            try {
                stream = PlayableSourceRouter.resolve(activity, item);
            } catch (Exception error) {
                resolveError = error;
            }
            CrazyShitRepository.StreamInfo resolved = stream;
            Throwable failure = resolveError;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (resolved == null || resolved.mediaUrl == null || resolved.mediaUrl.isEmpty()) {
                    if (BunkrMaintenanceUi.showIfConfirmed(activity, item.url, failure,
                            () -> openShowsVideo(item, manualLandscapeFullscreen, sourceView,
                                    startPosition, suppressRelated))) return;
                    ZeroChillToast.makeText(
                            activity,
                            "Couldn't resolve this video natively right now.",
                            ZeroChillToast.LENGTH_SHORT
                    ).show();
                    return;
                }

                String resolvedPage = resolved.pageUrl == null || resolved.pageUrl.isEmpty()
                        ? item.url
                        : resolved.pageUrl;
                String source = WebVideoSourceRepository.isKaoticUrl(resolvedPage)
                        ? NativeFeedBrowserActivity.SOURCE_KAOTIC
                        : BaddieHubRepository.isBaddieHubUrl(resolvedPage)
                        ? NativeFeedBrowserActivity.SOURCE_BADDIEHUB
                        : XMegaDriveRepository.isXMegaDriveUrl(resolvedPage)
                        ? NativeFeedBrowserActivity.SOURCE_XMEGADRIVE
                        : EfuktRepository.isEfuktUrl(resolvedPage)
                        ? NativeFeedBrowserActivity.SOURCE_EFUKT
                        : NativeFeedBrowserActivity.SOURCE_CRAZYSHIT;

                android.content.Intent intent =
                        new android.content.Intent(activity, VideoDetailActivity.class);
                intent.putExtra(PlayerActivity.EXTRA_MEDIA_URL, resolved.mediaUrl);
                // Keep the selected item's identity stable across resolver redirects.
                intent.putExtra(PlayerActivity.EXTRA_PAGE_URL, item.url);
                intent.putExtra(PlayerActivity.EXTRA_TITLE, item.title);
                intent.putExtra(VideoDetailActivity.EXTRA_VIEWS, item.views);
                intent.putExtra(VideoDetailActivity.EXTRA_UPLOADER, item.uploader);
                intent.putExtra(VideoDetailActivity.EXTRA_COMMENTS, item.comments);
                intent.putExtra(VideoDetailActivity.EXTRA_SOURCE, source);
                OnlyFapVideoMetadata.put(intent, libraryContent);
                if (startPosition >= 0L) {
                    intent.putExtra(PlayerActivity.EXTRA_START_POSITION, startPosition);
                }
                if (suppressRelated) {
                    intent.putExtra(VideoDetailActivity.EXTRA_SUPPRESS_RELATED, true);
                } else if (!OnlyFapVideoMetadata.applies(libraryContent)) {
                    ShowsWatchSession.attach(intent, watchItems, false, "Shows");
                }
                if (manualLandscapeFullscreen) {
                    ShowsPlaybackOrientationPolicy.requireManualLandscapeFullscreen(intent);
                }
                intent.putExtra(
                        VideoDetailActivity.EXTRA_MEDIA_REFERER,
                        resolved.requestReferer
                );
                if (item.imageUrl != null && !item.imageUrl.trim().isEmpty()) {
                    intent.putExtra(VideoDetailActivity.EXTRA_POSTER_URL, item.imageUrl);
                }
                try {
                    String agent = android.webkit.WebSettings.getDefaultUserAgent(activity);
                    if (XMegaDriveRepository.isXMegaDriveUrl(resolvedPage)) {
                        String session = XMegaDriveBrowserFetch.sessionUserAgent();
                        if (session != null && !session.isEmpty()) agent = session;
                    }
                    intent.putExtra(PlayerActivity.EXTRA_USER_AGENT, agent);
                } catch (Exception ignored) {
                }
                try {
                    String cookies = android.webkit.CookieManager.getInstance()
                            .getCookie(resolved.mediaUrl);
                    if ((cookies == null || cookies.isEmpty()) && resolvedPage != null) {
                        cookies = android.webkit.CookieManager.getInstance().getCookie(resolvedPage);
                    }
                    if (cookies != null) {
                        intent.putExtra(PlayerActivity.EXTRA_COOKIES, cookies);
                    }
                } catch (Exception ignored) {
                }
                activity.startActivity(intent);
            });
        });
    }

    private void launchDeferredShowsVideo(
            NativeContentItem item,
            List<NativeContentItem> watchItems,
            long startPosition,
            android.view.View sourceView,
            boolean continueResume
    ) {
        if (ShowsWatchLaunch.isLaunching(activity)) return;
        android.content.Intent intent =
                new android.content.Intent(activity, VideoDetailActivity.class);
        intent.putExtra(PlayerActivity.EXTRA_PAGE_URL, item.url);
        intent.putExtra(PlayerActivity.EXTRA_TITLE, item.title);
        intent.putExtra(VideoDetailActivity.EXTRA_VIEWS, item.views);
        intent.putExtra(VideoDetailActivity.EXTRA_UPLOADER, item.uploader);
        intent.putExtra(VideoDetailActivity.EXTRA_COMMENTS, item.comments);
        intent.putExtra(VideoDetailActivity.EXTRA_SOURCE, ShowsWatchLaunch.sourceForPage(item.url));
        if (startPosition >= 0L) {
            intent.putExtra(PlayerActivity.EXTRA_START_POSITION, startPosition);
        }
        if (continueResume) {
            intent.putExtra(VideoDetailActivity.EXTRA_SHOWS_CONTINUE_RESUME, true);
        }
        if (item.imageUrl != null && !item.imageUrl.trim().isEmpty()) {
            intent.putExtra(VideoDetailActivity.EXTRA_POSTER_URL, item.imageUrl);
        }
        ShowsWatchSession.attach(intent, watchItems, false, "Shows");
        ShowsPlaybackOrientationPolicy.requireManualLandscapeFullscreen(intent);
        ShowsWatchLaunch.start(activity, intent, sourceView);
    }

    private void openShowsResume(PlaybackHistoryStore.Item history) {
        openShowsResume(history, true, null);
    }

    private void openShowsResume(
            PlaybackHistoryStore.Item history,
            boolean manualLandscapeFullscreen
    ) {
        openShowsResume(history, manualLandscapeFullscreen, null);
    }

    private void openShowsResume(
            PlaybackHistoryStore.Item history,
            boolean manualLandscapeFullscreen,
            android.view.View sourceView
    ) {
        if (history == null || history.pageUrl == null || history.pageUrl.trim().isEmpty()) return;
        NativeContentItem item = OnlyFapVideoMetadata.merge(history.content,
                OnlyFapVideoMetadata.basic(history.title, history.pageUrl, history.posterUrl));
        final List<NativeContentItem> watchItems = showsWatchItems(item);
        if (manualLandscapeFullscreen) {
            launchDeferredShowsVideo(
                    item,
                    watchItems,
                    history.complete ? 0L : history.positionMs,
                    sourceView,
                    true
            );
            return;
        }
        io.execute(() -> {
            NativeContentItem libraryContent = OnlyFapVideoMetadata.restore(activity, item);
            CrazyShitRepository.StreamInfo stream = null;
            Exception resolveError = null;
            try {
                stream = PlayableSourceRouter.resolve(activity, item);
            } catch (Exception error) {
                resolveError = error;
            }
            CrazyShitRepository.StreamInfo resolved = stream;
            Throwable failure = resolveError;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (resolved == null || resolved.mediaUrl == null || resolved.mediaUrl.isEmpty()) {
                    if (BunkrMaintenanceUi.showIfConfirmed(activity, item.url, failure,
                            () -> openShowsResume(history, manualLandscapeFullscreen, sourceView))) return;
                    ZeroChillToast.makeText(
                            activity,
                            "Couldn't resume this video natively right now.",
                            ZeroChillToast.LENGTH_SHORT
                    ).show();
                    return;
                }

                String resolvedPage = resolved.pageUrl == null ? history.pageUrl : resolved.pageUrl;
                String source = WebVideoSourceRepository.isKaoticUrl(resolvedPage)
                        ? NativeFeedBrowserActivity.SOURCE_KAOTIC
                        : BaddieHubRepository.isBaddieHubUrl(resolvedPage)
                        ? NativeFeedBrowserActivity.SOURCE_BADDIEHUB
                        : XMegaDriveRepository.isXMegaDriveUrl(resolvedPage)
                        ? NativeFeedBrowserActivity.SOURCE_XMEGADRIVE
                        : EfuktRepository.isEfuktUrl(resolvedPage)
                        ? NativeFeedBrowserActivity.SOURCE_EFUKT
                        : NativeFeedBrowserActivity.SOURCE_CRAZYSHIT;

                android.content.Intent intent =
                        new android.content.Intent(activity, VideoDetailActivity.class);
                intent.putExtra(PlayerActivity.EXTRA_MEDIA_URL, resolved.mediaUrl);
                // Keep the history identity stable when a resolver canonicalizes or redirects
                // the source page. This updates the same Continue Watching entry on exit.
                intent.putExtra(PlayerActivity.EXTRA_PAGE_URL, history.pageUrl);
                intent.putExtra(PlayerActivity.EXTRA_TITLE, history.title);
                intent.putExtra(PlayerActivity.EXTRA_START_POSITION,
                        history.complete ? 0L : history.positionMs);
                intent.putExtra(VideoDetailActivity.EXTRA_SOURCE, source);
                OnlyFapVideoMetadata.put(intent, libraryContent);
                if (!OnlyFapVideoMetadata.applies(libraryContent)) {
                    ShowsWatchSession.attach(intent, watchItems, false, "Shows");
                }
                if (manualLandscapeFullscreen) {
                    ShowsPlaybackOrientationPolicy.requireManualLandscapeFullscreen(intent);
                }
                intent.putExtra(VideoDetailActivity.EXTRA_SHOWS_CONTINUE_RESUME, true);
                intent.putExtra(
                        VideoDetailActivity.EXTRA_MEDIA_REFERER,
                        resolved.requestReferer
                );
                if (history.posterUrl != null && !history.posterUrl.trim().isEmpty()) {
                    intent.putExtra(VideoDetailActivity.EXTRA_POSTER_URL, history.posterUrl);
                }
                try {
                    String agent = android.webkit.WebSettings.getDefaultUserAgent(activity);
                    if (XMegaDriveRepository.isXMegaDriveUrl(resolvedPage)) {
                        String session = XMegaDriveBrowserFetch.sessionUserAgent();
                        if (session != null && !session.isEmpty()) agent = session;
                    }
                    intent.putExtra(PlayerActivity.EXTRA_USER_AGENT, agent);
                } catch (Exception ignored) {
                }
                try {
                    String cookies = android.webkit.CookieManager.getInstance()
                            .getCookie(resolved.mediaUrl);
                    if ((cookies == null || cookies.isEmpty()) && resolvedPage != null) {
                        cookies = android.webkit.CookieManager.getInstance().getCookie(resolvedPage);
                    }
                    if (cookies != null) {
                        intent.putExtra(PlayerActivity.EXTRA_COOKIES, cookies);
                    }
                } catch (Exception ignored) {
                }
                activity.startActivity(intent);
            });
        });
    }

    private Page buildBrowsePage(int index, PageKind kind) {
        Page page = createPageShell(index, kind, "", "");
        NativeCategoryAdapter.Listener browseListener =
                kind == PageKind.SERIES ? this::openShowDetails : this::openBrowseItem;
        page.browseAdapter = new NativeCategoryAdapter(activity, browseListener);
        page.recycler.setAdapter(page.browseAdapter);
        page.recycler.setLayoutManager(new GridLayoutManager(activity, 2));
        if (kind == PageKind.SERIES) {
            page.showsHub = new ShowsHubView(
                    activity,
                    this::openShowDetails,
                    new ShowsHubView.ContinueListener() {
                        @Override public void onResume(PlaybackHistoryStore.Item item) {
                            openShowsResume(item);
                        }

                        @Override public void onResume(
                                PlaybackHistoryStore.Item item,
                                android.view.View sourceView
                        ) {
                            openShowsResume(item, true, sourceView);
                        }
                    },
                    item -> ShowsCollectionWarmCache.request(activity, item),
                    new ShowsHubView.Listener() {
                        @Override public void onOpen(NativeContentItem item) {
                            openShowsVideo(item);
                        }

                        @Override public void onOpen(
                                NativeContentItem item,
                                android.view.View sourceView
                        ) {
                            openShowsVideo(item, true, sourceView);
                        }
                    }
            );
            page.showsHub.setHeaderActions(host::onSearch, host::onOpenMore);
            page.showsHub.setRetry(() -> refresh(page.index));
            android.os.Handler categoryMain = new android.os.Handler(android.os.Looper.getMainLooper());
            page.showsHub.setCategoryLoader(new ShowsCategoryLoader(
                    xMegaDriveIo, categoryMain::post,
                    () -> xMegaDriveRepository.fetchCategories(activity),
                    page.showsHub::setXMegaDriveCategories));
            page.showsHub.setNavigationScrollListener(
                    (v, scrollX, scrollY, oldScrollX, oldScrollY) ->
                            host.onNavigationScroll(
                                    PAGE_SERIES,
                                    scrollY - oldScrollY,
                                    scrollY <= dp(4),
                                    true
                            )
            );
            page.root.addView(page.showsHub, new FrameLayout.LayoutParams(-1, -1));
            // Shows is now a single combined hub. Keep the legacy source preference
            // pinned to the hub so upgrades from older installs cannot reopen a hidden
            // CrazyShit / EFukt / Categories sub-tab.
            page.seriesSource = SERIES_SOURCE_HUB;
            activity.getSharedPreferences("app_prefs", Activity.MODE_PRIVATE)
                    .edit()
                    .putInt(PREF_SERIES_SOURCE, SERIES_SOURCE_HUB)
                    .apply();
            page.showsHub.setVisibility(View.VISIBLE);
            page.refresh.setVisibility(View.GONE);
            page.empty.setVisibility(View.GONE);
            page.progress.setVisibility(View.GONE);
            page.empty.setOnClickListener(v -> {
                String url = page.seriesSource == SERIES_SOURCE_EFUKT
                        ? EfuktRepository.SERIES
                        : page.seriesSource == SERIES_SOURCE_CATEGORIES
                        ? BrowseRepository.CATEGORIES
                        : BrowseRepository.SERIES;
                android.content.Intent intent = new android.content.Intent(activity, WebFallbackActivity.class);
                intent.putExtra(WebFallbackActivity.EXTRA_URL, url);
                activity.startActivity(intent);
            });
        } else if (kind == PageKind.ONLYFAP) {
            page.onlyFapHub = new OnlyFapHubView(
                    activity,
                    new OnlyFapHubView.Listener() {
                        @Override
                        public void onOpenCreator(NativeContentItem creator) {
                            onOpenCreator(creator, null);
                        }

                        @Override public void onOpenCreator(NativeContentItem creator, View anchor) {
                            if (creator == null) return;
                            CreatorGalleryPreloader.warm(
                                    activity,
                                    creator,
                                    CreatorGalleryPreloader.PRIORITY_HIGH
                            );
                            openBrowseItem(creator, anchor);
                        }

                        @Override
                        public void onOpenFavoriteCreator(CreatorCatalog.FavoriteGroup group) {
                            openFavoriteCreator(group);
                        }

                        @Override public void onOpenFavoriteCreator(CreatorCatalog.FavoriteGroup group, View anchor) {
                            openFavoriteCreator(group, anchor);
                        }

                        @Override
                        public void onSearch() {
                            host.onSearch(null);
                        }

                        @Override public void onSearch(View anchor) {
                            host.onSearch(anchor);
                        }

                        @Override
                        public void onMore(View anchor) {
                            host.onOpenMore(anchor);
                        }

                        @Override
                        public void onViewAllFavorites() {
                            activity.startActivity(new android.content.Intent(
                                    activity,
                                    CreatorsActivity.class
                            ));
                        }
                    }
            );
            page.onlyFapHub.preparePreference(ContentPreference.getOnlyFap(activity));
            page.onlyFapHub.setPreferenceChanged(() -> refresh(PAGE_ONLYFAP));
            page.onlyFapHub.setNavigationScrollListener(
                    (v, scrollX, scrollY, oldScrollX, oldScrollY) ->
                            host.onNavigationScroll(
                                    PAGE_ONLYFAP,
                                    scrollY - oldScrollY,
                                    scrollY <= dp(4),
                                    true
                            )
            );
            page.root.addView(page.onlyFapHub, new FrameLayout.LayoutParams(-1, -1));
            page.refresh.setVisibility(View.GONE);
            page.empty.setVisibility(View.GONE);
            page.progress.setVisibility(View.GONE);
        }
        return page;
    }

    private Page createPageShell(int index, PageKind kind, String prefKey, String baseUrl) {
        Page page = new Page(index, kind, prefKey, baseUrl);
        page.root = kind == PageKind.FEED || kind == PageKind.SERIES ||
                kind == PageKind.ONLYFAP
                ? new FrostedOverlayLayout(activity)
                : new FrameLayout(activity);
        page.root.setBackgroundColor(ZeroChillUi.background(activity));

        page.refresh = new ZeroChillRefreshLayout(activity);
        page.refresh.setColorSchemeColors(AppearanceTheme.accent(activity));
        page.root.addView(page.refresh, new FrameLayout.LayoutParams(-1, -1));

        page.recycler = new RecyclerView(activity);
        page.recycler.setBackgroundColor(ZeroChillUi.background(activity));
        page.recycler.setClipToPadding(false);
        page.recycler.setPadding(0, dp(5), 0, dp(18));
        page.recycler.setItemAnimator(null);
        page.refresh.addView(page.recycler, new SwipeRefreshLayout.LayoutParams(-1, -1));

        boolean brandedInitialLoad = index == PAGE_HOME || index == PAGE_SERIES;
        page.progress = new ZeroChillLoadingView(activity, null, brandedInitialLoad);
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(dp(72), dp(72));
        progressParams.gravity = Gravity.CENTER;
        page.root.addView(page.progress, progressParams);

        page.empty = new TextView(activity);
        ZeroChillUi.styleEmpty(page.empty);
        page.empty.setVisibility(View.GONE);
        page.root.addView(page.empty, new FrameLayout.LayoutParams(-1, -1));

        page.refresh.setOnRefreshListener(() -> refresh(page.index));
        return page;
    }

    private void applyFeedLayout(Page page) {
        if (page == null || page.feedAdapter == null) return;
        page.feedAdapter.setViewMode(page.viewMode);
        RecyclerView.LayoutManager old = page.recycler.getLayoutManager();
        int position = 0;
        int offset = 0;
        if (old instanceof LinearLayoutManager) {
            LinearLayoutManager lm = (LinearLayoutManager) old;
            position = Math.max(0, lm.findFirstVisibleItemPosition());
            View anchor = lm.findViewByPosition(position);
            if (anchor != null) offset = anchor.getTop() - page.recycler.getPaddingTop();
        }

        LinearLayoutManager next;
        if (page.viewMode == NativeFeedAdapter.VIEW_GRID ||
                page.viewMode == NativeFeedAdapter.VIEW_POSTERS) {
            GridLayoutManager grid = new GridLayoutManager(activity, 2);
            grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
                @Override
                public int getSpanSize(int adapterPosition) {
                    return page.feedAdapter.isSectionAt(adapterPosition) ? 2 : 1;
                }
            });
            next = grid;
        } else {
            next = new LinearLayoutManager(activity);
        }
        page.recycler.setLayoutManager(next);

        if (page.feedAdapter.getItemCount() > 0) {
            int safePosition = Math.min(position, page.feedAdapter.getItemCount() - 1);
            next.scrollToPositionWithOffset(safePosition, offset);
        }
    }

    private void styleHomeSources(Page page) {
        for (int i = 0; i < page.homeChips.size(); i++) {
            TextView chip = page.homeChips.get(i);
            boolean selected = (i + 1) == page.homeSource;
            ZeroChillUi.styleSourceRailChip(chip, selected);
        }
    }

    private void load(Page page, boolean append) {
        if (page == null || page.loading || page.endReached) return;
        if (page.kind == PageKind.SERIES && page.seriesSource == SERIES_SOURCE_HUB) {
            loadShowsHub(page);
            return;
        }
        if (page.kind == PageKind.ONLYFAP && page.onlyFapHub != null) {
            loadOnlyFapHub(page);
            return;
        }
        if (page.kind != PageKind.FEED) append = false;
        page.loading = true;
        final int generation = page.generation;
        final int selectedHomeSource = append && page.displayHomeSource != 0
                ? page.displayHomeSource : page.homeSource;
        final boolean appendRequest = append;
        final int requestPage = append ? page.currentPage + 1 : 1;
        if (!append && page.itemCount() == 0) page.progress.setVisibility(View.VISIBLE);

        page.loadTask = io.submit(() -> {
            try {
                List<NativeContentItem> result;
                int loadedHomeSource = selectedHomeSource;
                if (page.kind == PageKind.ONLYFAP) {
                    result = fapzoneCreatorRepository.fetch(
                            activity,
                            page.fapzoneMode,
                            items -> showPopularCreatorProgress(page, generation, items)
                    );
                } else if (page.kind == PageKind.SERIES) {
                    result = page.seriesSource == SERIES_SOURCE_EFUKT
                            ? efuktRepository.fetchSeries(activity)
                            : page.seriesSource == SERIES_SOURCE_CATEGORIES
                            ? browseRepository.fetchCategories(activity)
                            : browseRepository.fetchSeries(activity);
                } else if (page.kind == PageKind.CATEGORIES) {
                    result = browseRepository.fetchCategories(activity);
                } else {
                    if (!appendRequest && selectedHomeSource == 1) {
                        HomeSourceRepository.FeedResult feed =
                                homeRepository.fetchWithFallback(activity, selectedHomeSource, requestPage);
                        result = feed.items;
                        loadedHomeSource = feed.source;
                    } else {
                        result = homeRepository.fetch(activity, selectedHomeSource, requestPage,
                                items -> {
                                    if (appendRequest) return;
                                    activity.runOnUiThread(() -> {
                                        if (generation != page.generation || activity.isFinishing()) return;
                                        page.feedAdapter.replace(items);
                                        finishInitialProgress(page, !items.isEmpty());
                                        page.refresh.setRefreshing(false);
                                        page.empty.setVisibility(View.GONE);
                                    });
                                });
                    }
                }

                final int displayedSource = loadedHomeSource;
                activity.runOnUiThread(() -> {
                    if (generation != page.generation) return;
                    page.loading = false;
                    finishInitialProgress(page, !appendRequest && !result.isEmpty());
                    page.refresh.setRefreshing(false);
                    page.empty.setVisibility(View.GONE);

                    if (page.kind == PageKind.FEED) {
                        if (!appendRequest) {
                            page.displayHomeSource = displayedSource;
                            if (page.homeSource == 1 && displayedSource != 1) {
                                ZeroChillToast.makeText(activity,
                                        "CrazyShit unavailable • showing "
                                                + (displayedSource == 3 ? "Kaotic" : "EFukt"),
                                        ZeroChillToast.LENGTH_SHORT).show();
                            }
                        }
                        if (appendRequest) page.feedAdapter.append(result);
                        else page.feedAdapter.replace(result);
                        if (!result.isEmpty()) page.currentPage = requestPage;
                        if (result.isEmpty()) page.endReached = true;
                    } else {
                        page.browseAdapter.replace(result);
                        page.endReached = true;
                        requestBrowseArtwork(page, generation);
                    }

                    if (page.itemCount() == 0) {
                        page.empty.setText(page.kind == PageKind.ONLYFAP
                                ? "Couldn't load this OnlyFap list right now.\nPull down to try again."
                                : page.kind == PageKind.SERIES && page.seriesSource == SERIES_SOURCE_EFUKT
                                ? "Couldn't load EFukt Series here.\nIt may be unavailable in your region.\nTap to open the website."
                                : page.seriesSource == SERIES_SOURCE_CATEGORIES
                                ? "Couldn't load Categories right now."
                                : page.kind == PageKind.SERIES
                                ? "Couldn't load CrazyShit right now."
                                : "No videos returned for this source.\nTap to retry or choose another source.");
                        page.empty.setVisibility(View.VISIBLE);
                    }
                });
            } catch (Exception e) {
                activity.runOnUiThread(() -> {
                    if (generation != page.generation) return;
                    page.loading = false;
                    page.progress.setVisibility(View.GONE);
                    page.refresh.setRefreshing(false);
                    if (page.itemCount() == 0) {
                        page.empty.setText(page.kind == PageKind.ONLYFAP
                                ? "Couldn't load this OnlyFap list right now.\nPull down to try again."
                                : page.kind == PageKind.SERIES && page.seriesSource == SERIES_SOURCE_EFUKT
                                ? "Couldn't load EFukt Series here.\nIt may be unavailable in your region.\nTap to open the website."
                                : page.seriesSource == SERIES_SOURCE_CATEGORIES
                                ? "Couldn't load Categories right now."
                                : page.kind == PageKind.SERIES
                                ? "Couldn't load CrazyShit right now."
                                : "Couldn't load this source.\nTap to retry or choose another source.");
                        page.empty.setVisibility(View.VISIBLE);
                    }
                });
            }
        });
    }

    private void postPrimaryResult(Page page, int generation, String key, Runnable task) {
        activity.runOnUiThread(() -> {
            if (generation != page.generation || activity.isFinishing() || activity.isDestroyed()) return;
            primaryWork.submit(page.index, key, () -> {
                if (generation == page.generation) task.run();
            });
        });
    }

    private void loadOnlyFapHub(Page page) {
        if (page == null || page.onlyFapHub == null || page.loading) return;
        cancelOnlyFapHubTasks(page);
        page.loading = true;
        page.endReached = false;
        page.empty.setVisibility(View.GONE);
        page.progress.setVisibility(View.GONE);

        onlyFapPreference = ContentPreference.getOnlyFap(activity);
        page.onlyFapHub.preparePreference(onlyFapPreference);
        page.onlyFapHub.beginRefresh();
        final int generation = page.generation;
        final ContentPreference preference = onlyFapPreference;
        if (preference != ContentPreference.ALL) {
            page.onlyFapHubTasks.add(io.submit(() -> {
                OnlyHavenRepository haven = new OnlyHavenRepository();
                PawchiveRepository pawchive = new PawchiveRepository();
                // A single catalog snapshot supplies the complete Pawchive shelf set.
                List<List<NativeContentItem>> pawShelves = new java.util.ArrayList<>();
                OnlyFapCategoryLoader.load(preference, (mode, limit, offset) -> {
                    if (mode == ContentPreference.PAWCHIVE) {
                        if (pawShelves.isEmpty()) pawShelves.addAll(pawchive.discoveryShelves());
                        return new OnlyFapCategoryLoader.Batch(pawShelves.get(offset / limit), true);
                    }
                    OnlyHavenRepository.CategoryPage batch = haven.fetchCategoryPage(activity, mode, limit, offset);
                    List<NativeContentItem> items = new java.util.ArrayList<>();
                    for (OnlyHavenRepository.Creator creator : batch.creators)
                        items.add(OnlyHavenRepository.creatorItem(creator));
                    return new OnlyFapCategoryLoader.Batch(items, batch.hasMore);
                }, () -> generation == page.generation && preference == ContentPreference.getOnlyFap(activity),
                new OnlyFapCategoryLoader.Listener() {
                    @Override public void shelf(int index, List<NativeContentItem> items, boolean failed) {
                        postPrimaryResult(page, generation, "category-shelf-" + index, () -> {
                            if (preference != ContentPreference.getOnlyFap(activity)) return;
                            page.onlyFapHub.setPreferenceShelf(preference, index, items, failed);
                        });
                    }
                    @Override public void finished(boolean failed) {
                        postPrimaryResult(page, generation, "category-finished", () -> {
                            if (preference != ContentPreference.getOnlyFap(activity)) return;
                            page.loading = false;
                            page.endReached = true;
                            page.onlyFapLastLoadedElapsedMs = android.os.SystemClock.elapsedRealtime();
                            page.onlyFapHubTasks.clear();
                            page.onlyFapHub.finishPreferenceShelves(preference, failed);
                        });
                    }
                });
            }));
            return;
        }
        AtomicInteger remaining = new AtomicInteger(3);
        OnlyFapDiscovery.Rows previous = page.onlyFapHub.currentDiscovery();
        java.util.concurrent.FutureTask<OnlyFapDiscovery> allocation = new java.util.concurrent.FutureTask<>(
                () -> OnlyFapDiscovery.create(activity, previous, rows ->
                        postPrimaryResult(page, generation, "all-creator-rows", () -> {
                            if (page.onlyFapHub != null && ContentPreference.getOnlyFap(activity) == preference)
                                page.onlyFapHub.applyDiscovery(rows);
                        })));
        page.onlyFapHubTasks.add(allocation);
        io.execute(allocation);
        page.onlyFapHubTasks.add(io.submit(() -> {
            try {
                OnlyFapDiscovery discovery = allocation.get();
                fapzoneCreatorRepository.loadHaven(activity,
                        items -> discovery.update(OnlyFapDiscovery.HAVEN, items, false));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (java.io.IOException | java.util.concurrent.ExecutionException unavailable) {
                // Any cached ranking has already been published independently.
            } finally {
                finishOnlyFapHubSource(page, generation, remaining);
            }
        }));
        java.util.concurrent.CountDownLatch regularShelvesReady =
                new java.util.concurrent.CountDownLatch(1);
        java.util.Map<Integer, List<NativeContentItem>> finalShelves =
                new java.util.concurrent.ConcurrentHashMap<>();

        page.onlyFapHubTasks.add(io.submit(() -> {
            try {
                List<NativeContentItem> candidates = java.util.Collections.emptyList();
                try {
                    // Prefetch in parallel, but do not publish a row that later exclusions
                    // can consume. The regular worker records final results before release.
                    candidates = fapzoneCreatorRepository.fetch(
                            activity, FapzoneCreatorRepository.MODE_TOP_50, null);
                } catch (Exception ignored) {
                }
                regularShelvesReady.await();
                if (Thread.currentThread().isInterrupted()) return;
                List<NativeContentItem> items = fapzoneCreatorRepository.completeDiscover(
                        activity, candidates,
                        finalShelves.get(FapzoneCreatorRepository.MODE_NEW),
                        finalShelves.get(FapzoneCreatorRepository.MODE_HOT),
                        finalShelves.get(FapzoneCreatorRepository.MODE_POPULAR));
                if (Thread.currentThread().isInterrupted()) return;
                if (!items.isEmpty()) CreatorCatalog.remember(activity, items);
                allocation.get().update(FapzoneCreatorRepository.MODE_TOP_50, items, false);
            } catch (java.util.concurrent.ExecutionException unavailable) {
                return;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                finishOnlyFapHubSource(page, generation, remaining);
            }
        }));

        page.onlyFapHubTasks.add(io.submit(() -> {
            try {
                OnlyFapDiscovery discovery = allocation.get();
                int[] modes = {
                        FapzoneCreatorRepository.MODE_NEW,
                        FapzoneCreatorRepository.MODE_HOT,
                        FapzoneCreatorRepository.MODE_POPULAR
                };
                for (int mode : modes) {
                    if (Thread.currentThread().isInterrupted()) break;
                    List<NativeContentItem> result = java.util.Collections.emptyList();
                    try {
                        result = fapzoneCreatorRepository.fetchForHome(
                                activity, mode,
                                items -> {
                                    if (mode != FapzoneCreatorRepository.MODE_POPULAR)
                                        discovery.update(mode, items, false);
                                });
                    } catch (Exception ignored) {
                    }
                    finalShelves.put(mode, new java.util.ArrayList<>(result));
                    if (!result.isEmpty()) CreatorCatalog.remember(activity, result);
                    discovery.update(mode, result, mode == FapzoneCreatorRepository.MODE_POPULAR);
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.ExecutionException unavailable) {
                return;
            } finally {
                regularShelvesReady.countDown();
                finishOnlyFapHubSource(page, generation, remaining);
            }
        }));
    }

    private void finishOnlyFapHubSource(
            Page page,
            int generation,
            AtomicInteger remaining
    ) {
        if (remaining.decrementAndGet() != 0) return;
        postPrimaryResult(page, generation, "onlyfap-finished", () -> {
            if (generation != page.generation) return;
            page.loading = false;
            page.endReached = true;
            page.onlyFapLastLoadedElapsedMs = android.os.SystemClock.elapsedRealtime();
            page.onlyFapHubTasks.clear();
            if (page.onlyFapHub != null) page.onlyFapHub.finishLoading();
        });
    }

    private void cancelOnlyFapHubTasks(Page page) {
        if (page == null) return;
        for (java.util.concurrent.Future<?> task : page.onlyFapHubTasks) {
            if (task != null) task.cancel(true);
        }
        page.onlyFapHubTasks.clear();
    }

    private void loadShowsHub(Page page) {
        if (page == null || page.showsHub == null || page.loading) return;
        cancelShowsHubTasks(page);
        page.loading = true;
        page.endReached = false;
        page.empty.setVisibility(View.GONE);
        page.progress.setVisibility(View.GONE);
        page.showsHub.clear();

        final int generation = page.generation;
        AtomicInteger remaining = new AtomicInteger(5);

        page.showsWeeklyTask = io.submit(() -> {
            List<NativeContentItem> result = java.util.Collections.emptyList();
            try {
                result = homeRepository.fetch(
                        activity,
                        0,
                        1,
                        items -> showWeeklyShowsProgress(page, generation, items)
                );
            } catch (Exception ignored) {
            }
            java.util.ArrayList<NativeContentItem> weeklyCandidates =
                    new java.util.ArrayList<>(result);
            try {
                weeklyCandidates.addAll(repository.fetchFeed(
                        activity,
                        CrazyShitRepository.HOME,
                        2
                ));
            } catch (Exception ignored) {
            }
            final List<NativeContentItem> items = WeeklyShowsFeed.build(
                    weeklyCandidates,
                    System.currentTimeMillis()
            );
            postPrimaryResult(page, generation, "weekly", () -> {
                if (generation == page.generation && page.showsHub != null) {
                    page.showsHub.setThisWeek(items);
                }
            });
        });

        page.showsHubTasks.add(io.submit(() -> {
            List<NativeContentItem> result = java.util.Collections.emptyList();
            try {
                result = browseRepository.fetchSeries(activity);
            } catch (Exception ignored) {
            }
            final List<NativeContentItem> items = result;
            postPrimaryResult(page, generation, "crazyshit", () -> {
                if (generation == page.generation && page.showsHub != null) {
                    page.showsHub.setCrazyShit(items);
                }
            });
            finishShowsHubSource(page, generation, remaining);
        }));

        page.showsHubTasks.add(io.submit(() -> {
            List<NativeContentItem> result = java.util.Collections.emptyList();
            try {
                result = efuktRepository.fetchSeries(activity);
            } catch (Exception ignored) {
            }
            final List<NativeContentItem> items = result;
            postPrimaryResult(page, generation, "efukt", () -> {
                if (generation == page.generation && page.showsHub != null) {
                    page.showsHub.setEfukt(items);
                }
            });
            finishShowsHubSource(page, generation, remaining);
        }));

        page.showsHubTasks.add(baddieHubIo.submit(() -> {
            List<NativeContentItem> result = java.util.Collections.emptyList();
            try {
                result = baddieHubRepository.fetchCategories(activity);
            } catch (Exception ignored) {
            }
            final List<NativeContentItem> items = result;
            postPrimaryResult(page, generation, "baddiehub", () -> {
                if (generation == page.generation && page.showsHub != null) {
                    page.showsHub.setBaddieHubCategories(items);
                }
            });
            finishShowsHubSource(page, generation, remaining);
        }));

        page.showsHubTasks.add(io.submit(() -> {
            List<NativeContentItem> result = java.util.Collections.emptyList();
            try {
                result = browseRepository.fetchCategories(activity);
            } catch (Exception ignored) {
            }
            final List<NativeContentItem> items = result;
            postPrimaryResult(page, generation, "categories", () -> {
                if (generation == page.generation && page.showsHub != null) {
                    page.showsHub.setCategories(items);
                }
            });
            finishShowsHubSource(page, generation, remaining);
        }));

        page.showsHubTasks.add(io.submit(() -> {
            List<NativeContentItem> result = java.util.Collections.emptyList();
            try {
                result = webVideoRepository.fetchCategories(
                        activity,
                        WebVideoSourceRepository.Source.KAOTIC
                );
            } catch (Exception ignored) {
            }
            final List<NativeContentItem> items = result;
            postPrimaryResult(page, generation, "kaotic", () -> {
                if (generation == page.generation && page.showsHub != null) {
                    page.showsHub.setKaoticCategories(items);
                }
            });
            finishShowsHubSource(page, generation, remaining);
        }));
    }

    private void showWeeklyShowsProgress(
            Page page,
            int generation,
            List<NativeContentItem> items
    ) {
        List<NativeContentItem> weekly = WeeklyShowsFeed.build(
                items,
                System.currentTimeMillis()
        );
        if (weekly.isEmpty()) return;
        postPrimaryResult(page, generation, "weekly", () -> {
            if (generation != page.generation || page.showsHub == null) return;
            page.showsHub.setThisWeek(weekly);
        });
    }

    private void finishShowsHubSource(Page page, int generation, AtomicInteger remaining) {
        if (remaining.decrementAndGet() != 0) return;
        postPrimaryResult(page, generation, "shows-finished", () -> {
            if (generation != page.generation) return;
            page.loading = false;
            page.endReached = true;
            page.showsHubTasks.clear();
            if (page.showsHub != null) page.showsHub.finishLoading();
        });
    }

    private void cancelShowsHubTasks(Page page) {
        if (page == null) return;
        if (page.showsWeeklyTask != null) {
            page.showsWeeklyTask.cancel(true);
            page.showsWeeklyTask = null;
        }
        for (java.util.concurrent.Future<?> task : page.showsHubTasks) {
            if (task != null) task.cancel(true);
        }
        page.showsHubTasks.clear();
    }

    private void finishInitialProgress(Page page, boolean animate) {
        if (page == null || page.progress == null) return;
        if (animate && page.progress instanceof ZeroChillLoadingView) {
            ((ZeroChillLoadingView) page.progress).finish();
        } else {
            page.progress.setVisibility(View.GONE);
        }
    }

    private void showPopularCreatorProgress(
            Page page,
            int generation,
            List<NativeContentItem> items
    ) {
        if (items == null || items.isEmpty()) return;
        activity.runOnUiThread(() -> {
            if (generation != page.generation ||
                    page.kind != PageKind.ONLYFAP ||
                    page.browseAdapter == null) return;
            page.progress.setVisibility(View.GONE);
            page.refresh.setRefreshing(false);
            page.empty.setVisibility(View.GONE);
            page.browseAdapter.replace(items);
        });
    }

    private void requestBrowseArtwork(Page page, int generation) {
        if (page == null || page.browseAdapter == null || !page.browseAdapter.hasMissingArtwork()) return;

        if (page.kind == PageKind.CATEGORIES ||
                (page.kind == PageKind.SERIES && page.seriesSource == SERIES_SOURCE_CATEGORIES)) {
            browseArtworkResolver.request(BrowseRepository.CATEGORIES, "/category/", (source, artwork) -> {
                if (generation != page.generation) return;
                page.browseAdapter.applyArtwork(artwork);
            });
            return;
        }

        if (page.kind == PageKind.SERIES && page.seriesSource == SERIES_SOURCE_CRAZYSHIT) {
            browseArtworkResolver.request(BrowseRepository.SERIES, "/series/", (source, artwork) -> {
                if (generation != page.generation) return;
                page.browseAdapter.applyArtwork(artwork);
                if (!page.browseAdapter.hasMissingArtwork()) return;
                browseArtworkResolver.request(CrazyShitRepository.HOME, "/series/", (home, fallback) -> {
                    if (generation != page.generation) return;
                    page.browseAdapter.applyArtwork(fallback);
                });
            });
        }
    }

    private Page pageAt(int position) {
        if (position < 0 || position >= pages.length) return null;
        return pages[position];
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final FrameLayout container;

        Holder(FrameLayout container) {
            super(container);
            this.container = container;
        }
    }

    private static final class Page {
        final int index;
        final PageKind kind;
        final String preferenceKey;
        final String baseUrl;

        FrameLayout root;
        SwipeRefreshLayout refresh;
        RecyclerView recycler;
        View progress;
        TextView empty;
        NativeFeedAdapter feedAdapter;
        NativeCategoryAdapter browseAdapter;
        ShowsHubView showsHub;
        OnlyFapHubView onlyFapHub;
        int viewMode = NativeFeedAdapter.VIEW_LIST;
        int seriesSource = SERIES_SOURCE_HUB;
        int fapzoneMode = FapzoneCreatorRepository.MODE_TOP_50;
        int homeSource;
        int displayHomeSource;
        java.util.concurrent.Future<?> loadTask;
        java.util.concurrent.Future<?> showsWeeklyTask;
        final java.util.List<java.util.concurrent.Future<?>> showsHubTasks =
                new java.util.ArrayList<>();
        final java.util.List<java.util.concurrent.Future<?>> onlyFapHubTasks =
                new java.util.ArrayList<>();
        final java.util.List<TextView> homeChips = new java.util.ArrayList<>();
        int currentPage;
        boolean loading;
        boolean endReached;
        int generation;
        long onlyFapLastLoadedElapsedMs;

        Page(int index, PageKind kind, String preferenceKey, String baseUrl) {
            this.index = index;
            this.kind = kind;
            this.preferenceKey = preferenceKey;
            this.baseUrl = baseUrl;
        }

        int itemCount() {
            if (feedAdapter != null) return feedAdapter.getItemCount();
            if (kind == PageKind.SERIES && seriesSource == SERIES_SOURCE_HUB && showsHub != null) {
                return showsHub.itemCount();
            }
            if (kind == PageKind.ONLYFAP && onlyFapHub != null) {
                return onlyFapHub.itemCount();
            }
            return browseAdapter == null ? 0 : browseAdapter.getItemCount();
        }
    }
}
