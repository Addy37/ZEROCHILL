package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.graphics.Insets;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native media feed opened from a Series or Category card. */
public class NativeFeedBrowserActivity extends Activity {
    private static final int CREATOR_TAB_ALL = 0;
    private static final int CREATOR_TAB_PICTURES = 1;
    private static final int CREATOR_TAB_VIDEOS = 2;
    private static final int CREATOR_TAB_COUNT = 3;
    private static final long CREATOR_GRID_MORPH_DURATION_MS = 165L;
    private static final long CREATOR_GRID_RELEASE_DURATION_MS = 110L;

    public static final String EXTRA_TITLE = "browser_title";
    public static final String EXTRA_BASE_URL = "browser_base_url";
    public static final String EXTRA_MEME_MODE = "browser_meme_mode";
    public static final String EXTRA_SOURCE = "browser_source";
    public static final String EXTRA_BUNKR_CREATOR_QUERY = "browser_bunkr_creator_query";
    public static final String EXTRA_FAPELLO_PROFILE_URL = "browser_fapello_profile_url";
    public static final String EXTRA_CREATOR_GALLERY_SESSION = "browser_creator_gallery_session";
    public static final String EXTRA_CREATOR_GALLERY_CACHE_KEY = "browser_creator_gallery_cache_key";
    public static final String EXTRA_CREATOR_SEED_NAMES = "browser_creator_seed_names";
    public static final String EXTRA_CREATOR_SEED_URLS = "browser_creator_seed_urls";
    static final String EXTRA_CREATOR_ALIASES = "browser_creator_aliases";
    public static final String EXTRA_CREATOR_SEED_IMAGES = "browser_creator_seed_images";
    public static final String EXTRA_CREATOR_AVATAR_PICKER = "browser_creator_avatar_picker";
    public static final String EXTRA_PICKED_AVATAR_URL = "browser_picked_avatar_url";
    public static final String EXTRA_PICKED_AVATAR_REFERER = "browser_picked_avatar_referer";
    public static final String EXTRA_PICKED_AVATAR_FOCUS_X = "browser_picked_avatar_focus_x";
    public static final String EXTRA_PICKED_AVATAR_FOCUS_Y = "browser_picked_avatar_focus_y";
    public static final String EXTRA_PICKED_AVATAR_ZOOM = "browser_picked_avatar_zoom";
    static final String EXTRA_SHITTOK_RETURN_TRANSITION = "browser_shittok_return_transition";
    public static final String EXTRA_NOTIFICATION_FRESH_URLS =
            "browser_notification_fresh_urls";
    public static final String EXTRA_SHOW_DETAILS = "browser_show_details";
    public static final String EXTRA_SHOW_IMAGE_URL = "browser_show_image_url";
    public static final String EXTRA_SHOW_DESCRIPTION = "browser_show_description";
    public static final String EXTRA_SHOW_KIND = "browser_show_kind";
    private static final String EXTRA_SERIES_POSTER = "browser_series_poster";
    private static final String EXTRA_SERIES_LOGO = "browser_series_logo";
    private static final String EXTRA_SERIES_EPISODES = "browser_series_episodes";
    private static final String EXTRA_SERIES_VIEWS = "browser_series_views";
    public static final String SOURCE_CRAZYSHIT = "crazyshit";
    public static final String SOURCE_EFUKT = "efukt";
    public static final String SOURCE_KAOTIC = "kaotic";
    public static final String SOURCE_BADDIEHUB = "baddiehub";
    public static final String SOURCE_XMEGADRIVE = "xmegadrive";
    public static final String SOURCE_BUNKR = "bunkr";
    public static final String SOURCE_EROME = "erome";

    private static final int REQUEST_CREATOR_AVATAR_CROP = 4107;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final CrazyShitRepository repository = new CrazyShitRepository();
    private final EfuktRepository efuktRepository = new EfuktRepository();
    private final WebVideoSourceRepository webVideoRepository = new WebVideoSourceRepository();
    private final BaddieHubRepository baddieHubRepository = new BaddieHubRepository();
    private final XMegaDriveRepository xMegaDriveRepository = new XMegaDriveRepository();
    private final BunkrRepository bunkrRepository = new BunkrRepository();
    private final EromeRepository eromeRepository = new EromeRepository();
    private boolean eromeNeedsVerification;
    private final BunkrCreatorGalleryRepository creatorGalleryRepository =
            new BunkrCreatorGalleryRepository();
    private final MemeRepository memeRepository = new MemeRepository();

    private NativeFeedAdapter adapter;
    private BunkrGalleryAdapter bunkrGalleryAdapter;
    private final java.util.LinkedHashSet<String> omittedBlackImages = new java.util.LinkedHashSet<>();
    private final java.util.LinkedHashSet<String> pendingImageOmissions = new java.util.LinkedHashSet<>();
    private final android.os.Handler galleryThumbnailUi = new android.os.Handler(android.os.Looper.getMainLooper());
    private GalleryThumbnailPipeline galleryThumbnailPipeline;
    private boolean galleryPreviewsResumed;
    private int lastAutomaticGalleryPage = -1;
    private void maybePrefetchCreatorGalleryPage() {
        // A sparse search should never cause the entire provider inventory to be fetched.
        if (!creatorFilter.query.isEmpty()) return;
        prefetchCreatorGalleryPage();
    }

    private void prefetchCreatorGalleryPage() {
        if (!galleryPreviewsResumed || !isCreatorGallery() || creatorAvatarPickerMode
                || restoringBrowser || loading || endReached || isFinishing() || isDestroyed()) return;
        BunkrGalleryAdapter active = activeCreatorAdapter();
        if (active == null || !active.shouldPrefetchNextPage()
                || lastAutomaticGalleryPage == currentPage) return;
        lastAutomaticGalleryPage = currentPage;
        load(true);
    }
    private final Runnable flushImageOmissions = this::applyImageOmissions;

    private void applyImageOmissions() {
        if (isFinishing() || isDestroyed() || pendingImageOmissions.isEmpty()) return;
        java.util.Set<String> batch = new java.util.LinkedHashSet<>(pendingImageOmissions);
        pendingImageOmissions.clear();
        for (BunkrGalleryAdapter tab : creatorTabAdapters)
            if (tab != null) tab.omitBlackImages(batch);
        if (bunkrGalleryAdapter != null && !isCreatorGallery()) bunkrGalleryAdapter.omitBlackImages(batch);
        if (albumGridAdapter != null) albumGridAdapter.omitBlackImages(batch);
        updateCreatorTabLabels();
        updateCreatorEmptyState();
    }
    private ShitTokShareSheet galleryContextMenu;
    private final java.util.Set<String> mediaFavoriteUrls = new java.util.HashSet<>();
    private int favoriteReadGeneration;
    private final java.util.List<NativeContentItem> pinnedCreatorMedia = new java.util.ArrayList<>();
    private final BunkrGalleryAdapter[] creatorTabAdapters =
            new BunkrGalleryAdapter[CREATOR_TAB_COUNT];
    private final RecyclerView[] creatorTabRecyclers =
            new RecyclerView[CREATOR_TAB_COUNT];
    private String bunkrGallerySessionId;
    private String browserSnapshot = ScreenSnapshotStore.newId();
    private Bundle restoredBrowserState;
    private boolean restoringBrowser;

    private RecyclerView recycler;
    private ViewPager2 creatorTabsPager;
    private CreatorGalleryControls galleryControls;
    private CreatorGalleryFilter creatorFilter = CreatorGalleryFilter.DEFAULT;
    private boolean masonryGallery;
    private TabLayout creatorTabs;
    private CreatorProfileHeader creatorProfile;
    private CreatorGalleryReveal creatorGalleryReveal;
    private FrameLayout compactCreatorFavorite, compactCreatorAvatar;
    private LinearLayout compactCreatorIdentity;
    private TextView compactCreatorCount, compactGalleryOptions;
    private ImageView compactCacheAction;
    private LinearLayout creatorToolbar;
    private boolean creatorCollapsed;
    private AppBarLayout creatorAppBar;
    private ShowDetailsHeader showDetailsHeader;
    private AppBarLayout showDetailsAppBar;
    private TabLayoutMediator creatorTabsMediator;
    private SwipeRefreshLayout refresh;
    private View progress;
    private CreatorGallerySkeleton gallerySkeleton;
    private TextView empty;
    private String title;
    private String baseUrl;
    private String source;
    private String creatorQuery;
    private String fapelloProfileUrl;
    private String creatorGalleryCacheKey;
    private String creatorGallerySessionKey;
    private ArrayList<String> creatorAliases = new ArrayList<>();
    private ArrayList<String> creatorSeedNames = new ArrayList<>();
    private ArrayList<String> creatorSeedUrls = new ArrayList<>();
    private ArrayList<String> creatorSeedImages = new ArrayList<>();
    private String showImageUrl;
    private String showDescription;
    private String showKind;
    private final ArrayList<NativeContentItem> showEpisodes = new ArrayList<>();
    private final ArrayList<NativeContentItem> bunkrAlbumItems = new ArrayList<>();
    private TextView albumImagesAction;
    private TextView albumMediaHeading;
    private ImageView albumCover;
    private TextView albumCounts;
    private TextView albumMore;
    private String albumUploader = "";
    private LinearLayout albumMediaFilters;
    private final TextView[] albumMediaButtons = new TextView[3];
    private BunkrGalleryAdapter albumGridAdapter;
    private AlbumDiscovery albumDiscovery;
    private AppBarLayout albumAppBar;
    private int albumPagesRemaining;
    private android.os.Parcelable beforeAlbumSearch;
    private int albumResultCount;
    private int albumMediaFilter = AlbumMediaPresentation.ALL;
    private TextView episodeRangeAction;
    private TextView episodePageSummary;
    private TextView episodePrevious;
    private TextView episodeNext;
    private TextView episodeLoadMore;
    private LinearLayout showsEpisodeBar;
    private LinearLayout showsEpisodePager;
    private LinearLayout episodeControls;
    private TextView episodeEnd;
    private View showsToolbar;
    private final ColorDrawable showsToolbarBlack = new ColorDrawable(Color.BLACK);
    private int episodeRangeStart;
    private boolean showsBrowserResumed;
    private int episodePrefetchFailedPage = -1;
    private boolean showDetailsMode;
    private boolean memeMode;
    private boolean creatorAvatarPickerMode;
    private boolean loading;
    private TextView galleryIndexAction;
    private android.widget.PopupWindow cacheTip;
    private boolean indexWasActive;
    private int indexSeenPage = -1;
    private int indexSeenCount = -1;
    private final Runnable indexTick = new Runnable() {
        @Override public void run() {
            if (isDestroyed() || isFinishing()) return;
            syncGalleryIndex();
            galleryThumbnailUi.postDelayed(this, 1200);
        }
    };
    private boolean endReached;
    private boolean fapelloFailureShown;
    private int currentPage;
    private int generation;
    private int creatorGalleryColumns;
    private final ArrayList<String> notificationFreshUrls = new ArrayList<>();
    private final Set<String> notificationFreshUrlSet = new LinkedHashSet<>();
    private boolean notificationFreshPendingFocus;
    private String shitTokReturnTransition = "";
    private FrameLayout shitTokTransitionHost;
    private View shitTokTransitionContent;
    private ImageView shitTokReturnSnapshot;
    private ImageView creatorHandoffPreview;
    private float shitTokReturnDownX;
    private float shitTokReturnDownY;
    private boolean shitTokReturnTracking;
    private boolean shitTokReturnFinishing;
    private android.view.VelocityTracker shitTokReturnVelocity;

    public static Intent create(Activity activity, String title, String baseUrl, boolean memeMode) {
        return create(activity, title, baseUrl, memeMode, SOURCE_CRAZYSHIT);
    }

    public static Intent create(
            Activity activity,
            String title,
            String baseUrl,
            boolean memeMode,
            String source
    ) {
        Intent intent = new Intent(activity, NativeFeedBrowserActivity.class);
        intent.putExtra(EXTRA_TITLE, title);
        intent.putExtra(EXTRA_BASE_URL, baseUrl);
        intent.putExtra(EXTRA_MEME_MODE, memeMode);
        intent.putExtra(EXTRA_SOURCE, source);
        return intent;
    }

    public static Intent createShowDetails(
            Activity activity,
            NativeContentItem item,
            String source
    ) {
        if (item == null) return create(activity, "Shows", CrazyShitRepository.HOME, false, source);
        Intent intent = create(activity, item.title, item.url, false, source);
        intent.putExtra(EXTRA_SHOW_DETAILS, true);
        intent.putExtra(EXTRA_SHOW_IMAGE_URL, item.imageUrl);
        intent.putExtra(EXTRA_SHOW_DESCRIPTION, item.description);
        intent.putExtra("album_uploader", item.uploader);
        intent.putExtra(EXTRA_SHOW_KIND, item.kind);
        if (item.seriesArtwork != null) {
            intent.putExtra(EXTRA_SERIES_POSTER, item.seriesArtwork.poster);
            intent.putExtra(EXTRA_SERIES_LOGO, item.seriesArtwork.logo);
            intent.putExtra(EXTRA_SERIES_EPISODES, item.seriesArtwork.episodes);
            intent.putExtra(EXTRA_SERIES_VIEWS, item.seriesArtwork.views);
        }
        return intent;
    }

    public static Intent createCreatorGallery(Activity activity, String title, String query) {
        return createCreatorGallery(activity, title, query, "");
    }

    public static Intent createCreatorGallery(
            Activity activity,
            String title,
            String query,
            String fapelloProfileUrl
    ) {
        return createCreatorGallery(activity, title, query, fapelloProfileUrl, "");
    }

    public static Intent createCreatorGallery(
            Activity activity,
            String title,
            String query,
            String fapelloProfileUrl,
            String gallerySessionId
    ) {
        return createCreatorGallery(
                activity,
                title,
                query,
                fapelloProfileUrl,
                gallerySessionId,
                query,
                null,
                null,
                null
        );
    }

    static Intent createCreatorGallery(Activity activity, CreatorGallerySpec spec, String sessionId) {
        return createCreatorGallery(activity, spec.item.title, spec.query, spec.profileHint,
                sessionId, spec.cacheKey, spec.seedNames, spec.seedUrls, spec.seedImages)
                .putStringArrayListExtra(EXTRA_CREATOR_ALIASES, spec.aliases);
    }

    static Intent createCreatorGallery(Activity activity, NativeContentItem creator) {
        CreatorGallerySpec spec = CreatorGallerySpec.from(creator);
        return createCreatorGallery(activity, spec, CreatorGalleryPreloader.sessionId(activity, spec.sessionKey));
    }

    static Intent createCreatorGallery(
            Activity activity,
            String title,
            String query,
            String fapelloProfileUrl,
            String gallerySessionId,
            String galleryCacheKey,
            ArrayList<String> seedNames,
            ArrayList<String> seedUrls,
            ArrayList<String> seedImages
    ) {
        String cleanQuery = query == null ? "" : query.trim();
        Intent intent = create(
                activity,
                title,
                BunkrRepository.searchUrl(cleanQuery),
                false,
                SOURCE_BUNKR
        );
        intent.putExtra(EXTRA_BUNKR_CREATOR_QUERY, cleanQuery);
        if (isCreatorProfileHint(fapelloProfileUrl)) {
            // Keep the legacy extra key for compatibility. It now carries a known creator
            // profile from either fast source so the gallery can skip redundant discovery.
            intent.putExtra(EXTRA_FAPELLO_PROFILE_URL, fapelloProfileUrl);
        }
        String cleanCacheKey = galleryCacheKey == null || galleryCacheKey.trim().isEmpty()
                ? cleanQuery
                : galleryCacheKey.trim();
        if (!cleanCacheKey.isEmpty()) {
            intent.putExtra(EXTRA_CREATOR_GALLERY_CACHE_KEY, cleanCacheKey);
        }
        if (seedNames != null && !seedNames.isEmpty()) {
            intent.putStringArrayListExtra(EXTRA_CREATOR_SEED_NAMES, seedNames);
        }
        if (seedUrls != null && !seedUrls.isEmpty()) {
            intent.putStringArrayListExtra(EXTRA_CREATOR_SEED_URLS, seedUrls);
        }
        if (seedImages != null && !seedImages.isEmpty()) {
            intent.putStringArrayListExtra(EXTRA_CREATOR_SEED_IMAGES, seedImages);
        }
        if (gallerySessionId != null && !gallerySessionId.trim().isEmpty()) {
            intent.putExtra(EXTRA_CREATOR_GALLERY_SESSION, gallerySessionId.trim());
        }
        return intent;
    }

    public static Intent createCreatorAvatarPicker(
            Activity activity,
            String title,
            String query,
            String fapelloProfileUrl,
            String gallerySessionId
    ) {
        return createCreatorAvatarPicker(
                activity,
                title,
                query,
                fapelloProfileUrl,
                gallerySessionId,
                query,
                null,
                null,
                null
        );
    }

    static Intent createCreatorAvatarPicker(
            Activity activity,
            String title,
            String query,
            String fapelloProfileUrl,
            String gallerySessionId,
            String galleryCacheKey,
            ArrayList<String> seedNames,
            ArrayList<String> seedUrls,
            ArrayList<String> seedImages
    ) {
        Intent intent = createCreatorGallery(
                activity,
                title,
                query,
                fapelloProfileUrl,
                gallerySessionId,
                galleryCacheKey,
                seedNames,
                seedUrls,
                seedImages
        );
        intent.putExtra(EXTRA_CREATOR_AVATAR_PICKER, true);
        return intent;
    }

    static String creatorProfileHint(NativeContentItem item) {
        if (item == null || item.url == null) return "";
        String url = item.url.trim();
        return isCreatorProfileHint(url) ? url : "";
    }

