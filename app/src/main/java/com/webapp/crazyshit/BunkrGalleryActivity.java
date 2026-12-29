package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.CookieManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.OptIn;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.viewpager2.widget.ViewPager2;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Google Photos-style full-screen viewer for a mixed Bunkr album. */
@OptIn(markerClass = UnstableApi.class)
public final class BunkrGalleryActivity extends Activity {
    public static final String EXTRA_SESSION_ID = "bunkr_gallery_session";
    public static final String EXTRA_TITLE = "bunkr_gallery_title";
    public static final String EXTRA_ALBUM_URL = "bunkr_gallery_album_url";
    public static final String EXTRA_CREATOR_QUERY = "bunkr_gallery_creator_query";
    public static final String EXTRA_FAPELLO_PROFILE_URL = "bunkr_gallery_fapello_profile_url";
    public static final String EXTRA_MEDIA_FILTER = "bunkr_gallery_media_filter";
    static final String EXTRA_OMITTED_BLACK_IMAGES = "gallery_omitted_black_images";
    private final java.util.Set<String> omittedBlackImages = new java.util.HashSet<>();
    static final String EXTRA_NOTIFICATION_GALLERY_FALLBACK = "notification_gallery_fallback";
    public static final String EXTRA_INITIAL_URL = "bunkr_gallery_initial_url";
    public static final String EXTRA_INITIAL_POSITION = "bunkr_gallery_initial_position";
    public static final String EXTRA_SHARED_ELEMENT_NAME = "bunkr_gallery_shared_element_name";
    static final String EXTRA_SHARED_MESSAGE_VIDEO = "shared_message_video";
    public static final String FILTER_ALL = "all";
    public static final String FILTER_PICTURES = "pictures";
    public static final String FILTER_VIDEOS = "videos";

    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";
    private static final int PRELOAD_AHEAD = 5;
    private static final int PRELOAD_BEHIND = 1;

    private final ExecutorService pageIo = Executors.newSingleThreadExecutor();
    private final ExecutorService mediaIo = new GalleryMediaQueue();
    private final ExecutorService warmIo = Executors.newSingleThreadExecutor();
    private final BunkrRepository repository = new BunkrRepository();
    private final BunkrCreatorGalleryRepository creatorGalleryRepository =
            new BunkrCreatorGalleryRepository();

    private String sessionId;
    private String profileViewerAccount = "";
    private final Map<String, Long> playbackPositions = new HashMap<>();
    private boolean resumeSavedPlayback;
    private ShitTokShareSheet mediaContextMenu;
    private String albumTitle;
    private String albumUrl;
    private ArrayList<String> creatorSeedNames;
    private ArrayList<String> creatorSeedUrls;
    private ArrayList<String> creatorSeedImages;
    private ArrayList<String> creatorAliases;
    private String creatorSessionKey;
    private String creatorQuery;
    private String fapelloProfileUrl;
    private String mediaFilter;
    private String initialUrl;
    private int initialPosition;
    private int currentPage;
    private boolean endReached;
    private boolean loadingMore;
    private final Runnable retryFilteredPage = this::loadMore;
    private boolean fapelloFailureShown;
    private int generation;

    private ViewPager2 pager;
    private BunkrGalleryPagerAdapter adapter;
    private OnlyFapViewerChrome viewerChrome;
    private TextView creatorTitleView;
    private TextView itemTitleView;
    private final ForegroundVideoViews communityViews = new ForegroundVideoViews(this);
    private final Object favoriteWriteLock = new Object();
    private int favoriteReadGeneration;
    private ZeroChillLoadingView initialLoading;
    private ProgressBar loadMoreLoading;
    private boolean chromeVisible = true;
    private boolean restoreChromeAfterLandscape;
    private boolean landscapeFullscreen;
    private boolean manualVideoFullscreen;
    private boolean sensorVideoFullscreen;
    private boolean videoSizeKnown;
    private boolean portraitVideo;
    private SensorMediaOrientationListener videoOrientationListener;
    private View viewerBackdrop;
    private boolean returningToGallery;
    private boolean sharedMessageReturnInProgress;
    private ExoPlayer player;
    private final PlaybackScreen playbackScreen = new PlaybackScreen();
    private ExoPlayer idlePlayer;
    private Player.Listener videoListener;
    private long videoSelectedAt;
    private final Set<String> pausedVideos = new HashSet<>();
    private final PlaybackRecovery playbackRecovery = new PlaybackRecovery();
    private boolean recoveryResumed;
    private int activeVideoPosition = -1;
    private long openingAccount;
    private String activePageUrl = "", activeMediaUrl = "", activeReferer = "";
    private volatile int requestedPhotoPosition = -1;
    private String retriedBunkrPhoto = "";
    private final Set<String> resolvingMedia = new HashSet<>();
    private final Set<String> warmedVideos = new HashSet<>();
    private final Map<String, String> videoReferers = new HashMap<>();
    private int pendingVideoPosition = -1;
    private boolean autoplayInitialSelection;
    private PlaybackStart requestedStart;
    private PlaybackStart interruptedPlayback;
    private boolean enrichEromeAlbum;
    private boolean contextNavigationOpen;
    private int creatorMediaCount = -2;
    private boolean preservingPlayback;
    private String preservedUrl = "";
    private String sharedElementName = "";
    private boolean sharedElementPending;
    private boolean sharedElementStarted;
    private boolean sharedElementCompleted;
    private View sharedElementTarget;
    private int pendingTransitionAutoplayPosition = -1;

    private static final class PlaybackStart {
        final String url;
        final long positionMs;
        final boolean play;

        PlaybackStart(String url, long positionMs, boolean play) {
            this.url = url;
            this.positionMs = positionMs;
            this.play = play;
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        openingAccount = ZeroChillSessionStore.accountEpoch();
        PhoneOrientationPolicy.applyBrowsingOrientation(this);
        videoOrientationListener = new SensorMediaOrientationListener(this, this::onVideoOrientation);
        GalleryMediaTransition.requestWindowFeature(this);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);

