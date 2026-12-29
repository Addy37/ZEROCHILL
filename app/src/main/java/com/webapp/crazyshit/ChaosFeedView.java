package com.webapp.crazyshit;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.SystemClock;
import android.os.Build;
import android.view.TextureView;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Trace;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.widget.TextViewCompat;
import androidx.core.view.ViewCompat;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;

import org.json.JSONArray;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-height random video feed used by the Chaos tab.
 * Swipe manually at any time. Automatic progression is an optional session control.
 */
@UnstableApi
public final class ChaosFeedView extends FrameLayout {
    private final SharedPreferences.OnSharedPreferenceChangeListener appearanceListener =
            (preferences, key) -> {
                if (AppearanceTheme.KEY_ACCENT.equals(key)) post(this::refreshVisibleAppearance);
            };

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AppearanceTheme.prefs(getContext()).registerOnSharedPreferenceChangeListener(appearanceListener);
        refreshVisibleAppearance();
    }

    @Override protected void onDetachedFromWindow() {
        AppearanceTheme.prefs(getContext()).unregisterOnSharedPreferenceChangeListener(appearanceListener);
        if (galleryReturnWatch != null || creatorSwipeSourceSnapshot != null
                || galleryOpeningToken != null || creatorGalleryHandoff)
            resetCreatorSwipePreview(true);
        super.onDetachedFromWindow();
    }

    private void refreshVisibleAppearance() {
        RecyclerView recycler = pagerRecycler();
        if (recycler == null) return;
        for (int i = 0; i < recycler.getChildCount(); i++) {
            RecyclerView.ViewHolder raw = recycler.getChildViewHolder(recycler.getChildAt(i));
            if (raw instanceof ChaosHolder) ((ChaosHolder) raw).refreshVisualTheme();
        }
    }
    @Override public void onDescendantInvalidated(View child, View target) {
        super.onDescendantInvalidated(child, target);
        if (child == pager) {
            for (int i = 0; i < getChildCount(); i++) {
                if (getChildAt(i) instanceof ShitTokFocusControls) {
                    ((ShitTokFocusControls) getChildAt(i)).invalidateBackdrop();
                }
            }
        }
    }

    public interface Host {
        void openDetails(NativeContentItem item);

        default void onClearDisplayChanged(boolean clear) {
        }

        default void onSourceSelectorVisibilityChanged(boolean visible) {
        }

        default void onTemporaryPinchChanged(boolean pinching) {
        }

        default void onVerticalPageChanged(int direction, boolean atTop, boolean userDriven) {
        }
    }

    /** A legible accent border on the dark fullscreen pill, for every appearance preset. */
    static int fullscreenStrokeColor(int accent) {
        return Color.argb(190, Color.red(accent), Color.green(accent), Color.blue(accent));
    }

    private static final String PREFS = "chaos_feed";
    private static final String KEY_RECENT = "recent_urls";
    private static final String KEY_HIDDEN = "hidden_urls";
    private static final String KEY_MUTED = "muted";
    private static final String KEY_AUTO_SCROLL = "auto_scroll";
    private static final int MAX_RECENT = 500;
    private static final int MAX_HIDDEN = 600;
    private static final int LOAD_AHEAD_AT = 5;
    private static final long UNSEEN_EXPLORATION_MS = 3_800L;
    private static final int MAX_HISTORY_FALLBACK = 16;
    private final ShitTokRunwayPolicy runway = new ShitTokRunwayPolicy();
    private long belowRunwayAt, belowRunwayMs;
    private int physicalTailHits;
    private int modeTailHits, modeMinRunway = Integer.MAX_VALUE, modeRefills, modeDryRefills;
    private long modeBelowAt, modeBelowMs;
    private long admissionApplyCount, admissionApplyTotalMs, admissionApplyMaxMs;
    private final long initializedAt = android.os.SystemClock.elapsedRealtime();
    private boolean firstCandidate, firstAdmitted;
    private volatile int activeAdmissions, inventoryCandidateCount;
    private final java.util.concurrent.atomic.AtomicInteger inventoryResolutions = new java.util.concurrent.atomic.AtomicInteger();
    // Legacy cache misses and admission share URL-resolution capacity. Selected work stays immediate.
    private final java.util.concurrent.Semaphore inventoryResolutionSlots = new java.util.concurrent.Semaphore(3, true);
    private final Runnable recoveryRunnable = () -> { consecutiveDryLoads = 0; requestContinuity(); };
    private static final int MAX_QUEUED_AHEAD = 24;
    private static final int MAX_ADMISSION_CANDIDATES = 48;
    private static final int MAX_STREAM_CACHE = 32;
    private static final long RECENT_SAVE_DELAY_MS = 750L;
    private static final long STREAM_RETRY_DELAY_MS = 450L;
    private static final long FAILED_CLIP_SKIP_DELAY_MS = 1200L;
    private static final long GALLERY_RETURN_OFFSET_GRACE_MS = 120L;
    private static final long GALLERY_RETURN_TIMEOUT_MS = 1_000L;
    private static final long SWIPE_PREPARE_IDLE_DELAY_MS = 60L;
    private static final long SWIPE_PREPARE_STAGGER_MS = 120L;
    private static final String SITE = "https://crazyshit.com/";
    private static final ExecutorService RECENT_PERSIST_IO = Executors.newSingleThreadExecutor();

    private final Activity activity;
    private final boolean sourceRequestsEnabled;
    private final Host host;
    private final CrazyShitRepository repository = new CrazyShitRepository();
    private final ExecutorService io = Executors.newFixedThreadPool(6);
    private final ArrayList<NativeContentItem> items = new ArrayList<>();
    private final Set<String> sessionUrls = new HashSet<>();
    private final LinkedHashSet<String> sessionIdentities = new LinkedHashSet<>();
    private final ShitTokSeenStore seenStore;
    private final java.util.concurrent.atomic.AtomicInteger rawCandidates = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger duplicateRejected = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger seenRejected = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger likedRejected = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger likedLookupFailures = new java.util.concurrent.atomic.AtomicInteger();
    private int refillCount, dryRefillCount, lateLikedSelections, minimumRunway = Integer.MAX_VALUE;
    private long refillTotalMs, refillMaxMs;
    private final Deque<String> recentUrls = new ArrayDeque<>();
    private final Set<String> recentSet = new HashSet<>();
    private final LinkedHashSet<String> hiddenUrls = new LinkedHashSet<>();
    private final Set<String> blockedCreatorKeys = new HashSet<>();
    private final Map<String, CrazyShitRepository.StreamInfo> streamCache =
            new LinkedHashMap<String, CrazyShitRepository.StreamInfo>(MAX_STREAM_CACHE, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<String, CrazyShitRepository.StreamInfo> eldest
                ) {
                    return size() > MAX_STREAM_CACHE;
                }
            };
    private final ShitTokCreatorMetadataLoader creatorMetadata;
    private final Map<String, Boolean> creatorFavoriteCache = new HashMap<>();
    private final Set<String> resolving = new HashSet<>();
    private final Map<String, PlaybackRetry> playbackRetries = new HashMap<>();

    private static final class PlaybackRetry {
        volatile boolean cancelled;
    }

    private void cancelPlaybackRetry(String url) {
        PlaybackRetry retry = playbackRetries.remove(url);
        if (retry != null) {
            retry.cancelled = true;
            resolving.remove(url);
        }
    }

    private void clearResolutions() {
        swipeOrigin = -1;
        recentSwipeAt = 0L;
        playbackOwner.endSwipePreparation();
        cancelSwipePlayerMaintenance();
        for (PlaybackRetry retry : playbackRetries.values()) retry.cancelled = true;
        playbackRetries.clear();
        resolving.clear();
    }
    private final Set<String> unplayable = new HashSet<>();
    private final Set<String> resolveRetried = new HashSet<>();
    private final Set<ChaosHolder> playerHolders =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private ShitTokPlaybackOwner playbackOwner;
    private final ShitTokSwipeDiagnostics swipeDiagnostics = new ShitTokSwipeDiagnostics();
    private final ShitTokFrameDiagnostics frameDiagnostics = new ShitTokFrameDiagnostics();
    private final Deque<Runnable> deferredUiApplies = new ArrayDeque<>();
    private volatile int feedGeneration;
    private int plannedPosition = -1;
    private String plannedUrl = "";
    private final Deque<Integer> pendingWarmPreparePositions = new ArrayDeque<>();
    private final Random random = new Random();
    private final ShitTokWarmCategoryCache warmCategories = new ShitTokWarmCategoryCache();
    private final ShitTokCategoryReturnCache returnCategories = new ShitTokCategoryReturnCache();
    private final ShitTokFeedSessionStore feedSessions = new ShitTokFeedSessionStore();
    private final Map<String, CreatorGallerySpec> followingCreators = new java.util.concurrent.ConcurrentHashMap<>();
    private final ArrayList<NativeContentItem> followingReady = new ArrayList<>();
    private final LinkedHashSet<String> followingVisited = new LinkedHashSet<>();
    private boolean followingOrderPending;
    private Set<String> followingFavoriteNames = Collections.emptySet();
    private volatile FollowingInventory followingInventory;
    private FollowingInventory.State followingState = FollowingInventory.State.MORE;
    private boolean followingFetching;
    private long followingRetryAfter;
    private String timedSelectionUrl = "";
    private long timedSelectionAt;
    private void clearVerticalFrameTiming() {
        swipeDiagnostics.cancel();
        timedSelectionUrl = "";
        timedSelectionAt = 0L;
    }
    private long visibleFeedAt;
    private boolean visibleFeedWasWarm;
    private int followingRepeatCount, followingEmittedCount;
    private long lastRunwayDiagnostic;
    private final LinkedHashMap<String, Integer> followingDistribution = new LinkedHashMap<>();
    private final ChaosSourceMixer sourceMixer = new ChaosSourceMixer(repository, random);
    private final Deque<NativeContentItem> orientationPending = new ArrayDeque<>();
    private ShitTokOrientationAdmission orientationAdmission;
    private boolean refillDeferred;
    private volatile boolean verifiedQueueEmpty = true;
    private volatile boolean orientationWorkAllowed = true;
    // Main-thread queue/cache snapshot consumed by the bounded admission worker.
    private volatile boolean continuityWorkNeeded = true;
    private volatile boolean forwardSwipeIntent;
    private float continuityTouchX, continuityTouchY;
    private boolean continuityTouchTracking;
    private ChaosHolder horizontalTouchHolder, seekTouchHolder;
    private final Runnable continuityRunnable = this::maintainContinuity;
    private final ShitTokAspectPriority aspectPriority = new ShitTokAspectPriority();
    private final ShitTokSessionResume sessionResume = new ShitTokSessionResume();

    private ViewPager2 pager;
    private ChaosAdapter adapter;
    private TextView empty;
    private ProgressBar initialProgress;
    private ShitTokCreatorSwipePreview creatorSwipePreview;
    private ImageView creatorSwipeSourceSnapshot;
    private boolean creatorGalleryHandoff;
    private String galleryOpeningToken;
    private String galleryReturnUrl;
    private String galleryPreviewClip;
    private CreatorGallerySpec galleryPreviewSpec;
    private ShitTokCreatorGalleryPreloader.Preview preparedGallery;
    private java.util.concurrent.Future<?> galleryPreviewJob;
    private int galleryPreviewGeneration;
    private final Runnable loadGalleryPreview = this::loadSelectedGalleryPreview;
    private GalleryReturnWatch galleryReturnWatch;
    private Rect capturedGalleryVideoBounds, capturedGalleryMediaBounds;
    private int capturedGalleryWidth, capturedGalleryHeight;
    private InlineCommentsDialog commentsDialog;
    private ShitTokShareSheet shareSheet;
    private AlertDialog actionDialog;
    private final PlayerSaveMenu saveMenu = new PlayerSaveMenu();
    private volatile boolean active;
    private volatile boolean hostResumed = true;
    private boolean poolLoading;
    private boolean initialUiDrawn;
    private volatile InventoryBatch inventoryBatch;
    private static final class InventoryBatch {
        volatile boolean cancelled;
        volatile java.util.concurrent.Future<?> harvest;
        void cancel() { cancelled = true; if (harvest != null) harvest.cancel(true); }
    }
    private void cancelInventoryBatch() {
        if (inventoryBatch != null) inventoryBatch.cancel();
        for (NativeContentItem item : orientationAdmission.cancelPending()) {
            if (queuePreference == ContentPreference.FOLLOWING && followingCreators.containsKey(item.url)) {
                if (!followingReady.contains(item)) followingReady.add(item);
            } else sourceMixer.abandon(item);
        }
        inventoryBatch = null;
        activeAdmissions = inventoryCandidateCount = 0;
        poolLoading = false;
    }
    private volatile boolean closed;
    private boolean autoAdvancePending;
    private boolean autoScrollEnabled;
    private int playbackVisit;
    private boolean replaySelectedOnSettle;
    private int autoAdvanceIssuedFrom = -1;
    private int autoAdvanceGeneration;
    private boolean chaosMuted;
    private volatile boolean searchCoverActive;
    private boolean manualFullscreen;
    private boolean landscapeFullscreenDismissed;
    private boolean clearDisplay;
    private ChaosHolder pinchingHolder;
    private int autoAdvanceFrom = -1;
    private int consecutiveDryLoads;
    private volatile int selectedPosition;
    private String selectedUrl = "";
    private int queueUpdateDepth;
    private String queueSelectedUrl = "";
    private int queueSelectedPosition;
    private boolean queueChanged, queueLayoutPending, syncingQueuePager;
    private volatile boolean userPaging;
    private boolean userDragInProgress;
    private boolean settledSelectionPending;
    private int maintenancePosition = -1;
    private boolean maintenanceResolveIssued;
    private boolean maintenanceScheduled;
    private int warmQueueDiscarded;
    private int recentSwipeDirection = 1;
    private long recentSwipeAt;
    private int swipeOrigin = -1;
    private final Runnable saveRecentRunnable = this::saveRecentNow;
    private final Runnable playerPrepareMaintenanceRunnable = this::runDeferredPrepareMaintenance;


    public ChaosFeedView(Activity activity, Host host) {
        this(activity, host, true);
    }

    ChaosFeedView(Activity activity, Host host, boolean sourceRequestsEnabled) {
        super(activity);
        this.sourceRequestsEnabled = sourceRequestsEnabled;
        this.activity = activity;
        this.host = host;
        android.os.Handler metadataUi = new android.os.Handler(android.os.Looper.getMainLooper());
        creatorMetadata = new ShitTokCreatorMetadataLoader(activity.getApplicationContext(),
                task -> metadataUi.post(task), this::onCreatorMetadataReady);
        setBackgroundColor(Color.BLACK);
        seenStore = ShitTokSeenStore.get(activity);
        loadRecent();
        loadHidden();
        reloadBlockedCreatorKeys();
        ContentPreference.prefs(activity).registerOnSharedPreferenceChangeListener(preferenceListener);
        GalleryIndexWorker.preferences(activity).registerOnSharedPreferenceChangeListener(followingIndexListener);
        postDelayed(sourceRecoveryTick, 2_000L);
        chaosMuted = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_MUTED, false);
        autoScrollEnabled = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_AUTO_SCROLL, false);
        playbackOwner = new ShitTokPlaybackOwner(activity.getApplicationContext(), new ShitTokPlaybackOwner.Callbacks() {
            @Override public void onLeaseChanged(String url) {
                if (closed || isPaging()) return;
                if (pendingCategoryActivation) {
                    // No pending tab may bind/play a surface before handoff.
                    // A newly acquired selected lease can start silent buffering.
                    if (url.equals(pendingCategoryReturnUrl)) post(ChaosFeedView.this::prebufferReturningCategory);
                    return;
                }
                for (ChaosHolder holder : new ArrayList<>(playerHolders)) {
                    if (holder.item != null && url.equals(holder.item.url) && holderAt(holder.boundPosition) == holder) holder.attachLease();
                }
                int position = indexOfUrl(url);
                if (position >= 0) prepareVisible(position);
            }
            @Override public void onLeaseRetired(String url) {
                cancelPlaybackRetry(url);
                for (ChaosHolder holder : new ArrayList<>(playerHolders)) {
                    if (holder.item != null && url.equals(holder.item.url)) holder.detachLease();
                }
            }
        });
        playbackOwner.setContinuityFailureListener(url -> {
            if (closed || indexOfUrl(url) <= selectedPosition) return;
            if (unplayable.add(url)) consecutiveDryLoads++;
            requestContinuity();
        });
        playbackOwner.setSpeculationListener(allowed -> {
            orientationWorkAllowed = allowed;
            if (closed) return;
            sourceMixer.setPlaybackProtected(playbackOwner.isStarvationProtected());
            if (!allowed) {
                resetPreferencePreparationHealth();
                cancelSwipePlayerMaintenance();
            } else if (!isPaging()) {
                scheduleSwipePlayerMaintenance(selectedPosition);
                if (refillDeferred || !orientationPending.isEmpty()
                        || sourceMixer.hasPreference(ShitTokContentPreference.get(activity))) loadMorePool();
            }
            requestContinuity();
        });
        playbackOwner.setFirstFrameListener(() -> {
            sourceMixer.onFirstFrame();
            post(this::requestPreferenceCandidates);
        });
        ShitTokSourceMode initialSources = ShitTokSourceMode.get(activity);
        ContentPreference initialPreference = ShitTokContentPreference.get(activity);
        sourceMixer.preferencePreparation.select(initialSources.key(initialPreference));
        ShitTokPoolDiagnostics.beginMode(initialSources, initialPreference);
        orientationAdmission = new ShitTokOrientationAdmission(activity.getApplicationContext());
        orientationAdmission.setCreatorFocused(creatorInventory());
        orientationAdmission.setFollowing(initialPreference == ContentPreference.FOLLOWING);
        orientationAdmission.setLandscapeAllowed(
                allowsLandscape(ShitTokContentPreference.get(activity)));
        buildUi();
        ShitTokPoolDiagnostics.record("feedInit", "at=" + initializedAt);
        initialUiDrawn = !sourceRequestsEnabled;
        if (sourceRequestsEnabled) getViewTreeObserver().addOnDrawListener(new android.view.ViewTreeObserver.OnDrawListener() {
            @Override public void onDraw() {
                if (initialUiDrawn) return;
                initialUiDrawn = true;
                AppPerformance.startup("feed_draw");
                post(() -> {
                    if (getViewTreeObserver().isAlive()) getViewTreeObserver().removeOnDrawListener(this);
                    if (!closed) loadMorePool();
                });
            }
        });
    }

    private void buildUi() {
        pager = new ViewPager2(activity);
        pager.setOrientation(ViewPager2.ORIENTATION_VERTICAL);
        // Let outgoing/incoming pages draw beneath the pinned header without resizing
        // the paging viewport or touching media fitting and playback ownership.
        setClipChildren(false);
        pager.setClipChildren(false);
        pager.setClipToPadding(false);
        pager.setOffscreenPageLimit(1);
        adapter = new ChaosAdapter();
        pager.setAdapter(adapter);
        addView(pager, new FrameLayout.LayoutParams(-1, -1));

        RecyclerView rv = pagerRecycler();
        if (rv != null) {
            rv.setItemViewCacheSize(3);
            rv.setClipChildren(false);
            rv.setClipToPadding(false);
        }

        initialProgress = new ZeroChillProgressBar(activity);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(dp(48), dp(48));
        pp.gravity = Gravity.CENTER;
        addView(initialProgress, pp);

        empty = new TextView(activity);
        empty.setTextColor(Color.rgb(205, 205, 212));
        empty.setTextSize(15);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(30), dp(30), dp(30), dp(30));
        empty.setText("Loading ShitTok…");
        empty.setVisibility(View.GONE);
        empty.setOnClickListener(v -> {
            if (queuePreference != ContentPreference.FOLLOWING) return;
            if (followingState == FollowingInventory.State.MORE) {
                followingRetryAfter = 0L;
                consecutiveDryLoads = 0;
                loadMorePool();
            } else if (followingState != FollowingInventory.State.NO_FAVORITES) refresh();
        });
        empty.setClickable(false);
        addView(empty, new FrameLayout.LayoutParams(-1, -1));

        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageScrolled(int position, float offset, int offsetPixels) {
                RecyclerView recycler = pagerRecycler();
                if (recycler == null) return;
                boolean motion = ZeroChillMotion.animationsEnabled(activity);
                for (int i = 0; i < recycler.getChildCount(); i++) {
                    RecyclerView.ViewHolder raw = recycler.getChildViewHolder(recycler.getChildAt(i));
                    if (raw instanceof ChaosHolder) {
                        ChaosHolder holder = (ChaosHolder) raw;
                        holder.setSwipeAlpha(ShitTokVisualMotion.pageAlpha(
                                holder.getBindingAdapterPosition(), position, offset, motion));
                    }
                }
            }

            @Override
            public void onPageScrollStateChanged(int state) {
                handlePagerScrollState(state);
            }

            @Override
            public void onPageSelected(int position) {
                Trace.beginSection("zc.shittok.page_selected");
                try {
                    selectPage(position);
                } finally {
                    Trace.endSection();
                }
            }

            private void selectPage(int position) {
                if (queueUpdateDepth > 0 || syncingQueuePager) return;
                RecyclerView recycler = pagerRecycler();
                // Adapter changes precede the next layout. Its page indices still describe
                // the old queue, even when such an index happens to fit the new list.
                if (position < 0 || position >= items.size() || position != pager.getCurrentItem()
                        || (queueLayoutPending && recycler != null && recycler.hasPendingAdapterUpdates())) {
                    syncQueuePager();
                    return;
                }
                queueLayoutPending = false;
                if (position != selectedPosition && position >= 0 && position < items.size()
                        && !eligiblePreference(items.get(position), ShitTokContentPreference.get(activity))) {
                    pager.setCurrentItem(selectedPosition, false);
                    return;
                }
                cancelSwipePlayerMaintenance();
                int previousPosition = selectedPosition;
                boolean changed = position != previousPosition;
                if (changed && categoryCover != null && !categoryCover.matches(items.get(position).url))
                    clearCategoryCover();
                if (changed) {
                    ShitTokSmartRanker.leaveSelection();
                    resetTemporaryPinch();
                }
                if (changed) {
                    maintenancePosition = position;
                    consecutiveDryLoads = 0;
                    if (userDragInProgress) {
                        recentSwipeDirection = position > previousPosition ? 1 : -1;
                        recentSwipeAt = SystemClock.elapsedRealtime();
                    }
                    if (position > previousPosition) runway.forward(SystemClock.elapsedRealtime());
                }
                if (changed) {
                    clearVerticalFrameTiming();
                    if (active && hostResumed && !searchCoverActive
                            && !pendingCategoryActivation && categoryTapAtMs == 0L) {
                        timedSelectionUrl = items.get(position).url;
                        timedSelectionAt = android.os.SystemClock.elapsedRealtime();
                        if (userDragInProgress && ShitTokPoolDiagnostics.isEnabled()) {
                            long now = SystemClock.uptimeMillis();
                            ExoPlayer target = playbackOwner.player(timedSelectionUrl);
                            ChaosHolder holder = holderAt(position);
                            swipeDiagnostics.select(now, target != null && target.getPlaybackState() == Player.STATE_READY,
                                    holder != null && playbackOwner.hasRenderedFrame(timedSelectionUrl, holder.playerView));
                        }
                    }
                    playbackVisit++;
                    replaySelectedOnSettle = true;
                    autoAdvanceIssuedFrom = -1;
                }

                resetCreatorSwipePreview();
                if (autoAdvancePending && position != autoAdvanceFrom) {
                    cancelPendingAutoAdvance();
                }
                if (manualFullscreen && position != selectedPosition) exitManualFullscreen();
                selectedPosition = position;
                selectedUrl = items.get(position).url;
                recordFollowingSelection();
                if (changed) creatorMetadata.select(null);
                if (changed) {
                    sessionResume.clear();
                    host.onVerticalPageChanged(
                            position > previousPosition ? 1 : -1,
                            position == 0,
                            active && userDragInProgress
                    );
                }
                settledSelectionPending = true;
                pauseNonSelected(position);
                syncLoadingIndicators();
                requestContinuity();
                if (continuityWorkNeeded) requestMissingContinuity();
                if (!isPaging()) {
                    settleSelectedPage();
                    scheduleSwipePlayerMaintenance(position);
                }
            }
        });
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (searchCoverActive) return true;
        if (galleryOpeningToken != null || creatorGalleryHandoff) return true;
        if (dispatchPageTouch(event)) return true;
        if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN && categoryDragTarget != null)
            clearCategoryDrag();
        if (fullscreenInputLocked()) return super.dispatchTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE && horizontalTouchHolder != null) {
            horizontalTouchHolder.protectHorizontalIntent(event);
        }
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE && seekTouchHolder != null
                && event.getPointerCount() == 1 && seekTouchHolder.seekIntent(event)
                    == ShitTokHorizontalSwipe.Intent.HORIZONTAL) {
            // Protect the first diagonal MOVE before the vertical RecyclerView sees it.
            ViewParentCompat.disallow(seekTouchHolder.seekBar, true);
        }
        // Observe the existing paging slop without consuming or changing pager gestures.
        // ViewPager2 can stay IDLE when dragged beyond its last item.
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (ShitTokPoolDiagnostics.isEnabled()) swipeDiagnostics.down(event.getDownTime());
            continuityTouchX = event.getX();
            continuityTouchY = event.getY();
            continuityTouchTracking = true;
            forwardSwipeIntent = false;
        } else if (event.getPointerCount() != 1) {
            continuityTouchTracking = false;
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE && continuityTouchTracking
                && pager.isUserInputEnabled() && active && hostResumed) {
            float dx = event.getX() - continuityTouchX;
            float dy = event.getY() - continuityTouchY;
            if (isForwardContinuityDrag(dx, dy,
                    ViewConfiguration.get(activity).getScaledPagingTouchSlop())) {
                continuityTouchTracking = false;
                wakeForwardContinuity();
            }
        } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            continuityTouchTracking = false;
        }
        boolean handled = super.dispatchTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE && swipeOrigin >= 0
                && pager.getScrollState() == ViewPager2.SCROLL_STATE_DRAGGING) {
            float dx = event.getX() - continuityTouchX;
            float dy = event.getY() - continuityTouchY;
            int direction = event.getPointerCount() == 1
                    ? swipePreparationDirection(dx, dy, ViewConfiguration.get(activity).getScaledPagingTouchSlop())
                    : 0;
            int target = swipeOrigin + direction;
            playbackOwner.preferSwipeSource(direction != 0 && target >= 0 && target < items.size()
                    ? items.get(target).url : null);
        } else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL || event.getPointerCount() > 1) {
            playbackOwner.endSwipePreparation();
        }
        return handled;
    }

    static int swipePreparationDirection(float dx, float dy, float slop) {
        if (Math.abs(dy) <= Math.max(slop, Math.abs(dx))) return 0;
        return dy < 0 ? 1 : -1;
    }

    static boolean isForwardContinuityDrag(float dx, float dy, float slop) {
        return dy < -slop && -dy > Math.abs(dx);
    }

    private void wakeForwardContinuity() {
        if (closed || !active || !hostResumed || usableUpcomingCount() >= desiredRunway()) return;
        if (!forwardSwipeIntent) consecutiveDryLoads = 0;
        forwardSwipeIntent = true;
        if (selectedPosition >= items.size() - 1) { physicalTailHits++; modeTailHits++; }
        requestContinuity();
        // Fetch/probe may start during the drag. Adapter changes and prepares still wait for IDLE.
        if (continuityWorkNeeded && usableUpcomingCount() == items.size() - selectedPosition - 1) loadMorePool();
    }

    private int usableUpcomingCount() {
        int ready = 0;
        for (int i = selectedPosition + 1; i < items.size() && ready < MAX_QUEUED_AHEAD; i++) {
            NativeContentItem item = items.get(i);
            CrazyShitRepository.StreamInfo stream = streamCache.get(item.url);
            if (hiddenUrls.contains(item.url) || isBlockedCreator(item) || unplayable.contains(item.url)
                    || !eligibleVideoAspect(item.aspectRatioHint)
                    || stream == null || stream.mediaUrl == null || stream.mediaUrl.isEmpty()) break;
            ready++;
        }
        return ready;
    }

    private int desiredRunway() { return runway.target(android.os.SystemClock.elapsedRealtime()); }

    private boolean needsContinuity() {
        return runway.needsWork(usableUpcomingCount(), android.os.SystemClock.elapsedRealtime(),
                creatorInventory());
    }

    private void recordRunway(String reason) {
        long now = android.os.SystemClock.elapsedRealtime();
        int usable = usableUpcomingCount(), unresolvedAhead = 0;
        for (int i = selectedPosition + 1; i < items.size(); i++)
            if (!streamCache.containsKey(items.get(i).url)) unresolvedAhead++;
        if (firstAdmitted) minimumRunway = Math.min(minimumRunway, usable);
        if (usable < desiredRunway()) { if (belowRunwayAt == 0) belowRunwayAt = now; }
        else if (belowRunwayAt != 0) { belowRunwayMs += now - belowRunwayAt; belowRunwayAt = 0; }
        if (firstAdmitted) modeMinRunway = Math.min(modeMinRunway, usable);
        if (usable < desiredRunway()) { if (modeBelowAt == 0) modeBelowAt = now; }
        else if (modeBelowAt != 0) { modeBelowMs += now - modeBelowAt; modeBelowAt = 0; }
        // Retain the last active feed state before lifecycle teardown, even inside
        // the normal sampling interval.
        boolean finalSnapshot = "hostPause".equals(reason) || "leavingFeed".equals(reason)
                || "report".equals(reason);
        if (!ShitTokPoolDiagnostics.isEnabled() || (!finalSnapshot && now - lastRunwayDiagnostic < 1_000L)) return;
        lastRunwayDiagnostic = now;
        String detail = "reason=" + reason + " selected=" + selectedPosition
                + " followingRaw=" + followingReady.size() + " followingFetching=" + followingFetching
                + " followingCreators=" + followingDistribution.size()
                + " followingRepeatsWithin5=" + followingRepeatCount + "/" + followingEmittedCount
                + " followingLargestCreatorCount=" + (followingDistribution.isEmpty() ? 0
                        : Collections.max(followingDistribution.values()))
                + " queued=" + items.size() + " usable=" + usable + " desired=" + desiredRunway()
                + " rapid=" + runway.rapid(now) + " unresolved=" + resolving.size()
                + " unresolvedAhead=" + unresolvedAhead + " candidateQueue=" + inventoryCandidateCount
                + " pendingOrientation=" + orientationPending.size()
                + " selectedState=" + playbackOwner.selectedPlaybackState() + " selectedBufferedMs=" + playbackOwner.selectedBufferedMs()
                + " playbackProtected=" + playbackOwner.isStarvationProtected()
                + " admissionQueue=" + (orientationPending.size() + inventoryCandidateCount) + " activeAdmissions=" + activeAdmissions
                + " activeResolutions=" + (resolving.size() + inventoryResolutions.get())
                + " dry=" + consecutiveDryLoads + " rejected=" + (unplayable.size() + orientationAdmission.rejectedCount())
                + " belowMs=" + (belowRunwayMs + (belowRunwayAt == 0 ? 0 : now - belowRunwayAt))
                + " tailHits=" + physicalTailHits + " minUsable=" + (minimumRunway == Integer.MAX_VALUE ? -1 : minimumRunway)
                + " rawFetched=" + ShitTokPoolDiagnostics.rawFetched() + " offers=" + rawCandidates.get()
                + " duplicate=" + duplicateRejected.get()
                + " seen=" + seenRejected.get() + " liked=" + likedRejected.get()
                + " likedLookupFailures=" + likedLookupFailures.get() + " lateLikedSelections=" + lateLikedSelections + " recentFallback=0"
                + " orientation=" + orientationAdmission.orientationRejectedCount()
                + " unplayable=" + orientationAdmission.unplayableRejectedCount()
                + " activeFetches=" + sourceMixer.activeFetches() + " providers=" + sourceMixer.providerSummary()
                + " dryRefills=" + dryRefillCount + " refills=" + refillCount
                + " refillAvgMs=" + (refillCount == 0 ? 0 : refillTotalMs / refillCount) + " refillMaxMs=" + refillMaxMs
                + " applyAvgMs=" + (admissionApplyCount == 0 ? 0 : admissionApplyTotalMs / admissionApplyCount)
                + " applyMaxMs=" + admissionApplyMaxMs + " creatorMetadataBacklog=" + creatorMetadata.backlog()
                + " " + sourceMixer.preferencePreparation.summary()
                + " " + orientationAdmission.schedulingSummary() + " " + creatorMetadata.cacheSummary()
                + " " + ShitTokPoolDiagnostics.modeSummary()
                + " currentTailHits=" + modeTailHits + " currentBelowMs="
                + (modeBelowMs + (modeBelowAt == 0 ? 0 : now - modeBelowAt))
                + " currentMinUsable=" + (modeMinRunway == Integer.MAX_VALUE ? -1 : modeMinRunway)
                + " currentRefills=" + modeRefills + " currentDryRefills=" + modeDryRefills;
        ShitTokPoolDiagnostics.record("runway", detail);
        ShitTokPoolDiagnostics.snapshot("Uptime ms: " + now + "\n" + detail + "\n" + frameDiagnostics.summary() + "\n" + swipeDiagnostics.summary()
                + "\n" + playbackOwner.summary() + " warmQueueDiscarded=" + warmQueueDiscarded
                + "\nHeap used MiB: " + ((Runtime.getRuntime().totalMemory()
                        - Runtime.getRuntime().freeMemory()) / (1024L * 1024L))
                + " nativeAllocatedMiB=" + android.os.Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)
                + "\nSeen identities: " + seenStore.seenSize() + " / " + ShitTokSeenStore.SEEN_LIMIT
                + "; liked exclusions: " + seenStore.likedSize() + " / " + ShitTokSeenStore.LIKED_LIMIT
                + "\nProvider IDs: 1=CrazyShit, 2=eFukt, 3=Kaotic, 4=ShitShow, 5=Fapello, 6=OnlyHaven, 7=BaddieHub, 9=Bunkr"
                + "\nselectedState: 1=idle, 2=buffering, 3=ready, 4=ended. Counts describe inventory, not device smoothness.");
    }

    private void requestContinuity() {
        if (searchCoverActive) return;
        continuityWorkNeeded = needsContinuity();
        removeCallbacks(continuityRunnable);
        if (closed || !active || !hostResumed) return;
        recordRunway("request");
        postDelayed(continuityRunnable, SWIPE_PREPARE_IDLE_DELAY_MS);
    }

    private void maintainContinuity() {
        if (searchCoverActive) return;
        if (closed || !active || !hostResumed) return;
        if (isPaging()) {
            requestMissingContinuity();
            return;
        }
        // Failed future clips must not occupy the next page forever. Keep session anti-repeat IDs.
        beginQueueUpdate();
        try {
        boolean removed = false;
        for (int i = items.size() - 1; i > selectedPosition; i--) {
            NativeContentItem item = items.get(i);
            if (!unplayable.contains(item.url) && !hiddenUrls.contains(item.url) && !isBlockedCreator(item)) continue;
            for (ChaosHolder holder : new ArrayList<>(playerHolders)) {
                if (holder.item != null && item.url.equals(holder.item.url)) holder.releasePlayer();
            }
            streamCache.remove(item.url);
            items.remove(i);
            final int removedIndex = i;
            publishQueueChange(() -> adapter.notifyItemRemoved(removedIndex));
            removed = true;
        }
        if (removed) { plannedPosition = -1; syncHolderPositionsAfterQueuePrune(); }
        if (queuePreference == ContentPreference.FOLLOWING && (removed || followingOrderPending))
            sequenceFilteredFuture();
        } finally { endQueueUpdate(); }
        reconcilePlaybackWindow();
        continuityWorkNeeded = needsContinuity();
        // One immediate neighbor may warm during READY recovery, never while current is buffering.
        if (selectedPosition + 1 < items.size()) prepareVisible(selectedPosition + 1);
        if (sourceMixer.hasPreference(ShitTokContentPreference.get(activity))) loadMorePool();
        requestMissingContinuity();
    }

    private void requestMissingContinuity() {
        if (searchCoverActive) return;
        continuityWorkNeeded = needsContinuity();
        if (!continuityWorkNeeded || poolLoading) return;
        if (!creatorInventory() && consecutiveDryLoads >= 4) {
            removeCallbacks(recoveryRunnable);
            postDelayed(recoveryRunnable, 1_000L);
            return;
        }
        for (int i = selectedPosition + 1; i < items.size() && i <= selectedPosition + desiredRunway(); i++) {
            if (!streamCache.containsKey(items.get(i).url) && !unplayable.contains(items.get(i).url)) {
                if (resolving.size() < 3) resolveAt(i);
                if (resolving.size() >= 3) break;
            }
        }
        // Existing unresolved pages cannot prevent independent source production.
        loadMorePool();
    }

    private boolean isPaging() {
        return userPaging || (pager != null && pager.getScrollState() != ViewPager2.SCROLL_STATE_IDLE);
    }

    private void handlePagerScrollState(int state) {
        if (queueUpdateDepth > 0 || syncingQueuePager) return;
        if (searchCoverActive) return;
        if (state == ViewPager2.SCROLL_STATE_DRAGGING) {
            if (categoryCover != null) clearCategoryCover();
            categoryTapAtMs = 0L;
            playbackVisit++;
            replaySelectedOnSettle = true;
            userDragInProgress = true;
            swipeOrigin = selectedPosition;
            playbackOwner.beginSwipePreparation(ChaosPreloadPolicy.allowsLookAhead(activity));
        } else if (state == ViewPager2.SCROLL_STATE_IDLE) {
            userDragInProgress = false;
            swipeOrigin = -1;
            playbackOwner.endSwipePreparation();
        }
        userPaging = state != ViewPager2.SCROLL_STATE_IDLE;
        if (userPaging) {
            if (galleryReturnWatch != null) resetCreatorSwipePreview();
            resetPreferencePreparationHealth();
            resetTemporaryPinch(true);
        }
        ShitTokPoolDiagnostics.record("pager", "state=" + state + " selected=" + selectedPosition);
        playbackOwner.permission(false, chaosMuted);
        if (userPaging) {
            if (state == ViewPager2.SCROLL_STATE_DRAGGING) cancelPendingAutoAdvance();
            cancelSwipePlayerMaintenance();
            // Revoke audio immediately without history/chrome work or decoder teardown.
            for (ChaosHolder holder : playerHolders) silencePlayer(holder.player);
            RecyclerView rv = pagerRecycler();
            if (rv != null) for (int i = 0; i < rv.getChildCount(); i++) {
                RecyclerView.ViewHolder raw = rv.getChildViewHolder(rv.getChildAt(i));
                if (raw instanceof ChaosHolder && !playerHolders.contains(raw))
                    silencePlayer(((ChaosHolder) raw).player);
            }
        } else {
            RecyclerView recycler = pagerRecycler();
            if (recycler != null) for (int i = 0; i < recycler.getChildCount(); i++) {
                RecyclerView.ViewHolder raw = recycler.getChildViewHolder(recycler.getChildAt(i));
                if (raw instanceof ChaosHolder) ((ChaosHolder) raw).setSwipeAlpha(1f);
            }
            applyDeferredUi();
            settleSelectedPage();
            scheduleSwipePlayerMaintenance(selectedPosition);
            requestContinuity();
        }
    }

    private boolean hasSelectedPage() {
        return selectedPosition >= 0 && selectedPosition < items.size();
    }

    /** A queue edit is one URL-preserving selection transition, not a series of pager selections. */
    private void beginQueueUpdate() {
        if (queueUpdateDepth++ != 0) return;
        queueChanged = false;
        queueSelectedPosition = selectedPosition;
        queueSelectedUrl = hasSelectedPage() ? items.get(selectedPosition).url : selectedUrl;
        syncQueueSelection();
    }

    private void syncQueueSelection() {
        int retained = indexOfUrl(queueSelectedUrl);
        selectedPosition = items.isEmpty() ? 0 : retained >= 0 ? retained
                : Math.max(0, Math.min(queueSelectedPosition, items.size() - 1));
        selectedUrl = hasSelectedPage() ? items.get(selectedPosition).url : "";
    }

    private void publishQueueChange(Runnable notification) {
        boolean standalone = queueUpdateDepth == 0;
        if (standalone) beginQueueUpdate();
        try {
            queueChanged = queueLayoutPending = true;
            syncQueueSelection();
            plannedPosition = -1; plannedUrl = "";
            syncHolderPositionsAfterQueuePrune();
            notification.run();
        } finally {
            if (standalone) endQueueUpdate();
        }
    }

    private void endQueueUpdate() {
        if (queueUpdateDepth > 1) { queueUpdateDepth--; return; }
        try {
            syncQueueSelection();
            if (!queueChanged) return;
            recordFollowingSelection();
            cancelSwipePlayerMaintenance();
            if (selectedPosition != queueSelectedPosition || !selectedUrl.equals(queueSelectedUrl)) {
                cancelPendingAutoAdvance();
            }
            if (!selectedUrl.equals(queueSelectedUrl)) {
                sessionResume.clear();
                settledSelectionPending = hasSelectedPage();
            }
            plannedPosition = -1; plannedUrl = "";
            syncHolderPositionsAfterQueuePrune();
            syncQueuePager();
            if (items.isEmpty()) {
                if (!pendingCategoryActivation) playbackOwner.clearSession();
                creatorMetadata.select(null);
                settledSelectionPending = false;
            }
        } finally {
            queueUpdateDepth = 0;
        }
        reconcilePlaybackWindow();
        if (active && hostResumed && !closed) pager.post(() -> {
            if (closed || !active || !hostResumed || isPaging()) return;
            if (items.isEmpty()) loadMorePool();
            else {
                settleSelectedPage();
                scheduleSwipePlayerMaintenance(selectedPosition);
            }
        });
    }

    private void syncQueuePager() {
        if (syncingQueuePager) return;
        syncingQueuePager = true;
        try {
            if (!hasSelectedPage() && !items.isEmpty()) {
                int retained = indexOfUrl(selectedUrl);
                selectedPosition = retained >= 0 ? retained : Math.max(0, Math.min(selectedPosition, items.size() - 1));
                selectedUrl = items.get(selectedPosition).url;
            }
            // ViewPager2 ignores setCurrentItem when itemCount == 0 and otherwise keeps
            // its old currentItem. Reattaching the same adapter resets that empty sentinel.
            if (items.isEmpty() && pager.getCurrentItem() != 0) pager.setAdapter(adapter);
            else pager.setCurrentItem(items.isEmpty() ? 0 : selectedPosition, false);
        } finally { syncingQueuePager = false; }
    }

    private int indexOfUrl(String url) {
        for (int i = 0; i < items.size(); i++) if (url.equals(items.get(i).url)) return i;
        return -1;
    }

    private void reconcilePlaybackWindow() {
        if (searchCoverActive || pendingCategoryActivation) return;
        if (closed || !active || !hostResumed || isPaging() || queueUpdateDepth > 0 || !hasSelectedPage()) return;
        String url = items.get(selectedPosition).url;
        creatorMetadata.select(queuePreference == ContentPreference.FOLLOWING ? null : items.get(selectedPosition));
        AppPerformance.startupItem("owner_select", url, "");
        if (replaySelectedOnSettle) {
            playbackOwner.restartCompleted(url);
            replaySelectedOnSettle = false;
        }
        playbackOwner.select(url,
                selectedPosition + 1 < items.size() ? items.get(selectedPosition + 1).url : null,
                selectedPosition > 0 ? items.get(selectedPosition - 1).url : null,
                ChaosPreloadPolicy.allowsLookAhead(activity));
        playbackOwner.setContinuityNext(ChaosPreloadPolicy.allowsLookAhead(activity)
                && selectedPosition + 1 < items.size() ? items.get(selectedPosition + 1).url : null);
        playbackOwner.permission(true, chaosMuted);
        plannedPosition = selectedPosition;
        plannedUrl = url;
    }

    private void deferUiApply(Runnable apply) {
        if (closed) return;
        if (isPaging()) deferredUiApplies.addLast(apply);
        else apply.run();
    }

    private void applyDeferredUi() {
        if (closed || isPaging() || categoryDragTarget != null) return;
        while (!deferredUiApplies.isEmpty() && !isPaging()) {
            long started = android.os.SystemClock.elapsedRealtime();
            Trace.beginSection("zc.shittok.refill_apply");
            try { deferredUiApplies.removeFirst().run(); } finally { Trace.endSection(); }
            ShitTokPoolDiagnostics.record("refillApply", "ms=" + (android.os.SystemClock.elapsedRealtime()-started));
        }
    }

    public String playbackDiagnostics() {
        recordRunway("report");
        return playbackOwner.summary() + "\n" + frameDiagnostics.summary() + "\n" + swipeDiagnostics.summary() + "\n" + AppPerformance.summary()
                + "\n" + ShitTokPoolDiagnostics.report();
    }

    private void settleSelectedPage() {
        if (closed || !active || !hostResumed || isPaging()) return;
        if (queueUpdateDepth > 0) return;
        if (items.isEmpty()) { selectedPosition = 0; selectedUrl = ""; return; }
        if (!hasSelectedPage()) {
            beginQueueUpdate(); queueChanged = true; endQueueUpdate();
            if (!hasSelectedPage()) return;
        }
        pruneIncompatibleHistory();
        reconcilePlaybackWindow();
        pauseNonSelected(selectedPosition);
        syncLoadingIndicators();
        ChaosHolder holder = holderAt(selectedPosition);
        // A canceled swipe must retain the user's explicit pause.
        if (holder == null || !holder.userPaused) playSelected();
        if (selectedUrl.equals(timedSelectionUrl)) {
            boolean rendered = holder != null && playbackOwner.hasRenderedFrame(selectedUrl, holder.playerView);
            if (ShitTokPoolDiagnostics.isEnabled()) swipeDiagnostics.settle(SystemClock.uptimeMillis(), rendered);
            if (rendered) clearVerticalFrameTiming();
        }
        requestContinuity();
        if (!settledSelectionPending) return;
        settledSelectionPending = false;
        markSeen(selectedPosition);
        if (holder != null) {
            holder.showControlsTemporarily();
            holder.revealSettledControls();
        }
        refreshSelectedLikeStateLater(selectedPosition);
        if (items.size() - selectedPosition <= LOAD_AHEAD_AT) loadMorePool();
    }

    public void setActive(boolean value) {
        if (!value) clearVerticalFrameTiming();
        if (value) { applyContentPreference(); scheduleCategoryPages(); }
        if (!value && active) { recordRunway("leavingFeed"); pauseRunwayClock(); }
        if (!value) {
            cancelScrubForDeparture();
            cancelHorizontalCategorySlide();
            cancelGalleryPreviewWork();
            creatorMetadata.select(null);
            resetTemporaryPinch();
            dismissFocusControls();
        }
        if (value && !active) consecutiveDryLoads = 0;
        active = value;
        playbackOwner.setForegroundActive(active && hostResumed);
        syncLoadingIndicators();
        if (!value) {
            sourceMixer.stopPreference();
            forwardSwipeIntent = false;
            removeCallbacks(continuityRunnable);
            removeCallbacks(recoveryRunnable);
            cancelInventoryBatch();
        }
        if (value && hostResumed) frameDiagnostics.start(activity); else frameDiagnostics.stop();
        playbackOwner.permission(value && hostResumed && !isPaging() && !closed
                && !pendingCategoryActivation, chaosMuted);
        if (active && hostResumed && !searchCoverActive) {
            visibleFeedAt = android.os.SystemClock.elapsedRealtime();
            visibleFeedWasWarm = hasSelectedPage() && streamCache.containsKey(selectedUrl);
            /* Category changes are shown by the ShitTok strip, not the OnlyFap notice. */
            setFeedPagingEnabled(true);
            reconcilePlaybackWindow();
            resolveAhead(selectedPosition);
            playSelected();
            syncVisibleChrome();
            refreshSelectedLikeStateLater(selectedPosition);
            if (refillDeferred || items.isEmpty()) loadMorePool();
            requestContinuity();
        } else if (!active || !hostResumed) {
            cancelPendingAutoAdvance();
            cancelSwipePlayerMaintenance();
            pauseAll();
            rememberSelectedPosition();
            releaseAllPlayers();
        }
        if (!active) {
            if (shouldWarmOffTab(hostResumed, items.size() - selectedPosition)) loadMorePool();
            resetCreatorSwipePreview();
            if (clearDisplay) setClearDisplay(false);
            exitManualFullscreen();
        }
    }

    public void onHostResume() {
        if (!hostResumed) consecutiveDryLoads = 0;
        hostResumed = true;
        scheduleCategoryPages();
        playbackOwner.setForegroundActive(active);
        setFeedPagingEnabled(!searchCoverActive && !pendingCategoryActivation);
        if (active) { applyContentPreference(); /* Category changes are shown by the ShitTok strip, not the OnlyFap notice. */ }
        syncLoadingIndicators();
        orientationWorkAllowed = verifiedQueueEmpty || playbackOwner.allowsSpeculativeWork();
        if (active) frameDiagnostics.start(activity);
        reloadBlockedCreatorKeys();
        if (creatorGalleryHandoff) {
            creatorGalleryHandoff = false;
            PlaybackFailureHistory.record(PlaybackFailureHistory.Event.FEED_GALLERY_RETURN, selectedUrl, null, null, null);
            galleryOpeningToken = null;
            if (creatorSwipeSourceSnapshot != null && active && !searchCoverActive
                    && galleryReturnUrl != null
                    && galleryReturnUrl.equals(selectedUrl)) {
                creatorSwipeSourceSnapshot.setTranslationX(0f);
                View content = creatorSwipeSourceView();
                if (content != null) content.setAlpha(1f);
                if (creatorSwipePreview != null) creatorSwipePreview.setVisibility(View.INVISIBLE);
                watchGalleryReturnFrame();
            } else resetCreatorSwipePreview();
        }
        if (active && !searchCoverActive) {
            reconcilePlaybackWindow();
            resolveAhead(selectedPosition);
            post(this::activatePendingCategory);
            playSelected();
            syncVisibleChrome();
            refreshVisibleAppearance();
            refreshSelectedLikeStateLater(selectedPosition);
            if (refillDeferred || items.isEmpty()) loadMorePool();
            requestContinuity();
        }
    }

    private void dismissFocusControls() {
        for (int i = 0; i < getChildCount(); i++) {
            if (getChildAt(i) instanceof ShitTokFocusControls) {
                ShitTokFocusControls controls = (ShitTokFocusControls) getChildAt(i);
                controls.bind(null);
                controls.animate().cancel();
                controls.setVisibility(GONE);
            }
        }
    }

    private void cancelScrubForDeparture() {
        ChaosHolder holder = holderAt(selectedPosition);
        if (holder != null) holder.endScrubPreview(false, false);
    }

    public void onHostPause() {
        cancelScrubForDeparture();
        clearVerticalFrameTiming();
        if (creatorGalleryHandoff || creatorSwipeSourceSnapshot != null)
            PlaybackFailureHistory.record(PlaybackFailureHistory.Event.FEED_GALLERY_HOST_PAUSE,
                    selectedUrl, null, playbackOwner.player(selectedUrl), null);
        cancelHorizontalCategorySlide();
        cancelGalleryPreviewWork();
        ChaosStartupPreloader.stopPreparation();
        if (active) { recordRunway("hostPause"); pauseRunwayClock(); }
        resetTemporaryPinch();
        dismissFocusControls();
        hostResumed = false;
        playbackOwner.setForegroundActive(false);
        creatorMetadata.select(null);
        sourceMixer.stopPreference();
        cancelInventoryBatch();
        syncLoadingIndicators();
        forwardSwipeIntent = false;
        removeCallbacks(continuityRunnable);
        removeCallbacks(recoveryRunnable);
        orientationWorkAllowed = false;
        frameDiagnostics.stop();
        playbackOwner.permission(false, chaosMuted);
        cancelPendingAutoAdvance();
        cancelSwipePlayerMaintenance();
        if (!creatorGalleryHandoff) resetCreatorSwipePreview();
        pauseAll();
        rememberSelectedPosition();
        releaseAllPlayers();
        flushRecent();
    }

    /** Search owns input and defers feed work; selected playback keeps its foreground lease. */
    public void onSearchOpened() {
        clearVerticalFrameTiming();
        if (searchCoverActive) return;
        cancelHorizontalCategorySlide();
        ChaosStartupPreloader.stopPreparation();
        ChaosHolder selected = holderAt(selectedPosition);
        if (selected != null) selected.cancelInteractionUi();
        resetTemporaryPinch();
        dismissFocusControls();
        resetCreatorSwipePreview();
        searchCoverActive = true;
        creatorMetadata.select(null);
        setFeedPagingEnabled(false);
        cancelPendingAutoAdvance();
        cancelSwipePlayerMaintenance();
        sourceMixer.stopPreference();
        cancelInventoryBatch();
        removeCallbacks(continuityRunnable);
        removeCallbacks(recoveryRunnable);
        orientationWorkAllowed = false;
        pauseRunwayClock();
        pauseNonSelected(selectedPosition);
        playbackOwner.setSearchCovered(true);
    }

    public void onSearchClosed() {
        if (!searchCoverActive) return;
        searchCoverActive = false;
        playbackOwner.setSearchCovered(false);
        setFeedPagingEnabled(active && hostResumed && !closed);
        if (!active || !hostResumed || closed) return;
        reconcilePlaybackWindow();
        if (hasSelectedPage() && playbackOwner.stream(items.get(selectedPosition).url) == null)
            playSelected();
        resolveAt(selectedPosition + 1);
        resolveAt(selectedPosition + 2);
        requestContinuity();
    }

    public void onConfigurationChanged() {
        cancelHorizontalCategorySlide();
        scheduleCategoryPages();
        if (!isLandscape()) landscapeFullscreenDismissed = false;
        if (fullscreenInputLocked()) {
            cancelPendingAutoAdvance();
            if (active && clearDisplay) setClearDisplay(false);
        }
        updateSourceControlVisibility();
        setFeedPagingEnabled(active && hostResumed && !searchCoverActive && !pendingCategoryActivation);
        if (shareSheet != null && !shareSheet.hasShareDraft()) shareSheet.dismiss();
        if (actionDialog != null) actionDialog.dismiss();
        saveMenu.dismiss();
        resetTemporaryPinch();
        resetCreatorSwipePreview();
        if (commentsDialog != null && commentsDialog.isShowing()) commentsDialog.dismiss();
        syncVisibleChrome();
    }

    public void refresh() {
        clearVerticalFrameTiming();
        if (closed) return;
        if (isPaging()) { deferUiApply(this::refresh); return; }
        applyContentPreference();
        boolean following = queuePreference == ContentPreference.FOLLOWING;
        warmCategories.remove(queueSources, queuePreference);
        if (following) {
            feedSessions.remove(queueSources, ContentPreference.FOLLOWING);
            resetFollowing(true);
        } else {
            returnCategories.clear();
            feedSessions.clear();
            categoryFrames.clear();
        }
        cancelHorizontalCategorySlide();
        resetDeferredReturnDiscovery();
        categoryTapAtMs = 0L;
        pendingCategoryReturnUrl = "";
        pendingCategoryActivation = false;
        categoryWaitingVisible = false;
        categorySelectionVersion++;
        removeCallbacks(showCategoryWait);
        setFeedPagingEnabled(!searchCoverActive);
        beginQueueUpdate();
        try {
    resetTemporaryPinch();
    feedGeneration++;
    cancelInventoryBatch();
    runway.reset();
    forwardSwipeIntent = false;
    removeCallbacks(continuityRunnable);
    removeCallbacks(recoveryRunnable);
    continuityWorkNeeded = true;
    deferredUiApplies.clear();
    playbackOwner.clearSession();
    plannedPosition = -1;
    reloadBlockedCreatorKeys();
    cancelSwipePlayerMaintenance();
    resetCreatorSwipePreview();
    pauseAll();
    sessionResume.clear();
    consecutiveDryLoads = 0;
    if (!following) sourceMixer.resetDeck();
    poolLoading = false;
    cancelPendingAutoAdvance();
    orientationPending.clear();
    refillDeferred = false;
    streamCache.clear();
    creatorMetadata.clear();
    creatorFavoriteCache.clear();
    clearResolutions();
    unplayable.clear();
    resolveRetried.clear();
    // General discovery avoids immediately dealing the same clips. Following can
    // revisit previous creator uploads after an explicit refresh.
    if (following) { sessionUrls.clear(); sessionIdentities.clear(); }
    queueSelectedUrl = ""; queueSelectedPosition = 0;
    items.clear();
    selectedPosition = 0; selectedUrl = "";
    verifiedQueueEmpty = true;
    exitManualFullscreen();
    publishQueueChange(() -> adapter.notifyDataSetChanged());
    initialProgress.setVisibility(View.VISIBLE);
    empty.setVisibility(View.GONE);
    selectedPosition = 0;
    pager.setCurrentItem(0, false);
    } finally { endQueueUpdate(); }
    loadMorePool();
    }

    public void close() {
        playbackOwner.setForegroundActive(false);
        clearVerticalFrameTiming();
        returnCategories.clear();
        feedSessions.clear();
        categoryFrames.clear();
        cancelHorizontalCategorySlide();
        resetDeferredReturnDiscovery();
        categoryTapAtMs = 0L;
        pendingCategoryReturnUrl = "";
        pendingCategoryActivation = false;
        categoryWaitingVisible = false;
        categorySelectionVersion++;
        removeCallbacks(showCategoryWait);
        if (shareSheet != null) shareSheet.dismissFromHost();
        if (actionDialog != null) actionDialog.dismiss();
        saveMenu.dismiss();
        searchCoverActive = false;
        playbackOwner.setSearchCovered(false);
        resetTemporaryPinch();
        dismissFocusControls();
        cancelPendingAutoAdvance();
        resetCreatorSwipePreview();
        closed = true;
        sourceMixer.stopPreference();
        cancelInventoryBatch();
        forwardSwipeIntent = false;
        removeCallbacks(continuityRunnable);
        removeCallbacks(recoveryRunnable);
        frameDiagnostics.stop();
        feedGeneration++;
        deferredUiApplies.clear();
        poolLoading = false;
        active = false;
        hostResumed = false;
        exitManualFullscreen();
        if (commentsDialog != null && commentsDialog.isShowing()) commentsDialog.dismiss();
        cancelSwipePlayerMaintenance();
        pauseAll();
        sessionResume.clear();
        releaseAllPlayers();
        flushRecent();
        removeCallbacks(saveRecentRunnable);
        if (creatorSwipePreview != null && creatorSwipePreview.getParent() instanceof ViewGroup) {
            ((ViewGroup) creatorSwipePreview.getParent()).removeView(creatorSwipePreview);
        }
        orientationAdmission.close();
        creatorMetadata.close();
        removeCallbacks(sourceRecoveryTick);
        ContentPreference.prefs(activity).unregisterOnSharedPreferenceChangeListener(preferenceListener);
        GalleryIndexWorker.preferences(activity).unregisterOnSharedPreferenceChangeListener(followingIndexListener);
        cancelGalleryPreviewWork();
        io.shutdownNow();
    }

    private ContentPreference queuePreference;
    private ShitTokSourceMode queueSources = ShitTokSourceMode.ALL;
    private String invalidatedSelection;
    private boolean pendingCategoryActivation;
    private String pendingCategoryReturnUrl = "";
    private volatile int categorySelectionVersion;
    private boolean categoryWaitingVisible;
    private final Runnable showCategoryWait = () -> {
        if (!closed && pendingCategoryActivation && active && hostResumed) {
            categoryWaitingVisible = true;
            syncLoadingIndicators();
        }
    };
    private long categoryTapAtMs;
    private long deferredReturnDiscoveryUntilMs;
    private String deferredReturnDiscoveryUrl = "";
    private final Runnable resumeReturnDiscovery = this::releaseDeferredReturnDiscovery;

    private void releaseDeferredReturnDiscovery() {
        if (deferredReturnDiscoveryUntilMs == 0L) return;
        deferredReturnDiscoveryUntilMs = 0L;
        deferredReturnDiscoveryUrl = "";
        removeCallbacks(resumeReturnDiscovery);
        if (!closed && active && hostResumed) post(this::loadMorePool);
    }

    private void resetDeferredReturnDiscovery() {
        deferredReturnDiscoveryUntilMs = 0L;
        deferredReturnDiscoveryUrl = "";
        removeCallbacks(resumeReturnDiscovery);
    }
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            (preferences, key) -> {
                if (ChaosMix.KEY.equals(key)) onDiscoveryFilterChanged(false);
                else if (ShitTokContentPreference.CREATORS_ONLY.equals(key)) onDiscoveryFilterChanged(true);
                else if (ShitTokContentPreference.KEY.equals(key) || ShitTokSourceMode.KEY.equals(key))
                    post(this::applyContentPreference);
            };

    private void onDiscoveryFilterChanged(boolean explore) {
        if (closed) return;
        for (ShitTokCategoryStrip.Tab tab : ShitTokCategoryStrip.Tab.values()) {
            if (explore ? !tab.isExplore() : tab != ShitTokCategoryStrip.Tab.CHAOS) continue;
            categoryFrames.remove(tab.preference);
            warmCategories.remove(ShitTokSourceMode.ALL, tab.preference);
        }
        scheduleCategoryPages();
        ChaosStartupPreloader.stopPreparation();
        playbackOwner.clearCategoryStandby();
        if (!explore) sourceMixer.mixChanged(activity);
        ContentPreference changed = queuePreference;
        if (explore ? !ShitTokCategoryStrip.Tab.forPreference(changed).isExplore()
                : changed != ContentPreference.ALL) return;
        if (explore) sourceMixer.stopPreference();
        // Invalidate pending resolutions without disabling the still-eligible player's callbacks.
        categorySelectionVersion++;
        cancelInventoryBatch();
        for (NativeContentItem item : orientationPending) sourceMixer.abandon(item);
        orientationPending.clear();
        clearResolutions();
        cancelPendingAutoAdvance();
        consecutiveDryLoads = 0;
        playbackOwner.cancelSilentReturnPrebuffer();
        if (hasSelectedPage() && excludedByFilter(items.get(selectedPosition), changed)) {
            playbackOwner.permission(false, chaosMuted);
            pauseAll();
        }
        deferUiApply(() -> pruneDiscoveryFilter(changed));
    }

    private boolean excludedByFilter(NativeContentItem item, ContentPreference mode) {
        return mode == ContentPreference.ALL ? ChaosMix.excludesAdmitted(activity, item)
                : !ShitTokContentPreference.allowsCreator(activity, mode, item);
    }

    private void pruneDiscoveryFilter(ContentPreference changed) {
        if (queuePreference != changed) return;
        beginQueueUpdate();
        try {
            ArrayList<Integer> removed = new ArrayList<>();
            for (int i = items.size() - 1; i >= 0; i--) {
                NativeContentItem item = items.get(i);
                if (!excludedByFilter(item, changed)) continue;
                releaseFutureHolder(item.url);
                CrazyShitRepository.StreamInfo stream = streamCache.remove(item.url);
                if (stream != null) sessionIdentities.remove(ShitTokContentIdentity.media(stream.mediaUrl));
                sessionIdentities.remove(ShitTokContentIdentity.page(item.url));
                sessionUrls.remove(item.url);
                items.remove(i);
                if (i < queueSelectedPosition) queueSelectedPosition--;
                if (item.url.equals(pendingCategoryReturnUrl)) pendingCategoryReturnUrl = "";
                removed.add(i);
            }
            if (!removed.isEmpty()) {
                verifiedQueueEmpty = items.isEmpty();
                resetDeferredReturnDiscovery();
                publishQueueChange(() -> { for (int index : removed) adapter.notifyItemRemoved(index); });
            }
        } finally { endQueueUpdate(); }
        loadMorePool();
    }

    private final Runnable sourceRecoveryTick = new Runnable() {
        @Override public void run() {
            if (closed) return;
            if (active && hostResumed && sourceRequestsEnabled && !searchCoverActive) {
                applyContentPreference();
                continuityWorkNeeded = needsContinuity();
                if (continuityWorkNeeded && !items.isEmpty() && playbackOwner.allowsSpeculativeWork())
                    sourceMixer.recoverSources(activity);
                requestPreferenceCandidates();
                if (needsContinuity()) loadMorePool();
                maybePrepareUnopenedPreference();
            } else resetPreferencePreparationHealth();
            postDelayed(this, 2_000L);
        }
    };

    private ImageView departingCategoryFrame;
    private int horizontalCategoryDirection = 1;
    private ShitTokCategoryStrip categoryStrip;
    // Settling and empty/preparing pages have no stable PlayerView to own a new gesture.
    // Keep the pointer in window coordinates even if the adapter attaches mid-drag.
    private VelocityTracker pageVelocity;
    private float pageDownX, pageDownY, pageOffset;
    private boolean pageMoved, pageVertical, pageRegrab, pageWasCommitting;

    private boolean dispatchPageTouch(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            endPageTouch();
            if ((categoryDragSettle == null && !pendingCategoryActivation)
                    || categoryStrip == null || !active || !hostResumed || closed || fullscreenInputLocked()
                    || interactionOverlayOpen()
                    || categoryZone(this, event.getX()) == ShitTokHorizontalSwipe.Zone.EDGE) return false;
            pageRegrab = categoryDragSettle != null;
            pageWasCommitting = categorySettleCommits;
            pageOffset = pageRegrab ? pager.getTranslationX() : 0;
            if (pageRegrab) stopCategorySettle();
            pageDownX = event.getRawX();
            pageDownY = event.getRawY();
            pageVertical = pageMoved = false;
            pageVelocity = VelocityTracker.obtain();
            ViewParentCompat.disallow(this, true);
        }
        if (pageVelocity == null) return false;
        if (event.getPointerCount() != 1 || action == MotionEvent.ACTION_CANCEL) {
            endPageTouch();
            if (categoryDragTarget != null) settleCategoryDrag(false, 0);
            return true;
        }
        recordCategoryVelocity(pageVelocity, event);
        float dx = event.getRawX() - pageDownX;
        float dy = event.getRawY() - pageDownY;
        if (action == MotionEvent.ACTION_MOVE) {
            if (!pageVertical && categoryDragTarget == null) {
                ShitTokHorizontalSwipe.Intent intent = ShitTokHorizontalSwipe.intent(dx, dy,
                        Math.max(dp(14), ViewConfiguration.get(activity).getScaledTouchSlop()));
                pageVertical = intent == ShitTokHorizontalSwipe.Intent.VERTICAL;
                if (intent == ShitTokHorizontalSwipe.Intent.HORIZONTAL && beginCategoryDrag(dx, event.getEventTime()))
                    setFeedPagingEnabled(false);
            }
            if (categoryDragTarget != null) {
                pageMoved |= dx != 0;
                trackCategoryDrag(pageOffset + dx);
            }
        } else if (action == MotionEvent.ACTION_UP) {
            if (categoryDragTarget != null) {
                if (pageRegrab && !pageMoved) settleCategoryDrag(pageWasCommitting, 0);
                else releaseCategoryDrag(pageOffset + dx, pageVelocity);
            } else if (!pageVertical && Math.max(Math.abs(dx), Math.abs(dy)) < dp(14)
                    && empty.getVisibility() == VISIBLE && empty.isClickable()) empty.performClick();
            endPageTouch();
        }
        return true;
    }

    private void endPageTouch() {
        if (pageVelocity == null) return;
        pageVelocity.recycle();
        pageVelocity = null;
        ViewParentCompat.disallow(this, false);
    }

    private ShitTokHorizontalSwipe.Zone categoryZone(View view, float x) {
        androidx.core.view.WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(view);
        androidx.core.graphics.Insets edges = insets == null ? androidx.core.graphics.Insets.NONE
                : insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemGestures());
        return ShitTokHorizontalSwipe.zone(x, view.getWidth(),
                Math.max(dp(16), edges.left), Math.max(dp(16), edges.right));
    }

    private static void recordCategoryVelocity(VelocityTracker tracker, MotionEvent event) {
        float x = event.getRawX() - event.getX();
        float y = event.getRawY() - event.getY();
        event.offsetLocation(x, y);
        tracker.addMovement(event);
        event.offsetLocation(-x, -y);
    }

    private void releaseCategoryDrag(float dx, VelocityTracker velocity) {
        trackCategoryDrag(dx);
        velocity.computeCurrentVelocity(1_000);
        float speed = velocity.getXVelocity();
        settleCategoryDrag(ShitTokHorizontalSwipe.completes(categoryDragProgress,
                speed * categoryDragDirection, dp(650)), speed);
    }

    private static final class CategoryFrame {
        final String url;
        final Bitmap bitmap;
        final int width, height, inset;

        CategoryFrame(String url, Bitmap bitmap, int width, int height, int inset) {
            this.url = url;
            this.bitmap = bitmap;
            this.width = width;
            this.height = height;
            this.inset = inset;
        }

        boolean fits(String identity, int w, int h, int bottom) {
            return url.equals(identity) && width == w && height == h && inset == bottom;
        }
    }

    private final EnumMap<ContentPreference, CategoryFrame> categoryFrames = new EnumMap<>(ContentPreference.class);
    private final ShitTokCategoryPage[] categoryPages = new ShitTokCategoryPage[3];
    // The committed cover belongs to the current queue. The incoming page belongs to the drag.
    private ShitTokCategoryPage categoryPreview, categoryCover;
    private ShitTokCategoryStrip.Tab categoryDragFrom, categoryDragTarget;
    private ShitTokCategoryStrip.Tab[] categoryOrder;
    private int categoryDragDirection, categoryDragWidth;
    private float categoryDragProgress;
    private ValueAnimator categoryDragSettle;
    private boolean categorySettleCommits;
    private boolean categoryPreviewFading;
    private ValueAnimator categoryTapSlide;
    private ShitTokCategoryStrip.Tab categoryTapFrom, categoryTapTo;

    void bindCategoryStrip(ShitTokCategoryStrip strip) {
        categoryStrip = strip;
        strip.driveTransitions(this::applyContentPreference);
        if (categoryPages[0] != null) return;
        for (int i = 0; i < categoryPages.length; i++) {
            categoryPages[i] = new ShitTokCategoryPage(activity);
            addView(categoryPages[i], indexOfChild(initialProgress), new FrameLayout.LayoutParams(-1, -1));
        }
        scheduleCategoryPages();
    }

    private final Runnable stagePages = this::stageCategoryPages;

    private void stageCategoryPages() {
        if (closed || !active || !hostResumed || categoryStrip == null || categoryDragTarget != null
                || !isAttachedToWindow() || activity.isDestroyed()) return;
        ShitTokCategoryStrip.Tab current = ShitTokCategoryStrip.Tab.selected(activity);
        for (ShitTokCategoryStrip.Tab tab : ShitTokCategoryStrip.primaryOrder(activity)) {
            if (tab != current) bindCategoryPage(tab, categoryPreviewItem(tab.preference), true);
        }
    }

    private void scheduleCategoryPages() {
        if (categoryStrip == null || closed) return;
        removeCallbacks(stagePages);
        post(stagePages);
    }

    private ShitTokCategoryPage bindCategoryPage(ShitTokCategoryStrip.Tab tab, NativeContentItem item,
                                                 boolean stage) {
        ShitTokCategoryPage page = categoryPages[tabOrder(tab.preference)];
        int bottom = portraitViewportBottomInset();
        String url = item == null ? "" : item.url;
        CategoryFrame retained = categoryFrames.get(tab.preference);
        Bitmap frame = retained != null && retained.fits(url, pager.getWidth(), pager.getHeight(), bottom)
                ? retained.bitmap : null;
        // Revalidate identity at entry even if a mix, block or cache expiry raced staging.
        // Never initiate a Glide request or change the pager hierarchy from MOVE.
        if (frame == null && page.tab() == tab && page.hasPosterRequest(url, bottom)) return page;
        if (stage || page.tab() != tab || !page.matches(url) || frame != page.frame()) {
            GlideUrl poster = !stage || frame != null || item == null || item.imageUrl.isEmpty()
                    ? null : imageWithHeaders(item.imageUrl, url);
            page.bind(tab, url, frame, poster, item != null && item.aspectRatioHint > 1.1f, bottom);
        }
        return page;
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (categoryDragTarget == null) {
            super.dispatchDraw(canvas);
            return;
        }
        int save = canvas.save();
        canvas.clipRect(0, 0, getWidth(), getHeight());
        super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
    }

    private int horizontalSequence;

    private boolean beginCategoryDrag(float dx, long eventTime) {
        if (categoryStrip == null || categoryDragTarget != null
                || departingCategoryFrame != null || !active || !hostResumed || closed
                || isPaging() || interactionOverlayOpen() || pager.getWidth() <= 0) return false;
        ShitTokCategoryStrip.Tab from = ShitTokCategoryStrip.Tab.selected(activity);
        categoryOrder = ShitTokCategoryStrip.primaryOrder(activity);
        ShitTokCategoryStrip.Tab target = ShitTokHorizontalSwipe.destination(categoryOrder, from, dx);
        if (target == null) return false;
        if (galleryReturnWatch != null) resetCreatorSwipePreview();
        categoryDragFrom = from;
        categoryDragWidth = pager.getWidth();
        showCategoryPreview(target, dx);
        post(this::copyOutgoingCategory);
        if (ShitTokPoolDiagnostics.isEnabled()) {
            int sequence = ++horizontalSequence;
            androidx.core.view.OneShotPreDrawListener.add(this, () -> {
                if (sequence == horizontalSequence && categoryDragTarget != null)
                    ShitTokPoolDiagnostics.record("horizontalPreDraw", "intentMs="
                            + (SystemClock.uptimeMillis() - eventTime));
            });
            ShitTokPoolDiagnostics.record("horizontalStart", "retained=" + (categoryPreview.frame() != null)
                    + " artwork=" + (categoryPreview.getDrawable() != null));
        }
        return true;
    }

    private void showCategoryPreview(ShitTokCategoryStrip.Tab target, float dx) {
        if (categoryDragTarget != null) categoryPreview.setVisibility(View.INVISIBLE);
        categoryDragTarget = target;
        categoryDragDirection = dx > 0 ? 1 : -1;
        categoryPreview = bindCategoryPage(target, categoryPreviewItem(target.preference), false);
        categoryPreview.setVisibility(View.VISIBLE);
    }

    private void trackCategoryDrag(float dx) {
        if (dx * categoryDragDirection < 0) {
            ShitTokCategoryStrip.Tab other = ShitTokHorizontalSwipe.destination(categoryOrder, categoryDragFrom, dx);
            if (other != null) showCategoryPreview(other, dx);
        }
        updateCategoryDrag(ShitTokHorizontalSwipe.progress(dx, categoryDragDirection, categoryDragWidth));
    }

    private NativeContentItem categoryPreviewItem(ContentPreference mode) {
        ShitTokFeedSessionStore.Session session = feedSessions.get(ShitTokSourceMode.ALL, mode);
        if (session != null) {
            NativeContentItem selected = session.queue.get(session.selectedIndex);
            return eligibleCategoryPreview(selected, mode) ? selected : null;
        }
        long now = SystemClock.elapsedRealtime();
        for (ShitTokWarmCategoryCache.Entry entry : warmCategories.peek(ShitTokSourceMode.ALL, mode)) {
            if (now - entry.at <= ShitTokWarmCategoryCache.MAX_AGE_MS
                    && eligibleCategoryPreview(entry.item, mode)) return entry.item;
        }
        return null;
    }

    private boolean eligibleCategoryPreview(NativeContentItem item, ContentPreference mode) {
        return !hiddenUrls.contains(item.url) && !blockedForCategory(blockedCreatorKeys, item, mode)
                && (mode != ContentPreference.ALL || ChaosMix.allows(activity, item))
                && ShitTokContentPreference.allowsCreator(activity, mode, item)
                && (mode != ContentPreference.FOLLOWING || eligiblePreference(item, mode));
    }

    private boolean blockedForCategory(Set<String> blocked, NativeContentItem item, ContentPreference mode) {
        if (blocked.isEmpty()) return false;
        // A Following album's creator can live in the saved gallery spec alone.
        // Check the destination even before its queue becomes active.
        if (mode == ContentPreference.FOLLOWING) {
            CreatorGallerySpec followed = followingCreators.get(item.url);
            if (followed != null && blocked.contains(ShitTokBlockedCreatorStore.keyForName(followed.item.title)))
                return true;
        }
        return ShitTokBlockedCreatorStore.isBlocked(blocked, item);
    }

    private boolean categoryCopyPending;

    private void copyOutgoingCategory() {
        if (categoryCopyPending || io.isShutdown() || categoryDragTarget == null || pendingCategoryActivation
                || closed || !hostResumed || !active || queueSources != ShitTokSourceMode.ALL
                || !hasSelectedPage() || queuePreference == null) return;
        ChaosHolder holder = holderAt(selectedPosition);
        String url = items.get(selectedPosition).url;
        if (holder == null || !playbackOwner.hasRenderedFrame(url, holder.playerView)) return;
        int token = playbackOwner.token(url), selection = categorySelectionVersion, generation = feedGeneration;
        int width = pager.getWidth(), height = pager.getHeight(), bottom = portraitViewportBottomInset();
        ContentPreference mode = queuePreference;
        View surface = holder.playerView.getVideoSurfaceView();
        if (!(surface instanceof android.view.TextureView)) return;
        android.graphics.SurfaceTexture texture = ((android.view.TextureView) surface).getSurfaceTexture();
        categoryCopyPending = ShitTokTransitionSnapshotStore.copyCategoryFrame(
                pager, holder.mediaLayer, surface, holder.liveAmbientBackdrop.getVisibility() == VISIBLE
                        || holder.ambientBackdrop.getVisibility() == VISIBLE, io, frame -> {
                    categoryCopyPending = false;
                    boolean valid = frame != null && !closed && active && hostResumed
                            && selection == categorySelectionVersion && generation == feedGeneration
                            && queuePreference == mode && holder == holderAt(selectedPosition)
                            && token == playbackOwner.token(url) && holder.playerView.getVideoSurfaceView() == surface
                            && texture != null && texture == ((android.view.TextureView) surface).getSurfaceTexture()
                            && playbackOwner.hasRenderedFrame(url, holder.playerView)
                            && pager.getWidth() == width && pager.getHeight() == height
                            && bottom == portraitViewportBottomInset();
                    if (valid) categoryFrames.put(mode, new CategoryFrame(url, frame, width, height, bottom));
                    else if (frame != null) frame.recycle();
                    ShitTokPoolDiagnostics.record("horizontalCopy", valid ? "accepted" : "unavailableOrStale");
                });
    }

    private Bitmap rememberCategoryFrame(ContentPreference mode, String url) {
        if (url == null) return null;
        ChaosHolder holder = holderAt(selectedPosition);
        if (categoryStrip == null || holder == null
                || !playbackOwner.hasRenderedFrame(url, holder.playerView)) return null;
        Bitmap frame = ShitTokTransitionSnapshotStore.captureCategoryFrame(
                pager, holder.mediaLayer, holder.playerView.getVideoSurfaceView(),
                holder.liveAmbientBackdrop.getVisibility() == View.VISIBLE
                        || holder.ambientBackdrop.getVisibility() == View.VISIBLE);
        if (frame != null && queueSources == ShitTokSourceMode.ALL)
            categoryFrames.put(mode, new CategoryFrame(url, frame, pager.getWidth(), pager.getHeight(),
                    portraitViewportBottomInset()));
        return frame;
    }

    private void updateCategoryDrag(float progress) {
        categoryDragProgress = progress;
        float width = categoryDragDirection * categoryDragWidth;
        float offset = width * progress;
        translateCurrentPage(offset);
        categoryPreview.setTranslationX(offset - width);
        categoryStrip.setCategoryDrag(categoryDragFrom, categoryDragTarget, progress,
                categoryDragSettle != null && categorySettleCommits);
    }

    private void settleCategoryDrag(boolean commit, float velocity) {
        if (categoryDragTarget == null) return;
        float end = commit ? 1f : 0f;
        if (!ZeroChillMotion.animationsEnabled(activity) || end == categoryDragProgress) {
            updateCategoryDrag(end);
            finishCategoryDrag(commit);
            return;
        }
        ValueAnimator settle = ValueAnimator.ofFloat(categoryDragProgress, end);
        categoryDragSettle = settle;
        categorySettleCommits = commit;
        float distance = Math.abs(end - categoryDragProgress) * categoryDragWidth;
        float speed = velocity * categoryDragDirection * (commit ? 1f : -1f);
        long duration = ShitTokHorizontalSwipe.settleDuration(distance, speed,
                getResources().getDisplayMetrics().density);
        settle.setDuration(duration);
        float slope = speed * duration / (1_000f * distance);
        long started = SystemClock.elapsedRealtime();
        settle.setInterpolator(t -> ShitTokHorizontalSwipe.settleFraction(t, slope));
        settle.addUpdateListener(animation -> updateCategoryDrag((float) animation.getAnimatedValue()));
        settle.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (categoryDragSettle != settle) return;
                categoryDragSettle = null;
                ShitTokPoolDiagnostics.timing("Category gesture settle", SystemClock.elapsedRealtime() - started);
                finishCategoryDrag(commit);
            }
        });
        settle.start();
        if (commit) {
            ShitTokCategoryStrip.Tab target = categoryDragTarget;
            post(() -> {
                if (categoryDragSettle == settle && target == categoryDragTarget)
                    prepareCategoryLanding(target);
            });
        }
    }

    // A single sample-range standby can overlap a committed slide without moving the
    // selected lease, attaching another surface or granting a second audio permission.
    private void prepareCategoryLanding(ShitTokCategoryStrip.Tab target) {
        if (closed || pendingCategoryActivation || !active || !hostResumed
                || !ChaosPreloadPolicy.allowsLookAhead(activity) || !playbackOwner.allowsSpeculativeWork()) return;
        ContentPreference mode = target.preference;
        NativeContentItem item = categoryPreviewItem(mode);
        if (item == null || !categoryPreview.matches(item.url)
                || playbackOwner.hasPreparedReturnLease(item.url)) return;
        ShitTokFeedSessionStore.Session saved = feedSessions.get(ShitTokSourceMode.ALL, mode);
        CrazyShitRepository.StreamInfo stream = saved == null ? null : saved.streams.get(item.url);
        if (saved == null) {
            for (ShitTokWarmCategoryCache.Entry entry : warmCategories.peek(ShitTokSourceMode.ALL, mode)) {
                if (item.url.equals(entry.item.url)) { stream = entry.stream; break; }
            }
        }
        if (stream != null) playbackOwner.prepareCategoryStandby(item.url, stream, saved == null ? 0L : saved.positionMs);
    }

    private void finishCategoryDrag(boolean commit) {
        if (!commit) {
            clearCategoryDrag();
            tryPendingAutoAdvance();
            return;
        }
        ShitTokCategoryStrip.Tab destination = categoryDragTarget;
        clearCategoryCover();
        categoryCover = categoryPreview;
        if (ShitTokPoolDiagnostics.isEnabled())
            ShitTokPoolDiagnostics.record("horizontalCommit", "cover=" + (categoryCover.getDrawable() != null));
        categoryDragTarget = categoryDragFrom = null;
        translateCurrentPage(0f);
        categoryStrip.selectTab(destination);
        categoryStrip.setCategoryDrag(null, null, 0f);
        scheduleCategoryPages();
        if (!deferredUiApplies.isEmpty()) post(this::applyDeferredUi);
    }

    private void stopCategorySettle() {
        if (categoryDragSettle == null) return;
        ValueAnimator interrupted = categoryDragSettle;
        categoryDragSettle = null;
        interrupted.cancel();
    }

    private void clearCategoryCover() {
        if (categoryCover == null) return;
        categoryPreviewFading = false;
        categoryCover.animate().withEndAction(null).cancel();
        categoryCover.setVisibility(INVISIBLE);
        categoryCover.setAlpha(1f);
        categoryCover.setTranslationX(0f);
        categoryCover = null;
    }

    private void clearCategoryDrag() {
        if (categoryDragTarget == null) return;
        ShitTokPoolDiagnostics.record("horizontalCancel", "");
        categoryDragTarget = categoryDragFrom = null;
        stopCategorySettle();
        categoryStrip.setCategoryDrag(null, null, 0f);
        translateCurrentPage(0f);
        categoryPreview.setVisibility(View.INVISIBLE);
        setFeedPagingEnabled(active && hostResumed && !closed && !searchCoverActive
                && !pendingCategoryActivation && pinchingHolder == null && !interactionOverlayOpen());
        scheduleCategoryPages();
        if (!deferredUiApplies.isEmpty()) post(this::applyDeferredUi);
    }

    private void translateCurrentPage(float offset) {
        pager.setTranslationX(offset);
        if (categoryCover != null) categoryCover.setTranslationX(offset);
        initialProgress.setTranslationX(offset);
        empty.setTranslationX(offset);
    }

    /** Tabs animate only the feed content; the header and dock never move. */
    static int horizontalPreferenceDirection(ContentPreference from, ContentPreference to) {
        return Integer.compare(tabOrder(to), tabOrder(from)) < 0 ? -1 : 1;
    }

    private static int tabOrder(ContentPreference value) {
        if (value == ContentPreference.FOLLOWING) return 1;
        return value == ContentPreference.ALL ? 2 : 0;
    }

    private void beginHorizontalCategorySlide(ContentPreference from, ContentPreference to, Bitmap retained) {
        horizontalCategoryDirection = horizontalPreferenceDirection(from, to);
        categoryTapFrom = ShitTokCategoryStrip.Tab.forPreference(from);
        categoryTapTo = ShitTokCategoryStrip.Tab.forPreference(to);
        stopCategoryTapSlide();
        if (departingCategoryFrame != null) {
            // Rapid tabs keep the one frozen outgoing frame until the latest feed is ready.
            departingCategoryFrame.animate().withEndAction(null).cancel();
            departingCategoryFrame.setTranslationX(0f);
            pager.animate().withEndAction(null).cancel();
            pager.setTranslationX(0f);
            updateCategoryTapHeader(0f);
            return;
        }
        if (!sourceRequestsEnabled || !ZeroChillMotion.animationsEnabled(activity)
                || !active || !hostResumed || pager.getWidth() <= 0 || !isAttachedToWindow()) return;
        Bitmap image = retained;
        if (image == null) {
            ChaosHolder current = holderAt(selectedPosition);
            View surface = current == null ? null : current.playerView.getVideoSurfaceView();
            String token = ShitTokTransitionSnapshotStore.beginCapture(activity, pager, surface);
            image = ShitTokTransitionSnapshotStore.snapshot(token);
            ShitTokTransitionSnapshotStore.remove(token);
        }
        if (image == null) return;
        ImageView snapshot = new ImageView(activity);
        snapshot.setImageBitmap(image);
        snapshot.setScaleType(ImageView.ScaleType.FIT_XY);
        snapshot.setBackgroundColor(Color.BLACK);
        snapshot.setClickable(true);
        snapshot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(snapshot, new FrameLayout.LayoutParams(-1, -1));
        departingCategoryFrame = snapshot;
        initialProgress.bringToFront();
        updateCategoryTapHeader(0f);
    }

    private void updateCategoryTapHeader(float progress) {
        if (categoryStrip == null || categoryTapFrom == null) return;
        categoryStrip.setCategoryDrag(categoryTapFrom, categoryTapTo, progress, true);
    }

    private void stopCategoryTapSlide() {
        if (categoryTapSlide == null) return;
        ValueAnimator old = categoryTapSlide;
        categoryTapSlide = null;
        old.cancel();
    }

    private void revealCategoryAfterFrame(int selection) {
        if (departingCategoryFrame == null && categoryCover == null) return;
        ChaosHolder holder = holderAt(selectedPosition);
        if (holder != null && (playbackOwner.hasRenderedFrame(selectedUrl, holder.playerView)
                || categoryCover != null && categoryCover.getDrawable() == null
                && holder.poster.getDrawable() instanceof android.graphics.drawable.BitmapDrawable)) {
            finishHorizontalCategorySlide();
        } else {
            // Preserve the existing animation duration. Keep the outgoing card while the
            // actual frame arrives, with a bounded fallback for paused or failing videos.
            postDelayed(() -> {
                if (selection != categorySelectionVersion || pendingCategoryActivation) return;
                ChaosHolder current = holderAt(selectedPosition);
                if (categoryCover == null || current != null && (current.failurePending
                        || (current.userPaused || categoryCover.getDrawable() == null)
                        && current.poster.getDrawable() instanceof android.graphics.drawable.BitmapDrawable
                        || playbackOwner.hasRenderedFrame(selectedUrl, current.playerView))) {
                    finishHorizontalCategorySlide();
                }
            }, categoryCover != null ? 1_000L : 200L);
        }
    }

    private void finishHorizontalCategorySlide() {
        if (categoryCover != null) {
            if (pendingCategoryActivation || categoryPreviewFading) return;
            ChaosHolder holder = holderAt(selectedPosition);
            if (holder == null || !holder.isBoundTo(selectedUrl, selectedPosition)) return;
            View surface = holder.playerView.getVideoSurfaceView();
            if (holder.root.isLayoutRequested() || (surface != null && surface.isLayoutRequested())) {
                int selection = categorySelectionVersion;
                pager.postOnAnimation(() -> {
                    if (categoryCover != null && selection == categorySelectionVersion) finishHorizontalCategorySlide();
                });
                return;
            }
            categoryPreviewFading = true;
            if (ZeroChillMotion.animationsEnabled(activity)) {
                categoryCover.animate().alpha(0f).setDuration(80L)
                        .withEndAction(this::clearCategoryCover).start();
            } else clearCategoryCover();
            return;
        }
        final ImageView old = departingCategoryFrame;
        if (old == null || categoryTapSlide != null) return;
        final long started = android.os.SystemClock.elapsedRealtime();
        final int selection = categorySelectionVersion;
        int width = pager.getWidth();
        if (!ZeroChillMotion.animationsEnabled(activity) || width <= 0 || !isAttachedToWindow()) {
            cancelHorizontalCategorySlide();
            return;
        }
        final int delta = horizontalCategoryDirection * width;
        pager.animate().withEndAction(null).cancel();
        old.animate().withEndAction(null).cancel();
        pager.setTranslationX(delta);
        old.setTranslationX(0f);
        ValueAnimator slide = ValueAnimator.ofFloat(0f, 1f);
        categoryTapSlide = slide;
        slide.setDuration(240L);
        slide.setInterpolator(ZeroChillMotion.EASE_OUT);
        slide.addUpdateListener(animation -> {
            float progress = (float) animation.getAnimatedValue();
            old.setTranslationX(-delta * progress);
            pager.setTranslationX(delta * (1f - progress));
            updateCategoryTapHeader(progress);
        });
        slide.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (categoryTapSlide == slide && categorySelectionVersion == selection) {
                    ShitTokPoolDiagnostics.timing("Category slide", SystemClock.elapsedRealtime() - started);
                    cancelHorizontalCategorySlide();
                }
            }
        });
        slide.start();
    }

    private void cancelHorizontalCategorySlide() {
        endPageTouch();
        clearCategoryDrag();
        clearCategoryCover();
        stopCategoryTapSlide();
        categoryTapFrom = categoryTapTo = null;
        if (categoryStrip != null) categoryStrip.setCategoryDrag(null, null, 0f);
        if (departingCategoryFrame != null) {
            ImageView old = departingCategoryFrame;
            departingCategoryFrame = null;
            old.animate().withEndAction(null).cancel();
            old.setImageDrawable(null);
            removeView(old);
        }
        if (pager != null) {
            pager.animate().withEndAction(null).cancel();
            pager.setTranslationX(0f);
        }
    }

    /** One queue, timestamp, and pause state per preference tab; only one player stays active. */
    private void applyContentPreference() {
        if (closed) return;
        ContentPreference current = ShitTokContentPreference.get(activity);
        ShitTokSourceMode currentSources = ShitTokSourceMode.get(activity);
        updateSourceControlVisibility();
        if (queuePreference == null) {
            queuePreference = current;
            queueSources = currentSources;
            sourceMixer.preferencePreparation.select(currentSources.key(current));
            return;
        }
        if (queuePreference == current && queueSources == currentSources) return;
        if (galleryReturnWatch != null || creatorGalleryHandoff) resetCreatorSwipePreview();
        boolean swipeHandoff = categoryCover != null && categoryCover.tab() != null
                && categoryCover.tab().preference == current
                && currentSources == ShitTokSourceMode.ALL;
        Bitmap visibleStill = categoryCover == null ? null : categoryCover.frame();
        if (!swipeHandoff) {
            endPageTouch();
            clearCategoryDrag();
            clearCategoryCover();
        }
        String selection = currentSources.key(current);
        if (!selection.equals(invalidatedSelection)) {
            invalidatedSelection = selection;
            resetPreferencePreparationHealth();
            sourceMixer.switchPreference(currentSources, current);
            cancelInventoryBatch();
        }
        if (isPaging()) { deferUiApply(this::applyContentPreference); return; }
        resetDeferredReturnDiscovery();
        clearVerticalFrameTiming();
        categoryTapAtMs = android.os.SystemClock.elapsedRealtime();
        beginQueueUpdate();
        try {
            ContentPreference previous = queuePreference;
            String outgoingSelectedForParking = !pendingCategoryActivation && hasSelectedPage()
                    ? items.get(selectedPosition).url : null;
            // A rapid tap whose feed never activated must not overwrite its earlier checkpoint.
            if (!pendingCategoryActivation && hasSelectedPage()) {
                String outgoingUrl = items.get(selectedPosition).url;
                ExoPlayer outgoingPlayer = playbackOwner.player(outgoingUrl);
                long currentTime = outgoingPlayer == null ? 0L
                        : Math.max(0L, outgoingPlayer.getCurrentPosition());
                // Keep a remembered position if the returning player is still at
                // zero or not yet prepared. Never replace it with an empty lease.
                ShitTokFeedSessionStore.Session earlier =
                        feedSessions.get(queueSources, previous);
                long remembered = earlier != null && outgoingUrl.equals(earlier.selectedUrl)
                        ? earlier.positionMs : 0L;
                long position = currentTime > 0L
                        ? currentTime : Math.max(sessionResume.positionFor(outgoingUrl), remembered);
                if (outgoingPlayer != null) playbackOwner.remember(outgoingUrl, position);
                CrazyShitRepository.StreamInfo assigned = playbackOwner.stream(outgoingUrl);
                if (assigned != null) streamCache.putIfAbsent(outgoingUrl, assigned);
                feedSessions.save(queueSources, previous, items, selectedPosition, position,
                        playbackOwner.isUserPaused(outgoingUrl), streamCache);
            }
            // Only header taps need a frozen outgoing card. A drag already moved the live pager.
            Bitmap retained = swipeHandoff ? null : rememberCategoryFrame(previous, outgoingSelectedForParking);
            if (!swipeHandoff) beginHorizontalCategorySlide(previous, current, retained == null ? visibleStill : retained);
            // Preserve a READY outgoing player's media buffer after the transition snapshot.
            // This player stays muted and borrows the third slot until a swipe or short timeout.
            playbackOwner.parkSelectedForCategoryReturn(outgoingSelectedForParking);
            if (current == ContentPreference.FOLLOWING) checkFollowingFavorites();
            ShitTokFeedSessionStore.Session saved = feedSessions.get(currentSources, current);
            queuePreference = current;
            queueSources = currentSources;
            // A brand-new tab still needs a handoff gate until its first clip is ready.
            pendingCategoryActivation = true;
            pendingCategoryReturnUrl = saved == null ? "" : saved.selectedUrl;
            categorySelectionVersion++;
            clearResolutions();
            removeCallbacks(showCategoryWait);
            categoryWaitingVisible = false;
            empty.setVisibility(View.GONE);
            empty.setClickable(false);
            if (saved != null && currentSources == ShitTokSourceMode.ALL
                    && eligibleCategoryPreview(saved.queue.get(saved.selectedIndex), current)) {
                playbackOwner.holdCategoryStandbyForReturn(
                        saved.selectedUrl, saved.streams.get(saved.selectedUrl), saved.positionMs);
            } else {
                playbackOwner.holdCategoryStandbyForReturn("", null, 0L);
            }
            playbackOwner.cancelSilentReturnPrebuffer();
            playbackOwner.permission(false, chaosMuted);
            for (ChaosHolder holder : new ArrayList<>(playerHolders)) silencePlayer(holder.player);
            setFeedPagingEnabled(false);
            if (pendingCategoryActivation) postDelayed(showCategoryWait, 160L);
            syncLoadingIndicators();
            orientationAdmission.setCreatorFocused(currentSources.creatorInventory(current));
            orientationAdmission.setFollowing(current == ContentPreference.FOLLOWING);
            orientationAdmission.setLandscapeAllowed(
                    allowsLandscape(current));
            invalidatedSelection = null;
            ShitTokPoolDiagnostics.beginMode(currentSources, current);
            modeTailHits = modeRefills = modeDryRefills = 0;
            modeMinRunway = Integer.MAX_VALUE; modeBelowAt = modeBelowMs = 0;
            cancelPendingAutoAdvance();
            if (previous == ContentPreference.FOLLOWING) {
                for (NativeContentItem item : orientationPending)
                    if (!followingReady.contains(item)) followingReady.add(item);
            } else for (NativeContentItem item : orientationPending) sourceMixer.abandon(item);
            orientationPending.clear();
            consecutiveDryLoads = 0;
            refillDeferred = true;
            continuityWorkNeeded = true;

            // There is no shared historical pager across categories anymore.
            items.clear();
            streamCache.clear();
            sessionUrls.clear();
            sessionIdentities.clear();
            unplayable.clear();
            resolveRetried.clear();
            queueSelectedUrl = "";
            queueSelectedPosition = 0;
            if (saved != null) {
                for (NativeContentItem item : saved.queue) {
                    // These videos were already admitted to THIS category when saved.
                    // Re-running the current discovery filters would silently remove
                    // previously watched clips and shift the saved page index.
                    // User-hidden videos and newly blocked creators remain excluded.
                    if (item == null || item.url == null || hiddenUrls.contains(item.url)
                            || blockedForCategory(blockedCreatorKeys, item, current)
                            || excludedByFilter(item, current)
                            || (current == ContentPreference.FOLLOWING && !eligiblePreference(item, current))) continue;
                    items.add(item);
                    sessionUrls.add(item.url);
                    sessionIdentities.add(ShitTokContentIdentity.page(item.url));
                    CrazyShitRepository.StreamInfo stream = saved.streams.get(item.url);
                    if (stream != null) {
                        streamCache.put(item.url, stream);
                        sessionIdentities.add(ShitTokContentIdentity.media(stream.mediaUrl));
                    }
                }
                if (sessionUrls.contains(saved.selectedUrl)) {
                    queueSelectedUrl = saved.selectedUrl;
                    queueSelectedPosition = Math.max(0, indexOfUrl(saved.selectedUrl));
                    playbackOwner.remember(saved.selectedUrl, saved.positionMs);
                    playbackOwner.setUserPaused(saved.selectedUrl, saved.paused);
                } else {
                    pendingCategoryReturnUrl = "";
                }
            }
            seedWarmCategory();
            if (swipeHandoff && categoryCover != null && !categoryCover.matches(pendingCategoryReturnUrl)) {
                int index = indexOfUrl(pendingCategoryReturnUrl);
                bindCategoryPage(categoryCover.tab(), index >= 0 ? items.get(index) : null, false);
            }
            verifiedQueueEmpty = items.isEmpty();
            int returnIndex = indexOfUrl(pendingCategoryReturnUrl);
            CrazyShitRepository.StreamInfo returningStream = returnIndex < 0 ? null
                    : streamCache.get(pendingCategoryReturnUrl);
            boolean cachedReturn = returningStream != null
                    && returningStream.mediaUrl != null && !returningStream.mediaUrl.isEmpty();
            int queuedAhead = returnIndex < 0 ? 0 : items.size() - returnIndex - 1;
            if (ShitTokReturnBufferPriority.shouldDeferDiscovery(cachedReturn, queuedAhead)) {
                // Let the selected video buffer before starting optional catalog / orientation work.
                // The deadline runs even if a paused clip never renders a first frame.
                deferredReturnDiscoveryUrl = pendingCategoryReturnUrl;
                deferredReturnDiscoveryUntilMs = android.os.SystemClock.elapsedRealtime()
                        + ShitTokReturnBufferPriority.DISCOVERY_GRACE_MS;
                postDelayed(resumeReturnDiscovery, ShitTokReturnBufferPriority.DISCOVERY_GRACE_MS);
            }
            ShitTokPoolDiagnostics.record("categoryTap",
                    "cached=" + cachedReturn + " queuedAhead=" + queuedAhead
                            + " priority=" + (deferredReturnDiscoveryUntilMs != 0L));
            publishQueueChange(() -> adapter.notifyDataSetChanged());
        } finally {
            endQueueUpdate();
        }
        // Promote an existing READY lease before the replacement pager layout.
        // Defer new source construction so it cannot hold up the slide's final frame.
        if (hasMatchingPreparedReturn(pendingCategoryReturnUrl)) prebufferReturningCategory();
        else post(this::prebufferReturningCategory);
        sourceMixer.requestPreference(activity, () -> post(this::loadMorePool), false);
        post(this::loadMorePool);
        post(this::activatePendingCategory);
    }

    /** Adopt already verified inventory at the same queue boundary as a saved session. */
    private void seedWarmCategory() {
        if (!items.isEmpty()) return;
        for (ShitTokWarmCategoryCache.Entry entry : warmCategories.take(queueSources, queuePreference,
                android.os.SystemClock.elapsedRealtime())) {
            if (hiddenUrls.contains(entry.item.url) || !eligiblePreference(entry.item, queuePreference)
                    || isBlockedCreator(entry.item)) continue;
            streamCache.put(entry.item.url, entry.stream);
            appendUnique(Collections.singletonList(entry.item));
        }
        if (!items.isEmpty()) {
            pendingCategoryReturnUrl = items.get(0).url;
            queueSelectedUrl = pendingCategoryReturnUrl;
        }
    }

    private void publishWarmCategory(ShitTokSourceMode sources, ContentPreference mode,
            ShitTokOrientationAdmission.Result result) {
        if (closed || result.items.isEmpty()) return;
        warmCategories.save(sources, mode, result.items, result.streams, android.os.SystemClock.elapsedRealtime());
        scheduleCategoryPages();
        if ((mode == ContentPreference.FOLLOWING && queuePreference == ContentPreference.ALL
                || mode == ContentPreference.ALL && queuePreference == ContentPreference.FOLLOWING)
                && active && hostResumed && !searchCoverActive && !isPaging()
                && !poolLoading && usableUpcomingCount() >= 2 && ChaosPreloadPolicy.allowsLookAhead(activity)) {
            NativeContentItem starter = result.items.get(0);
            CrazyShitRepository.StreamInfo stream = result.streams.get(starter.url);
            if (stream != null && eligibleCategoryPreview(starter, mode))
                playbackOwner.prepareCategoryStandby(starter.url, stream, null);
        }
        if (!active || !hostResumed || !pendingCategoryActivation || queuePreference != mode
                || searchCoverActive || isPaging() || !items.isEmpty()) return;
        beginQueueUpdate();
        try {
            seedWarmCategory();
            if (!items.isEmpty()) publishQueueChange(() -> adapter.notifyDataSetChanged());
        } finally { endQueueUpdate(); }
        post(this::prebufferReturningCategory);
        post(this::activatePendingCategory);
    }

    private boolean hasMatchingPreparedReturn(String url) {
        if (url.isEmpty() || !playbackOwner.hasPreparedReturnLease(url)) return false;
        CrazyShitRepository.StreamInfo cached = streamCache.get(url);
        CrazyShitRepository.StreamInfo assigned = playbackOwner.stream(url);
        return cached != null && assigned != null && cached.mediaUrl != null
                && cached.mediaUrl.equals(assigned.mediaUrl);
    }

    /** Prepare one cached return clip without starting playback or a new player pool. */
    private void prebufferReturningCategory() {
        if (closed || !active || !hostResumed || searchCoverActive
                || !pendingCategoryActivation || pendingCategoryReturnUrl.isEmpty()) return;
        String url = pendingCategoryReturnUrl;
        int index = indexOfUrl(url);
        if (index < 0 || !eligiblePreference(items.get(index), queuePreference)
                || unplayable.contains(url)) return;
        CrazyShitRepository.StreamInfo stream = streamCache.get(url);
        if (stream == null || stream.mediaUrl == null || stream.mediaUrl.isEmpty()) return;
        // Reusing a retained READY lease is cheaper than even silent re-preparation.
        // One selected lease, no preloaded neighbors. The regular vertical
        // playlist neighbors are acquired when the category becomes active.
        playbackOwner.select(url, null, null, false);
        boolean reused = hasMatchingPreparedReturn(url);
        playbackOwner.timeCategoryResume(url, categoryTapAtMs, reused);
        if (reused) {
            ShitTokPoolDiagnostics.record("categoryRetainedReturnHit",
                    "bufferedMs=" + playbackOwner.selectedBufferedMs());
        } else if (playbackOwner.prebufferSelectedReturn(url, stream)) {
            ShitTokPoolDiagnostics.record("categoryReturnPrebuffer", "");
        }
        // A pending lease will invoke onLeaseChanged and retry this once ready.
    }

    /** Restore the selected clip before its queued successors, not a fresh random batch. */
    private boolean restoreCategoryCheckpoint(ShitTokCategoryReturnCache.Checkpoint checkpoint) {
        if (checkpoint == null) return false;
        boolean selectedAlreadyVisible = checkpoint.selectedUrl.equals(selectedUrl)
                && hasSelectedPage() && eligiblePreference(items.get(selectedPosition), queuePreference);
        for (ShitTokCategoryReturnCache.Entry entry : checkpoint.entries) {
            if (entry.item == null || entry.item.url == null
                    || !eligiblePreference(entry.item, queuePreference)
                    || !eligibleVideoAspect(entry.item.aspectRatioHint)) continue;
            String url = entry.item.url;
            if (entry.stream != null) streamCache.put(url, entry.stream);
            int existing = indexOfUrl(url);
            // Preserve existing queue positions. Moving an earlier bookmark
            // into the active index can shift the old selection forward and
            // cause the return handoff to skip the saved URL altogether.
            if (existing < 0) {
                // Only re-admit clips the user explicitly left in this category.
                // Other unseen-first/anti-repeat rules are unchanged.
                sessionUrls.remove(url);
                sessionIdentities.remove(ShitTokContentIdentity.page(url));
                if (entry.stream != null)
                    sessionIdentities.remove(ShitTokContentIdentity.media(entry.stream.mediaUrl));
                int before = items.size();
                appendUnique(java.util.Collections.singletonList(entry.item));
                if (items.size() > before)
                    publishQueueChange(() -> adapter.notifyItemRangeInserted(before, items.size() - before));
            }
        }
        if (!checkpoint.entries.isEmpty()) post(this::activatePendingCategory);
        return selectedAlreadyVisible;
    }

    static int firstReadyCategoryIndex(List<NativeContentItem> queue, int after,
            java.util.function.Predicate<NativeContentItem> eligible,
            java.util.function.Predicate<NativeContentItem> ready) {
        for (int i = Math.max(0, after + 1); i < queue.size(); i++)
            if (eligible.test(queue.get(i)) && ready.test(queue.get(i))) return i;
        return -1;
    }

    static int savedCategoryReturnIndex(List<NativeContentItem> queue, String savedUrl,
            java.util.function.Predicate<NativeContentItem> eligible) {
        if (queue == null || savedUrl == null || savedUrl.isEmpty()) return -1;
        for (int i = 0; i < queue.size(); i++)
            if (savedUrl.equals(queue.get(i).url) && eligible.test(queue.get(i))) return i;
        return -1;
    }

    private void activatePendingCategory() {
        if (!pendingCategoryActivation || closed || !active || !hostResumed
                || searchCoverActive || isPaging() || queueUpdateDepth > 0) return;
        // Waiting for an admitted page alone can flash black while its URL still resolves.
        // Prefer a ready video from this category and prepare missing ones in the background.
        int next = -1;
        if (!pendingCategoryReturnUrl.isEmpty()) {
            int savedIndex = savedCategoryReturnIndex(items, pendingCategoryReturnUrl,
                    item -> eligiblePreference(item, queuePreference));
            if (savedIndex >= 0) {
                if (!unplayable.contains(pendingCategoryReturnUrl)) {
                    CrazyShitRepository.StreamInfo savedStream = streamCache.get(pendingCategoryReturnUrl);
                    if (savedStream == null || savedStream.mediaUrl == null || savedStream.mediaUrl.isEmpty()) {
                        resolveAt(savedIndex);
                        return;
                    }
                    next = savedIndex;
                }
            }
            if (next < 0) pendingCategoryReturnUrl = "";
        }
        if (next < 0) next = firstReadyCategoryIndex(items, -1,
                item -> eligiblePreference(item, queuePreference),
                item -> {
                    CrazyShitRepository.StreamInfo stream = streamCache.get(item.url);
                    return stream != null && stream.mediaUrl != null && !stream.mediaUrl.isEmpty();
                });
        if (next < 0) {
            for (int i = 0; i < items.size(); i++) {
                NativeContentItem candidate = items.get(i);
                if (eligiblePreference(candidate, queuePreference)
                        && !unplayable.contains(candidate.url)) {
                    resolveAt(i);
                    break;
                }
            }
            return;
        }
        RecyclerView recycler = pagerRecycler();
        if (recycler != null && recycler.hasPendingAdapterUpdates()) {
            pager.postOnAnimation(this::activatePendingCategory);
            return;
        }
        pendingCategoryActivation = false;
        pendingCategoryReturnUrl = "";
        if (categoryTapAtMs != 0L) {
            ShitTokPoolDiagnostics.record("categoryActivated",
                    "elapsedMs=" + (android.os.SystemClock.elapsedRealtime() - categoryTapAtMs));
        }
        removeCallbacks(showCategoryWait);
        categoryWaitingVisible = false;
        syncLoadingIndicators();
        if (categoryCover != null && !categoryCover.matches(items.get(next).url))
            bindCategoryPage(categoryCover.tab(), items.get(next), false);
        setFeedPagingEnabled(!searchCoverActive && categoryDragTarget == null);
        if (next == selectedPosition) {
            // Returning to the same URL requires explicit permission restoration:
            // ViewPager2 emits no selection callback for an unchanged index.
            reconcilePlaybackWindow();
            playSelected();
        } else {
            pager.setCurrentItem(next, false);
        }
        int selection = categorySelectionVersion;
        pager.postOnAnimation(() -> {
            if (selection == categorySelectionVersion) revealCategoryAfterFrame(selection);
        });
    }

    private void pruneIncompatibleHistory() {
        ContentPreference mode = ShitTokContentPreference.get(activity);
        if (!creatorInventory() || isPaging()) return;
        beginQueueUpdate();
        try {
        ArrayList<Integer> removed = new ArrayList<>();
        for (int i = selectedPosition - 1; i >= 0; i--) {
            NativeContentItem item = items.get(i);
            if (eligiblePreference(item, mode)) continue;
            releaseFutureHolder(item.url);
            streamCache.remove(item.url);
            items.remove(i);
            selectedPosition--;
            removed.add(i);
        }
        if (removed.isEmpty()) return;
        // Targeted removals retain the current holder/URL lease while shifting its position.
        syncHolderPositionsAfterQueuePrune();
        publishQueueChange(() -> { for (int index : removed) adapter.notifyItemRemoved(index); });
        pager.setCurrentItem(selectedPosition, false);
        plannedPosition = -1;
        } finally { endQueueUpdate(); }
    }

    private void releaseFutureHolder(String url) {
        for (ChaosHolder holder : new ArrayList<>(playerHolders))
            if (holder.item != null && url.equals(holder.item.url)) holder.releasePlayer();
    }

    private int upcomingPreferenceCount() {
        int count = 0;
        ContentPreference mode = ShitTokContentPreference.get(activity);
        for (int i = selectedPosition + 1; i < items.size(); i++)
            if (sourceMixer.matchesPreference(items.get(i), mode)) count++;
        return count;
    }

    private long preferencePreparationHealthySince;

    private void resetPreferencePreparationHealth() {
        preferencePreparationHealthySince = 0L;
        sourceMixer.preferencePreparation.playbackHealthy(false);
    }

    private void maybePrepareUnopenedPreference() {
        ExoPlayer selectedPlayer = hasSelectedPage() ? playbackOwner.player(items.get(selectedPosition).url) : null;
        ChaosHolder selectedHolder = holderAt(selectedPosition);
        if (pendingCategoryActivation || isPaging() || interactionOverlayOpen() || selectedHolder == null
                || selectedHolder.failurePending || selectedHolder.maintenanceFailure
                || deferredReturnDiscoveryUntilMs != 0L || selectedPlayer == null
                || !playbackOwner.allowsSpeculativeWork() || !selectedPlayer.isPlaying()
                || selectedPlayer.getPlaybackState() != Player.STATE_READY
                || playbackOwner.selectedBufferedMs() < 4_000L || usableUpcomingCount() == 0
                || !ChaosPreloadPolicy.allowsLookAhead(activity)) {
            resetPreferencePreparationHealth();
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if (preferencePreparationHealthySince == 0L) preferencePreparationHealthySince = now;
        if (now - preferencePreparationHealthySince < 1_500L || poolLoading) return;
        sourceMixer.preferencePreparation.playbackHealthy(true);
        ShitTokSourceMode sources = queueSources;
        if (queuePreference == ContentPreference.ALL && usableUpcomingCount() >= 2
                && feedSessions.get(sources, ContentPreference.FOLLOWING) == null) {
            checkFollowingFavorites();
            if (requestFollowingInventory(true)) return;
        }
        Set<String> hidden = new HashSet<>(hiddenUrls);
        Set<String> blocked = new HashSet<>(blockedCreatorKeys);
        Set<String> recent = new HashSet<>(recentSet);
        for (ShitTokCategoryStrip.Tab tab : ShitTokCategoryStrip.Tab.values()) {
            if (tab.preference == queuePreference) continue;
            if (sourceMixer.preparePreference(activity, sources, tab.preference,
                    (mode, candidates, allowed) -> verifyPreferenceStarter(tab, sources, candidates,
                            hidden, blocked, recent, allowed),
                    () -> post(this::loadMorePool))) break;
        }
    }

    private ShitTokPreferencePreparation.Outcome verifyPreferenceStarter(ShitTokCategoryStrip.Tab tab,
            ShitTokSourceMode sources, List<NativeContentItem> candidates,
            Set<String> hidden, Set<String> blocked, Set<String> recent,
            java.util.function.BooleanSupplier allowed) {
        long started = android.os.SystemClock.elapsedRealtime();
        ArrayList<NativeContentItem> fresh = new ArrayList<>();
        for (NativeContentItem item : candidates) {
            String provider = ShitTokAspectPriority.sourceKey(item);
            if (tab == ShitTokCategoryStrip.Tab.CHAOS && !ChaosMix.allows(activity, item)) continue;
            if (!isMedia(item) || !ShitTokFeedSources.allows(tab, provider) || !sources.allowsSource(provider)
                    || !ShitTokContentPreference.allowsCreator(activity, tab.preference, item)
                    || !sourceMixer.matchesStarter(item, sources, tab.preference) || hidden.contains(item.url)
                    || ShitTokBlockedCreatorStore.isBlocked(blocked, item) || shouldDeferHistory(item, recent)) continue;
            fresh.add(item);
            if (fresh.size() == 3) break;
        }
        ShitTokOrientationAdmission.Result result = orientationAdmission.preparePreferenceStarter(fresh, item -> {
            if (!allowed.getAsBoolean() || !inventoryResolutionSlots.tryAcquire())
                throw new ShitTokOrientationAdmission.Deferred();
            long at = android.os.SystemClock.elapsedRealtime();
            try {
                CrazyShitRepository.StreamInfo stream = resolvePlayable(item);
                if (stream != null && seenStore.inHistory(item.url, stream.mediaUrl))
                    throw new ShitTokOrientationAdmission.Filtered();
                return stream;
            } finally {
                inventoryResolutionSlots.release();
                ShitTokPoolDiagnostics.record("preferenceStarterResolve",
                        tab.value + " ms=" + (android.os.SystemClock.elapsedRealtime() - at));
            }
        }, allowed, tab == ShitTokCategoryStrip.Tab.CHAOS);
        ShitTokPoolDiagnostics.record("preferenceStarterAdmission",
                tab.value + " ms=" + (android.os.SystemClock.elapsedRealtime() - started)
                        + " eligible=" + result.items.size());
        if (!result.items.isEmpty()) {
            post(() -> publishWarmCategory(sources, tab.preference, result));
            return ShitTokPreferencePreparation.Outcome.READY;
        }
        return result.deferred ? ShitTokPreferencePreparation.Outcome.DEFERRED
                : ShitTokPreferencePreparation.Outcome.MISS;
    }

    private void requestPreferenceCandidates() {
        if (searchCoverActive || queuePreference == ContentPreference.FOLLOWING) return;
        if (closed || !active || !hostResumed || !sourceRequestsEnabled) return;
        if (!needsContinuity()) return;
        sourceMixer.requestPreference(activity, () -> post(() -> {
            if (!closed && active && hostResumed) loadMorePool();
        }));
    }

    private boolean checkFollowingFavorites() {
        Set<String> names = CreatorFavoriteStore.names(activity);
        if (names.equals(followingFavoriteNames)) return false;
        feedSessions.remove(ShitTokSourceMode.ALL, ContentPreference.FOLLOWING);
        resetFollowing(false);
        return true;
    }

    private void resetFollowing(boolean refresh) {
        categoryFrames.remove(ContentPreference.FOLLOWING);
        scheduleCategoryPages();
        followingFavoriteNames = CreatorFavoriteStore.names(activity);
        sourceMixer.preferencePreparation.forgetAttempt(ShitTokSourceMode.ALL.key(ContentPreference.FOLLOWING));
        followingInventory = new FollowingInventory(activity, refresh);
        followingCreators.clear();
        followingReady.clear();
        followingVisited.clear();
        followingOrderPending = false;
        followingRetryAfter = 0L;
        warmCategories.remove(ShitTokSourceMode.ALL, ContentPreference.FOLLOWING);
        if (queuePreference != ContentPreference.ALL) playbackOwner.clearCategoryStandby();
        followingState = FollowingInventory.State.MORE;
    }

    private boolean requestFollowingInventory(boolean warm) {
        String key = ShitTokSourceMode.ALL.key(ContentPreference.FOLLOWING);
        reconsiderFollowingIndex(null);
        if (followingFetching || sourceMixer.preferencePreparation.owns(key)
                || followingState != FollowingInventory.State.MORE
                || android.os.SystemClock.elapsedRealtime() < followingRetryAfter) {
            if (!warm && queuePreference == ContentPreference.FOLLOWING) showFollowingStatus();
            return false;
        }
        if (followingInventory == null) resetFollowing(false);
        if (warm && followingFavoriteNames.isEmpty()) return false;
        FollowingInventory inventory = followingInventory;
        if (warm) {
            return sourceMixer.preferencePreparation.start(key, io,
                    () -> ChaosPreloadPolicy.allowsLookAhead(activity), job ->
                            refillFollowing(inventory, job::allowed, () -> !job.isForeground(), true),
                    () -> post(this::loadMorePool));
        }
        followingFetching = true;
        showFollowingStatus();
        io.execute(() -> refillFollowing(inventory,
                () -> ShitTokContentPreference.get(activity) == ContentPreference.FOLLOWING
                        && (verifiedQueueEmpty || orientationWorkAllowed),
                () -> false, false));
        return true;
    }

    private ShitTokPreferencePreparation.Outcome refillFollowing(FollowingInventory inventory,
            java.util.function.BooleanSupplier permitted, java.util.function.BooleanSupplier warm, boolean preparation) {
        java.util.function.BooleanSupplier allowed = () -> !closed && active && hostResumed
                && !searchCoverActive && followingInventory == inventory && !Thread.currentThread().isInterrupted()
                && permitted.getAsBoolean();
        FollowingInventory.State state = FollowingInventory.State.FAILED;
        boolean[] produced = {false}, prepared = {false};
        long started = android.os.SystemClock.elapsedRealtime();
        try {
            state = inventory.refill(allowed, warm, item -> seenStore.seen(item.url, item.sourceMediaUrl), candidates -> {
                produced[0] = true;
                ShitTokOrientationAdmission.Result starter = null;
                if (warm.getAsBoolean() && !prepared[0] && allowed.getAsBoolean()) {
                    ArrayList<NativeContentItem> clips = new ArrayList<>();
                    for (FollowingInventory.Candidate candidate : candidates) {
                        if (clips.size() == 3) break;
                        clips.add(candidate.item);
                    }
                    starter = orientationAdmission.preparePreferenceStarter(clips, item -> {
                        if (!allowed.getAsBoolean() || !inventoryResolutionSlots.tryAcquire())
                            throw new ShitTokOrientationAdmission.Deferred();
                        try { return resolvePlayable(item); }
                        finally { inventoryResolutionSlots.release(); }
                    }, allowed, true);
                    prepared[0] = !starter.items.isEmpty();
                }
                ShitTokOrientationAdmission.Result verified = starter;
                post(() -> {
                    if (closed || followingInventory != inventory) return;
                    for (FollowingInventory.Candidate candidate : candidates) {
                        followingCreators.putIfAbsent(candidate.item.url, candidate.creator);
                        followingReady.add(candidate.item);
                    }
                    if (verified != null) publishWarmCategory(ShitTokSourceMode.ALL, ContentPreference.FOLLOWING, verified);
                    if (queuePreference == ContentPreference.FOLLOWING) loadMorePool();
                });
            });
        } catch (RuntimeException failure) {
            ShitTokPoolDiagnostics.record("followingDiscoveryError", failure.getClass().getSimpleName());
        } finally {
            FollowingInventory.State outcome = state;
            boolean emitted = produced[0];
            ShitTokPoolDiagnostics.record("followingDiscovery",
                    "ms=" + (android.os.SystemClock.elapsedRealtime() - started)
                            + " clips=" + emitted + " warm=" + prepared[0] + " state=" + outcome);
            post(() -> {
                if (!preparation) followingFetching = false;
                if (closed || followingInventory != inventory) return;
                followingState = outcome;
                reconsiderFollowingIndex(null);
                if (!emitted && followingState == FollowingInventory.State.MORE)
                    followingRetryAfter = android.os.SystemClock.elapsedRealtime() + 750L;
                if (queuePreference == ContentPreference.FOLLOWING && active && hostResumed && !searchCoverActive) {
                    showFollowingStatus();
                    if (followingState == FollowingInventory.State.MORE)
                        postDelayed(this::loadMorePool, emitted ? 0L : 750L);
                    else if (!followingReady.isEmpty()) loadMorePool();
                }
            });
        }
        if (prepared[0]) return ShitTokPreferencePreparation.Outcome.READY;
        return allowed.getAsBoolean() ? ShitTokPreferencePreparation.Outcome.MISS
                : ShitTokPreferencePreparation.Outcome.DEFERRED;
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener followingIndexListener = (preferences, key) -> {
        if (closed || !reconsiderFollowingIndex(key)) return;
        if (queuePreference == ContentPreference.FOLLOWING && active && hostResumed && !searchCoverActive)
            loadMorePool();
    };

    private boolean reconsiderFollowingIndex(String key) {
        if (followingState != FollowingInventory.State.INDEX_PENDING || followingInventory == null
                || !followingInventory.indexChanged(key)) return false;
        followingState = FollowingInventory.State.MORE;
        followingRetryAfter = 0L;
        return true;
    }

    private void showFollowingStatus() {
        if (!items.isEmpty()) return;
        boolean loading = followingFetching || poolLoading || !followingReady.isEmpty()
                || followingState == FollowingInventory.State.MORE;
        initialProgress.setVisibility(loading ? View.VISIBLE : View.GONE);
        empty.setVisibility(loading ? View.GONE : View.VISIBLE);
        if (loading) return;
        if (categoryDragTarget == null && pageVelocity == null) cancelHorizontalCategorySlide();
        else clearCategoryCover();
        removeCallbacks(showCategoryWait);
        categoryWaitingVisible = false;
        String message;
        switch (followingState) {
            case NO_FAVORITES: message = "Save a favorite creator to see their videos here."; break;
            case INDEX_PENDING: message = "Favorite creator videos are still being prepared. Tap to retry."; break;
            case UNAVAILABLE: message = "Favorite creator sources are unavailable. Tap to retry."; break;
            case FAILED: message = "Couldn’t load favorite creator videos. Tap to retry."; break;
            case EMPTY: message = "No playable videos from your favorite creators. Tap to refresh."; break;
            default: message = "No playable videos found yet. Tap to keep looking."; break;
        }
        empty.setText(message);
        empty.setClickable(followingState != FollowingInventory.State.NO_FAVORITES);
    }

    // Six raw results from one creator don't give us six choices. Keep discovery
    // bounded even if one gallery is much faster or another is in cooldown.
    private boolean needsFollowingReserve() {
        int count = followingReady.size() + orientationPending.size();
        if (count < ShitTokRunwayPolicy.NORMAL) return true;
        if (count >= FollowingInventory.BATCH_SIZE || followingFavoriteNames.size() <= 1) return false;
        Set<String> creators = new HashSet<>();
        for (NativeContentItem clip : followingReady) {
            CreatorGallerySpec spec = followingCreators.get(clip.url);
            if (spec != null) creators.add(spec.sessionKey);
        }
        for (NativeContentItem clip : orientationPending) {
            CreatorGallerySpec spec = followingCreators.get(clip.url);
            if (spec != null) creators.add(spec.sessionKey);
        }
        return creators.size() < Math.min(ShitTokRunwayPolicy.NORMAL, followingFavoriteNames.size());
    }

    private void loadMorePool() {
        if (queueUpdateDepth > 0) { refillDeferred = true; return; }
        if (searchCoverActive) return;
    applyContentPreference();
    if (queuePreference == null) queuePreference = ShitTokContentPreference.get(activity);
    if (queuePreference != ShitTokContentPreference.get(activity) || queueSources != ShitTokSourceMode.get(activity)) return;
    if (deferredReturnDiscoveryUntilMs != 0L) {
        if (android.os.SystemClock.elapsedRealtime() < deferredReturnDiscoveryUntilMs) return;
        resetDeferredReturnDiscovery();
    }
    final boolean followingBatch = queuePreference == ContentPreference.FOLLOWING;
    if (followingBatch) {
        if (closed || !active || !hostResumed || !sourceRequestsEnabled) return;
        if (checkFollowingFavorites() && (!items.isEmpty() || poolLoading || !orientationPending.isEmpty())) {
            refresh();
            return;
        }
        if (!needsContinuity()) return;
        if (!poolLoading && needsFollowingReserve() && (items.isEmpty() || playbackOwner.allowsSpeculativeWork()))
            requestFollowingInventory(false);
        if (poolLoading || followingReady.isEmpty() && orientationPending.isEmpty() && !orientationAdmission.hasPending()) return;
    } else requestPreferenceCandidates();
    // A late matching result gets a bounded turn through the SAME admission gates even
    // when normal providers already filled the runway or left an orientation reservoir.
    final boolean preferenceBatch = followingBatch || creatorInventory()
            && (sourceMixer.hasPreference(queuePreference) || !orientationPending.isEmpty() || orientationAdmission.hasPending())
            && needsContinuity();
    if (creatorInventory() && !preferenceBatch) {
        ShitTokSourcePool.Health health = sourceMixer.preferenceHealth();
        if (items.isEmpty() && (health == ShitTokSourcePool.Health.EMPTY
                || health == ShitTokSourcePool.Health.FAILED || health == ShitTokSourcePool.Health.UNAVAILABLE)) {
            initialProgress.setVisibility(View.GONE);
            empty.setText("No verified " + queuePreference.label + " clips ready yet. Retrying…");
            empty.setVisibility(View.VISIBLE);
        }
        return;
    }
    // Source production, resolution and portrait inspection are background work. Do not hold
    // the startup handoff behind the first draw/post queue; UI application still waits for idle.
    if (closed || !active || !hostResumed || poolLoading || !sourceRequestsEnabled || !hasReservoirRoom(items.size(), selectedPosition)) return;
    continuityWorkNeeded = needsContinuity();
    boolean continuity = active && hostResumed && continuityWorkNeeded;
    if (!items.isEmpty() && !continuityWorkNeeded && !preferenceBatch) return;
    if (!creatorInventory() && continuity && consecutiveDryLoads >= 4) { requestContinuity(); return; }
    if (!items.isEmpty() && active && !playbackOwner.allowsSpeculativeWork() && !continuity) {
        refillDeferred = true;
        return;
    }
    refillDeferred = false;
    poolLoading = true;
    sourceMixer.preferencePreparation.playbackHealthy(false);
    if (items.isEmpty()) AppPerformance.startup("feed_request");
    final InventoryBatch work = new InventoryBatch();
    inventoryBatch = work;
    if (items.isEmpty()) { initialProgress.setVisibility(View.VISIBLE); empty.setVisibility(View.GONE); }
    final boolean continuityBatch = continuity || items.isEmpty();
    final boolean protectedRefill = continuityBatch;
    recordRunway("refillStart");
    final int admissionLimit = preferenceBatch ? Math.max(1, desiredRunway() - usableUpcomingCount()
            + (items.isEmpty() ? 1 : 0)) : continuityBatch
            ? Math.max(1, desiredRunway() - usableUpcomingCount() + (items.isEmpty() ? 1 : 0))
            : Integer.MAX_VALUE;
    final int batchGeneration = feedGeneration;
    final ContentPreference batchPreference = queuePreference;
    final ShitTokSourceMode batchSources = queueSources;
    final long batchDiagnosticToken = ShitTokPoolDiagnostics.modeToken();
    final int batchPosition = selectedPosition, batchTarget = desiredRunway();
    final List<NativeContentItem> followingOffer = followingBatch
            ? new ArrayList<>(followingReady.subList(0, Math.min(followingReady.size(),
                    Math.max(0, MAX_ADMISSION_CANDIDATES - orientationPending.size())))) : Collections.emptyList();
    final List<String> followingPrefix = followingBatch ? followingPrefix(items.size()) : Collections.emptyList();
    final String followingSource = followingBatch ? precedingFollowingSource(items.size()) : "";
    final ArrayList<NativeContentItem> pendingCandidates = new ArrayList<>(orientationPending);
    orientationPending.clear();
    final Set<String> hiddenSnapshot = new HashSet<>(hiddenUrls);
    final Set<String> recentSnapshot = new HashSet<>(recentSet);
    final Set<String> sessionSnapshot = new HashSet<>(sessionUrls);
    final Set<String> identitySnapshot = new HashSet<>(sessionIdentities);
    final Set<String> blockedSnapshot = new HashSet<>(blockedCreatorKeys);

    final boolean startupBatch = items.isEmpty();
    final boolean historyExplorationSpent = consecutiveDryLoads >= 3;
    io.execute(() -> {
        if (work.cancelled || batchGeneration != feedGeneration || closed) return;
        if (startupBatch) AppPerformance.startup("feed_worker");
        long batchStartedAt = android.os.SystemClock.elapsedRealtime();
        long explorationDeadline = System.nanoTime()
                + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(UNSEEN_EXPLORATION_MS);
        java.util.concurrent.BlockingQueue<NativeContentItem> candidates =
                new java.util.concurrent.ArrayBlockingQueue<>(MAX_ADMISSION_CANDIDATES);
        java.util.concurrent.BlockingQueue<NativeContentItem> historyFallback =
                new java.util.concurrent.ArrayBlockingQueue<>(MAX_HISTORY_FALLBACK);
        ShitTokOrientationAdmission.History history = followingBatch ? null :
                new ShitTokOrientationAdmission.History(historyExplorationSpent, (item, stream) -> {
                    String media = stream == null ? item.sourceMediaUrl : stream.mediaUrl;
                    return recentSnapshot.contains(item.url) || seenStore.inHistory(item.url, media);
                });
        Set<String> offered = java.util.concurrent.ConcurrentHashMap.newKeySet();
        Set<String> resolvedIdentities = java.util.concurrent.ConcurrentHashMap.newKeySet();
        resolvedIdentities.addAll(identitySnapshot);
        java.util.concurrent.atomic.AtomicBoolean productionDone = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicBoolean acceptingCandidates = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.function.Consumer<List<NativeContentItem>> offer = batch -> {
            ArrayList<NativeContentItem> fresh = new ArrayList<>();
            for (NativeContentItem item : batch) {
                if (work.cancelled || !acceptingCandidates.get() || batchGeneration != feedGeneration || closed || Thread.currentThread().isInterrupted()) {
                    sourceMixer.abandon(item); continue;
                }
                rawCandidates.incrementAndGet();
                if (ShitTokContentPreference.get(activity) != batchPreference || ShitTokSourceMode.get(activity) != batchSources) { sourceMixer.abandon(item); continue; }
                if (!isMedia(item) || !eligiblePreference(item, batchPreference) || hiddenSnapshot.contains(item.url)
                        || blockedForCategory(blockedSnapshot, item, batchPreference)) continue;
                // Drain cached negative results rather than returning them to a full
                // raw pool and repeatedly offering them ahead of new creator pages.
                if (preferenceBatch && orientationAdmission.rejectsKnown(item)) {
                    ShitTokPoolDiagnostics.modeEvent(batchDiagnosticToken, "knownRejectedDrained", 1);
                    continue;
                }
                String identity = ShitTokContentIdentity.page(item.url);
                if (sessionSnapshot.contains(item.url) || identitySnapshot.contains(identity)
                        || item.sourceMediaUrl != null && !item.sourceMediaUrl.isEmpty()
                        && identitySnapshot.contains(ShitTokContentIdentity.media(item.sourceMediaUrl))) {
                    duplicateRejected.incrementAndGet(); continue;
                }
                // Partial provider results appear again in the final mix. Do not count this
                // internal replay as a new fetched duplicate or spend another lookup.
                if (!offered.add(identity)) continue;
                if (history != null && shouldDeferHistory(item, recentSnapshot)) {
                    if (!historyFallback.offer(item)) sourceMixer.abandon(item);
                } else {
                    fresh.add(item);
                }
            }
            synchronized (candidates) { for (NativeContentItem item : fresh) {
                if (work.cancelled || !acceptingCandidates.get() || batchGeneration != feedGeneration || closed) {
                    sourceMixer.abandon(item); continue;
                }
                if (preferenceBatch && !followingBatch && !orientationAdmission.canOffer(item, candidates)) {
                    offered.remove(ShitTokContentIdentity.page(item.url));
                    sourceMixer.returnPreference(batchPreference, item);
                    continue;
                }
                AppPerformance.startupItem("candidate_offered", item.url, "fresh=true");
                if (candidates.offer(item)) activity.runOnUiThread(() -> {
                    if (closed || work.cancelled || inventoryBatch != work || batchGeneration != feedGeneration || firstCandidate) return;
                    firstCandidate = true;
                    AppPerformance.startup("candidate");
                    AppPerformance.record("ShitTok first candidate", android.os.SystemClock.elapsedRealtime() - initializedAt);
                }); else sourceMixer.abandon(item);
            } }
        };
        java.util.concurrent.Future<?> harvest = io.submit(() -> {
            Trace.beginSection("zc.shittok.batch_fetch");
            try {
                if (followingBatch) {
                    // A later creator can enter verification ahead of a fast gallery's backlog.
                    pendingCandidates.addAll(followingOffer);
                    offer.accept(orderFollowing(pendingCandidates, followingPrefix, followingSource));
                } else if (!batchSources.creatorInventory(batchPreference)) {
                    List<NativeContentItem> recovered = sourceMixer.takeReadyCandidates();
                    offer.accept(recovered);
                    offer.accept(pendingCandidates);
                    if (recovered.isEmpty() && pendingCandidates.isEmpty()) {
                        List<NativeContentItem> mixed = sourceMixer.loadRandomBatch(activity, protectedRefill, offer,
                                UNSEEN_EXPLORATION_MS);
                        offer.accept(mixed); // URL dedup keeps partial results singular.
                    }
                    // Reuse the source decks. Draining watched results frees provider slots
                    // for their next pages without adding work to the swipe path.
                    while (!historyExplorationSpent && !historyFallback.isEmpty() && !work.cancelled && acceptingCandidates.get()
                            && continuityWorkNeeded && batchGeneration == feedGeneration
                            && System.nanoTime() < explorationDeadline
                            && !Thread.currentThread().isInterrupted()) {
                        if (candidates.remainingCapacity() >= ShitTokSourcePool.MAX_READY_PER_SOURCE) {
                            offer.accept(sourceMixer.takeReadyCandidates());
                            sourceMixer.recoverSources(activity);
                        }
                        try { Thread.sleep(75L); }
                        catch (InterruptedException cancelled) { Thread.currentThread().interrupt(); break; }
                    }
                } else {
                    offer.accept(pendingCandidates);
                    // Keep this bounded producer open while admission is running. Previously
                    // a new healthy source result waited behind the entire six-second snapshot.
                    long until = android.os.SystemClock.elapsedRealtime() + ShitTokOrientationAdmission.BATCH_MILLIS;
                    while (!work.cancelled && acceptingCandidates.get() && continuityWorkNeeded
                            && batchGeneration == feedGeneration && !closed
                            && batchPreference == ShitTokContentPreference.get(activity)
                            && batchSources == ShitTokSourceMode.get(activity)
                            && android.os.SystemClock.elapsedRealtime() < until
                            && (historyFallback.isEmpty() || (!historyExplorationSpent
                                    && System.nanoTime() < explorationDeadline))
                            && !Thread.currentThread().isInterrupted()) {
                        if (candidates.remainingCapacity() >= ShitTokSourcePool.MAX_READY_PER_SOURCE)
                            offer.accept(sourceMixer.takePreference(batchPreference, item -> orientationAdmission.canOffer(item, candidates)));
                        sourceMixer.requestPreference(activity, () -> {}, continuityWorkNeeded);
                        try { Thread.sleep(50L); }
                        catch (InterruptedException cancelled) { Thread.currentThread().interrupt(); break; }
                    }
                }
            } finally {
                synchronized (candidates) {
                    NativeContentItem item;
                    while ((item = historyFallback.poll()) != null) {
                        if (work.cancelled || !acceptingCandidates.get() || batchGeneration != feedGeneration
                                || closed || !candidates.offer(item)) sourceMixer.abandon(item);
                        else if (history != null) history.known.add(item.url);
                    }
                }
                productionDone.set(true);
                ShitTokPoolDiagnostics.record("harvest", "ms=" + (android.os.SystemClock.elapsedRealtime() - batchStartedAt));
                Trace.endSection();
            }
        });
        work.harvest = harvest;
        if (work.cancelled) harvest.cancel(true);
        final int[] publishedFresh = {0};
        ShitTokOrientationAdmission.Result verified = orientationAdmission.admitConcurrent(candidates, productionDone::get,
                item -> {
                    long at = android.os.SystemClock.elapsedRealtime();
                    inventoryResolutionSlots.acquire();
                    inventoryResolutions.incrementAndGet();
                    try {
                        // Recheck after waiting for the shared URL-resolution lane, before any
                        // provider-specific resolver (including WebView validation) is started.
                        if (!continuityWorkNeeded || work.cancelled || batchGeneration != feedGeneration)
                            throw new ShitTokOrientationAdmission.Deferred();
                        if (!eligiblePreference(item, batchPreference))
                            throw new ShitTokOrientationAdmission.Filtered();
                        AppPerformance.startup("resolve_begin");
                        CrazyShitRepository.StreamInfo startup = ChaosStartupPreloader.takeResolved(item.url);
                        CrazyShitRepository.StreamInfo resolved = startup != null ? startup : resolvePlayable(item);
                        if (resolved != null) {
                            AppPerformance.startup("resolved");
                            String mediaIdentity = ShitTokContentIdentity.media(resolved.mediaUrl);
                            if (!mediaIdentity.isEmpty() && !resolvedIdentities.add(mediaIdentity)) {
                                duplicateRejected.incrementAndGet(); throw new ShitTokOrientationAdmission.Filtered();
                            }
                        }
                        return resolved;
                    }
                    finally {
                        inventoryResolutions.decrementAndGet();
                        inventoryResolutionSlots.release();
                        ShitTokPoolDiagnostics.record("inventoryResolve", "ms=" + (android.os.SystemClock.elapsedRealtime() - at));
                    }
                }, () -> !work.cancelled && batchGeneration == feedGeneration && mayVerifyOrientation(),
                () -> continuityWorkNeeded,
                () -> Math.min(MAX_QUEUED_AHEAD, admissionLimit + Math.max(0, selectedPosition - batchPosition)
                        + Math.max(0, desiredRunway() - batchTarget)), partial -> {
                    if (!work.cancelled && batchGeneration == feedGeneration) sourceMixer.verifiedCandidates(partial.items);
                    activity.runOnUiThread(() -> deferUiApply(() -> timedAdmissionApply("partial", () -> {
                        if (closed || work.cancelled || inventoryBatch != work || batchGeneration != feedGeneration) return;
                        if (followingBatch && !items.isEmpty() && usableUpcomingCount() > 0) return;
                        if (!preferenceBatch && !items.isEmpty()
                                && (!continuityBatch || usableUpcomingCount() >= desiredRunway())) return;
                        streamCache.putAll(partial.streams);
                        ArrayList<NativeContentItem> newItems = new ArrayList<>();
                        for (NativeContentItem item : partial.items) {
                            AppPerformance.startupItem("admission_ui", item.url, "recent=" + recentSnapshot.contains(item.url));
                            if (discoveryExcluded(item, partial.streams.get(item.url))) continue;
                            newItems.add(item);
                        }
                        int before = items.size();
                        appendUnique(newItems);
                        int added = items.size() - before;
                        for (int i = before; i < items.size(); i++)
                            publishedFresh[0]++;
                        if (added == 0) return;
                        if (before == 0) ShitTokPoolDiagnostics.record("preferenceFirstAdmission",
                                batchSources.key(batchPreference) + " batchMs="
                                        + (android.os.SystemClock.elapsedRealtime() - batchStartedAt));
                        recordFirstAdmission();
                        publishAdmission(before, added);
                        syncLoadingIndicators();
                        empty.setVisibility(View.GONE);
                        reconcilePlaybackWindow();
                        resolveAhead(selectedPosition);
                        if (active && hostResumed) playSelected();
                        post(this::activatePendingCategory);
                        tryPendingAutoAdvance();
                        requestContinuity();
                    })));
                }, count -> {
                    if (inventoryBatch == work) { activeAdmissions = count; inventoryCandidateCount = candidates.size(); }
                }, history);
        ArrayList<NativeContentItem> leftovers = new ArrayList<>(verified.remaining);
        synchronized (candidates) {
            acceptingCandidates.set(false);
            candidates.drainTo(leftovers);
        }
        if (inventoryBatch == work) inventoryCandidateCount = 0;
        harvest.cancel(true);
        if (history != null && !history.known.isEmpty()) {
            // Avoid repeatedly draining watched metadata ahead of newly fetched pages.
            leftovers.removeIf(item -> {
                if (!history.known.contains(item.url)) return false;
                sourceMixer.abandon(item);
                return true;
            });
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SHITTOK,
                    ZeroChillDiagnostics.Event.SHITTOK_HISTORY_DEFERRED, history.known.size());
        }
        List<NativeContentItem> prioritizedFresh = followingBatch ? verified.items
                : aspectPriority.order(verified.items, random, allowsLandscape(batchPreference));
        if (history != null && history.fillAfterDry && !history.known.isEmpty())
            prioritizedFresh.sort(java.util.Comparator.comparing(item -> history.known.contains(item.url)));

        activity.runOnUiThread(() -> deferUiApply(() -> timedAdmissionApply("final", () -> {
            if (closed || work.cancelled || inventoryBatch != work || batchGeneration != feedGeneration) return;
            poolLoading = false;
            if (followingBatch) followingReady.removeAll(followingOffer);
            long duration = android.os.SystemClock.elapsedRealtime() - batchStartedAt;
            refillCount++; modeRefills++; refillTotalMs += duration; refillMaxMs = Math.max(refillMaxMs, duration);
            ShitTokPoolDiagnostics.record("refillComplete", "admitted=" + verified.items.size() + " ms=" + duration);
            for (NativeContentItem candidate : leftovers) {
                if (orientationPending.size() >= MAX_ADMISSION_CANDIDATES) { sourceMixer.abandon(candidate); continue; }
                orientationPending.addLast(candidate);
            }
            refillDeferred = verified.deferred;
            streamCache.putAll(verified.streams);
            int before = items.size();
            appendUnique(prioritizedFresh);

            int freshAdded = publishedFresh[0] + items.size() - before;
            if (freshAdded == 0 && !verified.deferred) { consecutiveDryLoads++; dryRefillCount++; modeDryRefills++; }
            else if (freshAdded > 0) consecutiveDryLoads = 0;

            int added = items.size() - before;
            if (added > 0 && freshAdded == 0) consecutiveDryLoads = 0;

            if (added > 0) {
                recordFirstAdmission();
                long mutationAt = android.os.SystemClock.elapsedRealtime();
                publishAdmission(before, added);
                ShitTokPoolDiagnostics.record("adapterInsert", "count=" + added + " ms=" + (android.os.SystemClock.elapsedRealtime()-mutationAt));
                syncLoadingIndicators();
                empty.setVisibility(View.GONE);
                reconcilePlaybackWindow();
                resolveAhead(selectedPosition);
                if (active && hostResumed) playSelected();
                post(this::activatePendingCategory);
                tryPendingAutoAdvance();
            }

            if (followingBatch) {
                if (items.isEmpty()) showFollowingStatus();
                requestContinuity();
                return;
            }
            requestContinuity();
            if (sourceMixer.hasPreference(queuePreference) && upcomingPreferenceCount() < desiredRunway())
                post(this::loadMorePool);
            boolean autoAdvanceNeedsNext = (autoAdvancePending && autoAdvanceFrom + 1 >= items.size())
                    || continuityWorkNeeded;
            boolean canResumeVerification = !isPaging() && mayVerifyOrientation();
            if (shouldRefillVerifiedPool(items.size() - selectedPosition, creatorInventory() ? 0 : consecutiveDryLoads,
                    autoAdvanceNeedsNext, verified.deferred, canResumeVerification)) {
                // Yield between bounded batches, including batches rejected by orientation.
                postDelayed(this::loadMorePool, freshAdded == 0 ? 350L : 60L);
            } else if (items.isEmpty() && !verified.deferred) {
                initialProgress.setVisibility(View.GONE);
                empty.setText("No playable videos yet. Retrying…");
                empty.setVisibility(View.VISIBLE);
            } else if (autoAdvancePending && autoAdvanceFrom + 1 >= items.size()) {
                autoAdvancePending = false;
                autoAdvanceFrom = -1;
            }
        })));
    });
}

    private void recordFirstAdmission() {
        if (firstAdmitted) return;
        firstAdmitted = true;
        AppPerformance.startup("admitted");
        AppPerformance.record("ShitTok first admitted / resolved", android.os.SystemClock.elapsedRealtime() - initializedAt);
    }

    private void pauseRunwayClock() {
        if (belowRunwayAt != 0) belowRunwayMs += android.os.SystemClock.elapsedRealtime() - belowRunwayAt;
        belowRunwayAt = 0;
        if (modeBelowAt != 0) modeBelowMs += android.os.SystemClock.elapsedRealtime() - modeBelowAt;
        modeBelowAt = 0;
    }

    private boolean mayVerifyOrientation() {
        return !closed && hostResumed && (verifiedQueueEmpty
                || (active && continuityWorkNeeded)
                || (orientationWorkAllowed && playbackOwner.allowsSpeculativeWork()));
    }

    static boolean shouldRefillVerifiedPool(int remainingItems, int dryLoads,
            boolean autoAdvanceNeedsNext, boolean deferred, boolean canResumeVerification) {
        return (remainingItems < 14 || autoAdvanceNeedsNext) && dryLoads < 4
                && (!deferred || canResumeVerification);
    }

    static boolean shouldPreparePlayer(int position, int selectedPosition) {
        return position >= selectedPosition - 1 && position <= selectedPosition + 1;
    }

    static boolean shouldWarmOffTab(boolean hostResumed, int remainingItems) {
        return hostResumed && remainingItems <= LOAD_AHEAD_AT;
    }

    static boolean hasReservoirRoom(int itemCount, int selectedPosition) {
        return itemCount - selectedPosition < MAX_QUEUED_AHEAD;
    }

    static boolean shouldOpenCreatorGallerySwipe(float dx, float dy, float threshold) {
        return threshold > 0f
                && dx <= -threshold
                && Math.abs(dx) > Math.abs(dy) * 1.20f;
    }

    static float creatorSwipeContentTranslation(float dx, float width) {
        if (width <= 0f) return 0f;
        return Math.max(-width, Math.min(0f, dx));
    }

    static float creatorSwipePreviewTranslation(float dx, float width) {
        if (width <= 0f) return 0f;
        return width + creatorSwipeContentTranslation(dx, width);
    }

    private FrameLayout creatorSwipeHost() {
        View content = activity.findViewById(android.R.id.content);
        return content instanceof FrameLayout ? (FrameLayout) content : null;
    }

    private View creatorSwipeSourceView() {
        FrameLayout hostView = creatorSwipeHost();
        if (hostView == null || hostView.getChildCount() == 0) return null;
        for (int index = 0; index < hostView.getChildCount(); index++) {
            View child = hostView.getChildAt(index);
            if (child != creatorSwipePreview && child != creatorSwipeSourceSnapshot) return child;
        }
        return null;
    }

    private void prepareSelectedGalleryPreview() {
        if (!sourceRequestsEnabled || closed || !active || !hostResumed || isPaging()
                || creatorGalleryHandoff || galleryOpeningToken != null) return;
        ChaosHolder holder = holderAt(selectedPosition);
        if (holder == null || holder.item == null || holder.creatorIdentity == null
                || !ShitTokEromeGallery.albumUrl(holder.item).isEmpty()) return;
        CreatorGallerySpec spec = holder.swipeGallerySpec();
        if (spec == null) return;
        String clip = holder.item.url;
        if (galleryPreviewSpec != null && spec.sessionKey.equals(galleryPreviewSpec.sessionKey)
                && (clip.equals(galleryPreviewClip) || preparedGallery != null && !preparedGallery.tiles.isEmpty())) {
            galleryPreviewClip = clip;
            return;
        }
        cancelGalleryPreviewWork();
        galleryPreviewClip = clip;
        galleryPreviewSpec = spec;
        preparedGallery = null;
        postDelayed(loadGalleryPreview, 70L);
    }

    private void cancelGalleryPreviewWork() {
        removeCallbacks(loadGalleryPreview);
        if (galleryPreviewJob != null) {
            galleryPreviewJob.cancel(true);
            galleryPreviewJob = null;
        }
        galleryPreviewGeneration++;
        galleryPreviewClip = null;
        galleryPreviewSpec = null;
        preparedGallery = null;
    }

    private void loadSelectedGalleryPreview() {
        CreatorGallerySpec spec = galleryPreviewSpec;
        String clip = galleryPreviewClip;
        if (spec == null || closed || !active || !hostResumed) return;
        int generation = galleryPreviewGeneration;
        galleryPreviewJob = io.submit(() -> {
            long started = SystemClock.elapsedRealtime();
            ShitTokCreatorGalleryPreloader.Preview result =
                    ShitTokCreatorGalleryPreloader.restorePreview(activity.getApplicationContext(), spec);
            if (Thread.currentThread().isInterrupted()) return;
            long elapsed = SystemClock.elapsedRealtime() - started;
            post(() -> {
                ChaosHolder holder = holderAt(selectedPosition);
                if (!acceptsGalleryPreview(galleryPreviewGeneration, generation, clip,
                        holder == null || holder.item == null ? null : holder.item.url)
                        || closed || !active || !hostResumed || creatorGalleryHandoff
                        || galleryOpeningToken != null) return;
                preparedGallery = result;
                ensureCreatorSwipePreview();
                if (creatorSwipePreview == null) return;
                if (creatorSwipePreview.getVisibility() != View.VISIBLE) {
                    creatorSwipePreview.setVisibility(View.INVISIBLE);
                    creatorSwipePreview.bindCreator(spec, result);
                } else if (creatorSwipePreview.matches(spec)) creatorSwipePreview.bindCreator(spec, result);
                ShitTokPoolDiagnostics.timing("Creator gallery cache restore", elapsed);
            });
        });
    }

    static boolean acceptsGalleryPreview(int current, int request, String requestedClip, String visibleClip) {
        return current == request && requestedClip != null && requestedClip.equals(visibleClip);
    }

    private void ensureCreatorSwipePreview() {
        FrameLayout hostView = creatorSwipeHost();
        if (hostView == null) return;
        if (creatorSwipePreview == null) {
            creatorSwipePreview = new ShitTokCreatorSwipePreview(activity);
            creatorSwipePreview.setVisibility(View.INVISIBLE);
        }
        if (creatorSwipePreview.getParent() != hostView) {
            if (creatorSwipePreview.getParent() instanceof ViewGroup) {
                ((ViewGroup) creatorSwipePreview.getParent()).removeView(creatorSwipePreview);
            }
            hostView.addView(
                    creatorSwipePreview,
                    new FrameLayout.LayoutParams(-1, -1)
            );
        }
    }

    private void installCreatorSwipeSourceSnapshot(String transitionToken) {
        FrameLayout hostView = creatorSwipeHost();
        View content = creatorSwipeSourceView();
        Bitmap snapshot = ShitTokTransitionSnapshotStore.snapshot(transitionToken);
        if (hostView == null || content == null || snapshot == null || snapshot.isRecycled()) {
            PlaybackFailureHistory.record(PlaybackFailureHistory.Event.FEED_SWIPE_SNAPSHOT_MISSING,
                    selectedUrl, null, playbackOwner.player(selectedUrl), null);
            return;
        }
        PlaybackFailureHistory.record(PlaybackFailureHistory.Event.FEED_SWIPE_SNAPSHOT_INSTALLED,
                selectedUrl, null, playbackOwner.player(selectedUrl), null);
        clearCreatorSwipeSourceSnapshot(false);
        ImageView frozen = new ImageView(activity);
        frozen.setScaleType(ImageView.ScaleType.FIT_XY);
        frozen.setBackgroundColor(Color.BLACK);
        frozen.setImageBitmap(snapshot);
        frozen.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        frozen.setTranslationX(0f);
        creatorSwipeSourceSnapshot = frozen;
        hostView.addView(frozen, new FrameLayout.LayoutParams(-1, -1));

        content.animate().cancel();
        content.setTranslationX(0f);
        content.setAlpha(0f);
        if (creatorSwipePreview != null) creatorSwipePreview.bringToFront();
    }

    private void clearCreatorSwipeSourceSnapshot(boolean restoreContent) {
        clearCreatorSwipeSourceSnapshot(restoreContent, false);
    }

    private void clearCreatorSwipeSourceSnapshot(boolean restoreContent, boolean detaching) {
        ImageView frozen = creatorSwipeSourceSnapshot;
        creatorSwipeSourceSnapshot = null;
        if (frozen != null) PlaybackFailureHistory.record(PlaybackFailureHistory.Event.FEED_SWIPE_SNAPSHOT_CLEARED,
                selectedUrl, null, playbackOwner.player(selectedUrl), null);
        if (frozen != null) {
            frozen.animate().withEndAction(null);
            frozen.animate().cancel();
            frozen.setImageDrawable(null);
            WindowLayerRemoval.remove(frozen, detaching);
        }
        if (restoreContent) {
            View content = creatorSwipeSourceView();
            if (content != null) {
                content.animate().cancel();
                content.setTranslationX(0f);
                content.setAlpha(1f);
            }
        }
    }

    private void watchGalleryReturnFrame() {
        stopWatchingGalleryReturn();
        galleryReturnWatch = new GalleryReturnWatch(creatorSwipeSourceSnapshot, galleryReturnUrl);
        galleryReturnWatch.start();
    }

    private final class GalleryReturnWatch implements ViewTreeObserver.OnPreDrawListener {
        private final ImageView snapshot;
        private final String url;
        private final ViewTreeObserver observer = getViewTreeObserver();
        private final long offsetFallbackAt = SystemClock.uptimeMillis() + GALLERY_RETURN_OFFSET_GRACE_MS;
        private final Runnable wake = ChaosFeedView.this::postInvalidateOnAnimation;
        // A paused, buffering or failed clip can fall back to the feed's own UI.
        private final Runnable timeout = this::onTimeout;
        private Rect lastBounds;
        private View lastSurface;
        private ExoPlayer lastPlayer;
        private int stableDraws;

        GalleryReturnWatch(ImageView snapshot, String url) {
            this.snapshot = snapshot;
            this.url = url;
        }

        void start() {
            observer.addOnPreDrawListener(this);
            postDelayed(timeout, GALLERY_RETURN_TIMEOUT_MS);
            postInvalidateOnAnimation();
        }

        void stop() {
            // An observer obtained before attachment can be merged into the window observer.
            ViewTreeObserver registered = observer.isAlive() ? observer : getViewTreeObserver();
            if (registered.isAlive()) registered.removeOnPreDrawListener(this);
            removeCallbacks(wake);
            removeCallbacks(timeout);
        }

        private boolean ownsSnapshot() {
            return galleryReturnWatch == this && creatorSwipeSourceSnapshot == snapshot
                    && url.equals(galleryReturnUrl);
        }

        private void finish() {
            PlaybackFailureHistory.record(PlaybackFailureHistory.Event.FEED_RETURN_WATCH_FINISHED, url,
                    null, playbackOwner.player(url), null);
            if (ownsSnapshot()) resetCreatorSwipePreview();
            else if (galleryReturnWatch == this) stopWatchingGalleryReturn();
        }

        private void onTimeout() {
            PlaybackFailureHistory.record(PlaybackFailureHistory.Event.FEED_RETURN_WATCH_TIMEOUT, url,
                    null, playbackOwner.player(url), null);
            finish();
        }

        @Override public boolean onPreDraw() {
            if (!ownsSnapshot() || closed || !active || !hostResumed || searchCoverActive
                    || pendingCategoryActivation || isPaging()
                    || !url.equals(selectedUrl) || !hasSelectedPage()
                    || !url.equals(items.get(selectedPosition).url)) {
                finish();
                return true;
            }
            ChaosHolder holder = holderAt(selectedPosition);
            if (holder == null || holder.item == null || !url.equals(holder.item.url)) {
                lastBounds = null;
                return true;
            }
            if (holder.failure.getVisibility() == View.VISIBLE) {
                finish();
                return true;
            }
            View surface = holder.playerView.getVideoSurfaceView();
            View source = creatorSwipeSourceView();
            if (surface == null || source == null || holder.root.isLayoutRequested()
                    || holder.playerView.isLayoutRequested() || surface.isLayoutRequested()
                    || !playbackOwner.hasRenderedFrame(url, holder.playerView)) {
                lastBounds = null;
                return true;
            }
            Rect current = ShitTokTransitionSnapshotStore.relativeBounds(source, surface);
            float aspect = holder.videoAspectRatio;
            if (!galleryFrameFits(current, aspect)) {
                lastBounds = null;
                return true;
            }
            boolean sameViewport = source.getWidth() == capturedGalleryWidth
                    && source.getHeight() == capturedGalleryHeight
                    && ShitTokTransitionSnapshotStore.relativeBounds(source, holder.mediaLayer)
                            .equals(capturedGalleryMediaBounds);
            Rect expected = sameViewport ? capturedGalleryVideoBounds : null;
            boolean sameAspect = expected != null && galleryFrameFits(expected, aspect);
            boolean matchesCapture = sameAspect && galleryBoundsMatch(expected, current);
            if (expected != null && !matchesCapture && aspect <= 0f) {
                lastBounds = null;
                return true;
            }
            ExoPlayer currentPlayer = playbackOwner.player(url);
            stableDraws = surface == lastSurface && currentPlayer == lastPlayer && current.equals(lastBounds)
                    ? stableDraws + 1 : 1;
            lastBounds = current;
            lastSurface = surface;
            lastPlayer = currentPlayer;
            if (stableDraws < (matchesCapture ? 2 : 3)) {
                postInvalidateOnAnimation();
            } else {
                // Give exact framing a chance before accepting a stable, fitted offset.
                long offsetWait = sameAspect && !matchesCapture
                        ? offsetFallbackAt - SystemClock.uptimeMillis() : 0L;
                if (offsetWait > 0L) {
                    removeCallbacks(wake);
                    postDelayed(wake, offsetWait);
                } else finish();
            }
            return true;
        }
    }

    static boolean galleryBoundsMatch(Rect expected, Rect actual) {
        return Math.abs(expected.left - actual.left) <= 1 && Math.abs(expected.top - actual.top) <= 1
                && Math.abs(expected.right - actual.right) <= 1 && Math.abs(expected.bottom - actual.bottom) <= 1;
    }

    static boolean galleryFrameFits(Rect bounds, float aspect) {
        return bounds.width() > 0 && bounds.height() > 0 && (aspect <= 0f
                || Math.abs(bounds.width() / (float) bounds.height() / aspect - 1f) <= .02f);
    }

    private void stopWatchingGalleryReturn() {
        GalleryReturnWatch watch = galleryReturnWatch;
        galleryReturnWatch = null;
        if (watch != null) watch.stop();
    }

    private void resetCreatorSwipePreview() {
        resetCreatorSwipePreview(false);
    }

    private void resetCreatorSwipePreview(boolean detaching) {
        stopWatchingGalleryReturn();
        capturedGalleryVideoBounds = capturedGalleryMediaBounds = null;
        capturedGalleryWidth = capturedGalleryHeight = 0;
        galleryReturnUrl = null;
        // The gallery owns its store entry once it has opened.
        if (!creatorGalleryHandoff) ShitTokTransitionSnapshotStore.remove(galleryOpeningToken);
        galleryOpeningToken = null;
        creatorGalleryHandoff = false;
        clearCreatorSwipeSourceSnapshot(true, detaching);
        if (creatorSwipePreview == null) return;
        creatorSwipePreview.animate().withEndAction(null).cancel();
        creatorSwipePreview.setVisibility(View.GONE);
        FrameLayout hostView = creatorSwipeHost();
        float width = hostView == null ? Math.max(1, getWidth()) : Math.max(1, hostView.getWidth());
        creatorSwipePreview.setTranslationX(width);
    }

    private static boolean isMedia(NativeContentItem item) {
        return item != null
                && NativeContentItem.KIND_MEDIA.equals(item.kind)
                && item.url != null
                && !item.url.isEmpty();
    }

    private void appendUnique(List<NativeContentItem> candidates) {
        if (candidates == null) return;
        for (NativeContentItem item : candidates) {
            if (!hasReservoirRoom(items.size(), selectedPosition)) break;
            if (!isMedia(item) || !eligibleVideoAspect(item.aspectRatioHint)) continue;
            if (isBlockedCreator(item)) continue;
            if (discoveryExcluded(item, streamCache.get(item.url))) continue;
            String identity = ShitTokContentIdentity.page(item.url);
            CrazyShitRepository.StreamInfo candidateStream = streamCache.get(item.url);
            String media = candidateStream == null ? item.sourceMediaUrl : candidateStream.mediaUrl;
            String mediaIdentity = media == null || media.isEmpty() ? "" : ShitTokContentIdentity.media(media);
            if (sessionIdentities.contains(identity) || (!mediaIdentity.isEmpty() && sessionIdentities.contains(mediaIdentity))) continue;
            if (!acceptUnique(item, hiddenUrls, sessionUrls)) continue;
            items.add(item);
            sourceMixer.contributed(item);
            sessionIdentities.add(identity);
            if (!mediaIdentity.isEmpty()) sessionIdentities.add(mediaIdentity);
            while (sessionIdentities.size() > 32768) sessionIdentities.remove(sessionIdentities.iterator().next());
            verifiedQueueEmpty = false;
            AppPerformance.startupItem("metadata_start", item.url, "");
            cacheCreatorMetadata(item);
            AppPerformance.startupItem("metadata_end", item.url, "");
            CrazyShitRepository.StreamInfo preloaded = ChaosStartupPreloader.takeResolved(item.url);
            if (preloaded != null) streamCache.put(item.url, preloaded);
        }
    }

    private void publishAdmission(int before, int added) {
        // Only reconcile the player window once the new neighbors are in their final positions.
        beginQueueUpdate();
        try {
            publishQueueChange(() -> adapter.notifyItemRangeInserted(before, added));
            sequenceFilteredFuture();
        } finally { endQueueUpdate(); }
    }

    private void sequenceFilteredFuture() {
        if (!creatorInventory() || isPaging()) return;
        int first = Math.min(items.size(), selectedPosition + 1);
        int end = Math.min(items.size(), first + MAX_QUEUED_AHEAD);
        boolean following = queuePreference == ContentPreference.FOLLOWING;
        if (following) {
            // Never reorder a return path after swiping back, or bring an
            // unresolved clip ahead of a playable one.
            followingOrderPending = false;
            end = first + usableUpcomingCount();
            for (int i = first; i < end; i++) {
                if (followingVisited.contains(items.get(i).url)) first = i + 1;
            }
        } else {
            // Keep a user's forward path stable after a backward swipe.
            for (int i = first; i < end; i++) if (recentSet.contains(items.get(i).url)) first = i + 1;
        }
        if (end - first < 2) return;
        List<NativeContentItem> future = new ArrayList<>(items.subList(first, end));
        List<NativeContentItem> ordered;
        if (following) {
            ordered = orderFollowing(future, followingPrefix(first), precedingFollowingSource(first));
        } else {
            ShitTokCreatorDiversity diversity = new ShitTokCreatorDiversity();
            for (int i = Math.max(0, first - ShitTokCreatorDiversity.WINDOW); i < first; i++)
                diversity.remember(items.get(i));
            ordered = diversity.order(future);
        }
        if (future.equals(ordered)) return;
        beginQueueUpdate();
        try {
            int moves = 0;
            for (int i = 0; i < ordered.size(); i++) {
                int target = first + i;
                if (items.get(target) == ordered.get(i)) continue;
                int from = target + items.subList(target, end).indexOf(ordered.get(i));
                items.add(target, items.remove(from));
                publishQueueChange(() -> adapter.notifyItemMoved(from, target));
                moves++;
            }
            if (following) ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SHITTOK,
                    ZeroChillDiagnostics.Event.FOLLOWING_MOVES, SmartCacheDiagnostics.Provider.UNKNOWN, moves);
        } finally { endQueueUpdate(); }
    }

    private boolean creatorInventory() {
        return ShitTokSourceMode.get(activity).creatorInventory(ShitTokContentPreference.get(activity));
    }

    static boolean allowsLandscape(ContentPreference preference) {
        return preference == ContentPreference.ALL || preference == ContentPreference.FOLLOWING;
    }

    private List<String> followingPrefix(int end) {
        ArrayList<String> preceding = new ArrayList<>();
        for (int i = Math.max(0, end - FollowingInventory.RECENT_CREATORS); i < end; i++) {
            CreatorGallerySpec creator = followingCreators.get(items.get(i).url);
            if (creator != null) preceding.add(creator.sessionKey);
        }
        return preceding;
    }

    private String precedingFollowingSource(int end) {
        return end > 0 ? FollowingInventory.source(items.get(end - 1)) : "";
    }

    private List<NativeContentItem> orderFollowing(List<NativeContentItem> candidates, List<String> preceding,
            String precedingSource) {
        ArrayList<FollowingInventory.Candidate> clips = new ArrayList<>();
        for (NativeContentItem item : candidates) {
            CreatorGallerySpec creator = followingCreators.get(item.url);
            if (creator == null) return candidates;
            clips.add(new FollowingInventory.Candidate(item, creator));
        }
        ArrayList<NativeContentItem> ordered = new ArrayList<>();
        for (FollowingInventory.Candidate candidate : FollowingInventory.order(clips, preceding, precedingSource,
                item -> seenStore.seen(item.url, item.sourceMediaUrl))) ordered.add(candidate.item);
        return ordered;
    }

    private void recordFollowingSelection() {
        if (queuePreference != ContentPreference.FOLLOWING || !hasSelectedPage()) return;
        NativeContentItem item = items.get(selectedPosition);
        CreatorGallerySpec creator = followingCreators.get(item.url);
        if (creator == null || !followingVisited.add(item.url)) return;
        if (followingVisited.size() > ShitTokFeedSessionStore.MAX_ITEMS)
            followingVisited.remove(followingVisited.iterator().next());
        followingEmittedCount++;
        followingDistribution.merge(creator.sessionKey, 1, Integer::sum);
        for (int i = selectedPosition - 1; i >= Math.max(0, selectedPosition - 5); i--) {
            CreatorGallerySpec earlier = followingCreators.get(items.get(i).url);
            if (earlier != null && earlier.sessionKey.equals(creator.sessionKey)) {
                followingRepeatCount++;
                break;
            }
        }
    }

    private boolean eligibleVideoAspect(float aspect) {
        return allowsLandscape(ShitTokContentPreference.get(activity))
                ? ShitTokOrientation.immersiveEligible(aspect)
                : ShitTokOrientation.eligible(aspect);
    }

    private boolean eligiblePreference(NativeContentItem item, ContentPreference mode) {
        if (mode == ContentPreference.FOLLOWING) {
            return item.isVideo() && followingCreators.containsKey(item.url)
                    && FollowingInventory.available(FollowingInventory.source(item));
        }
        ShitTokSourceMode sources = ShitTokSourceMode.get(activity);
        String provider = ShitTokAspectPriority.sourceKey(item);
        ShitTokCategoryStrip.Tab tab = ShitTokCategoryStrip.Tab.forPreference(mode);
        return (tab != ShitTokCategoryStrip.Tab.CHAOS || ChaosMix.allows(activity, item))
                && ShitTokFeedSources.allows(tab, provider)
                && ShitTokContentPreference.allowsCreator(activity, mode, item)
                && sources.allowsSource(provider)
                && (!sources.creatorInventory(mode) || sourceMixer.matchesPreference(item, mode));
    }

    boolean shouldDeferHistory(NativeContentItem item, Set<String> recent) {
        return recent.contains(item.url) || seenStore.inHistory(item.url, item.sourceMediaUrl);
    }

    private boolean discoveryExcluded(NativeContentItem item, CrazyShitRepository.StreamInfo stream) {
        if (!eligiblePreference(item, ShitTokContentPreference.get(activity))) return true;
        // Historical viewing and likes are deferred at admission and remain eligible as fallback.
        return false;
    }

    private CreatorGallerySpec followingCreator(NativeContentItem media) {
        return queuePreference == ContentPreference.FOLLOWING && media != null ? followingCreators.get(media.url) : null;
    }

    private NativeContentItem creatorIdentity(NativeContentItem media) {
        CreatorGallerySpec following = followingCreator(media);
        return following == null ? creatorMetadata.identity(media) : following.item;
    }

    private void cacheCreatorMetadata(NativeContentItem media) {
        NativeContentItem identity = creatorIdentity(media);
        creatorFavoriteCache.put(media.url, identity != null && CreatorFavoriteStore.contains(activity, identity));
    }

    private void onCreatorMetadataReady(String url) {
        final int generation = feedGeneration;
        deferUiApply(() -> {
            if (closed || generation != feedGeneration) return;
            int resolvedPosition = indexOfUrl(url);
            if (shareSheet != null && shareSheet.isShowing() && shareSheet.isFor(url)
                    && resolvedPosition >= 0)
                shareSheet.updateCanBlock(!blockCreatorName(items.get(resolvedPosition)).isEmpty());
            if (resolvedPosition >= 0 && isBlockedCreator(items.get(resolvedPosition))) {
                removeBlockedCreatorsFromQueue();
                return;
            }
            // Refresh only creator chrome. Never bind a card, detach a lease or prepare a player.
            for (ChaosHolder holder : playerHolders) {
                if (holder.item != null && url.equals(holder.item.url))
                    holder.bindCreatorChrome(holder.item);
            }
        });
    }

    private void timedAdmissionApply(String phase, Runnable apply) {
        // Only postpone replenishment of an already populated queue. Let an empty
        // destination load, and keep the existing batch identity checks on delivery.
        if (categoryDragTarget != null && !pendingCategoryActivation && hasSelectedPage()) {
            deferredUiApplies.addLast(() -> timedAdmissionApply(phase, apply));
            return;
        }
        long started = android.os.SystemClock.elapsedRealtime();
        Trace.beginSection("zc.shittok.admission_apply");
        try { apply.run(); }
        finally {
            Trace.endSection();
            long duration = android.os.SystemClock.elapsedRealtime() - started;
            admissionApplyCount++;
            admissionApplyTotalMs += duration;
            admissionApplyMaxMs = Math.max(admissionApplyMaxMs, duration);
            ShitTokPoolDiagnostics.record("admissionApply", "phase=" + phase + " ms=" + duration);
        }
    }

    static boolean acceptUnique(NativeContentItem item, Set<String> hidden,
                                Set<String> session) {
        return isMedia(item) && !hidden.contains(item.url) && session.add(item.url);
    }

    private void cancelPendingAutoAdvance() {
        autoAdvancePending = false;
        autoAdvanceFrom = -1;
        autoAdvanceIssuedFrom = -1;
        autoAdvanceGeneration++;
    }

    private void setAutoScrollEnabled(boolean enabled) {
        if (autoScrollEnabled == enabled) return;
        ChaosHolder selectedBeforeToggle = holderAt(selectedPosition);
        boolean pendingFailedClip = autoAdvancePending && selectedBeforeToggle != null
                && selectedBeforeToggle.failurePending;
        autoScrollEnabled = enabled;
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_AUTO_SCROLL, enabled).apply();
        cancelPendingAutoAdvance();
        autoAdvanceIssuedFrom = -1;
        if (pendingFailedClip) requestAutoAdvance(selectedPosition);
        if (!enabled) {
            ChaosHolder selected = holderAt(selectedPosition);
            if (selected != null && selected.player != null
                    && selected.player.getPlaybackState() == Player.STATE_ENDED) {
                selected.handleCompletion(selected.player);
            }
        }
    }

    private void requestAutoAdvance(int fromPosition) {
        if (fullscreenInputLocked() || searchCoverActive || pendingCategoryActivation || interactionOverlayOpen()) return;
        if (!active || !hostResumed || fromPosition != selectedPosition) return;
        // A completion can arrive again while the pager is settling or its queue is loading.
        if (autoAdvanceIssuedFrom == fromPosition
                || (autoAdvancePending && autoAdvanceFrom == fromPosition)) return;
        final int generation = ++autoAdvanceGeneration;
        autoAdvancePending = true;
        autoAdvanceFrom = fromPosition;

        if (fromPosition + 1 < items.size()) {
            if (items.size() - fromPosition <= LOAD_AHEAD_AT) loadMorePool();
            pager.post(new Runnable() {
                @Override public void run() {
                if (generation != autoAdvanceGeneration || !autoAdvancePending
                        || !active || !hostResumed || selectedPosition != fromPosition) return;
                if (fullscreenInputLocked() || pinchingHolder != null || categoryDragTarget != null
                        || interactionOverlayOpen() || holdingClip()) return;
                if (fromPosition + 1 >= items.size()) return;
                RecyclerView recycler = pagerRecycler();
                if (queueUpdateDepth > 0 || (recycler != null && recycler.hasPendingAdapterUpdates())) {
                    pager.postOnAnimation(this);
                    return;
                }
                cancelPendingAutoAdvance();
                autoAdvanceIssuedFrom = fromPosition;
                pager.setCurrentItem(fromPosition + 1, true);
                }
            });
            return;
        }

        loadMorePool();
    }

    private boolean holdingClip() {
        ChaosHolder current = holderAt(selectedPosition);
        return creatorGalleryHandoff || current != null && (current.scrubbing || current.creatorSwipeTracking);
    }

    private void tryPendingAutoAdvance() {
        if (fullscreenInputLocked() || searchCoverActive || interactionOverlayOpen()) return;
        if (!autoAdvancePending || pinchingHolder != null || categoryDragTarget != null || holdingClip()) return;
        int fromPosition = autoAdvanceFrom;
        if (!active || !hostResumed || selectedPosition != fromPosition) {
            autoAdvancePending = false;
            autoAdvanceFrom = -1;
            return;
        }
        if (fromPosition + 1 < items.size()) {
            cancelPendingAutoAdvance();
            requestAutoAdvance(fromPosition);
        }
    }

    private void resolveAhead(int position) {
        if (searchCoverActive) return;
        if (pendingCategoryActivation) { activatePendingCategory(); return; }
        if (!hostResumed) return;
        int ahead = ChaosPreloadPolicy.allowsLookAhead(activity)
                && playbackOwner.allowsSpeculativeWork() ? 2 : 0;
        if (!active) ahead = Math.min(ahead, 2);
        resolveAt(position);
        int direction = preferredSwipeDirection();
        for (int offset = 1; offset <= ahead; offset++) {
            resolveAt(position + direction * offset);
            resolveAt(position - direction * offset);
        }
        requestContinuity();
    }

    private boolean shouldResolvePosition(int position) {
        if (position == selectedPosition) return true;
        if (!ChaosPreloadPolicy.allowsLookAhead(activity) || !playbackOwner.allowsSpeculativeWork()) return false;
        return position >= selectedPosition - 2 && position <= selectedPosition + 2;
    }

    private void resolveAt(int position) {
        if (searchCoverActive) return;
        if (closed) return;
        if (position < 0 || position >= items.size()) return;
        NativeContentItem item = items.get(position);
        boolean categoryReturn = pendingCategoryActivation
                && item.url.equals(pendingCategoryReturnUrl);
        boolean continuity = active && hostResumed && position > selectedPosition
                && position <= selectedPosition + desiredRunway() && continuityWorkNeeded;
        if (isPaging() && !continuity && !categoryReturn) return;
        // Bookmarked clips are foreground handoffs even if they sit behind the
        // outgoing selection. They must not depend on speculative prefetch gates.
        if (position != selectedPosition && !playbackOwner.allowsSpeculativeWork()
                && !continuity && !categoryReturn) return;
        if (continuity && resolving.size() >= 3 && !categoryReturn) return;
        if (streamCache.containsKey(item.url)) {
            prepareVisible(position);
            return;
        }
        if (BunkrMaintenance.isKnown(item.url)) {
            ChaosHolder holder = position == selectedPosition ? holderAt(position) : null;
            if (holder != null && !holder.maintenanceFailure) {
                showSelectedMaintenance(holder, position, item, null);
            }
            return;
        }
        if (unplayable.contains(item.url)) {
            if (shouldRetryResolution(item, position)) {
                unplayable.remove(item.url);
            } else {
                prepareVisible(position);
                return;
            }
        }
        if (!resolving.add(item.url)) {
            prepareVisible(position);
            return;
        }
        if (!sourceRequestsEnabled) { resolving.remove(item.url); return; }

        final int resolutionGeneration = feedGeneration;
        final int resolutionCategoryVersion = categorySelectionVersion;
        final int leaseToken = playbackOwner.token(item.url);
        ShitTokPoolDiagnostics.record("sourceStart", item.url);
        io.execute(() -> {
            if (resolutionGeneration != feedGeneration
                    || resolutionCategoryVersion != categorySelectionVersion || closed) return;
            if (position != selectedPosition && !orientationWorkAllowed
                    && !continuity && !categoryReturn) {
                activity.runOnUiThread(() -> {
                    if (resolutionGeneration == feedGeneration
                            && resolutionCategoryVersion == categorySelectionVersion) {
                        resolving.remove(item.url);
                        requestContinuity();
                    }
                });
                return;
            }
            CrazyShitRepository.StreamInfo stream = ChaosStartupPreloader.takeResolved(item.url);
            Throwable resolveError = null;
            Trace.beginSection("zc.shittok.resolve_bg");
            boolean acquired = false;
            try {
                if (position != selectedPosition) {
                    inventoryResolutionSlots.acquire();
                    acquired = true;
                }
                if (resolutionGeneration != feedGeneration
                        || resolutionCategoryVersion != categorySelectionVersion || closed) return;
                if (stream == null) stream = resolvePlayable(item);
            } catch (Exception error) {
                resolveError = error;
            } finally {
                if (acquired) inventoryResolutionSlots.release();
                Trace.endSection();
            }
            CrazyShitRepository.StreamInfo resolved = stream;
            Throwable failure = resolveError;
            activity.runOnUiThread(() -> {
                if (closed || resolutionGeneration != feedGeneration
                        || resolutionCategoryVersion != categorySelectionVersion) return;
                resolving.remove(item.url);
                ShitTokPoolDiagnostics.record("sourceEnd", item.url);
                if (resolved == null || resolved.mediaUrl == null || resolved.mediaUrl.isEmpty()) {
                    if (BunkrMaintenance.isConfirmed(failure) || BunkrMaintenance.isKnown(item.url)) {
                        int current = indexOfUrl(item.url);
                        ChaosHolder holder = current == selectedPosition ? holderAt(current) : null;
                        if (holder != null && playbackOwner.accepts(item.url, leaseToken)) {
                            showSelectedMaintenance(holder, current, item, failure);
                        }
                        requestContinuity();
                        return;
                    }
                    if (shouldRetryResolution(item, position)) {
                        scheduleResolutionRetry(item, position);
                        return;
                    }
                    unplayable.add(item.url);
                    if (indexOfUrl(item.url) > selectedPosition) consecutiveDryLoads++;
                } else {
                    unplayable.remove(item.url);
                    if (indexOfUrl(item.url) > selectedPosition) consecutiveDryLoads = 0;
                    streamCache.put(item.url, resolved);
                    if (queuePreference == ContentPreference.FOLLOWING && indexOfUrl(item.url) > selectedPosition)
                        followingOrderPending = true;
                }
                if (playbackOwner.accepts(item.url, leaseToken)) prepareVisible(indexOfUrl(item.url));
                else {
                    ShitTokPoolDiagnostics.record("staleResolution", item.url);
                    wakeSelectedFromCache(item.url);
                }
                if (pendingCategoryActivation) post(this::activatePendingCategory);
                requestContinuity();
            });
        });
    }

    private CrazyShitRepository.StreamInfo resolvePlayable(NativeContentItem item)
            throws Exception {
        if (item == null || item.url == null || item.url.isEmpty()) return null;
        return ChaosStartupPreloader.resolveForFeed(activity.getApplicationContext(), item);
    }

    /** A retired request cannot bind a new lease. The current owner may independently
     * consume the URL cache on the next UI turn, after a quick return to that same item. */
    private void wakeSelectedFromCache(String url) {
        pager.post(() -> {
            if (closed || !active || !hostResumed || isPaging() || queueUpdateDepth > 0 || !hasSelectedPage()) return;
            if (!url.equals(items.get(selectedPosition).url)) return;
            playSelected();
        });
    }

    private boolean shouldRetryResolution(NativeContentItem item, int position) {
        if (item == null || item.url == null || item.url.isEmpty()) return false;
        if (!active || !hostResumed || isPaging() || position != selectedPosition) return false;
        if (position < 0 || position >= items.size()) return false;
        if (!item.url.equals(items.get(position).url)) return false;
        return resolveRetried.add(item.url);
    }

    private void scheduleResolutionRetry(NativeContentItem item, int position) {
        if (closed) return;
        ChaosHolder holder = holderAt(position);
        if (holder != null && holder.isBoundTo(item.url, position)) {
            holder.noteResolutionRetry();
            holder.showRetrying();
        }
        pager.postDelayed(() -> {
            if (closed) return;
            if (position < 0 || position >= items.size()) return;
            if (!item.url.equals(items.get(position).url)) return;
            if ((!active || !hostResumed || position != selectedPosition)
                    && !ChaosPreloadPolicy.allowsLookAhead(activity)) {
                resolveRetried.remove(item.url);
                unplayable.add(item.url);
                return;
            }
            unplayable.remove(item.url);
            resolveAt(position);
        }, STREAM_RETRY_DELAY_MS);
    }

    private void prepareVisible(int position) {
        if (searchCoverActive) return;
        if (!active || !hostResumed || isPaging() || closed || position < 0 || position >= items.size()) return;
        NativeContentItem item = items.get(position);
        CrazyShitRepository.StreamInfo stream = streamCache.get(item.url);
        if (position == selectedPosition) AppPerformance.startupItem("feed_prepare", item.url, "cached=" + (stream != null));
        if (stream != null && shouldPreparePlayer(position, selectedPosition)) {
            if (position == selectedPosition) {
                playbackOwner.source(item.url, stream, playbackOwner.token(item.url));
                ChaosHolder holder = holderAt(position);
                if (holder != null) holder.prepare(stream, true);
            } else queueWarmPrepare(position);
        } else if (unplayable.contains(item.url)) {
            ChaosHolder holder = holderAt(position);
            if (holder != null) holder.showResolutionFailureAndSkip(resolveRetried.contains(item.url));
        }
    }

    private void playSelected() {
        if (searchCoverActive || pendingCategoryActivation) return;
        if (!active || !hostResumed || isPaging() || queueUpdateDepth > 0) return;
        if (selectedPosition < 0 || selectedPosition >= items.size()) return;
        if (plannedPosition != selectedPosition || !items.get(selectedPosition).url.equals(plannedUrl)) reconcilePlaybackWindow();
        // Cache hits prepare through resolveAt; async completion prepares through
        // prepareVisible. Dispatching again here repeats the same player work.
        resolveAt(selectedPosition);
    }

    private void pauseNonSelected(int selected) {
        ChaosHolder owner = holderAt(selected);
        // RecyclerView children omit cached/detached holders that still own a player.
        // Pause the registry too, and use holder identity rather than a stale position.
        for (ChaosHolder holder : new ArrayList<>(playerHolders)) {
            if (holder != owner) {
                if (isPaging()) silencePlayer(holder.player);
                else holder.pauseAndRecord();
            }
        }
        RecyclerView rv = pagerRecycler();
        if (rv == null) return;
        for (int i = 0; i < rv.getChildCount(); i++) {
            RecyclerView.ViewHolder raw = rv.getChildViewHolder(rv.getChildAt(i));
            if (raw instanceof ChaosHolder && raw != owner && !playerHolders.contains(raw)) {
                if (isPaging()) silencePlayer(((ChaosHolder) raw).player);
                else ((ChaosHolder) raw).pauseAndRecord();
            }
        }
    }

    /** Silence is immediate; decoder teardown remains on the existing deferred path. */
    private static void silencePlayer(ExoPlayer player) {
        if (player == null) return;
        try { player.setVolume(0f); } catch (Exception ignored) { }
        try { player.pause(); } catch (Exception ignored) { }
    }

    static boolean shouldRunSwipeMaintenance(
            boolean active,
            boolean hostResumed,
            boolean userPaging,
            int scheduledPosition,
            int selectedPosition
    ) {
        return active && hostResumed && !userPaging &&
                scheduledPosition >= 0 && scheduledPosition == selectedPosition;
    }

    private int preferredSwipeDirection() {
        return recentSwipeAt > 0 && SystemClock.elapsedRealtime() - recentSwipeAt <= ShitTokRunwayPolicy.DECAY_MS
                ? recentSwipeDirection : 1;
    }

    private void scheduleSwipePlayerMaintenance(int position) {
        if (maintenancePosition != position) {
            cancelSwipePlayerMaintenance();
            maintenancePosition = position;
        }
        if (shouldRunSwipeMaintenance(active, hostResumed, isPaging(), maintenancePosition, selectedPosition))
            postSwipeMaintenance(SWIPE_PREPARE_IDLE_DELAY_MS);
    }

    private void postSwipeMaintenance(long delay) {
        if (maintenanceScheduled) return;
        maintenanceScheduled = true;
        postDelayed(playerPrepareMaintenanceRunnable, delay);
    }

    private void cancelSwipePlayerMaintenance() {
        if (!pendingWarmPreparePositions.isEmpty()) {
            warmQueueDiscarded += pendingWarmPreparePositions.size();
            if (ShitTokPoolDiagnostics.isEnabled())
                ShitTokPoolDiagnostics.record("warmQueueDiscarded", "count=" + warmQueueDiscarded);
        }
        removeCallbacks(playerPrepareMaintenanceRunnable);
        maintenanceScheduled = false;
        pendingWarmPreparePositions.clear();
        maintenanceResolveIssued = false;
    }

    static boolean shouldQueueWarmPlayer(
            boolean active,
            boolean hostResumed,
            boolean userPaging,
            boolean allowsLookAhead,
            int position,
            int selectedPosition
    ) {
        return active && hostResumed && !userPaging && allowsLookAhead &&
                position != selectedPosition && shouldPreparePlayer(position, selectedPosition);
    }

    private void queueWarmPrepare(int position) {
        if (!shouldQueueWarmPlayer(
                active,
                hostResumed,
                isPaging(),
                ChaosPreloadPolicy.allowsLookAhead(activity) && (playbackOwner.allowsSpeculativeWork()
                        || (position == selectedPosition + 1 && position < items.size()
                            && playbackOwner.allowsContinuityPreparation(items.get(position).url))),
                position,
                selectedPosition)) {
            return;
        }
        NativeContentItem item = items.get(position);
        CrazyShitRepository.StreamInfo cached = streamCache.get(item.url);
        CrazyShitRepository.StreamInfo prepared = playbackOwner.stream(item.url);
        ChaosHolder holder = holderAt(position);
        if (cached != null && prepared != null && java.util.Objects.equals(cached.mediaUrl, prepared.mediaUrl)
                && (holder == null || holder.uiPlayerListener != null && holder.stream == cached)) return;
        if (maintenancePosition != selectedPosition) {
            cancelSwipePlayerMaintenance();
            maintenancePosition = selectedPosition;
        }
        if (!pendingWarmPreparePositions.contains(position)) {
            if (position == selectedPosition + preferredSwipeDirection()) pendingWarmPreparePositions.addFirst(position);
            else pendingWarmPreparePositions.addLast(position);
        }
        postSwipeMaintenance(SWIPE_PREPARE_IDLE_DELAY_MS);
    }

    private void runDeferredPrepareMaintenance() {
        int position = maintenancePosition;
        if (searchCoverActive || pendingCategoryActivation || !shouldRunSwipeMaintenance(
                active, hostResumed, isPaging(), position, selectedPosition)) {
            maintenanceScheduled = false;
            return;
        }
        if (!maintenanceResolveIssued) {
            maintenanceResolveIssued = true;
            if (playbackOwner.allowsSpeculativeWork()) resolveAhead(position);
        }
        // Cache hits and owner callbacks can enqueue while this pass is running.
        Integer target = null;
        while (!pendingWarmPreparePositions.isEmpty()) {
            int candidate = pendingWarmPreparePositions.removeFirst();
            if (candidate != selectedPosition &&
                    shouldPreparePlayer(candidate, selectedPosition) && candidate < items.size()
                    && (playbackOwner.allowsSpeculativeWork()
                        || playbackOwner.allowsContinuityPreparation(items.get(candidate).url))) {
                target = candidate;
                break;
            }
        }
        if (target != null) {
            NativeContentItem item = items.get(target);
            CrazyShitRepository.StreamInfo stream = streamCache.get(item.url);
            if (stream != null && playbackOwner.source(item.url, stream, playbackOwner.token(item.url))) {
                ChaosHolder holder = holderAt(target);
                CrazyShitRepository.StreamInfo assigned = playbackOwner.stream(item.url);
                if (holder != null && assigned != null && java.util.Objects.equals(assigned.mediaUrl, stream.mediaUrl))
                    holder.prepare(stream, false);
            }
        }
        maintenanceScheduled = false;

        if (!pendingWarmPreparePositions.isEmpty() &&
                shouldRunSwipeMaintenance(
                        active, hostResumed, isPaging(), position, selectedPosition)) {
            postSwipeMaintenance(SWIPE_PREPARE_STAGGER_MS);
        }
    }

    private void pauseAll() {
        ShitTokSmartRanker.endSession();
        for (ChaosHolder holder : new ArrayList<>(playerHolders)) {
            holder.pauseAndRecord();
        }

        RecyclerView rv = pagerRecycler();
        if (rv == null) return;
        for (int i = 0; i < rv.getChildCount(); i++) {
            RecyclerView.ViewHolder raw = rv.getChildViewHolder(rv.getChildAt(i));
            if (raw instanceof ChaosHolder && !playerHolders.contains(raw)) {
                ((ChaosHolder) raw).pauseAndRecord();
            }
        }
    }

    private void rememberSelectedPosition() {
        for (ChaosHolder holder : playerHolders) {
            if (holder.boundPosition != selectedPosition || holder.item == null ||
                    holder.player == null || !hasSelectedPage() ||
                    !holder.item.url.equals(items.get(selectedPosition).url)) continue;
            try {
                playbackOwner.remember(holder.item.url, holder.player.getCurrentPosition());
                sessionResume.remember(holder.item.url, holder.player.getCurrentPosition(),
                        holder.player.getDuration());
            } catch (Exception ignored) {
            }
            return;
        }
    }

    private void releaseAllPlayers() {
        Trace.beginSection("zc.shittok.release");
        try { releaseFeedPlayers(); } finally { Trace.endSection(); }
    }

    private void releaseFeedPlayers() {
        for (ChaosHolder holder : new ArrayList<>(playerHolders)) {
            holder.releasePlayer();
        }

        RecyclerView rv = pagerRecycler();
        if (rv != null) {
            for (int i = 0; i < rv.getChildCount(); i++) {
                RecyclerView.ViewHolder raw = rv.getChildViewHolder(rv.getChildAt(i));
                if (raw instanceof ChaosHolder) ((ChaosHolder) raw).releasePlayer();
            }
        }
        playbackOwner.release();
        plannedPosition = -1;
    }

    private void refreshSelectedLikeStateLater(int position) {
        if (pager == null || !active || !hostResumed || isPaging()) return;
        ChaosHolder selected = holderAt(position);
        if (selected != null) selected.clearChangedSocialAccount();
        pager.postDelayed(() -> {
            if (!active || !hostResumed || isPaging() || position != selectedPosition) return;
            ChaosHolder holder = holderAt(position);
            if (holder != null) {
                holder.refreshVideoLikeState();
                holder.refreshCommentCount();
            }
        }, 220L);
    }

    private void syncLoadingIndicators() {
        initialProgress.setVisibility((categoryWaitingVisible && pendingCategoryActivation)
                || (items.isEmpty() && (poolLoading || !initialUiDrawn
                        || queuePreference == ContentPreference.FOLLOWING && followingFetching))
                ? View.VISIBLE : View.GONE);
        for (ChaosHolder holder : new ArrayList<>(playerHolders)) holder.syncLoading();
    }

    private void syncVisibleChrome() {
        RecyclerView rv = pagerRecycler();
        if (rv == null) return;
        for (int i = 0; i < rv.getChildCount(); i++) {
            RecyclerView.ViewHolder raw = rv.getChildViewHolder(rv.getChildAt(i));
            if (raw instanceof ChaosHolder) ((ChaosHolder) raw).syncOrientationChrome();
        }
    }

    static String formatPlaybackTime(long millis) {
        return FullscreenPlayerStyle.time(millis);
    }

    private int portraitViewportBottomInset() {
        if (clearDisplay || activity.getResources().getConfiguration().orientation ==
                Configuration.ORIENTATION_LANDSCAPE) {
            return 0;
        }
        // Keep the old resting viewport while leaving the vertical pager full-height so
        // incoming/outgoing pages can pass visibly behind the floating glass navbar.
        return ZeroChillUi.dimension(activity, R.dimen.zc_bottom_nav_height) + dp(8);
    }

    private ChaosHolder holderAt(int position) {
        if (position < 0 || position >= items.size()) return null;
        RecyclerView rv = pagerRecycler();
        if (rv == null) return null;
        RecyclerView.ViewHolder raw = rv.findViewHolderForAdapterPosition(position);
        if (raw instanceof ChaosHolder && ((ChaosHolder) raw).isBoundTo(items.get(position).url, position))
            return (ChaosHolder) raw;
        // Targeted removals can update our URL binding before RecyclerView completes layout.
        for (int i = 0; i < rv.getChildCount(); i++) {
            raw = rv.getChildViewHolder(rv.getChildAt(i));
            if (raw instanceof ChaosHolder && ((ChaosHolder) raw).isBoundTo(items.get(position).url, position))
                return (ChaosHolder) raw;
        }
        return null;
    }

    private RecyclerView pagerRecycler() {
        if (pager == null || pager.getChildCount() == 0) return null;
        View child = pager.getChildAt(0);
        return child instanceof RecyclerView ? (RecyclerView) child : null;
    }

    private void markSeen(int position) {
        if (position < 0 || position >= items.size()) return;
        NativeContentItem item = items.get(position);
        String url = item.url;
        if (url == null || url.isEmpty()) return;
        ShitTokSmartRanker.register(item);
        CrazyShitRepository.StreamInfo stream = streamCache.get(url);
        seenStore.watch(url, stream == null ? item.sourceMediaUrl : stream.mediaUrl);
        recentUrls.remove(url);
        recentUrls.addFirst(url);
        recentSet.add(url);
        while (recentUrls.size() > MAX_RECENT) {
            String removed = recentUrls.removeLast();
            recentSet.remove(removed);
        }
        removeCallbacks(saveRecentRunnable);
        postDelayed(saveRecentRunnable, RECENT_SAVE_DELAY_MS);
    }

    private void loadRecent() {
        String raw = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_RECENT, "[]");
        try {
            JSONArray array = new JSONArray(raw == null ? "[]" : raw);
            for (int i = 0; i < array.length() && recentUrls.size() < MAX_RECENT; i++) {
                String url = array.optString(i, "").trim();
                if (url.isEmpty() || recentSet.contains(url)) continue;
                recentUrls.addLast(url);
                recentSet.add(url);
            }
        } catch (Exception ignored) {
        }
    }

    private void flushRecent() {
        removeCallbacks(saveRecentRunnable);
        saveRecentNow();
    }

    private void saveRecentNow() {
        seenStore.flush();
        ArrayList<String> snapshot = new ArrayList<>(recentUrls);
        Context appContext = activity.getApplicationContext();
        RECENT_PERSIST_IO.execute(() -> {
            JSONArray array = new JSONArray();
            for (String url : snapshot) array.put(url);
            appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_RECENT, array.toString())
                    .commit();
        });
    }

    private void loadHidden() {
        String raw = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_HIDDEN, "[]");
        try {
            JSONArray array = new JSONArray(raw == null ? "[]" : raw);
            for (int i = 0; i < array.length() && hiddenUrls.size() < MAX_HIDDEN; i++) {
                String url = array.optString(i, "").trim();
                if (!url.isEmpty()) hiddenUrls.add(url);
            }
        } catch (Exception ignored) {
        }
    }

    private void saveHidden() {
        JSONArray array = new JSONArray();
        for (String url : hiddenUrls) array.put(url);
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_HIDDEN, array.toString())
                .apply();
    }

    private void reloadBlockedCreatorKeys() {
        blockedCreatorKeys.clear();
        blockedCreatorKeys.addAll(ShitTokBlockedCreatorStore.keys(activity));
    }

    private String blockCreatorName(NativeContentItem item) {
        CreatorGallerySpec followed = followingCreator(item);
        if (followed != null) return followed.item.title;
        String name = ShitTokCreatorMetadata.creatorName(item);
        if (!name.isEmpty()) return name;
        NativeContentItem identity = creatorMetadata.identity(item);
        return identity == null ? "" : identity.title.trim();
    }

    private boolean isBlockedCreator(NativeContentItem item) {
        if (blockedCreatorKeys.isEmpty()) return false;
        String key = ShitTokBlockedCreatorStore.keyForName(blockCreatorName(item));
        return !key.isEmpty() && blockedCreatorKeys.contains(key);
    }

    private void blockCreatorFromChaos(NativeContentItem item) {
        String creator = blockCreatorName(item);
        if (creator.isEmpty()) return;
        String key = ShitTokBlockedCreatorStore.blockName(activity, creator);
        if (key.isEmpty()) return;
        ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.SHITTOK, ZeroChillDiagnostics.Event.SHITTOK_FEEDBACK);
        blockedCreatorKeys.add(key);
        ZeroChillToast.makeText(
                activity,
                "Blocked " + creator + " from ShitTok.",
                ZeroChillToast.LENGTH_SHORT
        ).show();
        removeBlockedCreatorsFromQueue();
    }

    private void removeBlockedCreatorsFromQueue() {
        if (isPaging()) { deferUiApply(this::removeBlockedCreatorsFromQueue); return; }
        beginQueueUpdate();
        try {
        ShitTokQueuePruner.Result result = ShitTokQueuePruner.removeBlockedCreators(
                items,
                blockedCreatorKeys,
                selectedPosition, this::isBlockedCreator
        );
        if (result.removed.isEmpty()) return;
        queueSelectedUrl = items.isEmpty() ? "" : items.get(result.targetPosition).url;
        queueSelectedPosition = result.targetPosition;
        syncQueueSelection();
        playbackOwner.revokeAudio();
        plannedPosition = -1;

        cancelPendingAutoAdvance();
        cancelSwipePlayerMaintenance();
        resetCreatorSwipePreview();

        Set<String> removedUrls = new HashSet<>();
        for (NativeContentItem removed : result.removed) {
            if (removed != null && removed.url != null && !removed.url.isEmpty()) {
                removedUrls.add(removed.url);
            }
        }
        for (ChaosHolder holder : new ArrayList<>(playerHolders)) {
            if (holder.item != null && removedUrls.contains(holder.item.url)) {
                holder.releasePlayer();
            }
        }
        if (result.selectedRemoved) {
            sessionResume.clear();
            exitManualFullscreen();
        }

        selectedPosition = result.targetPosition;
        publishQueueChange(() -> {
            for (int index = result.removedPositions.size() - 1; index >= 0; index--)
                adapter.notifyItemRemoved(result.removedPositions.get(index));
        });
        syncHolderPositionsAfterQueuePrune();
        if (items.isEmpty()) {
            initialProgress.setVisibility(View.VISIBLE);
            empty.setVisibility(View.GONE);
            pager.setCurrentItem(0, false);
            loadMorePool();
            return;
        }

        initialProgress.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        pager.setCurrentItem(selectedPosition, false);
        markSeen(selectedPosition);
        pauseNonSelected(selectedPosition);
        resolveAhead(selectedPosition);
        playSelected();
        if (items.size() - selectedPosition <= LOAD_AHEAD_AT) loadMorePool();
        } finally { endQueueUpdate(); }
    }

    private void syncHolderPositionsAfterQueuePrune() {
        Set<ChaosHolder> holders = Collections.newSetFromMap(new IdentityHashMap<>());
        holders.addAll(playerHolders);
        RecyclerView recycler = pagerRecycler();
        if (recycler != null) {
            for (int index = 0; index < recycler.getChildCount(); index++) {
                RecyclerView.ViewHolder holder = recycler.getChildViewHolder(recycler.getChildAt(index));
                if (holder instanceof ChaosHolder) holders.add((ChaosHolder) holder);
            }
        }
        for (ChaosHolder holder : holders) {
            if (holder.item == null) continue;
            int position = items.indexOf(holder.item);
            holder.boundPosition = position >= 0 ? position : RecyclerView.NO_POSITION;
            if (position < 0) { silencePlayer(holder.player); holder.releasePlayer(); }
        }
    }

    private void hideFromChaos(NativeContentItem item) {
        if (isPaging()) { deferUiApply(() -> hideFromChaos(item)); return; }
        if (item == null || item.url == null || item.url.isEmpty()) return;
        ShitTokSmartRanker.action(item, ShitTokSmartRanker.Action.NOT_INTERESTED);
        ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.SHITTOK, ZeroChillDiagnostics.Event.SHITTOK_FEEDBACK);
        beginQueueUpdate();
        try {
        hiddenUrls.remove(item.url);
        hiddenUrls.add(item.url);
        while (hiddenUrls.size() > MAX_HIDDEN) {
            String oldest = hiddenUrls.iterator().next();
            hiddenUrls.remove(oldest);
        }
        saveHidden();

        int index = items.indexOf(item);
        if (index < 0) return;
        ChaosHolder holder = holderAt(index);
        if (holder != null) holder.releasePlayer();
        if (index == selectedPosition) sessionResume.clear();
        streamCache.remove(item.url);
        unplayable.remove(item.url);
        cancelPlaybackRetry(item.url);
        resolving.remove(item.url);
        resolveRetried.remove(item.url);
        items.remove(index);
        publishQueueChange(() -> adapter.notifyDataSetChanged());
        ZeroChillToast.makeText(activity, "Won't show this clip again.", ZeroChillToast.LENGTH_SHORT).show();

        if (items.isEmpty()) {
            exitManualFullscreen();
            selectedPosition = 0;
            initialProgress.setVisibility(View.VISIBLE);
            loadMorePool();
            return;
        }

        int target = selectedPosition;
        pager.setCurrentItem(target, false);
        markSeen(target);
        resolveAhead(target);
        playSelected();
        } finally { endQueueUpdate(); }
    }

    static boolean shouldOfferLandscapeFullscreen(float aspectRatio) {
        return aspectRatio > 1.1f;
    }

    static void configurePosterPresentation(ImageView image, boolean horizontal) {
        // Horizontal posters match the FIT-sized video instead of cropping fullscreen.
        // Transparent unused space leaves the approved ambient backdrop visible.
        image.setScaleType(horizontal ? ImageView.ScaleType.FIT_CENTER
                : ImageView.ScaleType.CENTER_CROP);
        image.setBackgroundColor(horizontal ? Color.TRANSPARENT : Color.rgb(20, 20, 22));
    }

    private boolean isLandscape() {
        return activity.getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
    }

    boolean landscapePlayerVisible() {
        return isLandscape() && !landscapeFullscreenDismissed;
    }

    boolean fullscreenInputLocked() {
        return manualFullscreen || landscapePlayerVisible();
    }

    private void setFeedPagingEnabled(boolean enabled) {
        pager.setUserInputEnabled(enabled && !fullscreenInputLocked());
    }

    private void enterManualFullscreen(ChaosHolder holder) {
        if (manualFullscreen || holder == null || !holder.horizontalVideo || !holder.ownsPlayback()) return;
        manualFullscreen = true;
        landscapeFullscreenDismissed = false;
        continuityTouchTracking = false;
        resetTemporaryPinch();
        resetCreatorSwipePreview();
        cancelPendingAutoAdvance();
        setFeedPagingEnabled(false);
        updateSourceControlVisibility();
        PhoneOrientationPolicy.enterSensorFullscreen(activity);
        holder.syncOrientationChrome();
    }

    private void exitManualFullscreen() {
        if (manualFullscreen) exitFullscreenPlayer();
        else resetTemporaryPinch();
    }

    private void exitFullscreenPlayer() {
        if (!fullscreenInputLocked()) return;
        boolean requestedOrientation = manualFullscreen;
        manualFullscreen = false;
        // Keep late rotation callbacks from reopening the player after a quick Back.
        landscapeFullscreenDismissed = true;
        resetTemporaryPinch();
        setFeedPagingEnabled(active && hostResumed && !searchCoverActive
                && !pendingCategoryActivation && !interactionOverlayOpen());
        updateSourceControlVisibility();
        if (requestedOrientation) PhoneOrientationPolicy.exitFullscreenVideo(activity);
        syncVisibleChrome();
    }

    boolean exitSensorFullscreenForBack() {
        if (fullscreenInputLocked()) {
            exitFullscreenPlayer();
            return true;
        }
        if (pinchingHolder != null) {
            resetTemporaryPinch();
            return true;
        }
        if (clearDisplay) {
            setClearDisplay(false);
            return true;
        }
        return false;
    }

    static boolean shouldEnterClearDisplay(float scale) {
        return scale <= 0.78f;
    }

    static boolean shouldExitClearDisplay(float scale) {
        return scale >= 1.22f;
    }

    static boolean shouldShowPausedChrome(boolean userPaused, boolean clearDisplay) {
        return userPaused && !clearDisplay;
    }

    private void setClearDisplay(boolean clear) {
        if (clearDisplay == clear) return;
        clearDisplay = clear;
        updateSourceControlVisibility();
        host.onClearDisplayChanged(clear);

        RecyclerView rv = pagerRecycler();
        if (rv == null) return;
        for (int i = 0; i < rv.getChildCount(); i++) {
            RecyclerView.ViewHolder raw = rv.getChildViewHolder(rv.getChildAt(i));
            if (raw instanceof ChaosHolder) {
                ((ChaosHolder) raw).applyClearDisplay(clear);
            }
        }
    }

    private void resetTemporaryPinch() {
        resetTemporaryPinch(false);
    }

    private void updateSourceControlVisibility() {
        host.onSourceSelectorVisibilityChanged(!clearDisplay && !fullscreenInputLocked()
                && (pinchingHolder == null || !pinchingHolder.pinch.suppressesFeedChrome()));
    }

    private void resetTemporaryPinch(boolean preserveFocusForPaging) {
        // DRAGGING arrives before currentItem changes. Focus belongs to the feed
        // across that drag, including a canceled swipe; selection migrates it later.
        if (pinchingHolder != null
                && (!preserveFocusForPaging || !pinchingHolder.pinch.isFocusMode())) {
            pinchingHolder.pinch.reset();
        }
        // These existing UI transition boundaries also invalidate optional interaction work.
        for (ChaosHolder holder : playerHolders) holder.cancelInteractionUi();
    }

    private void setChaosMuted(boolean muted) {
        chaosMuted = muted;
        playbackOwner.setMuted(muted);
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_MUTED, muted)
                .apply();
        RecyclerView rv = pagerRecycler();
        if (rv == null) return;
        for (int i = 0; i < rv.getChildCount(); i++) {
            RecyclerView.ViewHolder raw = rv.getChildViewHolder(rv.getChildAt(i));
            if (raw instanceof ChaosHolder) ((ChaosHolder) raw).applyMuteState();
        }
    }

    private void share(NativeContentItem item) {
        if (item == null || item.url.isEmpty() || closed) return;
        if (shareSheet != null && shareSheet.isShowing()) return;
        ChaosHolder holder = holderAt(selectedPosition);
        if (holder == null || holder.item == null || !item.url.equals(holder.item.url)) return;
        final NativeContentItem selectedItem = item;
        ShitTokShareSheet.Actions actions = new ShitTokShareSheet.Actions();
        if (fullscreenInputLocked()) {
            actions.download = holder::downloadCurrentVideo;
            actions.mute = () -> setChaosMuted(!chaosMuted);
            actions.muteLabel = chaosMuted ? "Unmute" : "Mute";
        } else {
            actions.clearView = () -> {
                if (holder.ownsPlayback() && holder.item == selectedItem && !fullscreenInputLocked()) {
                    setClearDisplay(true);
                }
            };
            actions.autoScrollOn = autoScrollEnabled;
            actions.canBlock = !blockCreatorName(selectedItem).isEmpty();
            actions.notInterested = () -> hideFromChaos(selectedItem);
            actions.autoScroll = () -> setAutoScrollEnabled(!autoScrollEnabled);
            actions.blockCreator = () -> confirmBlockCreator(selectedItem);
        }
        actions.report = () -> showPlaybackReport(holder);
        actions.details = holder::openCurrentDetails;
        cancelPendingAutoAdvance();
        shareSheet = new ShitTokShareSheet(activity, selectedItem, holder.diagnosticStream(), actions);
        shareSheet.setOnDismissListener(dialog -> {
            if (shareSheet == dialog) shareSheet = null;
            resumeAutoAfterOverlay();
        });
        shareSheet.show();
    }

    private boolean interactionOverlayOpen() {
        return (shareSheet != null && shareSheet.isShowing())
                || saveMenu.isOpen()
                || (actionDialog != null && actionDialog.isShowing())
                || (commentsDialog != null && commentsDialog.isShowing());
    }

    private void resumeAutoAfterOverlay() {
        // Run after an action has had a chance to open comments or a confirmation dialog.
        pager.post(() -> {
            if (closed || interactionOverlayOpen()) return;
            ChaosHolder holder = holderAt(selectedPosition);
            if (holder == null || holder.player == null) return;
            if (fullscreenInputLocked()) {
                holder.armFullscreenAutoHide();
            } else if (holder.failurePending) requestAutoAdvance(selectedPosition);
            else if (holder.player.getPlaybackState() == Player.STATE_ENDED)
                holder.handleCompletion(holder.player);
        });
    }

    private void confirmBlockCreator(NativeContentItem item) {
        String creator = blockCreatorName(item);
        if (creator.isEmpty()) return;
        cancelPendingAutoAdvance();
        actionDialog = new ZeroChillDialog.Builder(activity)
                .setTitle("Block " + creator + "?")
                .setMessage("Hide this creator from ShitTok. Unblock in Settings → ShitTok → Blocked ShitTok creators. Favorites, downloads and history are kept.")
                .setPositiveButton("Block Creator", (dialog, which) -> blockCreatorFromChaos(item))
                .setNegativeButton("Cancel", null).create();
        actionDialog.setOnDismissListener(dialog -> {
            if (actionDialog == dialog) actionDialog = null;
            resumeAutoAfterOverlay();
        });
        actionDialog.show();
    }

    private void retryPlayback(ChaosHolder holder, PlaybackException originalError) {
        if (closed || !sourceRequestsEnabled || !active || !hostResumed || isPaging()) return;
        if (holder == null || holder.item == null || holder.item.url.isEmpty()) return;
        NativeContentItem retryItem = holder.item;
        String pageUrl = retryItem.url;
        int position = holder.boundPosition;
        final int retryToken = playbackOwner.token(pageUrl);
        if (retryToken < 0 || holderAt(position) != holder || resolving.contains(pageUrl)) return;

        holder.showRetrying();
        PlaybackFailureHistory.record(PlaybackFailureHistory.Event.FEED_RETRY_STARTED, pageUrl, holder.diagnosticStream() == null ? null : holder.diagnosticStream().mediaUrl, holder.player, originalError);
        holder.releasePlayer();
        playbackOwner.invalidateSource(pageUrl);
        final int retryGeneration = feedGeneration;
        final int retryCategory = categorySelectionVersion;
        streamCache.remove(pageUrl);
        unplayable.remove(pageUrl);
        if (showSelectedMaintenance(holder, position, retryItem, originalError)) return;
        resolveRetried.add(pageUrl);
        resolving.add(pageUrl);
        PlaybackRetry retry = new PlaybackRetry();
        playbackRetries.put(pageUrl, retry);

        io.execute(() -> {
            if (retry.cancelled || closed || retryGeneration != feedGeneration
                    || retryCategory != categorySelectionVersion) return;
            CrazyShitRepository.StreamInfo refreshed = null;
            Throwable refreshError = null;
            try {
                refreshed = resolvePlayable(retryItem);
            } catch (Exception error) {
                refreshError = error;
            }
            CrazyShitRepository.StreamInfo resolved = refreshed;
            Throwable failure = refreshError;
            activity.runOnUiThread(() -> {
                if (closed || retryGeneration != feedGeneration || retryCategory != categorySelectionVersion
                        || playbackRetries.get(pageUrl) != retry) {
                    ShitTokPoolDiagnostics.record("retryStale", "discarded=true");
                    PlaybackFailureHistory.record(PlaybackFailureHistory.Event.FEED_RETRY_STALE, pageUrl, null, null, failure);
                    return;
                }
                cancelPlaybackRetry(pageUrl);
                if (!active || !hostResumed || !playbackOwner.accepts(pageUrl, retryToken)) {
                    ShitTokPoolDiagnostics.record("retryStale", "discarded=true");
                    return;
                }
                boolean valid = resolved != null
                        && resolved.mediaUrl != null
                        && !resolved.mediaUrl.isEmpty();
                int currentPosition = indexOfUrl(pageUrl);
                if (currentPosition < 0) return;
                ChaosHolder currentHolder = holderAt(currentPosition);
                boolean ownsRequest = !isPaging() && !searchCoverActive && currentHolder == holder;
                PlaybackFailureHistory.record(valid ? PlaybackFailureHistory.Event.FEED_RETRY_RESOLVED
                        : PlaybackFailureHistory.Event.FEED_RETRY_FAILED, pageUrl,
                        valid ? resolved.mediaUrl : null, null, failure);
                if (!ownsRequest) PlaybackFailureHistory.record(PlaybackFailureHistory.Event.FEED_RETRY_STALE, pageUrl, null, null, failure);
                if (!valid && (BunkrMaintenance.isConfirmed(failure) || BunkrMaintenance.isKnown(pageUrl))) {
                    if (!ownsRequest || !showSelectedMaintenance(holder, currentPosition, retryItem, failure)) {
                        prepareVisible(currentPosition);
                        requestContinuity();
                    }
                    return;
                }
                if (valid) {
                    unplayable.remove(pageUrl);
                    streamCache.put(pageUrl, resolved);
                } else {
                    unplayable.add(pageUrl);
                }

                if (!ownsRequest) {
                    prepareVisible(currentPosition);
                    return;
                }
                if (!valid) {
                    holder.showPlayerFailureAndSkip(originalError, "Fresh stream lookup failed");
                    return;
                }
                playbackOwner.source(pageUrl, resolved, retryToken);
                holder.prepare(resolved, currentPosition == selectedPosition);
            });
        });
    }

    private boolean showSelectedMaintenance(
            ChaosHolder holder, int position, NativeContentItem item, Throwable failure
    ) {
        if (closed || !active || !hostResumed || isPaging()
                || position != selectedPosition || holderAt(position) != holder
                || !holder.isBoundTo(item.url, position)) return false;
        if (!BunkrMaintenanceUi.showIfConfirmed(activity, item.url, failure, () -> {
            if (active && hostResumed && position == selectedPosition && holderAt(position) == holder
                    && holder.isBoundTo(item.url, position)) retryPlayback(holder, holder.lastPlaybackError);
        })) return false;
        holder.showMaintenanceFailure();
        return true;
    }

    private void showPlaybackReport(ChaosHolder holder) {
        if (holder == null || holder.item == null) return;
        ShitTokPoolDiagnostics.setEnabled(true);
        String report = ChaosPlaybackDiagnostics.build(
                holder.item,
                holder.diagnosticStream(),
                holder.lastPlaybackError,
                holder.lastFailureStage,
                holder.retryAttempted
        ) + "\nOrientation: " + orientationAdmission.describe(holder.item.url)
                + "\n\n" + playbackDiagnostics();
        cancelPendingAutoAdvance();
        actionDialog = new ZeroChillDialog.Builder(activity)
                .setTitle("Playback report")
                .setMessage(report)
                .setPositiveButton("Copy", (dialog, which) -> copyPlaybackReport(report))
                .setNeutralButton("Share", (dialog, which) -> sharePlaybackReport(report))
                .setNegativeButton("Close", null)
                .create();
        actionDialog.setOnDismissListener(dialog -> {
            if (actionDialog == dialog) actionDialog = null;
            resumeAutoAfterOverlay();
        });
        actionDialog.show();
    }

    private void copyPlaybackReport(String report) {
        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(
                Context.CLIPBOARD_SERVICE
        );
        if (clipboard == null) {
            ZeroChillToast.makeText(activity, "Clipboard isn't available.", ZeroChillToast.LENGTH_SHORT).show();
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("CrazyShit playback report", report));
        ZeroChillToast.makeText(activity, "Playback report copied.", ZeroChillToast.LENGTH_SHORT).show();
    }

    private void sharePlaybackReport(String report) {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_SUBJECT, "CrazyShit playback report");
        share.putExtra(Intent.EXTRA_TEXT, report);
        activity.startActivity(Intent.createChooser(share, "Share playback report"));
    }

    private void showSaveOptions(NativeContentItem target) {
        if (target == null || target.url.isEmpty() || closed || interactionOverlayOpen()) return;
        cancelPendingAutoAdvance();
        saveMenu.show(activity, target, () -> toggleSaved(target, null), this::resumeAutoAfterOverlay);
    }

    private void toggleSaved(NativeContentItem item, TextView button) {
        if (item == null) return;
        boolean saved = LibrarySaveActions.toggleWatchLater(activity, item, () -> {
            updateSaveButton(item, button);
            ChaosHolder selected = holderAt(selectedPosition);
            if (selected != null && selected.item != null && selected.item.url.equals(item.url)) {
                updateSaveButton(item, selected.save);
                updateSaveButton(item, selected.landscapeSave);
            }
        });
        if (saved) ShitTokSmartRanker.action(item, ShitTokSmartRanker.Action.FAVORITE);
    }

    private void updateSaveButton(NativeContentItem item, TextView button) {
        if (button == null || item == null) return;
        boolean saved = FavoriteStore.contains(activity, item.url);
        ShitTokRailIcon.WATCH_LATER.bind(button, AppearanceTheme.accent(activity), saved);
        button.setContentDescription(saved ? "Saved to Watch Later, save options" : "Save options");
    }

    private void openInlineComments(NativeContentItem item) {
        resetTemporaryPinch();
        if (item == null || item.url == null || item.url.isEmpty()) return;
        SocialContentContextStore.remember(activity, item);
        if (commentsDialog != null && commentsDialog.isShowing()) return;

        pager.animate().cancel();
        pager.setScaleX(1f);
        pager.setScaleY(1f);
        setFeedPagingEnabled(false);
        cancelPendingAutoAdvance();
        commentsDialog = InlineCommentsDialog.forShitTok(activity, item,
                new InlineCommentsDialog.ResizeListener() {
                    @Override
                    public void onSheetTopChanged(int topOnScreen) {
                        resizeForComments(topOnScreen);
                    }

                    @Override
                    public void onSheetClosed() {
                        commentsDialog = null;
                        ChaosHolder holder = holderAt(selectedPosition);
                        if (holder != null) holder.refreshCommentCount();
                        restoreAfterComments();
                        resumeAutoAfterOverlay();
                    }
                }
        );
        commentsDialog.show();
    }

    private void resizeForComments(int sheetTopOnScreen) {
        ChaosHolder holder = holderAt(selectedPosition);
        if (holder != null) holder.resizeMediaForComments(sheetTopOnScreen);
    }

    private void restoreAfterComments() {
        if (pager == null) return;
        pager.animate().cancel();
        pager.setScaleX(1f);
        pager.setScaleY(1f);
        ChaosHolder holder = holderAt(selectedPosition);
        if (holder == null) {
            setFeedPagingEnabled(true);
            return;
        }
        holder.restoreMediaAfterComments(() -> {
            setFeedPagingEnabled(true);
            holder.showControlsTemporarily();
        });
    }

    private void preloadReadyComments(NativeContentItem item, int position) {
        // ZeroChill comments are Supabase rows, so no hidden source-site preload is needed.
    }

    private boolean supportsComments(NativeContentItem item) {
        return item != null && item.url != null && !item.url.trim().isEmpty();
    }

    static int visibleCommentCount(List<ZeroChillSocialRepository.Comment> loaded) {
        if (loaded == null || loaded.isEmpty()) return 0;
        int visible = 0;
        for (ZeroChillSocialRepository.Comment comment : loaded) {
            if (comment != null && !comment.deleted()) visible++;
        }
        return visible;
    }

    private void haptic(View view) {
        if (view == null) return;
        if (!activity.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                .getBoolean("haptics_enabled", true)) return;
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private GlideUrl imageWithHeaders(String imageUrl, String pageUrl) {
        LazyHeaders.Builder headers = new LazyHeaders.Builder()
                .addHeader("Referer", pageUrl == null || pageUrl.isEmpty() ? SITE : pageUrl)
                .addHeader("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8");
        try {
            headers.addHeader("User-Agent", WebSettings.getDefaultUserAgent(activity));
        } catch (Exception ignored) {
        }
        try {
            String cookies = CookieManager.getInstance().getCookie(imageUrl);
            if ((cookies == null || cookies.trim().isEmpty()) && pageUrl != null) {
                cookies = CookieManager.getInstance().getCookie(pageUrl);
            }
            if (cookies != null && !cookies.trim().isEmpty()) headers.addHeader("Cookie", cookies);
        } catch (Exception ignored) {
        }
        return new GlideUrl(imageUrl, headers.build());
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class ChaosAdapter extends RecyclerView.Adapter<ChaosHolder> {
        @Override
        public int getItemCount() {
            return items.size();
        }

        @NonNull
        @Override
        public ChaosHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new ChaosHolder(parent);
        }

        @Override
        public void onBindViewHolder(@NonNull ChaosHolder holder, int position) {
            long at = android.os.SystemClock.elapsedRealtime();
            Trace.beginSection("zc.shittok.holder_bind");
            try { holder.bind(items.get(position), position); holder.attachLease(); }
            finally { Trace.endSection(); }
            ShitTokPoolDiagnostics.record("holderBind", "ms=" + (android.os.SystemClock.elapsedRealtime()-at));
            ShitTokPoolDiagnostics.record("bind", "position=" + position);
            if (!closed && active && hostResumed && !isPaging()) pager.post(() -> {
                if (!closed && active && hostResumed && !isPaging()) playSelected();
            });
        }

        @Override
        public void onViewRecycled(@NonNull ChaosHolder holder) {
            holder.resetVisualMotion();
            holder.detachLease();
            playerHolders.remove(holder);
            ShitTokPoolDiagnostics.record("recycle", "position=" + holder.boundPosition);
            super.onViewRecycled(holder);
        }

        @Override
        public void onViewDetachedFromWindow(@NonNull ChaosHolder holder) {
            holder.resetVisualMotion();
            holder.detachLease();
            super.onViewDetachedFromWindow(holder);
        }

        @Override
        public void onViewAttachedToWindow(@NonNull ChaosHolder holder) {
            int position = holder.getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION && position < items.size()
                    && holder.item == items.get(position)) {
                holder.boundPosition = position;
            }
            super.onViewAttachedToWindow(holder);
            holder.attachLease();
            if (position == selectedPosition && active && hostResumed && !closed && !isPaging()) pager.post(() -> {
                if (!closed && !isPaging()) playSelected();
            });
        }
    }

    private final class ChaosHolder extends RecyclerView.ViewHolder {
        final FrameLayout root;
        final ShitTokDynamicPinchController pinch;
        final FrameLayout mediaLayer;
        final ImageView ambientBackdrop;
        final ShitTokGpuAmbientView liveAmbientBackdrop;
        final PlayerView playerView;
        final ImageView poster;
        final ProgressBar loading;
        final TextView failure;
        final LinearLayout lower;
        final LinearLayout actionRail;
        final FrameLayout fullscreenSurface;
        final FrameLayout fullscreenOverlay;
        final FullscreenVideoGestures fullscreenGestures;
        final ImageView fullscreenPlayPause;
        final TextView fullscreenSpeed;
        final TextView landscapeDescription;
        final ImageView landscapeAvatar;
        final TextView landscapeCreator;
        final TextView landscapeFavorite;
        final LinearLayout landscapeHeader;
        final LinearLayout landscapeActions;
        final View landscapeTopScrim;
        final View landscapeBottomScrim;
        final TextView landscapeTitle;
        final TextView landscapeViews;
        final TextView landscapeLike;
        final TextView landscapeSave;
        final TextView landscapeComments;
        final TextView mute;
        ImageView speedBadge;
        final TextView download;
        final TextView share;
        final TextView fullscreen;
        final FrameLayout creatorAvatarControl;
        final FrameLayout avatarRing;
        final ImageView creatorAvatar;
        final TextView creatorFavoriteBadge;
        final FrameLayout creatorFavoriteTarget;
        final TextView title;
        final TextView meta;
        final TextView like;
        final TextView save;
        final TextView comments;
        final ImageView pausePlayOverlay;
        final ShitTokSeekBar seekBar;
        final LinearLayout progressRow;
        final TextView elapsedTime;
        final TextView remainingTime;
        final ShitTokScrubPreviewView scrubPreviewView;
        ShitTokScrubPreview scrubPreview;
        ShitTokVideoTaps videoTaps;
        ImageView heartOverlay;
        private final Runnable hideHeart = () -> {
            if (heartOverlay != null) heartOverlay.setVisibility(View.GONE);
        };
        private Boolean progressInteractive;
        private Boolean progressPortrait;
        private Boolean progressChromeVisible;
        private long displayedSecond = Long.MIN_VALUE, displayedRemainingSecond = Long.MIN_VALUE;
        private final Runnable progressTick = new Runnable() {
            @Override public void run() {
                if (!active || !hostResumed || boundPosition != selectedPosition
                        || player == null || !player.isPlaying() || scrubbing
                        || clearDisplay || pinch.isActive()
                        || progressRow.getVisibility() != View.VISIBLE
                        || (landscapeFullscreen() && !controlsVisible)) return;
                updateProgress();
                root.postDelayed(this, 250L);
            }
        };
        ExoPlayer player;
        Player.Listener uiPlayerListener;
        final ForegroundVideoViews communityViews = new ForegroundVideoViews(activity);
        int attachedToken = -1;
        NativeContentItem item;
        NativeContentItem creatorIdentity;
        CrazyShitRepository.StreamInfo stream;
        CrazyShitRepository.StreamInfo lastAttemptedStream;
        PlaybackException lastPlaybackError;
        String lastFailureStage = "";
        int boundPosition = -1;
        float swipeAlpha = 1f;
        boolean controlsVisible = true;
        boolean landscapeControlsMounted;
        String landscapeAvatarKey = "";
        boolean userPaused;
        boolean scrubbing;
        ExoPlayer scrubPlayer;
        long scrubStartPosition, pendingScrubPosition;
        boolean scrubWasPlaying;
        float seekDownX, seekDownY, seekLastX;
        double seekFraction;
        boolean everStarted;
        boolean playbackSuspended;
        boolean retryAttempted;
        boolean failurePending;
        boolean maintenanceFailure;
        boolean horizontalVideo;
        String ambientUrl = "";
        boolean aspectSampleRecorded;
        String videoLikeOwner;
        String commentCountOwner;
        boolean videoLiked;
        boolean videoLikePending;
        int videoLikeCount;
        int videoLikeRequestGeneration;
        int commentCount;
        int commentCountRequestGeneration;
        float videoAspectRatio;
        float horizontalDownX, horizontalDownY;
        ShitTokHorizontalSwipe.Zone horizontalZone = ShitTokHorizontalSwipe.Zone.EDGE;
        ShitTokHorizontalSwipe.Intent horizontalIntent = ShitTokHorizontalSwipe.Intent.UNDECIDED;
        final int horizontalSlop = Math.max(dp(14), ViewConfiguration.get(activity).getScaledTouchSlop());
        VelocityTracker categoryVelocity;
        boolean categorySwipeTracking;
        boolean creatorSwipeTracking;
        NativeContentItem swipeCreator, swipeClip;
        TextView galleryPull;
        boolean moveGalleryPull;
        final FrameLayout sourceMark;
        final ImageView sourceMarkIcon;
        final TextView sourceMarkGlyph;
        final TextView sourceMarkName;
        final Runnable hideSourceMarkName;
        final LinearLayout titleRow;
        final LinearLayout metaRow;
        final TextView sourceDot;
        final LinearLayout accessPill;
        final ImageView accessIcon;
        final TextView accessLabel;
        final LinearLayout accessChevrons;
        ValueAnimator accessHintAnimator;

        private final Runnable hideControlsRunnable = this::hideControlsNow;
        private final Runnable skipFailedClipRunnable = () -> {
            if (!failurePending || boundPosition != selectedPosition) return;
            requestAutoAdvance(boundPosition);
        };
        ChaosHolder(ViewGroup parent) {
            super(new ShitTokDynamicPinchController.TouchFrame(parent.getContext()));
            root = (FrameLayout) itemView;
            root.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
            root.setBackgroundColor(Color.BLACK);
            applyViewportInset();

            mediaLayer = new FrameLayout(activity);
            mediaLayer.setBackgroundColor(Color.BLACK);
            root.addView(mediaLayer, new FrameLayout.LayoutParams(-1, -1));

            // A low-cost, blurred still fills the unused space behind FIT-sized
            // horizontal video. This never captures or blurs live video frames.
            ambientBackdrop = new ImageView(activity);
            ambientBackdrop.setTag("shittok_horizontal_ambient");
            ambientBackdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ambientBackdrop.setImageAlpha(135);
            ambientBackdrop.setVisibility(View.GONE);
            ambientBackdrop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                ambientBackdrop.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                        dp(22), dp(22), android.graphics.Shader.TileMode.CLAMP));
            }
            mediaLayer.addView(ambientBackdrop, new FrameLayout.LayoutParams(-1, -1));
            // GPU-mirror of the same texture, no CPU readback or second player.
            // Static thumbnail remains the fallback on unsupported devices.
            liveAmbientBackdrop = new ShitTokGpuAmbientView(activity);
            mediaLayer.addView(liveAmbientBackdrop, new FrameLayout.LayoutParams(-1, -1));

            poster = new ImageView(activity);
            poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            poster.setBackgroundColor(Color.rgb(20, 20, 22));
            poster.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

            playerView = (PlayerView) LayoutInflater.from(activity)
                    .inflate(R.layout.view_video_player_texture, mediaLayer, false);
            playerView.setUseController(false);
            playerView.setControllerAutoShow(false);
            playerView.hideController();
            playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER);
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
            playerView.setBackgroundColor(Color.TRANSPARENT);
            playerView.setShutterBackgroundColor(Color.TRANSPARENT);
            playerView.setContentDescription("Play or pause video");
            mediaLayer.addView(playerView, new FrameLayout.LayoutParams(-1, -1));
            // The player's opaque background and shutter must stay behind the poster.
            mediaLayer.addView(poster, new FrameLayout.LayoutParams(-1, -1));

            loading = new ZeroChillProgressBar(activity);
            loading.setContentDescription("Loading video");
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(44), dp(44));
            lp.gravity = Gravity.CENTER;
            mediaLayer.addView(loading, lp);

            failure = new TextView(activity);
            failure.setTextColor(Color.WHITE);
            failure.setTextSize(14);
            AppearanceFont.body(failure);
            failure.setGravity(Gravity.CENTER);
            failure.setText("Couldn't play this one\nSwipe up for the next video");
            failure.setPadding(dp(28), dp(28), dp(28), dp(28));
            failure.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            failure.setVisibility(View.GONE);
            mediaLayer.addView(failure, new FrameLayout.LayoutParams(-1, -1));

            lower = new LinearLayout(activity);
            lower.setOrientation(LinearLayout.HORIZONTAL);
            lower.setGravity(Gravity.BOTTOM);
            lower.setPadding(dp(16), dp(18), dp(10), dp(30));
            lower.setBackgroundColor(Color.TRANSPARENT);
            lower.setClickable(false);
            lower.setLongClickable(false);
            lower.setFocusable(false);
            FrameLayout.LayoutParams lowerParams = new FrameLayout.LayoutParams(-1, -2);
            lowerParams.gravity = Gravity.BOTTOM;
            root.addView(lower, lowerParams);

            LinearLayout copy = new LinearLayout(activity);
            copy.setOrientation(LinearLayout.VERTICAL);
            copy.setGravity(Gravity.BOTTOM);
            copy.setBackgroundColor(Color.TRANSPARENT);
            lower.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));

            LinearLayout titleRow = new LinearLayout(activity);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);
            this.titleRow = titleRow;

            accessPill = new LinearLayout(activity);
            accessPill.setTag("shittok_access_pill");
            accessPill.setOrientation(LinearLayout.HORIZONTAL);
            accessPill.setGravity(Gravity.CENTER_VERTICAL);
            accessPill.setMinimumHeight(dp(32));
            accessPill.setPadding(dp(10), dp(4), dp(8), dp(4));
            accessPill.setClickable(true);
            accessPill.setFocusable(true);
            accessPill.setVisibility(View.GONE);
            GradientDrawable accessGlass = new GradientDrawable();
            accessGlass.setColor(0xB3101216);
            accessGlass.setCornerRadius(dp(18));
            accessGlass.setStroke(Math.max(1, dp(1)), 0x38FFFFFF);
            accessPill.setBackground(accessGlass);
            accessIcon = new ImageView(activity);
            accessIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            accessIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            accessPill.addView(accessIcon, new LinearLayout.LayoutParams(dp(14), dp(14)));
            accessLabel = new TextView(activity);
            accessLabel.setTextColor(Color.WHITE);
            accessLabel.setTextSize(12.5f);
            AppearanceFont.body(accessLabel);
            accessLabel.setSingleLine(true);
            accessLabel.setEllipsize(TextUtils.TruncateAt.END);
            accessLabel.setIncludeFontPadding(false);
            accessLabel.setMaxWidth(dp(180));
            accessLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams accessLabelParams = new LinearLayout.LayoutParams(-2, -2);
            accessLabelParams.leftMargin = dp(6);
            accessLabelParams.rightMargin = dp(2);
            accessPill.addView(accessLabel, accessLabelParams);
            accessChevrons = new LinearLayout(activity);
            accessChevrons.setOrientation(LinearLayout.HORIZONTAL);
            accessChevrons.setGravity(Gravity.CENTER_VERTICAL);
            accessChevrons.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            accessPill.addView(accessChevrons, new LinearLayout.LayoutParams(-2, -2));
            for (int chevron = 0; chevron < 1; chevron++) {
                ImageView mark = new ImageView(activity);
                mark.setImageResource(R.drawable.ic_more_chevron);
                mark.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(dp(12), dp(12));
                if (chevron == 1) chevronParams.leftMargin = -dp(6);
                accessChevrons.addView(mark, chevronParams);
            }
            LinearLayout.LayoutParams pillParams = new LinearLayout.LayoutParams(-2, -2);
            pillParams.bottomMargin = dp(8);
            copy.addView(accessPill, pillParams);

            title = new ShitTokOverlayTextView(activity);
            title.setTextColor(Color.WHITE);
            title.setTextSize(18);
            title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            AppearanceFont.heading(title);
            title.setLetterSpacing(-.015f);
            title.setIncludeFontPadding(false);
            title.setMaxLines(3);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setLineSpacing(dp(2), 1f);
            titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
            copy.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));
            ZeroChillMotion.installPressFeedback(accessPill);
            accessPill.setOnClickListener(v -> {
                if (!title.isClickable()) return;
                title.performClick();
            });

            metaRow = new LinearLayout(activity);
            metaRow.setOrientation(LinearLayout.HORIZONTAL);
            metaRow.setGravity(Gravity.CENTER_VERTICAL);
            metaRow.setPadding(0, dp(5), 0, 0);
            meta = new ShitTokOverlayTextView(activity);
            meta.setTextSize(13);
            meta.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
            AppearanceFont.body(meta);
            meta.setSingleLine(true);
            meta.setEllipsize(TextUtils.TruncateAt.END);
            meta.setMaxWidth(dp(220));
            metaRow.addView(meta, new LinearLayout.LayoutParams(-2, -2));
            sourceDot = new TextView(activity);
            sourceDot.setText("·");
            sourceDot.setTextColor(0x99FFFFFF);
            sourceDot.setTextSize(13);
            sourceDot.setGravity(Gravity.CENTER);
            sourceDot.setIncludeFontPadding(false);
            sourceDot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            sourceDot.setVisibility(View.GONE);
            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(-2, -2);
            dotParams.leftMargin = dp(5);
            dotParams.rightMargin = dp(1);
            metaRow.addView(sourceDot, dotParams);

            sourceMark = new FrameLayout(activity);
            sourceMark.setTag("shittok_source_mark");
            sourceMark.setClickable(true);
            sourceMark.setFocusable(true);
            sourceMark.setVisibility(View.GONE);
            GradientDrawable sourcePlate = new GradientDrawable();
            sourcePlate.setColor(0xD9141418);
            sourcePlate.setCornerRadius(dp(5));
            sourcePlate.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
            sourceMark.setBackground(sourcePlate);
            sourceMark.setPadding(dp(2), dp(2), dp(2), dp(2));
            sourceMarkIcon = new ImageView(activity);
            sourceMarkIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            sourceMarkIcon.setAdjustViewBounds(true);
            sourceMarkIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            sourceMark.addView(sourceMarkIcon, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
            sourceMarkGlyph = new TextView(activity);
            sourceMarkGlyph.setTextColor(Color.WHITE);
            sourceMarkGlyph.setTypeface(null, android.graphics.Typeface.BOLD);
            sourceMarkGlyph.setGravity(Gravity.CENTER);
            sourceMarkGlyph.setIncludeFontPadding(false);
            sourceMarkGlyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            sourceMark.addView(sourceMarkGlyph, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
            LinearLayout.LayoutParams markParams = sourceBadgeParams();
            metaRow.addView(sourceMark, markParams);
            sourceMarkName = new ShitTokOverlayTextView(activity);
            sourceMarkName.setTextSize(12);
            sourceMarkName.setTypeface(null, android.graphics.Typeface.BOLD);
            AppearanceFont.body(sourceMarkName);
            sourceMarkName.setSingleLine(true);
            sourceMarkName.setEllipsize(TextUtils.TruncateAt.END);
            sourceMarkName.setMaxWidth(dp(132));
            sourceMarkName.setVisibility(View.GONE);
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
            nameParams.leftMargin = dp(4);
            nameParams.gravity = Gravity.CENTER_VERTICAL;
            metaRow.addView(sourceMarkName, nameParams);
            hideSourceMarkName = () -> sourceMarkName.setVisibility(View.GONE);
            sourceMark.setOnClickListener(v -> {
                haptic(v);
                sourceMarkName.removeCallbacks(hideSourceMarkName);
                if (sourceMarkName.getVisibility() == View.VISIBLE) {
                    sourceMarkName.setVisibility(View.GONE);
                    return;
                }
                sourceMarkName.setVisibility(View.VISIBLE);
                sourceMarkName.announceForAccessibility(sourceMarkName.getText());
                sourceMarkName.postDelayed(hideSourceMarkName, 1600L);
            });
            titleRow.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                if (sourceMark.getParent() != titleRow || sourceMark.getVisibility() != View.VISIBLE) return;
                int trailing = sourceMark.getWidth() + dp(6);
                if (sourceMarkName.getParent() == titleRow && sourceMarkName.getVisibility() == View.VISIBLE) {
                    trailing += sourceMarkName.getWidth() + dp(4);
                }
                int available = Math.max(dp(48), titleRow.getWidth() - trailing);
                if (title.getMaxWidth() != available) title.setMaxWidth(available);
            });
            copy.addView(metaRow, new LinearLayout.LayoutParams(-1, -2));
            metaRow.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                int trailing = dp(6);
                if (sourceDot.getVisibility() == View.VISIBLE) trailing += sourceDot.getWidth();
                if (sourceMark.getParent() == metaRow && sourceMark.getVisibility() == View.VISIBLE) {
                    trailing += sourceMark.getWidth();
                }
                if (sourceMarkName.getParent() == metaRow && sourceMarkName.getVisibility() == View.VISIBLE) {
                    trailing += sourceMarkName.getWidth();
                }
                int available = Math.max(dp(72), metaRow.getWidth() - trailing - dp(8));
                if (meta.getMaxWidth() != available) meta.setMaxWidth(available);
            });

            actionRail = new LinearLayout(activity);
            actionRail.setOrientation(LinearLayout.VERTICAL);
            actionRail.setGravity(Gravity.CENTER);
            actionRail.setTag("shittok_action_rail");
            lower.addView(actionRail, new LinearLayout.LayoutParams(dp(52), -2));

            creatorAvatarControl = new FrameLayout(activity);
            creatorAvatarControl.setTag("shittok_creator_avatar");
            creatorAvatarControl.setVisibility(View.GONE);
            creatorAvatarControl.setClickable(true);
            creatorAvatarControl.setFocusable(true);

            avatarRing = new FrameLayout(activity);
            avatarRing.setBackground(circleDrawable(Color.BLACK, AppearanceTheme.accent(activity), 2));
            avatarRing.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams ringParams =
                    new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            ringParams.topMargin = dp(2);
            creatorAvatarControl.addView(avatarRing, ringParams);

            creatorAvatar = new ImageView(activity);
            creatorAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            creatorAvatar.setImageResource(R.drawable.ic_more_account);
            creatorAvatar.setBackground(circleDrawable(Color.rgb(18, 20, 24), Color.TRANSPARENT, 0));
            creatorAvatar.setClipToOutline(true);
            creatorAvatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams avatarParams =
                    new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER);
            avatarRing.addView(creatorAvatar, avatarParams);

            creatorFavoriteBadge = new TextView(activity);
            creatorFavoriteBadge.setText("+");
            creatorFavoriteBadge.setTextColor(AppearanceTheme.onAccent(activity));
            creatorFavoriteBadge.setTextSize(16);
            creatorFavoriteBadge.setTypeface(null, android.graphics.Typeface.BOLD);
            creatorFavoriteBadge.setGravity(Gravity.CENTER);
            creatorFavoriteBadge.setBackground(circleDrawable(AppearanceTheme.accent(activity), Color.BLACK, 2));
            creatorFavoriteBadge.setTag("shittok_creator_favorite");
            creatorFavoriteBadge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            creatorFavoriteTarget = new FrameLayout(activity);
            creatorFavoriteTarget.setTag("shittok_creator_favorite_target");
            creatorFavoriteTarget.setClickable(true);
            creatorFavoriteTarget.setFocusable(true);
            ZeroChillMotion.installPressFeedback(creatorFavoriteTarget);
            FrameLayout.LayoutParams targetParams =
                    new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            creatorAvatarControl.addView(creatorFavoriteTarget, targetParams);
            FrameLayout.LayoutParams badgeParams =
                    new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER);
            creatorFavoriteTarget.addView(creatorFavoriteBadge, badgeParams);

            FrameLayout.LayoutParams floatingCreatorParams = new FrameLayout.LayoutParams(
                    dp(52), dp(68), Gravity.BOTTOM | Gravity.END);
            floatingCreatorParams.setMargins(0, 0, dp(13), dp(350));
            root.addView(creatorAvatarControl, floatingCreatorParams);

            like = textIconActionButton(
                    R.drawable.ic_shittok_rail_heart,
                    "Like video",
                    "shittok_like"
            );
            prepareCountedAction(like);
            actionRail.addView(like, actionParams());

            save = textIconActionButton(
                    R.drawable.ic_shittok_rail_bookmark,
                    "Save to Watch Later",
                    "shittok_save"
            );
            actionRail.addView(save, actionParams());

            comments = textIconActionButton(
                    R.drawable.ic_shittok_rail_comments,
                    "Open comments",
                    "shittok_comments"
            );
            prepareCountedAction(comments);
            actionRail.addView(comments, actionParams());

            download = textIconActionButton(
                    R.drawable.ic_shittok_rail_download,
                    "Download video",
                    "shittok_download"
            );
            actionRail.addView(download, actionParams());

            mute = muteButton("shittok_mute");
            actionRail.addView(mute, actionParams());

            share = textIconActionButton(
                    R.drawable.ic_shittok_rail_share,
                    "Share video. Long press for more actions",
                    "shittok_share"
            );
            actionRail.addView(share, actionParams());

            // A little local contrast behind each glyph keeps bright footage readable.
            for (int i = 0; i < actionRail.getChildCount(); i++) {
                TextView action = (TextView) actionRail.getChildAt(i);
                GradientDrawable shade = new GradientDrawable();
                shade.setGradientType(GradientDrawable.RADIAL_GRADIENT);
                shade.setGradientRadius(dp(23));
                shade.setGradientCenter(.5f, .37f);
                shade.setColors(new int[]{0x52040810, 0x21040810, 0x00040810});
                action.setBackground(shade);
                action.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
                AppearanceFont.body(action);
                action.setMaxLines(1);
                action.setFocusable(true);
            }

            fullscreen = textIconActionButton(
                    R.drawable.ic_action_fullscreen,
                    "Watch horizontal video fullscreen",
                    "shittok_fullscreen"
            );
            fullscreen.setText("Full screen");
            fullscreen.setTextColor(Color.WHITE);
            fullscreen.setTextSize(12);
            AppearanceFont.body(fullscreen);
            fullscreen.setCompoundDrawablesWithIntrinsicBounds(
                    R.drawable.ic_action_fullscreen, 0, 0, 0);
            fullscreen.setCompoundDrawablePadding(dp(5));
            refreshFullscreenAccent(AppearanceTheme.accent(activity));
            fullscreen.setPadding(dp(12), 0, dp(12), 0);
            fullscreen.setVisibility(View.GONE);
            FrameLayout.LayoutParams fullscreenParams =
                    new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36),
                            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            fullscreenParams.bottomMargin = dp(142);
            root.addView(fullscreen, fullscreenParams);
            root.addOnLayoutChangeListener((view, left, top, right, bottom,
                                            oldLeft, oldTop, oldRight, oldBottom) -> {
                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                    updateFullscreenPromptPosition();
                }
            });
            ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
                layoutPlaybackControls(landscapeFullscreen());
                return insets;
            });

            fullscreenSurface = new FrameLayout(activity);
            fullscreenSurface.setTag("shittok_fullscreen_surface");
            fullscreenSurface.setContentDescription("Fullscreen video");
            fullscreenSurface.setClickable(true);
            fullscreenSurface.setVisibility(View.GONE);
            root.addView(fullscreenSurface, new FrameLayout.LayoutParams(-1, -1));
            fullscreenOverlay = new FrameLayout(activity);
            fullscreenOverlay.setTag("shittok_fullscreen_controls");
            fullscreenOverlay.setVisibility(View.GONE);
            root.addView(fullscreenOverlay, new FrameLayout.LayoutParams(-1, -1));

            landscapeTopScrim = new View(activity);
            landscapeTopScrim.setTag("shittok_landscape_top_scrim");
            landscapeTopScrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            GradientDrawable topScrimBackground = FullscreenPlayerStyle.topScrim();
            landscapeTopScrim.setBackground(topScrimBackground);
            FrameLayout.LayoutParams topScrimParams =
                    new FrameLayout.LayoutParams(-1, dp(FullscreenPlayerStyle.TOP_SCRIM_DP), Gravity.TOP);
            fullscreenOverlay.addView(landscapeTopScrim, topScrimParams);

            landscapeBottomScrim = new View(activity);
            landscapeBottomScrim.setTag("shittok_landscape_bottom_scrim");
            landscapeBottomScrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            GradientDrawable bottomScrimBackground = FullscreenPlayerStyle.bottomScrim();
            landscapeBottomScrim.setBackground(bottomScrimBackground);
            FrameLayout.LayoutParams bottomScrimParams =
                    new FrameLayout.LayoutParams(-1, dp(FullscreenPlayerStyle.BOTTOM_SCRIM_DP), Gravity.BOTTOM);
            fullscreenOverlay.addView(landscapeBottomScrim, bottomScrimParams);
            landscapeTopScrim.setVisibility(View.GONE);
            landscapeBottomScrim.setVisibility(View.GONE);

            landscapeHeader = new LinearLayout(activity);
            landscapeHeader.setGravity(Gravity.TOP);
            landscapeHeader.setTag("shittok_landscape_header");
            TextView back = textIconActionButton(
                    R.drawable.ic_player_back, "Exit fullscreen", "shittok_landscape_back");
            landscapeHeader.addView(back, new LinearLayout.LayoutParams(dp(46), dp(46)));

            LinearLayout heading = new LinearLayout(activity);
            heading.setOrientation(LinearLayout.VERTICAL);
            heading.setPadding(dp(4), dp(3), dp(4), 0);
            landscapeHeader.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));

            landscapeTitle = new TextView(activity);
            landscapeTitle.setTextColor(Color.WHITE);
            landscapeTitle.setTextSize(16);
            landscapeTitle.setTypeface(null, android.graphics.Typeface.BOLD);
            AppearanceFont.heading(landscapeTitle);
            landscapeTitle.setMaxLines(1);
            landscapeTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            heading.addView(landscapeTitle, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout creatorRow = new LinearLayout(activity);
            creatorRow.setGravity(Gravity.CENTER_VERTICAL);
            creatorRow.setMinimumHeight(dp(40));
            landscapeAvatar = new ImageView(activity);
            landscapeAvatar.setImageResource(R.drawable.ic_more_account);
            landscapeAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            landscapeAvatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            creatorRow.addView(landscapeAvatar, new LinearLayout.LayoutParams(dp(26), dp(26)));
            landscapeCreator = new TextView(activity);
            landscapeCreator.setTextColor(Color.WHITE);
            landscapeCreator.setTextSize(13);
            AppearanceFont.body(landscapeCreator);
            landscapeCreator.setMaxLines(1);
            landscapeCreator.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams creatorName = new LinearLayout.LayoutParams(-2, -2);
            creatorName.setMarginStart(dp(8));
            creatorName.weight = 1f;
            creatorRow.addView(landscapeCreator, creatorName);
            landscapeFavorite = new TextView(activity);
            landscapeFavorite.setTag("shittok_landscape_favorite_creator");
            landscapeFavorite.setGravity(Gravity.CENTER);
            landscapeFavorite.setTextColor(Color.WHITE);
            landscapeFavorite.setTextSize(19);
            landscapeFavorite.setFocusable(true);
            creatorRow.addView(landscapeFavorite, new LinearLayout.LayoutParams(dp(44), dp(44)));
            heading.addView(creatorRow, new LinearLayout.LayoutParams(-1, -2));

            landscapeDescription = new TextView(activity);
            landscapeDescription.setTag("shittok_landscape_description");
            landscapeDescription.setTextColor(Color.WHITE);
            landscapeDescription.setTextSize(12);
            AppearanceFont.body(landscapeDescription);
            landscapeDescription.setMaxLines(1);
            landscapeDescription.setEllipsize(android.text.TextUtils.TruncateAt.END);
            landscapeDescription.setOnClickListener(v -> {
                if (!interactionOverlayOpen()) {
                    showFullscreenDialog(new ZeroChillDialog.Builder(activity)
                            .setTitle(landscapeTitle.getText())
                            .setMessage(landscapeDescription.getText())
                            .setPositiveButton("Done", null).create());
                }
            });
            heading.addView(landscapeDescription, new LinearLayout.LayoutParams(-1, -2));

            landscapeViews = new TextView(activity);
            landscapeViews.setTextColor(Color.WHITE);
            landscapeViews.setTextSize(12);
            AppearanceFont.body(landscapeViews);
            landscapeViews.setVisibility(View.GONE);
            heading.addView(landscapeViews, new LinearLayout.LayoutParams(-1, -2));

            TextView landscapeShare = textIconActionButton(
                    R.drawable.ic_player_more, "More video actions", "shittok_landscape_share");
            landscapeHeader.addView(landscapeShare, new LinearLayout.LayoutParams(dp(46), dp(46)));
            fullscreenOverlay.addView(landscapeHeader, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

            fullscreenPlayPause = new ImageView(activity);
            fullscreenPlayPause.setTag("shittok_fullscreen_play_pause");
            fullscreenPlayPause.setImageResource(R.drawable.ic_player_play);
            fullscreenPlayPause.setImageTintList(ColorStateList.valueOf(Color.WHITE));
            fullscreenPlayPause.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            fullscreenPlayPause.setPadding(dp(17), dp(17), dp(17), dp(17));
            fullscreenPlayPause.setBackground(circleDrawable(0x66000000, AppearanceTheme.accent(activity), 1));
            fullscreenPlayPause.setFocusable(true);
            fullscreenPlayPause.setOnClickListener(v -> {
                haptic(v);
                toggleFocusPlayback();
                showFullscreenControls(true);
            });
            ZeroChillMotion.installPressFeedback(fullscreenPlayPause);
            fullscreenOverlay.addView(fullscreenPlayPause,
                    new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER));

            landscapeActions = new LinearLayout(activity);
            landscapeActions.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            landscapeActions.setPadding(dp(12), 0, dp(12), 0);
            landscapeActions.setTag("shittok_landscape_actions");
            landscapeLike = textIconActionButton(R.drawable.ic_shittok_rail_heart,
                    "Like video", "shittok_landscape_like");
            landscapeComments = textIconActionButton(R.drawable.ic_shittok_rail_comments,
                    "Open comments", "shittok_landscape_comments");
            landscapeSave = textIconActionButton(R.drawable.ic_shittok_rail_bookmark,
                    "Save to Watch Later", "shittok_landscape_save");
            for (TextView action : new TextView[] {landscapeLike, landscapeComments, landscapeSave}) {
                landscapeActions.addView(action,
                        new LinearLayout.LayoutParams(dp(48), dp(48)));
            }
            fullscreenSpeed = new TextView(activity);
            fullscreenSpeed.setTag("shittok_fullscreen_speed");
            fullscreenSpeed.setText("1×");
            fullscreenSpeed.setTextColor(Color.WHITE);
            fullscreenSpeed.setTextSize(14);
            AppearanceFont.body(fullscreenSpeed);
            fullscreenSpeed.setGravity(Gravity.CENTER);
            fullscreenSpeed.setOnClickListener(v -> { haptic(v); showFullscreenSpeedMenu(); });
            fullscreenSpeed.setFocusable(true);
            landscapeActions.addView(fullscreenSpeed, new LinearLayout.LayoutParams(dp(56), dp(48)));
            fullscreenOverlay.addView(landscapeActions,
                    new FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM));
            back.setOnClickListener(v -> {
                haptic(v);
                exitFullscreenPlayer();
                if (activity instanceof NativeMainActivity) {
                    ((NativeMainActivity) activity).onShitTokLandscapePlayerExited();
                }
            });
            landscapeShare.setOnClickListener(v -> { haptic(v); showMoreMenu(v); });
            landscapeFavorite.setOnClickListener(this::favoriteCreator);

            landscapeLike.setOnClickListener(v -> { haptic(v); toggleVideoLike(); showControlsTemporarily(); });
            landscapeSave.setOnClickListener(v -> { haptic(v); showSaveOptions(item); showControlsTemporarily(); });
            landscapeComments.setOnClickListener(v -> { haptic(v); if (item != null) openInlineComments(item); });

            fullscreenGestures = new FullscreenVideoGestures(fullscreenSurface, () -> player,
                    () -> {
                        if (controlsVisible) hideFullscreenControls();
                        else showFullscreenControls(true);
                    }, () -> landscapeFullscreen() && ownsPlayback() && !scrubbing, false,
                    () -> { updateProgress(); armFullscreenAutoHide(); });
            fullscreenSurface.setOnTouchListener(fullscreenGestures);
            fullscreenSurface.setOnClickListener(v -> {
                if (controlsVisible) hideFullscreenControls();
                else showFullscreenControls(true);
            });

            pausePlayOverlay = new ImageView(activity);
            pausePlayOverlay.setImageResource(R.drawable.ic_shittok_play_overlay);
            pausePlayOverlay.setBackground(circleDrawable(0x7405070D, 0x52FFFFFF, 1));
            pausePlayOverlay.setAlpha(.94f);
            pausePlayOverlay.setClickable(false);
            pausePlayOverlay.setFocusable(false);
            pausePlayOverlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            pausePlayOverlay.setVisibility(View.GONE);
            FrameLayout.LayoutParams pausePlayParams =
                    new FrameLayout.LayoutParams(dp(62), dp(62), Gravity.CENTER);
            mediaLayer.addView(pausePlayOverlay, pausePlayParams);

            seekBar = new ShitTokSeekBar(activity);
            seekBar.setMax(1000);
            seekBar.setProgress(0);
            seekBar.setPadding(0, dp(40), 0, 0);
            seekBar.setContentDescription("Video progress");
            seekBar.setProgressTintList(ColorStateList.valueOf(AppearanceTheme.accent(activity)));
            seekBar.setProgressBackgroundTintList(ColorStateList.valueOf(Color.argb(150, 210, 210, 215)));
            seekBar.setThumbTintList(ColorStateList.valueOf(AppearanceTheme.accent(activity)));
            progressRow = new LinearLayout(activity);
            progressRow.setGravity(Gravity.CENTER_VERTICAL);
            progressRow.setTag("shittok_progress_row");
            elapsedTime = progressTimeLabel("shittok_elapsed", "0:00");
            remainingTime = progressTimeLabel("shittok_duration", "–:––");
            progressRow.addView(elapsedTime, new LinearLayout.LayoutParams(-2, -1));
            progressRow.addView(seekBar, new LinearLayout.LayoutParams(0, -1, 1f));
            progressRow.addView(remainingTime, new LinearLayout.LayoutParams(-2, -1));
            FrameLayout.LayoutParams seekParams = new FrameLayout.LayoutParams(-1, dp(56), Gravity.BOTTOM);
            seekParams.setMargins(dp(8), 0, dp(8), dp(1));
            progressRow.setVisibility(View.INVISIBLE);
            // Explicit controls keep touch priority where their bounds meet the hit row.
            root.addView(progressRow, root.indexOfChild(lower), seekParams);
            scrubPreviewView = new ShitTokScrubPreviewView(activity);
            root.addView(scrubPreviewView,
                    new FrameLayout.LayoutParams(dp(152), -2, Gravity.TOP | Gravity.LEFT));
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {}
                @Override public void onViewDetachedFromWindow(View v) { cancelInteractionUi(); }
            });
            root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l != or - ol || b - t != ob - ot) cancelInteractionUi();
            });

            // Media3's fitted content frame contains the existing TextureView. Leave
            // PlayerView, touch coordinates, buffering UI and app controls unscaled.
            pinch = new ShitTokDynamicPinchController(
                    (ShitTokDynamicPinchController.TouchFrame) root,
                    playerView.findViewById(androidx.media3.ui.R.id.exo_content_frame),
                    () -> !fullscreenInputLocked() && active && hostResumed && !closed && !isPaging() && !scrubbing
                            && !clearDisplay && (commentsDialog == null || !commentsDialog.isShowing())
                            && player != null && player.isPlaying() && ownsPlayback()
                            && playbackOwner.isAttached(item.url, playerView),
                    pinching -> {
                        if (pinching) {
                            cancelInteractionUi();
                            resetHorizontalTouch();
                            if (categoryDragTarget != null) clearCategoryDrag();
                            pinchingHolder = this;
                            root.removeCallbacks(hideControlsRunnable);
                            root.removeCallbacks(progressTick);
                            setFeedPagingEnabled(false);
                        } else {
                            if (pinchingHolder == this) pinchingHolder = null;
                            setFeedPagingEnabled(true);
                            showControlsTemporarily();
                            // Resume a completion-driven advance only after fingers let go.
                            pager.post(ChaosFeedView.this::tryPendingAutoAdvance);
                        }
                        updateSourceControlVisibility();
                        host.onTemporaryPinchChanged(pinching);
                    },
                    lower, creatorAvatarControl, fullscreen, landscapeTopScrim,
                    landscapeBottomScrim, landscapeHeader, landscapeActions, progressRow,
                    pausePlayOverlay, poster, loading, failure,
                    playerView.findViewById(androidx.media3.ui.R.id.exo_subtitles),
                    playerView.findViewById(androidx.media3.ui.R.id.exo_artwork),
                    playerView.findViewById(androidx.media3.ui.R.id.exo_buffering),
                    playerView.findViewById(androidx.media3.ui.R.id.exo_error_message));

            pinch.setPlaybackToggle(this::toggleFocusPlayback);

            playerView.setOnClickListener(v -> {
                haptic(v);
                if (fullscreenInputLocked()) return;
                if (clearDisplay) {
                    setClearDisplay(false);
                    return;
                }
                if (!controlsVisible) {
                    showControlsTemporarily();
                    return;
                }
                if (player == null) {
                    showControlsTemporarily();
                    return;
                }
                if (player.isPlaying()) {
                    userPaused = true;
                    playbackOwner.setUserPaused(item.url, true);
                    cancelPendingAutoAdvance();
                    player.pause();
                    updateProgress();
                    showControlsPersistent();
                    syncPausedChrome();
                } else {
                    userPaused = false;
                    playbackOwner.setUserPaused(item.url, false);
                    hidePausedChrome();
                    everStarted = true;
                    if (player.getPlaybackState() == Player.STATE_ENDED) {
                        handleCompletion(player);
                    } else {
                        playOwnedPlayer();
                    }
                    showControlsTemporarily();
                }
            });

            playerView.setLongClickable(false);
            videoTaps = new ShitTokVideoTaps(activity, () -> item,
                    () -> !fullscreenInputLocked() && ownsPlayback() && !scrubbing && !pinch.ownsTouchSequence()
                            && !creatorSwipeTracking && !categorySwipeTracking,
                    () -> playerView.performClick(), this::favoriteFromDoubleTap,
                    this::beginSpeedBoost, () -> {
                        if (player != null) playbackOwner.endSpeedBoost(player);
                    });
            playerView.setOnTouchListener((v, event) -> {
                if (fullscreenInputLocked()) return true;
                // Let View clear its pressed/click state on the synthetic child cancel.
                if (pinch.ownsTouchSequence()) {
                    videoTaps.cancel();
                    return event.getActionMasked() != MotionEvent.ACTION_CANCEL;
                }
                if (handleVideoHorizontalTouch(event)) return true;
                videoTaps.touch(event, item);
                // GestureDetector confirms a single tap only after ruling out a double tap.
                // Parent interception remains available for ordinary vertical paging.
                return true;
            });

            View.OnLongClickListener menuLongPress = v -> {
                haptic(v);
                showMoreMenu(v);
                return true;
            };
            title.setOnLongClickListener(menuLongPress);
            meta.setOnLongClickListener(menuLongPress);
            title.setOnClickListener(v -> {
                String album = ShitTokEromeGallery.albumUrl(item);
                if (!album.isEmpty()) {
                    haptic(v);
                    openEromeGallery(item, album, false, "");
                    return;
                }
                if (creatorIdentity == null) return;
                haptic(v);
                openCreatorGallery(false, "");
            });
            creatorAvatarControl.setOnClickListener(v -> {
                if (creatorIdentity == null) return;
                haptic(v);
                openCreatorGallery(false, "");
            });
            creatorFavoriteTarget.setOnClickListener(this::favoriteCreator);

            fullscreen.setOnClickListener(v -> {
                if (!horizontalVideo) return;
                haptic(v);
                if (manualFullscreen) exitManualFullscreen();
                else enterManualFullscreen(this);
                showControlsTemporarily();
            });
            like.setOnClickListener(v -> {
                haptic(v);
                pulse(like, 1.12f);
                toggleVideoLike();
                showControlsTemporarily();
            });
            save.setOnClickListener(v -> {
                haptic(v);
                showSaveOptions(item);
                showControlsTemporarily();
            });
            comments.setOnClickListener(v -> {
                haptic(v);
                if (item != null) openInlineComments(item);
            });
            download.setOnClickListener(v -> { haptic(v); downloadCurrentVideo(); });
            share.setOnClickListener(v -> { haptic(v); share(item); });
            share.setOnLongClickListener(v -> { haptic(v); showMoreMenu(v); return true; });
            ViewCompat.addAccessibilityAction(share, "More video actions", (view, args) -> {
                showMoreMenu(view);
                return true;
            });

            SeekBar.OnSeekBarChangeListener seekListener = new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                    if (!fromUser || player == null || !ownsPlayback()) return;
                    long duration = player.getDuration();
                    if (duration <= 0L || (landscapeFullscreen() && !canSeekFullscreen())) return;
                    long target = ShitTokInteractionPolicy.targetTime(duration, progress, bar.getMax());
                    updateTimeLabels(target, duration);
                    if (scrubbing) {
                        pendingScrubPosition = target;
                        if (!landscapeFullscreen()) showScrubPreview(target, duration);
                    } else player.seekTo(target); // Keyboard/accessibility adjustments commit directly.
                }

                @Override
                public void onStartTrackingTouch(SeekBar bar) {
                    if (videoTaps != null) videoTaps.cancel();
                    if (scrubbing || !ownsPlayback() || player == null || player.getDuration() <= 0L
                            || (landscapeFullscreen() && !canSeekFullscreen())) return;
                    fullscreenGestures.cancel();
                    scrubPlayer = player;
                    scrubStartPosition = Math.max(0L, player.getCurrentPosition());
                    pendingScrubPosition = scrubStartPosition;
                    boolean fullscreen = landscapeFullscreen();
                    scrubWasPlaying = !fullscreen && player.getPlayWhenReady();
                    scrubbing = true;
                    communityViews.seek();
                    if (!fullscreen) player.pause();
                    setFeedPagingEnabled(false);
                    ViewParentCompat.disallow(bar, true);
                    showControlsPersistent();
                    if (!fullscreen) beginScrubPreview();
                }

                @Override
                public void onStopTrackingTouch(SeekBar bar) {
                    endScrubPreview(true, true);
                    updateProgress();
                    if (landscapeFullscreen()) armFullscreenAutoHide();
                    else if (player != null && player.isPlaying()) showControlsTemporarily();
                    else showControlsPersistent();
                }
            };
            seekBar.setOnSeekBarChangeListener(seekListener);
            seekBar.setOnTouchListener((view, event) -> {
                int action = event.getActionMasked();
                // Android also calls onStopTrackingTouch after CANCEL. Clear pending seeks first.
                if (action == MotionEvent.ACTION_CANCEL || (!landscapeFullscreen() && event.getPointerCount() > 1)) {
                    resetSeekTouch();
                    endScrubPreview(false, true);
                    updateProgress();
                    return !landscapeFullscreen();
                }
                if (landscapeFullscreen()) return false;
                if (action == MotionEvent.ACTION_DOWN) {
                    if (!ownsPlayback() || clearDisplay || interactionOverlayOpen()
                            || player == null || player.getDuration() <= 0) return true;
                    seekTouchHolder = this;
                    seekDownX = seekLastX = event.getRawX();
                    seekDownY = event.getRawY();
                    return true;
                }
                if (seekTouchHolder != this) return true;
                if (!ownsPlayback() || player == null || player.getDuration() <= 0) {
                    resetSeekTouch();
                    endScrubPreview(false, false);
                    return true;
                }
                if (!scrubbing) {
                    ShitTokHorizontalSwipe.Intent intent = seekIntent(event);
                    if (intent == ShitTokHorizontalSwipe.Intent.VERTICAL) {
                        resetSeekTouch(); // Leave vertical interception to the feed.
                        return true;
                    }
                    if (intent == ShitTokHorizontalSwipe.Intent.UNDECIDED) {
                        if (action == MotionEvent.ACTION_UP) {
                            resetSeekTouch();
                            // Keep deliberate taps absolute. A drag never jumps to the down coordinate.
                            if (Math.hypot(event.getRawX() - seekDownX, event.getRawY() - seekDownY)
                                    <= horizontalSlop) {
                                double f = ShitTokInteractionPolicy.scrubFraction(0, event.getX() - seekBar.trackInset(),
                                        seekBar.trackWidth(), false);
                                if (view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) f = 1 - f;
                                seekListener.onStartTrackingTouch(seekBar);
                                if (scrubbing) {
                                    setScrubTarget(f);
                                    seekListener.onStopTrackingTouch(seekBar);
                                }
                            }
                        }
                        return true;
                    }
                    seekListener.onStartTrackingTouch(seekBar);
                    if (!scrubbing) { resetSeekTouch(); return true; }
                    seekFraction = (double) scrubStartPosition / player.getDuration();
                }
                // After lock, ignore Y entirely. Raw X remains stable outside the bar.
                seekFraction = ShitTokInteractionPolicy.scrubFraction(seekFraction,
                        event.getRawX() - seekLastX, seekBar.trackWidth(), view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
                seekLastX = event.getRawX();
                setScrubTarget(seekFraction);
                if (action == MotionEvent.ACTION_UP) {
                    resetSeekTouch();
                    seekListener.onStopTrackingTouch(seekBar);
                }
                return true;
            });
        }

        private void setScrubTarget(double fraction) {
            long duration = player.getDuration();
            pendingScrubPosition = Math.round(fraction * duration);
            seekBar.setProgress((int) Math.round(fraction * seekBar.getMax()));
            showScrubPreview(pendingScrubPosition, duration);
        }

        private ShitTokHorizontalSwipe.Intent seekIntent(MotionEvent event) {
            return ShitTokHorizontalSwipe.intent(event.getRawX() - seekDownX,
                    event.getRawY() - seekDownY, horizontalSlop);
        }

        private void resetSeekTouch() {
            if (seekTouchHolder == this) seekTouchHolder = null;
        }

        private void setScrubChrome(boolean hide) {
            for (View v : new View[]{lower, creatorAvatarControl, fullscreen}) {
                v.animate().cancel();
                if (hide && ZeroChillMotion.animationsEnabled(activity)) {
                    v.animate().alpha(0f).setDuration(ZeroChillMotion.QUICK_MS).start();
                } else v.setAlpha(hide ? 0f : 1f);
            }
        }

        private void beginScrubPreview() {
            if (videoTaps != null) videoTaps.cancel();
            if (player == null || player.getDuration() <= 0L) return;
            NativeContentItem capturedItem = item;
            CrazyShitRepository.StreamInfo capturedStream = stream;
            int capturedPosition = boundPosition, capturedGeneration = feedGeneration, token = attachedToken;
            if (capturedItem != null && capturedStream != null && ownsPlayback()) {
                if (scrubPreview == null) scrubPreview = new ShitTokScrubPreview(bitmap -> {
                    scrubPreviewView.frame(bitmap);
                    if (scrubbing) scrubPreviewView.position(root, seekBar);
                });
                scrubPreview.begin(capturedItem.url + "\n" + capturedStream.mediaUrl,
                        () -> ShitTokScrubPreview.media3(activity, capturedItem.url, capturedStream),
                        () -> scrubbing && ownsPlayback() && item == capturedItem && stream == capturedStream
                                && boundPosition == capturedPosition && feedGeneration == capturedGeneration
                                && attachedToken == token);
            }
            showScrubPreview(pendingScrubPosition, player.getDuration());
        }

        private void showScrubPreview(long target, long duration) {
            scrubPreviewView.show(root, seekBar, target, duration);
            if (scrubPreview != null) scrubPreview.request(Math.min(target, Math.max(0L, duration - 1L)));
        }

        private void endScrubPreview(boolean commit, boolean restorePlayback) {
            if (!scrubbing) return;
            ExoPlayer scrubbed = scrubPlayer;
            scrubPlayer = null;
            scrubbing = false;
            resetSeekTouch();
            if (!landscapeFullscreen()) setScrubChrome(false);
            if (scrubPreview != null) scrubPreview.end();
            scrubPreviewView.hide();
            ViewParentCompat.disallow(seekBar, false);
            setFeedPagingEnabled(true);
            boolean current = scrubbed != null && scrubbed == player && ownsPlayback();
            boolean seek = current && commit && (!landscapeFullscreen() || canSeekFullscreen());
            ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SHITTOK, ZeroChillDiagnostics.Event.SCRUB_RELEASE,
                    SmartCacheDiagnostics.Provider.UNKNOWN, seek ? 1 : 0);
            if (seek) cancelPendingAutoAdvance();
            else if (autoAdvancePending) pager.post(ChaosFeedView.this::tryPendingAutoAdvance);
            if (current) {
                if (seek)
                    scrubbed.seekTo(Math.max(0L,
                        Math.min(pendingScrubPosition, Math.max(0L, scrubbed.getDuration()))));
                if (restorePlayback && scrubWasPlaying && !userPaused) scrubbed.play();
                if (restorePlayback && !landscapeFullscreen()) syncPausedChrome();
            }
        }

        private boolean handleVideoHorizontalTouch(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (creatorSwipeTracking) finishCreatorPull(false);
                pinch.videoTouchStarted();
                resetHorizontalTouch();
                horizontalDownX = event.getRawX();
                horizontalDownY = event.getRawY();
                horizontalZone = categoryZone(playerView, event.getX());
                // Reserve only a leftward pull starting on the right of an eligible video.
                // Resolve eligibility once so late creator metadata cannot hijack a tab drag.
                if (horizontalZone == ShitTokHorizontalSwipe.Zone.CATEGORY
                        && ShitTokHorizontalSwipe.creatorStart(event.getX(), playerView.getWidth())
                        && !fullscreenInputLocked() && creatorIdentity != null
                        && ShitTokGalleryAccess.of(item, creatorIdentity).kind == ShitTokGalleryAccess.Kind.CREATOR) {
                    horizontalZone = ShitTokHorizontalSwipe.Zone.GALLERY;
                    swipeCreator = creatorIdentity;
                    swipeClip = item;
                }
                if (horizontalZone != ShitTokHorizontalSwipe.Zone.EDGE) {
                    horizontalTouchHolder = this;
                    categoryVelocity = VelocityTracker.obtain();
                    recordCategoryVelocity(categoryVelocity, event);
                }
                return false;
            }
            if (event.getPointerCount() > 1) {
                if (categorySwipeTracking) clearCategoryDrag();
                if (creatorSwipeTracking) finishCreatorPull(false);
                resetHorizontalTouch();
                videoTaps.cancel();
                ViewParentCompat.disallow(playerView, false);
                return true;
            }

            // The pager or its containing window may be translated by this very gesture.
            float dx = event.getRawX() - horizontalDownX;
            float dy = event.getRawY() - horizontalDownY;
            if (action == MotionEvent.ACTION_MOVE) {
                if (videoTaps.blocksHorizontalDrag(false))
                    horizontalZone = ShitTokHorizontalSwipe.Zone.EDGE;
                if (canDecideHorizontalIntent()) {
                    horizontalIntent = ShitTokHorizontalSwipe.intent(dx, dy, horizontalSlop);
                    if (horizontalIntent == ShitTokHorizontalSwipe.Intent.HORIZONTAL) {
                        if (horizontalZone == ShitTokHorizontalSwipe.Zone.GALLERY && dx < 0) {
                            if (canPullCreator()) beginCreatorPull();
                        } else {
                            categorySwipeTracking = beginCategoryDrag(dx, event.getEventTime());
                        }
                        if (categorySwipeTracking || creatorSwipeTracking) {
                            videoTaps.cancel();
                            ViewParentCompat.disallow(playerView, true);
                            setFeedPagingEnabled(false);
                        }
                    }
                }
                if (categoryVelocity != null && horizontalIntent != ShitTokHorizontalSwipe.Intent.VERTICAL)
                    recordCategoryVelocity(categoryVelocity, event);
                if (creatorSwipeTracking) {
                    float progress = Math.max(0, Math.min(1f, -dx / galleryPullDistance()));
                    galleryPull.setAlpha(.35f + .65f * progress);
                    if (moveGalleryPull) galleryPull.setTranslationX(dp(54) * (1f - progress));
                    galleryPull.setSelected(shouldOpenCreatorGallerySwipe(dx, dy, galleryPullDistance()));
                    return true;
                }
                if (categorySwipeTracking) {
                    if (categoryDragTarget != null) trackCategoryDrag(dx);
                    return true;
                }
            }

            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                boolean released = action == MotionEvent.ACTION_UP;
                if (creatorSwipeTracking) {
                    recordCategoryVelocity(categoryVelocity, event);
                    categoryVelocity.computeCurrentVelocity(1_000);
                    finishCreatorPull(released && categoryVelocity.getXVelocity() < dp(650)
                            && shouldOpenCreatorGallerySwipe(dx, dy, galleryPullDistance()));
                    return true;
                }
                if (categorySwipeTracking) {
                    if (categoryDragTarget != null) {
                        if (released) {
                            recordCategoryVelocity(categoryVelocity, event);
                            releaseCategoryDrag(dx, categoryVelocity);
                        } else settleCategoryDrag(false, 0);
                    }
                    resetHorizontalTouch();
                    ViewParentCompat.disallow(playerView, false);
                    return true;
                }
                resetHorizontalTouch();
            }
            return false;
        }

        private boolean canDecideHorizontalIntent() {
            return horizontalIntent == ShitTokHorizontalSwipe.Intent.UNDECIDED
                    && horizontalZone != ShitTokHorizontalSwipe.Zone.EDGE
                    && !scrubbing && !clearDisplay && ownsPlayback();
        }

        private void protectHorizontalIntent(MotionEvent event) {
            // The nested vertical RecyclerView sees MOVE before PlayerView. Give a
            // clearly horizontal move a chance to reach its original video target.
            if (event.getPointerCount() == 1 && canDecideHorizontalIntent()
                    && !videoTaps.blocksHorizontalDrag(false)
                    && ShitTokHorizontalSwipe.intent(event.getRawX() - horizontalDownX,
                            event.getRawY() - horizontalDownY, horizontalSlop)
                            == ShitTokHorizontalSwipe.Intent.HORIZONTAL) {
                ViewParentCompat.disallow(playerView, true);
            }
        }

        private void resetHorizontalTouch() {
            if (horizontalTouchHolder == this) horizontalTouchHolder = null;
            horizontalZone = ShitTokHorizontalSwipe.Zone.EDGE;
            horizontalIntent = ShitTokHorizontalSwipe.Intent.UNDECIDED;
            swipeCreator = swipeClip = null;
            categorySwipeTracking = false;
            if (categoryVelocity != null) {
                categoryVelocity.recycle();
                categoryVelocity = null;
            }
        }

        private boolean canPullCreator() {
            // Catalog enrichment may replace a fallback object during an otherwise valid pull.
            if (swipeClip != item || swipeCreator == null || creatorIdentity == null) return false;
            if (swipeCreator != creatorIdentity
                    && (!swipeCreator.url.isEmpty() && !swipeCreator.url.equals(creatorIdentity.url)
                        || !CreatorNameMatcher.normalized(swipeCreator.title)
                            .equals(CreatorNameMatcher.normalized(creatorIdentity.title)))) return false;
            return ownsPlayback()
                    && !searchCoverActive && !fullscreenInputLocked() && !interactionOverlayOpen()
                    && !creatorGalleryHandoff && galleryOpeningToken == null && categoryDragTarget == null
                    && !pinch.ownsTouchSequence() && !pinch.suppressesFeedChrome() && !scrubbing;
        }

        private float galleryPullDistance() {
            return Math.max(dp(72), playerView.getWidth() * .18f);
        }

        // Nothing touches the video surface, snapshot store or gallery loader during MOVE.
        private void beginCreatorPull() {
            creatorSwipeTracking = true;
            moveGalleryPull = ZeroChillMotion.animationsEnabled(activity);
            if (galleryPull == null) {
                galleryPull = new TextView(activity);
                galleryPull.setTag("shittok_creator_pull");
                galleryPull.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                galleryPull.setText("Gallery");
                galleryPull.setTextSize(14);
                galleryPull.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                AppearanceFont.body(galleryPull);
                galleryPull.setGravity(Gravity.CENTER);
                galleryPull.setPadding(dp(12), dp(10), dp(16), dp(10));
                galleryPull.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_player_back, 0, 0, 0);
                galleryPull.setCompoundDrawablePadding(dp(6));
                FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-2, -2,
                        Gravity.RIGHT | Gravity.TOP);
                params.rightMargin = dp(12);
                root.addView(galleryPull, params);
            }
            int accent = AppearanceTheme.accent(activity);
            GradientDrawable background = new GradientDrawable();
            background.setColor(new ColorStateList(new int[][]{new int[]{android.R.attr.state_selected}, new int[]{}},
                    new int[]{accent, 0xEC0C0D13}));
            background.setCornerRadius(dp(32));
            background.setStroke(dp(1), accent);
            galleryPull.setBackground(background);
            ColorStateList ink = new ColorStateList(new int[][]{new int[]{android.R.attr.state_selected}, new int[]{}},
                    new int[]{AppearanceTheme.onAccent(activity), Color.WHITE});
            galleryPull.setTextColor(ink);
            galleryPull.setCompoundDrawableTintList(ink);
            int viewport = root.getHeight() - root.getPaddingBottom();
            galleryPull.setTranslationY(Math.max(dp(60), Math.min(viewport * .25f, viewport - dp(490))));
            galleryPull.setTranslationX(0);
            galleryPull.setVisibility(View.VISIBLE);
        }

        private void finishCreatorPull(boolean released) {
            boolean open = released && canPullCreator();
            creatorSwipeTracking = false;
            galleryPull.setVisibility(View.INVISIBLE);
            resetHorizontalTouch();
            ViewParentCompat.disallow(playerView, false);
            setFeedPagingEnabled(active && hostResumed && !closed && !searchCoverActive
                    && !pendingCategoryActivation && !interactionOverlayOpen());
            ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SHITTOK,
                    ZeroChillDiagnostics.Event.CREATOR_SWIPE_RELEASE, SmartCacheDiagnostics.Provider.UNKNOWN,
                    open ? 1 : 0);
            if (open) {
                cancelPendingAutoAdvance();
                haptic(playerView);
                // Use the button's single handoff and Back lifecycle, only after a committed pull.
                openCreatorGallery(false, "");
            } else if (autoAdvancePending) pager.post(ChaosFeedView.this::tryPendingAutoAdvance);
        }

        private void cancelInteractionUi() {
            if (creatorSwipeTracking) finishCreatorPull(false);
            else if (swipeCreator != null && !categorySwipeTracking) resetHorizontalTouch();
            if (player != null) playbackOwner.endSpeedBoost(player);
            if (speedBadge != null) {
                speedBadge.animate().withEndAction(null).cancel();
                speedBadge.setVisibility(View.GONE);
            }
            resetSeekTouch();
            if (scrubbing) endScrubPreview(false, true);
            if (videoTaps != null) videoTaps.cancel();
            if (fullscreenGestures != null) fullscreenGestures.cancel();
            root.removeCallbacks(hideHeart);
            if (heartOverlay != null) {
                heartOverlay.animate().withEndAction(null).cancel();
                heartOverlay.setVisibility(View.GONE);
            }
        }

        private void favoriteFromDoubleTap(float x, float y) {
            if (!ownsPlayback() || scrubbing || pinch.ownsTouchSequence()) return;
            if (!ZeroChillAccountRepository.hasStoredSession(activity)) {
                // Keep playback running. The explicit heart button retains its sign-in route.
                ZeroChillToast.makeText(activity, "Sign in to like videos.", ZeroChillToast.LENGTH_SHORT).show();
                return;
            }
            if (!videoLiked && like.isEnabled()) changeVideoLike(true);
            showHeart(x, y);
        }

        private void showHeart(float x, float y) {
            if (heartOverlay == null) {
                heartOverlay = new ImageView(activity);
                styleHeartOverlay(AppearanceTheme.accent(activity));
                heartOverlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                heartOverlay.setTag("shittok_double_tap_heart");
                root.addView(heartOverlay, new FrameLayout.LayoutParams(dp(88), dp(88)));
            }
            android.graphics.Rect video = new android.graphics.Rect(0, 0, playerView.getWidth(), playerView.getHeight());
            root.offsetDescendantRectToMyCoords(playerView, video);
            heartOverlay.animate().withEndAction(null).cancel();
            root.removeCallbacks(hideHeart);
            heartOverlay.setTranslationX(Math.max(0f, Math.min(root.getWidth() - dp(88), video.left + x - dp(44))));
            heartOverlay.setTranslationY(Math.max(0f, Math.min(root.getHeight() - root.getPaddingBottom() - dp(88),
                    video.top + y - dp(44))));
            heartOverlay.setAlpha(1f);
            heartOverlay.setScaleX(.65f);
            heartOverlay.setScaleY(.65f);
            heartOverlay.setVisibility(View.VISIBLE);
            haptic(playerView);
            if (!ZeroChillMotion.animationsEnabled(activity)) {
                root.postDelayed(hideHeart, 140L);
                return;
            }
            heartOverlay.animate().scaleX(1.12f).scaleY(1.12f).setDuration(110L)
                    .withEndAction(() -> heartOverlay.animate().alpha(0f).scaleX(1f).scaleY(1f)
                            .translationYBy(-dp(20)).setDuration(320L).withEndAction(hideHeart).start()).start();
        }

        private boolean beginSpeedBoost() {
            if (!ownsPlayback() || scrubbing || pinch.ownsTouchSequence() || creatorSwipeTracking
                    || player == null || !playbackOwner.isAttached(item.url, playerView)) return false;
            if (!playbackOwner.beginSpeedBoost(item.url, player, () -> showSpeedBadge(false))) return false;
            showSpeedBadge(true);
            playerView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            return true;
        }

        private void showSpeedBadge(boolean visible) {
            if (visible && speedBadge == null) {
                speedBadge = new ImageView(activity);
                speedBadge.setTag("shittok_speed_badge");
                speedBadge.setImageResource(R.drawable.ic_shittok_fast_forward);
                speedBadge.setImageTintList(ColorStateList.valueOf(Color.WHITE));
                speedBadge.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                speedBadge.setClickable(false);
                speedBadge.setFocusable(false);
                speedBadge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(56), dp(40), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                params.topMargin = Math.max(dp(76), root.getHeight() / 4);
                root.addView(speedBadge, params);
            }
            if (speedBadge == null) return;
            speedBadge.animate().withEndAction(null).cancel();
            if (visible) {
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) speedBadge.getLayoutParams();
                params.topMargin = Math.max(dp(76), root.getHeight() / 4);
                speedBadge.setLayoutParams(params);
                speedBadge.setAlpha(0f);
                speedBadge.setScaleX(.94f); speedBadge.setScaleY(.94f);
                speedBadge.setVisibility(View.VISIBLE);
                speedBadge.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(100).start();
            } else {
                speedBadge.animate().alpha(0f).setDuration(70)
                        .withEndAction(() -> speedBadge.setVisibility(View.GONE)).start();
            }
        }

        private TextView muteButton(String tag) {
            TextView button = textIconActionButton(R.drawable.ic_shittok_rail_volume_on, "Mute video", tag);
            button.setFocusable(true);
            button.setOnClickListener(v -> {
                haptic(v);
                setChaosMuted(!chaosMuted);
                showControlsTemporarily();
            });
            return button;
        }

        private void syncMuteButtons() {
            mute.setCompoundDrawablesWithIntrinsicBounds(0, chaosMuted
                    ? R.drawable.ic_shittok_rail_volume_off : R.drawable.ic_shittok_rail_volume_on, 0, 0);
            mute.setCompoundDrawableTintList(ColorStateList.valueOf(
                    chaosMuted ? AppearanceTheme.accent(activity) : Color.WHITE));
            mute.setContentDescription(chaosMuted ? "Unmute video" : "Mute video");
        }

        private TextView textIconActionButton(int icon, String description, String tag) {
            TextView button = new TextView(activity);
            button.setGravity(Gravity.CENTER);
            button.setContentDescription(description);
            button.setBackgroundColor(Color.TRANSPARENT);
            button.setPadding(dp(10), dp(2), dp(10), dp(2));
            button.setIncludeFontPadding(false);
            button.setTextSize(10);
            button.setCompoundDrawablePadding(dp(1));
            button.setClickable(true);
            button.setFocusable(false);
            button.setTag(tag);
            button.setCompoundDrawablesWithIntrinsicBounds(0, icon, 0, 0);
            button.setCompoundDrawableTintList(ColorStateList.valueOf(Color.WHITE));
            button.setShadowLayer(dp(3), 0f, dp(1), 0xB9000000);
            ZeroChillMotion.installPressFeedback(button);
            return button;
        }

        private void prepareCountedAction(TextView button) {
            if (button == null) return;
            button.setPadding(dp(2), dp(2), dp(2), dp(2));
            button.setCompoundDrawablePadding(dp(1));
            button.setAutoSizeTextTypeUniformWithConfiguration(8, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        }

        private LinearLayout.LayoutParams actionParams() {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(48), dp(48));
            params.setMargins(0, dp(2), 0, dp(2));
            return params;
        }

        private GradientDrawable circleDrawable(int fillColor, int strokeColor, int strokeWidthDp) {
            GradientDrawable drawable = new GradientDrawable();
            drawable.setShape(GradientDrawable.OVAL);
            drawable.setColor(fillColor);
            if (strokeWidthDp > 0 && Color.alpha(strokeColor) > 0) {
                drawable.setStroke(dp(strokeWidthDp), strokeColor);
            }
            return drawable;
        }

        private void bindCreatorChrome(NativeContentItem next) {
            bindCreatorAvatar(next, true);
            boolean creatorClip = creatorIdentity != null;
            String creator = creatorClip ? creatorIdentity.title : "";
            String displayTitle = creatorClip
                    ? creator
                    : (next.title == null || next.title.isEmpty() ? "Random video" : next.title);
            title.setText(displayTitle);
            landscapeTitle.setText(next.title == null || next.title.isEmpty()
                    ? displayTitle : next.title);
            String description = next.description == null ? "" : next.description.trim();
            if (description.contentEquals(landscapeTitle.getText()) || description.equals(creator)) description = "";
            landscapeDescription.setText(description);
            landscapeDescription.setVisibility(description.isEmpty() ? View.GONE : View.VISIBLE);
            landscapeDescription.setContentDescription(description.isEmpty() ? null
                    : description + ". Show full description");
            bindFullscreenCreator();
            boolean eromeClip = !ShitTokEromeGallery.albumUrl(next).isEmpty();
            title.setClickable(creatorClip || eromeClip);
            title.setContentDescription(
                    eromeClip ? "Open Erome album"
                            : creatorClip ? "Open " + creator + " gallery" : displayTitle
            );
            updateViewMetadata();
            bindAccessPill(next);
        }

        private void updateViewMetadata() {
            if (item == null) return;
            String source = creatorIdentity == null ? item.uploader
                    : BaddieHubRepository.isBaddieHubUrl(item.url) ? BaddieHubRepository.LABEL : "";
            String count = ZeroChillSocialRepository.videoViewsLabel(item.url, videoLikeCount);
            landscapeViews.setText(count);
            landscapeViews.setVisibility(count.isEmpty() ? View.GONE : View.VISIBLE);
            String line = source.isEmpty() ? count : count.isEmpty() ? source : source + "  •  " + count;
            meta.setText(line);
            boolean named = !line.isEmpty();
            meta.setVisibility(named ? View.VISIBLE : View.GONE);
            metaRow.setVisibility(named ? View.VISIBLE : View.GONE);
            bindSourceMark(item, named);
        }

        private void bindAccessPill(NativeContentItem next) {
            cancelAccessHint();
            ShitTokGalleryAccess.Presentation access = ShitTokGalleryAccess.of(next, creatorIdentity);
            if (!access.visible()) {
                accessPill.setVisibility(View.GONE);
                accessPill.setContentDescription(null);
                return;
            }
            int accent = AppearanceTheme.accent(activity);
            accessPill.setVisibility(View.VISIBLE);
            accessLabel.setText(access.label);
            accessIcon.setImageResource(access.kind == ShitTokGalleryAccess.Kind.CREATOR
                    ? R.drawable.ic_more_account : R.drawable.ic_more_view_style);
            accessIcon.setImageTintList(ColorStateList.valueOf(accent));
            tintAccessChevrons(accent);
            accessPill.setContentDescription(access.contentDescription);
            if (access.kind == ShitTokGalleryAccess.Kind.CREATOR) {
                accessPill.setContentDescription(access.contentDescription
                        + " Or swipe left from the right side of the video.");
            }
        }

        private void tintAccessChevrons(int accent) {
            ColorStateList tint = ColorStateList.valueOf(accent);
            for (int index = 0; index < accessChevrons.getChildCount(); index++) {
                View child = accessChevrons.getChildAt(index);
                if (child instanceof ImageView) ((ImageView) child).setImageTintList(tint);
            }
        }

        private void nudgeAccessChevrons() {
            cancelAccessHint();
            accessChevrons.setTranslationX(0f);
            float distance = dp(4);
            accessHintAnimator = ValueAnimator.ofFloat(0f, 1f);
            accessHintAnimator.setDuration(780L);
            accessHintAnimator.setInterpolator(ZeroChillMotion.EASE_OUT);
            accessHintAnimator.addUpdateListener(animation -> {
                float t = (float) animation.getAnimatedValue();
                float phase = t < 0.55f ? t / 0.55f : 1f - (t - 0.55f) / 0.45f;
                accessChevrons.setTranslationX(distance * phase);
            });
            accessHintAnimator.start();
        }

        private void cancelAccessHint() {
            if (accessHintAnimator != null) {
                accessHintAnimator.cancel();
                accessHintAnimator = null;
            }
            if (accessChevrons != null) accessChevrons.setTranslationX(0f);
        }

        private LinearLayout.LayoutParams sourceBadgeParams() {
            LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(dp(20), dp(20));
            markParams.gravity = Gravity.CENTER_VERTICAL;
            markParams.leftMargin = dp(6);
            return markParams;
        }

        private void bindSourceMark(NativeContentItem next, boolean besideUsername) {
            sourceMarkName.removeCallbacks(hideSourceMarkName);
            sourceMarkName.setVisibility(View.GONE);
            sourceDot.setVisibility(View.GONE);
            ShitTokSourceMark.Provider provider = ShitTokSourceMark.of(next);
            if (provider == null) {
                sourceMark.setVisibility(View.GONE);
                sourceMark.setContentDescription(null);
                parkTitleFullWidth();
                return;
            }
            LinearLayout row = besideUsername ? metaRow : titleRow;
            if (sourceMark.getParent() != row) {
                detachChrome(sourceMark);
                detachChrome(sourceMarkName);
                row.addView(sourceMark, sourceBadgeParams());
                LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
                nameParams.leftMargin = dp(4);
                nameParams.gravity = Gravity.CENTER_VERTICAL;
                row.addView(sourceMarkName, nameParams);
            } else {
                sourceMark.setLayoutParams(sourceBadgeParams());
            }
            if (besideUsername) parkTitleFullWidth();
            else hugTitleBeforeBadge();
            sourceMark.setVisibility(View.VISIBLE);
            sourceMark.setContentDescription(provider.name + ". Show provider name");
            sourceMarkName.setText(provider.name);
            if (provider.iconRes != 0) {
                sourceMarkIcon.setImageResource(provider.iconRes);
                sourceMarkIcon.setImageTintList(null);
                sourceMarkIcon.setImageAlpha(255);
                sourceMarkIcon.setVisibility(View.VISIBLE);
                sourceMarkGlyph.setVisibility(View.GONE);
            } else {
                sourceMarkIcon.setImageDrawable(null);
                sourceMarkIcon.setVisibility(View.GONE);
                sourceMarkGlyph.setText(provider.monogram);
                sourceMarkGlyph.setTextColor(Color.WHITE);
                sourceMarkGlyph.setTextSize(provider.monogram.length() > 1 ? 7f : 11f);
                sourceMarkGlyph.setVisibility(View.VISIBLE);
            }
        }

        private void parkTitleFullWidth() {
            LinearLayout.LayoutParams titleParams = (LinearLayout.LayoutParams) title.getLayoutParams();
            titleParams.width = 0;
            titleParams.weight = 1f;
            title.setLayoutParams(titleParams);
            title.setMaxWidth(Integer.MAX_VALUE);
        }

        private void hugTitleBeforeBadge() {
            LinearLayout.LayoutParams titleParams = (LinearLayout.LayoutParams) title.getLayoutParams();
            titleParams.width = LinearLayout.LayoutParams.WRAP_CONTENT;
            titleParams.weight = 0f;
            title.setLayoutParams(titleParams);
        }

        private static void detachChrome(View view) {
            if (view.getParent() instanceof ViewGroup) {
                ((ViewGroup) view.getParent()).removeView(view);
            }
        }

        private void bindFullscreenCreator() {
            if (!landscapeFullscreen() || item == null || boundPosition != selectedPosition) return;
            String name = creatorIdentity == null ? item.uploader : creatorIdentity.title;
            boolean hasCreator = name != null && !name.isBlank();
            landscapeCreator.setText(hasCreator ? name : "");
            ((View) landscapeCreator.getParent()).setVisibility(hasCreator ? View.VISIBLE : View.GONE);
            landscapeAvatar.setVisibility(hasCreator ? View.VISIBLE : View.GONE);
            landscapeFavorite.setVisibility(creatorIdentity == null ? View.GONE : View.VISIBLE);
            String avatar = creatorIdentity == null ? "" : creatorIdentity.imageUrl;
            String referer = creatorIdentity == null ? "" : creatorIdentity.url;
            String key = referer + "\n" + avatar;
            if (!key.equals(landscapeAvatarKey)) {
                landscapeAvatarKey = key;
                Glide.with(landscapeAvatar).clear(landscapeAvatar);
                landscapeAvatar.setImageResource(R.drawable.ic_more_account);
                if (avatar != null && !avatar.isBlank()) {
                    Glide.with(landscapeAvatar).load(imageWithHeaders(avatar, referer)).circleCrop()
                            .placeholder(R.drawable.ic_more_account).error(R.drawable.ic_more_account)
                            .into(landscapeAvatar);
                }
            }
        }

        private void bindCreatorAvatar(NativeContentItem media, boolean creatorClip) {
            Glide.with(creatorAvatar).clear(creatorAvatar);
            creatorAvatar.setImageResource(R.drawable.ic_more_account);
            creatorIdentity = creatorClip
                    ? ChaosFeedView.this.creatorIdentity(media)
                    : null;
            if (creatorIdentity == null) {
                creatorAvatarControl.setVisibility(View.GONE);
                creatorAvatarControl.setContentDescription(null);
                creatorFavoriteTarget.setContentDescription(null);
                return;
            }

            creatorAvatarControl.setVisibility(!landscapeFullscreen() && !clearDisplay
                    && !pinch.suppressesFeedChrome() ? View.VISIBLE : View.GONE);
            creatorAvatarControl.setContentDescription(
                    "Open " + creatorIdentity.title + " creator gallery"
            );
            String imageUrl = creatorIdentity.imageUrl == null
                    ? ""
                    : creatorIdentity.imageUrl.trim();
            if (!imageUrl.isEmpty()) {
                String referer = creatorIdentity.uploader == null
                        || creatorIdentity.uploader.trim().isEmpty()
                        ? creatorIdentity.url
                        : creatorIdentity.uploader;
                Glide.with(creatorAvatar)
                        .load(imageWithHeaders(imageUrl, referer))
                        .circleCrop()
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .dontAnimate()
                        .transition(SharedArtworkReveal.artwork("shittok-avatar", creatorIdentity.url, true))
                        .placeholder(R.drawable.ic_more_account)
                        .error(R.drawable.ic_more_account)
                        .into(creatorAvatar);
            }
            refreshCreatorFavoriteBadge();
        }

        private void favoriteCreator(View view) {
            if (creatorIdentity == null || CreatorFavoriteStore.contains(activity, creatorIdentity)) return;
            haptic(view);
            NativeContentItem creator = creatorIdentity;
            String mediaUrl = item.url;
            LibrarySaveActions.toggleCreator(activity, creator, () -> {
                creatorFavoriteCache.put(mediaUrl, CreatorFavoriteStore.contains(activity, creator));
                if (creator == creatorIdentity) refreshCreatorFavoriteBadge();
            });
            ShitTokSmartRanker.action(item, ShitTokSmartRanker.Action.CREATOR_FAVORITE);
            pulse(view == landscapeFavorite ? landscapeFavorite : creatorFavoriteBadge, 1.15f);
            showControlsTemporarily();
        }

        private void refreshCreatorFavoriteBadge() {
            if (creatorIdentity == null) return;
            boolean favorite;
            if (isPaging() && item != null) favorite = Boolean.TRUE.equals(creatorFavoriteCache.get(item.url));
            else {
                favorite = CreatorFavoriteStore.contains(activity, creatorIdentity);
                if (item != null) creatorFavoriteCache.put(item.url, favorite);
            }
            landscapeFavorite.setText(favorite ? "✓" : "+");
            landscapeFavorite.setTextColor(AppearanceTheme.accent(activity));
            landscapeFavorite.setEnabled(!favorite);
            creatorFavoriteBadge.setText(favorite ? "✓" : "+");
            creatorFavoriteBadge.setTextSize(favorite ? 13 : 16);
            creatorFavoriteTarget.setClickable(!favorite);
            creatorFavoriteTarget.setFocusable(!favorite);
            creatorFavoriteBadge.setAlpha(favorite ? 0.92f : 1f);
            creatorFavoriteTarget.setContentDescription(
                    favorite
                            ? creatorIdentity.title + " is in Favorite Creators"
                            : "Add " + creatorIdentity.title + " to Favorite Creators"
            );
            landscapeFavorite.setContentDescription(creatorFavoriteTarget.getContentDescription());
        }

        private void refreshFullscreenAccent(int accent) {
            GradientDrawable background = new GradientDrawable();
            background.setColor(Color.argb(195, 9, 13, 20));
            background.setCornerRadius(dp(18));
            background.setStroke(dp(1), fullscreenStrokeColor(accent));
            fullscreen.setBackground(background);
            fullscreen.setCompoundDrawableTintList(ColorStateList.valueOf(accent));
        }

        void refreshVisualTheme() {
            int accent = AppearanceTheme.accent(activity);
            refreshFullscreenAccent(accent);
            fullscreenPlayPause.setBackground(circleDrawable(0x66000000, accent, 1));
            landscapeFavorite.setTextColor(accent);
            avatarRing.setBackground(circleDrawable(Color.BLACK, accent, 2));
            creatorFavoriteBadge.setBackground(circleDrawable(accent, Color.BLACK, 2));
            creatorFavoriteBadge.setTextColor(AppearanceTheme.onAccent(activity));
            seekBar.setProgressTintList(ColorStateList.valueOf(accent));
            seekBar.setThumbTintList(ColorStateList.valueOf(accent));
            scrubPreviewView.accent(accent);
            updateVideoLikeButton();
            if (item != null) {
                updateSaveButton(item, save);
                updateSaveButton(item, landscapeSave);
            }
            if (heartOverlay != null) styleHeartOverlay(accent);
            tintAccessChevrons(accent);
            accessIcon.setImageTintList(ColorStateList.valueOf(accent));
            syncMuteButtons();
        }

        void setSwipeAlpha(float alpha) {
            swipeAlpha = alpha;
            // TextureView does not reliably inherit parent alpha on every device.
            // Each layer moves at most 4%, for a combined floor above 92%.
            root.setAlpha(alpha);
            View surface = playerView.getVideoSurfaceView();
            if (surface != null) surface.setAlpha(alpha);
        }

        private void pulse(View view, float peak) {
            view.animate().cancel();
            view.setScaleX(1f);
            view.setScaleY(1f);
            if (!ZeroChillMotion.animationsEnabled(activity)) return;
            view.animate().scaleX(peak).scaleY(peak).setDuration(ZeroChillMotion.QUICK_MS)
                    .withEndAction(() -> view.animate().scaleX(1f).scaleY(1f)
                            .setDuration(ZeroChillMotion.QUICK_MS).start()).start();
        }

        void revealSettledControls() {
            if (pinch.suppressesFeedChrome() || clearDisplay || scrubbing || !ZeroChillMotion.animationsEnabled(activity)) return;
            for (View view : new View[] {lower, creatorAvatarControl, landscapeHeader, landscapeActions}) {
                if (view.getVisibility() != View.VISIBLE) continue;
                view.animate().cancel();
                view.setAlpha(.86f);
                view.setTranslationY(dp(5));
                view.animate().alpha(1f).translationY(0f)
                        .setDuration(ZeroChillMotion.STANDARD_MS)
                        .setInterpolator(ZeroChillMotion.EASE_OUT).start();
            }
        }

        private void resetEntranceOffsets() {
            lower.setTranslationY(0f);
            creatorAvatarControl.setTranslationY(0f);
            landscapeHeader.setTranslationY(0f);
            landscapeActions.setTranslationY(0f);
        }

        void bind(NativeContentItem next, int position) {
            resetVisualMotion();
            detachLease();
            liveAmbientBackdrop.reset();
            playerHolders.add(this);
            root.removeCallbacks(skipFailedClipRunnable);
            root.removeCallbacks(progressTick);
            mediaLayer.animate().cancel();
            mediaLayer.setScaleX(1f);
            mediaLayer.setScaleY(1f);
            mediaLayer.setTranslationY(0f);
            item = next;
            stream = null;
            lastAttemptedStream = null;
            lastPlaybackError = null;
            lastFailureStage = "";
            boundPosition = position;
            everStarted = false;
            playbackSuspended = false;
            controlsVisible = true;
            landscapeControlsMounted = false;
            userPaused = false;
            scrubbing = false;
            retryAttempted = false;
            failurePending = false;
            maintenanceFailure = false;
            horizontalVideo = shouldOfferLandscapeFullscreen(next.aspectRatioHint);
            aspectSampleRecorded = false;
            videoAspectRatio = horizontalVideo ? next.aspectRatioHint : 0f;
            updateAmbientBackdrop();
            videoLiked = false;
            videoLikePending = false;
            videoLikeCount = 0;
            videoLikeRequestGeneration++;
            updateVideoLikeButton();
            commentCount = 0;
            commentCountRequestGeneration++;
            updateCommentButton();
            fullscreen.setVisibility(View.GONE);
            seekBar.setProgress(0);
            updateTimeLabels(0L, 0L);
            seekBar.setEnabled(false);
            progressRow.setAlpha(0f);
            progressRow.setVisibility(View.INVISIBLE);
            progressChromeVisible = null;
            pausePlayOverlay.setVisibility(View.GONE);
            lower.setAlpha(1f);
            lower.setVisibility(View.VISIBLE);
            landscapeHeader.setVisibility(View.GONE);
            landscapeActions.setVisibility(View.GONE);
            applyMuteState();
            bindCreatorChrome(next);
            comments.setVisibility(supportsComments(next) ? View.VISIBLE : View.GONE);
            landscapeComments.setVisibility(supportsComments(next) ? View.VISIBLE : View.GONE);
            updateSaveButton(next, save);
            updateSaveButton(next, landscapeSave);
            syncLoading();
            failure.setText("Couldn't play this one\nSwipe up for the next video");
            failure.setContentDescription("Couldn't play this video");
            failure.setVisibility(View.GONE);
            poster.setVisibility(View.VISIBLE);
            configurePosterPresentation(poster, horizontalVideo);
            Glide.with(poster).clear(poster);
            if (next.imageUrl == null || next.imageUrl.isEmpty()) {
                poster.setImageDrawable(new ColorDrawable(Color.rgb(20, 20, 22)));
            } else {
                // This placeholder stays visible until Media3 renders a real frame.
                // Cropping horizontal thumbnails fills the whole portrait viewport,
                // producing the giant zoom seen when returning to Chaos.
                com.bumptech.glide.RequestBuilder<android.graphics.drawable.Drawable> request =
                        Glide.with(poster).load(imageWithHeaders(next.imageUrl, next.url));
                if (horizontalVideo) request = request.fitCenter();
                else request = request.centerCrop();
                request.diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .dontAnimate()
                        .placeholder(new ColorDrawable(Color.rgb(20, 20, 22)))
                        .error(new ColorDrawable(Color.rgb(20, 20, 22)))
                        .into(poster);
            }
            syncOrientationChrome();
            refreshVisualTheme();
        }

        private void resetVisualMotion() {
            progressRow.animate().withEndAction(null).cancel();
            progressChromeVisible = null;
            for (View view : new View[] {lower, creatorAvatarControl, landscapeHeader, landscapeActions}) {
                view.animate().withEndAction(null).cancel();
                view.setTranslationY(0f);
                view.setAlpha(1f);
            }
            creatorFavoriteBadge.animate().withEndAction(null).cancel();
            creatorFavoriteBadge.setScaleX(1f);
            creatorFavoriteBadge.setScaleY(1f);
            like.animate().withEndAction(null).cancel();
            like.setScaleX(1f);
            like.setScaleY(1f);
            cancelAccessHint();
            setSwipeAlpha(1f);
        }

        void clearChangedSocialAccount() {
            String owner = ZeroChillSessionStore.currentUserId(activity);
            if (!owner.equals(videoLikeOwner)) {
                videoLikeOwner = owner;
                videoLikeRequestGeneration++;
                videoLikePending = false;
                videoLiked = false; videoLikeCount = 0; updateVideoLikeButton();
            }
            if (!owner.equals(commentCountOwner)) {
                commentCountOwner = owner;
                commentCountRequestGeneration++;
                commentCount = 0; updateCommentButton();
            }
        }

        void refreshVideoLikeState() {
            if (item == null || item.url == null || item.url.trim().isEmpty()) return;
            final String summaryOwner = ZeroChillSessionStore.currentUserId(activity);
            clearChangedSocialAccount();
            if (videoLikePending) return;
            String target = item.url;
            int generation = ++videoLikeRequestGeneration;
            ZeroChillSocialRepository.videoLikeState(activity, target, (state, error) ->
                    activity.runOnUiThread(() -> deferUiApply(() -> {
                        if (!summaryOwner.equals(ZeroChillSessionStore.currentUserId(activity))
                                || generation != videoLikeRequestGeneration
                                || item == null
                                || !target.equals(item.url)
                                || state == null
                                || error != null) {
                            return;
                        }
                        if (state.liked && !videoLiked && boundPosition == selectedPosition) lateLikedSelections++;
                        videoLiked = state.liked;
                        if (state.liked) {
                            ShitTokSmartRanker.alreadyLiked(target);
                            CrazyShitRepository.StreamInfo likedStream = streamCache.get(target);
                            seenStore.heart(target, likedStream == null ? item.sourceMediaUrl : likedStream.mediaUrl);
                        }
                        if (state.countKnown) videoLikeCount = state.count;
                        updateVideoLikeButton();
                    }))
            );
        }

        private void toggleVideoLike() {
            changeVideoLike(false);
        }

        private void changeVideoLike(boolean favoriteOnly) {
            if (item == null || item.url == null || item.url.trim().isEmpty()) return;
            if (!like.isEnabled() || (favoriteOnly && videoLiked)) return;
            if (!ZeroChillAccountRepository.hasStoredSession(activity)) {
                activity.startActivity(new Intent(activity, ZeroChillAccountActivity.class));
                return;
            }

            NativeContentItem likedItem = item;
            String target = likedItem.url;
            CrazyShitRepository.StreamInfo likedStream = streamCache.get(target);
            String likedMedia = likedStream == null ? likedItem.sourceMediaUrl : likedStream.mediaUrl;
            boolean wasLiked = videoLiked;
            int oldCount = videoLikeCount;
            int request = ++videoLikeRequestGeneration;
            final String owner = ZeroChillSessionStore.currentUserId(activity);
            boolean optimistic = favoriteOnly || BuildConfig.ZEROCHILL_V7_TRAFFIC;
            if (optimistic) {
                videoLiked = !wasLiked;
                videoLikeCount = Math.max(0, oldCount + (wasLiked ? -1 : 1));
                updateVideoLikeButton();
            }
            videoLikePending = true;
            like.setEnabled(false);
            landscapeLike.setEnabled(false);
            ZeroChillSocialRepository.toggleVideoLike(activity, item, wasLiked, (state, error) ->
                    activity.runOnUiThread(() -> {
                        // The request may finish after a swipe has recycled this holder. Attribute a
                        // confirmed like to its original clip, and update only the still-bound controls.
                        if (error == null && state != null && state.liked && !wasLiked
                                && owner.equals(ZeroChillSessionStore.currentUserId(activity))) {
                            ShitTokSmartRanker.action(likedItem, ShitTokSmartRanker.Action.LIKE);
                            seenStore.heart(target, likedMedia);
                            ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.SHITTOK, ZeroChillDiagnostics.Event.SHITTOK_FEEDBACK);
                        }
                        if (request != videoLikeRequestGeneration || item == null || !target.equals(item.url)) return;
                        videoLikePending = false;
                        like.setEnabled(true);
                        landscapeLike.setEnabled(true);
                        if (!owner.equals(ZeroChillSessionStore.currentUserId(activity))) {
                            videoLiked = false; videoLikeCount = 0; updateVideoLikeButton();
                            refreshVideoLikeState();
                            return;
                        }
                        if (error != null || state == null) {
                            if (optimistic) {
                                videoLiked = wasLiked;
                                videoLikeCount = oldCount;
                                updateVideoLikeButton();
                            }
                            ZeroChillToast.makeText(
                                    activity,
                                    error == null ? "Unable to update the like." : error.getMessage(),
                                    ZeroChillToast.LENGTH_LONG
                            ).show();
                            return;
                        }
                        videoLiked = state.liked;
                        if (state.countKnown) videoLikeCount = state.count;
                        updateVideoLikeButton();
                    })
            );
        }

        private void styleHeartOverlay(int accent) {
            boolean midnight = ShitTokRailIcon.usesMidnightArtwork(accent, true);
            heartOverlay.setImageResource(midnight ? ShitTokRailIcon.HEART.artwork(accent, true)
                    : R.drawable.ic_action_heart_filled);
            heartOverlay.setImageTintList(midnight ? null
                    : ColorStateList.valueOf(ShitTokRailIcon.HEART.tint(accent, true)));
        }

        private void updateVideoLikeButton() {
            if (like == null) return;
            int accent = AppearanceTheme.accent(activity);
            ShitTokRailIcon.HEART.bind(like, accent, videoLiked);
            ShitTokRailIcon.HEART.bind(landscapeLike, accent, videoLiked);
            like.setText(videoLikeCount > 0 ? String.valueOf(videoLikeCount) : "");
            like.setTextColor(ShitTokRailIcon.usesMidnightArtwork(accent, videoLiked)
                    ? Color.WHITE : ShitTokRailIcon.HEART.tint(accent, videoLiked));
            String description = videoLiked ? "Unlike video" : "Like video";
            like.setContentDescription(description);
            landscapeLike.setContentDescription(description);
            like.setEnabled(!videoLikePending);
            landscapeLike.setEnabled(!videoLikePending);
            updateViewMetadata();
        }

        void refreshCommentCount() {
            if (item == null || item.url == null || item.url.trim().isEmpty()
                    || !supportsComments(item)) return;
            String target = item.url;
            clearChangedSocialAccount();
            int generation = ++commentCountRequestGeneration;
            final String summaryOwner = ZeroChillSessionStore.currentUserId(activity);
            ZeroChillSocialRepository.loadCommentCount(activity, target, (count, error) ->
                    activity.runOnUiThread(() -> deferUiApply(() -> {
                        if (!summaryOwner.equals(ZeroChillSessionStore.currentUserId(activity))
                                || generation != commentCountRequestGeneration
                                || item == null
                                || !target.equals(item.url)
                                || count == null
                                || error != null) {
                            return;
                        }
                        commentCount = count;
                        updateCommentButton();
                    }))
            );
        }

        private void updateCommentButton() {
            if (comments == null) return;
            comments.setCompoundDrawablesWithIntrinsicBounds(
                    0,
                    R.drawable.ic_shittok_rail_comments,
                    0,
                    0
            );
            comments.setText(commentCount > 0 ? String.valueOf(commentCount) : "");
            comments.setTextColor(Color.WHITE);
            comments.setContentDescription(
                    commentCount == 1 ? "Open 1 comment"
                            : commentCount > 1 ? "Open " + commentCount + " comments"
                            : "Open comments"
            );
            comments.setEnabled(true);
            landscapeComments.setContentDescription(comments.getContentDescription());
        }

        void resizeMediaForComments(int sheetTopOnScreen) {
            if (root.getHeight() <= 0 || mediaLayer.getWidth() <= 0) return;
            mediaLayer.animate().cancel();
            mediaLayer.setScaleX(1f);
            mediaLayer.setScaleY(1f);
            if (!horizontalVideo || videoAspectRatio <= 1f) {
                mediaLayer.setTranslationY(0f);
                return;
            }

            int[] rootLocation = new int[2];
            root.getLocationOnScreen(rootLocation);
            float available = Math.max(0f, sheetTopOnScreen - rootLocation[1]);
            float viewportHeight = mediaLayer.getHeight();
            float renderedVideoHeight = Math.min(
                    viewportHeight,
                    mediaLayer.getWidth() / videoAspectRatio
            );
            float currentTop = (viewportHeight - renderedVideoHeight) / 2f;
            float targetTop = Math.max(dp(8), (available - renderedVideoHeight) / 2f);
            mediaLayer.setTranslationY(Math.min(0f, targetTop - currentTop));
        }

        void restoreMediaAfterComments(Runnable endAction) {
            mediaLayer.animate().cancel();
            mediaLayer.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(0f)
                    .setDuration(190L)
                    .withEndAction(() -> {
                        mediaLayer.setScaleX(1f);
                        mediaLayer.setScaleY(1f);
                        mediaLayer.setTranslationY(0f);
                        if (endAction != null) endAction.run();
                    })
                    .start();
        }

        void prepare(CrazyShitRepository.StreamInfo nextStream, boolean autoplay) {
            Trace.beginSection("zc.shittok.prepare");
            try {
                prepareMeasured(nextStream, autoplay);
            } finally {
                Trace.endSection();
            }
        }

        private void prepareMeasured(CrazyShitRepository.StreamInfo nextStream, boolean autoplay) {
            if (searchCoverActive || isPaging()) return;
            if (item == null || nextStream == null || nextStream.mediaUrl == null || nextStream.mediaUrl.isEmpty()) return;
            attachLease();
            if (player == null) return;
            if (stream != nextStream) cancelInteractionUi();
            stream = nextStream;
            lastAttemptedStream = nextStream;
            userPaused = playbackOwner.isUserPaused(item.url);
            if (uiPlayerListener != null) {
                if (autoplay && !userPaused && ownsPlayback()) {
                    if (player.getPlaybackState() == Player.STATE_ENDED) handleCompletion(player);
                    else playOwnedPlayer();
                }
                if (player.getPlaybackState() == Player.STATE_READY) {
                    syncLoading();
                }
                syncPoster();
                return;
            }
            ExoPlayer createdPlayer = player;
            final String listenerUrl = item.url;
            final int listenerToken = attachedToken;
            final int listenerGeneration = feedGeneration;
            uiPlayerListener = new Player.Listener() {
                @Override
                public void onVideoSizeChanged(VideoSize videoSize) {
                    if (listenerGeneration != feedGeneration || !validUiCallback(createdPlayer, listenerUrl, listenerToken)
                            || videoSize.width <= 0 || videoSize.height <= 0) return;
                    postOwnerUi(createdPlayer, listenerUrl, listenerToken, () -> {
                        // Media3 VideoSize already contains applied rotation. Format-based admission
                        // accounts for container rotation before this surface is ever attached.
                        videoAspectRatio = ShitTokOrientation.effectiveAspect(
                                videoSize.width, videoSize.height, videoSize.pixelWidthHeightRatio, 0);
                        horizontalVideo = shouldOfferLandscapeFullscreen(videoAspectRatio);
                        configurePosterPresentation(poster, horizontalVideo);
                        updateAmbientBackdrop();
                        updateFullscreenPromptPosition();
                        if (!aspectSampleRecorded) {
                            aspectSampleRecorded = true;
                            aspectPriority.record(item, videoAspectRatio);
                        }
                        syncOrientationChrome();
                    });
                }

                private boolean analyticsViewed;
                private long analyticsBufferStart;
                @Override
                public void onRenderedFirstFrame() {
                    if (listenerGeneration != feedGeneration || !validUiCallback(createdPlayer, listenerUrl, listenerToken)) return;
                    if (boundPosition == selectedPosition && listenerUrl.equals(timedSelectionUrl)
                            && ShitTokPoolDiagnostics.isEnabled()) swipeDiagnostics.frame(SystemClock.uptimeMillis());
                    postOwnerUi(createdPlayer, listenerUrl, listenerToken, () -> {
                        syncPoster();
                        if (boundPosition != selectedPosition) return;
                        syncLoading();
                        if (galleryReturnWatch != null && listenerUrl.equals(galleryReturnWatch.url))
                            postInvalidateOnAnimation();
                        updateLiveAmbientSampling();
                        long frameAt = android.os.SystemClock.elapsedRealtime();
                        if (visibleFeedAt != 0L) {
                            ShitTokPoolDiagnostics.timing((visibleFeedWasWarm ? "Warm " : "Cold ")
                                    + queuePreference.label + " first frame", frameAt - visibleFeedAt);
                            ShitTokPoolDiagnostics.record("feedVisibleFirstFrame",
                                    "warm=" + visibleFeedWasWarm + " feed=" + queuePreference.value
                                            + " ms=" + (frameAt - visibleFeedAt));
                            visibleFeedAt = 0L;
                        }
                        if (active && hostResumed && !searchCoverActive && !pendingCategoryActivation
                                && categoryTapAtMs == 0L && listenerUrl.equals(timedSelectionUrl)
                                && timedSelectionAt != 0L) {
                            ShitTokPoolDiagnostics.timing("Vertical " + queuePreference.label + " first frame",
                                    frameAt - timedSelectionAt);
                            ShitTokPoolDiagnostics.record("verticalFirstFrame",
                                    "feed=" + queuePreference.value + " ms=" + (frameAt - timedSelectionAt));
                            clearVerticalFrameTiming();
                        }
                        if (categoryTapAtMs != 0L) {
                            ShitTokPoolDiagnostics.timing("Switch to " + queuePreference.label + " first frame",
                                    frameAt - categoryTapAtMs);
                            finishHorizontalCategorySlide();
                            ShitTokPoolDiagnostics.record("categoryFirstFrame",
                                    "elapsedMs=" + (android.os.SystemClock.elapsedRealtime() - categoryTapAtMs)
                                            + " bufferedMs=" + playbackOwner.selectedBufferedMs());
                            categoryTapAtMs = 0L;
                        }
                        if (listenerUrl.equals(deferredReturnDiscoveryUrl)) {
                            releaseDeferredReturnDiscovery();
                        }
                        sourceMixer.onFirstFrame();
                        requestPreferenceCandidates();
                        ShitTokPoolDiagnostics.record("selectedFrame", "position=" + boundPosition);
                    });
                }

                @Override
                public void onPlaybackStateChanged(int state) {
                    if (listenerGeneration != feedGeneration || !validUiCallback(createdPlayer, listenerUrl, listenerToken)) return;
                    ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SHITTOK, ZeroChillDiagnostics.Event.PLAYBACK_STATE, SmartCacheDiagnostics.Provider.UNKNOWN, state);
                    final int completionVisit = playbackVisit;
                    final boolean completionOwned = ownsPlayback();
                    postOwnerUi(createdPlayer, listenerUrl, listenerToken, () -> {
                        if (createdPlayer.getPlaybackState() != state
                                || (state == Player.STATE_ENDED && completionVisit != playbackVisit)) return;
                        syncLoading();
                        if (boundPosition == selectedPosition && state == Player.STATE_BUFFERING) {
                            sourceMixer.preferencePreparation.buffering();
                            resetPreferencePreparationHealth();
                            if (analyticsBufferStart == 0) analyticsBufferStart = android.os.SystemClock.elapsedRealtime();
                        }
                        if (state == Player.STATE_READY) {
                            if(analyticsBufferStart!=0 && android.os.SystemClock.elapsedRealtime()-analyticsBufferStart>=2000) AnalyticsTracker.event(activity,"buffering");
                            analyticsBufferStart=0;
                            RatingFeedbackPrompt.recordSuccessfulPlayback(activity, nextStream.mediaUrl);
                            failurePending = false;
                            maintenanceFailure = false;
                            root.removeCallbacks(skipFailedClipRunnable);
                            syncLoading();
                            failure.setVisibility(View.GONE);
                            syncPoster();
                            updateProgress();
                            maybeCompleteStartupHandoff();
                            preloadReadyComments(item, boundPosition);
                        } else if (state == Player.STATE_ENDED) {
                            if (boundPosition == selectedPosition) sessionResume.clear();
                            syncLoading();
                            seekBar.setProgress(1000);
                            updateProgress();
                            if (item != null) {
                                try {
                                    long duration = Math.max(0L, createdPlayer.getDuration());
                                    PlaybackHistoryStore.record(activity, item, duration, duration, true, false);
                                } catch (Exception ignored) { }
                            }
                            // A late end emitted during paging can already carry the new
                            // selection's visit. Keep its history, but never navigate from it.
                            if (completionOwned) handleCompletion(createdPlayer);
                        }
                    });
                }

                @Override
                public void onPositionDiscontinuity(Player.PositionInfo oldPosition, Player.PositionInfo newPosition,
                                                    int reason) {
                    if (landscapeFullscreen() && listenerGeneration == feedGeneration
                            && validUiCallback(createdPlayer, listenerUrl, listenerToken)) updateProgress();
                }

                @Override
                public void onPlaybackParametersChanged(androidx.media3.common.PlaybackParameters parameters) {
                    if (landscapeFullscreen() && listenerGeneration == feedGeneration
                            && validUiCallback(createdPlayer, listenerUrl, listenerToken)) syncFullscreenPlayback();
                }

                @Override
                public void onIsPlayingChanged(boolean isPlaying) {
                    if (listenerGeneration == feedGeneration && validUiCallback(createdPlayer, listenerUrl, listenerToken)) {
                        if (isPlaying && ownsPlayback()) {
                            if (!listenerUrl.equals(recentUrls.peekFirst())) markSeen(selectedPosition);
                            ShitTokSmartRanker.register(item);
                            ShitTokSmartRanker.onViewed(listenerUrl);
                            if (videoLiked) ShitTokSmartRanker.alreadyLiked(listenerUrl);
                        }
                        ShitTokSmartRanker.playback(listenerUrl, isPlaying && ownsPlayback());
                    }
                    if (listenerGeneration != feedGeneration || !validUiCallback(createdPlayer, listenerUrl, listenerToken) || isPaging()) return;
                    if (isPlaying && !ownsPlayback()) {
                        silencePlayer(createdPlayer);
                        return;
                    }
                    if (!isPlaying && boundPosition == selectedPosition) resetPreferencePreparationHealth();
                    updateLiveAmbientSampling();
                    if (isPlaying) {
                        if(!analyticsViewed && boundPosition==selectedPosition) {analyticsViewed=true; AnalyticsTracker.event(activity,"shittok_videos");}
                        playbackSuspended = false;
                        userPaused = false;
                        everStarted = true;
                        hidePausedChrome();
                        if (!landscapeFullscreen()) showControlsTemporarily();
                    } else {
                        updateProgress();
                        if (userPaused) {
                            if (!scrubbing) showControlsPersistent();
                            syncPausedChrome();
                        } else hidePausedChrome();
                    }
                    if (landscapeFullscreen()) {
                        syncFullscreenPlayback();
                        armFullscreenAutoHide();
                    }
                }

                @Override
                public void onPlayerError(PlaybackException error) {
                ZeroChillDiagnostics.playback(error);
                    if (listenerGeneration != feedGeneration || !validUiCallback(createdPlayer, listenerUrl, listenerToken)) return;
                    postOwnerUi(createdPlayer, listenerUrl, listenerToken, () -> {
                        if (createdPlayer.getPlayerError() != error
                                || (lastPlaybackError == error && retryAttempted)) return;
                        resetPreferencePreparationHealth();
                        if (playbackOwner.recoverDecoder(createdPlayer, error)) return;
                        if (boundPosition > selectedPosition && item != null && unplayable.contains(item.url)) {
                            requestContinuity();
                            return;
                        }
                        syncLoading();
                        userPaused = false;
                        hidePausedChrome();
                        if(boundPosition==selectedPosition) AnalyticsTracker.failure(activity,"playback_failure",AnalyticsV2Policy.playbackCategory(error.errorCode));
                        lastPlaybackError = error;
                        lastFailureStage = "Player error";
                        PlaybackFailureHistory.record(PlaybackFailureHistory.Event.FEED_PLAYER_ERROR, listenerUrl, diagnosticStream() == null ? null : diagnosticStream().mediaUrl, createdPlayer, error);
                        if (!retryAttempted) {
                            retryAttempted = true;
                            postOwnerUi(createdPlayer, listenerUrl, listenerToken, () -> {
                                if (createdPlayer.getPlayerError() == error) retryPlayback(ChaosHolder.this, error);
                            });
                        } else showPlayerFailureAndSkip(error, lastFailureStage);
                    });
                }
            };
            createdPlayer.addListener(uiPlayerListener);
            if (createdPlayer.getPlaybackState() == Player.STATE_READY) {
                syncLoading();
                androidx.media3.common.VideoSize size = createdPlayer.getVideoSize();
                uiPlayerListener.onVideoSizeChanged(size);
                uiPlayerListener.onPlaybackStateChanged(Player.STATE_READY);
            }
            syncPoster();
            syncLoading();
            if (autoplay && !userPaused && ownsPlayback()) playOwnedPlayer();
        }

        private void syncPoster() {
            boolean rendered = item != null && playbackOwner.hasRenderedFrame(item.url, playerView);
            poster.setVisibility(rendered && !failurePending ? View.GONE : View.VISIBLE);
        }

        private void updateAmbientBackdrop() {
            boolean usable = horizontalVideo && item != null && item.imageUrl != null
                    && !item.imageUrl.trim().isEmpty();
            if (!usable) {
                Glide.with(ambientBackdrop).clear(ambientBackdrop);
                ambientUrl = "";
                ambientBackdrop.setVisibility(View.GONE);
                return;
            }
            if (!item.imageUrl.equals(ambientUrl)) {
                ambientUrl = item.imageUrl;
                Glide.with(ambientBackdrop).load(imageWithHeaders(item.imageUrl, item.url))
                        .centerCrop().diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .dontAnimate().into(ambientBackdrop);
            }
            ambientBackdrop.setVisibility(landscapeFullscreen() ? View.GONE : View.VISIBLE);
        }

        private boolean canSampleLiveAmbient() {
            View surface = playerView.getVideoSurfaceView();
            boolean selected = !closed && boundPosition == selectedPosition
                    && item != null && holderAt(boundPosition) == this
                    && !isPaging() && !searchCoverActive;
            return ShitTokAmbientSampling.shouldSample(
                    selected, active, hostResumed,
                    player != null && player.isPlaying(), horizontalVideo,
                    landscapeFullscreen(), clearDisplay || pinch.isActive(),
                    surface instanceof TextureView
                            && ((TextureView) surface).isAvailable()
                            && root.isAttachedToWindow(),
                    Build.VERSION.SDK_INT >= 31,
                    liveAmbientBackdrop.hasFailed());
        }

        private void updateLiveAmbientSampling() {
            View surface = playerView.getVideoSurfaceView();
            if (surface instanceof TextureView) {
                liveAmbientBackdrop.bind((TextureView) surface);
            }
            // User pause keeps the most recently rendered GPU blur while everything
            // else (offscreen, tab changes, fullscreen, pinch) still stops the layer.
            boolean holdPaused = userPaused && ShitTokAmbientSampling.shouldSample(
                    !closed && item != null && boundPosition == selectedPosition
                            && holderAt(boundPosition) == this && !isPaging() && !searchCoverActive,
                    active, hostResumed, true, horizontalVideo,
                    landscapeFullscreen(), clearDisplay || pinch.isActive(),
                    surface instanceof TextureView
                            && ((TextureView) surface).isAvailable()
                            && root.isAttachedToWindow(),
                    Build.VERSION.SDK_INT >= 31, liveAmbientBackdrop.hasFailed());
            liveAmbientBackdrop.setMotionEnabled(canSampleLiveAmbient(), holdPaused);
        }

        private void stopLiveAmbient(boolean failure) {
            if (failure) liveAmbientBackdrop.reset();
            else liveAmbientBackdrop.stop();
        }

        private void syncLoading() {
            boolean selected = !closed && active && hostResumed && item != null
                    && boundPosition == selectedPosition && hasSelectedPage()
                    && item.url.equals(items.get(selectedPosition).url) && holderAt(boundPosition) == this;
            boolean waiting = player == null || player.getPlaybackState() == Player.STATE_IDLE
                    || player.getPlaybackState() == Player.STATE_BUFFERING;
            loading.setVisibility(selected && waiting && !failurePending
                    && (player == null || player.getPlayerError() == null) ? View.VISIBLE : View.GONE);
        }

        private boolean validUiCallback(ExoPlayer expected, String url, int token) {
            return player == expected && item != null && item.url.equals(url)
                    && playbackOwner.accepts(url, token) && holderAt(boundPosition) == this
                    && playbackOwner.isAttached(url, playerView);
        }

        private void postOwnerUi(ExoPlayer expected, String url, int token, Runnable action) {
            final int generation = feedGeneration;
            root.post(() -> deferUiApply(() -> {
                if (generation == feedGeneration && validUiCallback(expected, url, token)) action.run();
            }));
        }

        void attachLease() {
            if (item == null || closed || isPaging() || holderAt(boundPosition) != this) return;
            ExoPlayer acquired = playbackOwner.player(item.url);
            if (acquired == null) return;
            if (player != acquired) {
                detachLease();
                player = acquired;
                attachedToken = playbackOwner.token(item.url);
                communityViews.setForeground(true);
                String playbackUrl = item.url;
                communityViews.bind(playbackUrl, acquired, () -> !scrubbing && !searchCoverActive
                        && !interactionOverlayOpen() && ownsPlayback() && playerView.isShown(),
                        () -> deferUiApply(() -> {
                            if (player == acquired && item != null && playbackUrl.equals(item.url)) updateViewMetadata();
                        }));
            }
            playbackOwner.attach(item.url, playerView);
            syncPoster();
            syncMuteButtons();
        }

        void detachLease() {
            Trace.beginSection("zc.shittok.detach");
            try { detachHolderLease(); } finally { Trace.endSection(); }
        }

        private void detachHolderLease() {
            communityViews.unbind();
            stopLiveAmbient(false);
            endScrubPreview(false, false);
            cancelInteractionUi();
            pinch.reset();
            if (player != null) {
                if (uiPlayerListener != null) player.removeListener(uiPlayerListener);
                if (item != null) playbackOwner.detach(item.url, playerView);
                else playerView.setPlayer(null);
            }
            player = null;
            uiPlayerListener = null;
            attachedToken = -1;
            stream = null;
            poster.setVisibility(View.VISIBLE);
            syncLoading();
            root.removeCallbacks(progressTick);
        }

        private void maybeCompleteStartupHandoff() {
            if (!ChaosStartupHandoff.isWaiting() || player == null) return;
            if (!active || !hostResumed || boundPosition != selectedPosition) return;
            if (player.getPlaybackState() != Player.STATE_READY) return;
            ChaosStartupHandoff.markFirstChaosPlayerReady();
        }

        private boolean isBoundTo(String pageUrl, int position) {
            return item != null
                    && pageUrl != null
                    && pageUrl.equals(item.url)
                    && boundPosition == position;
        }

        private void noteResolutionRetry() {
            retryAttempted = true;
            lastFailureStage = "Stream resolution retry";
        }

        private void noteResolutionRetryIfNeeded(boolean retried) {
            if (!retried) return;
            retryAttempted = true;
            if (lastFailureStage.isEmpty()) lastFailureStage = "Stream resolution retry";
        }

        private CrazyShitRepository.StreamInfo diagnosticStream() {
            return stream != null ? stream : lastAttemptedStream;
        }

        private void putHeaderIfMissing(Map<String, String> headers, String name, String value) {
            if (headers == null || name == null || value == null || value.trim().isEmpty()) return;
            for (String key : headers.keySet()) {
                if (key != null && name.equalsIgnoreCase(key)) return;
            }
            headers.put(name, value);
        }

        private void openEromeGallery(
                NativeContentItem clip,
                String albumUrl,
                boolean seamless,
                String transitionToken
        ) {
            pinch.reset();
            String album = albumUrl == null || albumUrl.isEmpty()
                    ? ShitTokEromeGallery.albumUrl(clip) : albumUrl;
            if (clip == null || album.isEmpty()) return;
            if (galleryReturnWatch != null) resetCreatorSwipePreview();
            ShitTokSmartRanker.action(clip, ShitTokSmartRanker.Action.GALLERY);
            String returnToken = transitionToken == null ? "" : transitionToken.trim();
            if (returnToken.isEmpty()) {
                View sourceSurface = creatorSwipeSourceView();
                returnToken = ShitTokTransitionSnapshotStore.beginCapture(
                        activity,
                        sourceSurface == null ? root : sourceSurface,
                        playerView.getVideoSurfaceView()
                );
            }
            rememberSelectedPosition();
            pauseAndRecord();
            NativeContentItem albumItem = new NativeContentItem(
                    NativeContentItem.KIND_SERIES,
                    clip.title == null || clip.title.isEmpty() ? "Erome album" : clip.title,
                    album,
                    clip.imageUrl,
                    "",
                    clip.uploader,
                    "",
                    ""
            );
            Intent intent = NativeFeedBrowserActivity.createShowDetails(
                    activity, albumItem, NativeFeedBrowserActivity.SOURCE_EROME);
            if (!returnToken.isEmpty()) {
                intent.putExtra(
                        NativeFeedBrowserActivity.EXTRA_SHITTOK_RETURN_TRANSITION,
                        returnToken
                );
            }
            galleryReturnUrl = item.url;
            creatorGalleryHandoff = true;
            activity.startActivity(intent);
            if (seamless) activity.overridePendingTransition(0, 0);
        }

        private CreatorGallerySpec swipeGallerySpec() {
            if (creatorIdentity == null) return null;
            CreatorGallerySpec following = followingCreator(item);
            return following == null ? CreatorGallerySpec.from(creatorIdentity) : following;
        }

        private void rememberGalleryBounds(View source) {
            View surface = playerView.getVideoSurfaceView();
            capturedGalleryVideoBounds = capturedGalleryMediaBounds = null;
            if (source == null || surface == null) return;
            capturedGalleryWidth = source.getWidth();
            capturedGalleryHeight = source.getHeight();
            capturedGalleryVideoBounds = ShitTokTransitionSnapshotStore.relativeBounds(source, surface);
            capturedGalleryMediaBounds = ShitTokTransitionSnapshotStore.relativeBounds(source, mediaLayer);
        }

        private void openCreatorGallery(boolean seamless, String transitionToken) {
            pinch.reset();
            if (item == null) return;
            NativeContentItem identity = creatorIdentity;
            if (identity == null) return;
            if (galleryReturnWatch != null) resetCreatorSwipePreview();
            ShitTokSmartRanker.action(item, ShitTokSmartRanker.Action.GALLERY);
            String returnToken = transitionToken == null ? "" : transitionToken.trim();
            if (returnToken.isEmpty()) {
                View sourceSurface = creatorSwipeSourceView();
                rememberGalleryBounds(sourceSurface);
                returnToken = ShitTokTransitionSnapshotStore.beginCapture(
                        activity,
                        sourceSurface == null ? root : sourceSurface,
                        playerView.getVideoSurfaceView()
                );
            }
            if (!seamless && !returnToken.isEmpty()) installCreatorSwipeSourceSnapshot(returnToken);
            rememberSelectedPosition();
            pauseAndRecord();
            CreatorGallerySpec spec = swipeGallerySpec();
            String preparedSession = seamless && creatorSwipePreview != null && creatorSwipePreview.matches(spec)
                    ? creatorSwipePreview.sessionId() : "";
            Intent intent = NativeFeedBrowserActivity.createCreatorGallery(activity, spec,
                    preparedSession.isEmpty() ? CreatorGalleryPreloader.sessionId(activity, spec.sessionKey)
                            : preparedSession);
            galleryReturnUrl = item.url;
            creatorGalleryHandoff = true;
            if (!preparedSession.isEmpty())
                ShitTokTransitionSnapshotStore.keepGalleryArtwork(returnToken, creatorSwipePreview.prepared());
            if (!returnToken.isEmpty()) {
                intent.putExtra(
                        NativeFeedBrowserActivity.EXTRA_SHITTOK_RETURN_TRANSITION,
                        returnToken
                );
            }
            activity.startActivity(intent);
            if (seamless) activity.overridePendingTransition(0, 0);
        }

        private void showMoreMenu(View anchor) {
            share(item);
        }

        private void downloadCurrentVideo() {
            if (item == null) return;
            if (stream == null || stream.mediaUrl == null || stream.mediaUrl.isEmpty()) {
                VideoDownloadStore.downloadPage(activity, item);
                return;
            }
            String userAgent = "";
            String cookies = "";
            try {
                userAgent = WebSettings.getDefaultUserAgent(activity);
            } catch (Exception ignored) {
            }
            try {
                cookies = CookieManager.getInstance().getCookie(stream.mediaUrl);
                if ((cookies == null || cookies.isEmpty()) && stream.pageUrl != null) {
                    cookies = CookieManager.getInstance().getCookie(stream.pageUrl);
                }
            } catch (Exception ignored) {
            }
            VideoDownloadStore.downloadKnown(
                    activity,
                    item,
                    stream.mediaUrl,
                    userAgent,
                    cookies,
                    stream.requestReferer
            );
        }

        private void openCurrentDetails() {
            if (item == null) return;
            pauseAndRecord();
            host.openDetails(item);
        }

        private boolean ownsPlayback() {
            return !closed && active && hostResumed && !isPaging() && item != null
                    && boundPosition == selectedPosition && boundPosition >= 0
                    && boundPosition < items.size()
                    && item.url.equals(items.get(boundPosition).url)
                    && holderAt(boundPosition) == this;
        }

        private void toggleFocusPlayback() {
            if (player == null || item == null || !ownsPlayback()) return;
            boolean pause = !userPaused && player.getPlayWhenReady();
            userPaused = pause;
            playbackOwner.setUserPaused(item.url, pause);
            if (pause) {
                cancelPendingAutoAdvance();
            } else {
                everStarted = true;
                if (player.getPlaybackState() == Player.STATE_ENDED) player.seekTo(0L);
                playOwnedPlayer();
            }
        }

        private void playOwnedPlayer() {
            if (player == null) return;
            if (scrubbing) return;
            if (!ownsPlayback()) {
                silencePlayer(player);
                return;
            }
            pauseNonSelected(boundPosition);
            playbackSuspended = false;
            playbackOwner.permission(true, chaosMuted);
            playbackOwner.requestPlay(item.url);
        }

        void applyMuteState() {
            syncMuteButtons();
            playbackOwner.permission(active && hostResumed && !closed && !isPaging()
                    && !pendingCategoryActivation, chaosMuted);
            if (player != null && !ownsPlayback()) silencePlayer(player);
        }

        void handleCompletion(ExoPlayer completedPlayer) {
            if (searchCoverActive || player != completedPlayer || failurePending) return;
            if (!ownsPlayback()) {
                silencePlayer(completedPlayer);
                return;
            }
            if (completedPlayer.getPlaybackState() != Player.STATE_ENDED) return;
            if (item != null) ShitTokSmartRanker.completion(item.url, completedPlayer.getDuration());
            ShitTokAutoScrollPolicy.Completion decision = ShitTokAutoScrollPolicy.onCompleted(
                    active, hostResumed, boundPosition == selectedPosition, userPaused,
                    autoScrollEnabled && !fullscreenInputLocked() && !interactionOverlayOpen(), userPaging);
            if (decision == ShitTokAutoScrollPolicy.Completion.ADVANCE) {
                requestAutoAdvance(boundPosition);
            } else if (decision == ShitTokAutoScrollPolicy.Completion.LOOP) {
                completedPlayer.seekTo(0L);
                playOwnedPlayer();
            }
        }

        private void syncPausedChrome() {
            if (pinch.suppressesFeedChrome()) return;
            boolean show = !scrubbing && !landscapeFullscreen() && shouldShowPausedChrome(userPaused, clearDisplay);
            pausePlayOverlay.animate().cancel();
            if (show) {
                if (pausePlayOverlay.getVisibility() != View.VISIBLE && ZeroChillMotion.animationsEnabled(activity)) {
                    pausePlayOverlay.setAlpha(0f);
                    pausePlayOverlay.setVisibility(View.VISIBLE);
                    pausePlayOverlay.animate()
                            .alpha(.94f)
                            .setDuration(ZeroChillMotion.QUICK_MS)
                            .start();
                } else {
                    pausePlayOverlay.setVisibility(View.VISIBLE);
                    pausePlayOverlay.setAlpha(.94f);
                }
            } else {
                pausePlayOverlay.setVisibility(View.GONE);
            }
            syncProgressChrome(player == null ? 0L : player.getDuration());
            updateProgress();
            restartProgressTick();
        }

        private void hidePausedChrome() {
            if (pinch.suppressesFeedChrome()) return;
            pausePlayOverlay.animate().cancel();
            pausePlayOverlay.setVisibility(View.GONE);
            syncProgressChrome(player == null ? 0L : player.getDuration());
            restartProgressTick();
        }

        private void syncProgressChrome(long duration) {
            boolean landscape = landscapeFullscreen();
            if (landscape) {
                progressRow.animate().withEndAction(null).cancel();
                progressRow.setAlpha(1f);
                progressRow.setVisibility(View.VISIBLE);
                elapsedTime.setVisibility(View.VISIBLE);
                remainingTime.setVisibility(View.VISIBLE);
            }
            boolean interactive = landscape || scrubbing || shouldShowPausedChrome(userPaused, clearDisplay);
            boolean visible = !clearDisplay && !pinch.suppressesFeedChrome()
                    && (interactive || ShitTokInteractionPolicy.persistentProgress(duration));
            if (!landscape && visible && !Boolean.TRUE.equals(progressChromeVisible)) {
                progressRow.animate().withEndAction(null).cancel();
                progressRow.setVisibility(View.VISIBLE);
                if (ZeroChillMotion.animationsEnabled(activity) && !scrubbing) {
                    progressRow.setAlpha(0f);
                    progressRow.animate().alpha(1f).setDuration(ZeroChillMotion.QUICK_MS).start();
                } else progressRow.setAlpha(1f);
            } else if (!landscape && !visible && !Boolean.FALSE.equals(progressChromeVisible)) {
                progressRow.animate().withEndAction(null).cancel();
                if (ZeroChillMotion.animationsEnabled(activity)) {
                    progressRow.animate().alpha(0f).setDuration(ZeroChillMotion.QUICK_MS)
                            .withEndAction(() -> { if (!scrubbing) progressRow.setVisibility(View.INVISIBLE); })
                            .start();
                } else {
                    progressRow.setAlpha(0f);
                    progressRow.setVisibility(View.INVISIBLE);
                }
            }
            progressChromeVisible = visible;
            int timeVisibility = landscape ? View.VISIBLE : View.GONE;
            elapsedTime.setVisibility(timeVisibility);
            remainingTime.setVisibility(timeVisibility);
            boolean portraitProgress = !landscape;
            seekBar.style(portraitProgress, portraitProgress && scrubbing);
            if (progressInteractive == null || progressInteractive != interactive
                    || progressPortrait == null || progressPortrait != portraitProgress) {
                progressInteractive = interactive;
                progressPortrait = portraitProgress;
                // Touch bounds are independent of the painted line.
                int trackHeight = interactive ? 4 : 2;
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    seekBar.setMinHeight(dp(trackHeight));
                    seekBar.setMaxHeight(dp(trackHeight));
                }
                if (seekBar.getThumb() != null) seekBar.getThumb().mutate().setAlpha(interactive ? 255 : 0);
                seekBar.setAlpha(interactive ? 1f : .85f);
            }
        }

        private void restartProgressTick() {
            root.removeCallbacks(progressTick);
            if (active && hostResumed && boundPosition == selectedPosition && !clearDisplay
                    && !scrubbing && player != null && player.isPlaying()
                    && progressRow.getVisibility() == View.VISIBLE
                    && (!landscapeFullscreen() || controlsVisible)) root.postDelayed(progressTick, 250L);
        }

        void showControlsTemporarily() {
            showControls(true);
        }

        private void showControlsPersistent() {
            showControls(false);
        }

        private void applyViewportInset() {
            int bottom = portraitViewportBottomInset();
            if (root.getPaddingLeft() == 0 && root.getPaddingTop() == 0 &&
                    root.getPaddingRight() == 0 && root.getPaddingBottom() == bottom) {
                return;
            }
            root.setPadding(0, 0, 0, bottom);
        }

        private boolean portrait() {
            return activity.getResources().getConfiguration().orientation
                    != Configuration.ORIENTATION_LANDSCAPE;
        }

        private boolean landscapeFullscreen() {
            return landscapePlayerVisible();
        }

        private TextView progressTimeLabel(String tag, String initial) {
            TextView label = new TextView(activity);
            label.setTag(tag);
            label.setText(initial);
            label.setTextColor(Color.WHITE);
            label.setTextSize(12);
            AppearanceFont.body(label);
            label.setGravity(Gravity.CENTER);
            label.setMinWidth(dp(52));
            label.setVisibility(View.GONE);
            return label;
        }

        private int landscapeBottomInset() {
            return FullscreenPlayerStyle.bottomInset(root);
        }

        private void updateFullscreenPromptPosition() {
            if (root.getWidth() <= 0 || root.getHeight() <= 0 || videoAspectRatio <= 0f
                    || landscapeFullscreen()) return;
            FrameLayout.LayoutParams mediaParams = (FrameLayout.LayoutParams) mediaLayer.getLayoutParams();
            int usableHeight = root.getHeight() - root.getPaddingBottom();
            int playerInset = playerView.getLayoutParams() instanceof ViewGroup.MarginLayoutParams
                    ? ((ViewGroup.MarginLayoutParams) playerView.getLayoutParams()).bottomMargin : 0;
            int mediaHeight = usableHeight - mediaParams.topMargin - mediaParams.bottomMargin - playerInset;
            int fittedHeight = Math.min(mediaHeight, Math.round(root.getWidth() / videoAspectRatio));
            int videoBottom = mediaParams.topMargin + (mediaHeight + fittedHeight) / 2;
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) fullscreen.getLayoutParams();
            params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            int top = videoBottom + dp(8);
            if (params.topMargin != top || params.bottomMargin != 0) {
                params.topMargin = top;
                params.bottomMargin = 0;
                fullscreen.setLayoutParams(params);
            }
        }

        private void layoutPlaybackControls(boolean landscape) {
            androidx.core.view.WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(root);
            androidx.core.graphics.Insets safe = insets == null ? androidx.core.graphics.Insets.NONE
                    : insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()
                        | androidx.core.view.WindowInsetsCompat.Type.displayCutout()
                        | androidx.core.view.WindowInsetsCompat.Type.mandatorySystemGestures());
            int safeBottom = landscape ? Math.max(safe.bottom, landscapeBottomInset()) + dp(4) : 0;
            int left = landscape ? safe.left + dp(12) : dp(8);
            int right = landscape ? safe.right + dp(12) : dp(8);
            if (landscape) {
                layOutOverlayChild(landscapeHeader, left, safe.top + dp(4), right, 0);
                layOutOverlayChild(landscapeActions, left, 0, right, safeBottom);
            }
            FrameLayout target = landscape ? fullscreenOverlay : root;
            if (progressRow.getParent() != target) {
                detachChrome(progressRow);
                FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM);
                if (landscape) target.addView(progressRow, params);
                else target.addView(progressRow, root.indexOfChild(lower), params);
                progressChromeVisible = null;
            }
            layOutOverlayChild(progressRow, left, 0, right, landscape ? safeBottom + dp(48) : 0);
            FrameLayout.LayoutParams progress = (FrameLayout.LayoutParams) progressRow.getLayoutParams();
            int hitHeight = dp(landscape ? 48 : 56);
            if (progress.height != hitHeight) {
                progress.height = hitHeight;
                progressRow.setLayoutParams(progress);
            }
            elapsedTime.setVisibility(landscape ? View.VISIBLE : View.GONE);
            remainingTime.setVisibility(landscape ? View.VISIBLE : View.GONE);
            seekBar.setPadding(0, landscape ? 0 : dp(40), 0, 0);
            // True fullscreen keeps the landscape media edge-to-edge. Header, scrubber and
            // actions are overlays so none of them reduce the fitted video viewport.
            int reservedBottom = horizontalVideo ? dp(44) : 0;
            int blurExtension = !landscape && reservedBottom > 0
                    ? ShitTokAmbientSampling.portraitBlurExtensionToSeek(
                            reservedBottom,
                            progress.height > 0 ? progress.height : dp(48),
                            progress.bottomMargin,
                            seekBar.getPaddingTop(),
                            seekBar.getPaddingBottom(),
                            dp(2))
                    : 0;
            FrameLayout.LayoutParams media = (FrameLayout.LayoutParams) mediaLayer.getLayoutParams();
            media.topMargin = 0;
            media.bottomMargin = landscape ? 0 : Math.max(0, reservedBottom - blurExtension);
            mediaLayer.setLayoutParams(media);
            // The sharp player, poster and spinner stay in the old viewport.
            // Only the blur layers, which match the media layer, reach the seek track.
            insetPlaybackViewport(blurExtension);
            updateFullscreenPromptPosition();
        }

        private void layOutOverlayChild(View child, int left, int top, int right, int bottom) {
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) child.getLayoutParams();
            if (params.leftMargin == left && params.topMargin == top
                    && params.rightMargin == right && params.bottomMargin == bottom) return;
            params.setMargins(left, top, right, bottom);
            child.setLayoutParams(params);
        }

        private void insetPlaybackViewport(int inset) {
            insetBottom(playerView, inset);
            insetBottom(poster, inset);
            insetBottom(failure, inset);
            insetBottom(loading, inset);
            insetBottom(pausePlayOverlay, inset);
        }

        private static void insetBottom(View view, int inset) {
            if (!(view.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) view.getLayoutParams();
            if (params.bottomMargin == inset) return;
            params.bottomMargin = inset;
            view.setLayoutParams(params);
        }

        private void applyControlLayout() {
            boolean landscape = landscapeFullscreen();
            layoutPlaybackControls(landscape);
            fullscreenSurface.setVisibility(landscape ? View.VISIBLE : View.GONE);
            if (!landscape) {
                fullscreenOverlay.animate().withEndAction(null).cancel();
                fullscreenOverlay.setVisibility(View.GONE);
            }
            lower.setVisibility(landscape ? View.GONE : View.VISIBLE);
            creatorAvatarControl.setVisibility(!landscape && creatorIdentity != null
                    ? View.VISIBLE : View.GONE);
            fullscreen.setVisibility(!landscape && horizontalVideo
                    ? View.VISIBLE : View.GONE);
            landscapeTopScrim.setVisibility(landscape ? View.VISIBLE : View.GONE);
            landscapeBottomScrim.setVisibility(landscape ? View.VISIBLE : View.GONE);
            landscapeHeader.setVisibility(landscape ? View.VISIBLE : View.GONE);
            landscapeActions.setVisibility(landscape ? View.VISIBLE : View.GONE);
        }

        void syncOrientationChrome() {
            updateLiveAmbientSampling();
            if (pinch.suppressesFeedChrome()) return;
            updateAmbientBackdrop();
            applyViewportInset();
            boolean landscape = landscapeFullscreen();
            boolean entering = landscape && !landscapeControlsMounted;
            if (!landscape && landscapeControlsMounted) fullscreenGestures.cancel();
            landscapeControlsMounted = landscape;
            if (landscape) {
                if (boundPosition == selectedPosition) setFeedPagingEnabled(false);
                applyControlLayout();
                bindFullscreenCreator();
                pausePlayOverlay.setVisibility(View.GONE);
                if (entering) showFullscreenControls(true);
                else syncFullscreenPlayback();
                return;
            }
            if (clearDisplay) {
                applyClearDisplay(true);
                return;
            }
            showControls(false);
        }

        private void showControls(boolean autoHide) {
            if (pinch.suppressesFeedChrome()) return;
            if (landscapeFullscreen()) {
                showFullscreenControls(autoHide);
                return;
            }
            if (clearDisplay) {
                applyClearDisplay(true);
                return;
            }
            root.removeCallbacks(hideControlsRunnable);
            lower.animate().cancel();
            controlsVisible = true;
            resetEntranceOffsets();
            applyControlLayout();
            if (!scrubbing) {
                lower.setAlpha(1f);
                creatorAvatarControl.setAlpha(1f);
                fullscreen.setAlpha(1f);
            } else setScrubChrome(true);
            syncPausedChrome();
        }

        private void showFullscreenControls(boolean autoHide) {
            if (!landscapeFullscreen()) return;
            boolean reveal = fullscreenOverlay.getVisibility() != View.VISIBLE || !controlsVisible;
            controlsVisible = true;
            fullscreenOverlay.animate().withEndAction(null).cancel();
            fullscreenOverlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            fullscreenOverlay.setVisibility(View.VISIBLE);
            if (reveal && ZeroChillMotion.animationsEnabled(activity)) {
                fullscreenOverlay.setAlpha(0f);
                fullscreenOverlay.animate().alpha(1f).setDuration(FullscreenPlayerStyle.FADE_MS).start();
            } else {
                fullscreenOverlay.setAlpha(1f);
            }
            syncFullscreenPlayback();
            updateProgress();
            restartProgressTick();
            if (autoHide) armFullscreenAutoHide();
            else root.removeCallbacks(hideControlsRunnable);
        }

        private void hideFullscreenControls() {
            if (!landscapeFullscreen() || !controlsVisible || scrubbing || interactionOverlayOpen()) return;
            controlsVisible = false;
            root.removeCallbacks(hideControlsRunnable);
            root.removeCallbacks(progressTick);
            fullscreenOverlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            fullscreenOverlay.animate().withEndAction(null).cancel();
            if (ZeroChillMotion.animationsEnabled(activity)) {
                fullscreenOverlay.animate().alpha(0f).setDuration(FullscreenPlayerStyle.FADE_MS)
                        .withEndAction(() -> {
                            if (!controlsVisible) fullscreenOverlay.setVisibility(View.INVISIBLE);
                        }).start();
            } else {
                fullscreenOverlay.setAlpha(0f);
                fullscreenOverlay.setVisibility(View.INVISIBLE);
            }
        }

        private void armFullscreenAutoHide() {
            root.removeCallbacks(hideControlsRunnable);
            if (landscapeFullscreen() && controlsVisible && active && hostResumed && !scrubbing
                    && !interactionOverlayOpen() && player != null && player.isPlaying()) {
                root.postDelayed(hideControlsRunnable, 3_200L);
            }
        }

        private boolean canSeekFullscreen() {
            return player != null && ownsPlayback()
                    && player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                    && player.getDuration() > 0L;
        }

        private void syncFullscreenPlayback() {
            boolean playable = player != null && ownsPlayback();
            boolean playing = playable && player.getPlayWhenReady()
                    && player.getPlaybackState() != Player.STATE_ENDED;
            fullscreenPlayPause.setEnabled(playable);
            fullscreenPlayPause.setImageResource(playing ? R.drawable.ic_player_pause : R.drawable.ic_player_play);
            fullscreenPlayPause.setContentDescription(playing ? "Pause video" : "Play video");
            fullscreenSpeed.setEnabled(playable);
            String speed = fullscreenSpeedLabel(playable ? player.getPlaybackParameters().speed : 1f);
            fullscreenSpeed.setText(speed);
            fullscreenSpeed.setContentDescription("Playback speed " + speed);
        }

        private String fullscreenSpeedLabel(float speed) {
            return java.math.BigDecimal.valueOf((double) speed).stripTrailingZeros().toPlainString() + "×";
        }

        private void showFullscreenSpeedMenu() {
            if (player == null || !ownsPlayback() || !landscapeFullscreen() || interactionOverlayOpen()) return;
            ExoPlayer selected = player;
            float[] speeds = {.5f, .75f, 1f, 1.25f, 1.5f, 2f};
            String[] labels = new String[speeds.length];
            int checked = -1;
            for (int i = 0; i < speeds.length; i++) {
                labels[i] = fullscreenSpeedLabel(speeds[i]);
                if (speeds[i] == selected.getPlaybackParameters().speed) checked = i;
            }
            showFullscreenDialog(new ZeroChillDialog.Builder(activity)
                    .setTitle("Playback speed")
                    .setSingleChoiceItems(labels, checked, (dialog, index) -> {
                        if (landscapeFullscreen() && player == selected && ownsPlayback()) {
                            selected.setPlaybackSpeed(speeds[index]);
                            syncFullscreenPlayback();
                        }
                        dialog.dismiss();
                    }).create());
        }

        private void showFullscreenDialog(AlertDialog fullscreenDialog) {
            root.removeCallbacks(hideControlsRunnable);
            actionDialog = fullscreenDialog;
            actionDialog.setOnDismissListener(dialog -> {
                if (actionDialog == dialog) actionDialog = null;
                armFullscreenAutoHide();
            });
            actionDialog.show();
        }

        void applyClearDisplay(boolean clear) {
            if (clear) cancelInteractionUi();
            applyViewportInset();
            root.removeCallbacks(hideControlsRunnable);
            lower.animate().cancel();
            landscapeTopScrim.animate().cancel();
            landscapeBottomScrim.animate().cancel();
            landscapeHeader.animate().cancel();
            landscapeActions.animate().cancel();
            progressRow.animate().cancel();
            resetEntranceOffsets();
            progressChromeVisible = null;

            if (clear) {
                controlsVisible = false;
                lower.setAlpha(0f);
                creatorAvatarControl.setAlpha(0f);
                fullscreen.setAlpha(0f);
                landscapeTopScrim.setAlpha(0f);
                landscapeBottomScrim.setAlpha(0f);
                landscapeHeader.setAlpha(0f);
                landscapeActions.setAlpha(0f);
                progressRow.setAlpha(0f);
                lower.setVisibility(View.INVISIBLE);
                creatorAvatarControl.setVisibility(View.INVISIBLE);
                fullscreen.setVisibility(View.INVISIBLE);
                landscapeTopScrim.setVisibility(View.INVISIBLE);
                landscapeBottomScrim.setVisibility(View.INVISIBLE);
                landscapeHeader.setVisibility(View.INVISIBLE);
                landscapeActions.setVisibility(View.INVISIBLE);
                pausePlayOverlay.setVisibility(View.GONE);
                progressRow.setVisibility(View.INVISIBLE);
                progressChromeVisible = null;
                return;
            }

            controlsVisible = true;
            lower.setAlpha(1f);
            creatorAvatarControl.setAlpha(1f);
            fullscreen.setAlpha(1f);
            landscapeTopScrim.setAlpha(1f);
            landscapeBottomScrim.setAlpha(1f);
            landscapeHeader.setAlpha(1f);
            landscapeActions.setAlpha(1f);
            progressRow.setAlpha(1f);
            applyControlLayout();
            syncPausedChrome();
            if (!portrait() && player != null && player.isPlaying() && !scrubbing) {
                root.postDelayed(hideControlsRunnable, FullscreenPlayerStyle.HIDE_DELAY_MS);
            }
        }

        private void hideControlsNow() {
            if (landscapeFullscreen() && player != null && player.isPlaying()) hideFullscreenControls();
        }

        private void updateProgress() {
            if (player == null || scrubbing) return;
            long duration = player.getDuration();
            syncProgressChrome(duration);
            long position = Math.max(0L, player.getCurrentPosition());
            if (duration <= 0L) {
                seekBar.setEnabled(false);
                seekBar.setProgress(0);
                updateTimeLabels(0L, 0L);
                return;
            }
            seekBar.setEnabled(!landscapeFullscreen() || canSeekFullscreen());
            int progress = (int) Math.max(0L, Math.min(1000L, (position * 1000L) / duration));
            seekBar.setProgress(progress);
            updateTimeLabels(position, duration);
        }

        private void updateTimeLabels(long position, long duration) {
            long bounded = Math.max(0L, Math.min(position, duration));
            long second = bounded / 1000L, remainingSecond = duration > 0L ? duration / 1000L : -1L;
            if (displayedSecond == second && displayedRemainingSecond == remainingSecond) return;
            displayedSecond = second;
            displayedRemainingSecond = remainingSecond;
            elapsedTime.setText(formatPlaybackTime(bounded));
            remainingTime.setText(duration > 0L ? formatPlaybackTime(duration) : "–:––");
        }

        void showRetrying() {
            failurePending = false;
            maintenanceFailure = false;
            root.removeCallbacks(skipFailedClipRunnable);
            root.removeCallbacks(progressTick);
            syncLoading();
            failure.setText("Trying another link…");
            failure.setContentDescription("Playback failed. Trying another link.");
            failure.setVisibility(View.VISIBLE);
            poster.setVisibility(View.VISIBLE);
        }

        void showMaintenanceFailure() {
            maintenanceFailure = true;
            failurePending = true;
            if (categoryCover != null && !pendingCategoryActivation && this == holderAt(selectedPosition))
                clearCategoryCover();
            syncLoading();
            failure.setText(activity.getString(R.string.bunkr_maintenance_title) + "\n"
                    + activity.getString(R.string.bunkr_maintenance_message));
            failure.setContentDescription(failure.getText());
            failure.setVisibility(View.VISIBLE);
            poster.setVisibility(View.VISIBLE);
        }

        void showResolutionFailureAndSkip(boolean retried) {
            retryAttempted = retryAttempted || retried;
            lastFailureStage = "Stream resolution failed";
            lastPlaybackError = null;
            showFinalFailure();
        }

        void showPlayerFailureAndSkip(PlaybackException error, String stage) {
            lastPlaybackError = error;
            lastFailureStage = stage == null ? "Player error" : stage;
            showFinalFailure();
        }

        private void showFinalFailure() {
            if (item != null) PlaybackFailureHistory.record(PlaybackFailureHistory.Event.FEED_FINAL_FAILURE, item.url, diagnosticStream() == null ? null : diagnosticStream().mediaUrl, player, lastPlaybackError);
            RatingFeedbackPrompt.recordPlaybackError(activity);
            syncLoading();
            failurePending = true;
            if (categoryCover != null && !pendingCategoryActivation && this == holderAt(selectedPosition))
                clearCategoryCover();
            if (item != null) ShitTokSmartRanker.failed(item.url);
            syncLoading();
            if (item != null && boundPosition > selectedPosition) {
                unplayable.add(item.url);
                requestContinuity();
            }
            String failureMessage = fullscreenInputLocked() ? "Couldn't play this video"
                    : "Couldn't play this one\nMoving to the next video…";
            failure.setText(failureMessage);
            failure.setContentDescription(failureMessage);
            failure.setVisibility(View.VISIBLE);
            poster.setVisibility(View.VISIBLE);
            userPaused = false;
            hidePausedChrome();
            showControlsPersistent();
            root.removeCallbacks(skipFailedClipRunnable);
            root.removeCallbacks(progressTick);
            if (!fullscreenInputLocked()) root.postDelayed(skipFailedClipRunnable, FAILED_CLIP_SKIP_DELAY_MS);
        }

        void pauseAndRecord() {
            endScrubPreview(false, false);
            cancelInteractionUi();
            pinch.reset();
            ExoPlayer paused = player;
            if (item != null) ShitTokSmartRanker.playback(item.url, false);
            if (paused == null) return;
            // History reads/recording must never prevent the outgoing player from stopping.
            silencePlayer(paused);
            // Repeated ownership checks should not rescan history or restart chrome animations.
            if (playbackSuspended) return;
            playbackSuspended = true;
            if (item == null || isPaging()) return;
            hidePausedChrome();
            try {
                long position = Math.max(0L, player.getCurrentPosition());
                long duration = Math.max(0L, player.getDuration());
                if (everStarted || position > 1000L) {
                    PlaybackHistoryStore.record(
                            activity, item, position, duration, false, false);
                }
            } catch (Exception ignored) {
            }
        }

        void releasePlayer() {
            fullscreenGestures.cancel();
            root.removeCallbacks(hideControlsRunnable);
            root.removeCallbacks(skipFailedClipRunnable);
            root.removeCallbacks(progressTick);
            failurePending = false;
            detachLease();
        }

    }
}