    private static boolean isCreatorProfileHint(String url) {
        return PawchiveRepository.isProfile(url) || FapelloRepository.isModelUrl(url) || OnlyHavenRepository.isOnlyHavenUrl(url)
                || WikiFeetRepository.isXProfileUrl(url);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        GalleryMediaTransition.requestWindowFeature(this);
        GalleryMediaTransition.configureSource(this);
        title = value(getIntent().getStringExtra(EXTRA_TITLE), "Browse");
        baseUrl = value(getIntent().getStringExtra(EXTRA_BASE_URL), CrazyShitRepository.HOME);
        memeMode = getIntent().getBooleanExtra(EXTRA_MEME_MODE, false);
        creatorAvatarPickerMode =
                getIntent().getBooleanExtra(EXTRA_CREATOR_AVATAR_PICKER, false);
        source = value(getIntent().getStringExtra(EXTRA_SOURCE), SOURCE_CRAZYSHIT);
        creatorQuery = value(getIntent().getStringExtra(EXTRA_BUNKR_CREATOR_QUERY), "");
        fapelloProfileUrl = value(getIntent().getStringExtra(EXTRA_FAPELLO_PROFILE_URL), "");
        creatorGalleryCacheKey = value(
                getIntent().getStringExtra(EXTRA_CREATOR_GALLERY_CACHE_KEY),
                creatorQuery
        );
        ArrayList<String> names = getIntent().getStringArrayListExtra(EXTRA_CREATOR_SEED_NAMES);
        ArrayList<String> urls = getIntent().getStringArrayListExtra(EXTRA_CREATOR_SEED_URLS);
        ArrayList<String> images = getIntent().getStringArrayListExtra(EXTRA_CREATOR_SEED_IMAGES);
        if (names != null) creatorSeedNames = new ArrayList<>(names);
        if (urls != null) creatorSeedUrls = new ArrayList<>(urls);
        if (images != null) creatorSeedImages = new ArrayList<>(images);
        ArrayList<String> aliases = getIntent().getStringArrayListExtra(EXTRA_CREATOR_ALIASES);
        if (aliases != null) creatorAliases = new ArrayList<>(aliases);
        creatorGallerySessionKey = CreatorGallerySpec.sessionKey(creatorQuery, fapelloProfileUrl,
                creatorGalleryCacheKey, creatorSeedNames, creatorSeedUrls, creatorAliases);
        if (!creatorQuery.isEmpty()) {
            String requestedKey = creatorGallerySessionKey;
            creatorGallerySessionKey = GalleryIndexWorker.resolvedKey(this,
                    creatorGallerySessionKey, fapelloProfileUrl, creatorGalleryCacheKey, creatorSeedUrls);
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.SESSION_REMAP, requestedKey.equals(creatorGallerySessionKey) ? 0 : 1);
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.IDENTITY_ALIASES, creatorAliases == null ? 0 : creatorAliases.size());
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.IDENTITY_SEEDS, creatorSeedUrls == null ? 0 : creatorSeedUrls.size());
        }
        shitTokReturnTransition = value(
                getIntent().getStringExtra(EXTRA_SHITTOK_RETURN_TRANSITION),
                ""
        );
        showDetailsMode = getIntent().getBooleanExtra(EXTRA_SHOW_DETAILS, false);
        showImageUrl = value(getIntent().getStringExtra(EXTRA_SHOW_IMAGE_URL), "");
        showDescription = value(getIntent().getStringExtra(EXTRA_SHOW_DESCRIPTION), "");
        albumUploader = value(getIntent().getStringExtra("album_uploader"), "");
        showKind = value(getIntent().getStringExtra(EXTRA_SHOW_KIND), NativeContentItem.KIND_SERIES);
        ArrayList<String> freshUrls =
                getIntent().getStringArrayListExtra(EXTRA_NOTIFICATION_FRESH_URLS);
        if (freshUrls != null) {
            for (String freshUrl : freshUrls) {
                String clean = value(freshUrl, "");
                if (!clean.isEmpty() && notificationFreshUrlSet.add(clean)) {
                    notificationFreshUrls.add(clean);
                }
            }
        }
        notificationFreshPendingFocus = state == null
                ? !notificationFreshUrls.isEmpty()
                : state.getBoolean(
                        "notification_fresh_pending_focus",
                        !notificationFreshUrls.isEmpty()
                );
        bunkrGallerySessionId = value(
                getIntent().getStringExtra(EXTRA_CREATOR_GALLERY_SESSION),
                ""
        );
        if (!creatorQuery.isEmpty()) {
            source = SOURCE_BUNKR;
            baseUrl = PawchiveRepository.isProfile(fapelloProfileUrl)
                    ? fapelloProfileUrl : BunkrRepository.searchUrl(creatorQuery);
        } else if (BunkrRepository.isAlbumUrl(baseUrl)) source = SOURCE_BUNKR;
        else if (EromeRepository.isAlbumUrl(baseUrl)) source = SOURCE_EROME;
        else if (WebVideoSourceRepository.isKaoticUrl(baseUrl)) source = SOURCE_KAOTIC;
        else if (BaddieHubRepository.isBaddieHubUrl(baseUrl)) source = SOURCE_BADDIEHUB;
        else if (XMegaDriveRepository.isCategoryUrl(baseUrl)) source = SOURCE_XMEGADRIVE;
        else if (EfuktRepository.isEfuktUrl(baseUrl)) source = SOURCE_EFUKT;
        // Native albums share the compact mixed-media grid; actual Shows keep episode chrome.
        if (isMixedMediaAlbum()) showDetailsMode = true;
        restoredBrowserState = state;
        if (state != null) {
            albumMediaFilter = AlbumMediaPresentation.normalize(
                    state.getInt("album_media_filter", AlbumMediaPresentation.ALL));
            if (isMixedMediaAlbum()) creatorGalleryColumns = state.getInt("album_columns", 0);
            if (isCreatorGallery() && !creatorAvatarPickerMode) creatorFilter = new CreatorGalleryFilter(
                    state.getString("creator_post_filter", ""), state.getInt("creator_post_order"));
        }
        episodeRangeStart = state == null
                ? 0
                : Math.max(0, state.getInt("episode_range_start", 0));
        if (state != null) {
            browserSnapshot = state.getString("browser_snapshot", browserSnapshot);
            bunkrGallerySessionId = state.getString("gallery_session", bunkrGallerySessionId);
        }
        if (isCreatorGallery() && !creatorAvatarPickerMode) {
            String indexedSession = GalleryIndexWorker.activeSession(this, creatorGallerySessionKey);
            if (!indexedSession.isEmpty()) {
                BunkrGallerySessionStore.Snapshot swipeSession = wantsShitTokReturn()
                        && !bunkrGallerySessionId.isEmpty()
                        ? BunkrGallerySessionStore.snapshot(bunkrGallerySessionId) : null;
                if (!isMatchingCreatorSession(swipeSession) || swipeSession.items.isEmpty())
                    bunkrGallerySessionId = indexedSession;
            }
        }
        buildUi();
        if (isCreatorGallery()) BunkrGallerySessionStore.pin(bunkrGallerySessionId);
        if (state == null) {
            BunkrGallerySessionStore.Snapshot warm = isCreatorGallery()
                    ? BunkrGallerySessionStore.snapshot(bunkrGallerySessionId) : null;
            if (isMatchingCreatorSession(warm) && !warm.items.isEmpty()) {
                showHotCreatorSnapshot(warm);
            } else if (isCreatorGallery() && !bunkrGallerySessionId.isEmpty()) {
                // A persisted hot-gallery id can survive process death. Restore it off the UI
                // thread, paint it immediately, then continue refreshing in the background.
                loading = true;
                progress.setVisibility(View.VISIBLE);
                if (gallerySkeleton != null && !GalleryIndexWorker.ready(this, creatorGallerySessionKey, bunkrGallerySessionId))
                    gallerySkeleton.setVisibility(View.VISIBLE);
                if (GalleryIndexWorker.ready(this, creatorGallerySessionKey, bunkrGallerySessionId))
                    progress.setVisibility(View.GONE);
                String restoreId = bunkrGallerySessionId;
                io.execute(() -> {
                    BunkrGallerySessionStore.Snapshot restored =
                            GalleryIndexWorker.restoreQueuedSession(this, creatorGallerySessionKey, restoreId);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || !restoreId.equals(bunkrGallerySessionId)) return;
                        loading = false;
                        if (isMatchingCreatorSession(restored) && !restored.items.isEmpty()) {
                            showHotCreatorSnapshot(restored);
                        } else if (isMatchingCreatorSession(restored)) {
                            currentPage = restored.currentPage;
                            endReached = restored.endReached;
                            load(false);
                        } else {
                            reload();
                        }
                    });
                });
            } else {
                load(false);
            }
        } else {
            restoreBrowser();
        }
    }

    private boolean isMatchingCreatorSession(BunkrGallerySessionStore.Snapshot snapshot) {
        return snapshot != null && creatorGallerySessionKey.equals(snapshot.creatorQuery);
    }

    private void showHotCreatorSnapshot(BunkrGallerySessionStore.Snapshot warm) {
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.SESSION_REUSED, warm.items.size());
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.GALLERY_END, warm.endReached ? 1 : 0);
        replaceBunkrItems(warm.items);
        currentPage = warm.currentPage;
        endReached = warm.endReached;
        progress.setVisibility(View.GONE);
        if (gallerySkeleton != null) gallerySkeleton.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        refresh.setRefreshing(false);
        if (!endReached && !preparedOffline()) {
            // Render first. The follow-up request happens after this frame so cached content is
            // never held behind a network refresh.
            recyclerOrCreatorPager().post(() -> load(true));
        }
    }

    private View recyclerOrCreatorPager() {
        if (creatorTabsPager != null) return creatorTabsPager;
        if (recycler != null) return recycler;
        return refresh;
    }

    private void buildUi() {
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(Color.BLACK);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        // Match the immersive controller's final 56dp bar before its delayed passes.
        int actionHeight = dp(isCreatorGallery() ? 48 : 52);
        int verticalPadding = dp(isCreatorGallery() ? 4 : 6);
        top.setPadding(dp(8), verticalPadding, dp(8), verticalPadding);
        top.setBackgroundColor(Color.BLACK);

        TextView back = text("‹", 34, Color.WHITE);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Back");
        back.setOnClickListener(v -> finishToShitTok());
        top.addView(back, new LinearLayout.LayoutParams(dp(48), actionHeight));

        TextView heading = text(isCreatorGallery() ? "OnlyFap" : isMixedMediaAlbum() ? "Album" : showDetailsMode ? "Shows" : title, 20, Color.WHITE);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setSingleLine(true);
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (!isCreatorGallery()) top.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
        else {
            creatorToolbar=top;
            compactCreatorAvatar=new FrameLayout(this);
            compactCreatorAvatar.setVisibility(View.GONE);
            compactCreatorAvatar.setContentDescription("Return to creator profile");
            compactCreatorAvatar.setOnClickListener(v->scrollCreatorToTop());
            ZeroChillMotion.installPressFeedback(compactCreatorAvatar);
            top.addView(compactCreatorAvatar,new LinearLayout.LayoutParams(dp(40),actionHeight));
            compactCreatorIdentity=new LinearLayout(this);
            compactCreatorIdentity.setOrientation(LinearLayout.VERTICAL);
            compactCreatorIdentity.setGravity(Gravity.CENTER_VERTICAL);
            compactCreatorIdentity.setPadding(dp(4),0,dp(4),0);
            heading.setText(title);heading.setTextSize(16);
            compactCreatorIdentity.addView(heading,new LinearLayout.LayoutParams(-1,-2));
            compactCreatorCount=text("Gallery",11,Color.rgb(174,174,182));
            compactCreatorCount.setSingleLine(true);
            compactCreatorCount.setEllipsize(android.text.TextUtils.TruncateAt.END);
            compactCreatorIdentity.addView(compactCreatorCount,new LinearLayout.LayoutParams(-1,-2));
            compactCreatorIdentity.setVisibility(View.INVISIBLE);
            compactCreatorIdentity.setOnClickListener(v->scrollCreatorToTop());
            compactCreatorIdentity.setContentDescription(title+", return to top");
            top.addView(compactCreatorIdentity,new LinearLayout.LayoutParams(0,actionHeight,1f));
        }

        if (isCreatorGallery()) {
            compactCreatorFavorite = new FrameLayout(this);
            compactCreatorFavorite.setTag("creator_favorite_compact");
            compactCreatorFavorite.setVisibility(View.GONE);
            top.addView(compactCreatorFavorite, new LinearLayout.LayoutParams(dp(48), actionHeight));
            if(!creatorAvatarPickerMode){
                compactCacheAction=new ImageView(this);
                compactCacheAction.setImageResource(R.drawable.ic_smart_cache_bolt);
                compactCacheAction.setColorFilter(AppearanceTheme.accent(this));
                compactCacheAction.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                compactCacheAction.setPadding(dp(12),dp(12),dp(12),dp(12));
                compactCacheAction.setTag("creator_cache_compact");
                compactCacheAction.setVisibility(View.GONE);
                compactCacheAction.setContentDescription("Prepare gallery in the background");
                compactCacheAction.setOnClickListener(v->{dismissCacheTip();markCacheTipSeen();requestGalleryIndex();});
                ZeroChillMotion.installPressFeedback(compactCacheAction);
                top.addView(compactCacheAction,new LinearLayout.LayoutParams(dp(48),actionHeight));
                compactGalleryOptions=text("⋮",24,Color.WHITE);
                compactGalleryOptions.setTag("creator_options_compact");
                compactGalleryOptions.setGravity(Gravity.CENTER);
                compactGalleryOptions.setVisibility(View.GONE);
                compactGalleryOptions.setContentDescription("Gallery options");
                compactGalleryOptions.setOnClickListener(this::showCompactGalleryOptions);
                top.addView(compactGalleryOptions,new LinearLayout.LayoutParams(dp(40),actionHeight));
            }
        }

        if (isMixedMediaAlbum()) {
            if (restoredBrowserState != null) beforeAlbumSearch = restoredBrowserState.getParcelable("album_before_search");
            albumDiscovery = new AlbumDiscovery(this, baseUrl, top, heading, restoredBrowserState,
                    this::saveAlbumBookmark, this::filterAlbum);
        }
        TextView options = text("⋮", 28, Color.rgb(220, 220, 226));
        options.setGravity(Gravity.CENTER);
        options.setContentDescription("Feed options");
        options.setOnClickListener(this::showOptions);
        if (!showDetailsMode && !isCreatorGallery()) top.addView(options, new LinearLayout.LayoutParams(dp(48), actionHeight));
        if ((!showDetailsMode || isMixedMediaAlbum()) && !isCreatorGallery()) shell.addView(top, new LinearLayout.LayoutParams(-1, dp(isCreatorGallery() ? 56 : 64)));

        FrameLayout body = new FrameLayout(this);
        if (isCreatorGallery()) {
            CoordinatorLayout coordinator = new CoordinatorLayout(this);
            coordinator.setBackgroundColor(Color.BLACK);
            shell.addView(coordinator, new LinearLayout.LayoutParams(-1, 0, 1f));

            creatorAppBar = new AppBarLayout(this);
            creatorAppBar.setBackgroundColor(Color.BLACK);
            creatorAppBar.setElevation(0f);
            creatorAppBar.setLiftOnScroll(false);
            CoordinatorLayout.LayoutParams appBarParams =
                    new CoordinatorLayout.LayoutParams(-1, -2);
            appBarParams.gravity = Gravity.TOP;
            coordinator.addView(creatorAppBar, appBarParams);

            creatorProfile = new CreatorProfileHeader(
                    this,
                    title,
                    creatorQuery,
                    fapelloProfileUrl,
                    creatorGalleryCacheKey,
                    creatorAliases
            );
            creatorProfile.seedSwipeBanner(ShitTokTransitionSnapshotStore.galleryArtwork(
                    shitTokReturnTransition, bunkrGallerySessionId));
            creatorProfile.bindCompactFavorite(compactCreatorFavorite,compactCreatorAvatar);
            if(!creatorAvatarPickerMode){
                creatorProfile.bindShare();
                creatorProfile.bindCacheProgress(creatorGallerySessionKey);
                galleryIndexAction=creatorProfile.cacheAction(()->{dismissCacheTip();markCacheTipSeen();requestGalleryIndex();});
            }
            AppBarLayout.LayoutParams profileParams =
                    new AppBarLayout.LayoutParams(-1, dp(CreatorProfileHeader.HERO_HEIGHT_DP));
            profileParams.setScrollFlags(
                    AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL |
                            AppBarLayout.LayoutParams.SCROLL_FLAG_EXIT_UNTIL_COLLAPSED
            );
            creatorAppBar.addView(creatorProfile, profileParams);

            if (!notificationFreshUrls.isEmpty()) {
                TextView notificationContext = text(
                        notificationFreshUrls.size() == 1
                                ? "FROM UPDATES  •  1 NEW ITEM"
                                : "FROM UPDATES  •  " + notificationFreshUrls.size() + " NEW ITEMS",
                        11,
                        AppearanceTheme.accent(this)
                );
                notificationContext.setGravity(Gravity.CENTER);
                notificationContext.setTypeface(null, android.graphics.Typeface.BOLD);
                notificationContext.setPadding(dp(12), dp(5), dp(12), dp(7));
                notificationContext.setContentDescription(
                        notificationFreshUrls.size() + " new OnlyFap items from Updates"
                );
                AppBarLayout.LayoutParams notificationParams =
                        new AppBarLayout.LayoutParams(-1, dp(32));
                notificationParams.setScrollFlags(AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL);
                creatorAppBar.addView(notificationContext, notificationParams);
            }

            galleryControls = new CreatorGalleryControls(this, this::showGalleryLayouts,
                    creatorAvatarPickerMode ? null : v -> showCreatorFilter());
            galleryControls.describeFilter(creatorFilter);
            creatorTabs = galleryControls.tabs;
            creatorAppBar.addView(galleryControls, new AppBarLayout.LayoutParams(-1, -2));

            creatorAppBar.addOnOffsetChangedListener((appBar, verticalOffset) -> {
                if (creatorProfile == null) return;
                float progress = Math.min(
                        1f,
                        Math.abs(verticalOffset) / (float) Math.max(1, dp(
                                CreatorProfileHeader.HERO_HEIGHT_DP - CreatorProfileHeader.OVERLAY_HEIGHT_DP))
                );
                // ScrollingViewBehavior sizes the body for the collapsed header. Center status
                // views in the part of that body actually visible under the expanded header.
                float statusOffset = -Math.max(0, appBar.getTotalScrollRange() + verticalOffset) / 2f;
                if (this.progress != null) this.progress.setTranslationY(statusOffset);
                if (empty != null) empty.setTranslationY(statusOffset);
                creatorProfile.setAlpha(1f - progress);
                creatorProfile.setExpanded(progress < .99f);
                if(progress>.2f)dismissCacheTip();
                boolean showFavorite = progress >= .99f || creatorProfile.isFavoriteOffscreen(verticalOffset);
                if(creatorCollapsed!=showFavorite){
                    creatorCollapsed=showFavorite;
                    compactCreatorIdentity.setVisibility(showFavorite?View.VISIBLE:View.INVISIBLE);
                    compactCreatorAvatar.setVisibility(showFavorite?View.VISIBLE:View.GONE);
                    if(compactGalleryOptions!=null)compactGalleryOptions.setVisibility(showFavorite?View.VISIBLE:View.GONE);
                    creatorToolbar.setBackgroundColor(showFavorite ? 0xfa100c18 : Color.TRANSPARENT);
                    updateCompactCacheAction();
                }
                if (showFavorite && compactCreatorFavorite.getVisibility() != View.VISIBLE) {
                    compactCreatorFavorite.setVisibility(View.VISIBLE);
                    compactCreatorFavorite.setAlpha(0f);
                    compactCreatorFavorite.animate().alpha(1f).setDuration(
                            ZeroChillMotion.animationsEnabled(this) ? ZeroChillMotion.QUICK_MS : 0).start();
                } else if (!showFavorite) {
                    compactCreatorFavorite.animate().cancel();
                    compactCreatorFavorite.setVisibility(View.GONE);
                }
            });

            CoordinatorLayout.LayoutParams bodyParams =
                    new CoordinatorLayout.LayoutParams(-1, -1);
            bodyParams.setBehavior(new AppBarLayout.ScrollingViewBehavior());
            coordinator.addView(body, bodyParams);
        } else if (isMixedMediaAlbum()) {
            CoordinatorLayout coordinator = new CoordinatorLayout(this);
            shell.addView(coordinator, new LinearLayout.LayoutParams(-1, 0, 1f));
            albumAppBar = new AppBarLayout(this);
            albumAppBar.setBackgroundColor(Color.BLACK);
            albumAppBar.setStateListAnimator(null);
            AppBarLayout.LayoutParams params = new AppBarLayout.LayoutParams(-1, -2);
            params.setScrollFlags(AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL
                    | AppBarLayout.LayoutParams.SCROLL_FLAG_ENTER_ALWAYS);
            albumAppBar.addView(buildCompactAlbumHeader(), params);
            coordinator.addView(albumAppBar, new CoordinatorLayout.LayoutParams(-1, -2));
            CoordinatorLayout.LayoutParams content = new CoordinatorLayout.LayoutParams(-1, -1);
            content.setBehavior(new AppBarLayout.ScrollingViewBehavior());
            coordinator.addView(body, content);
        } else if (showDetailsMode) {
            CoordinatorLayout coordinator = new CoordinatorLayout(this);
            coordinator.setBackgroundColor(Color.BLACK);
            shell.addView(coordinator, new LinearLayout.LayoutParams(-1, 0, 1f));

            showDetailsAppBar = new AppBarLayout(this);
            showDetailsAppBar.setBackgroundColor(Color.BLACK);
            showDetailsAppBar.setElevation(0f);
            showDetailsAppBar.setLiftOnScroll(false);
            CoordinatorLayout.LayoutParams appBarParams =
                    new CoordinatorLayout.LayoutParams(-1, -2);
            appBarParams.gravity = Gravity.TOP;
            coordinator.addView(showDetailsAppBar, appBarParams);

            showDetailsHeader = new ShowDetailsHeader(
                    this,
                    title,
                    showSourceLabel(),
                    showDescription,
                    baseUrl,
                    showImageUrl,
                    this::playSeries
            );
            boolean officialSeries = SeriesArtwork.applies(baseUrl);
            if (officialSeries) {
                showDetailsHeader.setSeriesMetadata(new SeriesArtwork(
                        getIntent().getStringExtra(EXTRA_SERIES_LOGO),
                        getIntent().getStringExtra(EXTRA_SERIES_EPISODES),
                        getIntent().getStringExtra(EXTRA_SERIES_VIEWS), showDescription,
                        getIntent().getStringExtra(EXTRA_SERIES_POSTER)));
                showDetailsHeader.setSeriesMetadata(SeriesArtwork.details(baseUrl));
            }
            NativeContentItem collection = new NativeContentItem(showKind, title, baseUrl,
                    showImageUrl, "", albumUploader, "", showDescription);
            ShitTokShareSheet.attach(showDetailsHeader, () -> collection);
            ImageView share = new ImageView(this);
            share.setImageResource(R.drawable.ic_action_share);
            share.setPadding(dp(13), dp(13), dp(13), dp(13));
            share.setContentDescription("Share " + title);
            share.setOnClickListener(v -> ShitTokShareSheet.share(this, collection));
            ZeroChillMotion.installPressFeedback(share);
            ZeroChillMotion.installPressFeedback(back);
            top.addView(share, new LinearLayout.LayoutParams(dp(48), dp(48)));
            // Retain a toolbar-height collapsed strip, with artwork beginning at y=0.
            showDetailsHeader.setMinimumHeight(dp(64));
            AppBarLayout.LayoutParams headerParams =
                    new AppBarLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
            headerParams.setScrollFlags(
                    AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL |
                            AppBarLayout.LayoutParams.SCROLL_FLAG_EXIT_UNTIL_COLLAPSED
            );
            showDetailsAppBar.addView(showDetailsHeader, headerParams);
            showDetailsAppBar.addOnOffsetChangedListener((appBar, verticalOffset) -> {
                if (showDetailsHeader == null) return;
                float progress = Math.min(
                        1f,
                        Math.abs(verticalOffset) / (float) Math.max(1, appBar.getTotalScrollRange())
                );
                boolean collapsed = progress >= .78f;
                String label = collapsed ? title : "Shows";
                if (!label.contentEquals(heading.getText())) heading.setText(label);
                showDetailsHeader.setImportantForAccessibility(collapsed
                        ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                showDetailsHeader.setAlpha(1f - progress);
                showsToolbarBlack.setAlpha(Math.round(255f * progress * progress));
            });

            CoordinatorLayout.LayoutParams bodyParams =
                    new CoordinatorLayout.LayoutParams(-1, -1);
            bodyParams.setBehavior(new AppBarLayout.ScrollingViewBehavior());
            coordinator.addView(body, bodyParams);
        } else {
            shell.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        }

        refresh = new ZeroChillRefreshLayout(this);
        refresh.setColorSchemeColors(AppearanceTheme.accent(this));
        refresh.setOnRefreshListener(this::reload);
        if (showDetailsMode && !isMixedMediaAlbum()) {
            LinearLayout episodeBar = new LinearLayout(this);
            episodeBar.setOrientation(LinearLayout.HORIZONTAL);
            episodeBar.setGravity(Gravity.CENTER_VERTICAL);
            episodeBar.setMinimumHeight(dp(58));
            episodeBar.setPadding(dp(16), dp(5), dp(12), dp(5));
            episodeBar.setBackgroundColor(Color.BLACK);

            TextView section = text("EPISODES", 12, AppearanceTheme.accent(this));
            section.setTypeface(null, android.graphics.Typeface.BOLD);
            section.setLetterSpacing(0.10f);
            ZeroChillTypography.heading(section);
            section.setGravity(Gravity.CENTER_VERTICAL);
            episodeBar.addView(section, new LinearLayout.LayoutParams(0, -1, 1f));

            if (isMixedMediaAlbum() && !isEromeAlbum()) {
                albumImagesAction = text("Pictures", 12, AppearanceTheme.accent(this));
                albumImagesAction.setGravity(Gravity.CENTER);
                styleEpisodeControl(albumImagesAction, false);
                albumImagesAction.setVisibility(View.GONE);
                albumImagesAction.setOnClickListener(v -> openAlbumPictures());
                episodeBar.addView(albumImagesAction, new LinearLayout.LayoutParams(-2, dp(48)));
            }

            episodeRangeAction = text("1–10", 13, Color.WHITE);
            episodeRangeAction.setTypeface(null, android.graphics.Typeface.BOLD);
            episodeRangeAction.setGravity(Gravity.CENTER);
            styleEpisodeControl(episodeRangeAction, false);
            episodeRangeAction.setContentDescription("Choose episode range");
            episodeRangeAction.setVisibility(View.GONE);
            episodeRangeAction.setOnClickListener(v -> showEpisodeRangePicker());
            episodeRangeAction.setCompoundDrawablePadding(dp(6));
            episodeRangeAction.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    0, 0, R.drawable.ic_shittok_mix_chevron, 0);
            episodeBar.addView(episodeRangeAction, new LinearLayout.LayoutParams(-2, dp(48)));
            showsEpisodeBar = episodeBar;
            body.addView(refresh, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout episodePager = new LinearLayout(this);
            episodePager.setOrientation(LinearLayout.VERTICAL);
            episodePager.setGravity(Gravity.CENTER);
            episodePager.setBackgroundColor(Color.BLACK);
            episodePager.setPadding(dp(16), dp(12), dp(16), dp(16));
            View divider = new View(this);
            divider.setBackgroundColor(Color.argb(110, Color.red(AppearanceTheme.accent(this)),
                    Color.green(AppearanceTheme.accent(this)), Color.blue(AppearanceTheme.accent(this))));
            LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(1));
            dividerParams.bottomMargin = dp(10);
            episodePager.addView(divider, dividerParams);
            episodePrevious = episodePageButton("‹ Previous 10", -1);
            episodePageSummary = text("", 13,
                    ZeroChillUi.color(this, R.color.zc_text_secondary));
            episodePageSummary.setGravity(Gravity.CENTER);
            episodeNext = episodePageButton("Next 10 ›", 1);
            episodePageSummary.setPadding(0, 0, 0, dp(10));
            episodePager.addView(episodePageSummary, new LinearLayout.LayoutParams(-1, -2));
            episodeControls = new LinearLayout(this);
            episodeControls.setGravity(Gravity.CENTER_VERTICAL);
            episodeControls.setBackgroundColor(Color.TRANSPARENT);
            episodeControls.addView(episodePrevious, new LinearLayout.LayoutParams(0, -2, 1f));
            View gap = new View(this);
            episodeControls.addView(gap, new LinearLayout.LayoutParams(dp(8), 1));
            episodeControls.addView(episodeNext, new LinearLayout.LayoutParams(0, -2, 1f));
            episodePager.addView(episodeControls, new LinearLayout.LayoutParams(-1, -2));
            episodeLoadMore = text("Load more videos", 12, AppearanceTheme.accent(this));
            episodeLoadMore.setGravity(Gravity.CENTER);
            styleEpisodeControl(episodeLoadMore, true);
            episodeLoadMore.setOnClickListener(v -> {
                episodePrefetchFailedPage = -1;
                load(true);
            });
            episodeLoadMore.setVisibility(View.GONE);
            episodeLoadMore.setMinHeight(dp(48));
            LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(-1, -2);
            moreParams.topMargin = dp(8);
            episodePager.addView(episodeLoadMore, moreParams);
            episodeEnd = text("End of episodes", 12,
                    ZeroChillUi.color(this, R.color.zc_text_secondary));
            episodeEnd.setGravity(Gravity.CENTER);
            episodeEnd.setVisibility(View.GONE);
            episodePager.addView(episodeEnd, new LinearLayout.LayoutParams(-1, dp(32)));
            showsEpisodePager = episodePager;
        } else {
            body.addView(refresh, new FrameLayout.LayoutParams(-1, -1));
        }

        if (usesAlbumSession()) {
            if (bunkrGallerySessionId == null || bunkrGallerySessionId.isEmpty()) {
                String warmId = isCreatorGallery()
                        ? BunkrGallerySessionStore.recentCreator(creatorGallerySessionKey) : null;
                bunkrGallerySessionId = warmId != null ? warmId : isCreatorGallery()
                        ? BunkrGallerySessionStore.createCreator(
                                title,
                                baseUrl,
                                creatorGallerySessionKey
                        )
                        : BunkrGallerySessionStore.create(title, baseUrl);
                if (isCreatorGallery() && warmId == null) creatorGalleryRepository.reset(
                        bunkrGallerySessionId,
                        creatorQuery,
                        fapelloProfileUrl,
                        title,
                        creatorSeedNames,
                        creatorSeedUrls,
                        creatorSeedImages,
                        creatorAliases
                );
            }
            if (isCreatorGallery()) buildCreatorTabs();
            else if (isMixedMediaAlbum()) {
                recycler = createRecycler();
                albumGridAdapter = createBunkrGalleryAdapter(true);
                recycler.setAdapter(albumGridAdapter);
                refresh.setOnChildScrollUpCallback((parent, child) ->
                        albumAppBar.getTop() < 0 || recycler.canScrollVertically(-1));
                applyCreatorGalleryLayout(recycler);
                attachCreatorGalleryPinch(recycler);
                attachGalleryScrollListener(recycler, albumGridAdapter);
                refresh.addView(recycler, new SwipeRefreshLayout.LayoutParams(-1, -1));
            } else if (!showDetailsMode) {
                recycler = createRecycler();
                bunkrGalleryAdapter = createBunkrGalleryAdapter(false);
                recycler.setAdapter(bunkrGalleryAdapter);
                refresh.addView(recycler, new SwipeRefreshLayout.LayoutParams(-1, -1));
                attachGalleryScrollListener(recycler, bunkrGalleryAdapter);
            }
        }
        if (!isMixedMediaAlbum() && (!isBunkr() || showDetailsMode)) {
            recycler = createRecycler();
            adapter = new NativeFeedAdapter(this, new NativeFeedAdapter.Listener() {
                @Override
                public void onOpen(NativeContentItem item) {
                    if (item == null || item.isSection()) return;
                    if (memeMode || item.isMeme()) openMeme(item);
                    else openVideo(item);
                }

                @Override
                public void onOpen(NativeContentItem item, View sourceView) {
                    if (item == null || item.isSection()) return;
                    if (memeMode || item.isMeme()) openMeme(item);
                    else openVideo(item, -1L, sourceView);
                }

                @Override
                public void onLongPress(NativeContentItem item, View anchor) {
                    if (item == null || item.isSection()) return;
                    showItemMenu(item, anchor);
                }

                @Override
                public void onComments(NativeContentItem item) {
                    if (item == null || item.isSection() || memeMode || !supportsComments()) return;
                    new InlineCommentsDialog(
                            NativeFeedBrowserActivity.this,
                            item.url,
                            item.title,
                            item.comments,
                            null
                    ).show();
                }
            });
            adapter.setEpisodePresentation(showDetailsMode);
            if (showDetailsMode && SeriesArtwork.applies(baseUrl)) adapter.setSeriesTitle(title);
            if (showDetailsMode) {
                recycler.setPadding(0, 0, 0, dp(18));
                ConcatAdapter.Config config = new ConcatAdapter.Config.Builder()
                        .setStableIdMode(ConcatAdapter.Config.StableIdMode.ISOLATED_STABLE_IDS).build();
                recycler.setAdapter(new ConcatAdapter(config,
                        new SingleViewAdapter(showsEpisodeBar), adapter,
                        new SingleViewAdapter(showsEpisodePager)));
            } else recycler.setAdapter(adapter);
            refresh.addView(recycler, new SwipeRefreshLayout.LayoutParams(-1, -1));
            attachFeedScrollListener(recycler);
        }
        applyLayout();

        if (isCreatorGallery()) {
            gallerySkeleton = new CreatorGallerySkeleton(this);
            gallerySkeleton.setColumns(creatorGalleryColumnCount());
            body.addView(gallerySkeleton, new FrameLayout.LayoutParams(-1, -1));
        }
        progress = isCreatorGallery()
                ? new ZeroChillLoadingView(this, "Loading gallery...", true)
                : new ZeroChillLoadingView(this, null);
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(
                dp(isCreatorGallery() ? 160 : 72), dp(isCreatorGallery() ? 132 : 72));
        progressParams.gravity = Gravity.CENTER;
        body.addView(progress, progressParams);
        progress.setVisibility(View.GONE);

        empty = text("", 15, Color.rgb(190, 190, 198));
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(28), dp(28), dp(28), dp(28));
        empty.setVisibility(View.GONE);
        empty.setOnClickListener(v -> {
            if (eromeNeedsVerification && isEromeAlbum()) {
                EromeRepository.openForVerification(this, baseUrl);
                return;
            }
            if (isCreatorGallery()) {
                if (loading || restoringBrowser) return;
                if (!creatorFilter.query.isEmpty() && itemCount() > 0 && (endReached || currentPage == 0)) {
                    showCreatorFilter();
                    return;
                }
                if (shouldRestartEmptyCreator()) reload();
                else if (!endReached && currentPage > 0) load(true);
                else if (itemCount() == 0) reload();
            }
            else if (showDetailsMode) reload();
            else openWebsite(baseUrl);
        });
        if (ownsShowsDetailChrome() || isCreatorGallery()) {
            empty.setTextColor(AppearanceTheme.primaryText(this));
            empty.setLineSpacing(dp(6), 1f);
            empty.setBackground(BrowseUi.rounded(this, AppearanceTheme.surface(this), 16));
            empty.setPadding(dp(22), dp(16), dp(22), dp(16));
            empty.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            ZeroChillMotion.installPressFeedback(empty);
            FrameLayout.LayoutParams retry = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
            retry.setMargins(dp(16), 0, dp(16), 0);
            body.addView(empty, retry);
        } else body.addView(empty, new FrameLayout.LayoutParams(-1, -1));

        View root = isCreatorGallery() ? wrapCreatorGalleryChrome(shell, top)
                : showDetailsMode && !isMixedMediaAlbum() ? wrapShowDetailsOled(shell, top) : shell;
        if (isCreatorGallery() && CreatorGalleryTransition.ownsRevealWindow(this)) {
            creatorGalleryReveal = new CreatorGalleryReveal(this, root,
                    !GalleryIndexWorker.ready(this, creatorGallerySessionKey, bunkrGallerySessionId)
                            && CreatorGalleryTransition.shouldAnimate(this, restoredBrowserState != null));
            setContentView(creatorGalleryReveal);
        } else if (wantsShitTokReturn()) {
            installShitTokReturnSurface(root);
        } else {
            setContentView(root);
        }
    }

    boolean ownsCreatorGalleryChrome() { return isCreatorGallery(); }

    private View wrapCreatorGalleryChrome(LinearLayout shell, LinearLayout toolbar) {
        FrameLayout root = new FrameLayout(this);
        root.setTag("creator_gallery_chrome");
        root.setBackgroundColor(Color.BLACK);
        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        toolbar.setTag("creator_gallery_overlay");
        toolbar.setBackgroundColor(Color.TRANSPARENT);
        View back = toolbar.getChildAt(0);
        android.graphics.drawable.GradientDrawable backSurface = BrowseUi.rounded(this, 0xdc140e21, 24);
        backSurface.setStroke(dp(1), 0x48ffffff);
        back.setBackground(backSurface);
        ZeroChillMotion.installPressFeedback(back);
        root.addView(toolbar, new FrameLayout.LayoutParams(-1, dp(CreatorProfileHeader.OVERLAY_HEIGHT_DP), Gravity.TOP));
        return root;
    }

    boolean ownsShowsDetailChrome() { return showDetailsMode && !isMixedMediaAlbum(); }

    private View wrapShowDetailsOled(LinearLayout shell, View toolbar) {
        View content = shell.getChildAt(0);
        shell.removeView(content);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        showsToolbar = toolbar;
        showsToolbarBlack.setAlpha(0);
        toolbar.setBackground(new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[] {
                        new android.graphics.drawable.GradientDrawable(
                                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                                new int[] {Color.argb(170, 0, 0, 0), Color.TRANSPARENT}),
                        showsToolbarBlack
                }));
        root.addView(toolbar, new FrameLayout.LayoutParams(-1, dp(64), Gravity.TOP));
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets gestures = insets.getInsetsIgnoringVisibility(
                    WindowInsetsCompat.Type.mandatorySystemGestures());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, gestures.bottom));
            return insets;
        });
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { ViewCompat.requestApplyInsets(view); }
            @Override public void onViewDetachedFromWindow(View view) { }
        });
        if (restoredBrowserState != null && restoredBrowserState.containsKey("show_app_bar_offset")) {
            int offset = restoredBrowserState.getInt("show_app_bar_offset");
            content.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View view, int l, int t, int r, int b,
                        int oldL, int oldT, int oldR, int oldB) {
                    if (showDetailsAppBar.getTotalScrollRange() == 0) return;
                    view.removeOnLayoutChangeListener(this);
                    CoordinatorLayout.LayoutParams params =
                            (CoordinatorLayout.LayoutParams) showDetailsAppBar.getLayoutParams();
                    AppBarLayout.Behavior behavior = (AppBarLayout.Behavior) params.getBehavior();
                    if (behavior != null) behavior.onNestedPreScroll(
                            (CoordinatorLayout) content, showDetailsAppBar, recycler, 0,
                            -offset - Math.abs(behavior.getTopAndBottomOffset()), new int[2],
                            ViewCompat.TYPE_NON_TOUCH);
                }
            });
        }
        return root;
    }

    /** Flat section and paging rows belong to the RecyclerView, never an overlay. */
    private static final class SingleViewAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final View view;
        SingleViewAdapter(View view) { this.view = view; setHasStableIds(true); }
        @Override public long getItemId(int position) { return 0L; }
        @NonNull @Override public RecyclerView.ViewHolder onCreateViewHolder(
                @NonNull ViewGroup parent, int type) {
            view.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new RecyclerView.ViewHolder(view) { };
        }
        @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) { }
        @Override public int getItemCount() { return 1; }
    }

    private void installShitTokReturnSurface(View content) {
        shitTokTransitionHost = new FrameLayout(this);
        shitTokTransitionHost.setBackgroundColor(Color.BLACK);

        shitTokReturnSnapshot = new ImageView(this);
        shitTokReturnSnapshot.setScaleType(ImageView.ScaleType.FIT_XY);
        shitTokReturnSnapshot.setBackgroundColor(Color.BLACK);
        shitTokReturnSnapshot.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO
        );
        shitTokTransitionHost.addView(
                shitTokReturnSnapshot,
                new FrameLayout.LayoutParams(-1, -1)
        );

        shitTokTransitionContent = content;
        shitTokTransitionContent.setElevation(dp(10));
        shitTokTransitionHost.addView(
                shitTokTransitionContent,
                new FrameLayout.LayoutParams(-1, -1)
        );
        setContentView(shitTokTransitionHost);
        refreshShitTokReturnSnapshot(0);
        Bitmap galleryFrame = ShitTokTransitionSnapshotStore.galleryPreview(shitTokReturnTransition);
        if (galleryFrame != null && !galleryFrame.isRecycled()) {
            creatorHandoffPreview = new ImageView(this);
            creatorHandoffPreview.setScaleType(ImageView.ScaleType.FIT_XY);
            creatorHandoffPreview.setImageBitmap(galleryFrame);
            creatorHandoffPreview.setElevation(dp(11));
            creatorHandoffPreview.setImportantForAccessibility(
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            shitTokTransitionHost.addView(creatorHandoffPreview,
                    new FrameLayout.LayoutParams(-1, -1));
            // A failed thumbnail request must not leave a frozen preview over an
            // otherwise usable gallery. The normal path removes it on the first ready draw.
            shitTokTransitionHost.postDelayed(() -> {
                if (creatorHandoffPreview != null) clearCreatorHandoffPreview();
            }, 2000L);
            shitTokTransitionHost.getViewTreeObserver().addOnPreDrawListener(
                    new ViewTreeObserver.OnPreDrawListener() {
                        @Override public boolean onPreDraw() {
                            if (creatorHandoffPreview == null) {
                                shitTokTransitionHost.getViewTreeObserver()
                                        .removeOnPreDrawListener(this);
                                return true;
                            }
                            if (creatorGalleryFirstFrameReady()) {
                                shitTokTransitionHost.getViewTreeObserver()
                                        .removeOnPreDrawListener(this);
                                if (ZeroChillMotion.animationsEnabled(NativeFeedBrowserActivity.this)) {
                                    creatorHandoffPreview.animate().alpha(0f).setDuration(100L)
                                            .withEndAction(NativeFeedBrowserActivity.this::clearCreatorHandoffPreview)
                                            .start();
                                    return true;
                                }
                                clearCreatorHandoffPreview();
                                return false;
                            }
                            return true;
                        }
                    });
        }
    }

    private void clearCreatorHandoffPreview() {
        if (creatorHandoffPreview == null) return;
        ImageView cover = creatorHandoffPreview;
        creatorHandoffPreview = null;
        cover.animate().withEndAction(null).cancel();
        cover.setImageDrawable(null);
        shitTokTransitionHost.removeView(cover);
    }

    private boolean creatorGalleryFirstFrameReady() {
        if (isMixedMediaAlbum()) {
            if (recycler == null || albumGridAdapter == null || recycler.getWidth() == 0) return false;
            if (albumGridAdapter.size() == 0) return progress == null || progress.getVisibility() != View.VISIBLE;
            return recycler.getChildCount() > 0;
        }
        RecyclerView first = creatorTabRecyclers[CREATOR_TAB_ALL];
        BunkrGalleryAdapter galleryAdapter = creatorTabAdapters[CREATOR_TAB_ALL];
        if (first == null || galleryAdapter == null || first.getWidth() == 0) return false;
        if (galleryAdapter.size() == 0) return !loading;
        if (first.getChildCount() == 0) return false;
        // A partially prepared gallery can have real artwork after a missing first tile.
        for (int i = 0; i < first.getChildCount(); i++) {
            View tile = first.getChildAt(i);
            if (!(tile instanceof ViewGroup)) continue;
            View image = ((ViewGroup) tile).getChildAt(0);
            if (image instanceof ImageView && ((ImageView) image).getDrawable() != null
                    && !(((ImageView) image).getDrawable() instanceof ColorDrawable)) return true;
        }
        return false;
    }

    private void refreshShitTokReturnSnapshot(int attempt) {
        if (shitTokReturnSnapshot == null || shitTokReturnTransition.isEmpty()) return;
        Bitmap snapshot = ShitTokTransitionSnapshotStore.snapshot(shitTokReturnTransition);
        if (snapshot != null && !snapshot.isRecycled()) {
            shitTokReturnSnapshot.setImageBitmap(snapshot);
            return;
        }
        if (attempt < 8) {
            shitTokReturnSnapshot.postDelayed(
                    () -> refreshShitTokReturnSnapshot(attempt + 1),
                    40L
            );
        }
    }

    static float shitTokReturnTranslation(float dx, float width) {
        if (width <= 0f) return 0f;
        return Math.max(0f, Math.min(width, dx));
    }

    static boolean shouldCommitShitTokReturn(float dx, float dy, float threshold) {
        return threshold > 0f
                && dx >= threshold
                && Math.abs(dx) > Math.abs(dy) * 1.15f;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (shitTokReturnFinishing) return true;
        if (event != null && event.getActionMasked() == MotionEvent.ACTION_DOWN
                && creatorHandoffPreview != null) {
            clearCreatorHandoffPreview();
        }
        if (event != null
                && event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN
                && shitTokReturnTracking) {
            cancelShitTokReturnGesture();
            return true;
        }
        if (!canUseShitTokReturnGesture(event)) {
            return super.dispatchTouchEvent(event);
        }

        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            recycleShitTokReturnVelocity();
            shitTokTransitionContent.animate().withEndAction(null).cancel();
            shitTokReturnDownX = event.getX() - shitTokTransitionContent.getTranslationX();
            shitTokReturnDownY = event.getY();
            shitTokReturnTracking = false;
            return super.dispatchTouchEvent(event);
        }

        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            if (shitTokReturnTracking) cancelShitTokReturnGesture();
            return super.dispatchTouchEvent(event);
        }

        float dx = event.getX() - shitTokReturnDownX;
        float dy = event.getY() - shitTokReturnDownY;

        if (action == MotionEvent.ACTION_MOVE && !shitTokReturnTracking) {
            if (dx > dp(12) && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                shitTokReturnTracking = true;
                shitTokReturnVelocity = android.view.VelocityTracker.obtain();
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                if (creatorTabsPager != null) creatorTabsPager.setUserInputEnabled(false);
                if (refresh != null) refresh.setEnabled(false);
            } else {
                return super.dispatchTouchEvent(event);
            }
        }

        if (shitTokReturnTracking && action == MotionEvent.ACTION_MOVE) {
            shitTokReturnVelocity.addMovement(event);
            shitTokTransitionContent.setTranslationX(
                    shitTokReturnTranslation(dx, shitTokTransitionContent.getWidth())
            );
            return true;
        }

        if (shitTokReturnTracking &&
                (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
            float width = Math.max(1f, shitTokTransitionContent.getWidth());
            float threshold = Math.max(dp(72), width * 0.18f);
            boolean finish = action == MotionEvent.ACTION_UP
                    && shouldCommitShitTokReturn(dx, dy, threshold);
            shitTokReturnTracking = false;
            shitTokReturnVelocity.addMovement(event);
            shitTokReturnVelocity.computeCurrentVelocity(1_000);
            float velocity = shitTokReturnVelocity.getXVelocity();
            recycleShitTokReturnVelocity();
            if (finish) finishShitTokReturnGesture(width, velocity);
            else cancelShitTokReturnGesture(-velocity);
            return true;
        }

        return shitTokReturnTracking || super.dispatchTouchEvent(event);
    }

    static boolean allowsShitTokReturnGesture(
            boolean creatorGallery,
            boolean eromeAlbum,
            boolean transitionPresent,
            boolean creatorAllTab,
            boolean finishing
    ) {
        if (!transitionPresent || finishing) return false;
        if (creatorGallery) return creatorAllTab;
        return eromeAlbum;
    }

    private boolean wantsShitTokReturn() {
        return allowsShitTokReturnGesture(
                isCreatorGallery(), isEromeAlbum(), !shitTokReturnTransition.isEmpty(), true, false);
    }

    private boolean canUseShitTokReturnGesture(MotionEvent event) {
        if (!allowsShitTokReturnGesture(
                isCreatorGallery(),
                isEromeAlbum(),
                !shitTokReturnTransition.isEmpty(),
                !isCreatorGallery() || activeCreatorTab() == CREATOR_TAB_ALL,
                shitTokReturnFinishing)
                || shitTokTransitionContent == null
                || event == null
                || event.getPointerCount() > 1) {
            return false;
        }
        return true;
    }

    private void cancelShitTokReturnGesture() {
        cancelShitTokReturnGesture(0f);
    }

    private void recycleShitTokReturnVelocity() {
        if (shitTokReturnVelocity == null) return;
        shitTokReturnVelocity.recycle();
        shitTokReturnVelocity = null;
    }

    private void cancelShitTokReturnGesture(float velocity) {
        if (shitTokTransitionContent == null) return;
        shitTokReturnTracking = false;
        recycleShitTokReturnVelocity();
        long duration = ShitTokHorizontalSwipe.settleDuration(shitTokTransitionContent.getTranslationX(),
                velocity, getResources().getDisplayMetrics().density);
        shitTokTransitionContent.animate().withEndAction(null).cancel();
        shitTokTransitionContent.animate()
                .translationX(0f)
                .setDuration(ZeroChillMotion.duration(this, duration))
                .setInterpolator(ZeroChillMotion.EASE_OUT)
                .withEndAction(this::restoreShitTokReturnInput)
                .start();
    }

    private void finishShitTokReturnGesture(float width, float velocity) {
        if (shitTokTransitionContent == null) {
            finishToShitTok();
            return;
        }
        shitTokReturnFinishing = true;
        float progress = Math.max(
                0f,
                Math.min(1f, shitTokTransitionContent.getTranslationX() / width)
        );
        long duration = ShitTokHorizontalSwipe.settleDuration((1f - progress) * width, velocity,
                getResources().getDisplayMetrics().density);
        shitTokTransitionContent.animate().cancel();
        shitTokTransitionContent.animate()
                .translationX(width)
                .setDuration(ZeroChillMotion.duration(this, duration))
                .setInterpolator(ZeroChillMotion.EASE_OUT)
                .withEndAction(this::finishToShitTok)
                .start();
    }

    private void restoreShitTokReturnInput() {
        if (creatorTabsPager != null) creatorTabsPager.setUserInputEnabled(true);
        if (refresh != null) refresh.setEnabled(true);
    }

    private void finishToShitTok() {
        if (albumDiscovery != null && albumDiscovery.closeSearch()) return;
        if (isFinishing()) return;
        if (!shitTokReturnFinishing && shitTokTransitionContent != null && shitTokReturnSnapshot != null
                && shitTokReturnSnapshot.getDrawable() != null
                && ZeroChillMotion.animationsEnabled(this)) {
            clearCreatorHandoffPreview();
            finishShitTokReturnGesture(Math.max(1, shitTokTransitionContent.getWidth()), 0f);
            return;
        }
        if (CreatorGalleryTransition.isScoped(getIntent())) {
            if (creatorGalleryReveal != null && creatorGalleryReveal.close(() -> {
                finish();
                overridePendingTransition(0, 0);
            })) return;
            finish();
            boolean motion = ZeroChillMotion.animationsEnabled(this);
            overridePendingTransition(motion ? android.R.anim.fade_in : 0, motion ? android.R.anim.fade_out : 0);
            return;
        }
        finish();
        if (!shitTokReturnTransition.isEmpty()) overridePendingTransition(0, 0);
    }

    @Override
    public void onBackPressed() {
        if (galleryContextMenu != null) { galleryContextMenu.dismiss(); return; }
        finishToShitTok();
    }

    private RecyclerView createRecycler() {
        RecyclerView next = new RecyclerView(this);
        next.setBackgroundColor(Color.BLACK);
        next.setClipToPadding(false);
        next.setPadding(0, dp(5), 0, dp(18));
        next.setItemAnimator(null);
        return next;
    }

    private BunkrGalleryAdapter createBunkrGalleryAdapter(boolean adaptiveAspectRatios) {
        BunkrGalleryAdapter galleryAdapter = new BunkrGalleryAdapter(
                this,
                new BunkrGalleryAdapter.Listener() {
                    @Override
                    public void onOpen(
                            int position,
                            NativeContentItem item,
                            View transitionAnchor
                    ) {
                        if (creatorAvatarPickerMode) {
                            pickCreatorAvatar(item);
                            return;
                        }
                        openBunkrGallery(position, item, transitionAnchor);
                    }

                    @Override
                    public void onOmittedImage(NativeContentItem item) {
                        if (isFinishing() || isDestroyed()) return;
                        if (!omittedBlackImages.add(item.url)) return;
                        pendingImageOmissions.add(item.url);
                        if (pendingImageOmissions.size() == 1)
                            galleryThumbnailUi.postDelayed(flushImageOmissions, 100L);
                    }

                    @Override
                    public void onBatchPublished() {
                        if (isFinishing() || isDestroyed()) return;
                        updateCreatorTabLabels();
                        updateCreatorEmptyState();
                        if (galleryPreviewsResumed && !loading && !endReached && isCreatorGallery()
                                && creatorFilter.query.isEmpty()) {
                            BunkrGalleryAdapter active = activeCreatorAdapter();
                            if (active != null && active.getItemCount() == 0 && !active.hasPendingThumbnails())
                                load(true);
                            else maybePrefetchCreatorGalleryPage();
                        }
                    }

                    @Override
                    public void onLongPress(NativeContentItem item, View anchor) {
                        if (creatorAvatarPickerMode) return;
                        if (isCreatorGallery()) {
                            showGalleryContextMenu(item, anchor);
                        } else {
                            showItemMenu(item, anchor);
                        }
                    }
                },
                adaptiveAspectRatios
        );
        galleryAdapter.setCreatorBadges(isCreatorGallery());
        if (isCreatorGallery()) galleryAdapter.setCreatorFilter(creatorFilter);
        galleryAdapter.setWideLandscapeRows(adaptiveAspectRatios && !creatorAvatarPickerMode
                && ((isCreatorGallery() && !masonryGallery) || isMixedMediaAlbum()));
        if (galleryThumbnailPipeline == null) galleryThumbnailPipeline = new GalleryThumbnailPipeline(this);
        galleryAdapter.setThumbnailPipeline(galleryThumbnailPipeline);
        galleryAdapter.setPawchiveVideoPreviews(isCreatorGallery() && !creatorAvatarPickerMode
                && PawchiveRepository.isProfile(fapelloProfileUrl));
        galleryAdapter.setBatchEnabled(isCreatorGallery() && !creatorAvatarPickerMode);
        galleryAdapter.setViewportAcceleration(isCreatorGallery() && !creatorAvatarPickerMode
                && !getIntent().hasExtra(EXTRA_SHITTOK_RETURN_TRANSITION));
        galleryAdapter.setBatchActive(!isCreatorGallery());
        if (isCreatorGallery()) galleryAdapter.setFavoriteUrls(mediaFavoriteUrls);
        if (isCreatorGallery() && !notificationFreshUrls.isEmpty()) {
            galleryAdapter.setHighlightedUrls(notificationFreshUrls);
        }
        return galleryAdapter;
    }

    private void buildCreatorTabs() {
        creatorGalleryColumns = savedCreatorGalleryColumnCount();
        masonryGallery = creatorAvatarPickerMode || getSharedPreferences("app_prefs", MODE_PRIVATE)
                .getBoolean("creator_gallery_masonry", false);
        galleryControls.describeLayout(creatorGalleryColumns, masonryGallery);
        for (int index = 0; index < CREATOR_TAB_COUNT; index++) {
            creatorTabAdapters[index] = createBunkrGalleryAdapter(true);
            if (index == CREATOR_TAB_ALL) {
                ShitTokCreatorGalleryPreloader.Preview prepared = ShitTokTransitionSnapshotStore.galleryArtwork(
                        shitTokReturnTransition, bunkrGallerySessionId);
                if (prepared != null) creatorTabAdapters[index].setHandoffArtwork(prepared.artwork);
            }
        }
        bunkrGalleryAdapter = creatorTabAdapters[CREATOR_TAB_ALL];

        creatorTabsPager = new ViewPager2(this);
        creatorTabsPager.setOrientation(ViewPager2.ORIENTATION_HORIZONTAL);
        creatorTabsPager.setOffscreenPageLimit(CREATOR_TAB_COUNT - 1);
        creatorTabsPager.setAdapter(new CreatorTabsPagerAdapter());
        refresh.addView(creatorTabsPager, new SwipeRefreshLayout.LayoutParams(-1, -1));
        refresh.setOnChildScrollUpCallback((parent, child) -> {
            RecyclerView active = activeCreatorRecycler();
            return active != null && active.canScrollVertically(-1);
        });

        creatorTabsMediator = new TabLayoutMediator(
                creatorTabs,
                creatorTabsPager,
                (tab, position) -> galleryControls.bind(tab, position, -1)
        );
        creatorTabsMediator.attach();
        if (creatorAvatarPickerMode) {
            creatorTabsPager.setCurrentItem(CREATOR_TAB_PICTURES, false);
        }
        updateCreatorTabLabels();
        for (int tab = 0; tab < CREATOR_TAB_COUNT; tab++)
            creatorTabAdapters[tab].setBatchActive(tab == activeCreatorTab());
        creatorTabsPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                for (int tab = 0; tab < CREATOR_TAB_COUNT; tab++)
                    creatorTabAdapters[tab].setBatchActive(tab == position);
                RecyclerView active = activeCreatorRecycler();
                if (active != null) {
                    recycler = active;
                    BunkrGalleryAdapter activeAdapter = activeCreatorAdapter();
                    if (activeAdapter != null) {
                        int[] range = visibleRange(active.getLayoutManager());
                        activeAdapter.preloadVisible(range[0], range[1]);
                    }
                }
                updateCreatorEmptyState();
                creatorTabsPager.postDelayed(() -> {
                    if (isFinishing()) return;
                    RecyclerView current = activeCreatorRecycler();
                    if (current != null) recycler = current;
                    OledImmersiveUiController.attachBrowser(NativeFeedBrowserActivity.this);
                    FeedMotionController.attach(NativeFeedBrowserActivity.this);
                }, 80L);
            }
        });
    }

    private void attachFeedScrollListener(RecyclerView list) {
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView view, int dx, int dy) {
                int[] range = visibleRange(view.getLayoutManager());
                int headerRows = showDetailsMode ? 1 : 0;
                adapter.preloadVisible(Math.max(0, range[0] - headerRows),
                        Math.max(0, range[1] - headerRows));
                if (showDetailsMode) {
                    if (dy > 0) maybePrefetchShowEpisodes();
                    return;
                }
                if (dy > 0 && !loading && !endReached &&
                        range[1] >= Math.max(0, adapter.getItemCount() - 5)) {
                    load(true);
                }
            }
        });
    }

    private void attachGalleryScrollListener(
            RecyclerView list,
            BunkrGalleryAdapter galleryAdapter
    ) {
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            private boolean viewportPosted;
            private boolean movingForward;
            @Override
            public void onScrolled(@NonNull RecyclerView view, int dx, int dy) {
                if (galleryAdapter.usesViewportAcceleration()) {
                    if (dy != 0) movingForward = dy > 0;
                    if (!viewportPosted) {
                        viewportPosted = true;
                        view.postOnAnimation(() -> {
                            viewportPosted = false;
                            if (galleryAdapter != activeCreatorAdapter()) return;
                            int[] range = visibleRange(view.getLayoutManager());
                            galleryAdapter.preloadVisible(range[0], range[1]);
                            if (movingForward) prefetchCreatorGalleryPage();
                            movingForward = false;
                        });
                    }
                    return;
                }
                int[] range = visibleRange(view.getLayoutManager());
                galleryAdapter.preloadVisible(range[0], range[1]);
                if (dy > 0 && !loading && !endReached && !galleryAdapter.hasPendingThumbnails()
                        && (!isCreatorGallery() || galleryAdapter == activeCreatorAdapter())
                        && range[1] >= Math.max(0, galleryAdapter.getItemCount() - 5)) {
                    load(true);
                }
            }
        });
    }

    private int[] visibleRange(RecyclerView.LayoutManager manager) {
        if (manager instanceof StaggeredGridLayoutManager) {
            StaggeredGridLayoutManager staggered = (StaggeredGridLayoutManager) manager;
            int[] first = staggered.findFirstVisibleItemPositions(null);
            int[] last = staggered.findLastVisibleItemPositions(null);
            return new int[]{minimumPosition(first), maximumPosition(last)};
        }
        if (manager instanceof LinearLayoutManager) {
            LinearLayoutManager linear = (LinearLayoutManager) manager;
            return new int[]{
                    Math.max(0, linear.findFirstVisibleItemPosition()),
                    Math.max(0, linear.findLastVisibleItemPosition())
            };
        }
        return new int[]{0, 0};
    }

    private int minimumPosition(int[] positions) {
        int result = Integer.MAX_VALUE;
        if (positions != null) {
            for (int position : positions) {
                if (position != RecyclerView.NO_POSITION) result = Math.min(result, position);
            }
        }
        return result == Integer.MAX_VALUE ? 0 : result;
    }

    private int maximumPosition(int[] positions) {
        int result = 0;
        if (positions != null) {
            for (int position : positions) result = Math.max(result, position);
        }
        return result;
    }

    private boolean preparedOffline() {
        if (!isCreatorGallery() || !GalleryIndexWorker.hasRecord(this, creatorGallerySessionKey, bunkrGallerySessionId)) return false;
        return noInternetConnection();
    }

    private boolean noInternetConnection() {
        android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
        android.net.Network network = cm == null ? null : cm.getActiveNetwork();
        android.net.NetworkCapabilities caps = network == null ? null : cm.getNetworkCapabilities(network);
        return caps == null || !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private boolean confirmedMissingCreator() {
        return isCreatorGallery() && itemCount() == 0
                && CreatorProfileAvailability.confirmedMissing(this, fapelloProfileUrl);
    }

    private boolean shouldRestartEmptyCreator() {
        if (!isCreatorGallery() || itemCount() != 0 || !FapelloRepository.isModelUrl(fapelloProfileUrl))
            return false;
        BunkrGallerySessionStore.Snapshot saved =
                BunkrGallerySessionStore.committedSnapshot(bunkrGallerySessionId);
        // Never detach an inventory containing media just because the UI has not rendered it.
        return saved != null && isMatchingCreatorSession(saved) && saved.items.isEmpty()
                && (endReached || saved.endReached || confirmedMissingCreator());
    }

    private boolean renderConfirmedMissingCreator() {
        if (!confirmedMissingCreator()) return false;
        empty.setText("Fapello profile returned HTTP 404.\nTap to try again.");
        empty.setVisibility(View.VISIBLE);
        return true;
    }

    private void reload() {
        albumPagesRemaining = 0;
        if (preparedOffline() && itemCount() > 0) {
            refresh.setRefreshing(false);
            ZeroChillToast.makeText(this, "Offline: showing prepared gallery", ZeroChillToast.LENGTH_SHORT).show();
            return;
        }
        boolean restartEmpty = shouldRestartEmptyCreator();
        if (!restartEmpty && isCreatorGallery() && GalleryIndexWorker.owns(this, creatorGallerySessionKey, bunkrGallerySessionId)
                && BunkrGallerySessionStore.snapshot(bunkrGallerySessionId) != null) {
            refresh.setRefreshing(false);
            lastAutomaticGalleryPage = -1;
            load(itemCount() > 0);
            return;
        }
        galleryThumbnailUi.removeCallbacks(flushImageOmissions);
        pendingImageOmissions.clear();
        if (galleryThumbnailPipeline != null) galleryThumbnailPipeline.reset();
        omittedBlackImages.clear();
        for (BunkrGalleryAdapter tab : creatorTabAdapters)
            if (tab != null) tab.resetBlackImageOmissions();
        if (bunkrGalleryAdapter != null) bunkrGalleryAdapter.resetBlackImageOmissions();
        if (albumGridAdapter != null) albumGridAdapter.resetBlackImageOmissions();
        generation++;
        fapelloFailureShown = false;
        if (restartEmpty) {
            indexWasActive = false;
            indexSeenPage = -1;
            indexSeenCount = -1;
        }
        currentPage = 0;
        lastAutomaticGalleryPage = -1;
        loading = false;
        endReached = false;
        episodePrefetchFailedPage = -1;
        empty.setVisibility(View.GONE);
        if (usesAlbumSession()) {
            replaceBunkrItems(new ArrayList<>());
            if (isCreatorGallery()) BunkrGallerySessionStore.unpin(bunkrGallerySessionId);
            bunkrGallerySessionId = isCreatorGallery()
                    ? BunkrGallerySessionStore.createCreator(
                            title,
                            baseUrl,
                            creatorGallerySessionKey
                    )
                    : BunkrGallerySessionStore.create(title, baseUrl);
            if (isCreatorGallery()) {
                BunkrGallerySessionStore.pin(bunkrGallerySessionId);
                creatorGalleryRepository.reset(
                        bunkrGallerySessionId,
                        creatorQuery,
                        fapelloProfileUrl,
                        title,
                        creatorSeedNames,
                        creatorSeedUrls,
                        creatorSeedImages,
                        creatorAliases
                );
            }
        } else {
            if (showDetailsMode) {
                showEpisodes.clear();
                adapter.setEpisodeNumberOffset(0);
            }
            adapter.replace(new ArrayList<>());
            updateEpisodeRangeUi();
        }
        updateShowDetailsHeader();
        load(false);
    }

    private void scrollCreatorToTop(){
        RecyclerView active=activeCreatorRecycler();
        if(active!=null)active.scrollToPosition(0);
        if(creatorAppBar!=null)creatorAppBar.setExpanded(true,ZeroChillMotion.animationsEnabled(this));
    }

    private void showCompactGalleryOptions(View anchor){
        ZeroChillMenu menu=new ZeroChillMenu(this,anchor);
        menu.getMenu().add(Menu.NONE,1,0,"Return to top");
        menu.getMenu().add(Menu.NONE,2,1,"Refresh gallery");
        menu.setOnMenuItemClickListener(item->{
            if(item.getItemId()==1){scrollCreatorToTop();return true;}
            if(item.getItemId()==2){reload();return true;}
            return false;
        });
        menu.show();
    }

    private void updateCompactCacheAction(){
        if(compactCacheAction==null)return;
        boolean hasIndex=GalleryIndexWorker.hasRecord(this,creatorGallerySessionKey,bunkrGallerySessionId);
        boolean available=hasIndex||(!loading&&!restoringBrowser&&itemCount()>0);
        compactCacheAction.setVisibility(creatorCollapsed?View.VISIBLE:View.GONE);
        compactCacheAction.setEnabled(available);
        compactCacheAction.setAlpha(available?1f:.4f);
        org.json.JSONObject task=hasIndex?GalleryIndexWorker.record(this,creatorGallerySessionKey):null;
        String label=task==null?"Prepare gallery":GalleryIndexWorker.displayStatus(this,task);
        float fraction=task==null?-1:SmartCachePresentation.fraction(task.optString("status"),task.optInt("ready"),task.optInt("total"));
        if(fraction>=0&&GalleryIndexWorker.active(task))label+=" · "+Math.round(fraction*100)+"%";
        compactCacheAction.setImageResource(task!=null&&"Ready".equals(task.optString("status"))?R.drawable.ic_save_sheet_check:R.drawable.ic_smart_cache_bolt);
        compactCacheAction.setContentDescription(task==null?"Prepare gallery in the background":label+", open Smart Cache");
        if(compactCreatorCount!=null){
            String count=java.text.NumberFormat.getIntegerInstance().format(itemCount())+" items loaded";
            compactCreatorCount.setText(task!=null&&GalleryIndexWorker.active(task)?label:count);
        }
    }

    private void requestGalleryIndex() {
        if (GalleryIndexWorker.hasRecord(this, creatorGallerySessionKey, bunkrGallerySessionId)) {
            GalleryIndexWorker.showQueue(this);
            return;
        }
        if (loading || restoringBrowser) return;
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 9422);
        }
        if (GalleryIndexWorker.enqueue(this, creatorGallerySessionKey, bunkrGallerySessionId, title,
                creatorQuery, fapelloProfileUrl, creatorGalleryCacheKey, creatorSeedNames,
                creatorSeedUrls, creatorSeedImages, creatorAliases)) {
            indexWasActive = true;
            syncGalleryIndex();
        } else {
            ZeroChillToast.makeText(this, "Could not queue this gallery. Try again.",
                    ZeroChillToast.LENGTH_SHORT).show();
        }
    }

    private void syncGalleryIndex() {
        if (galleryIndexAction == null || bunkrGallerySessionId == null) return;
        boolean active = GalleryIndexWorker.owns(this, creatorGallerySessionKey, bunkrGallerySessionId);
        if (active || indexWasActive) {
            BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.committedSnapshot(bunkrGallerySessionId);
            if (!loading && snapshot != null && (snapshot.currentPage != indexSeenPage
                    || snapshot.items.size() != indexSeenCount)) {
                appendBunkrItems(snapshot.items);
                currentPage = snapshot.currentPage;
                endReached = snapshot.endReached;
                indexSeenPage = currentPage;
                indexSeenCount = snapshot.items.size();
                progress.setVisibility(View.GONE);
                if (gallerySkeleton != null) gallerySkeleton.setVisibility(View.GONE);
                updateCreatorEmptyState();
            }
        }
        // Prepared-file events update pending and attached tiles independently of pagination.
        // Never reset the entire gallery merely because the worker completed.
        if(!loading)indexWasActive=active;
        else if(active)indexWasActive=true;
        boolean hasIndex = GalleryIndexWorker.hasRecord(this, creatorGallerySessionKey, bunkrGallerySessionId);
        org.json.JSONObject task = hasIndex ? GalleryIndexWorker.record(this, creatorGallerySessionKey) : null;
        boolean visible=hasIndex||(!loading&&!restoringBrowser&&itemCount()>0);
        String indexLabel=task==null?"Prepare gallery":GalleryIndexWorker.displayStatus(this,task);
        if(active&&task!=null){
            float fraction=SmartCachePresentation.fraction(task.optString("status"),task.optInt("ready"),task.optInt("total"));
            if(fraction>=0&&!SmartCachePolicy.enabled(this,SmartCachePolicy.PAUSED))
                indexLabel += " · "+Math.round(fraction*100)+"%";
        }
        creatorProfile.renderCacheChip(indexLabel,!hasIndex,visible);
        updateCompactCacheAction();
        if(!visible||hasIndex)dismissCacheTip();
        else maybeShowCacheTip();
    }

    private void markCacheTipSeen(){
        getSharedPreferences("smart_cache_settings",0).edit().putBoolean(SmartCacheGuide.LEGACY_CREATOR_TIP, true).apply();
    }

    private void dismissCacheTip(){
        if(cacheTip!=null){cacheTip.dismiss();cacheTip=null;}
    }

    private void maybeShowCacheTip(){
        if(cacheTip!=null||galleryIndexAction==null||!galleryIndexAction.isShown()||!hasWindowFocus()
                ||!GuidedPopups.canOffer(this)||SmartCacheGuide.introduced(this))return;
        android.graphics.Rect visible=new android.graphics.Rect();
        if(!galleryIndexAction.getGlobalVisibleRect(visible)||visible.height()<galleryIndexAction.getHeight())return;
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16),dp(12),dp(16),dp(8));
        android.graphics.drawable.GradientDrawable background=new android.graphics.drawable.GradientDrawable();
        background.setColor(AppearanceTheme.surface(this));background.setCornerRadius(dp(18));
        background.setStroke(dp(1),AppearanceTheme.accent(this));panel.setBackground(background);
        int ink=AppearanceTheme.isLight(this)?Color.BLACK:Color.WHITE;
        TextView heading=text("Prepare this gallery", 15, ink);
        heading.setTypeface(null,android.graphics.Typeface.BOLD);panel.addView(heading);
        TextView hint=text("Smart Cache prepares items and previews in the background.", 13, ink);
        hint.setPadding(0,dp(6),0,0);panel.addView(hint);
        TextView done=text("Got it",14,AppearanceTheme.accent(this));done.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        done.setOnClickListener(v->dismissCacheTip());panel.addView(done,new LinearLayout.LayoutParams(-1,dp(44)));
        android.widget.PopupWindow popup=new android.widget.PopupWindow(panel,
                Math.min(dp(290),getResources().getDisplayMetrics().widthPixels-dp(24)),-2,false);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);popup.setElevation(dp(8));popup.setClippingEnabled(true);
        popup.setOnDismissListener(()->{if(cacheTip==popup)cacheTip=null;});
        cacheTip=popup;
        try {
            popup.showAsDropDown(galleryIndexAction, 0, dp(4));
            if (popup.isShowing()) {
                markCacheTipSeen();
                GuidedPopups.recordInterruption();
            }
        }
        catch(android.view.WindowManager.BadTokenException ignored){cacheTip=null;}
    }

    private void load(boolean append) {
        if (preparedOffline() && itemCount() > 0) return;
        if (restoringBrowser || loading || isFinishing() || isDestroyed()) return;
        if (isCreatorGallery()) syncGalleryIndex();
        if (endReached) {
            if (isCreatorGallery() && itemCount() == 0) {
                progress.setVisibility(View.GONE);
                if (gallerySkeleton != null) gallerySkeleton.setVisibility(View.GONE);
                refresh.setRefreshing(false);
                updateCreatorEmptyState();
            }
            return;
        }
        loading = true;
        updateAlbumMore();
        updateEpisodeRangeUi();
        int seenCreatorPage = currentPage;
        int requestPage = append ? currentPage + 1 : 1;
        int requestGeneration = generation;
        String requestSession = bunkrGallerySessionId;
        if (!append && itemCount() == 0) {
            if (showDetailsHeader != null) showDetailsHeader.setItemCount(0, false, true);
            progress.setVisibility(View.VISIBLE);
            if (gallerySkeleton != null) gallerySkeleton.setVisibility(View.VISIBLE);
        }

        io.execute(() -> {
            try {
                List<NativeContentItem> result;
                BunkrCreatorGalleryRepository.Batch creatorBatch = null;
                List<NativeContentItem> warmedShow = !append && showDetailsMode && !isBunkrAlbum()
                        ? ShowsCollectionWarmCache.get(baseUrl)
                        : null;
                if (warmedShow != null && !warmedShow.isEmpty()) {
                    result = warmedShow;
                } else if (memeMode) {
                    result = memeRepository.fetch(this, requestPage);
                } else if (isCreatorGallery()) {
                    java.util.concurrent.atomic.AtomicBoolean firstPreview = new java.util.concurrent.atomic.AtomicBoolean(true);
                    creatorBatch = creatorGalleryRepository.fetchNext(
                            this,
                            requestSession,
                            creatorQuery,
                            fapelloProfileUrl,
                            title,
                            creatorSeedNames,
                            creatorSeedUrls,
                            creatorSeedImages,
                            creatorAliases,
                            seenCreatorPage,
                            items -> {
                                BunkrGallerySessionStore.Snapshot shared = firstPreview.getAndSet(false)
                                        ? BunkrGallerySessionStore.committedSnapshot(requestSession) : null;
                                BunkrGallerySessionStore.appendPreview(requestSession, items);
                                runOnUiThread(() -> {
                                    if (requestGeneration != generation || isFinishing() || isDestroyed()) return;
                                    if (shared != null && shared.items.size() != itemCount()) {
                                        appendBunkrItems(shared.items);
                                    }
                                    appendBunkrItems(items);
                                    if (itemCount() > 0) {
                                        if (progress instanceof ZeroChillLoadingView) {
                                            ((ZeroChillLoadingView) progress).finish();
                                        }
                                        if (gallerySkeleton != null) gallerySkeleton.setVisibility(View.GONE);
                                        empty.setVisibility(View.GONE);
                                    }
                                });
                            }
                    );
                    result = creatorBatch.items;
                } else if (isEromeAlbum()) {
                    result = eromeRepository.fetchAlbum(this, baseUrl);
                } else if (isBunkr()) {
                    result = bunkrRepository.fetchAlbum(this, baseUrl, requestPage);
                } else if (isEfukt()) {
                    result = efuktRepository.fetchSeriesFeed(this, baseUrl, requestPage);
                } else if (isKaotic()) {
                    result = webVideoRepository.fetchFeed(
                            this,
                            WebVideoSourceRepository.Source.KAOTIC,
                            baseUrl,
                            requestPage
                    );
                } else if (isBaddieHub()) {
                    result = baddieHubRepository.fetchCategory(this, baseUrl, requestPage);
                } else if (isXMegaDrive()) {
                    result = xMegaDriveRepository.fetchCategory(this, baseUrl, requestPage);
                } else {
                    result = repository.fetchFeed(this, baseUrl, requestPage);
                }
                BunkrCreatorGalleryRepository.Batch completedCreatorBatch = creatorBatch;
                runOnUiThread(() -> {
                    if (requestGeneration != generation || isFinishing() || isDestroyed()) return;
                    loading = false;
                    eromeNeedsVerification = false;
                    if (showDetailsMode) episodePrefetchFailedPage = -1;
                    progress.setVisibility(View.GONE);
                    if (gallerySkeleton != null) gallerySkeleton.setVisibility(View.GONE);
                    refresh.setRefreshing(false);
                    int before = isMixedMediaAlbum() ? bunkrAlbumItems.size() : itemCount();
                    BunkrGallerySessionStore.Snapshot currentCreator = isCreatorGallery()
                            ? BunkrGallerySessionStore.committedSnapshot(requestSession) : null;
                    if (currentCreator != null) {
                        if (itemCount() != currentCreator.items.size()) {
                            appendBunkrItems(currentCreator.items);
                        }
                        currentPage = currentCreator.currentPage;
                    } else if (usesAlbumSession()) {
                        if (append) appendBunkrItems(result);
                        else replaceBunkrItems(result);
                    } else if (showDetailsMode) {
                        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SHOWS, ZeroChillDiagnostics.Event.FEED_RESULTS,
                                SmartCacheDiagnostics.provider(baseUrl), result == null ? 0 : result.size());
                        if (append) appendShowEpisodes(result);
                        else replaceShowEpisodes(result);
                        applyEpisodeRange(false, -1);
                    } else if (append) {
                        adapter.append(result);
                    } else {
                        adapter.replace(result);
                    }
                    int added = (isMixedMediaAlbum() ? bunkrAlbumItems.size() : itemCount()) - before;
                    if (currentCreator == null && !result.isEmpty() && (!append || added > 0)) currentPage = requestPage;
                    if (isCreatorGallery()) {
                        endReached = currentCreator != null ? currentCreator.endReached
                                : completedCreatorBatch == null || completedCreatorBatch.endReached;
                        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.GALLERY_VISIBLE, itemCount());
                        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.GALLERY_END, endReached ? 1 : 0);
                    } else if (isEromeAlbum()) {
                        endReached = true;
                    } else if (result.isEmpty() || (append && added == 0) || isEfukt()) {
                        endReached = true;
                    }
                    updateAlbumMore();
                    updateEpisodeRangeUi();
                    updateShowDetailsHeader();
                    if (usesAlbumSession() && !isCreatorGallery()) {
                        if (append) {
                            BunkrGallerySessionStore.append(
                                    bunkrGallerySessionId,
                                    result,
                                    currentPage,
                                    endReached
                            );
                        } else {
                            BunkrGallerySessionStore.replace(
                                    bunkrGallerySessionId,
                                    result,
                                    currentPage,
                                    endReached
                            );
                        }
                    }
                    persistBrowser();
                    restoreScrollPositions();
                    empty.setVisibility(View.GONE);
                    if (isCreatorGallery()) {
                        updateCreatorEmptyState();
                        showFapelloFailure(completedCreatorBatch == null
                                ? null
                                : completedCreatorBatch.fapelloFailure);
                    } else if (itemCount() == 0 && (!isMixedMediaAlbum() || bunkrAlbumItems.isEmpty())) {
                        empty.setText(isCreatorGallery()
                                ? "No matching pictures or videos loaded.\nTap to load more."
                                : isEromeAlbum()
                                ? "No supported pictures or videos were found.\nTap to try again."
                                : isBunkr()
                                ? "No supported pictures or videos were found.\nTap to try again."
                                : showDetailsMode ? "No episodes found.\nTap to try again."
                                : "Couldn't render this feed natively.\nTap to open the website.");
                        empty.setVisibility(View.VISIBLE);
                    }
                    maybePrefetchShowEpisodes();
                    maybePrefetchCreatorGalleryPage();
                    if (albumPagesRemaining > 0 && append && !endReached && showsBrowserResumed) {
                        albumPagesRemaining--;
                        load(true);
                    } else albumPagesRemaining = 0;
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (requestGeneration != generation || isFinishing() || isDestroyed()) return;
                    loading = false;
                    albumPagesRemaining = 0;
                    if (showDetailsMode && append) episodePrefetchFailedPage = requestPage;
                    if (showDetailsHeader != null) {
                        ZeroChillDiagnostics.failure(ZeroChillDiagnostics.Area.SHOWS,
                                SmartCacheDiagnostics.provider(baseUrl), SmartCacheDiagnostics.Stage.PAGE, e);
                        if (itemCount() == 0) showDetailsHeader.setItemCount(0);
                    }
                    updateAlbumMore();
                    updateEpisodeRangeUi();
                    progress.setVisibility(View.GONE);
                    if (gallerySkeleton != null) gallerySkeleton.setVisibility(View.GONE);
                    refresh.setRefreshing(false);
                    if (isCreatorGallery()) {
                        updateCreatorEmptyState();
                        FapelloSourceException failure = fapelloFailure(e);
                        if (itemCount() == 0) {
                            String message = "Couldn't load this creator gallery.";
                            if (confirmedMissingCreator()) message = "Fapello profile returned HTTP 404.";
                            else if (failure != null && failure.reason != FapelloSourceException.Reason.NOT_FOUND
                                    && FapelloSourceException.belongsToGallerySelection(
                                    fapelloProfileUrl, null, true)) message = failure.userMessage();
                            else if (PawchiveRepository.isProfile(fapelloProfileUrl))
                                message = "Couldn't load this Pawchive gallery.";
                            empty.setText(message + "\nTap to try again.");
                            empty.setVisibility(View.VISIBLE);
                        }
                        if (itemCount() > 0) {
                            ZeroChillToast.makeText(
                                    this,
                                    "Couldn't load more right now.",
                                    ZeroChillToast.LENGTH_SHORT
                            ).show();
                        }
                    } else if (itemCount() == 0) {
                        if (isEromeAlbum() && EromePages.AccessException.find(e) != null) {
                            eromeNeedsVerification = true;
                            empty.setText("Erome asked for verification.\nTap to open the album in the browser, then try again.");
                        } else {
                            eromeNeedsVerification = false;
                            empty.setText(isCreatorGallery()
                                ? "Couldn't build this creator gallery.\nTap to try again."
                                : isMixedMediaAlbum() ? "Couldn't load this album.\nTap to try again."
                                : showDetailsMode && noInternetConnection() ? "You're offline.\nReconnect and tap to try again."
                                : showDetailsMode ? "Couldn't load episodes.\nTap to try again."
                                : "Couldn't load this feed.\nTap to open the website.");
                        }
                        empty.setVisibility(View.VISIBLE);
                    } else {
                        ZeroChillToast.makeText(this, "Couldn't load more right now.", ZeroChillToast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void showFapelloFailure(FapelloSourceException failure) {
        if (renderConfirmedMissingCreator()) return;
        if (failure != null && failure.reason == FapelloSourceException.Reason.NOT_FOUND) return;
        if (failure == null || fapelloFailureShown || !FapelloSourceException.belongsToGallerySelection(
                fapelloProfileUrl, null, itemCount() == 0)) return;
        fapelloFailureShown = true;
        empty.setText(failure.userMessage() + "\nTap to try again.");
        empty.setVisibility(View.VISIBLE);
    }

    private FapelloSourceException fapelloFailure(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof FapelloSourceException) {
                return (FapelloSourceException) current;
            }
            current = current.getCause();
        }
        return null;
    }

    private void replaceBunkrItems(List<NativeContentItem> items) {
        if (isMixedMediaAlbum()) {
            bunkrAlbumItems.clear();
            episodeRangeStart = 0;
            appendBunkrItems(items);
            return;
        }
        if (!isCreatorGallery()) {
            if (bunkrGalleryAdapter != null) bunkrGalleryAdapter.replace(items);
            return;
        }
        List<NativeContentItem> prioritized = prioritizeNotificationItems(
                items,
                notificationFreshUrls
        );
        int activeTab = activeCreatorTab();
        for (int tab = 0; tab < CREATOR_TAB_COUNT; tab++) {
            if (creatorTabAdapters[tab] != null) {
                creatorTabAdapters[tab].replace(
                        filterCreatorItems(prioritized, tab),
                        tab == activeTab
                );
                creatorTabAdapters[tab].appendPinned(filterCreatorItems(pinnedCreatorMedia, tab));
            }
        }
        updateCreatorTabLabels();
        if (creatorProfile != null) creatorProfile.setGalleryItems(prioritized, false);
        maybeFocusNotificationFresh(prioritized);
    }

    private void appendBunkrItems(List<NativeContentItem> items) {
        if (isMixedMediaAlbum()) {
            LinkedHashSet<String> seen = new LinkedHashSet<>();
            for (NativeContentItem item : bunkrAlbumItems) seen.add(item.url);
            if (items != null) for (NativeContentItem item : items) {
                if (item != null && (item.isImage() || ShowsEpisodePlayback.playable(item))
                        && !item.url.isEmpty() && seen.add(item.url)) bunkrAlbumItems.add(item);
            }
            replaceShowEpisodes(bunkrAlbumItems);
            updateAlbumMediaPresentation();
            applyEpisodeRange(false, -1);
            updateShowDetailsHeader();
            return;
        }
        if (!isCreatorGallery()) {
            if (bunkrGalleryAdapter != null) bunkrGalleryAdapter.append(items);
            return;
        }
        if (!notificationFreshUrls.isEmpty() && bunkrGalleryAdapter != null) {
            ArrayList<NativeContentItem> combined = bunkrGalleryAdapter.normalSnapshot();
            if (items != null) combined.addAll(items);
            replaceBunkrItems(combined);
            return;
        }
        int activeTab = activeCreatorTab();
        for (int tab = 0; tab < CREATOR_TAB_COUNT; tab++) {
            if (creatorTabAdapters[tab] != null) {
                creatorTabAdapters[tab].append(
                        filterCreatorItems(items, tab),
                        tab == activeTab
                );
            }
        }
        updateCreatorTabLabels();
        if (creatorProfile != null) creatorProfile.setGalleryItems(items, true);
    }

    static List<NativeContentItem> prioritizeNotificationItems(
            List<NativeContentItem> items,
            List<String> freshUrls
    ) {
        ArrayList<NativeContentItem> prioritized = new ArrayList<>();
        if (items == null || items.isEmpty()) return prioritized;
        if (freshUrls == null || freshUrls.isEmpty()) {
            prioritized.addAll(items);
            return prioritized;
        }

        LinkedHashSet<String> added = new LinkedHashSet<>();
        for (String freshUrl : freshUrls) {
            if (freshUrl == null || freshUrl.trim().isEmpty()) continue;
            for (NativeContentItem item : items) {
                if (item == null || item.url == null) continue;
                if (CreatorUpdateIdentity.matches(item, freshUrl) && added.add(item.url)) {
                    prioritized.add(item);
                    break;
                }
            }
        }
        for (NativeContentItem item : items) {
            if (item == null || item.url == null || item.url.isEmpty()) continue;
            if (added.add(item.url)) prioritized.add(item);
        }
        return prioritized;
    }

    private void maybeFocusNotificationFresh(List<NativeContentItem> items) {
        if (!notificationFreshPendingFocus || items == null || items.isEmpty()) return;
        boolean found = false;
        for (NativeContentItem item : items) {
            for (String fresh : notificationFreshUrlSet) {
                if (CreatorUpdateIdentity.matches(item, fresh)) { found = true; break; }
            }
            if (found) break;
        }
        if (!found) return;
        notificationFreshPendingFocus = false;
        if (creatorTabsPager == null) return;
        creatorTabsPager.post(() -> {
            creatorTabsPager.setCurrentItem(CREATOR_TAB_ALL, false);
            RecyclerView all = creatorTabRecyclers[CREATOR_TAB_ALL];
            if (all != null) all.scrollToPosition(0);
        });
    }

    private ArrayList<NativeContentItem> filterCreatorItems(
            List<NativeContentItem> items,
            int tab
    ) {
        ArrayList<NativeContentItem> filtered = new ArrayList<>();
        if (items == null) return filtered;
        for (NativeContentItem item : items) {
            if (item == null) continue;
            if (tab == CREATOR_TAB_PICTURES && !item.isImage()) continue;
            if (tab == CREATOR_TAB_VIDEOS && !item.isVideo()) continue;
            filtered.add(item);
        }
        return filtered;
    }

    private int activeCreatorTab() {
        if (creatorTabsPager == null) return CREATOR_TAB_ALL;
        return Math.max(
                CREATOR_TAB_ALL,
                Math.min(CREATOR_TAB_VIDEOS, creatorTabsPager.getCurrentItem())
        );
    }

    private RecyclerView activeCreatorRecycler() {
        return creatorTabRecyclers[activeCreatorTab()];
    }

    private BunkrGalleryAdapter activeCreatorAdapter() {
        return creatorTabAdapters[activeCreatorTab()];
    }

    private void updateCreatorTabLabels() {
        if (creatorTabs == null) return;
        updateCompactCacheAction();
        boolean loaded = itemCount() > 0 || endReached;
        for (int tab = 0; tab < CREATOR_TAB_COUNT; tab++) {
            TabLayout.Tab target = creatorTabs.getTabAt(tab);
            if (target == null) continue;
            BunkrGalleryAdapter galleryAdapter = creatorTabAdapters[tab];
            int count = galleryAdapter == null ? 0 : galleryAdapter.size();
            galleryControls.bind(target, tab, loaded ? count : -1);
        }
    }

    private void updateCreatorEmptyState() {
        if (!isCreatorGallery() || empty == null) return;
        BunkrGalleryAdapter active = activeCreatorAdapter();
        if (active != null && active.getItemCount() > 0) {
            empty.setVisibility(View.GONE);
            return;
        }

        int tab = activeCreatorTab();
        if (loading) {
            // The branded loader owns the initial label. If another tab has media
            // and this tab is still empty, show its status after the loader exits.
            if (progress != null && progress.getVisibility() == View.VISIBLE) {
                empty.setVisibility(View.GONE);
            } else {
                empty.setText(tab == CREATOR_TAB_PICTURES ? "Loading pictures..."
                        : tab == CREATOR_TAB_VIDEOS ? "Loading videos..." : "Loading gallery...");
                empty.setVisibility(View.VISIBLE);
            }
            return;
        }
        if (itemCount() == 0) {
            if (renderConfirmedMissingCreator()) return;
            empty.setText(endReached
                    ? "No matching pictures or videos were found.\nTap to try again."
                    : "No matching pictures or videos loaded.\nTap to load more.");
        } else if (!creatorFilter.query.isEmpty()) {
            empty.setText(endReached || currentPage == 0
                    ? "No posts match in this tab.\nTap to change the filter."
                    : "No matches in the loaded posts.\nTap to load more.");
        } else if (tab == CREATOR_TAB_PICTURES) {
            empty.setText(endReached
                    ? "No pictures were found for this creator."
                    : "No pictures loaded yet.\nTap to load more.");
        } else if (tab == CREATOR_TAB_VIDEOS) {
            empty.setText(endReached
                    ? "No videos were found for this creator."
                    : "No videos loaded yet.\nTap to load more.");
        } else {
            empty.setText("No media loaded yet.\nTap to try again.");
        }
        empty.setVisibility(View.VISIBLE);
    }

    private void openVideo(NativeContentItem item) {
        openVideo(item, -1L, null);
    }

    private void openVideo(NativeContentItem item, long startPosition) {
        openVideo(item, startPosition, null);
    }

    private void openVideo(
            NativeContentItem item,
            long startPosition,
            View sourceView
    ) {
        if (showDetailsMode && ShowsWatchLaunch.isLaunching(this)) return;
        final List<NativeContentItem> watchItems = showDetailsMode
                ? new ArrayList<>(showEpisodes)
                : java.util.Collections.emptyList();
        if (showDetailsMode) {
            Intent intent = new Intent(this, VideoDetailActivity.class);
            intent.putExtra(PlayerActivity.EXTRA_PAGE_URL, item.url);
            intent.putExtra(PlayerActivity.EXTRA_TITLE, item.title);
            intent.putExtra(VideoDetailActivity.EXTRA_VIEWS, item.views);
            intent.putExtra(VideoDetailActivity.EXTRA_UPLOADER, item.uploader);
            intent.putExtra(VideoDetailActivity.EXTRA_COMMENTS, item.comments);
            intent.putExtra(VideoDetailActivity.EXTRA_RELATED_FEED_URL, baseUrl);
            intent.putExtra(VideoDetailActivity.EXTRA_SOURCE, source);
            if (startPosition >= 0L) {
                intent.putExtra(PlayerActivity.EXTRA_START_POSITION, startPosition);
            }
            ShowsWatchSession.attach(intent, watchItems,
                    NativeContentItem.KIND_SERIES.equals(showKind), title);
            if (isMixedMediaAlbum()) ShowsWatchSession.attachAlbum(intent, bunkrGallerySessionId);
            ShowsPlaybackOrientationPolicy.requireManualLandscapeFullscreen(intent);
            if (item.imageUrl != null && !item.imageUrl.trim().isEmpty()) {
                intent.putExtra(VideoDetailActivity.EXTRA_POSTER_URL, item.imageUrl);
            }
            progress.setVisibility(View.GONE);
            ShowsWatchLaunch.start(this, intent, sourceView);
            return;
        }
        progress.setVisibility(View.VISIBLE);
        final int requestGeneration = generation;
        io.execute(() -> {
            CrazyShitRepository.StreamInfo stream = null;
            Exception resolveError = null;
            try {
                stream = PlayableSourceRouter.resolve(this, item);
            } catch (Exception error) {
                resolveError = error;
            }
            CrazyShitRepository.StreamInfo resolved = stream;
            Throwable failure = resolveError;
            runOnUiThread(() -> {
                if (requestGeneration != generation || isFinishing()) return;
                progress.setVisibility(View.GONE);
                if (resolved == null || resolved.mediaUrl == null || resolved.mediaUrl.isEmpty()) {
                    if (BunkrMaintenanceUi.showIfConfirmed(this, item.url, failure,
                            () -> openVideo(item, startPosition, sourceView))) return;
                    ZeroChillToast.makeText(
                            this,
                            "Couldn't resolve this video natively right now.",
                            ZeroChillToast.LENGTH_SHORT
                    ).show();
                    return;
                }
                Intent intent = new Intent(this, VideoDetailActivity.class);
                intent.putExtra(PlayerActivity.EXTRA_MEDIA_URL, resolved.mediaUrl);
                intent.putExtra(PlayerActivity.EXTRA_PAGE_URL, showDetailsMode ? item.url : resolved.pageUrl);
                intent.putExtra(PlayerActivity.EXTRA_TITLE, item.title);
                intent.putExtra(VideoDetailActivity.EXTRA_VIEWS, item.views);
                intent.putExtra(VideoDetailActivity.EXTRA_UPLOADER, item.uploader);
                intent.putExtra(VideoDetailActivity.EXTRA_COMMENTS, item.comments);
                intent.putExtra(VideoDetailActivity.EXTRA_RELATED_FEED_URL, baseUrl);
                intent.putExtra(VideoDetailActivity.EXTRA_SOURCE, source);
                if (startPosition >= 0L) intent.putExtra(PlayerActivity.EXTRA_START_POSITION, startPosition);
                if (showDetailsMode) {
                    ShowsWatchSession.attach(intent, watchItems,
                            NativeContentItem.KIND_SERIES.equals(showKind), title);
                    ShowsPlaybackOrientationPolicy.requireManualLandscapeFullscreen(intent);
                }
                if (item.imageUrl != null && !item.imageUrl.trim().isEmpty()) {
                    intent.putExtra(VideoDetailActivity.EXTRA_POSTER_URL, item.imageUrl);
                }
                intent.putExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER, resolved.requestReferer);
                try {
                    String agent = WebSettings.getDefaultUserAgent(this);
                    if (XMegaDriveRepository.isXMegaDriveUrl(item.url)
                            || (resolved.pageUrl != null
                            && XMegaDriveRepository.isXMegaDriveUrl(resolved.pageUrl))) {
                        String session = XMegaDriveBrowserFetch.sessionUserAgent();
                        if (session != null && !session.trim().isEmpty()) agent = session.trim();
                    }
                    intent.putExtra(PlayerActivity.EXTRA_USER_AGENT, agent);
                } catch (Exception ignored) {
                }
                try {
                    String cookies = CookieManager.getInstance().getCookie(resolved.mediaUrl);
                    if ((cookies == null || cookies.isEmpty()) && resolved.pageUrl != null) {
                        cookies = CookieManager.getInstance().getCookie(resolved.pageUrl);
                    }
                    if (cookies != null) intent.putExtra(PlayerActivity.EXTRA_COOKIES, cookies);
                } catch (Exception ignored) {
                }
                startActivity(intent);
            });
        });
    }

    private void openMeme(NativeContentItem item) {
        Intent intent = new Intent(this, MemeViewerActivity.class);
        intent.putExtra(MemeViewerActivity.EXTRA_TITLE, item.title);
        intent.putExtra(MemeViewerActivity.EXTRA_PAGE_URL, item.url);
        intent.putExtra(MemeViewerActivity.EXTRA_IMAGE_URL, item.imageUrl);
        startActivity(intent);
    }

    private void pickCreatorAvatar(NativeContentItem item) {
        if (item == null || !item.isImage()) {
            if (creatorTabsPager != null) {
                creatorTabsPager.setCurrentItem(CREATOR_TAB_PICTURES, true);
            }
            ZeroChillToast.makeText(this, "Choose a picture for the avatar.", ZeroChillToast.LENGTH_SHORT).show();
            return;
        }
        String imageUrl = value(item.imageUrl, "");
        if (imageUrl.isEmpty()) imageUrl = value(item.url, "");
        if (!isRemoteUrl(imageUrl)) {
            ZeroChillToast.makeText(this, "That picture cannot be used as an avatar.", ZeroChillToast.LENGTH_SHORT)
                    .show();
            return;
        }
        String referer = creatorAvatarReferer(item);
        startActivityForResult(
                CreatorAvatarCropActivity.create(this, imageUrl, referer),
                REQUEST_CREATOR_AVATAR_CROP
        );
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_CREATOR_AVATAR_CROP
                || resultCode != Activity.RESULT_OK
                || data == null) return;

        String imageUrl = value(data.getStringExtra(CreatorAvatarCropActivity.EXTRA_IMAGE_URL), "");
        String referer = value(data.getStringExtra(CreatorAvatarCropActivity.EXTRA_REFERER), "");
        if (!isRemoteUrl(imageUrl)) return;

        Intent result = new Intent()
                .putExtra(EXTRA_PICKED_AVATAR_URL, imageUrl)
                .putExtra(EXTRA_PICKED_AVATAR_REFERER, referer)
                .putExtra(
                        EXTRA_PICKED_AVATAR_FOCUS_X,
                        data.getFloatExtra(
                                CreatorAvatarCropActivity.EXTRA_FOCUS_X,
                                CreatorAvatarOverrideStore.DEFAULT_FOCUS
                        )
                )
                .putExtra(
                        EXTRA_PICKED_AVATAR_FOCUS_Y,
                        data.getFloatExtra(
                                CreatorAvatarCropActivity.EXTRA_FOCUS_Y,
                                CreatorAvatarOverrideStore.DEFAULT_FOCUS
                        )
                )
                .putExtra(
                        EXTRA_PICKED_AVATAR_ZOOM,
                        data.getFloatExtra(
                                CreatorAvatarCropActivity.EXTRA_ZOOM,
                                CreatorAvatarOverrideStore.DEFAULT_ZOOM
                        )
                );
        setResult(Activity.RESULT_OK, result);
        finish();
    }

    private String creatorAvatarReferer(NativeContentItem item) {
        if (item == null) return "";
        String wikiFeetReferer = WikiFeetRepository.imageReferer(item);
        if (!wikiFeetReferer.isEmpty()) return wikiFeetReferer;
        if (!FapelloRepository.isPostUrl(item.url)
                && FapelloRepository.isModelUrl(item.uploader)) {
            return value(item.uploader, "");
        }
        if (OnlyHavenRepository.isOnlyHavenUrl(item.uploader)) {
            return value(item.uploader, "");
        }
        return value(item.url, "");
    }

    private boolean isRemoteUrl(String url) {
        if (url == null) return false;
        String clean = url.trim().toLowerCase(java.util.Locale.US);
        return clean.startsWith("https://") || clean.startsWith("http://");
    }

    private void openBunkrGallery(
            int position,
            NativeContentItem item,
            View transitionAnchor
    ) {
        List<NativeContentItem> filtered = albumDiscovery != null && !albumDiscovery.query().isEmpty()
                ? albumGridAdapter.snapshot() : null;
        openBunkrGallery(position, item, transitionAnchor, filtered);
    }

    private void openBunkrGallery(int position, NativeContentItem item, View transitionAnchor,
                                  List<NativeContentItem> selection) {
        if (item != null) PlaybackFailureHistory.record(isCreatorGallery()
                ? PlaybackFailureHistory.Event.CREATOR_GRID_TAP : PlaybackFailureHistory.Event.ALBUM_GRID_TAP,
                item.url, null, null, null);
        if (item == null || (!isMixedMediaAlbum() && bunkrGalleryAdapter == null)) {
            if (item != null) PlaybackFailureHistory.record(PlaybackFailureHistory.Event.GRID_OPEN_BLOCKED, item.url, null, null, null);
            return;
        }
        String viewerSession = bunkrGallerySessionId;
        if (selection != null) {
            // A match can be hundreds of pages away. Swipe only through the selected
            // results and keep the full album's cursor and ordering intact for Back.
            viewerSession = BunkrGallerySessionStore.create(title, baseUrl);
            BunkrGallerySessionStore.replace(viewerSession, selection, 1, true);
        } else if (!isCreatorGallery()) BunkrGallerySessionStore.replace(
                bunkrGallerySessionId,
                isMixedMediaAlbum() ? bunkrAlbumItems : bunkrGalleryAdapter.snapshot(),
                currentPage,
                endReached
        );
        if (isCreatorGallery()) {
            // The view can include pinned items and an in-flight preview. Its paging state
            // may already be out of date relative to the committed gallery cursor.
            BunkrGallerySessionStore.appendPreview(bunkrGallerySessionId, creatorFilter.active()
                    ? bunkrGalleryAdapter.sourceSnapshot() : activeCreatorAdapter().snapshot());
            if (creatorFilter.active()) {
                BunkrGallerySessionStore.Snapshot full = BunkrGallerySessionStore.snapshot(bunkrGallerySessionId);
                if (full != null) {
                    int index = 0;
                    for (NativeContentItem original : filterCreatorItems(full.items, activeCreatorTab())) {
                        if (WikiFeetRepository.isRetiredItem(original)
                                || (original.isImage() && omittedBlackImages.contains(original.url))) continue;
                        if (original.url.equals(item.url)) { position = index; break; }
                        index++;
                    }
                }
            }
        }
        Intent intent = new Intent(this, BunkrGalleryActivity.class);
        intent.putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, viewerSession);
        intent.putExtra(BunkrGalleryActivity.EXTRA_TITLE, title);
        intent.putExtra(BunkrGalleryActivity.EXTRA_ALBUM_URL, baseUrl);
        intent.putExtra(BunkrGalleryActivity.EXTRA_CREATOR_QUERY, creatorQuery);
        intent.putExtra(BunkrGalleryActivity.EXTRA_FAPELLO_PROFILE_URL, fapelloProfileUrl);
        intent.putExtra(EXTRA_CREATOR_GALLERY_CACHE_KEY, creatorGalleryCacheKey);
        intent.putStringArrayListExtra(EXTRA_CREATOR_SEED_NAMES, creatorSeedNames);
        intent.putStringArrayListExtra(EXTRA_CREATOR_SEED_URLS, creatorSeedUrls);
        intent.putStringArrayListExtra(EXTRA_CREATOR_SEED_IMAGES, creatorSeedImages);
        intent.putStringArrayListExtra(EXTRA_CREATOR_ALIASES, creatorAliases);
        intent.putExtra(
                BunkrGalleryActivity.EXTRA_MEDIA_FILTER,
                selection != null ? BunkrGalleryActivity.FILTER_ALL
                        : isMixedMediaAlbum() ? AlbumMediaPresentation.viewerFilter(albumMediaFilter)
                        : !isCreatorGallery() || activeCreatorTab() == CREATOR_TAB_ALL
                        ? BunkrGalleryActivity.FILTER_ALL
                        : activeCreatorTab() == CREATOR_TAB_PICTURES
                        ? BunkrGalleryActivity.FILTER_PICTURES
                        : BunkrGalleryActivity.FILTER_VIDEOS
        );
        // Exclusions are presentation-only; never remove media from the persisted session.
        intent.putStringArrayListExtra(BunkrGalleryActivity.EXTRA_OMITTED_BLACK_IMAGES,
                new ArrayList<>(omittedBlackImages));
        intent.putExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL, item.url);
        intent.putExtra(BunkrGalleryActivity.EXTRA_INITIAL_POSITION, position);
        GalleryMediaTransition.start(this, intent, transitionAnchor, item);
        PlaybackFailureHistory.record(PlaybackFailureHistory.Event.GRID_VIEWER_LAUNCHED, item.url, null, null, null);
    }

    private void openAlbumPictures() {
        for (NativeContentItem item : bunkrAlbumItems) if (item.isImage()) {
            openBunkrGallery(0, item, albumImagesAction);
            return;
        }
    }

    private void showGalleryContextMenu(NativeContentItem item, View anchor) {
        if (galleryContextMenu != null) galleryContextMenu.dismissFromHost();
        boolean favorite = mediaFavoriteUrls.contains(item.url);
        NativeContentItem origin = creatorGalleryCacheKey.startsWith("merged:") ? item
                : item.withOriginCreatorProfile(CollectionOrigin.profile(fapelloProfileUrl));
        if (getSharedPreferences("app_prefs", MODE_PRIVATE).getBoolean("haptics_enabled", true))
            anchor.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                    android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
        galleryContextMenu = ShitTokShareSheet.open(this, item, null, SharedContentReference.fromItem(item),
                VideoActionSheet.section("ACTIONS",
                        VideoActionSheet.action(R.drawable.ic_player_play, "Open", "", () -> {
                            BunkrGalleryAdapter active = activeCreatorAdapter();
                            int position = active == null ? -1 : active.indexOfUrl(item.url);
                            if (position < 0) return;
                            RecyclerView.ViewHolder holder = activeCreatorRecycler().findViewHolderForAdapterPosition(position);
                            View media = holder instanceof BunkrGalleryAdapter.Holder
                                    ? ((BunkrGalleryAdapter.Holder) holder).image : anchor;
                            openBunkrGallery(position, item, media);
                        }),
                        VideoActionSheet.action(favorite ? R.drawable.ic_action_heart_filled
                                : R.drawable.ic_action_heart_outline, favorite ? "Unfavorite" : "Favorite", "", () -> io.execute(() -> {
                            LibrarySaveActions.changeMediaFavorite(this, origin, !favorite, creatorGalleryCacheKey,
                                    this::refreshMediaFavorites);
                        })),
                        VideoActionSheet.action(R.drawable.ic_action_download, "Download", "",
                                () -> GalleryMediaDownloader.download(this, io, item, "", "", null)),
                        VideoActionSheet.action(R.drawable.ic_nav_saved, "Save to collections", "",
                                () -> MediaCollectionPicker.show(this, origin, creatorGalleryCacheKey, this::refreshMediaFavorites))));
        ShitTokShareSheet sheet = galleryContextMenu;
        if (sheet != null) sheet.setOnDismissListener(dialog -> {
            if (galleryContextMenu == sheet) galleryContextMenu = null;
        });
    }

    private void refreshMediaFavorites() {
        if (!isCreatorGallery()) return;
        final int request = ++favoriteReadGeneration;
        io.execute(() -> {
            java.util.Set<String> urls = new java.util.HashSet<>();
            java.util.List<NativeContentItem> pinned = new java.util.ArrayList<>();
            java.util.Map<String, Long> durations = new java.util.HashMap<>();
            if (!creatorAvatarPickerMode) for (PlaybackHistoryStore.Item entry : PlaybackHistoryStore.load(this))
                if (entry.durationMs > 0) durations.put(entry.pageUrl, entry.durationMs);
            for (FavoriteStore.Item saved : FavoriteStore.mediaFavorites(this)) {
                urls.add(saved.url);
                if (saved.content != null && !WikiFeetRepository.isRetiredItem(saved.content)
                        && creatorGalleryCacheKey.equals(saved.galleryKey)) pinned.add(saved.content);
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || request != favoriteReadGeneration) return;
                mediaFavoriteUrls.clear(); mediaFavoriteUrls.addAll(urls);
                pinnedCreatorMedia.clear(); pinnedCreatorMedia.addAll(pinned);
                for (int tab = 0; tab < CREATOR_TAB_COUNT; tab++) {
                    BunkrGalleryAdapter gallery = creatorTabAdapters[tab];
                    if (gallery == null) continue;
                    gallery.setPlaybackDurations(durations);
                    gallery.setFavoriteUrls(urls);
                    gallery.appendPinned(filterCreatorItems(pinned, tab));
                }
                updateCreatorTabLabels();
            });
        });
    }

    private void showItemMenu(NativeContentItem item, View anchor) {
        if (item.isVideo() && !memeMode && !(isBunkr() && !showDetailsMode)) {
            showVideoItemMenu(item);
            return;
        }
        ShitTokShareSheet.share(this, item, null, VideoActionSheet.section("ACTIONS",
                item.isVideo() ? VideoActionSheet.action(R.drawable.ic_action_download,
                        "Download video", "", () -> VideoDownloadStore.downloadPage(this, item)) : null,
                VideoActionSheet.action(R.drawable.ic_more_website, "Open source website", "",
                        () -> openWebsite(item.url))));
    }

    private void showVideoItemMenu(NativeContentItem item) {
        String saveTitle = FavoriteStore.contains(this, item.url)
                ? "Remove from Watch Later"
                : "Watch Later";
        ArrayList<VideoActionSheet.Action> actions = new ArrayList<>();
        if (isBunkrAlbum()) actions.add(VideoActionSheet.action(
                R.drawable.ic_action_link, "Original filename", item.title,
                () -> BunkrAlbumTitles.showOriginal(this, item)));
        if (item.isVideo() && item.url != null && !item.url.isEmpty()) {
            actions.add(VideoActionSheet.action(
                    R.drawable.ic_action_comments,
                    "Comments",
                    "Join the ZeroChill conversation",
                    () -> new InlineCommentsDialog(
                            this,
                            item.url,
                            item.title,
                            "",
                            null
                    ).show()
            ));
        }
        if (!showDetailsMode) actions.add(VideoActionSheet.action(
                R.drawable.ic_player_play,
                "Video details",
                "Open the ZEROCHILL player, actions, and related videos",
                () -> openVideo(item)
        ));
        if (!showDetailsMode) actions.add(VideoActionSheet.action(
                R.drawable.ic_more_website,
                "Open source website",
                "Open the original video page",
                () -> openWebsite(item.url)
        ));

        if (showDetailsMode) actions.add(0, VideoActionSheet.action(
                R.drawable.ic_player_play, "Play Next", "Play after the current Shows video",
                () -> {
                    VideoDetailActivity.setShowsPlayNext(this, item, source, baseUrl);
                    ZeroChillToast.makeText(this, "Episode will play next in Shows.", ZeroChillToast.LENGTH_SHORT).show();
                }));
        VideoDownloadStore.Entry savedDownload = null;
        if (showDetailsMode) for (VideoDownloadStore.Entry entry : VideoDownloadStore.entries(this)) {
            if (item.url.equals(entry.pageUrl)) { savedDownload = entry; break; }
        }
        final VideoDownloadStore.Entry download = savedDownload;
        ShitTokShareSheet.share(
                this, item, null,
                VideoActionSheet.section(
                        "SAVE",
                        VideoActionSheet.action(
                                R.drawable.ic_action_download,
                                download == null ? "Download" : download.status == android.app.DownloadManager.STATUS_SUCCESSFUL
                                        ? "Delete download" : "Manage download",
                                download == null ? "Save this video for offline playback" : VideoDownloadStore.statusText(download),
                                () -> {
                                    if (download == null) VideoDownloadStore.downloadPage(this, item);
                                    else if (download.status == android.app.DownloadManager.STATUS_SUCCESSFUL) {
                                        new ZeroChillDialog.Builder(this).setTitle("Delete download?")
                                                .setMessage(item.title).setPositiveButton("Delete", (d, w) -> VideoDownloadStore.remove(this, download))
                                                .setNegativeButton("Cancel", null).show();
                                    } else startActivity(new Intent(this, DownloadedActivity.class));
                                }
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

    private void showOptions(View anchor) {
        if (showDetailsMode) return;
        ZeroChillMenu menu = new ZeroChillMenu(this, anchor);
        if (!isBunkr()) menu.getMenu().add(Menu.NONE, 1, 0, "View style");
        menu.getMenu().add(Menu.NONE, 2, 1, "Open website");
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                showViewStyleDialog();
                return true;
            }
            if (item.getItemId() == 2) {
                openWebsite(baseUrl);
                return true;
            }
            return false;
        });
        menu.show();
    }

    private void showViewStyleDialog() {
        if (showDetailsMode) return;
        String[] choices = {"Cards", "List", "Grid", "Posters"};
        int selected = viewMode();
        new ZeroChillDialog.Builder(this)
                .setTitle("View style")
                .setSingleChoiceItems(choices, selected, (dialog, which) -> {
                    getSharedPreferences("app_prefs", MODE_PRIVATE)
                            .edit()
                            .putInt("native_view_collection", which)
                            .apply();
                    applyLayout();
                    dialog.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private int viewMode() {
        if (showDetailsMode) return NativeFeedAdapter.VIEW_LIST;
        int mode = getSharedPreferences("app_prefs", MODE_PRIVATE)
                .getInt("native_view_collection", NativeFeedAdapter.VIEW_LIST);
        if (mode < NativeFeedAdapter.VIEW_CARDS || mode > NativeFeedAdapter.VIEW_POSTERS) {
            return NativeFeedAdapter.VIEW_LIST;
        }
        return mode;
    }

    private void applyLayout() {
        if (isCreatorGallery()) {
            for (RecyclerView creatorRecycler : creatorTabRecyclers) {
                if (creatorRecycler != null) applyCreatorGalleryLayout(creatorRecycler);
            }
            RecyclerView active = activeCreatorRecycler();
            if (active != null) recycler = active;
            return;
        }
        if (isMixedMediaAlbum() && albumGridAdapter != null) {
            applyCreatorGalleryLayout(recycler);
            return;
        }
        if (recycler == null || (adapter == null && bunkrGalleryAdapter == null)) return;
        if (showDetailsMode) {
            if (recycler.getLayoutManager() == null) {
                recycler.setLayoutManager(new LinearLayoutManager(this));
            }
            return;
        }
        RecyclerView.LayoutManager old = recycler.getLayoutManager();
        int position = 0;
        int offset = 0;
        if (old instanceof LinearLayoutManager) {
            LinearLayoutManager lm = (LinearLayoutManager) old;
            position = Math.max(0, lm.findFirstVisibleItemPosition());
            View anchor = lm.findViewByPosition(position);
            if (anchor != null) offset = anchor.getTop() - recycler.getPaddingTop();
        }

        if (isBunkr()) {
            Configuration config = getResources().getConfiguration();
            boolean landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE;
            int columns;
            if (landscape) columns = config.screenWidthDp >= 900 ? 7 : 5;
            else columns = config.screenWidthDp >= 600 ? 5 : 3;
            if (old instanceof GridLayoutManager
                    && ((GridLayoutManager) old).getSpanCount() == columns) return;
            GridLayoutManager gallery = new GridLayoutManager(this, columns);
            recycler.setLayoutManager(gallery);
            if (bunkrGalleryAdapter.getItemCount() > 0) {
                int safe = Math.min(position, bunkrGalleryAdapter.getItemCount() - 1);
                gallery.scrollToPositionWithOffset(safe, offset);
            }
            return;
        }

        int mode = viewMode();
        adapter.setViewMode(mode);
        LinearLayoutManager next;
        if (mode == NativeFeedAdapter.VIEW_GRID || mode == NativeFeedAdapter.VIEW_POSTERS) {
            Configuration config = getResources().getConfiguration();
            boolean landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE;
            int columns = landscape && config.screenWidthDp >= 900 ? 3 : 2;
            GridLayoutManager grid = new GridLayoutManager(this, columns);
            grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
                @Override
                public int getSpanSize(int adapterPosition) {
                    return adapter.isSectionAt(adapterPosition) ? columns : 1;
                }
            });
            next = grid;
        } else {
            next = new LinearLayoutManager(this);
        }
        recycler.setLayoutManager(next);
        if (adapter.getItemCount() > 0) {
            int safe = Math.min(position, adapter.getItemCount() - 1);
            next.scrollToPositionWithOffset(safe, offset);
        }
    }

    private void applyCreatorGalleryLayout(RecyclerView list) {
        if (list == null) return;
        RecyclerView.LayoutManager old = list.getLayoutManager();
        // Resume/reentry must retain the holders and their loaded Glide drawables.
        // Replacing an unchanged manager briefly redraws the entire grid as placeholders.
        if (old instanceof StaggeredGridLayoutManager
                && ((StaggeredGridLayoutManager) old).getSpanCount()
                        == creatorGalleryColumnCount()) return;
        int position = 0;
        int offset = 0;
        if (old != null) {
            int[] range = visibleRange(old);
            position = Math.max(0, range[0]);
            View anchor = old.findViewByPosition(position);
            if (anchor != null) offset = anchor.getTop() - list.getPaddingTop();
        }

        StaggeredGridLayoutManager gallery = new GalleryGridLayoutManager(creatorGalleryColumnCount(), list);
        gallery.setGapStrategy(StaggeredGridLayoutManager.GAP_HANDLING_MOVE_ITEMS_BETWEEN_SPANS);
        list.setLayoutManager(gallery);
        updateCreatorGalleryOverlayDensity(list, gallery.getSpanCount());
        RecyclerView.Adapter<?> listAdapter = list.getAdapter();
        if (listAdapter != null && listAdapter.getItemCount() > 0) {
            int safe = Math.min(position, listAdapter.getItemCount() - 1);
            gallery.scrollToPositionWithOffset(safe, offset);
        }
    }

    private int creatorGalleryColumnCount() {
        if (creatorGalleryColumns > 0) {
            return clamp(
                    creatorGalleryColumns,
                    creatorGalleryMinimumColumns(),
                    creatorGalleryMaximumColumns()
            );
        }
        creatorGalleryColumns = isMixedMediaAlbum()
                ? defaultCreatorGalleryColumnCount() : savedCreatorGalleryColumnCount();
        return creatorGalleryColumns;
    }

    private int savedCreatorGalleryColumnCount() {
        int fallback = defaultCreatorGalleryColumnCount();
        int saved = getSharedPreferences("app_prefs", MODE_PRIVATE)
                .getInt(creatorGalleryPreferenceKey(), fallback);
        return clamp(saved, creatorGalleryMinimumColumns(), creatorGalleryMaximumColumns());
    }

    private int defaultCreatorGalleryColumnCount() {
        Configuration config = getResources().getConfiguration();
        boolean landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE;
        if (landscape) return config.screenWidthDp >= 900 ? 7 : 5;
        return config.screenWidthDp >= 600 ? 4 : 2;
    }

    private int creatorGalleryMinimumColumns() {
        return getResources().getConfiguration().screenWidthDp >= 600 ? 3 : 2;
    }

    private int creatorGalleryMaximumColumns() {
        Configuration config = getResources().getConfiguration();
        if (config.screenWidthDp >= 900) return 8;
        if (config.screenWidthDp >= 600) return 7;
        return config.orientation == Configuration.ORIENTATION_LANDSCAPE ? 7 : 5;
    }

    private String creatorGalleryPreferenceKey() {
        Configuration config = getResources().getConfiguration();
        String size = config.screenWidthDp >= 600 ? "tablet" : "phone";
        String orientation = config.orientation == Configuration.ORIENTATION_LANDSCAPE
                ? "wide"
                : "tall";
        return "creator_gallery_columns_" + size + "_" + orientation;
    }

    private void showCreatorFilter() {
        galleryControls.showFilter(creatorFilter, this::applyCreatorFilter,
                !loading && !restoringBrowser && !endReached && currentPage > 0 ? () -> load(true) : null);
    }

    private void applyCreatorFilter(CreatorGalleryFilter next) {
        if (isFinishing() || isDestroyed() || (next.order == creatorFilter.order
                && next.query.equals(creatorFilter.query))) return;
        creatorFilter = next;
        galleryControls.describeFilter(next);
        for (int tab = 0; tab < CREATOR_TAB_COUNT; tab++) {
            RecyclerView grid = creatorTabRecyclers[tab];
            if (grid != null) grid.stopScroll();
            creatorTabAdapters[tab].setCreatorFilter(next);
            if (grid != null) grid.scrollToPosition(0);
        }
        updateCreatorTabLabels();
        updateCreatorEmptyState();
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP,
                ZeroChillDiagnostics.Event.MODE_CHANGED, next.order);
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP,
                ZeroChillDiagnostics.Event.LOCAL_RESULTS, itemCount());
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP,
                ZeroChillDiagnostics.Event.VISIBLE_RESULTS, activeCreatorAdapter().size());
    }

    private void showGalleryLayouts(View anchor) {
        ZeroChillMenu menu = new ZeroChillMenu(this, anchor);
        int current = creatorGalleryColumnCount();
        // One extra 2-column layout keeps wide media in its lane, avoiding holes above
        // full-span rows. All modes retain the natural ratio and original item order.
        for (int columns = creatorGalleryMinimumColumns(); columns <= creatorGalleryMaximumColumns(); columns++) {
            boolean selected = current == columns && (columns != 2 || !masonryGallery);
            if (columns != 2 || !creatorAvatarPickerMode)
                menu.getMenu().add(Menu.NONE, columns, Menu.NONE,
                        (selected ? "✓  " : "") + CreatorGalleryControls.layoutName(columns, false));
            if (columns == 2)
                menu.getMenu().add(Menu.NONE, 1, Menu.NONE,
                        (current == 2 && masonryGallery ? "✓  " : "") + CreatorGalleryControls.layoutName(2, true));
        }
        int count = activeCreatorAdapter().size();
        if (count >= 40) {
            menu.getMenu().add(Menu.NONE, 10, Menu.NONE, "Jump to middle");
            menu.getMenu().add(Menu.NONE, 11, Menu.NONE, "Jump to last loaded");
        }
        menu.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == 10 || id == 11) {
                RecyclerView list = activeCreatorRecycler();
                int loaded = activeCreatorAdapter().size();
                if (list != null && loaded > 0) {
                    list.stopScroll();
                    creatorAppBar.setExpanded(false, false);
                    list.scrollToPosition(id == 10 ? loaded / 2 : loaded - 1);
                }
            } else {
                chooseGalleryLayout(Math.max(2, id), id == 1);
            }
            return true;
        });
        menu.show();
    }

    private void chooseGalleryLayout(int columns, boolean masonry) {
        if (columns == 2 && masonry != masonryGallery && !creatorAvatarPickerMode) {
            masonryGallery = masonry;
            getSharedPreferences("app_prefs", MODE_PRIVATE).edit()
                    .putBoolean("creator_gallery_masonry", masonry).apply();
            for (BunkrGalleryAdapter adapter : creatorTabAdapters)
                if (adapter != null) adapter.setWideLandscapeRows(!masonry);
        }
        changeCreatorGalleryColumns(columns - creatorGalleryColumnCount());
        galleryControls.describeLayout(creatorGalleryColumnCount(), masonryGallery);
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP,
                ZeroChillDiagnostics.Event.MODE_CHANGED, masonry && columns == 2 ? 1 : columns);
    }

    private void changeCreatorGalleryColumns(int delta) {
        int next = clamp(
                creatorGalleryColumnCount() + delta,
                creatorGalleryMinimumColumns(),
                creatorGalleryMaximumColumns()
        );
        if (next == creatorGalleryColumns) return;
        creatorGalleryColumns = next;
        if (isMixedMediaAlbum()) {
            if (recycler != null) {
                updateCreatorGalleryOverlayDensity(recycler, next);
                RecyclerView.LayoutManager manager = recycler.getLayoutManager();
                if (manager instanceof StaggeredGridLayoutManager) {
                    ((StaggeredGridLayoutManager) manager).setSpanCount(next);
                }
            }
            return;
        }
        galleryControls.describeLayout(next, masonryGallery);
        if (gallerySkeleton != null) gallerySkeleton.setColumns(next);
        getSharedPreferences("app_prefs", MODE_PRIVATE)
                .edit()
                .putInt(creatorGalleryPreferenceKey(), next)
                .apply();

        for (RecyclerView creatorRecycler : creatorTabRecyclers) {
            if (creatorRecycler == null) continue;
            RecyclerView.LayoutManager manager = creatorRecycler.getLayoutManager();
            updateCreatorGalleryOverlayDensity(creatorRecycler, next);
            if (manager instanceof StaggeredGridLayoutManager) {
                StaggeredGridLayoutManager grid = (StaggeredGridLayoutManager) manager;
                if (grid.getSpanCount() != next) {
                    int position = visibleRange(grid)[0];
                    View anchor = grid.findViewByPosition(position);
                    int offset = anchor == null ? 0 : anchor.getTop() - creatorRecycler.getPaddingTop();
                    grid.setSpanCount(next);
                    if (anchor != null) grid.scrollToPositionWithOffset(position, offset);
                }
            } else {
                applyCreatorGalleryLayout(creatorRecycler);
            }
        }
    }

    private void attachCreatorGalleryPinch(RecyclerView list) {
        final float[] accumulatedScale = {1f};
        final int[] startColumns = {creatorGalleryColumnCount()};
        final int[] focusPosition = {RecyclerView.NO_POSITION};
        final int[] focusOffset = {0};
        final boolean[] pinching = {false};
        ScaleGestureDetector detector = new ScaleGestureDetector(
                this,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScaleBegin(ScaleGestureDetector scaleDetector) {
                        accumulatedScale[0] = 1f;
                        startColumns[0] = creatorGalleryColumnCount();
                        list.animate().cancel();
                        list.stopScroll();
                        View focus = list.findChildViewUnder(
                                scaleDetector.getFocusX(), scaleDetector.getFocusY());
                        focusPosition[0] = focus == null ? RecyclerView.NO_POSITION
                                : list.getChildAdapterPosition(focus);
                        focusOffset[0] = focus == null ? 0 : focus.getTop() - list.getPaddingTop();
                        list.setPivotX(scaleDetector.getFocusX());
                        list.setPivotY(scaleDetector.getFocusY());
                        list.requestDisallowInterceptTouchEvent(true);
                        return true;
                    }

                    @Override
                    public boolean onScale(ScaleGestureDetector scaleDetector) {
                        accumulatedScale[0] = Math.max(0.38f, Math.min(3f,
                                accumulatedScale[0] * scaleDetector.getScaleFactor()));
                        float density = Math.max(creatorGalleryMinimumColumns(),
                                Math.min(creatorGalleryMaximumColumns(),
                                        startColumns[0] / accumulatedScale[0]));
                        int columns = Math.round(density);

                        // Keep the visual surface centered under the user's fingers while the
                        // underlying staggered grid changes density.
                        list.setPivotX(scaleDetector.getFocusX());
                        list.setPivotY(scaleDetector.getFocusY());

                        StaggeredGridLayoutManager grid =
                                (StaggeredGridLayoutManager) list.getLayoutManager();
                        if (grid != null && grid.getSpanCount() != columns) {
                            morphCreatorGridSpanChange(
                                    list,
                                    grid,
                                    columns,
                                    focusPosition[0],
                                    focusOffset[0]
                            );
                        }

                        // Scale the whole surface between integer span counts so thumbnail
                        // size follows the gesture continuously instead of stepping.
                        float remainder = columns / density;
                        list.setScaleX(remainder);
                        list.setScaleY(remainder);
                        return true;
                    }

                    @Override
                    public void onScaleEnd(ScaleGestureDetector scaleDetector) {
                        int next = clamp(Math.round(startColumns[0] / accumulatedScale[0]),
                                creatorGalleryMinimumColumns(), creatorGalleryMaximumColumns());
                        if (next != creatorGalleryColumns) {
                            changeCreatorGalleryColumns(next - creatorGalleryColumns);
                        }
                        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                            list.animate()
                                    .scaleX(1f)
                                    .scaleY(1f)
                                    .setDuration(CREATOR_GRID_RELEASE_DURATION_MS)
                                    .setInterpolator(new android.view.animation.PathInterpolator(
                                            0.20f, 0f, 0.05f, 1f))
                                    .start();
                        } else {
                            list.setScaleX(1f);
                            list.setScaleY(1f);
                        }
                        accumulatedScale[0] = 1f;
                    }
                }
        );

        list.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
            private boolean scaling;

            @Override
            public boolean onInterceptTouchEvent(
                    @NonNull RecyclerView view,
                    @NonNull MotionEvent event
            ) {
                if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) {
                    pinching[0] = true;
                    refresh.setEnabled(false);
                    if (creatorTabsPager != null) creatorTabsPager.setUserInputEnabled(false);
                    view.requestDisallowInterceptTouchEvent(true);
                }
                detector.onTouchEvent(event);
                if (pinching[0] || detector.isInProgress()) {
                    scaling = true;
                    view.requestDisallowInterceptTouchEvent(true);
                    if (event.getActionMasked() != MotionEvent.ACTION_UP &&
                            event.getActionMasked() != MotionEvent.ACTION_CANCEL) return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_UP ||
                        event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    scaling = false;
                    pinching[0] = false;
                    refresh.setEnabled(true);
                    if (creatorTabsPager != null) creatorTabsPager.setUserInputEnabled(true);
                    view.requestDisallowInterceptTouchEvent(false);
                }
                return scaling;
            }

            @Override
            public void onTouchEvent(
                    @NonNull RecyclerView view,
                    @NonNull MotionEvent event
            ) {
                detector.onTouchEvent(event);
                if (event.getActionMasked() == MotionEvent.ACTION_UP ||
                        event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    scaling = false;
                    pinching[0] = false;
                    refresh.setEnabled(true);
                    if (creatorTabsPager != null) creatorTabsPager.setUserInputEnabled(true);
                    view.requestDisallowInterceptTouchEvent(false);
                }
            }
        });
    }

    private void updateCreatorGalleryOverlayDensity(RecyclerView list, int columns) {
        if (list == null) return;
        RecyclerView.Adapter<?> listAdapter = list.getAdapter();
        if (listAdapter instanceof BunkrGalleryAdapter) {
            ((BunkrGalleryAdapter) listAdapter).setGridColumns(columns);
        }
    }

    private void pulseCreatorGalleryMorph(RecyclerView list) {
        if (list == null) return;
        RecyclerView.Adapter<?> listAdapter = list.getAdapter();
        if (listAdapter instanceof BunkrGalleryAdapter) {
            ((BunkrGalleryAdapter) listAdapter).pulseGridMorph(list);
        }
    }

    private void morphCreatorGridSpanChange(
            RecyclerView list,
            StaggeredGridLayoutManager grid,
            int columns,
            int focusPosition,
            int focusOffset
    ) {
        if (list == null || grid == null || grid.getSpanCount() == columns) return;

        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) {
            updateCreatorGalleryOverlayDensity(list, columns);
            grid.setSpanCount(columns);
            if (focusPosition != RecyclerView.NO_POSITION) {
                grid.scrollToPositionWithOffset(focusPosition, focusOffset);
            }
            return;
        }

        java.util.HashMap<Integer, CreatorGridSnapshot> before = new java.util.HashMap<>();
        float oldListScaleX = Math.max(0.01f, list.getScaleX());
        float oldListScaleY = Math.max(0.01f, list.getScaleY());

        for (int index = 0; index < list.getChildCount(); index++) {
            View child = list.getChildAt(index);
            int position = list.getChildAdapterPosition(child);
            if (position == RecyclerView.NO_POSITION) continue;

            int[] childLocation = new int[2];
            child.getLocationOnScreen(childLocation);
            float visualWidth = Math.max(
                    1f,
                    child.getWidth() * child.getScaleX() * oldListScaleX
            );
            float visualHeight = Math.max(
                    1f,
                    child.getHeight() * child.getScaleY() * oldListScaleY
            );
            float screenCenterX = childLocation[0] + (visualWidth / 2f);
            float screenCenterY = childLocation[1] + (visualHeight / 2f);

            before.put(position, new CreatorGridSnapshot(
                    screenCenterX,
                    screenCenterY,
                    visualWidth
            ));

            // A fast second threshold crossing can interrupt the previous morph. Capture its
            // current visual position above, then clear old properties before the new layout.
            child.animate().cancel();
            child.setTranslationX(0f);
            child.setTranslationY(0f);
            child.setScaleX(1f);
            child.setScaleY(1f);
            child.setRotation(0f);
            child.setAlpha(1f);
        }

        updateCreatorGalleryOverlayDensity(list, columns);

        final android.view.ViewTreeObserver observer = list.getViewTreeObserver();
        observer.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                android.view.ViewTreeObserver current = list.getViewTreeObserver();
                if (current.isAlive()) current.removeOnPreDrawListener(this);
                if (isFinishing() || isDestroyed() || list.getLayoutManager() != grid) {
                    return true;
                }

                float nextListScaleX = Math.max(0.01f, list.getScaleX());
                float nextListScaleY = Math.max(0.01f, list.getScaleY());
                android.view.animation.PathInterpolator curve =
                        new android.view.animation.PathInterpolator(0.20f, 0f, 0.05f, 1f);

                for (int index = 0; index < list.getChildCount(); index++) {
                    View child = list.getChildAt(index);
                    int position = list.getChildAdapterPosition(child);
                    CreatorGridSnapshot old = before.get(position);
                    if (old == null || child.getWidth() <= 0) continue;

                    int[] childLocation = new int[2];
                    child.getLocationOnScreen(childLocation);
                    float newVisualWidth = Math.max(1f, child.getWidth() * nextListScaleX);
                    float newVisualHeight = Math.max(1f, child.getHeight() * nextListScaleY);
                    float screenCenterX = childLocation[0] + (newVisualWidth / 2f);
                    float screenCenterY = childLocation[1] + (newVisualHeight / 2f);

                    float translationX =
                            (old.screenCenterX - screenCenterX) / nextListScaleX;
                    float translationY =
                            (old.screenCenterY - screenCenterY) / nextListScaleY;
                    float startScale = creatorGridMorphScale(
                            old.visualWidth,
                            newVisualWidth
                    );

                    // Apply the inverse transform before this new layout is ever drawn. The
                    // first rendered frame therefore matches the previous grid exactly.
                    child.setTranslationX(translationX);
                    child.setTranslationY(translationY);
                    child.setScaleX(startScale);
                    child.setScaleY(startScale);
                    child.setRotation(0f);
                    child.setAlpha(1f);
                    child.animate()
                            .translationX(0f)
                            .translationY(0f)
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(CREATOR_GRID_MORPH_DURATION_MS)
                            .setInterpolator(curve)
                            .start();
                }

                pulseCreatorGalleryMorph(list);
                return true;
            }
        });

        grid.setSpanCount(columns);
        if (focusPosition != RecyclerView.NO_POSITION) {
            grid.scrollToPositionWithOffset(focusPosition, focusOffset);
        }
        list.invalidate();
    }

    static float creatorGridMorphScale(float oldVisualWidth, float newVisualWidth) {
        if (oldVisualWidth <= 0f || newVisualWidth <= 0f) return 1f;
        return Math.max(0.76f, Math.min(1.24f, oldVisualWidth / newVisualWidth));
    }

    private static final class CreatorGridSnapshot {
        final float screenCenterX;
        final float screenCenterY;
        final float visualWidth;

        CreatorGridSnapshot(float screenCenterX, float screenCenterY, float visualWidth) {
            this.screenCenterX = screenCenterX;
            this.screenCenterY = screenCenterY;
            this.visualWidth = visualWidth;
        }
    }

    private int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private void openWebsite(String url) {
        Intent intent = new Intent(this, WebFallbackActivity.class);
        intent.putExtra(WebFallbackActivity.EXTRA_URL, url);
        startActivity(intent);
    }

    private boolean isEfukt() {
        return SOURCE_EFUKT.equals(source) || EfuktRepository.isEfuktUrl(baseUrl);
    }

    private boolean isBunkr() {
        return SOURCE_BUNKR.equals(source) || BunkrRepository.isAlbumUrl(baseUrl);
    }

    private boolean isBunkrAlbum() {
        return !isCreatorGallery() && BunkrRepository.isAlbumUrl(baseUrl);
    }

    private boolean isEromeAlbum() {
        return !isCreatorGallery() && EromeRepository.isAlbumUrl(baseUrl);
    }

    private boolean isMixedMediaAlbum() {
        return isBunkrAlbum() || isEromeAlbum();
    }

    private boolean usesAlbumSession() {
        return isBunkr() || isEromeAlbum();
    }

    private boolean isKaotic() {
        return SOURCE_KAOTIC.equals(source) || WebVideoSourceRepository.isKaoticUrl(baseUrl);
    }

    private boolean isBaddieHub() {
        return SOURCE_BADDIEHUB.equals(source) || BaddieHubRepository.isBaddieHubUrl(baseUrl);
    }

    private boolean isXMegaDrive() {
        return SOURCE_XMEGADRIVE.equals(source) || XMegaDriveRepository.isCategoryUrl(baseUrl);
    }

    private boolean isCreatorGallery() {
        return creatorQuery != null && !creatorQuery.isEmpty();
    }

    private boolean supportsComments() {
        return true;
    }

    private String showSourceLabel() {
        if (isEromeAlbum()) return "EROME ALBUM";
        if (isBunkrAlbum()) return "BUNKR ALBUM";
        if (isBaddieHub()) return "BADDIEHUB CATEGORY";
        if (isXMegaDrive()) return "XMEGADRIVE CATEGORY";
        if (isKaotic()) return "KAOTIC CATEGORY";
        if (isEfukt()) return "EFUKT SERIES";
        if (NativeContentItem.KIND_CATEGORY.equals(showKind)) return "CRAZYSHIT CATEGORY";
        return "CRAZYSHIT SHOW";
    }

    private TextView episodePageButton(String label, int direction) {
        TextView button = text(label, 13, Color.WHITE);
        button.setTypeface(null, android.graphics.Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        styleEpisodeControl(button, direction > 0);
        button.setMinHeight(dp(48));
        button.setSingleLine(false);
        button.setMaxLines(2);
        button.setOnClickListener(v -> {
            int next = episodeRangeStart + direction * ShowsEpisodeRanges.RANGE_SIZE;
            if (next < 0 || next >= showEpisodes.size()) return;
            episodeRangeStart = next;
            applyEpisodeRange(true, -1);
        });
        return button;
    }

    private void styleEpisodeControl(TextView button, boolean forward) {
        // Inline glass styling uses saved optics without recording a scrolling backdrop.
        boolean glass = AppearanceTheme.glassPreset(this) != AppearanceTheme.GlassPreset.OFF;
        int accent = AppearanceTheme.accent(this);
        android.graphics.drawable.GradientDrawable surface = new android.graphics.drawable.GradientDrawable();
        int fill = AppearanceTheme.surface(this);
        surface.setColor(Color.argb(glass ? Math.round(220f - 60f * AppearanceTheme.glassTransparency(this)) : 255,
                Color.red(fill), Color.green(fill), Color.blue(fill)));
        surface.setCornerRadius(dp(18));
        surface.setStroke(dp(1), Color.argb(glass ? Math.round(20f + 45f * AppearanceTheme.glassEdge(this)) : 30,
                Color.red(accent), Color.green(accent), Color.blue(accent)));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Color.argb(55, Color.red(accent),
                        Color.green(accent), Color.blue(accent))), surface,
                ZeroChillUi.rounded(this, Color.WHITE, Color.TRANSPARENT, R.dimen.zc_radius_pill)));
        button.setTextColor(forward ? AppearanceTheme.accent(this) : Color.WHITE);
        button.setLetterSpacing(0.02f);
        button.setPadding(dp(12), 0, dp(12), 0);
        button.setSingleLine(true);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.setElevation(0f);
        ZeroChillMotion.installPressFeedback(button);
    }

    private void maybePrefetchShowEpisodes() {
        if (isMixedMediaAlbum() || !showDetailsMode || !showsBrowserResumed || restoringBrowser || loading || endReached
                || isFinishing() || isDestroyed() || currentPage <= 0
                || episodePrefetchFailedPage == currentPage + 1
                || !ShowsEpisodeRanges.nearLoadedEnd(episodeRangeStart, showEpisodes.size())) return;
        load(true);
    }

    private void replaceShowEpisodes(List<NativeContentItem> items) {
        showEpisodes.clear();
        appendShowEpisodes(items);
    }

    private void appendShowEpisodes(List<NativeContentItem> items) {
        if (items == null || items.isEmpty()) return;
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (NativeContentItem existing : showEpisodes) {
            if (existing != null && existing.url != null && !existing.url.isEmpty()) {
                seen.add(existing.url);
            }
        }
        boolean series = SeriesArtwork.applies(baseUrl);
        for (NativeContentItem item : items) {
            if (item == null || item.isSection() || item.url == null || item.url.isEmpty()
                    || (series && SeriesArtwork.playLatest(item.title))
                    || (isMixedMediaAlbum() && !ShowsEpisodePlayback.playable(item))) continue;
            if (seen.add(item.url)) showEpisodes.add(item);
        }
    }

    private void saveAlbumBookmark() {
        String cover = albumCover.getTag() instanceof String ? (String) albumCover.getTag() : showImageUrl;
        AlbumBookmarks.show(this, new NativeContentItem(NativeContentItem.KIND_SERIES, title,
                baseUrl, cover, "", albumUploader, "", showDescription), this::refreshAlbumBookmark);
    }

    private void refreshAlbumBookmark() {
        String url = AlbumBookmarks.canonical(baseUrl);
        io.execute(() -> {
            boolean saved = MediaCollectionStore.load(getApplicationContext()).stream()
                    .anyMatch(group -> group.albums.containsKey(url));
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) albumDiscovery.setBookmarked(saved);
            });
        });
    }

    private void filterAlbum() {
        albumPagesRemaining = 0;
        RecyclerView.LayoutManager layout = recycler.getLayoutManager();
        if (albumDiscovery.isOpen() && beforeAlbumSearch == null && layout != null)
            beforeAlbumSearch = layout.onSaveInstanceState();
        albumAppBar.setExpanded(true, false);
        updateAlbumMediaPresentation();
        if (!albumDiscovery.isOpen() && beforeAlbumSearch != null && layout != null) {
            layout.onRestoreInstanceState(beforeAlbumSearch);
            beforeAlbumSearch = null;
        } else recycler.scrollToPosition(0);
        if (!albumDiscovery.query().isEmpty())
            albumDiscovery.trace(ZeroChillDiagnostics.Event.ALBUM_FILTER_RESULTS, albumResultCount);
    }

    private View buildCompactAlbumHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(12), 0, dp(12), dp(8));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(8), dp(8), dp(8));
        row.setBackground(BrowseUi.rounded(this, AppearanceTheme.surface(this), 18));
        albumCover = new ImageView(this);
        albumCover.setScaleType(ImageView.ScaleType.FIT_CENTER);
        albumCover.setBackground(BrowseUi.rounded(this, Color.rgb(25, 27, 31), 10));
        albumCover.setClipToOutline(true);
        row.addView(albumCover, new LinearLayout.LayoutParams(dp(88), dp(100)));
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(12), 0, 0, 0);
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        albumMediaHeading = text("ALBUM", 11, AppearanceTheme.accent(this));
        albumMediaHeading.setTypeface(null, android.graphics.Typeface.BOLD);
        copy.addView(albumMediaHeading);
        TextView name = text(title, 17, Color.WHITE);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setMaxLines(3);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        copy.addView(name);
        if (!albumUploader.isEmpty()) {
            TextView uploader = text(albumUploader, 12, Color.rgb(180, 180, 190));
            uploader.setSingleLine(true);
            uploader.setEllipsize(android.text.TextUtils.TruncateAt.END);
            copy.addView(uploader);
        }
        albumCounts = text(showDescription, 12, Color.rgb(180, 180, 190));
        albumCounts.setMaxLines(2);
        copy.addView(albumCounts);
        ImageView share = new ImageView(this);
        share.setImageResource(R.drawable.ic_action_share);
        share.setColorFilter(AppearanceTheme.primaryText(this));
        share.setPadding(dp(12), dp(12), dp(12), dp(12));
        share.setContentDescription("Share album");
        share.setOnClickListener(v -> ShitTokShareSheet.share(this, new NativeContentItem(
                NativeContentItem.KIND_SERIES, title, baseUrl,
                albumCover.getTag() instanceof String ? (String) albumCover.getTag() : showImageUrl,
                "", albumUploader, "")));
        ZeroChillMotion.installPressFeedback(share);
        row.addView(share, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(row, new LinearLayout.LayoutParams(-1, -2));
        loadCompactAlbumCover(showImageUrl);
        albumDiscovery.populate(header, row, (position, anchor) -> {
            albumDiscovery.trace(ZeroChillDiagnostics.Event.ALBUM_MATCH_OPEN, position + 1);
            openBunkrGallery(position, albumDiscovery.matches.get(position), anchor, albumDiscovery.matches);
        });
        albumMediaFilters = new LinearLayout(this);
        albumMediaFilters.setOrientation(LinearLayout.HORIZONTAL);
        albumMediaFilters.setPadding(0, dp(8), 0, 0);
        String[] labels = {"All", "Pictures", "Videos"};
        for (int i = 0; i < labels.length; i++) {
            final int filter = i;
            TextView button = text(labels[i], 12, AppearanceTheme.accent(this));
            button.setGravity(Gravity.CENTER);
            button.setTypeface(null, android.graphics.Typeface.BOLD);
            styleEpisodeControl(button, i == albumMediaFilter);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(44), 1f);
            if (i > 0) params.leftMargin = dp(6);
            albumMediaFilters.addView(button, params);
            albumMediaButtons[i] = button;
            button.setOnClickListener(v -> selectAlbumMediaFilter(filter));
        }
        albumMediaFilters.setVisibility(View.GONE);
        header.addView(albumMediaFilters, new LinearLayout.LayoutParams(-1, -2));
        // Bunkr uses server-side pages. Keep an explicit continuation for short or
        // filtered pages which cannot trigger the grid scroll listener.
        if (isBunkrAlbum()) {
            albumMore = text("Load more", 12, AppearanceTheme.accent(this));
            albumMore.setGravity(Gravity.CENTER);
            styleEpisodeControl(albumMore, false);
            albumMore.setOnClickListener(v -> {
                if (loading) return;
                albumPagesRemaining = albumDiscovery.query().isEmpty() ? 0 : 4;
                load(true);
            });
            albumMore.setVisibility(View.GONE);
            header.addView(albumMore, new LinearLayout.LayoutParams(-1, dp(44)));
        }
        return header;
    }

    private void loadCompactAlbumCover(String url) {
        if (albumCover == null || url == null || url.isEmpty() || url.equals(albumCover.getTag())) return;
        albumCover.setTag(url);
        // Use the same album artwork loading policy as the existing details header.
        com.bumptech.glide.load.model.LazyHeaders headers = new com.bumptech.glide.load.model.LazyHeaders.Builder()
                .addHeader("User-Agent", "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36")
                .addHeader("Referer", baseUrl).build();
        com.bumptech.glide.Glide.with(albumCover)
                .load(new com.bumptech.glide.load.model.GlideUrl(url, headers))
                .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.ALL)
                .fitCenter().dontAnimate().transition(ThumbnailFades.thumbnail()).into(albumCover);
    }

    private void selectAlbumMediaFilter(int filter) {
        if (albumGridAdapter == null || albumMediaFilter == filter) return;
        albumMediaFilter = AlbumMediaPresentation.normalize(filter);
        updateAlbumMediaPresentation();
        applyEpisodeRange(false, -1);
        if (recycler != null) recycler.scrollToPosition(0);
    }

    private void updateAlbumMore() {
        if (albumDiscovery != null) albumDiscovery.updateStatus(albumResultCount, bunkrAlbumItems.size(), endReached);
        if (albumMore == null) return;
        albumMore.setVisibility(!endReached && !bunkrAlbumItems.isEmpty() ? View.VISIBLE : View.GONE);
        albumMore.setEnabled(!loading);
        albumMore.setText(loading ? "Loading more…" : episodePrefetchFailedPage >= 0 ? "Retry loading more"
                : albumDiscovery.query().isEmpty() ? "Load more" : "Search next 5 pages");
    }

    private void updateAlbumMediaPresentation() {
        if (albumGridAdapter == null) return;
        List<NativeContentItem> pictures = AlbumMediaPresentation.pictures(bunkrAlbumItems);
        int videos = showEpisodes.size();
        if (!bunkrAlbumItems.isEmpty()) {
            albumMediaFilter = AlbumMediaPresentation.availableFilter(
                    albumMediaFilter, pictures.size(), videos);
        }
        List<NativeContentItem> visible = AlbumMediaPresentation.matching(
                AlbumMediaPresentation.visible(bunkrAlbumItems, albumMediaFilter), albumDiscovery.query());
        albumResultCount = visible.size();
        updateAlbumMore();
        if (!albumGridAdapter.snapshot().equals(visible)) albumGridAdapter.replace(visible);
        if (albumCounts != null) albumCounts.setText(
                AlbumMediaPresentation.countLabel(pictures.size(), videos));
        if (albumMediaHeading != null) albumMediaHeading.setText(
                pictures.isEmpty() ? "VIDEOS" : videos == 0 ? "PICTURES" : "ALBUM");
        if (albumCover != null && showImageUrl.isEmpty() && !bunkrAlbumItems.isEmpty())
            loadCompactAlbumCover(bunkrAlbumItems.get(0).imageUrl);
        if (albumMediaFilters != null) {
            albumMediaFilters.setVisibility(!pictures.isEmpty() && videos > 0 ? View.VISIBLE : View.GONE);
            String[] labels = {"All " + (pictures.size() + videos),
                    "Pictures " + pictures.size(), "Videos " + videos};
            for (int i = 0; i < albumMediaButtons.length; i++) {
                TextView button = albumMediaButtons[i];
                button.setText(labels[i]);
                button.setSelected(i == albumMediaFilter);
                button.setTextColor(i == albumMediaFilter
                        ? AppearanceTheme.accent(this) : Color.WHITE);
                button.setContentDescription(labels[i] + (i == albumMediaFilter ? ", selected" : ""));
            }
        }
    }

    private void applyEpisodeRange(boolean scrollToSelection, int selectedIndex) {
        if (!showDetailsMode || adapter == null) return;
        if (showEpisodes.isEmpty()) {
            // Keep the Shows selection through refresh and empty retries. The next nonempty
            // result clamps it to the available ranges, including a shorter final range.
            if (isMixedMediaAlbum()) episodeRangeStart = 0;
            adapter.setEpisodeNumberOffset(0);
            adapter.replace(new ArrayList<>());
            updateEpisodeRangeUi();
            return;
        }
        int requested = selectedIndex >= 0 ? selectedIndex : episodeRangeStart;
        episodeRangeStart = ShowsEpisodeRanges.startForIndex(requested, showEpisodes.size());
        adapter.setEpisodeNumberOffset(episodeRangeStart);
        List<NativeContentItem> visible = ShowsEpisodeRanges.slice(showEpisodes, episodeRangeStart);
        // A source prefetch usually extends only the unseen collection, so keep the
        // currently displayed rows and return-transition thumbnail untouched.
        if (!adapter.snapshot().equals(visible)) adapter.replace(visible);
        updateEpisodeRangeUi();
        if (scrollToSelection && recycler != null && adapter.getItemCount() > 0) {
            int local = selectedIndex >= 0 ? selectedIndex - episodeRangeStart : 0;
            int target = 1 + Math.max(0, Math.min(local, adapter.getItemCount() - 1));
            recycler.post(() -> {
                if (isFinishing() || isDestroyed() || recycler == null
                        || recycler.getLayoutManager() == null) return;
                recycler.stopScroll();
                if (!ZeroChillMotion.animationsEnabled(this)) {
                    ((LinearLayoutManager) recycler.getLayoutManager())
                            .scrollToPositionWithOffset(target, 0);
                    return;
                }
                // Keep nested app-bar offset fixed while returning to the chosen row.
                boolean nested = recycler.isNestedScrollingEnabled();
                recycler.setNestedScrollingEnabled(false);
                LinearSmoothScroller scroller = new LinearSmoothScroller(this) {
                    @Override protected int getVerticalSnapPreference() { return SNAP_TO_START; }
                    @Override protected void onStop() {
                        super.onStop();
                        recycler.setNestedScrollingEnabled(nested);
                    }
                };
                scroller.setTargetPosition(target);
                recycler.getLayoutManager().startSmoothScroll(scroller);
            });
        }
        if (scrollToSelection) maybePrefetchShowEpisodes();
    }

    private void updateEpisodeRangeUi() {
        if (episodeRangeAction == null) return;
        int total = showEpisodes.size();
        episodeRangeAction.setVisibility(
                total > ShowsEpisodeRanges.RANGE_SIZE ? View.VISIBLE : View.GONE
        );
        if (total > 0) {
            episodeRangeAction.setText(ShowsEpisodeRanges.label(episodeRangeStart, total));
            episodeRangeAction.setContentDescription(
                    "Choose episode range, current " + ShowsEpisodeRanges.label(episodeRangeStart, total)
            );
        }
        if (episodePageSummary != null) {
            episodePageSummary.setText(total == 0 ? (isMixedMediaAlbum() ? "No videos loaded yet" : "") :
                    ShowsEpisodeRanges.label(episodeRangeStart, total) + " of " + total
                            + (endReached ? "" : " loaded"));
            boolean previous = ShowsEpisodeRanges.hasPrevious(episodeRangeStart, total);
            episodePrevious.setEnabled(previous);
            episodePrevious.setVisibility(previous ? View.VISIBLE : View.INVISIBLE);
            int remaining = total - episodeRangeStart - ShowsEpisodeRanges.RANGE_SIZE;
            episodeNext.setVisibility(remaining > 0 ? View.VISIBLE : View.INVISIBLE);
            if (remaining > 0) episodeNext.setText("Next " + Math.min(remaining, ShowsEpisodeRanges.RANGE_SIZE) + " ›");
            // Avoid an empty row above the end/loader when a collection fits one range.
            episodeControls.setVisibility(previous || remaining > 0 ? View.VISIBLE : View.GONE);
            episodeLoadMore.setVisibility((total > 0 || (isMixedMediaAlbum() && !bunkrAlbumItems.isEmpty())) && !endReached &&
                    !ShowsEpisodeRanges.hasNext(episodeRangeStart, total)
                    ? View.VISIBLE : View.GONE);
            episodeLoadMore.setText(loading ? "Loading more…"
                    : episodePrefetchFailedPage >= 0 ? "Retry loading more" : "Load more videos");
            episodeLoadMore.setEnabled(!loading);
            episodeLoadMore.setAlpha(loading ? 0.55f : 1f);
            if (episodeEnd != null) episodeEnd.setVisibility(total > 0 && endReached
                    && !ShowsEpisodeRanges.hasNext(episodeRangeStart, total) ? View.VISIBLE : View.GONE);
            if (showsEpisodePager != null) showsEpisodePager.setVisibility(
                    total > 0 || (isMixedMediaAlbum() && !bunkrAlbumItems.isEmpty()) ? View.VISIBLE : View.GONE);
        }

    }

    private void showEpisodeRangePicker() {
        if (showEpisodes.size() <= ShowsEpisodeRanges.RANGE_SIZE) return;
        ShowsEpisodeRangeSheet.show(
                this,
                new ArrayList<>(showEpisodes),
                episodeRangeStart,
                selectedIndex -> {
                    episodeRangeStart = ShowsEpisodeRanges.startForIndex(
                            selectedIndex,
                            showEpisodes.size()
                    );
                    applyEpisodeRange(true, selectedIndex);
                }
        );
    }

    private List<NativeContentItem> showEpisodeSnapshot() {
        return showDetailsMode ? new ArrayList<>(showEpisodes) : adapter.snapshot();
    }

    private void updateShowDetailsHeader() {
        if (showDetailsHeader == null || adapter == null) return;
        List<NativeContentItem> items = showEpisodes;
        if (SeriesArtwork.applies(baseUrl)) showDetailsHeader.setSeriesMetadata(SeriesArtwork.details(baseUrl));
        showDetailsHeader.setItemCount((int) items.stream().filter(ShowsEpisodePlayback::playable).count(),
                endReached, loading || restoringBrowser);
        if (isMixedMediaAlbum()) {
            int images = (int) bunkrAlbumItems.stream().filter(NativeContentItem::isImage).count();
            showDetailsHeader.setAlbumItemCount(bunkrAlbumItems.size(), items.size(), images);
            if (albumImagesAction != null) {
                albumImagesAction.setText("Pictures · " + images);
                albumImagesAction.setVisibility(images > 0 ? View.VISIBLE : View.GONE);
            }
            if (showImageUrl.isEmpty() && !bunkrAlbumItems.isEmpty()) {
                showDetailsHeader.setAlbumArtwork(bunkrAlbumItems.get(0).imageUrl);
            }
        }
        showDetailsHeader.setCategoryItems(items);
        updateShowPlaybackAction();
    }

    private void updateShowPlaybackAction() {
        if (showDetailsHeader == null) return;
        ShowsEpisodePlayback.Selection selection = ShowsEpisodePlayback.select(
                showEpisodes, PlaybackHistoryStore.load(this));
        showDetailsHeader.setPlaybackAction(selection.positionMs > 0L, selection.item != null);
    }

    private void playSeries() {
        if (adapter == null) return;
        ShowsEpisodePlayback.Selection selection = ShowsEpisodePlayback.select(
                showEpisodes, PlaybackHistoryStore.load(this)
        );
        if (selection.item != null) openVideo(selection.item, selection.positionMs);
    }

    private int itemCount() {
        if (isMixedMediaAlbum()) return bunkrAlbumItems.size();
        if (showDetailsMode) return showEpisodes.size();
        return isBunkr()
                ? (bunkrGalleryAdapter == null ? 0 : bunkrGalleryAdapter.fullSize())
                : (adapter == null ? 0 : adapter.getItemCount());
    }

    private void persistBrowser() {
        if (restoringBrowser) return;
        if (usesAlbumSession()) { BunkrGallerySessionStore.persist(this, bunkrGallerySessionId); return; }
        try {
            List<NativeContentItem> persistedItems = showDetailsMode
                    ? new ArrayList<>(showEpisodes)
                    : adapter.snapshot();
            org.json.JSONObject value = new org.json.JSONObject().put("page", currentPage).put("end", endReached)
                    .put("items", ContentItemCodec.encodeList(persistedItems, 2000));
            ScreenSnapshotStore.save(this, browserSnapshot, value);
        } catch (Exception ignored) { }
    }

    private void restoreBrowser() {
        restoringBrowser = true;
        io.execute(() -> {
            BunkrGallerySessionStore.Snapshot gallery = usesAlbumSession()
                    ? BunkrGallerySessionStore.restore(this, bunkrGallerySessionId) : null;
            org.json.JSONObject feed = usesAlbumSession() ? null : ScreenSnapshotStore.read(this, browserSnapshot);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                restoringBrowser = false;
                if (creatorTabsPager != null) creatorTabsPager.setCurrentItem(restoredBrowserState.getInt("tab", 0), false);
                if (isCreatorGallery() && !isMatchingCreatorSession(gallery)) {
                    reload();
                    return;
                }
                if (gallery != null) {
                    int restoredRange = episodeRangeStart;
                    replaceBunkrItems(gallery.items);
                    if (isMixedMediaAlbum()) {
                        episodeRangeStart = restoredRange;
                        applyEpisodeRange(false, -1);
                    }
                    currentPage = gallery.currentPage; endReached = gallery.endReached;
                    updateAlbumMore();
                    updateEpisodeRangeUi();
                    updateShowDetailsHeader();
                    if (isEromeAlbum() && EromeRepository.missingPoster(bunkrAlbumItems)) {
                        // Older snapshots stored lazy videos with no poster. Re-read the album.
                        endReached = false;
                        load(false);
                        return;
                    }
                    if (gallery.items.isEmpty() && !endReached) { load(false); return; }
                } else if (feed != null) {
                    List<NativeContentItem> restoredItems =
                            ContentItemCodec.decodeList(feed.optJSONArray("items"), 2000);
                    if (showDetailsMode) {
                        replaceShowEpisodes(restoredItems);
                        // A pause during initial loading or an error can save an empty feed.
                        // Never restore that as a completed screen without a retry path.
                        if (showEpisodes.isEmpty()) {
                            reload();
                            return;
                        }
                        applyEpisodeRange(false, -1);
                    } else {
                        adapter.replace(restoredItems);
                    }
                    currentPage = feed.optInt("page"); endReached = feed.optBoolean("end");
                    updateEpisodeRangeUi();
                    updateShowDetailsHeader();
                } else {
                    if (usesAlbumSession()) {
                        if (isCreatorGallery()) BunkrGallerySessionStore.unpin(bunkrGallerySessionId);
                        bunkrGallerySessionId = isCreatorGallery()
                                ? BunkrGallerySessionStore.createCreator(
                                        title,
                                        baseUrl,
                                        creatorGallerySessionKey
                                )
                                : BunkrGallerySessionStore.create(title, baseUrl);
                        if (isCreatorGallery()) {
                            BunkrGallerySessionStore.pin(bunkrGallerySessionId);
                            creatorGalleryRepository.reset(
                                    bunkrGallerySessionId, creatorQuery, fapelloProfileUrl, title,
                                    creatorSeedNames, creatorSeedUrls, creatorSeedImages, creatorAliases);
                        }
                    }
                    load(false); return;
                }
                progress.setVisibility(View.GONE);
                if (creatorTabsPager != null) creatorTabsPager.setCurrentItem(restoredBrowserState.getInt("tab", 0), false);
                restoreScrollPositions();
                updateCreatorEmptyState();
                maybePrefetchShowEpisodes();
            });
        });
    }

    private void restoreScrollPositions() {
        if (restoredBrowserState == null) return;
        if (isCreatorGallery()) {
            for (int i = 0; i < CREATOR_TAB_COUNT; i++) restoreScroll(creatorTabRecyclers[i], "scroll_" + i);
        } else restoreScroll(recycler, "scroll");
    }

    private void restoreScroll(RecyclerView view, String key) {
        if (view == null || view.getLayoutManager() == null || restoredBrowserState == null) return;
        android.os.Parcelable scroll = restoredBrowserState.getParcelable(key);
        if (scroll != null) {
            view.getLayoutManager().onRestoreInstanceState(scroll);
            restoredBrowserState.remove(key);
            if (isCreatorGallery() && creatorAppBar != null) {
                view.post(() -> {
                    if (!isFinishing() && !isDestroyed() && view == activeCreatorRecycler()) {
                        creatorAppBar.setExpanded(!view.canScrollVertically(-1), false);
                    }
                });
            }
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("browser_snapshot", browserSnapshot);
        state.putString("gallery_session", bunkrGallerySessionId);
        state.putInt("episode_range_start", episodeRangeStart);
        if (isMixedMediaAlbum()) {
            albumDiscovery.saveState(state);
            state.putParcelable("album_before_search", beforeAlbumSearch);
            state.putInt("album_media_filter", albumMediaFilter);
            state.putInt("album_columns", creatorGalleryColumnCount());
        }
        if (showDetailsAppBar != null) {
            AppBarLayout.Behavior behavior = (AppBarLayout.Behavior)
                    ((CoordinatorLayout.LayoutParams) showDetailsAppBar.getLayoutParams()).getBehavior();
            if (behavior != null) state.putInt("show_app_bar_offset", behavior.getTopAndBottomOffset());
        }
        state.putBoolean("notification_fresh_pending_focus", notificationFreshPendingFocus);
        state.putInt("tab", activeCreatorTab());
        if (isCreatorGallery()) {
            state.putString("creator_post_filter", creatorFilter.query);
            state.putInt("creator_post_order", creatorFilter.order);
            for (int i = 0; i < CREATOR_TAB_COUNT; i++) {
                RecyclerView view = creatorTabRecyclers[i];
                if (view != null && view.getLayoutManager() != null)
                    state.putParcelable("scroll_" + i, view.getLayoutManager().onSaveInstanceState());
            }
        } else if (recycler != null && recycler.getLayoutManager() != null)
            state.putParcelable("scroll", recycler.getLayoutManager().onSaveInstanceState());
        persistBrowser();
        super.onSaveInstanceState(state);
    }

    @Override protected void onPause() {
        albumPagesRemaining = 0;
        dismissCacheTip();
        galleryThumbnailUi.removeCallbacks(indexTick);
        if (creatorProfile != null) creatorProfile.setActive(false);
        if (creatorGalleryReveal != null) creatorGalleryReveal.cancelAndShow();
        favoriteReadGeneration++;
        if (galleryContextMenu != null) galleryContextMenu.dismissFromHost();
        setGalleryPreviewsActive(false);
        showsBrowserResumed = false;
        if (showDetailsMode && adapter != null) adapter.setEpisodeActive(false);
        if (showDetailsHeader != null) showDetailsHeader.setActive(false);
        persistBrowser();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isCreatorGallery() && !creatorAvatarPickerMode) SmartCacheAutomation.visit(this,creatorGallerySessionKey,title,creatorQuery,
                fapelloProfileUrl,creatorGalleryCacheKey,creatorSeedNames,creatorSeedUrls,creatorSeedImages,creatorAliases);
        if (galleryIndexAction != null) {
            galleryThumbnailUi.removeCallbacks(indexTick);
            galleryThumbnailUi.post(indexTick);
        }
        setGalleryPreviewsActive(true);
        refreshMediaFavorites();
        showsBrowserResumed = true;
        if (showDetailsMode && adapter != null) adapter.setEpisodeActive(true);
        if (showDetailsHeader != null) showDetailsHeader.setActive(true);
        if (creatorProfile != null) { creatorProfile.refresh(); creatorProfile.setActive(true); }
        if (isMixedMediaAlbum()) {
            refreshAlbumBookmark();
            BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(bunkrGallerySessionId);
            if (snapshot != null) {
                appendBunkrItems(snapshot.items);
                currentPage = snapshot.currentPage;
                endReached = snapshot.endReached;
            }
            updateAlbumMore();
            if (adapter != null) adapter.refreshPlaybackState();
            updateEpisodeRangeUi();
            updateShowDetailsHeader();
        } else if (isBunkr() && bunkrGalleryAdapter != null) {
            BunkrGallerySessionStore.Snapshot snapshot =
                    BunkrGallerySessionStore.snapshot(bunkrGallerySessionId);
            if (snapshot != null) {
                if (snapshot.items.size() > bunkrGalleryAdapter.fullSize()) {
                    // The viewer only appends to this session. Merge without replacing
                    // existing media or rebinding the shared return thumbnail.
                    if (isCreatorGallery()) {
                        int activeTab = activeCreatorTab();
                        for (int tab = 0; tab < CREATOR_TAB_COUNT; tab++) {
                            if (creatorTabAdapters[tab] != null) creatorTabAdapters[tab].append(
                                    filterCreatorItems(snapshot.items, tab), tab == activeTab);
                        }
                        updateCreatorTabLabels();
                        if (creatorProfile != null) creatorProfile.setGalleryItems(snapshot.items, true);
                    } else bunkrGalleryAdapter.append(snapshot.items);
                }
                currentPage = snapshot.currentPage;
                endReached = snapshot.endReached;
            }
            updateCreatorEmptyState();
        } else if (adapter != null) {
            adapter.refreshPlaybackState();
            // Resume updates history only. The item list and hero candidates haven't changed.
            updateShowPlaybackAction();
        }
        applyLayout();
        maybePrefetchShowEpisodes();
    }

    @Override
    protected void onStop() {
        if (creatorProfile != null) creatorProfile.setActive(false);
        if (creatorGalleryReveal != null) creatorGalleryReveal.cancelAndShow();
        super.onStop();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && isCreatorGallery() && !creatorAvatarPickerMode) {
            PawchivePreviewNotice.maybeShow(this, fapelloProfileUrl);
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) return;
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
                || level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
                || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            for (BunkrGalleryAdapter gallery : creatorTabAdapters)
                if (gallery != null) gallery.onGalleryMemoryPressure();
        }
    }

    @Override
    protected void onDestroy() {
        recycleShitTokReturnVelocity();
        galleryThumbnailUi.removeCallbacks(indexTick);
        galleryThumbnailUi.removeCallbacks(flushImageOmissions);
        pendingImageOmissions.clear();
        if (galleryThumbnailPipeline != null) galleryThumbnailPipeline.close();
        if (creatorGalleryReveal != null) creatorGalleryReveal.cancelAndShow();
        setGalleryPreviewsActive(false);
        generation++;
        if (isFinishing() && !shitTokReturnTransition.isEmpty()) {
            ShitTokTransitionSnapshotStore.remove(shitTokReturnTransition);
        }
        if (adapter != null) adapter.close();
        if (albumDiscovery != null) albumDiscovery.dispose();
        if (albumCover != null) com.bumptech.glide.Glide.with(albumCover).clear(albumCover);
        if (creatorTabsMediator != null) creatorTabsMediator.detach();
        io.shutdownNow();
        if (isCreatorGallery()) BunkrGallerySessionStore.unpin(bunkrGallerySessionId);
        super.onDestroy();
    }

    private void setGalleryPreviewsActive(boolean active) {
        galleryPreviewsResumed = active;
        if (galleryThumbnailPipeline != null) galleryThumbnailPipeline.setPaused(!active);
        if (bunkrGalleryAdapter != null) bunkrGalleryAdapter.setPreviewsActive(active);
        if (albumGridAdapter != null) albumGridAdapter.setPreviewsActive(active);
        for (BunkrGalleryAdapter gallery : creatorTabAdapters) {
            if (gallery != null && gallery != bunkrGalleryAdapter) gallery.setPreviewsActive(active);
        }
    }

    private final class CreatorTabsPagerAdapter
            extends RecyclerView.Adapter<CreatorTabHolder> {
        CreatorTabsPagerAdapter() {
            setHasStableIds(true);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public int getItemViewType(int position) {
            return position;
        }

        @NonNull
        @Override
        public CreatorTabHolder onCreateViewHolder(
                @NonNull ViewGroup parent,
                int viewType
        ) {
            RecyclerView page = createRecycler();
            // Creator media already has a 1dp gutter. Keep it flush with the tab indicator.
            page.setPadding(0, 0, 0, page.getPaddingBottom());
            page.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
            page.setAdapter(creatorTabAdapters[viewType]);
            creatorTabRecyclers[viewType] = page;
            applyCreatorGalleryLayout(page);
            attachCreatorGalleryPinch(page);
            attachGalleryScrollListener(page, creatorTabAdapters[viewType]);
            if (viewType == activeCreatorTab()) recycler = page;
            return new CreatorTabHolder(page, viewType);
        }

        @Override
        public void onBindViewHolder(@NonNull CreatorTabHolder holder, int position) {
            creatorTabRecyclers[position] = holder.recycler;
            if (!restoringBrowser) restoreScroll(holder.recycler, "scroll_" + position);
            if (position == activeCreatorTab()) recycler = holder.recycler;
        }

        @Override
        public void onViewRecycled(@NonNull CreatorTabHolder holder) {
            if (creatorTabRecyclers[holder.tab] == holder.recycler) {
                creatorTabRecyclers[holder.tab] = null;
            }
            holder.recycler.clearOnScrollListeners();
            super.onViewRecycled(holder);
        }

        @Override
        public int getItemCount() {
            return CREATOR_TAB_COUNT;
        }
    }

    private static final class CreatorTabHolder extends RecyclerView.ViewHolder {
        final RecyclerView recycler;
        final int tab;

        CreatorTabHolder(RecyclerView recycler, int tab) {
            super(recycler);
            this.recycler = recycler;
            this.tab = tab;
        }
    }

    private TextView text(String value, float size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private String value(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