        profileViewerAccount = value(getIntent().getStringExtra(ProfileMediaViewer.ACCOUNT));
        if (isProfileViewer() && !profileViewerAccount.equals(ZeroChillSessionStore.currentUserId(this))) { finish(); return; }
        resumeSavedPlayback = isProfileViewer() || getIntent().getBooleanExtra(
                SavedGalleryMedia.EXTRA_RESUME_PLAYBACK, false);
        sessionId = value(getIntent().getStringExtra(EXTRA_SESSION_ID));
        albumTitle = value(getIntent().getStringExtra(EXTRA_TITLE));
        albumUrl = value(getIntent().getStringExtra(EXTRA_ALBUM_URL));
        creatorQuery = value(getIntent().getStringExtra(EXTRA_CREATOR_QUERY));
        fapelloProfileUrl = value(getIntent().getStringExtra(EXTRA_FAPELLO_PROFILE_URL));
        creatorSeedNames = getIntent().getStringArrayListExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_SEED_NAMES);
        creatorSeedUrls = getIntent().getStringArrayListExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_SEED_URLS);
        creatorSeedImages = getIntent().getStringArrayListExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_SEED_IMAGES);
        creatorAliases = getIntent().getStringArrayListExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_ALIASES);
        String favoriteKey = value(getIntent().getStringExtra(
                NativeFeedBrowserActivity.EXTRA_CREATOR_GALLERY_CACHE_KEY));
        String galleryCacheKey = favoriteKey.isEmpty() ? creatorQuery : favoriteKey;
        creatorSessionKey = CreatorGallerySpec.sessionKey(creatorQuery, fapelloProfileUrl,
                galleryCacheKey, creatorSeedNames, creatorSeedUrls, creatorAliases);
        // The grid opens the conservatively resolved Smart Cache session, which can
        // retain an older key when the same creator's display metadata has changed.
        if (isCreatorGallery()) creatorSessionKey = GalleryIndexWorker.resolvedKey(this,
                creatorSessionKey, fapelloProfileUrl, galleryCacheKey, creatorSeedUrls);
        ArrayList<String> omitted = getIntent().getStringArrayListExtra(EXTRA_OMITTED_BLACK_IMAGES);
        if (omitted != null) omittedBlackImages.addAll(omitted);
        mediaFilter = value(getIntent().getStringExtra(EXTRA_MEDIA_FILTER));
        if (!FILTER_PICTURES.equals(mediaFilter) && !FILTER_VIDEOS.equals(mediaFilter)) {
            mediaFilter = FILTER_ALL;
        }
        initialUrl = value(getIntent().getStringExtra(EXTRA_INITIAL_URL));
        initialPosition = Math.max(0, getIntent().getIntExtra(EXTRA_INITIAL_POSITION, 0));
        sharedElementName = state == null
                ? value(getIntent().getStringExtra(EXTRA_SHARED_ELEMENT_NAME))
                : "";
        sharedElementPending = !sharedElementName.isEmpty()
                && ZeroChillMotion.animationsEnabled(this);
        if (sharedElementPending) {
            GalleryMediaTransition.configureViewer(
                    this,
                    this::onSharedElementEnterFinished
            );
            postponeEnterTransition();
        }
        autoplayInitialSelection = state == null && !initialUrl.isEmpty();
        long start = getIntent().getLongExtra(PlayerActivity.EXTRA_START_POSITION, -1L);
        if (start >= 0L && !initialUrl.isEmpty()) requestedStart = new PlaybackStart(initialUrl, start,
                getIntent().getBooleanExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, true));
        enrichEromeAlbum = state == null && getIntent().getBooleanExtra(LibraryPlayback.EXTRA_ENRICH_ALBUM, false);
        if (albumTitle.isEmpty()) albumTitle = "OnlyFap gallery";

        if (state != null) {
            sessionId = state.getString("session", sessionId);
            initialUrl = state.getString("current_url", initialUrl);
            initialPosition = state.getInt("current_position", initialPosition);
            if (restorePlaybackOnResume() && !initialUrl.isEmpty() && state.containsKey("playback_start_ms")) {
                requestedStart = new PlaybackStart(initialUrl, state.getLong("playback_start_ms"),
                        state.getBoolean("playback_start_playing"));
            }
        }
        if (isCreatorGallery()) BunkrGallerySessionStore.pin(sessionId);
        BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(sessionId);
        if (isProfileViewer()) {
            // Disclosed profile queues are never restored from disk.
            if (snapshot == null || snapshot.items.isEmpty()) { finish(); return; }
            long[] positions = state == null ? null : state.getLongArray(ProfileMediaViewer.POSITIONS);
            if (positions != null) {
                for (int i = 0; i < Math.min(positions.length, snapshot.items.size()); i++)
                    playbackPositions.put(snapshot.items.get(i).url, Math.max(0L, positions[i]));
                initializeGallery(snapshot);
            } else {
                pageIo.execute(() -> {
                    Map<String, Long> history = new HashMap<>();
                    for (PlaybackHistoryStore.Item item : PlaybackHistoryStore.load(getApplicationContext()))
                        history.put(item.pageUrl, item.complete ? 0L : Math.max(0L, item.positionMs));
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        if (!profileViewerAccount.equals(ZeroChillSessionStore.currentUserId(this))) { finish(); return; }
                        playbackPositions.putAll(history);
                        initializeGallery(snapshot);
                    });
                });
            }
            return;
        }
        if (snapshot == null && !sessionId.isEmpty()) {
            pageIo.execute(() -> {
                BunkrGallerySessionStore.Snapshot restored = BunkrGallerySessionStore.restore(this, sessionId);
                runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) initializeGallery(restored); });
            });
        } else initializeGallery(snapshot);
    }

    private void initializeGallery(BunkrGallerySessionStore.Snapshot snapshot) {
        PlaybackFailureHistory.record(isCreatorGallery() ? PlaybackFailureHistory.Event.CREATOR_VIEWER_OPEN
                : PlaybackFailureHistory.Event.ALBUM_VIEWER_OPEN, initialUrl, null, null, null);
        if (isCreatorGallery() && snapshot != null && !creatorSessionKey.equals(snapshot.creatorQuery)) {
            PlaybackFailureHistory.record(PlaybackFailureHistory.Event.GALLERY_SESSION_MISMATCH, initialUrl, null, null, null);
            snapshot = null;
        }
        if ((snapshot == null || snapshot.items.isEmpty()) && isCreatorGallery() && !initialUrl.isEmpty()) {
            unavailableCreatorSelection();
            return;
        }
        if (snapshot == null) {
            if (isCreatorGallery()) BunkrGallerySessionStore.unpin(sessionId);
            sessionId = isCreatorGallery()
                    ? BunkrGallerySessionStore.createCreator(albumTitle, albumUrl, creatorSessionKey)
                    : BunkrGallerySessionStore.create(albumTitle, albumUrl);
            if (isCreatorGallery()) {
                BunkrGallerySessionStore.pin(sessionId);
                creatorGalleryRepository.reset(
                        sessionId, creatorQuery, fapelloProfileUrl, albumTitle,
                        creatorSeedNames, creatorSeedUrls, creatorSeedImages, creatorAliases);
            }
        } else {
            albumTitle = snapshot.title;
            albumUrl = snapshot.albumUrl;
            currentPage = snapshot.currentPage;
            endReached = snapshot.endReached;
        }

        buildUi();
        applyViewerOrientation(getResources().getConfiguration().orientation);
        if (snapshot == null || snapshot.items.isEmpty()) {
            initialLoading.setVisibility(View.VISIBLE);
            loadInitialPage();
        } else {
            showSnapshot(snapshot);
        }
    }

    private void buildUi() {
        GalleryDismissLayout root = new GalleryDismissLayout(this);
        viewerBackdrop = new View(this);
        viewerBackdrop.setBackgroundColor(Color.BLACK);
        root.addView(viewerBackdrop, new FrameLayout.LayoutParams(-1, -1));

        pager = new ViewPager2(this);
        pager.setOrientation(ViewPager2.ORIENTATION_HORIZONTAL);
        pager.setOffscreenPageLimit(1);
        adapter = new BunkrGalleryPagerAdapter(
                this,
                new BunkrGalleryPagerAdapter.Listener() {
                    @Override
                    public void onMediaTap(int position, NativeContentItem item) {
                        BunkrGalleryActivity.this.onMediaTap(position, item);
                    }

                    @Override
                    public void onMediaLongPress(int position, NativeContentItem item) {
                        showMediaContextMenu(position, item);
                    }

                    @Override
                    public void onDownloadTap(int position, NativeContentItem item) {
                        downloadGalleryItem(position, item);
                    }

                    @Override
                    public void onResolvedImageFailed(int position, NativeContentItem item) {
                        BunkrGallerySessionStore.clearResolvedUrl(sessionId, item.url);
                        if (position == pager.getCurrentItem() && EromeRepository.isAlbumUrl(item.url)
                                && !item.url.equals(retriedBunkrPhoto)) {
                            retriedBunkrPhoto = item.url;
                            String thumb = EromeRepository.thumbnailFor(
                                    !item.sourceMediaUrl.isEmpty() ? item.sourceMediaUrl : item.imageUrl);
                            if (!thumb.isEmpty()) {
                                adapter.setResolvedUrl(position, thumb);
                                return;
                            }
                        }
                        if (position == pager.getCurrentItem() && BunkrRepository.isBunkrUrl(item.url)
                                && !item.url.equals(retriedBunkrPhoto)) {
                            retriedBunkrPhoto = item.url;
                            resolvePhoto(position);
                        }
                    }

                    @Override public void onVideoBack() { onBackPressed(); }
                    @Override public void onVideoMenu(View anchor) { showMenu(anchor); }
                    @Override public void onVideoFullscreen() { toggleVideoFullscreen(); }
                    @Override public boolean canMinimize() { return canMinimizeVideo(); }
                    @Override public void minimize() { minimizeVideo(); }
                    @Override public void onVideoSurfaceTap() {
                        if (adapter.hideVideoControls(pager.getCurrentItem())) setChromeVisible(true);
                        else toggleChrome();
                    }
                    @Override public void onArtworkReady(int position) {
                        if (viewerChrome != null && pager.getCurrentItem() == position) viewerChrome.artworkReady();
                    }

                    @Override
                    public void onSharedElementReady(View target) {
                        BunkrGalleryActivity.this.onSharedElementReady(target);
                    }
                }
        );
        adapter.setSharedMessagePlayback(getIntent().getBooleanExtra(EXTRA_SHARED_MESSAGE_VIDEO, false));
        adapter.setInitialSharedElement(initialUrl, sharedElementName);
        pager.setAdapter(adapter);
        root.addView(pager, new FrameLayout.LayoutParams(-1, -1));

        viewerChrome = new OnlyFapViewerChrome(this, new OnlyFapViewerChrome.Actions() {
            @Override public void close() { finishViewer(); }
            @Override public void favorite() { toggleCurrentFavorite(); }
            @Override public void collections() {
                NativeContentItem current = adapter.itemAt(pager.getCurrentItem());
                BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(sessionId);
                MediaCollectionPicker.show(BunkrGalleryActivity.this, collectionMedia(current),
                        snapshot == null ? value(creatorQuery) : snapshot.creatorQuery,
                        BunkrGalleryActivity.this::refreshCurrentFavorite);
            }
            @Override public void playback() { toggleCurrentPlayback(); }
            @Override public boolean canMinimize() { return canMinimizeVideo(); }
            @Override public void minimize() { minimizeVideo(); }
            @Override public void fullscreen() { toggleVideoFullscreen(); }
            @Override public void more(View anchor) { showMenu(anchor); }
            @Override public void hide() { setChromeVisible(false); }
        });
        viewerChrome.setFilmstrip(adapter::itemAt, index -> {
            if (index >= 0 && index < adapter.getItemCount() && pager.isUserInputEnabled()
                    && !returningToGallery && !isFinishing()) pager.setCurrentItem(index, false);
        }, mediaIo); // File lookups must not wait behind network video warm-ups.
        if (enrichEromeAlbum || savedCreatorGallery() != null) viewerChrome.reserveContextLine();
        root.addView(viewerChrome, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        creatorTitleView = itemTitleView = viewerChrome.creatorLabel();
        adapter.setUnifiedVideoChrome(true);
        if (isCreatorGallery()) root.enable(pager, viewerChrome,
                () -> !returningToGallery && !sharedElementPending && mediaContextMenu == null
                        && !viewerChrome.isScrubbing() && pager.isUserInputEnabled()
                        && pager.getScrollState() == ViewPager2.SCROLL_STATE_IDLE
                        && adapter.canDismiss(pager.getCurrentItem()), this::onBackPressed);

        initialLoading = new ZeroChillLoadingView(this, "Loading gallery...", true);
        FrameLayout.LayoutParams loadingParams =
                new FrameLayout.LayoutParams(dp(160), dp(132));
        loadingParams.gravity = Gravity.CENTER;
        root.addView(initialLoading, loadingParams);
        initialLoading.setVisibility(View.GONE);

        loadMoreLoading = new ZeroChillProgressBar(this);
        loadMoreLoading.setVisibility(View.GONE);
        FrameLayout.LayoutParams loadMoreParams =
                new FrameLayout.LayoutParams(dp(40), dp(40));
        loadMoreParams.gravity = Gravity.CENTER;
        root.addView(loadMoreLoading, loadMoreParams);

        if (sharedElementPending) {
            viewerChrome.setVisible(false);
        }

        setContentView(root);
        // Even a transparent ColorDrawable makes a ViewGroup an implicit
        // transition group. Keep ancestors background-free so only siblings leave.
        findViewById(android.R.id.content).setBackground(null);
        if (sharedElementPending) {
            root.postDelayed(this::startSharedElementFallback, 900L);
        }

        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageScrollStateChanged(int state) {
                adapter.setPagerMoving(state != ViewPager2.SCROLL_STATE_IDLE);
                if (state == ViewPager2.SCROLL_STATE_IDLE && !returningToGallery && !isFinishing()) {
                    NativeContentItem current = adapter.itemAt(pager.getCurrentItem());
                    if (current == null || !current.isVideo()) releaseIdlePlayer();
                    preloadNeighbors(pager.getCurrentItem());
                }
            }

            @Override
            public void onPageSelected(int position) {
                if (position != requestedPhotoPosition) retriedBunkrPhoto = "";
                requestedPhotoPosition = position;
                NativeContentItem selected = adapter == null ? null : adapter.itemAt(position);
                if (preservingPlayback) {
                    if (selected != null && preservedUrl.equals(selected.url)) {
                        if (activeVideoPosition != position) adapter.noteActiveVideo(position);
                        activeVideoPosition = position;
                        updateChrome(position);
                    }
                    return;
                }
                NativeContentItem playing = adapter == null ? null : adapter.itemAt(activeVideoPosition);
                boolean keepPlaying = player != null && selected != null && playing != null
                        && selected.url != null && selected.url.equals(playing.url);
                if (keepPlaying) {
                    if (activeVideoPosition != position) adapter.noteActiveVideo(position);
                    activeVideoPosition = position;
                    updateChrome(position);
                    preloadNeighbors(position);
                    return;
                }
                if (pendingVideoPosition >= 0 && pendingVideoPosition != position) {
                    adapter.setLoading(pendingVideoPosition, false);
                    pendingVideoPosition = -1;
                }
                videoSelectedAt = selected != null && selected.isVideo()
                        ? android.os.SystemClock.elapsedRealtime() : 0L;
                boolean keepEngine = isCreatorGallery() && selected != null
                        && (selected.isVideo() || pager.getScrollState() != ViewPager2.SCROLL_STATE_IDLE);
                detachPlayer(keepEngine);
                updateChrome(position);
                setChromeVisible(true);
                resolvePhoto(position);
                maybeAutoplayInitialSelection(position);
                preloadNeighbors(position);
                if (position >= Math.max(0, adapter.getItemCount() - 5)) loadMore();
            }
        });
    }


    private int creatorSeenCount = -1;

    private void showSnapshot(BunkrGallerySessionStore.Snapshot snapshot) {
        if (isCreatorGallery()) creatorSeenCount = snapshot.items.size();
        boolean finishInitialLoader = initialLoading.getVisibility() == View.VISIBLE
                && snapshot != null && !snapshot.items.isEmpty();
        adapter.replace(filterMedia(snapshot.items), snapshot.resolvedUrls);
        videoReferers.clear();
        videoReferers.putAll(snapshot.videoReferers);
        if (finishInitialLoader && adapter.getItemCount() > 0) initialLoading.finish();
        else initialLoading.setVisibility(View.GONE);
        currentPage = snapshot.currentPage;
        endReached = snapshot.endReached;
        int start = adapter.indexOfUrl(initialUrl);
        if (start < 0 && isCreatorGallery() && !initialUrl.isEmpty()) {
            unavailableCreatorSelection();
            return;
        }
        if (adapter.getItemCount() == 0) {
            updateChrome(0);
            if (isCreatorGallery() && !endReached) {
                initialLoading.setVisibility(View.VISIBLE);
                loadMore();
            }
            return;
        }
        if (start < 0) start = Math.min(initialPosition, adapter.getItemCount() - 1);
        pager.setCurrentItem(start, false);
        requestedPhotoPosition = start;
        updateChrome(start);
        resolvePhoto(start);
        preloadNeighbors(start);
        int initialStart = start;
        pager.post(() -> maybeAutoplayInitialSelection(initialStart));
        if (start >= Math.max(0, adapter.getItemCount() - 5)) loadMore();
        if (enrichEromeAlbum && adapter.getItemCount() <= 1) requestEromeAlbumContext();
    }

    private void unavailableCreatorSelection() {
        PlaybackFailureHistory.record(PlaybackFailureHistory.Event.GALLERY_SELECTION_MISSING, initialUrl, null, null, null);
        ZeroChillToast.makeText(this, "This gallery item is unavailable. Try opening it again.",
                ZeroChillToast.LENGTH_LONG).show();
        if (sharedElementPending) startPostponedEnterTransition();
        finish();
    }

    private void loadInitialPage() {
        // An album-specific viewer relies on the already loaded session. Do not
        // send another provider's album URL through the Bunkr fallback loader.
        if (!isCreatorGallery() && EromeRepository.isAlbumUrl(albumUrl)) {
            int requestGeneration = generation;
            pageIo.execute(() -> {
                try {
                    List<NativeContentItem> result = new EromeRepository().fetchAlbum(this, albumUrl);
                    runOnUiThread(() -> {
                        if (requestGeneration != generation || isFinishing()) return;
                        initialLoading.setVisibility(View.GONE);
                        currentPage = result.isEmpty() ? 0 : 1;
                        endReached = true;
                        BunkrGallerySessionStore.replace(sessionId, result, currentPage, endReached);
                        BunkrGallerySessionStore.Snapshot fresh = BunkrGallerySessionStore.snapshot(sessionId);
                        if (fresh != null && !fresh.items.isEmpty()) showSnapshot(fresh);
                        else ZeroChillToast.makeText(this,
                                "No supported pictures or videos were found.",
                                ZeroChillToast.LENGTH_LONG).show();
                    });
                } catch (Exception error) {
                    runOnUiThread(() -> {
                        if (requestGeneration != generation || isFinishing()) return;
                        initialLoading.setVisibility(View.GONE);
                        ZeroChillToast.makeText(this,
                                EromePages.AccessException.find(error) != null
                                        ? "Erome asked for verification. Open the album and try again."
                                        : "Couldn't load this album.",
                                ZeroChillToast.LENGTH_LONG).show();
                    });
                }
            });
            return;
        }
        if (albumUrl.isEmpty() && !isCreatorGallery()) {
            initialLoading.setVisibility(View.GONE);
            ZeroChillToast.makeText(this, "This album could not be opened.", ZeroChillToast.LENGTH_SHORT).show();
            return;
        }
        int seenCreatorPage = currentPage;
        int requestGeneration = generation;
        pageIo.execute(() -> {
            try {
                BunkrCreatorGalleryRepository.Batch creatorBatch = isCreatorGallery()
                        ? creatorGalleryRepository.fetchNext(
                                this, sessionId, creatorQuery, fapelloProfileUrl, albumTitle,
                                creatorSeedNames, creatorSeedUrls, creatorSeedImages, creatorAliases, seenCreatorPage, null)
                        : null;
                List<NativeContentItem> result = creatorBatch == null
                        ? repository.fetchAlbum(this, albumUrl, 1)
                        : creatorBatch.items;
                boolean completed = creatorBatch == null
                        ? result.isEmpty()
                        : creatorBatch.endReached;
                FapelloSourceException fapelloFailure = creatorBatch == null
                        ? null
                        : creatorBatch.fapelloFailure;
                runOnUiThread(() -> {
                    if (requestGeneration != generation || isFinishing()) return;
                    initialLoading.setVisibility(View.GONE);
                    currentPage = result.isEmpty() ? 0 : 1;
                    endReached = completed;
                    if (!isCreatorGallery()) BunkrGallerySessionStore.replace(
                            sessionId,
                            result,
                            currentPage,
                            endReached
                    );
                    BunkrGallerySessionStore.Snapshot fresh =
                            BunkrGallerySessionStore.snapshot(sessionId);
                    if (fresh != null && !fresh.items.isEmpty()) showSnapshot(fresh);
                    if (fapelloFailure != null) showFapelloFailure(fapelloFailure);
                    else if (fresh == null || fresh.items.isEmpty()) ZeroChillToast.makeText(
                            this,
                            isCreatorGallery()
                                    ? "No matching pictures or videos loaded. Try again."
                                    : "No supported pictures or videos were found.",
                            ZeroChillToast.LENGTH_LONG
                    ).show();
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (requestGeneration != generation || isFinishing()) return;
                    initialLoading.setVisibility(View.GONE);
                    FapelloSourceException failure = fapelloFailure(error);
                    ZeroChillToast.makeText(
                            this,
                            failure != null && FapelloSourceException.belongsToGallerySelection(
                                    fapelloProfileUrl, null, adapter.getItemCount() == 0)
                                    ? failure.userMessage()
                                    : isCreatorGallery()
                                    ? "Couldn't build this creator gallery. Try again."
                                    : "Couldn't load this album.",
                            ZeroChillToast.LENGTH_LONG
                    ).show();
                });
            }
        });
    }

    private void loadMore() {
        if (loadingMore || isFinishing() || isDestroyed() || pageIo.isShutdown()) return;
        if (isCreatorGallery()) {
            BunkrGallerySessionStore.Snapshot shared = BunkrGallerySessionStore.committedSnapshot(sessionId);
            if (shared != null) {
                if (shared.currentPage != currentPage || shared.endReached != endReached
                        || shared.items.size() != creatorSeenCount) {
                    adapter.append(filterMedia(shared.items));
                    currentPage = shared.currentPage;
                    endReached = shared.endReached;
                    creatorSeenCount = shared.items.size();
                    updateChrome(pager.getCurrentItem());
                }
                if (pager.getCurrentItem() < adapter.getItemCount() - 5) return;
            }
        }
        if (!isCreatorGallery() && EromeRepository.isAlbumUrl(albumUrl)) return;
        if (endReached ||
                (albumUrl.isEmpty() && !isCreatorGallery()) ||
                (adapter.getItemCount() == 0 && !isCreatorGallery())) return;
        loadingMore = true;
        int requestPage = Math.max(1, currentPage + 1);
        int seenCreatorPage = currentPage;
        int requestGeneration = generation;
        pageIo.execute(() -> {
            try {
                BunkrCreatorGalleryRepository.Batch creatorBatch = isCreatorGallery()
                        ? creatorGalleryRepository.fetchNext(
                                this, sessionId, creatorQuery, fapelloProfileUrl, albumTitle,
                                creatorSeedNames, creatorSeedUrls, creatorSeedImages, creatorAliases, seenCreatorPage, null)
                        : null;
                List<NativeContentItem> result = creatorBatch == null
                        ? repository.fetchAlbum(this, albumUrl, requestPage)
                        : creatorBatch.items;
                List<NativeContentItem> visibleResult = filterMedia(result);
                boolean completed = creatorBatch != null && creatorBatch.endReached;
                FapelloSourceException fapelloFailure = creatorBatch == null
                        ? null
                        : creatorBatch.fapelloFailure;
                runOnUiThread(() -> {
                    if (requestGeneration != generation || isFinishing() || isDestroyed()) return;
                    loadingMore = false;
                    boolean finishingInitialLoad = initialLoading.getVisibility() == View.VISIBLE
                            && adapter.getItemCount() == 0;
                    loadMoreLoading.setVisibility(View.GONE);
                    BunkrGallerySessionStore.Snapshot currentCreator = isCreatorGallery()
                            ? BunkrGallerySessionStore.committedSnapshot(sessionId) : null;
                    int added = adapter.append(currentCreator == null ? visibleResult : filterMedia(currentCreator.items));
                    // A pictures-only viewer can receive a page containing only videos.
                    // Advance the shared album cursor using all files, not the visible filter.
                    int albumAdded = isCreatorGallery() ? 0 : BunkrGallerySessionStore.append(
                            sessionId, result, requestPage, false);
                    if (finishingInitialLoad && added > 0) initialLoading.finish();
                    else if (!finishingInitialLoad) initialLoading.setVisibility(View.GONE);
                    if (currentCreator != null) {
                        currentPage = currentCreator.currentPage;
                        endReached = currentCreator.endReached;
                        creatorSeenCount = currentCreator.items.size();
                    } else if (isCreatorGallery()) endReached = completed;
                    else if (result.isEmpty() || albumAdded == 0) endReached = true;
                    else currentPage = requestPage;
                    if (currentCreator == null && isCreatorGallery() && added > 0) currentPage = requestPage;
                    if (!isCreatorGallery()) BunkrGallerySessionStore.updatePaging(
                            sessionId, currentPage, endReached);
                    BunkrGallerySessionStore.persist(this, sessionId);
                    updateChrome(pager.getCurrentItem());
                    preloadNeighbors(pager.getCurrentItem());
                    if (fapelloFailure != null) showFapelloFailure(fapelloFailure);
                    if ((isCreatorGallery() || !FILTER_ALL.equals(mediaFilter)) && added == 0 && !endReached) {
                        if (adapter.getItemCount() == 0) {
                            initialLoading.setVisibility(View.VISIBLE);
                        } else {
                            loadMoreLoading.setVisibility(View.VISIBLE);
                        }
                        pager.post(retryFilteredPage);
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (requestGeneration != generation || isFinishing() || isDestroyed()) return;
                    loadingMore = false;
                    initialLoading.setVisibility(View.GONE);
                    loadMoreLoading.setVisibility(View.GONE);
                    ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.ONLYFAP,
                            ZeroChillDiagnostics.Event.REQUEST_FAILED);
                    if (adapter.getItemCount() == 0) {
                        ZeroChillToast.makeText(
                                this,
                                "Couldn't load more matching media.",
                                ZeroChillToast.LENGTH_SHORT
                        ).show();
                    }
                });
            }
        });
    }

    private void showFapelloFailure(FapelloSourceException failure) {
        NativeContentItem selected = adapter.itemAt(pager.getCurrentItem());
        if (failure == null || fapelloFailureShown || !FapelloSourceException.belongsToGallerySelection(
                fapelloProfileUrl, selected, adapter.getItemCount() == 0)) return;
        fapelloFailureShown = true;
        ZeroChillToast.makeText(this, failure.userMessage(), ZeroChillToast.LENGTH_LONG).show();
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

    private void onSharedElementReady(View target) {
        if (!sharedElementPending || sharedElementStarted || target == null) return;
        String targetName = ViewCompat.getTransitionName(target);
        if (!sharedElementName.equals(targetName)) return;
        sharedElementTarget = target;
        target.post(() -> {
            if (!sharedElementPending || sharedElementStarted || isFinishing()) return;
            sharedElementStarted = true;
            startPostponedEnterTransition();
        });
    }

    private void startSharedElementFallback() {
        if (!sharedElementPending || sharedElementStarted || isFinishing()) return;
        sharedElementStarted = true;
        startPostponedEnterTransition();
        // With no matching target Android may have no shared transition to finish.
        // Restore normal viewer behavior even in that fallback.
        if (sharedElementTarget == null) {
            getWindow().getDecorView().postDelayed(() -> {
                if (sharedElementPending) onSharedElementEnterFinished();
            }, GalleryMediaTransition.EXPAND_DURATION_MS + 80L);
        }
    }

    private void onSharedElementEnterFinished() {
        if (!sharedElementPending) return;
        // Let the platform restore the original shared view before the player
        // starts. Avoid a poster handoff in the middle of transition cleanup.
        if (getIntent().getBooleanExtra(EXTRA_SHARED_MESSAGE_VIDEO, false)
                && sharedElementTarget != null && sharedElementTarget.isAttachedToWindow()) {
            sharedElementTarget.postOnAnimation(this::completeSharedElementEntry);
        } else completeSharedElementEntry();
    }

    private void completeSharedElementEntry() {
        if (!sharedElementPending || isFinishing() || isDestroyed()) return;
        sharedElementPending = false;
        if (adapter != null) adapter.finishOpeningTransition();
        sharedElementCompleted = sharedElementTarget != null;
        if (viewerChrome != null) viewerChrome.setVisible(chromeVisible);
        int autoplayPosition = pendingTransitionAutoplayPosition;
        pendingTransitionAutoplayPosition = -1;
        if (autoplayPosition >= 0) {
            maybeAutoplayInitialSelection(autoplayPosition);
        }
    }

    private void finishViewer() {
        if (isFinishing() || returningToGallery) return;
        if (adapter != null) {
            adapter.rememberCurrentPawchiveFrame();
            adapter.stopReveals();
        }
        NativeContentItem current = adapter == null || pager == null
                ? null
                : adapter.itemAt(pager.getCurrentItem());
        boolean sharedReturn = sharedElementCompleted
                && canReturnWithSharedElement(sharedElementName, initialUrl, current);
        if (!sharedReturn) {
            if (sharedElementPending) {
                sharedElementPending = false;
                startPostponedEnterTransition();
            }
            finish();
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            return;
        }

        returningToGallery = true;
        generation++;
        viewerChrome.hold();
        viewerChrome.animate().cancel();
        pager.setUserInputEnabled(false);
        boolean messageReturn = getIntent().getBooleanExtra(EXTRA_SHARED_MESSAGE_VIDEO, false)
                && GalleryMediaTransition.isMessageTransitionName(sharedElementName);
        if (messageReturn && player != null) player.pause();
        View target = adapter.prepareSharedReturn(pager, pager.getCurrentItem());
        if (messageReturn && target instanceof android.widget.ImageView
                && pager.getParent() instanceof FrameLayout) {
            View overlay = GalleryMediaTransition.installMessageReturnImage(this,
                    (FrameLayout) pager.getParent(), (android.widget.ImageView) target, sharedElementName);
            if (overlay != null) {
                // The independent image owns the frozen frame; the pager no longer
                // participates in the transition or can clip the shrinking pixels.
                pager.setVisibility(View.INVISIBLE);
                target = overlay;
            }
        }
        // Keep decoder teardown and orientation changes out of the shared return.
        // The adapter has already detached the player and installed the last frame.
        sharedMessageReturnInProgress = messageReturn && target != null;
        if (!sharedMessageReturnInProgress) releasePlayer();
        if (target == null) {
            finish();
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            return;
        }
        GalleryMediaTransition.configureReturnSurfaces(this, sharedMessageReturnInProgress,
                viewerBackdrop, viewerChrome, initialLoading, loadMoreLoading);
        final View returnTarget = target;
        final boolean[] returnStarted = {false};
        Runnable startReturn = () -> {
            if (returnStarted[0]) return;
            returnStarted[0] = true;
            if (isFinishing() || isDestroyed()) return;
            setResult(RESULT_OK);
            finishAfterTransition();
        };
        // Leave the poster drawn before Android captures its return snapshot.
        android.view.ViewTreeObserver.OnPreDrawListener ready = new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                returnTarget.getViewTreeObserver().removeOnPreDrawListener(this);
                startReturn.run();
                return true;
            }
        };
        returnTarget.getViewTreeObserver().addOnPreDrawListener(ready);
        // A screen-off or window-stop interruption may prevent the next draw.
        returnTarget.postDelayed(() -> {
            if (returnTarget.getViewTreeObserver().isAlive())
                returnTarget.getViewTreeObserver().removeOnPreDrawListener(ready);
            startReturn.run();
        }, 350L);
        returnTarget.invalidate();
    }

    static boolean canReturnWithSharedElement(
            String transitionName,
            String initialUrl,
            NativeContentItem current
    ) {
        return transitionName != null
                && !transitionName.isEmpty()
                && initialUrl != null
                && !initialUrl.isEmpty()
                && current != null
                && initialUrl.equals(current.url);
    }

    @Override
    public void onBackPressed() {
        if (mediaContextMenu != null) { mediaContextMenu.dismiss(); return; }
        if (viewerChrome != null && viewerChrome.collapseFilmstrip()) return;
        finishViewer();
    }

    private void maybeAutoplayInitialSelection(int position) {
        if (returningToGallery || isFinishing()) return;
        if (pager != null && position != pager.getCurrentItem()) return;
        NativeContentItem item = adapter == null ? null : adapter.itemAt(position);
        if (!shouldAutoplayGallerySelection(item)) return;
        // The opening shared-element still waits; later swipes start immediately.
        if (shouldDelayInitialAutoplay(
                sharedElementPending,
                autoplayInitialSelection,
                initialUrl,
                item
        )) {
            pendingTransitionAutoplayPosition = position;
            return;
        }
        if (player != null && activeVideoPosition == position) return;
        if (pendingVideoPosition == position) return;
        autoplayInitialSelection = false;
        pendingTransitionAutoplayPosition = -1;
        playVideo(position, item);
    }

    /** Swiped gallery videos start on their own. Images stay images. */
    static boolean shouldAutoplayGallerySelection(NativeContentItem item) {
        return item != null && item.isVideo();
    }

    static boolean shouldAutoplayInitialSelection(
            boolean requested,
            String initialUrl,
            NativeContentItem item
    ) {
        return requested
                && item != null
                && item.isVideo()
                && initialUrl != null
                && !initialUrl.isEmpty()
                && initialUrl.equals(item.url);
    }

    static boolean shouldDelayInitialAutoplay(
            boolean sharedTransitionPending,
            boolean requested,
            String initialUrl,
            NativeContentItem item
    ) {
        return sharedTransitionPending
                && shouldAutoplayInitialSelection(requested, initialUrl, item);
    }

    private void onMediaTap(int position, NativeContentItem item) {
        if (item == null) return;
        if (adapter.isFailed(position)) {
            adapter.setFailed(position, false);
            if (item.isVideo()) playVideo(position, item);
            else resolvePhoto(position, false, false);
            return;
        }
        if (item.isVideo()) playVideo(position, item);
        else toggleChrome();
    }

    private void resolvePhoto(int position) {
        resolvePhoto(position, false);
    }

    private void preloadNeighbors(int position) {
        if (!isCreatorGallery() || returningToGallery || isFinishing()) return;
        // Both directions are common. Queue the immediate reverse page before distant work.
        preloadNeighbor(position + 1);
        preloadNeighbor(position - PRELOAD_BEHIND);
        if (pager.getScrollState() != ViewPager2.SCROLL_STATE_IDLE) return;
        for (int offset = 2; offset <= PRELOAD_AHEAD; offset++) preloadNeighbor(position + offset);
    }

    private void preloadNeighbor(int position) {
        NativeContentItem item = adapter.itemAt(position);
        if (item == null) return;
        if (item.isImage()) resolvePhoto(position, true);
        else if (item.isVideo()) preloadVideo(position, item);
    }

    private boolean withinPreloadWindow(int position) {
        int distance = position - requestedPhotoPosition;
        return distance >= -PRELOAD_BEHIND && distance <= PRELOAD_AHEAD;
    }

    private void resolvePhoto(int position, boolean prefetch) {
        resolvePhoto(position, prefetch, true);
    }

    private void resolvePhoto(int position, boolean prefetch, boolean useListingOriginal) {
        NativeContentItem item = adapter.itemAt(position);
        if (item == null || !item.isImage() || (prefetch && PawchiveRepository.isDirectMedia(item.url))) return;
        if (!adapter.resolvedUrl(position).isEmpty()) {
            if (prefetch) adapter.preloadImage(position);
            return;
        }
        if (resolvingMedia.contains(item.url)) {
            if (!prefetch) {
                GalleryMediaQueue.promote(mediaIo, item.url);
                adapter.setLoading(position, true);
            }
            return;
        }
        // An explicit retry asks the primary source again if the listing original failed.
        String directPhoto = useListingOriginal ? FapelloRepository.photoUrlFromItem(item) : "";
        if (directPhoto.isEmpty() && isOnlyHavenDirectImage(item)) directPhoto = item.url;
        if (directPhoto.isEmpty()) directPhoto = PawchiveRepository.original(item);
        if (directPhoto.isEmpty()) directPhoto = EromeRepository.originalImage(item);
        if (!directPhoto.isEmpty()) {
            adapter.setResolvedUrl(position, directPhoto);
            BunkrGallerySessionStore.setResolvedUrl(sessionId, item.url, directPhoto);
            if (prefetch) adapter.preloadImage(position);
            return;
        }
        resolvingMedia.add(item.url);
        if (!prefetch) adapter.setLoading(position, true);
        int requestGeneration = generation;
        GalleryMediaQueue.resolve(mediaIo, item.url, prefetch, () -> {
            if (!withinPreloadWindow(position)) {
                runOnUiThread(() -> {
                    if (requestGeneration == generation && !isFinishing()) {
                        resolvingMedia.remove(item.url);
                        adapter.setLoading(position, false);
                    }
                });
                return;
            }
            try {
                CrazyShitRepository.StreamInfo resolved = PlayableSourceRouter.resolve(this, item);
                if (!hasPlayableStream(resolved)) throw new IOException("Media source returned no playable URL");
                runOnUiThread(() -> {
                    if (!canApplyMediaResult(requestGeneration)) return;
                    resolvingMedia.remove(item.url);
                    adapter.setResolvedUrl(position, resolved.mediaUrl);
                    BunkrGallerySessionStore.setResolvedUrl(
                            sessionId,
                            item.url,
                            resolved.mediaUrl
                    );
                    if (!PawchiveRepository.isDirectMedia(item.url)
                            && position != pager.getCurrentItem() && withinPreloadWindow(position)) {
                        adapter.preloadImage(position);
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (!canApplyMediaResult(requestGeneration)) return;
                    resolvingMedia.remove(item.url);
                    GalleryDiagnostics.resolveFailure(item, prefetch);
                    adapter.setLoading(position, false);
                    if (pager.getCurrentItem() == position)
                        adapter.setFailed(position, true);
                });
            }
        });
    }

    static boolean hasPlayableStream(CrazyShitRepository.StreamInfo stream) {
        return stream != null && stream.mediaUrl != null
                && !stream.mediaUrl.trim().isEmpty();
    }

    private boolean canApplyMediaResult(int requestGeneration) {
        return requestGeneration == generation && !isFinishing() && !isDestroyed()
                && pager != null && adapter != null;
    }

    private void preloadVideo(int position, NativeContentItem item) {
        if (PawchiveRepository.isDirectMedia(item.url) || resolvingMedia.contains(item.url)
                || BunkrMaintenance.isKnown(item.url)) return;
        String cached = cachedVideoUrl(position, item);
        if (!cached.isEmpty() || isOnlyHavenDirectVideo(item)) {
            String url = cached.isEmpty() ? item.url : cached;
            String referer = isOnlyHavenDirectVideo(item) ? value(item.uploader)
                    : videoReferers.getOrDefault(item.url, item.url);
            warmNeighbor(position, item.url, url, referer);
            return;
        }
        resolvingMedia.add(item.url);
        int requestGeneration = generation;
        GalleryMediaQueue.resolve(mediaIo, item.url, true, () -> {
            if (!withinPreloadWindow(position)) {
                runOnUiThread(() -> {
                    if (!canApplyMediaResult(requestGeneration)) return;
                    resolvingMedia.remove(item.url);
                    int selected = selectedVideoPosition(item.url);
                    if (selected >= 0 && pendingVideoPosition == selected) {
                        pendingVideoPosition = -1;
                        playVideo(selected, item);
                    }
                });
                return;
            }
            try {
                CrazyShitRepository.StreamInfo resolved = PlayableSourceRouter.resolve(this, item);
                if (!hasPlayableStream(resolved)) throw new IOException("Media source returned no playable URL");
                runOnUiThread(() -> {
                    if (!canApplyMediaResult(requestGeneration)) return;
                    resolvingMedia.remove(item.url);
                    int index = adapter.indexOfUrl(item.url);
                    if (index < 0) return;
                    videoReferers.put(item.url, value(resolved.requestReferer));
                    adapter.setResolvedUrl(index, resolved.mediaUrl);
                    BunkrGallerySessionStore.setResolvedVideo(sessionId, item.url,
                            resolved.mediaUrl, resolved.requestReferer);
                    if (pendingVideoPosition == index && pager.getCurrentItem() == index) {
                        pendingVideoPosition = -1;
                        startPlayer(index, item, resolved.mediaUrl, value(resolved.requestReferer));
                    } else {
                        String referer = value(resolved.requestReferer);
                        warmNeighbor(index, item.url, resolved.mediaUrl, referer.isEmpty() ? item.url : referer);
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (!canApplyMediaResult(requestGeneration)) return;
                    resolvingMedia.remove(item.url);
                    int index = adapter.indexOfUrl(item.url);
                    if (index < 0) return;
                    if (pendingVideoPosition == index && pager.getCurrentItem() == index) {
                        pendingVideoPosition = -1;
                        showBunkrResolutionFailure(index, item, error);
                    } else if (BunkrMaintenance.isConfirmed(error)) {
                        adapter.refreshMaintenance(index);
                    }
                });
            }
        });
    }

    private void warmNeighbor(int index, String page, String url, String referer) {
        if (index == requestedPhotoPosition || !withinPreloadWindow(index)
                || BunkrRepository.shouldSkipMediaWarm(page, url) || !warmedVideos.add(url)) return;
        warmIo.execute(() -> {
            int distance = Math.abs(index - requestedPhotoPosition);
            if (distance == 0 || !withinPreloadWindow(index)) {
                runOnUiThread(() -> warmedVideos.remove(url));
                return;
            }
            GalleryVideoCache.warm(this, videoHttpFactory(url, referer), url, distance);
        });
    }

    private void playVideo(int position, NativeContentItem item) {
        if (activeVideoPosition == position && player != null) {
            toggleChrome();
            return;
        }
        if (pendingVideoPosition == position || showVideoMaintenance(position, item, null)) return;
        // A posted first-page start can precede ViewPager2's initial onPageSelected.
        if (videoSelectedAt == 0L) videoSelectedAt = android.os.SystemClock.elapsedRealtime();
        playbackRecovery.reset();
        if (player != null) releasePlayer();
        // Restore the actual stream once. Subsequent retries and swipes use normal gallery resolution.
        if (requestedStart != null && item.url.equals(requestedStart.url) && isDockPage(item.url)) {
            String stream = getIntent().getStringExtra(PlayerActivity.EXTRA_MEDIA_URL);
            if (android.webkit.URLUtil.isNetworkUrl(stream)) {
                if (recoveryResumed) getIntent().removeExtra(PlayerActivity.EXTRA_MEDIA_URL);
                startPlayer(position, item, stream, value(getIntent().getStringExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER)));
                return;
            }
        }
        String original = PawchiveRepository.original(item);
        if (!original.isEmpty()) {
            startPlayer(position, item, original, PawchiveRepository.ORIGIN);
            return;
        }
        String cached = cachedVideoUrl(position, item);
        if (!cached.isEmpty()) {
            PlaybackFailureHistory.record(PlaybackFailureHistory.Event.GALLERY_CACHED_STREAM, item.url, cached, null, null);
            startPlayer(position, item, cached, videoReferers.getOrDefault(item.url, item.url));
            return;
        }
        if (isOnlyHavenDirectVideo(item)) {
            startPlayer(position, item, item.url, value(item.uploader));
            return;
        }
        if (EromeRepository.isDirectVideo(item.sourceMediaUrl)) {
            String referer = EromeRepository.canonicalAlbum(item.url);
            startPlayer(position, item, item.sourceMediaUrl, referer.isEmpty() ? EromeRepository.ORIGIN + "/" : referer);
            return;
        }

        pendingVideoPosition = position;
        adapter.setLoading(position, true);
        PlaybackFailureHistory.record(PlaybackFailureHistory.Event.GALLERY_FRESH_LOOKUP, item.url, null, null, null);
        if (!resolvingMedia.add(item.url)) {
            GalleryMediaQueue.promote(mediaIo, item.url);
            PlaybackFailureHistory.record(PlaybackFailureHistory.Event.GALLERY_LOOKUP_ALREADY_PENDING, item.url, null, null, null);
            return;
        }
        int requestGeneration = generation;
        GalleryMediaQueue.resolve(mediaIo, item.url, false, () -> {
            try {
                CrazyShitRepository.StreamInfo resolved = PlayableSourceRouter.resolve(this, item);
                if (!hasPlayableStream(resolved)) throw new IOException("Media source returned no playable URL");
                runOnUiThread(() -> {
                    if (!canApplyMediaResult(requestGeneration)) return;
                    resolvingMedia.remove(item.url);
                    int index = adapter.indexOfUrl(item.url);
                    if (index < 0) return;
                    adapter.setResolvedUrl(index, resolved.mediaUrl);
                    PlaybackFailureHistory.record(PlaybackFailureHistory.Event.GALLERY_FRESH_RESOLVED, item.url, resolved.mediaUrl, null, null);
                    videoReferers.put(item.url, value(resolved.requestReferer));
                    BunkrGallerySessionStore.setResolvedVideo(
                            sessionId,
                            item.url,
                            resolved.mediaUrl,
                            resolved.requestReferer
                    );
                    int selected = selectedVideoPosition(item.url);
                    if (selected < 0 || pendingVideoPosition != selected) return;
                    pendingVideoPosition = -1;
                    startPlayer(
                            selected,
                            item,
                            resolved.mediaUrl,
                            value(resolved.requestReferer)
                    );
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (!canApplyMediaResult(requestGeneration)) return;
                    resolvingMedia.remove(item.url);
                    int selected = selectedVideoPosition(item.url);
                    if (selected >= 0 && pendingVideoPosition == selected) {
                        pendingVideoPosition = -1;
                        showBunkrResolutionFailure(selected, item, error);
                    } else if (BunkrMaintenance.isConfirmed(error)) {
                        adapter.setLoading(adapter.indexOfUrl(item.url), false);
                    }
                });
            }
        });
    }

    private String cachedVideoUrl(int position, NativeContentItem item) {
        String cached = adapter.resolvedUrl(position);
        if (PawchiveRepository.isDirectMedia(item.url))
            return PawchiveRepository.isDeliveryFor(item.url, cached) ? cached : "";
        if (!cached.isEmpty() && BunkrRepository.isBunkrUrl(item.url)
                && !videoReferers.containsKey(item.url)) {
            adapter.setResolvedUrl(position, "");
            BunkrGallerySessionStore.clearResolvedUrl(sessionId, item.url);
            cached = "";
        }
        if (cached.isEmpty()) {
            videoReferers.remove(item.url);
            if (BunkrRepository.isBunkrUrl(item.url))
                BunkrGallerySessionStore.clearResolvedUrl(sessionId, item.url);
        }
        return cached;
    }

    private boolean showVideoMaintenance(int position, NativeContentItem item, Throwable error) {
        if (item == null) return false;
        if (!BunkrMaintenanceUi.showIfConfirmed(this, item.url, error, () -> {
            if (!canApplyMediaResult(generation) || pager.getCurrentItem() != position
                    || adapter.itemAt(position) != item) return;
            videoReferers.remove(item.url);
            adapter.setResolvedUrl(position, "");
            BunkrGallerySessionStore.clearResolvedUrl(sessionId, item.url);
            playVideo(position, item);
        })) return false;
        adapter.setLoading(position, false);
        return true;
    }

    private void showBunkrResolutionFailure(int position, NativeContentItem item, Throwable error) {
        if (item != null) PlaybackFailureHistory.record(PlaybackFailureHistory.Event.GALLERY_RESOLVE_FAILED, item.url, null, null, error);
        if (showVideoMaintenance(position, item, error)) return;
        adapter.setFailed(position, true);
        if (item == null || !BunkrRepository.isBunkrUrl(item.url)) {
            ZeroChillToast.makeText(this, "Couldn't play this video.", ZeroChillToast.LENGTH_SHORT).show();
            return;
        }
        BunkrPlaybackDiagnostics.show(
                this,
                BunkrPlaybackDiagnostics.report(
                        "resolve", item.url, "", null, error, Player.STATE_IDLE, 0L
                ),
                item.url
        );
    }

    private PlaybackStart startForVideo(String url) {
        if (requestedStart != null && url.equals(requestedStart.url)) return requestedStart;
        return new PlaybackStart(url, playbackPositions.getOrDefault(url, -1L), !pausedVideos.contains(url));
    }

    private void startPlayer(int position, NativeContentItem item, String mediaUrl, String requestReferer) {
        PlaybackStart start = startForVideo(item.url);
        if (start == requestedStart) requestedStart = null;
        startPlayer(position, item, mediaUrl, requestReferer, start);
    }

    private void startPlayer(int position, NativeContentItem item, String mediaUrl,
            String requestReferer, PlaybackStart start) {
        if (mediaUrl == null || mediaUrl.isEmpty()) return;
        // Resolution and initial selection can finish after onPause releases the decoder.
        // Keep the requested position and play state for the existing onResume handoff.
        if (!recoveryResumed) {
            interruptedPlayback = start;
            return;
        }
        boolean pawchive = PawchiveRepository.isDirectMedia(item.url);
        if ((pawchive || BunkrRepository.isBunkrUrl(item.url))
                && LegacyVideoFormatSupport.requiresVlc(mediaUrl)) {
            launchLegacyPlayer(position, item, mediaUrl, requestReferer);
            return;
        }
        if (player != null) releasePlayer();

        DefaultMediaSourceFactory mediaSourceFactory =
                galleryFactory(this, item.url, mediaUrl, requestReferer, isCreatorGallery());
        // Reuse the engine, never the previous source factory (headers, cache and retry rules differ).
        player = idlePlayer != null ? idlePlayer : new ExoPlayer.Builder(this).build();
        idlePlayer = null;
        activeVideoPosition = position;
        activePageUrl = item.url;
        activeReferer = requestReferer;
        activeMediaUrl = mediaUrl;
        // Reused decoders must not carry a previous item's volume or speed into a swipe.
        boolean restored = isDockPage(item.url);
        player.setVolume(restored ? DockPlayback.volume(getIntent()) : 1f);
        player.setPlaybackSpeed(restored ? DockPlayback.speed(getIntent()) : 1f);
        if (viewerChrome != null) viewerChrome.updatePlayer(player);
        videoSizeKnown = false;
        if (PhoneOrientationPolicy.isPhoneSized(this)
                && ShowsPlaybackOrientationPolicy.autoRotateEnabled(this)
                && getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE)
            PhoneOrientationPolicy.enterPortraitFullscreen(this);
        adapter.activateVideo(position, player);
        playbackScreen.bind(pager, player);
        communityViews.bind(item.url, player, () -> !returningToGallery && !contextNavigationOpen
                && pager.getCurrentItem() == activeVideoPosition
                && (viewerChrome == null || !viewerChrome.isScrubbing()),
                () -> { if (viewerChrome != null) viewerChrome.updateVideoViews(); });

        MediaItem.Builder media = new MediaItem.Builder().setUri(mediaUrl);
        String lower = mediaUrl.toLowerCase();
        if (lower.contains(".m3u8")) media.setMimeType(MimeTypes.APPLICATION_M3U8);
        else if (lower.contains(".mpd")) media.setMimeType(MimeTypes.APPLICATION_MPD);
        androidx.media3.exoplayer.source.MediaSource source = mediaSourceFactory.createMediaSource(media.build());
        if (start.positionMs >= 0L) player.setMediaSource(source, start.positionMs);
        else player.setMediaSource(source);
        playbackRecovery.bind(player, item.url);
        ExoPlayer startedPlayer = player;
        videoListener = new Player.Listener() {
            private boolean firstFrame;
            private boolean isCurrent() { return videoListener == this && player == startedPlayer; }
            @Override public void onVideoSizeChanged(androidx.media3.common.VideoSize size) {
                if (!isCurrent() || size.width <= 0 || size.height <= 0) return;
                onVideoDimensions(size);
                adapter.refreshVideoAmbient(startedPlayer);
            }

            @Override public void onIsPlayingChanged(boolean isPlaying) {
                if (!isCurrent()) return;
                adapter.refreshVideoAmbient(startedPlayer);
            }

            @Override
            public void onRenderedFirstFrame() {
                if (!isCurrent() || returningToGallery || isFinishing()) return;
                if (!firstFrame && videoSelectedAt > 0L) {
                    firstFrame = true;
                    int elapsed = (int) Math.min(60_000L, android.os.SystemClock.elapsedRealtime() - videoSelectedAt);
                    ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.ONLYFAP,
                            ZeroChillDiagnostics.Event.GALLERY_FIRST_FRAME_MS, SmartCacheDiagnostics.provider(item.url), elapsed);
                }
                adapter.onVideoFirstFrame(item.url, startedPlayer);
            }

            @Override
            public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
                if (!isCurrent() || returningToGallery || isFinishing()) return;
                adapter.onVideoBuffering(item.url, startedPlayer,
                        startedPlayer.getPlaybackState() == Player.STATE_BUFFERING && playWhenReady);
                adapter.refreshVideoAmbient(startedPlayer);
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (!isCurrent() || returningToGallery || isFinishing()) return;
                if (ZeroChillDiagnostics.detailed()) {
                    ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.ONLYFAP,
                            ZeroChillDiagnostics.Event.PLAYBACK_STATE, SmartCacheDiagnostics.provider(item.url), playbackState);
                }
                adapter.onVideoBuffering(item.url, startedPlayer,
                        playbackState == Player.STATE_BUFFERING && startedPlayer.getPlayWhenReady());
                if (playbackState == Player.STATE_READY) {
                    RatingFeedbackPrompt.recordSuccessfulPlayback(
                            BunkrGalleryActivity.this, mediaUrl);
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                if (!isCurrent() || !recoveryResumed || returningToGallery
                        || !canApplyMediaResult(generation)) return;
                ZeroChillDiagnostics.playback(error);
                PlaybackFailureHistory.record(PlaybackFailureHistory.Event.GALLERY_PLAYER_ERROR, item.url, mediaUrl, startedPlayer, error);
                int position = selectedVideoPosition(item.url);
                if (position < 0) return;
                if ((pawchive || BunkrRepository.isBunkrUrl(item.url))
                        && LegacyVideoFormatSupport.retryWithVlc(mediaUrl, error.errorCode)) {
                    launchLegacyPlayer(position, item, mediaUrl, requestReferer);
                    return;
                }
                BunkrGallerySessionStore.clearResolvedUrl(sessionId, item.url);
                videoReferers.remove(item.url);
                adapter.setResolvedUrl(position, "");
                if (BunkrMaintenance.isConfirmed(error) || BunkrMaintenance.isKnown(item.url)) {
                    releasePlayer();
                    showVideoMaintenance(position, item, error);
                    return;
                }
                if (!pawchive && playbackRecovery.recover(BunkrGalleryActivity.this, error, recovered -> {
                    if (!isCurrent() || !canApplyMediaResult(generation)) return;
                    int selected = selectedVideoPosition(item.url);
                    if (selected < 0) return;
                    if (recovered == null || !hasPlayableStream(recovered.stream)) {
                        adapter.setFailed(selected, true);
                        return;
                    }
                    adapter.setResolvedUrl(selected, recovered.stream.mediaUrl);
                    videoReferers.put(item.url, value(recovered.stream.requestReferer));
                    BunkrGallerySessionStore.setResolvedVideo(sessionId, item.url,
                            recovered.stream.mediaUrl, recovered.stream.requestReferer);
                    startPlayer(selected, item, recovered.stream.mediaUrl, value(recovered.stream.requestReferer),
                            new PlaybackStart(item.url, Math.max(0L, recovered.position),
                                    recovered.playWhenReady && recoveryResumed));
                }, () -> {
                    if (!isCurrent() || !canApplyMediaResult(generation)) return;
                    int selected = selectedVideoPosition(item.url);
                    if (selected < 0) return;
                    if (BunkrMaintenance.isKnown(item.url)) {
                        releasePlayer();
                        showVideoMaintenance(selected, item, null);
                        return;
                    }
                    RatingFeedbackPrompt.recordPlaybackError(BunkrGalleryActivity.this);
                    releasePlayer(); adapter.setFailed(selected, true);
                    ZeroChillToast.makeText(BunkrGalleryActivity.this, "Couldn't refresh this video. Tap it to retry.", ZeroChillToast.LENGTH_SHORT).show();
                })) return;
                RatingFeedbackPrompt.recordPlaybackError(BunkrGalleryActivity.this);
                releasePlayer();
                adapter.setFailed(position, true);
                ZeroChillToast.makeText(BunkrGalleryActivity.this, "Couldn't continue this video. Tap it to retry.", ZeroChillToast.LENGTH_SHORT).show();
            }
        };
        player.addListener(videoListener);
        player.setPlayWhenReady(start.play);
        player.prepare();
        setChromeVisible(true);
    }

    /** This does not change any resolved media or favorite state. Back returns to the same album. */
    private void launchLegacyPlayer(int position, NativeContentItem item,
            String mediaUrl, String requestReferer) {
        if (!LegacyVideoFormatSupport.validHttpsMedia(mediaUrl)
                || pager == null || pager.getCurrentItem() != position || isFinishing()) {
            if (adapter != null) adapter.setFailed(position, true);
            return;
        }
        releasePlayer();
        adapter.setFailed(position, false);
        startActivity(LegacyVideoPlayerActivity.intent(this, item.url, mediaUrl,
                requestReferer == null || requestReferer.isEmpty() ? item.url : requestReferer));
    }

    // The dock must use identical gallery cookies, cache, MP4 handling and backoff.
    static DefaultMediaSourceFactory galleryFactory(Context context, String pageUrl,
            String mediaUrl, String referer, boolean creator) {
        boolean pawchive = PawchiveRepository.isDirectMedia(pageUrl);
        DefaultHttpDataSource.Factory httpFactory = videoHttpFactory(mediaUrl,
                referer == null || referer.isEmpty() ? pageUrl : referer);
        androidx.media3.datasource.DataSource.Factory data = creator && !pawchive
                ? GalleryVideoCache.factory(context, httpFactory) : httpFactory;
        if (pawchive) {
            data = new androidx.media3.datasource.ResolvingDataSource.Factory(data, spec -> {
                PawchiveMediaRequests.awaitStart();
                return spec;
            });
        }
        if (BunkrRepository.isBunkrUrl(pageUrl)
                && value(Uri.parse(mediaUrl).getPath()).toLowerCase(java.util.Locale.US).endsWith(".mp4")) {
            data = BunkrMp4DataSource.wrap(data);
        }
        DefaultMediaSourceFactory mediaSourceFactory = new DefaultMediaSourceFactory(context)
                .setDataSourceFactory(data);
        if (pawchive) {
            mediaSourceFactory.setLoadErrorHandlingPolicy(new androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
                @Override public long getRetryDelayMsFor(LoadErrorInfo info) {
                    if (info.exception instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                        int status = ((androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) info.exception).responseCode;
                        if (PawchiveMediaRequests.shouldStopRetrying(status)) return androidx.media3.common.C.TIME_UNSET;
                    }
                    return super.getRetryDelayMsFor(info);
                }
            });
        }
        return mediaSourceFactory;
    }

    private static DefaultHttpDataSource.Factory videoHttpFactory(String mediaUrl, String requestReferer) {
        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(USER_AGENT);
        Map<String, String> headers = new LinkedHashMap<>(ShitShowPlayableResolver.playbackHeaders(mediaUrl));
        String referer = requestReferer;
        if (PawchiveRepository.ORIGIN.equals(referer)) {
            return httpFactory.setUserAgent(PawchiveMediaRequests.USER_AGENT)
                    .setDefaultRequestProperties(java.util.Collections.singletonMap("Referer", referer));
        }
        if (!referer.isEmpty()) {
            ShitTokMediaSources.put(headers, "Referer", referer);
            try {
                Uri parsed = Uri.parse(referer);
                if (parsed.getScheme() != null && parsed.getHost() != null) {
                    ShitTokMediaSources.put(headers, "Origin", parsed.getScheme() + "://" + parsed.getHost());
                }
            } catch (Exception ignored) {
            }
        }
        try {
            String cookies = CookieManager.getInstance().getCookie(mediaUrl);
            if ((cookies == null || cookies.isEmpty()) && !referer.isEmpty()
                    && !BunkrRepository.isBunkrUrl(referer)) {
                cookies = CookieManager.getInstance().getCookie(referer);
            }
            ShitTokMediaSources.put(headers, "Cookie", cookies);
        } catch (Exception ignored) {
        }
        if (!headers.isEmpty()) httpFactory.setDefaultRequestProperties(headers);
        return httpFactory;
    }

    private void onVideoDimensions(androidx.media3.common.VideoSize size) {
        boolean portrait = VideoDetailActivity.isPortraitVideoSize(
                size.width, size.height, size.pixelWidthHeightRatio);
        boolean eligibilityChanged = !videoSizeKnown || portraitVideo != portrait;
        portraitVideo = portrait;
        videoSizeKnown = true;
        if (viewerChrome != null) viewerChrome.updateOrientation(!portraitVideo, landscapeFullscreen);
        if (portraitVideo) {
            manualVideoFullscreen = sensorVideoFullscreen = false;
            if (PhoneOrientationPolicy.isPhoneSized(this)
                    && ShowsPlaybackOrientationPolicy.autoRotateEnabled(this))
                PhoneOrientationPolicy.enterPortraitFullscreen(this);
        }
        // Quality switches keep the same orientation choice, including a manual exit.
        if (eligibilityChanged && videoOrientationListener != null) videoOrientationListener.redispatch();
    }

    private void toggleVideoFullscreen() {
        if (player == null || !videoSizeKnown || portraitVideo) return;
        manualVideoFullscreen = !(manualVideoFullscreen || sensorVideoFullscreen);
        sensorVideoFullscreen = false;
        if (manualVideoFullscreen) PhoneOrientationPolicy.enterSensorFullscreen(this);
        else PhoneOrientationPolicy.enterPortraitFullscreen(this);
        adapter.setVideoFullscreen(manualVideoFullscreen);
    }

    private void onVideoOrientation(SensorMediaOrientationListener.Position position) {
        if (player == null || !videoSizeKnown || portraitVideo
                || !ShowsPlaybackOrientationPolicy.autoRotateEnabled(this)) return;
        if (position == SensorMediaOrientationListener.Position.LANDSCAPE) {
            sensorVideoFullscreen = true;
            PhoneOrientationPolicy.enterSensorFullscreen(this);
        } else if (sensorVideoFullscreen || manualVideoFullscreen) {
            sensorVideoFullscreen = manualVideoFullscreen = false;
            PhoneOrientationPolicy.enterPortraitFullscreen(this);
        }
        adapter.setVideoFullscreen(sensorVideoFullscreen || manualVideoFullscreen);
    }

    private boolean isDockPage(String pageUrl) {
        return DockPlayback.isGallery(getIntent()) && pageUrl.equals(getIntent().getStringExtra(PlayerActivity.EXTRA_PAGE_URL));
    }

    private boolean canMinimizeVideo() {
        return player != null && !isProfileViewer() && openingAccount == ZeroChillSessionStore.accountEpoch()
                && !getIntent().getBooleanExtra(EXTRA_SHARED_MESSAGE_VIDEO, false)
                && !GalleryMediaTransition.isMessageTransitionName(sharedElementName)
                && android.webkit.URLUtil.isNetworkUrl(activeMediaUrl) && player.getPlayerError() == null;
    }

    private void minimizeVideo() {
        if (!canMinimizeVideo() || !recoveryResumed || isFinishing() || returningToGallery
                || sharedElementPending || contextNavigationOpen || viewerChrome.isScrubbing()
                || pager.getScrollState() != ViewPager2.SCROLL_STATE_IDLE
                || pager.getCurrentItem() != activeVideoPosition) return;
        NativeContentItem item = adapter.itemAt(activeVideoPosition);
        if (item == null || !item.isVideo() || !activePageUrl.equals(item.url)) return;
        if (!DockPlayback.minimizeGallery(this, dockIntent(item))) return;
        returningToGallery = true;
        generation++;
        releasePlayer();
    }

    private Intent dockIntent(NativeContentItem item) {
        PlaybackStart start = currentPlaybackStart();
        // Preserve gallery filters and creator seeds. The queue itself stays in the pinned session.
        Intent handoff = new Intent().putExtras(getIntent());
        handoff.removeExtra(EXTRA_SHARED_ELEMENT_NAME);
        handoff.removeExtra(PlayerActivity.EXTRA_COOKIES);
        handoff.removeExtra(PlayerActivity.EXTRA_USER_AGENT);
        return handoff.putExtra(EXTRA_SESSION_ID, sessionId)
                .putExtra(EXTRA_TITLE, albumTitle)
                .putExtra(EXTRA_ALBUM_URL, albumUrl)
                .putExtra(EXTRA_MEDIA_FILTER, mediaFilter)
                .putExtra(EXTRA_INITIAL_POSITION, activeVideoPosition)
                .putExtra(EXTRA_INITIAL_URL, item.url)
                .putExtra(PlayerActivity.EXTRA_MEDIA_URL, activeMediaUrl)
                .putExtra(PlayerActivity.EXTRA_PAGE_URL, item.url)
                .putExtra(PlayerActivity.EXTRA_TITLE, value(item.title).isEmpty() ? albumTitle : item.title)
                .putExtra(VideoDetailActivity.EXTRA_POSTER_URL, item.imageUrl)
                .putExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER, activeReferer)
                .putExtra(PlayerActivity.EXTRA_START_POSITION, start.positionMs)
                .putExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, start.play)
                .putExtra(DockPlayback.EXTRA_CREATOR, isCreatorGallery())
                .putExtra(DockPlayback.EXTRA_VOLUME, player.getVolume())
                .putExtra(DockPlayback.EXTRA_SPEED, player.getPlaybackParameters().speed);
    }

    private void releasePlayer() { detachPlayer(false); }

    private void releaseIdlePlayer() {
        if (idlePlayer != null) idlePlayer.release();
        idlePlayer = null;
    }

    private void detachPlayer(boolean keepEngine) {
        playbackScreen.clear();
        if (!keepEngine) releaseIdlePlayer();
        if (player == null) return;
        communityViews.unbind();
        rememberPlaybackPosition();
        manualVideoFullscreen = sensorVideoFullscreen = videoSizeKnown = false;
        if (!sharedMessageReturnInProgress) PhoneOrientationPolicy.applyBrowsingOrientation(this);
        playbackRecovery.cancel();
        if (videoListener != null) player.removeListener(videoListener);
        videoListener = null;
        ExoPlayer previous = player;
        player = null;
        activeVideoPosition = -1;
        activePageUrl = activeMediaUrl = activeReferer = "";
        if (adapter != null) adapter.clearActiveVideo();
        if (viewerChrome != null) { viewerChrome.updatePlayer(null); viewerChrome.updateOrientation(false, landscapeFullscreen); }
        if (keepEngine) {
            previous.pause();
            previous.stop();
            previous.clearMediaItems();
            idlePlayer = previous;
        } else previous.release();
    }

    private void rememberPlaybackPosition() {
        if (player == null || adapter == null || activeVideoPosition < 0) return;
        NativeContentItem item = adapter.itemAt(activeVideoPosition);
        if (item == null) return;
        long position = Math.max(0L, player.getCurrentPosition());
        long duration = Math.max(0L, player.getDuration());
        boolean ended = player.getPlaybackState() == Player.STATE_ENDED;
        // Creator swipe-back is session-only. It must not add a new watch-history entry.
        if (isCreatorGallery()) {
            if (ended || player.getPlayWhenReady()) pausedVideos.remove(item.url);
            else pausedVideos.add(item.url);
            if (ended || position > 0L || player.getPlaybackState() == Player.STATE_READY)
                playbackPositions.put(item.url, ended ? 0L : position);
        }
        if (!resumeSavedPlayback && !LibraryPlayback.isEromeMedia(item)) return;
        if (resumeSavedPlayback && (ended || position > 0L || player.getPlaybackState() == Player.STATE_READY))
            playbackPositions.put(item.url, ended ? 0L : position);
        if (isProfileViewer() && !profileViewerAccount.equals(ZeroChillSessionStore.currentUserId(this))) return;
        PlaybackHistoryStore.record(this, item, position, duration, ended, isProfileViewer() && LibraryPlayback.isShowsPage(item.url));
    }

    private void openEromeAlbum() {
        String album = EromeRepository.canonicalAlbum(albumUrl);
        if (album.isEmpty()) return;
        NativeContentItem item = new NativeContentItem(
                NativeContentItem.KIND_SERIES,
                albumTitle == null || albumTitle.isEmpty() ? "Erome album" : albumTitle,
                album, "", "", "", "", "Erome album");
        openParent(NativeFeedBrowserActivity.createShowDetails(
                this, item, NativeFeedBrowserActivity.SOURCE_EROME));
    }

    private void requestEromeAlbumContext() {
        if (!enrichEromeAlbum || !EromeRepository.isAlbumUrl(albumUrl)) return;
        enrichEromeAlbum = false;
        int requestGeneration = generation;
        String requestedAlbum = albumUrl;
        pageIo.execute(() -> {
            List<NativeContentItem> result;
            try {
                result = new EromeRepository().fetchAlbum(this, requestedAlbum);
            } catch (Exception ignored) {
                return;
            }
            List<NativeContentItem> album = result;
            runOnUiThread(() -> {
                if (requestGeneration != generation || isFinishing() || isDestroyed() || adapter == null || pager == null) {
                    return;
                }
                NativeContentItem current = adapter.itemAt(pager.getCurrentItem());
                if (current == null) return;
                List<NativeContentItem> ordered = LibraryPlayback.albumContext(current, album);
                preservingPlayback = true;
                preservedUrl = current.url == null ? "" : current.url;
                int index = adapter.spliceContext(ordered, current.url);
                if (index >= 0) {
                    ArrayList<NativeContentItem> visible = new ArrayList<>();
                    for (int i = 0; i < adapter.getItemCount(); i++) visible.add(adapter.itemAt(i));
                    BunkrGallerySessionStore.replace(sessionId, visible, 1, true);
                    if (player != null) activeVideoPosition = index;
                    if (pendingVideoPosition >= 0) pendingVideoPosition = index;
                    if (pager.getCurrentItem() != index) pager.setCurrentItem(index, false);
                    endReached = true;
                } else {
                    preservingPlayback = false;
                }
                updateChrome(pager.getCurrentItem());
                pager.post(() -> preservingPlayback = false);
            });
        });
    }

    private void updateChrome(int position) {
        if (viewerChrome == null) return;
        NativeContentItem item = adapter.itemAt(position);
        viewerChrome.updateMedia(item == null ? "" : item.url, item == null ? albumTitle : item.title,
                item == null ? 0 : position + 1, adapter.getItemCount(), item != null && item.isVideo());
        String name = ""; Runnable open = null;
        if (isProfileViewer() && item != null && !LibraryPlayback.albumOf(item).isEmpty()) {
            name = "View Album";
            open = () -> {
                String album = LibraryPlayback.albumOf(item);
                NativeContentItem parent = new NativeContentItem(NativeContentItem.KIND_SERIES, item.title, album, item.imageUrl, "", "", "", "Erome album");
                openParent(NativeFeedBrowserActivity.createShowDetails(this, parent, NativeFeedBrowserActivity.SOURCE_EROME));
            };
        } else if (EromeRepository.isAlbumUrl(albumUrl) && LibraryPlayback.viewAlbum(adapter.getItemCount())) {
            name = LibraryPlayback.albumAction(adapter.getItemCount());
            open = this::openEromeAlbum;
        } else if (savedFavoriteImage(item) || (item != null && PawchiveRepository.isDirectMedia(item.url)
                && savedCreatorGallery() != null)) {
            ensureCreatorCount();
            name = LibraryPlayback.creatorAction(creatorMediaCount);
            if (!name.isEmpty() && savedCreatorGallery() != null) open = this::openSavedCreatorGallery;
        }
        viewerChrome.setCreatorAction(name, open);
        if (adapter.hasUsableArtwork(position)) viewerChrome.artworkReady();
        refreshCurrentFavorite();
    }

    private void toggleCurrentPlayback() {
        int position = pager.getCurrentItem();
        NativeContentItem item = adapter.itemAt(position);
        if (item == null || !item.isVideo()) return;
        if (player == null || activeVideoPosition != position) onMediaTap(position, item);
        else if (player.getPlaybackState() == Player.STATE_ENDED) { player.seekTo(0); player.play(); }
        else if (player.getPlayWhenReady()) player.pause(); else player.play();
    }

    private void refreshCurrentFavorite() {
        if (isFinishing() || isDestroyed() || viewerChrome == null || adapter == null || pager == null) return;
        NativeContentItem current = adapter.itemAt(pager.getCurrentItem());
        final int request = ++favoriteReadGeneration;
        if (current == null) return;
        mediaIo.execute(() -> {
            boolean saved = false;
            for (FavoriteStore.Item item : FavoriteStore.mediaFavorites(this))
                if (current.url.equals(item.url)) { saved = true; break; }
            final boolean value = saved;
            runOnUiThread(() -> {
                if (request == favoriteReadGeneration && !isFinishing() && !isDestroyed()
                        && adapter.itemAt(pager.getCurrentItem()) == current) viewerChrome.updateFavorite(value);
            });
        });
    }

    private void toggleCurrentFavorite() {
        if (isFinishing() || isDestroyed() || adapter == null || pager == null) return;
        NativeContentItem current = adapter.itemAt(pager.getCurrentItem());
        if (current == null) return;
        mediaIo.execute(() -> {
            synchronized (favoriteWriteLock) {
                BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(sessionId);
                LibrarySaveActions.changeMediaFavorite(this, collectionMedia(current), null,
                        snapshot == null ? value(creatorQuery) : snapshot.creatorQuery,
                        () -> { if (!isFinishing() && !isDestroyed()) refreshCurrentFavorite(); });
            }
        });
    }

    private void toggleChrome() {
        setChromeVisible(!chromeVisible);
    }

    private void setChromeVisible(boolean visible) {
        if (returningToGallery) return;
        chromeVisible = visible;
        if (viewerChrome != null) viewerChrome.setVisible(visible && !sharedElementPending);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyViewerOrientation(newConfig.orientation);
    }

    private void applyViewerOrientation(int orientation) {
        boolean landscape = orientation == Configuration.ORIENTATION_LANDSCAPE;
        if (adapter != null) adapter.setVideoFullscreen(landscape);
        if (viewerChrome == null) {
            setSystemBars(true);
            return;
        }
        if (landscape && !landscapeFullscreen) {
            landscapeFullscreen = true;
            restoreChromeAfterLandscape = chromeVisible;
            if (chromeVisible) setChromeVisible(false);
        } else if (!landscape && landscapeFullscreen) {
            landscapeFullscreen = false;
            if (restoreChromeAfterLandscape) setChromeVisible(true);
            restoreChromeAfterLandscape = false;
        }
        viewerChrome.updateOrientation(videoSizeKnown && !portraitVideo, landscape);
        setSystemBars(true);
    }

    private void setSystemBars(boolean fullscreen) {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller == null) return;
            int types = WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars();
            if (fullscreen) {
                controller.hide(types);
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                );
            } else {
                controller.show(types);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(fullscreen
                    ? View.SYSTEM_UI_FLAG_FULLSCREEN |
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    : View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }

    private void showMenu(View anchor) {
        int position = pager.getCurrentItem();
        NativeContentItem current = adapter.itemAt(position);
        if (current == null) return;
        ArrayList<VideoActionSheet.Action> actions = new ArrayList<>();
        actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_add, "Save to collections", "",
                () -> saveToCollections(current)));
        if (savedFavoriteImage(current)) {
            if (savedCreatorGallery() != null)
                actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_gallery, "Open gallery", "",
                        this::openSavedCreatorGallery));
            actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_delete, "Remove from favorites", "", () -> {
                LibrarySaveActions.changeMediaFavorite(this, current, false, "", null);
                finish();
            }));
        } else {
            actions.add(VideoActionSheet.action(R.drawable.ic_action_download, "Download", "",
                    () -> downloadGalleryItem(position, current)));
            if (current.isVideo() && player != null) {
                if (PlaybackQuality.offersChoice(player)) actions.add(PlaybackQuality.action(this));
                actions.add(VideoActionSheet.action(R.drawable.ic_more_settings, "Playback options", "", () -> {
                    setChromeVisible(false);
                    adapter.showVideoControls(position);
                }));
            }
            if (isProfileViewer() && current.isVideo()) {
                actions.add(VideoActionSheet.action(R.drawable.ic_player_play, "Open original player", "", () -> {
                    long at = player == null ? playbackPositions.getOrDefault(current.url, 0L) : player.getCurrentPosition();
                    LibraryPlayback.openSaved(this, current, at, true);
                }));
            }
            actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_view, "Open item page", "", () -> {
                String destination = PawchiveRepository.pageUrl(current);
                GalleryDiagnostics.navigation(current, false, destination);
                openPage(destination);
            }));
            boolean creatorGallery = isCreatorGallery();
            String parent = PawchiveRepository.isProfile(fapelloProfileUrl) ? fapelloProfileUrl : albumUrl;
            String destination = creatorGallery ? creatorPageDestination(current, parent) : parent;
            if (!destination.isEmpty()) {
                actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_gallery,
                        creatorGallery ? "Open creator page" : "Open album page", "", () -> {
                            GalleryDiagnostics.navigation(current, creatorGallery, destination);
                            openPage(destination);
                        }));
            }
        }
        showMediaActions(position, current, actions.toArray(new VideoActionSheet.Action[0]));
    }

    private void saveToCollections(NativeContentItem item) {
        BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(sessionId);
        MediaCollectionPicker.show(this, collectionMedia(item), snapshot == null ? value(creatorQuery) : snapshot.creatorQuery,
                this::refreshCurrentFavorite);
    }

    private NativeContentItem collectionMedia(NativeContentItem item) {
        String key = value(getIntent().getStringExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_GALLERY_CACHE_KEY));
        return item != null && isCreatorGallery() && !key.startsWith("merged:")
                ? item.withOriginCreatorProfile(CollectionOrigin.profile(fapelloProfileUrl)) : item;
    }

    private void showMediaActions(int position, NativeContentItem item, VideoActionSheet.Action... actions) {
        if (mediaContextMenu != null) mediaContextMenu.dismissFromHost();
        SharedContentReference reference = SharedContentReference.fromItem(item);
        // A profile queue can contain media with no public source reference.
        NativeContentItem shareable = isProfileViewer() && reference == null ? null : item;
        String media = adapter.resolvedUrl(position);
        String referer = item.isVideo() ? videoReferers.getOrDefault(item.url, item.url)
                : GalleryMediaDownloader.imageReferer(item);
        CrazyShitRepository.StreamInfo stream = media.isEmpty() ? null
                : new CrazyShitRepository.StreamInfo(media, item.url, item.title, referer);
        ShitTokShareSheet sheet = ShitTokShareSheet.open(this, shareable, stream, reference,
                VideoActionSheet.section("GALLERY", actions));
        if (sheet == null) return;
        mediaContextMenu = sheet;
        if (viewerChrome != null) viewerChrome.setMenuOpen(true);
        sheet.setOnDismissListener(dialog -> {
            if (mediaContextMenu != sheet) return;
            mediaContextMenu = null;
            if (viewerChrome != null) viewerChrome.setMenuOpen(false);
        });
    }

    private boolean savedFavoriteImage(NativeContentItem item) {
        return item != null && item.isImage()
                && getIntent().getBooleanExtra(SavedGalleryMedia.EXTRA_FAVORITE, false);
    }

    private Intent savedCreatorGallery() {
        Intent gallery = getIntent().getParcelableExtra(SavedGalleryMedia.EXTRA_CREATOR_GALLERY);
        return gallery != null && gallery.getComponent() != null
                && NativeFeedBrowserActivity.class.getName().equals(gallery.getComponent().getClassName())
                ? gallery : null;
    }

    private void ensureCreatorCount() {
        if (creatorMediaCount != -2) return;
        Intent gallery = savedCreatorGallery();
        creatorMediaCount = -1;
        if (gallery == null) return;
        int requestGeneration = generation;
        pageIo.execute(() -> {
            int count = LibraryPlayback.cachedGalleryCount(this, gallery);
            runOnUiThread(() -> {
                if (requestGeneration != generation || isFinishing() || isDestroyed() || pager == null) return;
                creatorMediaCount = count;
                updateChrome(pager.getCurrentItem());
            });
        });
    }

    private void openParent(Intent intent) {
        if (intent == null || contextNavigationOpen) return;
        contextNavigationOpen = true;
        interruptedPlayback = currentPlaybackStart();
        startActivity(intent);
    }

    private void openSavedCreatorGallery() {
        Intent gallery = savedCreatorGallery();
        if (gallery != null) openParent(new Intent(gallery));
    }

    private void showMediaContextMenu(int position, NativeContentItem item) {
        mediaIo.execute(() -> {
            boolean selected = FavoriteStore.mediaFavorites(this).stream().anyMatch(saved -> saved.url.equals(item.url));
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !recoveryResumed || pager.getCurrentItem() != position
                        || adapter.itemAt(position) != item) return;
                if (getSharedPreferences("app_prefs", MODE_PRIVATE).getBoolean("haptics_enabled", true))
                    pager.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                showMediaActions(position, item,
                        VideoActionSheet.action(R.drawable.ic_player_play, "Open", "", () -> onMediaTap(position, item)),
                        VideoActionSheet.action(selected ? R.drawable.ic_action_heart_filled : R.drawable.ic_action_heart_outline,
                                selected ? "Unfavorite" : "Favorite", "", () -> mediaIo.execute(() -> {
                                    BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(sessionId);
                                    LibrarySaveActions.changeMediaFavorite(this, collectionMedia(item), !selected,
                                            snapshot == null ? value(creatorQuery) : snapshot.creatorQuery,
                                            this::refreshCurrentFavorite);
                                })),
                        VideoActionSheet.action(R.drawable.ic_action_download, "Download", "",
                                () -> downloadGalleryItem(position, item)),
                        VideoActionSheet.action(android.R.drawable.ic_menu_add, "Save to collections", "",
                                () -> saveToCollections(item)));
            });
        });
    }

    private void downloadGalleryItem(int position, NativeContentItem item) {
        if (item == null) return;
        String resolvedUrl = adapter.resolvedUrl(position);
        String referer = item.isVideo()
                ? videoReferers.getOrDefault(item.url, item.url)
                : "";
        GalleryMediaDownloader.download(
                this,
                mediaIo,
                item,
                resolvedUrl,
                referer,
                (mediaUrl, requestReferer) -> {
                    if (!item.isImage()) return;
                    adapter.setResolvedUrl(position, mediaUrl);
                    BunkrGallerySessionStore.setResolvedUrl(
                            sessionId,
                            item.url,
                            mediaUrl
                    );
                }
        );
    }

    private void downloadVideoItem(int position, NativeContentItem item) {
        downloadGalleryItem(position, item);
    }

    private void downloadCurrentVideo() {
        int position = pager.getCurrentItem();
        NativeContentItem item = adapter.itemAt(position);
        if (item == null || !item.isVideo()) {
            ZeroChillToast.makeText(this, "This item is not a video.", ZeroChillToast.LENGTH_SHORT).show();
            return;
        }
        downloadVideoItem(position, item);
    }

    /** Mixed creator galleries use a search URL as their parent, not the selected creator's page. */
    static String creatorPageDestination(NativeContentItem item, String parentDestination) {
        if (item == null) return "";
        String profile = item.uploader.trim();
        // OnlyHaven's repository stores the verified creator page in uploader, not the
        // gallery's search URL. Never substitute another provider when that page is missing.
        if (OnlyHavenRepository.isOnlyHavenUrl(profile) || OnlyHavenRepository.isOnlyHavenUrl(item.url)) {
            if (OnlyHavenRepository.isOnlyHavenUrl(profile) && isWebPage(profile)
                    && !profile.equals(item.url) && !profile.equals(item.imageUrl)
                    && !OnlyHavenRepository.isDirectImageUrl(profile)) return profile;
            return "";
        }
        if (FapelloRepository.isFapelloUrl(item.url) && FapelloRepository.isModelUrl(profile)
                && isWebPage(profile)) return profile;
        if (PawchiveRepository.isDirectMedia(item.url) && PawchiveRepository.isProfile(profile)
                && isWebPage(profile)) return profile;
        if (WikiFeetRepository.isXItem(item) && WikiFeetRepository.isXProfileUrl(profile)
                && isWebPage(profile)) return profile;
        // Keep existing album/search navigation for sources without a known item-level profile.
        return parentDestination == null ? "" : parentDestination.trim();
    }

    private static boolean isWebPage(String url) {
        try {
            java.net.URI uri = java.net.URI.create(url);
            return uri.getHost() != null && ("https".equalsIgnoreCase(uri.getScheme())
                    || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException ignored) { return false; }
    }

    private void openPage(String url) {
        if (url == null || url.isEmpty()) return;
        Intent intent = new Intent(this, WebFallbackActivity.class);
        intent.putExtra(WebFallbackActivity.EXTRA_URL, url);
        startActivity(intent);
    }

    private boolean restorePlaybackOnResume() {
        return resumeSavedPlayback || isCreatorGallery() || DockPlayback.isGallery(getIntent());
    }

    private boolean isProfileViewer() { return !profileViewerAccount.isEmpty(); }

    private boolean isCreatorGallery() {
        return creatorQuery != null && !creatorQuery.isEmpty();
    }

    private ArrayList<NativeContentItem> filterMedia(List<NativeContentItem> items) {
        ArrayList<NativeContentItem> filtered = new ArrayList<>();
        if (items == null) return filtered;
        for (NativeContentItem item : items) {
            if (item == null || WikiFeetRepository.isRetiredItem(item)) continue;
            if (item.isImage() && omittedBlackImages.contains(item.url)) continue;
            if (FILTER_PICTURES.equals(mediaFilter) && !item.isImage()) continue;
            if (FILTER_VIDEOS.equals(mediaFilter) && !item.isVideo()) continue;
            filtered.add(item);
        }
        return filtered;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isProfileViewer() && !profileViewerAccount.equals(ZeroChillSessionStore.currentUserId(this))) { finish(); return; }
        recoveryResumed = true;
        communityViews.setForeground(true);
        if (adapter != null) adapter.setViewerActive(hasWindowFocus());
        contextNavigationOpen = false;
        if (viewerChrome != null) { viewerChrome.setVisible(chromeVisible && !sharedElementPending); refreshCurrentFavorite(); }
        if (videoOrientationListener != null) videoOrientationListener.enable();
        PlaybackStart interrupted = interruptedPlayback;
        interruptedPlayback = null;
        if (interrupted != null) {
            int position = selectedVideoPosition(interrupted.url);
            if (position >= 0) {
                requestedStart = interrupted;
                playVideo(position, adapter.itemAt(position));
            }
        }
    }

    private int selectedVideoPosition(String url) {
        if (pager == null || adapter == null) return -1;
        int position = pager.getCurrentItem();
        NativeContentItem item = adapter.itemAt(position);
        return item != null && item.isVideo() && item.url.equals(url) ? position : -1;
    }

    private PlaybackStart currentPlaybackStart() {
        if (adapter == null || player == null) return null;
        NativeContentItem item = adapter.itemAt(activeVideoPosition);
        if (item == null) return null;
        boolean ended = player.getPlaybackState() == Player.STATE_ENDED;
        return new PlaybackStart(item.url, ended ? 0L : Math.max(0L, player.getCurrentPosition()),
                !ended && player.getPlayWhenReady());
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("session", sessionId);
        if (pager != null && adapter != null) {
            int index = pager.getCurrentItem();
            NativeContentItem item = adapter.itemAt(index);
            state.putInt("current_position", index);
            state.putString("current_url", item == null ? initialUrl : item.url);
            if (restorePlaybackOnResume() && item != null && item.isVideo()) {
                PlaybackStart start = currentPlaybackStart();
                if (start == null) start = interruptedPlayback;
                if (start == null) start = startForVideo(item.url);
                if (start.url.equals(item.url)) {
                    state.putLong("playback_start_ms", start.positionMs);
                    state.putBoolean("playback_start_playing", start.play);
                }
            }
        }
        if (isProfileViewer()) {
            BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(sessionId);
            if (snapshot != null) {
                long[] positions = new long[snapshot.items.size()];
                for (int i = 0; i < positions.length; i++) positions[i] = playbackPositions.getOrDefault(snapshot.items.get(i).url, 0L);
                state.putLongArray(ProfileMediaViewer.POSITIONS, positions);
            }
        } else BunkrGallerySessionStore.persist(this, sessionId);
        super.onSaveInstanceState(state);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (adapter != null) adapter.setViewerActive(hasFocus && recoveryResumed);
    }

    @Override
    protected void onPause() {
        communityViews.setForeground(false);
        favoriteReadGeneration++;
        if (viewerChrome != null && !sharedMessageReturnInProgress) viewerChrome.setVisible(false);
        if (mediaContextMenu != null) mediaContextMenu.dismiss();
        if (videoOrientationListener != null) videoOrientationListener.disable();
        recoveryResumed = false;
        videoSelectedAt = 0L;
        if (adapter != null) adapter.setViewerActive(false);
        if (restorePlaybackOnResume() && interruptedPlayback == null) {
            interruptedPlayback = currentPlaybackStart();
            if (interruptedPlayback == null && pendingVideoPosition >= 0) {
                NativeContentItem pending = adapter.itemAt(pendingVideoPosition);
                if (pending != null) interruptedPlayback = startForVideo(pending.url);
            }
        }
        if (restorePlaybackOnResume() && pendingVideoPosition >= 0) {
            adapter.setLoading(pendingVideoPosition, false);
            pendingVideoPosition = -1;
        }
        if (!isProfileViewer()) BunkrGallerySessionStore.persist(this, sessionId);
        if (!sharedMessageReturnInProgress) releasePlayer();
        super.onPause();
    }

    @Override
    protected void onStop() {
        if (sharedMessageReturnInProgress) releasePlayer();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (pager != null) pager.removeCallbacks(retryFilteredPage);
        if (viewerChrome != null) viewerChrome.dispose();
        if (videoOrientationListener != null) videoOrientationListener.disable();
        generation++;
        if (adapter != null) adapter.stopReveals();
        releasePlayer();
        pageIo.shutdownNow();
        mediaIo.shutdownNow();
        warmIo.shutdownNow();
        if (isCreatorGallery()) BunkrGallerySessionStore.unpin(sessionId);
        if (isProfileViewer() && isFinishing()) BunkrGallerySessionStore.discardProfile(sessionId);
        super.onDestroy();
    }

    private TextView action(String label, int size) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextColor(Color.WHITE);
        view.setTextSize(size);
        view.setGravity(Gravity.CENTER);
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    private boolean isOnlyHavenDirectImage(NativeContentItem item) {
        return item != null && item.isImage() &&
                OnlyHavenRepository.isOnlyHavenUrl(item.url) &&
                OnlyHavenRepository.isDirectImageUrl(item.url);
    }

    private boolean isOnlyHavenDirectVideo(NativeContentItem item) {
        if (item == null || !item.isVideo()) return false;
        boolean onlyHaven = OnlyHavenRepository.isOnlyHavenUrl(item.uploader) ||
                value(item.description).toLowerCase(java.util.Locale.US).contains("onlyhaven");
        if (!onlyHaven) return false;
        String lower = value(item.url).toLowerCase(java.util.Locale.US);
        return lower.matches(".*\\.(?:mp4|m3u8|mpd|webm|m4v)(?:\\?.*)?$");
    }

    private static String value(String value) {
        return value == null ? "" : value.trim();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
