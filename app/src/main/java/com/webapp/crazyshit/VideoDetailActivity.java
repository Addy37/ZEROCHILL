package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.PlayerControlView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@UnstableApi
public class VideoDetailActivity extends Activity {
    public static final String EXTRA_VIEWS = "views";
    public static final String EXTRA_UPLOADER = "uploader";
    public static final String EXTRA_COMMENTS = "comments";
    public static final String EXTRA_REOPEN_DETAIL = "reopen_detail";
    public static final String EXTRA_RELATED_FEED_URL = "related_feed_url";
    public static final String EXTRA_SOURCE = "content_source";
    public static final String EXTRA_MEDIA_REFERER = "media_referer";
    public static final String EXTRA_POSTER_URL = "poster_url";
    public static final String EXTRA_SHOWS_ORIGIN = "shows_origin";
    public static final String EXTRA_SUPPRESS_RELATED = "suppress_related";
    public static final String EXTRA_LIBRARY_CONTEXT = "library_context_album";
    public static final String EXTRA_PLAYBACK_IDENT = "playback_ident";
    public static final String EXTRA_SHOWS_CONTINUE_RESUME = "shows_continue_resume";
    public static final String EXTRA_DEFERRED_SHOWS_RESOLVE = "deferred_shows_resolve";
    public static final String EXTRA_MANUAL_LANDSCAPE_FULLSCREEN =
            ShowsPlaybackOrientationPolicy.EXTRA_MANUAL_LANDSCAPE_FULLSCREEN;
    public static final String EXTRA_SOCIAL_ENTRY = "social_entry";
    public static final String EXTRA_SOCIAL_FOCUS_COMMENT_ID = "social_focus_comment_id";
    public static final String EXTRA_SOCIAL_AUTO_REPLY = "social_auto_reply";

    private static final String SITE = "https://crazyshit.com/";
    private static final int CONTROL_TIMEOUT_MS = 2500;
    private static final int RELATED_HISTORY_LIMIT = 24;
    private static final int RELATED_THUMBNAIL_WORKERS = 4;
    private static final long RELATED_SLIDE_OUT_MS = 105L;
    private static final long RELATED_SLIDE_IN_MS = 175L;
    private static final long SHOWS_IDENT_MIN_MS =
            ShowsPlaybackSplashView.FIRST_REVEAL_COMPLETE_MS + 50L;
    private static final String THUMB_UA =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final CrazyShitRepository repository = new CrazyShitRepository();
    private final EfuktRepository efuktRepository = new EfuktRepository();
    private final BunkrRepository bunkrRepository = new BunkrRepository();
    private final BaddieHubRepository baddieHubRepository = new BaddieHubRepository();
    private final XMegaDriveRepository xMegaDriveRepository = new XMegaDriveRepository();
    private final WebVideoSourceRepository webVideoSourceRepository = new WebVideoSourceRepository();
    private final Map<String, ImageView> relatedImages = new LinkedHashMap<>();
    private final Map<String, String> resolvedRelatedThumbnails = new LinkedHashMap<>();
    private final Set<String> requestedRelatedThumbnails = new HashSet<>();
    private final ArrayDeque<VideoHistoryEntry> relatedHistory = new ArrayDeque<>();

    private FrameLayout root;
    private LinearLayout shell;
    private SwipeMinimizeFrameLayout playerContainer;
    private Map<String, PlaybackHistoryStore.Item> artworkHistory = java.util.Collections.emptyMap();
    private PlayerView playerView;
    private PlayerEffects effects;
    private androidx.media3.datasource.DataSource.Factory previewSource;
    private long openingAccount;
    private PlayerControlView fullscreenOverlay;
    private ShowsFullscreenControls fullscreenControls;
    private FullscreenVideoGestures fullscreenGestures;
    private boolean fullscreenChromeActive;
    private ScrollView detailsScroll;
    private LinearLayout detailsColumn;
    private LinearLayout relatedContainer;
    private TextView relatedTitle;
    private LinearLayout onlyFapCreatorRow;
    private NativeContentItem onlyFapContent;
    private NativeContentItem onlyFapCreator;
    private String onlyFapSession = "";
    private TextView titleView;
    private TextView metaView;
    private TextView playerTitleView;
    private TextView videoLikeButton;
    private TextView commentButton;
    private TextView watchLaterButton;
    private final PlayerSaveMenu saveMenu = new PlayerSaveMenu();
    private ImageButton portraitFullscreenButton;
    private ProgressBar loading;
    private ImageView startupPoster;
    private ProgressBar startupPosterLoading;
    private TextView showsRetry;
    private String startupPosterPage;
    private String startupPosterModel;
    private final Runnable dismissAfterHandoff = this::dismissStartupPoster;
    private final Map<ImageView, NativeContentItem> showsThumbnails = new LinkedHashMap<>();
    private final android.graphics.Rect thumbnailBounds = new android.graphics.Rect();
    private FrameLayout showsLaunchCurtain;
    private ShowsPlaybackSplashView showsLaunchLoader;
    private SeekBar portraitSeekBar;
    private Player player;
    private org.videolan.libvlc.util.VLCVideoLayout legacyVideoLayout;
    private RenderedThumbnailResolver[] thumbnailResolvers;
    private OnBackInvokedCallback backCallback;
    private FrameLayout relatedBackPreviewLayer;
    private ImageView relatedBackPreviewImage;
    private VideoHistoryEntry relatedBackPreviewEntry;
    private float relatedBackDirection = 1f;

    private String mediaUrl;
    private String pageUrl;
    private final ForegroundVideoViews communityViews = new ForegroundVideoViews(this);
    private String title;
    private String views;
    private String uploader;
    private String comments;
    private String userAgent;
    private String cookies;
    private String relatedFeedUrl;
    private String source;
    private String mediaReferer;
    private String posterUrl;
    private boolean showsOrigin;
    private boolean suppressRelated;
    private boolean libraryContext;
    private String libraryAlbumUrl = "";
    private boolean libraryAlbumOpen;
    private boolean resumeLibraryContext;
    private boolean resumeLibraryPlaying;
    private boolean deferredShowsResolve;
    private int deferredShowsResolveGeneration;
    private boolean manualLandscapeFullscreen;
    private boolean playbackIdent;
    private boolean socialEntry;
    private String socialFocusCommentId;
    private boolean socialAutoReply;
    private boolean socialCommentsOpened;
    private InlineCommentsDialog activeComments;
    private boolean socialNavigationPendingReturn;
    private boolean socialReturnPlayWhenReady;
    private String videoLikeOwner;
    private String commentCountOwner;
    interface VideoLikeLoader {
        void load(android.content.Context context, String page,
                ZeroChillSocialRepository.Callback<ZeroChillSocialRepository.VideoLikeState> callback);
    }
    private VideoLikeLoader videoLikeLoader = ZeroChillSocialRepository::videoLikeState;
    private String pendingVideoLikeUrl = "";
    private boolean videoLiked;
    private int videoLikeCount;
    private String videoLikePageUrl = "";
    private int videoLikeRequestGeneration;
    private int commentCount;
    private String commentCountPageUrl = "";
    private int commentCountRequestGeneration;
    private final PlaybackRecovery playbackRecovery = new PlaybackRecovery();
    private String legacyBunkrOpenedUrl = "";
    private boolean recoveryResumed;
    private long requestedStartPosition;
    private int resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT;
    private boolean failureShown;
    private boolean minimizing;
    private boolean entrancePlayed;
    private boolean startupPosterDismissed;
    private boolean relatedTransitionRunning;
    private boolean portraitVideo;
    private boolean portraitFullscreen;
    private boolean rotatableFullscreen;
    private boolean sensorFullscreen;
    private boolean videoSizeKnown;
    private SensorMediaOrientationListener orientationListener;
    private int thumbnailResolverCursor;
    private volatile int relatedLoadGeneration;
    private int relatedPlayGeneration;
    private boolean portraitSeekScrubbing;
    private Boolean showsPortraitOrientation;
    private boolean showsFirstFrameRendered;
    private boolean showsOrientationSettled;
    private boolean showsCurtainDismissScheduled;
    private int showsTargetOrientation = Configuration.ORIENTATION_UNDEFINED;
    private long showsIdentStartedAt;
    private long lastShowsFramePositionMs = -1L;
    private ShowsWatchSession showsSession;
    private boolean showsAlbumLoading;
    private boolean showsAlbumLoadFailed;
    private int showsAlbumEmptyPages;
    private LinearLayout showsLandscapeRail;
    private HorizontalScrollView showsRailScroll;
    private LinearLayout showsLandscapeActions;
    private ShowsLandscapeMotion showsLandscapeMotion;
    private FrameLayout showsNextOverlay;
    private TextView showsNextText;
    private TextView showsNextTitle;
    private TextView showsLandscapeLike;
    private TextView showsLandscapeSave;
    private ImageView showsNextImage;
    private NativeContentItem showsCountdownItem;
    private org.json.JSONObject showsCountdownQueued;
    private long showsCountdownDeadline;
    private long showsCountdownRemainingMs;
    private boolean showsCompleted;
    private boolean showsCountdownCancelled;
    private boolean showsSavedOnExit;
    private boolean showsExitSavePending;
    private boolean showsFallbackRequested;
    private boolean showsResumeAfterStop;
    private final Set<String> showsVisited = new HashSet<>();
    private boolean showsRestorePaused;
    private float showsRestoreVolume = 1f;
    private float showsRestoreSpeed = 1f;
    private int showsRestoreScrollY;
    private int showsRestoreRailX;
    private final Runnable showsCountdownTick = new Runnable() {
        @Override public void run() {
            if (showsNextOverlay == null || showsCountdownItem == null || !recoveryResumed) return;
            if (saveMenu.isOpen()) {
                showsNextOverlay.postDelayed(this, 250L);
                return;
            }
            long remaining = Math.max(0L, showsCountdownDeadline - SystemClock.uptimeMillis());
            showsNextText.setText(getString(R.string.shows_watch_countdown,
                    Math.max(1L, (remaining + 999L) / 1000L)));
            if (remaining == 0L) {
                NativeContentItem next = showsCountdownItem;
                org.json.JSONObject queued = showsCountdownQueued;
                cancelShowsCountdown();
                if (queued != null) playRelated(next, queued);
                else dispatchShowsSelection(next);
            } else showsNextOverlay.postDelayed(this, Math.min(250L, remaining));
        }
    };

    private final Runnable portraitProgressTicker = new Runnable() {
        @Override
        public void run() {
            updatePortraitProgress();
            if (portraitSeekBar != null) {
                portraitSeekBar.postDelayed(this, 350L);
            }
        }
    };
    private final Runnable hidePortraitSeekBar = () -> {
        if (portraitSeekBar == null || portraitSeekScrubbing || !canShowPortraitSeekBar()) return;
        portraitSeekBar.animate()
                .alpha(0f)
                .setDuration(180L)
                .withEndAction(() -> {
                    if (portraitSeekBar != null && portraitSeekBar.getAlpha() == 0f) {
                        portraitSeekBar.setVisibility(View.INVISIBLE);
                    }
                })
                .start();
    };

    private static final class VideoHistoryEntry {
        final String mediaUrl;
        final String pageUrl;
        final String title;
        final String views;
        final String uploader;
        final String comments;
        final String userAgent;
        final String cookies;
        final String mediaReferer;
        final String posterUrl;
        final long positionMs;
        final Bitmap previewBitmap;
        final NativeContentItem content;
        final String source;
        final String relatedFeedUrl;

        VideoHistoryEntry(
                String mediaUrl,
                String pageUrl,
                String title,
                String views,
                String uploader,
                String comments,
                String userAgent,
                String cookies,
                String mediaReferer,
                String posterUrl,
                long positionMs,
                Bitmap previewBitmap, NativeContentItem content, String source, String relatedFeedUrl
        ) {
            this.mediaUrl = mediaUrl;
            this.pageUrl = pageUrl;
            this.title = title;
            this.views = views;
            this.uploader = uploader;
            this.comments = comments;
            this.userAgent = userAgent;
            this.cookies = cookies;
            this.mediaReferer = mediaReferer;
            this.posterUrl = posterUrl;
            this.positionMs = positionMs;
            this.previewBitmap = previewBitmap;
            this.content = content;
            this.source = source;
            this.relatedFeedUrl = relatedFeedUrl;
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        openingAccount = ZeroChillSessionStore.accountEpoch();
        showsRestoreSpeed = DockPlayback.speed(getIntent());
        showsRestoreVolume = DockPlayback.volume(getIntent());

        mediaUrl = getIntent().getStringExtra(PlayerActivity.EXTRA_MEDIA_URL);
        pageUrl = getIntent().getStringExtra(PlayerActivity.EXTRA_PAGE_URL);
        title = clean(getIntent().getStringExtra(PlayerActivity.EXTRA_TITLE));
        views = clean(getIntent().getStringExtra(EXTRA_VIEWS));
        uploader = clean(getIntent().getStringExtra(EXTRA_UPLOADER));
        comments = clean(getIntent().getStringExtra(EXTRA_COMMENTS));
        userAgent = clean(getIntent().getStringExtra(PlayerActivity.EXTRA_USER_AGENT));
        cookies = clean(getIntent().getStringExtra(PlayerActivity.EXTRA_COOKIES));
        relatedFeedUrl = clean(getIntent().getStringExtra(EXTRA_RELATED_FEED_URL));
        source = clean(getIntent().getStringExtra(EXTRA_SOURCE));
        mediaReferer = clean(getIntent().getStringExtra(EXTRA_MEDIA_REFERER));
        posterUrl = clean(getIntent().getStringExtra(EXTRA_POSTER_URL));
        showsOrigin = getIntent().getBooleanExtra(EXTRA_SHOWS_ORIGIN, false);
        suppressRelated = !showsOrigin && getIntent().getBooleanExtra(EXTRA_SUPPRESS_RELATED, false);
        libraryContext = getIntent().getBooleanExtra(EXTRA_LIBRARY_CONTEXT, false);
        libraryAlbumUrl = libraryContext ? relatedFeedUrl : "";
        deferredShowsResolve = showsOrigin &&
                getIntent().getBooleanExtra(EXTRA_DEFERRED_SHOWS_RESOLVE, false);
        showsSession = showsOrigin ? ShowsWatchSession.from(getIntent()) : null;
        onlyFapContent = OnlyFapVideoMetadata.fromIntent(getIntent(), pageUrl);
        manualLandscapeFullscreen = getIntent().getBooleanExtra(
                EXTRA_MANUAL_LANDSCAPE_FULLSCREEN,
                false
        );
        playbackIdent = !showsOrigin && getIntent().getBooleanExtra(EXTRA_PLAYBACK_IDENT, false);
        socialEntry = getIntent().getBooleanExtra(EXTRA_SOCIAL_ENTRY, false);
        socialFocusCommentId = clean(getIntent().getStringExtra(EXTRA_SOCIAL_FOCUS_COMMENT_ID));
        socialAutoReply = getIntent().getBooleanExtra(EXTRA_SOCIAL_AUTO_REPLY, false);
        socialCommentsOpened = state != null && state.getBoolean("social_comments_opened", false)
                && !state.getBoolean("social_comments_visible", false);
        requestedStartPosition = getIntent().getLongExtra(PlayerActivity.EXTRA_START_POSITION, -1L);
        if (showsOrigin && state != null) {
            restoreShowsState(state);
        }
        if (mediaUrl != null && !mediaUrl.trim().isEmpty()) {
            deferredShowsResolve = false;
        }
        if (state != null) legacyBunkrOpenedUrl = clean(state.getString("legacy_bunkr_opened_url"));

        if ((mediaUrl == null || mediaUrl.trim().isEmpty()) && !deferredShowsResolve) {
            finish();
            return;
        }
        if (title.isEmpty()) title = "Video";
        if (pageUrl == null) pageUrl = "";
        if (mediaReferer.isEmpty()) mediaReferer = pageUrl;
        if (showsOrigin) showsVisited.add(pageUrl);

        getWindow().setStatusBarColor(Color.rgb(13, 13, 15));
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (showsOrigin) PhoneOrientationPolicy.enterShowsPlayback(this);
        else PhoneOrientationPolicy.applyBrowsingOrientation(this);
        orientationListener = new SensorMediaOrientationListener(this, this::onPhysicalOrientation);

        buildUi();
        if (deferredShowsResolve) showStartupPoster();
        else buildPlayer(requestedStartPosition);
        if (!showsOrigin) {
            thumbnailResolvers = new RenderedThumbnailResolver[RELATED_THUMBNAIL_WORKERS];
            for (int i = 0; i < thumbnailResolvers.length; i++) {
                thumbnailResolvers[i] = new RenderedThumbnailResolver(this, this::onThumbnailResolved);
            }
        }
        configureBackHandling();
        applyOrientation(getResources().getConfiguration().orientation);
        if (showsOrigin) {
            renderShowsRelated();
            root.post(() -> {
                if (detailsScroll != null) detailsScroll.scrollTo(0, showsRestoreScrollY);
                if (showsRailScroll != null) showsRailScroll.scrollTo(showsRestoreRailX, 0);
            });
        } else if (suppressRelated && !libraryContext) {
            if (relatedTitle != null) relatedTitle.setVisibility(View.GONE);
            if (relatedContainer != null) relatedContainer.setVisibility(View.GONE);
            if (onlyFapCreatorRow != null) onlyFapCreatorRow.setVisibility(View.GONE);
        } else loadRelated();
        if (!deferredShowsResolve && showsOrigin && showsSession.related(pageUrl).isEmpty() &&
                !"content".equalsIgnoreCase(Uri.parse(mediaUrl).getScheme()) &&
                !"file".equalsIgnoreCase(Uri.parse(mediaUrl).getScheme())) loadRelated();
        if (ShowsWatchLaunch.isScoped(this)) {
            root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    root.getViewTreeObserver().removeOnPreDrawListener(this);
                    playEntranceOnce();
                    return true;
                }
            });
        } else root.post(this::playEntranceOnce);
        if (deferredShowsResolve) resolveDeferredShowsPlayback();
        if (socialEntry && !socialCommentsOpened) {
            socialCommentsOpened = true;
            root.post(() -> {
                if (!isFinishing() && !isDestroyed() && supportsComments()) openComments();
            });
        }
    }

    private void buildUi() {
        root = new FrameLayout(this);
        boolean motionHost = ShowsWatchLaunch.isScoped(this);
        root.setBackgroundColor(motionHost ? Color.TRANSPARENT : Color.BLACK);
        if (motionHost) {
            root.setClipChildren(false);
            root.setClipToPadding(false);
        }

        shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(motionHost ? Color.TRANSPARENT :
                (oledEnabled() ? Color.BLACK : Color.rgb(13, 13, 15)));
        if (motionHost) {
            shell.setClipChildren(false);
            shell.setClipToPadding(false);
        }
        shell.setOnApplyWindowInsetsListener((view, insets) -> {
            if (portraitFullscreen ||
                    getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
                view.setPadding(0, 0, 0, 0);
                return insets;
            }
            int left;
            int top;
            int right;
            int bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                );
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
            return insets;
        });
        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));

        playerContainer = new SwipeMinimizeFrameLayout(this);
        playerContainer.setBackgroundColor(Color.BLACK);
        playerContainer.setPivotY(0f);
        playerContainer.setListener(new SwipeMinimizeFrameLayout.Listener() {
            @Override
            public void onDrag(float distancePx, float progress) {
                if (minimizing) return;
                hideVideoControls();
                playerContainer.setPivotX(playerContainer.getWidth() / 2f);

                float scale = 1f - (0.08f * progress);
                float shift = Math.min(dp(38), distancePx * 0.22f);
                playerContainer.setScaleX(scale);
                playerContainer.setScaleY(scale);
                playerContainer.setTranslationY(shift);
                playerContainer.setAlpha(1f);

                if (detailsScroll != null) {
                    detailsScroll.setAlpha(1f - (0.42f * progress));
                    detailsScroll.setTranslationY(Math.min(dp(12), distancePx * 0.04f));
                }
            }

            @Override
            public void onRelease(boolean minimize, float distancePx) {
                if (minimizing) return;
                if (minimize) finishSwipeMinimize();
                else restoreFromSwipe();
            }
        });
        shell.addView(playerContainer, new LinearLayout.LayoutParams(-1, portraitPlayerHeight()));

        playerView = (PlayerView) getLayoutInflater().inflate(
                R.layout.view_polished_video_player_texture,
                playerContainer,
                false
        );
        playerView.setBackgroundColor(Color.BLACK);
        playerView.setUseController(true);
        playerView.setControllerAutoShow(false);
        playerView.setControllerHideOnTouch(true);
        playerView.setControllerShowTimeoutMs(CONTROL_TIMEOUT_MS);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        playerView.setResizeMode(resizeMode);
        playerContainer.addView(playerView, new FrameLayout.LayoutParams(-1, -1));


        startupPoster = new ImageView(this);
        startupPoster.setBackgroundColor(Color.BLACK);
        startupPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (motionHost && ShowsWatchLaunch.artwork(getIntent()) != null) {
            startupPoster.setImageBitmap(ShowsWatchLaunch.artwork(getIntent()));
            startupPosterPage = getIntent().getStringExtra(PlayerActivity.EXTRA_PAGE_URL);
            startupPosterModel = posterUrl;
        }
        startupPoster.setClickable(false);
        playerContainer.addView(startupPoster, new FrameLayout.LayoutParams(-1, -1));

        startupPosterLoading = new ZeroChillProgressBar(this);
        startupPosterLoading.setClickable(false);
        if (startupPosterLoading.getIndeterminateDrawable() != null) {
            startupPosterLoading.getIndeterminateDrawable().setTint(AppearanceTheme.accent(this));
        }
        FrameLayout.LayoutParams startupLoadingParams =
                new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER);
        playerContainer.addView(startupPosterLoading, startupLoadingParams);

        if (showsOrigin) {
            showsRetry = new TextView(this);
            showsRetry.setText(R.string.shows_retry_video);
            showsRetry.setTextColor(AppearanceTheme.primaryText(this));
            showsRetry.setTextSize(15);
            showsRetry.setGravity(Gravity.CENTER);
            showsRetry.setMinHeight(dp(48));
            showsRetry.setPadding(dp(16), dp(10), dp(16), dp(10));
            showsRetry.setBackground(ZeroChillUi.rounded(this, AppearanceTheme.surface(this),
                    AppearanceTheme.accent(this), R.dimen.zc_radius_medium));
            showsRetry.setVisibility(View.GONE);
            showsRetry.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            showsRetry.setOnClickListener(v -> resolveDeferredShowsPlayback());
            ZeroChillMotion.installPressFeedback(showsRetry);
            playerContainer.addView(showsRetry, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

            showsNextOverlay = new FrameLayout(this);
            showsNextOverlay.setBackground(ZeroChillUi.rounded(this, AppearanceTheme.surface(this),
                    AppearanceTheme.outline(this), R.dimen.zc_radius_large));
            showsNextOverlay.setVisibility(View.GONE);
            showsNextOverlay.setClickable(true);
            LinearLayout nextContent = new LinearLayout(this);
            nextContent.setOrientation(LinearLayout.VERTICAL);
            nextContent.setPadding(dp(12), dp(12), dp(12), 0);
            LinearLayout preview = new LinearLayout(this);
            preview.setGravity(Gravity.CENTER_VERTICAL);
            nextContent.addView(preview, new LinearLayout.LayoutParams(-1, -2));
            showsNextImage = new ImageView(this);
            showsNextImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
            showsNextImage.setBackground(BrowseUi.rounded(this, AppearanceTheme.raised(this), 8));
            showsNextImage.setClipToOutline(true);
            preview.addView(showsNextImage, new LinearLayout.LayoutParams(dp(104), dp(59)));
            LinearLayout copy = new LinearLayout(this);
            copy.setOrientation(LinearLayout.VERTICAL);
            copy.setPadding(dp(12), 0, 0, 0);
            preview.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView nextLabel = new TextView(this);
            nextLabel.setText(R.string.shows_watch_up_next);
            nextLabel.setTextColor(AppearanceTheme.accent(this));
            nextLabel.setTextSize(12);
            nextLabel.setTypeface(null, android.graphics.Typeface.BOLD);
            copy.addView(nextLabel);
            showsNextTitle = new TextView(this);
            showsNextTitle.setTextColor(Color.WHITE);
            showsNextTitle.setTextSize(14);
            showsNextTitle.setMaxLines(2);
            showsNextTitle.setEllipsize(TextUtils.TruncateAt.END);
            copy.addView(showsNextTitle);
            LinearLayout countdownActions = new LinearLayout(this);
            countdownActions.setGravity(Gravity.CENTER_VERTICAL);
            countdownActions.setMinimumHeight(dp(48));
            nextContent.addView(countdownActions, new LinearLayout.LayoutParams(-1, -2));
            showsNextText = new TextView(this);
            showsNextText.setTextColor(Color.WHITE);
            showsNextText.setTextSize(14);
            countdownActions.addView(showsNextText, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView cancelNext = new TextView(this);
            cancelNext.setText(android.R.string.cancel);
            cancelNext.setTextColor(AppearanceTheme.accent(this));
            cancelNext.setTextSize(14);
            cancelNext.setGravity(Gravity.CENTER);
            cancelNext.setMinHeight(dp(48));
            cancelNext.setTypeface(null, android.graphics.Typeface.BOLD);
            cancelNext.setPadding(dp(10), dp(6), dp(12), dp(6));
            ZeroChillMotion.installPressFeedback(cancelNext);
            cancelNext.setOnClickListener(v -> {
                org.json.JSONObject queued = showsCountdownQueued;
                showsCountdownCancelled = true;
                cancelShowsCountdown();
                if (queued != null) clearShowsNext(this, queued.toString());
            });
            countdownActions.addView(cancelNext, new LinearLayout.LayoutParams(-2, -2));
            showsNextOverlay.addView(nextContent, new FrameLayout.LayoutParams(-1, -2));
            showsNextOverlay.setOnClickListener(v -> {
                NativeContentItem next = showsCountdownItem;
                org.json.JSONObject queued = showsCountdownQueued;
                cancelShowsCountdown();
                if (next != null) {
                    if (queued != null) playRelated(next, queued);
                    else dispatchShowsSelection(next);
                }
            });
            FrameLayout.LayoutParams nextParams = new FrameLayout.LayoutParams(
                    Math.min(dp(480), getResources().getDisplayMetrics().widthPixels - dp(32)),
                    -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            nextParams.bottomMargin = dp(12);
            playerContainer.addView(showsNextOverlay, nextParams);
        }

        fullscreenOverlay = (PlayerControlView) getLayoutInflater().inflate(
                R.layout.view_shows_fullscreen_overlay, playerContainer, false);
        playerContainer.addView(fullscreenOverlay, new FrameLayout.LayoutParams(-1, -1));
        if (showsOrigin) {
            showsLandscapeActions = new LinearLayout(this);
            showsLandscapeActions.setOrientation(LinearLayout.VERTICAL);
            showsLandscapeActions.setBackground(CinemaChrome.glass(this, 24, false));
            showsLandscapeActions.setVisibility(View.GONE);
            showsLandscapeLike = actionIconButton(R.drawable.ic_action_heart_outline,
                    this::toggleVideoLike, "Like this video");
            showsLandscapeActions.addView(showsLandscapeLike, new LinearLayout.LayoutParams(dp(48), dp(48)));
            showsLandscapeActions.addView(actionIconButton(R.drawable.ic_action_comments,
                    this::openComments, "Open comments"), new LinearLayout.LayoutParams(dp(48), dp(48)));
            showsLandscapeSave = actionIconButton(R.drawable.ic_action_save_outline,
                    this::showSaveOptions, "Save options");
            showsLandscapeActions.addView(showsLandscapeSave, new LinearLayout.LayoutParams(dp(48), dp(48)));
            showsLandscapeActions.addView(actionIconButton(R.drawable.ic_action_share,
                    this::sharePage, "Share video"), new LinearLayout.LayoutParams(dp(48), dp(48)));
            for (int i = 0; i < showsLandscapeActions.getChildCount(); i++) {
                TextView icon = (TextView) showsLandscapeActions.getChildAt(i);
                icon.setTextSize(0);
                icon.setCompoundDrawablePadding(0);
            }
            FrameLayout.LayoutParams actionsParams = new FrameLayout.LayoutParams(
                    dp(48), -2, Gravity.END | Gravity.CENTER_VERTICAL);
            actionsParams.rightMargin = dp(20);
            playerContainer.addView(showsLandscapeActions, actionsParams);
        }
        if (showsNextOverlay != null) showsNextOverlay.bringToFront();
        fullscreenControls = new ShowsFullscreenControls(fullscreenOverlay);
        if (showsOrigin) fullscreenControls.styleForShows();
        fullscreenControls.installCinema(this::minimizeFromMenu);
        fullscreenControls.suspend(true);
        fullscreenOverlay.setVisibility(View.GONE);
        ((TextView) fullscreenOverlay.findViewById(R.id.player_title)).setText(title);
        fullscreenOverlay.findViewById(R.id.player_back).setOnClickListener(v -> { haptic(v); handleBack(); });
        fullscreenOverlay.findViewById(R.id.player_menu).setOnClickListener(v -> { haptic(v); showPlayerMenu(); });
        fullscreenOverlay.findViewById(R.id.shows_save).setOnClickListener(v -> {
            haptic(v); showSaveOptions(); fullscreenControls.show();
        });
        fullscreenOverlay.findViewById(R.id.shows_download).setOnClickListener(v -> {
            haptic(v); downloadCurrentVideo(); fullscreenControls.show();
        });
        fullscreenOverlay.findViewById(R.id.shows_share).setOnClickListener(v -> { haptic(v); sharePage(); });
        fullscreenOverlay.findViewById(R.id.shows_like).setOnClickListener(v -> {
            haptic(v); toggleVideoLike(); fullscreenControls.show();
        });
        fullscreenOverlay.findViewById(R.id.shows_fullscreen_toggle).setOnClickListener(v -> {
            haptic(v); setRotatableFullscreen(!rotatableFullscreen);
        });
        fullscreenGestures = new FullscreenVideoGestures(
                playerView, () -> player, () -> {
                    if (fullscreenChromeActive) fullscreenControls.onVideoTap();
                    else playerView.performClick();
                }, () -> !minimizing, showsOrigin, () -> {});
        playerView.setOnTouchListener(fullscreenGestures);

        View playerBack = playerView.findViewById(R.id.player_back);
        playerTitleView = playerView.findViewById(R.id.player_title);
        portraitFullscreenButton = playerView.findViewById(R.id.player_portrait_fullscreen);
        View playerMenu = playerView.findViewById(R.id.player_menu);
        playerTitleView.setText(title);
        CinemaChrome.install(playerView, false, this::minimizeFromMenu);
        // Expose these only after a supported source has been bound.
        playerView.findViewById(R.id.player_dock).setVisibility(View.GONE);
        fullscreenOverlay.findViewById(R.id.shows_minimize).setVisibility(View.GONE);
        effects = new PlayerEffects(playerContainer, playerView, fullscreenOverlay);
        playerBack.setOnClickListener(v -> {
            haptic(v);
            handleBack();
        });
        playerMenu.setOnClickListener(v -> {
            haptic(v);
            showPlayerMenu();
        });
        portraitFullscreenButton.setOnClickListener(v -> {
            haptic(v);
            boolean portraitOrientation = getResources().getConfiguration().orientation
                    != Configuration.ORIENTATION_LANDSCAPE;
            if (portraitVideo && portraitOrientation) {
                setPortraitFullscreen(!portraitFullscreen);
            } else {
                setRotatableFullscreen(!rotatableFullscreen);
            }
        });
        updatePortraitFullscreenButton();
        applyPlayerChrome(getResources().getConfiguration().orientation);
        hideVideoControls();

        detailsScroll = new ScrollView(this);
        detailsScroll.setFillViewport(true);
        applyDetailsBackground();
        shell.addView(detailsScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        detailsColumn = new LinearLayout(this);
        detailsColumn.setOrientation(LinearLayout.VERTICAL);
        detailsColumn.setPadding(dp(showsOrigin ? 18 : 16), dp(showsOrigin ? 18 : 15),
                dp(showsOrigin ? 18 : 16), dp(30));
        detailsScroll.addView(detailsColumn, new ScrollView.LayoutParams(-1, -2));

        titleView = new TextView(this);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(22);
        titleView.setLetterSpacing(-.025f);
        titleView.setIncludeFontPadding(false);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        titleView.setLineSpacing(0f, 1.08f);
        detailsColumn.addView(titleView, new LinearLayout.LayoutParams(-1, -2));

        metaView = new TextView(this);
        metaView.setTextColor(showsOrigin ? AppearanceTheme.secondaryText(this) : Color.rgb(165, 165, 174));
        metaView.setTextSize(13);
        metaView.setPadding(0, dp(6), 0, dp(9));
        detailsColumn.addView(metaView, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        actions.setPadding(dp(3), dp(5), dp(3), dp(5));
        actions.setBackground(CinemaChrome.glass(this, 22, true));
        detailsColumn.addView(actions, marginParams(dp(12), dp(2)));
        videoLikeButton = actionIconButton(
                R.drawable.ic_action_heart_outline,
                this::toggleVideoLike,
                "Like this video"
        );
        actions.addView(videoLikeButton, actionParams());
        if (supportsComments()) {
            commentButton = actionIconButton(
                    R.drawable.ic_action_comments,
                    this::openComments,
                    "Open comments"
            );
            actions.addView(commentButton, actionParams());
        }
        watchLaterButton = actionIconButton(
                FavoriteStore.contains(this, pageUrl)
                        ? R.drawable.ic_nav_saved
                        : R.drawable.ic_action_save_outline,
                this::showSaveOptions,
                showsOrigin ? "Save options" : "Save to Watch Later"
        );
        actions.addView(watchLaterButton, actionParams());
        TextView share = actionIconButton(R.drawable.ic_action_share, this::sharePage, "Share video");
        share.setText(R.string.shows_share);
        share.setTextColor(AppearanceTheme.secondaryText(this));
        actions.addView(share, actionParams());

        onlyFapCreatorRow = new LinearLayout(this);
        onlyFapCreatorRow.setOrientation(LinearLayout.HORIZONTAL);
        onlyFapCreatorRow.setGravity(Gravity.CENTER_VERTICAL);
        onlyFapCreatorRow.setPadding(dp(10), dp(12), dp(10), dp(12));
        onlyFapCreatorRow.setBackground(BrowseUi.rounded(this, Color.rgb(18, 22, 27), 16));
        detailsColumn.addView(onlyFapCreatorRow, marginParams(0, dp(12)));
        onlyFapCreatorRow.setVisibility(View.GONE);

        relatedTitle = new TextView(this);
        relatedTitle.setText(libraryContext ? "" : "Related videos");
        relatedTitle.setTextColor(Color.WHITE);
        relatedTitle.setTextSize(19);
        relatedTitle.setCompoundDrawablePadding(dp(9));
        GradientDrawable marker = BrowseUi.rounded(this, AppearanceTheme.accent(this), 2);
        marker.setBounds(0, 0, dp(3), dp(16));
        relatedTitle.setCompoundDrawablesRelative(marker, null, null, null);
        relatedTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        relatedTitle.setPadding(dp(2), dp(18), dp(2), dp(8));
        if (libraryContext) relatedTitle.setVisibility(View.GONE);
        detailsColumn.addView(relatedTitle, new LinearLayout.LayoutParams(-1, -2));

        relatedContainer = new LinearLayout(this);
        relatedContainer.setOrientation(LinearLayout.VERTICAL);
        if (libraryContext) relatedContainer.setVisibility(View.GONE);
        detailsColumn.addView(relatedContainer, new LinearLayout.LayoutParams(-1, -2));

        if (showsOrigin) {
            // Keep both lists mounted across rotation, but only bind the active viewport.
            root.getViewTreeObserver().addOnGlobalLayoutListener(this::bindShowsThumbnails);
            root.getViewTreeObserver().addOnScrollChangedListener(this::bindShowsThumbnails);
            showsRailScroll = new HorizontalScrollView(this);
            showsRailScroll.setHorizontalScrollBarEnabled(false);
            showsRailScroll.setFillViewport(false);
            showsRailScroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x00000000, 0x99000000, 0xdd000000}));
            showsLandscapeRail = new LinearLayout(this);
            showsLandscapeRail.setOrientation(LinearLayout.HORIZONTAL);
            showsLandscapeRail.setPadding(dp(12), 0, dp(12), 0);
            showsRailScroll.addView(showsLandscapeRail);
            showsRailScroll.setVisibility(View.GONE);
            playerContainer.addView(showsRailScroll, new FrameLayout.LayoutParams(-1,
                    Math.round(199f * showsLandscapeScale()), Gravity.BOTTOM));
            showsLandscapeMotion = new ShowsLandscapeMotion(showsRailScroll, showsLandscapeActions,
                    fullscreenOverlay.findViewById(R.id.shows_queue), fullscreenControls);
            fullscreenControls.setDrawer(showsLandscapeMotion);
            if (showsNextOverlay != null) showsNextOverlay.bringToFront();
            fullscreenControls.setLandscapeVisibilityListener(showsLandscapeMotion::visible);
            View chrome = fullscreenOverlay.findViewById(R.id.shows_fullscreen_chrome);
            chrome.setOnClickListener(v -> fullscreenControls.onVideoTap());
            chrome.setOnTouchListener(fullscreenGestures);
        }

        loading = new ZeroChillProgressBar(this);
        loading.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(52), dp(52));
        lp.gravity = Gravity.CENTER;
        root.addView(loading, lp);

        if (playbackIdent) installShowsLaunchCurtain();

        updateMetadataUi();
        setContentView(root);
    }

    private void installShowsLaunchCurtain() {
        showsLaunchCurtain = new FrameLayout(this);
        showsLaunchCurtain.setBackgroundColor(Color.BLACK);
        showsLaunchCurtain.setClickable(true);
        showsLaunchCurtain.setFocusable(true);
        showsLaunchCurtain.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        );

        showsLaunchLoader = new ShowsPlaybackSplashView(this);
        FrameLayout.LayoutParams mascotParams = new FrameLayout.LayoutParams(
                dp(ShowsPlaybackSplashView.MASCOT_SIZE_DP),
                dp(ShowsPlaybackSplashView.MASCOT_SIZE_DP),
                Gravity.CENTER
        );
        showsLaunchCurtain.addView(showsLaunchLoader, mascotParams);
        root.addView(showsLaunchCurtain, new FrameLayout.LayoutParams(-1, -1));
        showsIdentStartedAt = SystemClock.uptimeMillis();
    }

    private LinearLayout.LayoutParams actionParams() {
        return new LinearLayout.LayoutParams(0, -2, 1f);
    }

    private void applyDetailsBackground() {
        if (detailsScroll == null) return;
        if (showsOrigin) {
            detailsScroll.setBackgroundColor(Color.BLACK);
            return;
        }
        if (!oledEnabled()) {
            detailsScroll.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] {Color.rgb(31, 30, 9), Color.rgb(16, 16, 19), Color.rgb(13, 13, 15)}
            ));
            return;
        }
        boolean glow = getSharedPreferences("app_prefs", MODE_PRIVATE)
                .getBoolean("ambient_feed_glow", true);
        if (!glow) {
            detailsScroll.setBackgroundColor(Color.BLACK);
            return;
        }
        detailsScroll.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {Color.rgb(8, 8, 1), Color.rgb(2, 2, 0), Color.BLACK, Color.BLACK}
        ));
    }

    private boolean oledEnabled() {
        return getSharedPreferences("app_prefs", MODE_PRIVATE)
                .getBoolean("oled_black_enabled", true);
    }

    private void showStartupPoster() {
        if (startupPoster == null) return;
        if (playbackIdent) {
            startupPosterDismissed = true;
            hideStartupPosterNow();
            return;
        }

        startupPosterDismissed = false;
        startupPoster.animate().cancel();
        startupPoster.setAlpha(1f);
        startupPoster.setVisibility(View.VISIBLE);
        // The deferred resolver and player preparation both enter here. Reuse the first
        // request only for its actual page, even after the launch intent has been updated.
        root.removeCallbacks(dismissAfterHandoff);
        boolean keepBoundArt = showsOrigin && !TextUtils.isEmpty(pageUrl)
                && pageUrl.equals(startupPosterPage) && TextUtils.equals(posterUrl, startupPosterModel)
                && startupPoster.getDrawable() != null;
        if (!keepBoundArt) {
            startupPosterPage = pageUrl;
            startupPosterModel = posterUrl;
            startupPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            try {
                Glide.with(startupPoster).clear(startupPoster);
            } catch (Exception ignored) {
            }
            startupPoster.setImageDrawable(null);
        }

        if (startupPosterLoading != null) {
            startupPosterLoading.animate().cancel();
            startupPosterLoading.setAlpha(1f);
            startupPosterLoading.setVisibility(View.VISIBLE);
        }

        if (!keepBoundArt && posterUrl != null && !posterUrl.isEmpty()) {
            loadImage(startupPoster, posterUrl, pageUrl);
        }
    }

    private void dismissStartupPoster() {
        if (showsSavedOnExit || startupPosterDismissed || startupPoster == null) return;
        if (ShowsWatchLaunch.isRunning(root)) {
            root.postDelayed(dismissAfterHandoff, 32L);
            return;
        }
        startupPosterDismissed = true;

        if (!ZeroChillMotion.animationsEnabled(this)) {
            hideStartupPosterNow();
            return;
        }

        if (startupPosterLoading != null) {
            startupPosterLoading.animate().cancel();
            startupPosterLoading.animate()
                    .alpha(0f)
                    .setDuration(100L)
                    .start();
        }

        startupPoster.animate().cancel();
        startupPoster.animate()
                .alpha(0f)
                .setDuration(140L)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(this::hideStartupPosterNow)
                .start();
    }

    private void hideStartupPosterNow() {
        if (startupPoster != null) {
            startupPoster.animate().cancel();
            startupPoster.setAlpha(1f);
            startupPoster.setVisibility(View.GONE);
            try {
                Glide.with(startupPoster).clear(startupPoster);
            } catch (Exception ignored) {
            }
            startupPoster.setImageDrawable(null);
        }
        if (startupPosterLoading != null) {
            startupPosterLoading.animate().cancel();
            startupPosterLoading.setAlpha(1f);
            startupPosterLoading.setVisibility(View.GONE);
        }
    }

    private boolean canAnimateRelatedTransition() {
        return ZeroChillMotion.animationsEnabled(this)
                && !isFinishing()
                && shell != null
                && root != null
                && getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE
                && !portraitFullscreen
                && !rotatableFullscreen;
    }

    private void animateRelatedTransition(boolean forward, Runnable swapContent) {
        if (swapContent == null) return;
        if (!canAnimateRelatedTransition()) {
            swapContent.run();
            return;
        }

        relatedTransitionRunning = true;
        shell.animate().cancel();
        float travel = Math.max(dp(92), root.getWidth() * 0.28f);
        float exitX = forward ? -travel : travel;
        float enterX = -exitX;

        shell.animate()
                .translationX(exitX)
                .alpha(0.94f)
                .setDuration(RELATED_SLIDE_OUT_MS)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    swapContent.run();
                    if (shell == null || isFinishing()) {
                        relatedTransitionRunning = false;
                        return;
                    }
                    shell.animate().cancel();
                    shell.setTranslationX(enterX);
                    shell.setAlpha(0.94f);
                    shell.animate()
                            .translationX(0f)
                            .alpha(1f)
                            .setDuration(RELATED_SLIDE_IN_MS)
                            .setInterpolator(new DecelerateInterpolator())
                            .withEndAction(() -> relatedTransitionRunning = false)
                            .start();
                })
                .start();
    }

    private void playEntranceOnce() {
        if (entrancePlayed || showsSavedOnExit || isFinishing()) return;
        entrancePlayed = true;
        if (showsOrigin && ShowsWatchLaunch.animateEntrance(
                this, getIntent(), root, playerContainer, detailsScroll,
                startupPoster, startupPosterLoading)) {
            return;
        }
        if (ShowsWatchLaunch.isScoped(this)) {
            root.setBackgroundColor(Color.BLACK);
            shell.setBackgroundColor(oledEnabled() ? Color.BLACK : Color.rgb(13, 13, 15));
            detailsScroll.setAlpha(1f);
            if (ZeroChillMotion.animationsEnabled(this)) {
                root.setAlpha(0f);
                root.animate().alpha(1f).setDuration(140L).start();
            }
            return;
        }
        if (playerContainer != null) {
            playerContainer.animate().cancel();
            playerContainer.setPivotX(playerContainer.getWidth() * 0.5f);
            playerContainer.setPivotY(0f);
            playerContainer.setScaleX(0.98f);
            playerContainer.setScaleY(0.98f);
            playerContainer.setAlpha(0.72f);
            playerContainer.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(180L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
        if (detailsScroll != null) {
            detailsScroll.animate().cancel();
            detailsScroll.setAlpha(0.35f);
            detailsScroll.setTranslationY(dp(6));
            detailsScroll.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(25L)
                    .setDuration(190L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    private void finishSwipeMinimize() {
        if (!canDock()) {
            restoreFromSwipe();
            ZeroChillToast.makeText(this, "Start playback to use Live Dock", ZeroChillToast.LENGTH_SHORT).show();
            return;
        }
        minimizing = true;
        updateSwipeEnabled();
        haptic(playerContainer);
        hideVideoControls();
        if (ZeroChillMotion.duration(this, 170L) == 0L) {
            minimizeToFeed();
            return;
        }
        playerContainer.setPivotX(playerContainer.getWidth() / 2f);

        playerContainer.animate().cancel();
        if (detailsScroll != null) detailsScroll.animate().cancel();

        if (detailsScroll != null) {
            detailsScroll.animate()
                    .alpha(0f)
                    .translationY(dp(10))
                    .setDuration(90L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

        playerContainer.animate()
                .scaleX(0.38f)
                .scaleY(0.38f)
                .translationY(Math.max(dp(36), shell.getHeight() - playerContainer.getHeight() * .38f - dp(72)))
                .alpha(0f)
                .setDuration(ZeroChillMotion.duration(this, 185L))
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(this::minimizeToFeed)
                .start();
    }

    private void restoreFromSwipe() {
        playerContainer.animate().cancel();
        playerContainer.animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .alpha(1f)
                .setDuration(150L)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(this::showVideoControls)
                .start();
        if (detailsScroll != null) {
            detailsScroll.animate().cancel();
            detailsScroll.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(150L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    private TextView actionIconButton(int icon, Runnable action, String description) {
        TextView button = new TextView(this);
        button.setText(" ");
        button.setTextColor(Color.TRANSPARENT);
        button.setTextSize(12);
        button.setMaxLines(1);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setIncludeFontPadding(false);
        button.setGravity(Gravity.CENTER);
        button.setBackgroundColor(Color.TRANSPARENT);
        button.setPadding(dp(1), dp(4), dp(1), dp(4));
        button.setCompoundDrawablesWithIntrinsicBounds(0, icon, 0, 0);
        button.setCompoundDrawableTintList(ColorStateList.valueOf(Color.WHITE));
        button.setCompoundDrawablePadding(dp(4));
        button.setContentDescription(description);
        button.setClickable(true);
        button.setFocusable(true);
        button.setMinWidth(dp(48));
        button.setMinHeight(dp(48));
        ZeroChillMotion.installPressFeedback(button);
        button.setOnClickListener(v -> {
            haptic(v);
            action.run();
        });
        return button;
    }

    private void resolveDeferredShowsPlayback() {
        if (showsSavedOnExit || !deferredShowsResolve || pageUrl == null || pageUrl.trim().isEmpty()) return;
        if (showsRetry != null) showsRetry.setVisibility(View.GONE);
        final int requestGeneration = ++deferredShowsResolveGeneration;
        final NativeContentItem requested = currentContent();
        if (startupPosterLoading != null) startupPosterLoading.setVisibility(View.VISIBLE);
        if (startupPoster != null) {
            startupPoster.setClickable(false);
            startupPoster.setOnClickListener(null);
        }
        io.execute(() -> {
            CrazyShitRepository.StreamInfo stream = null;
            Exception resolveError = null;
            try {
                stream = PlayableSourceRouter.resolve(this, requested);
            } catch (Exception error) {
                resolveError = error;
            }
            CrazyShitRepository.StreamInfo resolved = stream;
            Throwable failure = resolveError;
            runOnUiThread(() -> {
                if (requestGeneration != deferredShowsResolveGeneration || showsSavedOnExit ||
                        isFinishing() || isDestroyed()) return;
                if (resolved == null || resolved.mediaUrl == null || resolved.mediaUrl.isEmpty()) {
                    if (startupPosterLoading != null) startupPosterLoading.setVisibility(View.GONE);
                    if (startupPoster != null) {
                        startupPoster.setClickable(true);
                        startupPoster.setOnClickListener(v -> resolveDeferredShowsPlayback());
                    }
                    if (showsRetry != null) {
                        showsRetry.bringToFront();
                        showsRetry.setVisibility(View.VISIBLE);
                    }
                    BunkrMaintenanceUi.showIfConfirmed(this, requested.url, failure,
                            this::resolveDeferredShowsPlayback);
                    return;
                }

                mediaUrl = resolved.mediaUrl;
                mediaReferer = clean(resolved.requestReferer);
                if (mediaReferer.isEmpty()) mediaReferer = pageUrl;
                String resolvedPage = resolved.pageUrl == null || resolved.pageUrl.isEmpty()
                        ? pageUrl
                        : resolved.pageUrl;
                source = ShowsWatchLaunch.sourceForPage(resolvedPage);
                if (XMegaDriveRepository.isXMegaDriveUrl(resolvedPage)) {
                    userAgent = clean(XMegaDriveBrowserFetch.sessionUserAgent());
                }
                if (userAgent.isEmpty()) userAgent = defaultUserAgent();
                cookies = cookiesFor(mediaUrl, resolvedPage);
                deferredShowsResolve = false;
                if (startupPoster != null) {
                    startupPoster.setClickable(false);
                    startupPoster.setOnClickListener(null);
                }

                getIntent().putExtra(PlayerActivity.EXTRA_MEDIA_URL, mediaUrl)
                        .putExtra(EXTRA_MEDIA_REFERER, mediaReferer)
                        .putExtra(EXTRA_SOURCE, source)
                        .putExtra(PlayerActivity.EXTRA_USER_AGENT, userAgent)
                        .putExtra(PlayerActivity.EXTRA_COOKIES, cookies)
                        .putExtra(PlayerActivity.EXTRA_START_POSITION, requestedStartPosition)
                        .putExtra(EXTRA_DEFERRED_SHOWS_RESOLVE, false);

                startResolvedDeferredShowsPlaybackIfResumed();
            });
        });
    }

    private void startResolvedDeferredShowsPlaybackIfResumed() {
        if (!showsOrigin || showsSavedOnExit || deferredShowsResolve || !recoveryResumed || player != null ||
                mediaUrl == null || mediaUrl.trim().isEmpty()) return;
        buildPlayer(requestedStartPosition);
        if (showsSession != null && showsSession.related(pageUrl).isEmpty()) {
            String scheme = Uri.parse(mediaUrl).getScheme();
            if (!"content".equalsIgnoreCase(scheme) && !"file".equalsIgnoreCase(scheme)) {
                loadRelated();
            }
        }
    }

    private void buildPlayer(long startPosition) {
        long position = startPosition;
        if (position < 0L && rememberPositionEnabled()) {
            position = getSharedPreferences("player_positions", MODE_PRIVATE)
                    .getLong(positionKey(), 0L);
        }
        videoSizeKnown = false;
        portraitVideo = false;
        if (portraitFullscreen) setPortraitFullscreen(false);
        else updatePortraitFullscreenButton();
        // Bunkr album episodes use this watch player rather than BunkrGalleryActivity.
        // Never send an ASF/WMV container through Media3, which cannot extract it.
        boolean play = getIntent().getBooleanExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY,
                !showsOrigin || (!showsRestorePaused && !showsCompleted));
        getIntent().removeExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY);
        if (BunkrRepository.isBunkrUrl(pageUrl)
                && (LegacyVideoFormatSupport.requiresVlc(mediaUrl) || mediaUrl.equals(legacyBunkrOpenedUrl))
                && openLegacyBunkrPlayer(position, play, showsRestoreVolume, showsRestoreSpeed)) return;
        if (showsOrigin && player instanceof ExoPlayer) {
            ExoPlayer existing = (ExoPlayer) player;
            failureShown = false;
            showStartupPoster();
            existing.setMediaSource(showsMediaSource());
            effects.bind(existing, previewSource);
            playbackRecovery.bind(existing, pageUrl);
            if (position > 0L) player.seekTo(position);
            player.setPlayWhenReady(recoveryResumed);
            player.prepare();
            return;
        }
        releasePlayer();
        failureShown = false;
        showStartupPoster();

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory();
        if (!userAgent.isEmpty()) httpFactory.setUserAgent(userAgent);

        Map<String, String> headers = new LinkedHashMap<>();
        if (!mediaReferer.isEmpty()) {
            headers.put("Referer", mediaReferer);
            try {
                Uri page = Uri.parse(mediaReferer);
                if (page.getScheme() != null && page.getHost() != null) {
                    headers.put("Origin", page.getScheme() + "://" + page.getHost());
                }
            } catch (Exception ignored) {
            }
        }
        if (!cookies.isEmpty()) headers.put("Cookie", cookies);
        if (!headers.isEmpty()) httpFactory.setDefaultRequestProperties(headers);

        String scheme = Uri.parse(mediaUrl).getScheme();
        previewSource = "content".equalsIgnoreCase(scheme) || "file".equalsIgnoreCase(scheme)
                ? new DefaultDataSource.Factory(this, httpFactory) : httpFactory;
        DefaultMediaSourceFactory sourceFactory = new DefaultMediaSourceFactory(this)
                .setDataSourceFactory(previewSource);
        ExoPlayer nativePlayer = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(sourceFactory)
                .setSeekBackIncrementMs(10_000L)
                .setSeekForwardIncrementMs(10_000L)
                .build();
        if (showsOrigin) nativePlayer.setMediaSource(showsMediaSource());
        else nativePlayer.setMediaItem(mediaItem());
        playbackRecovery.bind(nativePlayer, pageUrl);
        bindWatchPlayer(nativePlayer, position, play, showsRestoreVolume, showsRestoreSpeed);
    }

    private void bindWatchPlayer(Player next, long position, boolean play, float volume, float speed) {
        player = next;
        playerView.setPlayer(next);
        effects.bind(next, previewSource);
        int visibility = next instanceof ExoPlayer && !socialEntry ? View.VISIBLE : View.GONE;
        playerView.findViewById(R.id.player_dock).setVisibility(visibility);
        fullscreenOverlay.findViewById(R.id.shows_minimize).setVisibility(visibility);
        updateSwipeEnabled();
        communityViews.bind(pageUrl, next, () -> !portraitSeekScrubbing && playerView.isShown()
                && (fullscreenControls == null || !fullscreenControls.isScrubbing()), this::updateVideoViewMetadata);
        if (fullscreenControls != null) {
            fullscreenOverlay.setPlayer(next);
            fullscreenControls.bind(next);
        }
        if (position > 0L) {
            if (next instanceof LegacyWatchPlayer) ((LegacyWatchPlayer) next).restorePosition(position);
            else next.seekTo(position);
        }
        if (showsOrigin || next instanceof LegacyWatchPlayer || getIntent().hasExtra(DockPlayback.EXTRA_SPEED)) {
            next.setVolume(volume);
            next.setPlaybackSpeed(speed);
        }
        next.setPlayWhenReady(play);
        player.addListener(new Player.Listener() {
            private long analyticsBufferStart;
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (showsOrigin && showsSavedOnExit) return;
                ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.PLAYBACK, ZeroChillDiagnostics.Event.PLAYBACK_STATE, SmartCacheDiagnostics.Provider.UNKNOWN, playbackState);
                if(playbackState==Player.STATE_BUFFERING && analyticsBufferStart==0) analyticsBufferStart=android.os.SystemClock.elapsedRealtime();
                if (playbackState == Player.STATE_READY) {
                    if(analyticsBufferStart!=0 && android.os.SystemClock.elapsedRealtime()-analyticsBufferStart>=2000) AnalyticsTracker.event(VideoDetailActivity.this,"buffering");
                    analyticsBufferStart=0;
                    RatingFeedbackPrompt.recordSuccessfulPlayback(VideoDetailActivity.this, mediaUrl);
                } else if (playbackState == Player.STATE_ENDED) {
                    if (showsOrigin) {
                        boolean previouslyCompleted = showsCompleted;
                        showsCompleted = true;
                        if (!previouslyCompleted) showsCountdownCancelled = false;
                        savePlaybackState(true);
                        if (!showsCountdownCancelled) startShowsCountdown();
                        return;
                    }
                    savePlaybackState(true);
                    playPendingShowsNext();
                }
            }

            @Override
            public void onPositionDiscontinuity(Player.PositionInfo oldPosition,
                                                 Player.PositionInfo newPosition, int reason) {
                if (showsOrigin && showsSavedOnExit) return;
                if (!showsOrigin || !showsCompleted || player == null) return;
                long duration = player.getDuration();
                if (duration > 0L && newPosition.positionMs < duration - 5_000L) {
                    showsCompleted = false;
                    cancelShowsCountdown();
                }
            }

            @Override
            public void onRenderedFirstFrame() {
                if (showsOrigin && showsSavedOnExit) return;
                if (playbackIdent) {
                    showsFirstFrameRendered = true;
                    hideStartupPosterNow();
                    maybeDismissShowsLaunchCurtain();
                } else {
                    dismissStartupPoster();
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                ZeroChillDiagnostics.playback(error);
                if (player != next) return;
                AnalyticsTracker.failure(VideoDetailActivity.this,"playback_failure",AnalyticsV2Policy.playbackCategory(error.errorCode));
                if (showsOrigin && showsSavedOnExit) return;
                dismissStartupPoster();
                if (next instanceof ExoPlayer && BunkrRepository.isBunkrUrl(pageUrl)
                        && LegacyVideoFormatSupport.retryWithVlc(mediaUrl, error.errorCode)
                        && openLegacyBunkrPlayer(next.getCurrentPosition(), next.getPlayWhenReady(),
                                next.getVolume(), next.getPlaybackParameters().speed)) return;
                if (!recoverPlayback(error)) showPlaybackFailure();
            }

            @Override
            public void onVideoSizeChanged(VideoSize videoSize) {
                if (showsOrigin && showsSavedOnExit) return;
                if (videoSize == null || videoSize.width <= 0 || videoSize.height <= 0) return;
                boolean firstVideoSize = !videoSizeKnown;
                videoSizeKnown = true;
                boolean isPortrait = isPortraitVideoSize(
                        videoSize.width,
                        videoSize.height,
                        videoSize.pixelWidthHeightRatio
                );
                if (showsOrigin) {
                    portraitVideo = isPortrait;
                    applyOrientation(getResources().getConfiguration().orientation);
                    return;
                }
                if (portraitVideo == isPortrait) {
                    if (firstVideoSize && orientationListener != null) orientationListener.redispatch();
                    return;
                }
                portraitVideo = isPortrait;
                if (portraitVideo) {
                    if (sensorFullscreen || rotatableFullscreen) {
                        sensorFullscreen = false;
                        rotatableFullscreen = false;
                        portraitFullscreen = false;
                        PhoneOrientationPolicy.exitFullscreenVideo(VideoDetailActivity.this);
                        applyOrientation(getResources().getConfiguration().orientation);
                    } else {
                        PhoneOrientationPolicy.applyBrowsingOrientation(VideoDetailActivity.this);
                    }
                    updatePortraitFullscreenButton();
                } else if (portraitFullscreen) {
                    setPortraitFullscreen(false);
                } else {
                    updatePortraitFullscreenButton();
                }
                if (orientationListener != null) orientationListener.redispatch();
            }
        });
        player.prepare();
    }

    private org.videolan.libvlc.util.VLCVideoLayout attachLegacyVideoLayout() {
        ViewGroup content = playerView.findViewById(androidx.media3.ui.R.id.exo_content_frame);
        legacyVideoLayout = new org.videolan.libvlc.util.VLCVideoLayout(this);
        content.addView(legacyVideoLayout, 0, new FrameLayout.LayoutParams(-1, -1));
        View nativeSurface = playerView.getVideoSurfaceView();
        if (nativeSurface != null) nativeSurface.setVisibility(View.GONE);
        return legacyVideoLayout;
    }

    private boolean openLegacyBunkrPlayer(long position, boolean play, float volume, float speed) {
        if (!LegacyVideoFormatSupport.validHttpsMedia(mediaUrl)) return false;
        releasePlayer();
        failureShown = false;
        showStartupPoster();
        legacyBunkrOpenedUrl = mediaUrl;
        try {
            org.videolan.libvlc.util.VLCVideoLayout legacySurface = attachLegacyVideoLayout();
            String referer = mediaReferer == null || mediaReferer.isEmpty() ? pageUrl : mediaReferer;
            LegacyWatchPlayer fallback = new LegacyWatchPlayer(this, legacySurface, mediaItem(),
                    referer, userAgent.isEmpty() ? defaultUserAgent() : userAgent);
            bindWatchPlayer(fallback, position, play, volume, speed);
        } catch (RuntimeException | LinkageError failure) {
            releasePlayer();
            dismissStartupPoster();
            showPlaybackFailure();
        }
        return true;
    }

    private MediaItem mediaItem() {
        MediaItem.Builder item = new MediaItem.Builder().setUri(mediaUrl);
        String lower = mediaUrl.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains(".m3u8")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        else if (lower.contains(".mpd")) item.setMimeType(MimeTypes.APPLICATION_MPD);
        return item.build();
    }

    private MediaSource showsMediaSource() {
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory();
        if (!userAgent.isEmpty()) http.setUserAgent(userAgent);
        Map<String, String> headers = new LinkedHashMap<>();
        if (!mediaReferer.isEmpty()) {
            headers.put("Referer", mediaReferer);
            Uri referer = Uri.parse(mediaReferer);
            if (referer.getScheme() != null && referer.getHost() != null)
                headers.put("Origin", referer.getScheme() + "://" + referer.getHost());
        }
        if (!cookies.isEmpty()) headers.put("Cookie", cookies);
        http.setDefaultRequestProperties(headers);
        String scheme = Uri.parse(mediaUrl).getScheme();
        previewSource = "content".equalsIgnoreCase(scheme) || "file".equalsIgnoreCase(scheme)
                ? new DefaultDataSource.Factory(this, http) : http;
        return new DefaultMediaSourceFactory(this).setDataSourceFactory(previewSource)
                .createMediaSource(mediaItem());
    }

    static boolean isPortraitVideoSize(int width, int height, float pixelWidthHeightRatio) {
        if (width <= 0 || height <= 0) return false;
        float ratio = pixelWidthHeightRatio > 0f ? pixelWidthHeightRatio : 1f;
        return height > (width * ratio);
    }

    static boolean orientationMatches(int currentOrientation, int targetOrientation) {
        return targetOrientation != Configuration.ORIENTATION_UNDEFINED &&
                currentOrientation == targetOrientation;
    }

    static float portraitProgressFraction(long positionMs, long durationMs) {
        if (durationMs <= 0L || positionMs <= 0L) return 0f;
        return Math.max(0f, Math.min(1f, positionMs / (float) durationMs));
    }

    static long portraitSeekPosition(int progress, int max, long durationMs) {
        if (max <= 0 || durationMs <= 0L) return 0L;
        int clamped = Math.max(0, Math.min(max, progress));
        return Math.round(durationMs * (clamped / (double) max));
    }

    private boolean canShowPortraitSeekBar() {
        return !showsOrigin
                && getResources().getConfiguration().orientation
                != Configuration.ORIENTATION_LANDSCAPE
                && !portraitFullscreen
                && !rotatableFullscreen;
    }

    private void showPortraitSeekBar() {
        if (portraitSeekBar == null || !canShowPortraitSeekBar()) return;
        portraitSeekBar.removeCallbacks(hidePortraitSeekBar);
        portraitSeekBar.animate().cancel();
        portraitSeekBar.setVisibility(View.VISIBLE);
        portraitSeekBar.animate().alpha(1f).setDuration(120L).start();
        schedulePortraitSeekBarHide();
    }

    private void schedulePortraitSeekBarHide() {
        if (portraitSeekBar == null || portraitSeekScrubbing || !canShowPortraitSeekBar()) return;
        portraitSeekBar.removeCallbacks(hidePortraitSeekBar);
        portraitSeekBar.postDelayed(hidePortraitSeekBar, CONTROL_TIMEOUT_MS);
    }

    private void startPortraitProgressTicker() {
        if (portraitSeekBar == null) return;
        portraitSeekBar.removeCallbacks(portraitProgressTicker);
        updatePortraitProgress();
        portraitSeekBar.postDelayed(portraitProgressTicker, 350L);
    }

    private void stopPortraitProgressTicker() {
        if (portraitSeekBar != null) {
            portraitSeekBar.removeCallbacks(portraitProgressTicker);
            portraitSeekBar.removeCallbacks(hidePortraitSeekBar);
        }
    }

    private void updatePortraitProgress() {
        if (portraitSeekBar == null) return;
        if (!canShowPortraitSeekBar()) {
            portraitSeekBar.animate().cancel();
            portraitSeekBar.setVisibility(View.GONE);
            return;
        }
        if (portraitSeekBar.getVisibility() == View.GONE) {
            portraitSeekBar.setVisibility(View.INVISIBLE);
            portraitSeekBar.setAlpha(0f);
        }
        if (portraitSeekScrubbing) return;

        long position = player == null ? 0L : Math.max(0L, player.getCurrentPosition());
        long duration = player == null ? 0L : Math.max(0L, player.getDuration());
        int progress = Math.round(
                portraitProgressFraction(position, duration) * portraitSeekBar.getMax()
        );
        portraitSeekBar.setProgress(progress);
    }

    private boolean isBunkrAlbumWatch() {
        return showsOrigin && showsSession != null && !showsSession.albumSession.isEmpty();
    }

    private String showsDisplayTitle(NativeContentItem item) {
        return isBunkrAlbumWatch() ? BunkrAlbumTitles.display(item) : item.title;
    }

    private void updateMetadataUi() {
        String displayTitle = isBunkrAlbumWatch() ? BunkrAlbumTitles.display(currentContent())
                : OnlyFapVideoMetadata.displayTitle(currentContent());
        if (titleView != null) titleView.setText(displayTitle);
        if (playerTitleView != null) playerTitleView.setText(displayTitle);
        updateVideoViewMetadata();
        refreshVideoLikeState(false);
        refreshCommentCount(false);
        updateWatchLaterButton();
    }

    private void updateVideoViewMetadata() {
        String count = ZeroChillSocialRepository.videoViewsLabel(pageUrl);
        if (metaView != null) {
            ArrayList<String> parts = new ArrayList<>();
            if (!count.isEmpty()) parts.add(count);
            if (!uploader.isEmpty() && !OnlyFapVideoMetadata.applies(currentContent())) parts.add(uploader);
            metaView.setText(TextUtils.join("  •  ", parts));
            metaView.setVisibility(parts.isEmpty() ? View.GONE : View.VISIBLE);
        }
        updateFullscreenViewTitle(count);
    }

    private void updateFullscreenViewTitle(String count) {
        if (fullscreenOverlay == null) return;
        TextView fullscreenTitle = fullscreenOverlay.findViewById(R.id.player_title);
        if (fullscreenTitle == null) return;
        String displayTitle = isBunkrAlbumWatch() ? BunkrAlbumTitles.display(currentContent()) : title;
        fullscreenTitle.setText(count.isEmpty() ? displayTitle : displayTitle + "  ·  " + count);
    }

    private NativeContentItem currentContent() {
        NativeContentItem basic = new NativeContentItem(NativeContentItem.KIND_MEDIA,
                title, pageUrl, posterUrl, views, uploader, comments);
        return OnlyFapVideoMetadata.merge(basic, onlyFapContent);
    }

    private void updateOnlyFapCreatorRow(boolean resolving) {
        if (onlyFapCreatorRow == null) return;
        onlyFapCreatorRow.removeAllViews();
        onlyFapCreatorRow.setVisibility(View.VISIBLE);
        if (onlyFapCreator == null) {
            TextView unavailable = BrowseUi.text(this,
                    resolving ? "Finding creator…" : "Creator unavailable", 14, UiPalette.TEXT_SECONDARY);
            onlyFapCreatorRow.addView(unavailable);
            if (relatedTitle != null) relatedTitle.setText("Creator videos");
            return;
        }
        NativeContentItem creator = onlyFapCreator;
        ImageView avatar = new ImageView(this);
        FrameLayout avatarFrame = new FrameLayout(this);
        avatarFrame.setBackground(BrowseUi.rounded(this, Color.rgb(28, 37, 43), 22));
        avatarFrame.setClipToOutline(true);
        TextView initial = BrowseUi.text(this, creator.title.substring(0, 1).toUpperCase(java.util.Locale.ROOT),
                22, AppearanceTheme.accent(this));
        initial.setGravity(Gravity.CENTER);
        avatarFrame.addView(initial, new FrameLayout.LayoutParams(-1, -1));
        avatarFrame.addView(avatar, new FrameLayout.LayoutParams(-1, -1));
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        onlyFapCreatorRow.addView(avatarFrame, new LinearLayout.LayoutParams(dp(44), dp(44)));
        if (!creator.imageUrl.isEmpty()) Glide.with(avatar).load(withHeaders(creator.imageUrl, creator.url)).into(avatar);
        TextView gallery = BrowseUi.text(this, creator.title + "\n" + creatorLine(creator), 14, Color.WHITE);
        gallery.setPadding(dp(12), 0, dp(8), 0);
        gallery.setMinHeight(dp(48));
        gallery.setGravity(Gravity.CENTER_VERTICAL);
        gallery.setContentDescription("Open " + creator.title + " gallery");
        View.OnClickListener open = creatorLine(creator).isEmpty() ? null : view -> {
            savePlaybackState(false);
            resumeLibraryPlaying = player != null && player.getPlayWhenReady()
                    && player.getPlaybackState() != Player.STATE_ENDED;
            resumeLibraryContext = true;
            libraryAlbumOpen = true;
            if (player != null) player.pause();
            startActivity(NativeFeedBrowserActivity.createCreatorGallery(
                    this, CreatorGallerySpec.from(creator), onlyFapSession));
        };
        gallery.setOnClickListener(open);
        avatarFrame.setContentDescription("Open " + creator.title + " gallery");
        avatarFrame.setOnClickListener(open);
        onlyFapCreatorRow.addView(gallery, new LinearLayout.LayoutParams(0, -2, 1f));
        boolean favorite = CreatorFavoriteStore.contains(this, creator);
        TextView star = BrowseUi.text(this, favorite ? "★" : "☆", 28,
                favorite ? AppearanceTheme.accent(this) : Color.WHITE);
        star.setGravity(Gravity.CENTER);
        star.setContentDescription((favorite ? "Remove " : "Add ") + creator.title
                + (favorite ? " from Favorite Creators" : " to Favorite Creators"));
        star.setOnClickListener(view -> {
            LibrarySaveActions.toggleCreator(this, creator, () -> updateOnlyFapCreatorRow(false));
        });
        onlyFapCreatorRow.addView(star, new LinearLayout.LayoutParams(dp(48), dp(48)));
        if (relatedTitle != null) relatedTitle.setText("More from " + creator.title);
    }

    private String creatorLine(NativeContentItem creator) {
        if (creator == null) return "";
        int count = -1;
        if (onlyFapSession != null && !onlyFapSession.isEmpty()) {
            BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(onlyFapSession);
            if (snapshot != null && !snapshot.items.isEmpty()) count = snapshot.items.size();
        }
        return LibraryPlayback.creatorAction(count);
    }

    private void loadLibraryAlbum() {
        if (relatedContainer == null || libraryAlbumUrl == null || libraryAlbumUrl.isEmpty()) return;
        final int requestGeneration = ++relatedLoadGeneration;
        final String albumUrl = libraryAlbumUrl;
        final String excludeUrl = pageUrl;
        io.execute(() -> {
            List<NativeContentItem> album = null;
            try {
                album = bunkrRepository.fetchAlbum(this, albumUrl, 1);
            } catch (Exception ignored) {
            }
            int count = album == null ? 0 : album.size();
            ArrayList<NativeContentItem> others = new ArrayList<>();
            if (album != null) for (NativeContentItem item : album) {
                if (item != null && item.isVideo() && item.url != null && !item.url.equals(excludeUrl)) {
                    others.add(item);
                }
            }
            runOnUiThread(() -> {
                if (isFinishing() || requestGeneration != relatedLoadGeneration || !excludeUrl.equals(pageUrl)) return;
                if (!LibraryPlayback.viewAlbum(count)) {
                    if (relatedTitle != null) relatedTitle.setVisibility(View.GONE);
                    relatedContainer.setVisibility(View.GONE);
                    return;
                }
                if (relatedTitle != null) {
                    relatedTitle.setVisibility(View.VISIBLE);
                    relatedTitle.setText(LibraryPlayback.albumAction(count));
                    relatedTitle.setOnClickListener(v -> openLibraryAlbum());
                }
                if (others.isEmpty()) relatedContainer.setVisibility(View.GONE);
                else {
                    relatedContainer.setVisibility(View.VISIBLE);
                    renderRelated(others);
                }
            });
        });
    }

    private void openLibraryAlbum() {
        if (libraryAlbumOpen || libraryAlbumUrl == null || libraryAlbumUrl.isEmpty()) return;
        libraryAlbumOpen = true;
        resumeLibraryContext = true;
        resumeLibraryPlaying = player != null && player.getPlayWhenReady()
                && player.getPlaybackState() != Player.STATE_ENDED;
        String source = EromeRepository.isAlbumUrl(libraryAlbumUrl)
                ? NativeFeedBrowserActivity.SOURCE_EROME
                : NativeFeedBrowserActivity.SOURCE_BUNKR;
        NativeContentItem album = new NativeContentItem(
                NativeContentItem.KIND_SERIES,
                title == null || title.isEmpty() ? "Album" : title,
                libraryAlbumUrl, posterUrl, "", "", "", "Album");
        startActivity(NativeFeedBrowserActivity.createShowDetails(this, album, source));
    }

    private void loadOnlyFapRelated() {
        final int generation = ++relatedLoadGeneration;
        NativeContentItem current = currentContent();
        String expectedUrl = current.url;
        onlyFapCreator = OnlyFapVideoMetadata.creator(current);
        updateOnlyFapCreatorRow(onlyFapCreator == null);
        relatedContainer.removeAllViews();
        io.execute(() -> {
            if (generation != relatedLoadGeneration || Thread.currentThread().isInterrupted()) return;
            NativeContentItem content = OnlyFapVideoMetadata.restore(this, current);
            if (FapelloRepository.isPostUrl(content.url)
                    && ShitTokCreatorMetadata.knownProfileUrl(content).isEmpty()) {
                try { content = new FapelloRepository().recoverVideoMetadata(this, content); }
                catch (Exception ignored) { }
            }
            NativeContentItem enriched = content;
            NativeContentItem creator = OnlyFapVideoMetadata.creator(this, content);
            if (creator != null) {
                SocialContentContextStore.remember(this, enriched);
                SocialContentContextStore.enrichConfirmedLike(this, enriched);
                FavoriteStore.enrich(this, enriched);
                VideoDownloadStore.enrich(this, enriched);
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || generation != relatedLoadGeneration || !expectedUrl.equals(pageUrl)) return;
                onlyFapContent = enriched;
                onlyFapCreator = creator;
                updateMetadataUi();
                updateOnlyFapCreatorRow(false);
            });
            ArrayList<NativeContentItem> videos = new ArrayList<>();
            String session = "";
            if (generation != relatedLoadGeneration || Thread.currentThread().isInterrupted()) return;
            if (creator != null) {
                CreatorGallerySpec spec = CreatorGallerySpec.from(creator);
                session = CreatorGalleryPreloader.sessionId(this, spec.sessionKey);
                BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(session);
                if (snapshot == null && !session.isEmpty()) {
                    snapshot = BunkrGallerySessionStore.restoreRecentCreator(this, spec.sessionKey);
                }
                if (snapshot == null || snapshot.items.isEmpty()) {
                    session = BunkrGallerySessionStore.createCreator(creator.title,
                            BunkrRepository.searchUrl(spec.query), spec.sessionKey);
                    try {
                        BunkrCreatorGalleryRepository repository = new BunkrCreatorGalleryRepository();
                        repository.fetchNext(this, session, spec.query, spec.profileHint, creator.title,
                                spec.seedNames, spec.seedUrls, spec.seedImages, spec.aliases, null);
                    } catch (Exception ignored) { }
                    snapshot = BunkrGallerySessionStore.snapshot(session);
                }
                if (snapshot != null) for (NativeContentItem item : snapshot.items) {
                    if (item.isVideo() && !expectedUrl.equals(item.url)) videos.add(item);
                    if (videos.size() == 12) break;
                }
            }
            String gallerySession = session;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || generation != relatedLoadGeneration || !expectedUrl.equals(pageUrl)) return;
                onlyFapSession = gallerySession;
                updateOnlyFapCreatorRow(false);
                renderRelated(videos);
            });
        });
    }

    private void loadRelated() {
        if (libraryContext) {
            loadLibraryAlbum();
            return;
        }
        if (suppressRelated || relatedContainer == null) return;
        if (showsOrigin && showsSession != null && !showsSession.albumSession.isEmpty()) {
            maybeLoadShowsAlbum();
            return;
        }
        if (showsOrigin) {
            if (showsFallbackRequested || showsSession == null ||
                    !showsSession.related(pageUrl).isEmpty()) return;
            showsFallbackRequested = true;
        }
        boolean knownAlbum = BunkrRepository.isAlbumUrl(relatedFeedUrl)
                && OnlyFapVideoMetadata.creator(currentContent()) == null;
        if (OnlyFapVideoMetadata.applies(currentContent()) && !knownAlbum) {
            loadOnlyFapRelated();
            return;
        }
        if (onlyFapCreatorRow != null) onlyFapCreatorRow.setVisibility(View.GONE);
        if (relatedTitle != null) relatedTitle.setText("Related videos");
        final int requestGeneration = ++relatedLoadGeneration;
        relatedContainer.removeAllViews();
        TextView loadingText = new TextView(this);
        loadingText.setText("Loading related videos…");
        loadingText.setTextColor(Color.rgb(155, 155, 164));
        loadingText.setTextSize(13);
        loadingText.setPadding(dp(4), dp(10), dp(4), dp(18));
        relatedContainer.addView(loadingText);

        final String excludeUrl = pageUrl;
        io.execute(() -> {
            LinkedHashMap<String, NativeContentItem> merged = new LinkedHashMap<>();
            if (isBunkr()) {
                try {
                    if (!relatedFeedUrl.isEmpty()) {
                        List<NativeContentItem> album = bunkrRepository.fetchAlbum(this, relatedFeedUrl, 1);
                        for (NativeContentItem item : album) {
                            if (item.isVideo() && !item.url.equals(excludeUrl)) {
                                merged.put(item.url, item);
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            } else if (isEfukt()) {
                try {
                    String feed = relatedFeedUrl.isEmpty() ? EfuktRepository.SERIES : relatedFeedUrl;
                    List<NativeContentItem> series = efuktRepository.fetchSeriesFeed(this, feed, 1);
                    for (NativeContentItem item : series) {
                        if (!item.url.equals(excludeUrl)) merged.put(item.url, item);
                    }
                } catch (Exception ignored) {
                }
            } else if (isKaotic()) {
                try {
                    List<NativeContentItem> kaotic = webVideoSourceRepository.fetchFeed(
                            this,
                            WebVideoSourceRepository.Source.KAOTIC,
                            1
                    );
                    for (NativeContentItem item : kaotic) {
                        if (item != null && !item.isSection() && !item.url.equals(excludeUrl)) {
                            merged.put(item.url, item);
                        }
                    }
                } catch (Exception ignored) {
                }
            } else if (isBaddieHub()) {
                try {
                    List<NativeContentItem> baddie = baddieHubRepository.fetchRelated(this, excludeUrl);
                    for (NativeContentItem item : baddie) {
                        if (item != null && !item.isSection() && !item.url.equals(excludeUrl)) {
                            merged.put(item.url, item);
                        }
                    }
                } catch (Exception ignored) {
                }
            } else if (isXMegaDrive()) {
                try {
                    String feed = relatedFeedUrl == null ? "" : relatedFeedUrl;
                    List<NativeContentItem> related = XMegaDriveRepository.isCategoryUrl(feed)
                            ? xMegaDriveRepository.fetchCategory(this, feed, 1)
                            : xMegaDriveRepository.fetchShitTokCandidates(this, 1);
                    for (NativeContentItem item : related) {
                        if (item != null && item.isVideo() && !item.url.equals(excludeUrl)) {
                            merged.put(item.url, item);
                        }
                    }
                } catch (Exception ignored) {
                }
            } else {
                try {
                    List<NativeContentItem> home = repository.fetchFeed(this, CrazyShitRepository.HOME, 1);
                    for (NativeContentItem item : home) {
                        if (!item.url.equals(excludeUrl)) merged.put(item.url, item);
                    }
                } catch (Exception ignored) {
                }
                try {
                    List<NativeContentItem> trending = repository.fetchFeed(this, CrazyShitRepository.TRENDING, 1);
                    for (NativeContentItem item : trending) {
                        if (!item.url.equals(excludeUrl)) merged.putIfAbsent(item.url, item);
                    }
                } catch (Exception ignored) {
                }
            }
            ArrayList<NativeContentItem> result = new ArrayList<>();
            for (NativeContentItem item : merged.values()) {
                result.add(item);
                if (result.size() >= 12) break;
            }
            runOnUiThread(() -> {
                if (isFinishing() || requestGeneration != relatedLoadGeneration) return;
                if (!excludeUrl.equals(pageUrl)) return;
                if (showsOrigin) {
                    if (result.isEmpty()) showsFallbackRequested = false;
                    showsSession = showsSession.withFallback(currentContent(), result);
                    ShowsWatchSession.attach(getIntent(), showsSession.items,
                            showsSession.episodic, showsSession.label);
                    renderShowsRelated();
                } else renderRelated(result);
            });
        });
    }

    void renderContextRelated(List<NativeContentItem> items) {
        if (showsOrigin || isFinishing() || items == null || items.isEmpty()) return;
        relatedLoadGeneration++;
        renderRelated(items);
    }

    private void renderShowsRelated() {
        if (!showsOrigin || showsSession == null) return;
        List<NativeContentItem> items = showsSession.related(pageUrl);
        if (relatedTitle != null) relatedTitle.setText(
                showsSession.label.isEmpty() || "Shows".equalsIgnoreCase(showsSession.label.trim())
                        ? "Up next" : showsSession.label);
        if (showsLandscapeMotion != null) showsLandscapeMotion.setAvailable(!items.isEmpty());
        renderRelated(items);
        if (showsLandscapeRail != null) {
            float scale = showsLandscapeScale();
            int cardWidth = Math.round(304f * scale);
            int cardHeight = Math.round(171f * scale);
            int inset = Math.round(34f * scale);
            showsLandscapeRail.setPadding(inset, 0, inset, 0);
            showsLandscapeRail.removeAllViews();
            for (NativeContentItem item : items) {
                View card = buildShowsRailCard(item);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(cardWidth, cardHeight);
                params.rightMargin = Math.round(15f * scale);
                showsLandscapeRail.addView(card, params);
            }
        }
        if (!showsSession.albumSession.isEmpty()) {
            maybeLoadShowsAlbum();
            if ((showsAlbumLoadFailed || showsAlbumEmptyPages >= 3) && relatedContainer != null) {
                TextView retry = new TextView(this);
                retry.setText("Load more album videos");
                retry.setTextColor(AppearanceTheme.accent(this));
                retry.setGravity(Gravity.CENTER);
                retry.setMinHeight(dp(48));
                retry.setOnClickListener(v -> {
                    showsAlbumLoadFailed = false;
                    showsAlbumEmptyPages = 0;
                    renderShowsRelated();
                });
                relatedContainer.addView(retry);
            }
        }
    }

    /** Extend the existing album session one source page at a time, using the same resolver. */
    private void maybeLoadShowsAlbum() {
        if (!showsOrigin || showsSession == null || showsSession.albumSession.isEmpty()
                || showsAlbumLoading || showsAlbumLoadFailed || showsAlbumEmptyPages >= 3
                || !showsSession.nearAlbumEnd(pageUrl) || isFinishing() || isDestroyed()) return;
        String sessionId = showsSession.albumSession;
        BunkrGallerySessionStore.Snapshot cached = BunkrGallerySessionStore.snapshot(sessionId);
        if (cached != null && cached.endReached) return;
        showsAlbumLoading = true;
        ShowsWatchSession requestSession = showsSession;
        String albumUrl = relatedFeedUrl;
        String selected = pageUrl;
        io.execute(() -> {
            BunkrGallerySessionStore.Snapshot album = BunkrGallerySessionStore.restore(this, sessionId);
            boolean failed = false;
            try {
                if (album == null) throw new java.io.IOException("Album session unavailable");
                if (!album.endReached && requestSession.withAlbum(album).nearAlbumEnd(selected)) {
                    int nextPage = album.currentPage + 1;
                    List<NativeContentItem> more = bunkrRepository.fetchAlbum(this, albumUrl, nextPage);
                    int added = BunkrGallerySessionStore.append(sessionId, more, nextPage, false);
                    BunkrGallerySessionStore.updatePaging(sessionId, nextPage, more.isEmpty() || added == 0);
                    BunkrGallerySessionStore.persist(this, sessionId);
                    album = BunkrGallerySessionStore.snapshot(sessionId);
                }
            } catch (Exception e) { failed = true; }
            BunkrGallerySessionStore.Snapshot loaded = album;
            boolean loadFailed = failed;
            runOnUiThread(() -> {
                showsAlbumLoading = false;
                if (isFinishing() || isDestroyed() || showsSession == null
                        || !sessionId.equals(showsSession.albumSession)) return;
                showsAlbumLoadFailed = loadFailed;
                int before = showsSession.items.size();
                if (loaded != null) showsSession = showsSession.withAlbum(loaded);
                showsAlbumEmptyPages = before == showsSession.items.size() ? showsAlbumEmptyPages + 1 : 0;
                renderShowsRelated();
                if (showsCompleted && !showsCountdownCancelled && showsCountdownDeadline == 0L)
                    startShowsCountdown();
            });
        });
    }

    private float showsLandscapeScale() {
        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        int width = Math.max(metrics.widthPixels, metrics.heightPixels);
        int height = Math.min(metrics.widthPixels, metrics.heightPixels);
        return Math.min(width / 1536f, height / 698f);
    }

    private View buildShowsRailCard(NativeContentItem item) {
        FrameLayout card = new FrameLayout(this);
        card.setBackground(BrowseUi.rounded(this, AppearanceTheme.surface(this), 10));
        card.setClipToOutline(true);
        card.setClickable(true);
        card.setFocusable(true);
        card.setContentDescription("Play " + showsDisplayTitle(item));
        card.setOnTouchListener((v, event) -> {
            if (fullscreenControls == null) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) fullscreenControls.holdInteraction(true);
            else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                fullscreenControls.holdInteraction(false);
            return false;
        });
        card.setOnClickListener(v -> {
            if (showsLandscapeMotion != null) showsLandscapeMotion.open(false);
            haptic(v);
            dispatchShowsSelection(item);
        });
        ImageView image = new WatchArtwork(this, artworkHistory.get(item.url));
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.addView(image, new FrameLayout.LayoutParams(-1, -1));
        showsThumbnails.put(image, item);
        TextView label = new TextView(this);
        label.setText(showsDisplayTitle(item));
        label.setTextColor(Color.WHITE);
        label.setTextSize(12);
        label.setTypeface(null, android.graphics.Typeface.BOLD);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(dp(9), dp(16), dp(9), dp(7));
        label.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, 0xC0000000, 0xEC000000}));
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(label, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        return card;
    }

    private void startShowsCountdown() {
        long remaining = showsCountdownRemainingMs;
        cancelShowsCountdown();
        if (!showsOrigin || showsSession == null || !recoveryResumed) return;
        showsCountdownQueued = pendingShowsNext(this, pageUrl);
        showsCountdownItem = showsCountdownQueued == null
                ? showsSession.next(pageUrl, showsVisited)
                : ContentItemCodec.decode(showsCountdownQueued);
        if (showsCountdownItem == null || showsNextOverlay == null) {
            maybeLoadShowsAlbum();
            return;
        }
        showsCountdownDeadline = SystemClock.uptimeMillis() +
                (remaining > 0L ? remaining : 5_000L);
        showsCountdownRemainingMs = 0L;
        if (showsNextTitle != null) showsNextTitle.setText(showsDisplayTitle(showsCountdownItem));
        if (showsNextImage != null) {
            Glide.with(showsNextImage).clear(showsNextImage);
            showsNextImage.setImageDrawable(null);
            if (showsCountdownItem.imageUrl.isEmpty()) showsNextImage.setImageDrawable(showsThumbnailFallback());
            else loadImage(showsNextImage, showsCountdownItem.imageUrl, showsCountdownItem.url);
        }
        showsNextOverlay.setVisibility(View.VISIBLE);
        showsCountdownTick.run();
    }

    private void cancelShowsCountdown() {
        if (showsNextOverlay != null) {
            showsNextOverlay.removeCallbacks(showsCountdownTick);
            showsNextOverlay.setVisibility(View.GONE);
        }
        showsCountdownItem = null;
        showsCountdownQueued = null;
        showsCountdownDeadline = 0L;
        showsCountdownRemainingMs = 0L;
    }

    private void renderRelated(List<NativeContentItem> items) {
        if (relatedContainer == null) return;
        relatedContainer.removeAllViews();
        clearRelatedImageTargets();
        artworkHistory = PlaybackHistoryStore.cachedForArtwork();
        if (items == null || items.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(OnlyFapVideoMetadata.applies(currentContent())
                    ? "No creator videos could be loaded right now."
                    : showsOrigin ? "No related videos yet. Tap to retry."
                    : "No related videos could be loaded right now.");
            empty.setTextColor(Color.rgb(155, 155, 164));
            empty.setTextSize(13);
            empty.setPadding(dp(4), dp(10), dp(4), dp(18));
            if (showsOrigin) {
                empty.setMinHeight(dp(48));
                empty.setGravity(Gravity.CENTER);
                empty.setTextColor(AppearanceTheme.accent(this));
                empty.setBackground(BrowseUi.rounded(this, AppearanceTheme.surface(this), 12));
                if (isBunkrAlbumWatch()) empty.setText(R.string.shows_no_other_videos);
                else {
                    empty.setOnClickListener(v -> loadRelated());
                    ZeroChillMotion.installPressFeedback(empty);
                }
            }
            relatedContainer.addView(empty);
            return;
        }
        for (NativeContentItem item : items) {
            relatedContainer.addView(showsOrigin ? buildShowsPortraitCard(item) : buildRelatedCard(item),
                    marginParams(0, dp(showsOrigin ? 14 : 8)));
        }
    }

    private View buildShowsPortraitCard(NativeContentItem item) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClickable(true);
        column.setFocusable(true);
        column.setContentDescription("Play " + showsDisplayTitle(item));
        ZeroChillMotion.installPressFeedback(column);
        column.setOnClickListener(v -> { haptic(v); dispatchShowsSelection(item); });
        ImageView image = new WatchArtwork(this, artworkHistory.get(item.url));
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackground(BrowseUi.rounded(this, Color.rgb(18, 22, 27), 12));
        image.setClipToOutline(true);
        // The portrait list can be built while the device is in landscape.
        android.util.DisplayMetrics display = getResources().getDisplayMetrics();
        int width = Math.min(display.widthPixels, display.heightPixels) - dp(36);
        column.addView(image, new LinearLayout.LayoutParams(-1, Math.round(width * 9f / 16f)));
        showsThumbnails.put(image, item);
        TextView name = new TextView(this);
        name.setText(showsDisplayTitle(item));
        name.setTextColor(AppearanceTheme.primaryText(this));
        name.setTextSize(17);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setMaxLines(3);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(0, dp(6), 0, 0);
        column.addView(name);
        if (!clean(item.uploader).isEmpty()) {
            TextView channel = new TextView(this);
            channel.setText(item.uploader);
            channel.setTextColor(AppearanceTheme.secondaryText(this));
            channel.setTextSize(13);
            column.addView(channel);
        }
        return column;
    }

    private View buildRelatedCard(NativeContentItem item) {
        MaterialCardView card = new MaterialCardView(this);
        card.setCardBackgroundColor(oledEnabled() ? Color.rgb(9, 9, 11) : Color.rgb(23, 23, 27));
        card.setStrokeColor(oledEnabled() ? Color.rgb(29, 29, 33) : Color.rgb(49, 49, 57));
        card.setStrokeWidth(dp(1));
        card.setRadius(dp(14));
        card.setCardElevation(0f);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> {
            haptic(v);
            if (showsOrigin) dispatchShowsSelection(item);
            else playRelated(item);
        });

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(row, new MaterialCardView.LayoutParams(-1, -2));

        FrameLayout visual = new FrameLayout(this);
        row.addView(visual, new LinearLayout.LayoutParams(dp(146), dp(92)));
        ImageView image = new WatchArtwork(this, artworkHistory.get(item.url));
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackgroundColor(Color.rgb(18, 18, 21));
        visual.addView(image, new FrameLayout.LayoutParams(-1, -1));
        ImageView play = new ImageView(this);
        play.setImageResource(R.drawable.ic_player_play);
        play.setBackground(CinemaChrome.glass(this,18,false));
        play.setPadding(dp(5),dp(5),dp(5),dp(5));
        visual.addView(play, new FrameLayout.LayoutParams(dp(34),dp(34),Gravity.CENTER));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(11), dp(9), dp(10), dp(9));
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView name = new TextView(this);
        name.setText(showsDisplayTitle(item));
        name.setTextColor(Color.WHITE);
        name.setTextSize(14);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(name);

        ArrayList<String> info = new ArrayList<>();
        String viewLabel = ZeroChillSocialRepository.videoViewsLabel(item.url);
        if (!viewLabel.isEmpty()) info.add(viewLabel);
        if (!clean(item.uploader).isEmpty()) info.add(item.uploader);
        TextView meta = new TextView(this);
        meta.setText(TextUtils.join("  •  ", info));
        meta.setTextColor(Color.rgb(160, 160, 170));
        meta.setTextSize(11);
        meta.setMaxLines(1);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        meta.setPadding(0, dp(5), 0, 0);
        copy.addView(meta);

        relatedImages.put(item.url, image);
        String resolvedThumbnail = resolvedRelatedThumbnails.get(item.url);
        if (!clean(resolvedThumbnail).isEmpty()) {
            loadImage(image, resolvedThumbnail, item.url);
        } else if (!clean(item.imageUrl).isEmpty()) {
            loadImage(image, item.imageUrl, item.url);
        }
        requestRelatedThumbnail(item.url);
        return card;
    }

    private void requestRelatedThumbnail(String page) {
        if (page == null || page.isEmpty() || thumbnailResolvers == null || thumbnailResolvers.length == 0) {
            return;
        }
        if (XMegaDriveRepository.isXMegaDriveUrl(page)) return;
        if (resolvedRelatedThumbnails.containsKey(page)) return;
        if (!requestedRelatedThumbnails.add(page)) return;
        RenderedThumbnailResolver resolver =
                thumbnailResolvers[thumbnailResolverCursor++ % thumbnailResolvers.length];
        resolver.request(page);
    }

    private void onThumbnailResolved(String page, String imageUrl) {
        if (page == null || page.isEmpty()) return;
        if (imageUrl == null || imageUrl.isEmpty()) {
            requestedRelatedThumbnails.remove(page);
            return;
        }
        resolvedRelatedThumbnails.put(page, imageUrl);
        ImageView target = relatedImages.get(page);
        if (target == null) return;
        loadImage(target, imageUrl, page);
    }

    private void bindShowsThumbnails() {
        if (showsThumbnails.isEmpty() || isFinishing() || isDestroyed() || showsSavedOnExit) return;
        boolean rail = showsRailScroll.getVisibility() == View.VISIBLE;
        ViewGroup viewport = rail ? showsRailScroll : detailsScroll;
        if (viewport.getVisibility() != View.VISIBLE || viewport.getHeight() <= 0) return;
        int start = rail ? viewport.getScrollX() : viewport.getScrollY();
        int end = start + (rail ? viewport.getWidth() : viewport.getHeight());
        for (Map.Entry<ImageView, NativeContentItem> entry : showsThumbnails.entrySet()) {
            NativeContentItem item = entry.getValue();
            ImageView image = entry.getKey();
            if (item == null || image.getWidth() == 0 || image.getParent() == null
                    || (image.getParent().getParent() == showsLandscapeRail) != rail) continue;
            image.getDrawingRect(thumbnailBounds);
            viewport.offsetDescendantRectToMyCoords(image, thumbnailBounds);
            // Keep one adjacent thumbnail ready in either direction.
            int buffer = rail ? image.getWidth() : image.getHeight();
            if ((rail ? thumbnailBounds.right : thumbnailBounds.bottom) <= start - buffer
                    || (rail ? thumbnailBounds.left : thumbnailBounds.top) >= end + buffer) continue;
            entry.setValue(null); // A failure must not restart on every scroll event.
            if (!item.imageUrl.isEmpty()) loadImage(image, item.imageUrl, item.url);
            else image.setImageDrawable(showsThumbnailFallback());
        }
    }

    private android.graphics.drawable.Drawable showsThumbnailFallback() {
        android.graphics.drawable.LayerDrawable fallback = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{
                        new ColorDrawable(AppearanceTheme.raised(this)), getDrawable(R.drawable.ic_player_play)}) {
            // The full-bleed layer fills the tile. Never center-crop the play glyph itself.
            @Override public int getIntrinsicWidth() { return -1; }
            @Override public int getIntrinsicHeight() { return -1; }
        };
        fallback.setLayerSize(1, dp(28), dp(28));
        fallback.setLayerGravity(1, Gravity.CENTER);
        return fallback;
    }

    private void clearRelatedImageTargets() {
        if (!showsThumbnails.isEmpty()) {
            com.bumptech.glide.RequestManager manager = Glide.with(getApplicationContext());
            for (ImageView image : showsThumbnails.keySet()) manager.clear(image);
        }
        showsThumbnails.clear();
        for (ImageView image : relatedImages.values()) {
            if (image == null) continue;
            try {
                Glide.with(image).clear(image);
            } catch (Exception ignored) {
            }
        }
        relatedImages.clear();
    }

    private void loadImage(ImageView view, String imageUrl, String referer) {
        Object source = imageUrl.startsWith("file://") ? imageUrl : withHeaders(imageUrl, referer);
        try {
            Glide.with(view)
                    .load(source)
                    .centerCrop()
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .dontAnimate()
                    .transition(view == startupPoster
                            ? new com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions().dontTransition()
                            : ThumbnailFades.thumbnail())
                    .placeholder(new ColorDrawable(Color.rgb(18, 18, 21)))
                    .error(showsOrigin && view != startupPoster ? showsThumbnailFallback()
                            : new ColorDrawable(Color.rgb(18, 18, 21)))
                    .into(view);
        } catch (Exception ignored) {
        }
    }

    private GlideUrl withHeaders(String imageUrl, String referer) {
        String agent = THUMB_UA;
        if (XMegaDriveRepository.isXMegaDriveUrl(imageUrl)
                || XMegaDriveRepository.isXMegaDriveUrl(referer)) {
            String session = XMegaDriveBrowserFetch.sessionUserAgent();
            if (session != null && !session.trim().isEmpty()) agent = session.trim();
        }
        LazyHeaders.Builder headers = new LazyHeaders.Builder()
                .addHeader("User-Agent", agent)
                .addHeader("Referer", referer == null || referer.isEmpty() ? SITE : referer)
                .addHeader("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8");
        try {
            String c = CookieManager.getInstance().getCookie(imageUrl);
            if ((c == null || c.isEmpty()) && referer != null) c = CookieManager.getInstance().getCookie(referer);
            if (c != null && !c.isEmpty()) headers.addHeader("Cookie", c);
        } catch (Exception ignored) {
        }
        return new GlideUrl(imageUrl, headers.build());
    }

    // A single persisted handoff into the existing related-video switch, not a second player queue.
    private static final String SHOWS_NEXT = "shows_play_next";
    private boolean showsNextResolving;

    static void setShowsPlayNext(android.content.Context context, NativeContentItem item, String source, String feed) {
        if (!ShowsEpisodePlayback.playable(item)) return;
        try {
            org.json.JSONObject value = ContentItemCodec.encode(item).put("source", source).put("feed", feed);
            context.getSharedPreferences("player_positions", MODE_PRIVATE).edit()
                    .putString(SHOWS_NEXT, value.toString()).apply();
        } catch (org.json.JSONException ignored) { }
    }

    static org.json.JSONObject pendingShowsNext(android.content.Context context, String currentUrl) {
        String raw = context.getSharedPreferences("player_positions", MODE_PRIVATE).getString(SHOWS_NEXT, "");
        try {
            org.json.JSONObject value = new org.json.JSONObject(raw);
            NativeContentItem next = ContentItemCodec.decode(value);
            if (!ShowsEpisodePlayback.playable(next)) return null;
            if (next.url.equals(currentUrl)) {
                clearShowsNext(context, raw);
                return null;
            }
            return value;
        } catch (org.json.JSONException ignored) { return null; }
    }

    static void clearShowsNext(android.content.Context context, String expected) {
        android.content.SharedPreferences prefs = context.getSharedPreferences("player_positions", MODE_PRIVATE);
        if (expected.equals(prefs.getString(SHOWS_NEXT, ""))) prefs.edit().remove(SHOWS_NEXT).apply();
    }

    private void playPendingShowsNext() {
        if (showsOrigin) return;
        if ((!manualLandscapeFullscreen && !showsOrigin) || !recoveryResumed || showsNextResolving
                || relatedTransitionRunning || isFinishing() || isDestroyed()) return;
        org.json.JSONObject next = pendingShowsNext(this, pageUrl);
        if (next != null) playRelated(ContentItemCodec.decode(next), next);
    }

    private void playRelated(NativeContentItem item) {
        playRelated(item, null);
    }

    void dispatchShowsSelection(NativeContentItem item) {
        playRelated(item);
    }

    void acceptShowsResolved(NativeContentItem item, CrazyShitRepository.StreamInfo resolved) {
        if (!showsOrigin || item == null || resolved == null || resolved.mediaUrl == null ||
                resolved.mediaUrl.isEmpty()) return;
        cancelShowsCountdown();
        // A related selection may finish before the initial deferred source. The old
        // callback must never replace this episode or expose its retry button.
        deferredShowsResolveGeneration++;
        deferredShowsResolve = false;
        getIntent().putExtra(EXTRA_DEFERRED_SHOWS_RESOLVE, false);
        if (showsRetry != null) showsRetry.setVisibility(View.GONE);
        if (startupPoster != null) {
            startupPoster.setOnClickListener(null);
            startupPoster.setClickable(false);
        }
        if (!showsCompleted) savePlaybackState(false);
        mediaUrl = resolved.mediaUrl;
        pageUrl = item.url;
        onlyFapContent = null;
        onlyFapCreator = null;
        onlyFapSession = "";
        mediaReferer = resolved.requestReferer;
        String thumbnail = resolvedRelatedThumbnails.get(item.url);
        posterUrl = clean(thumbnail).isEmpty() ? clean(item.imageUrl) : clean(thumbnail);
        title = clean(item.title).isEmpty() ? resolved.title : item.title;
        views = clean(item.views);
        uploader = clean(item.uploader);
        comments = clean(item.comments);
        if (XMegaDriveRepository.isXMegaDriveUrl(item.url))
            userAgent = XMegaDriveBrowserFetch.sessionUserAgent();
        else userAgent = defaultUserAgent();
        cookies = cookiesFor(mediaUrl, pageUrl);
        requestedStartPosition = -1L;
        showsCompleted = false;
        showsCountdownCancelled = false;
        showsResumeAfterStop = false;
        showsVisited.add(item.url);
        showsAlbumEmptyPages = 0;
        showsAlbumLoadFailed = false;
        syncShowsPlaybackIntent();
        updateMetadataUi();
        buildPlayer(-1L);
        if (detailsScroll != null) detailsScroll.scrollTo(0, 0);
        renderShowsRelated();
    }

    private void playRelated(NativeContentItem item, org.json.JSONObject queued) {
        if (item == null || item.url == null || item.url.isEmpty() || relatedTransitionRunning) return;
        if (showsOrigin) cancelShowsCountdown();
        loading.setVisibility(View.VISIBLE);
        if (queued != null) showsNextResolving = true;
        final int requestGeneration = ++relatedPlayGeneration;
        io.execute(() -> {
            CrazyShitRepository.StreamInfo stream = null;
            Exception resolveError = null;
            try {
                stream = PlayableSourceRouter.resolve(this, item.url);
            } catch (Exception error) {
                resolveError = error;
            }
            CrazyShitRepository.StreamInfo resolved = stream;
            Throwable failure = resolveError;
            runOnUiThread(() -> {
                if (queued != null) showsNextResolving = false;
                if (showsSavedOnExit || isFinishing() || isDestroyed() ||
                        requestGeneration != relatedPlayGeneration) return;
                if (queued != null && !queued.toString().equals(getSharedPreferences("player_positions", MODE_PRIVATE)
                        .getString(SHOWS_NEXT, ""))) {
                    loading.setVisibility(View.GONE);
                    playPendingShowsNext();
                    return;
                }
                if (queued != null && !recoveryResumed) { loading.setVisibility(View.GONE); return; }
                loading.setVisibility(View.GONE);
                if (resolved == null || resolved.mediaUrl == null || resolved.mediaUrl.isEmpty()) {
                    if (BunkrMaintenanceUi.showIfConfirmed(this, item.url, failure,
                            () -> playRelated(item, queued))) return;
                    ZeroChillToast.makeText(
                            this,
                            "Couldn't resolve that related video natively right now.",
                            ZeroChillToast.LENGTH_SHORT
                    ).show();
                    return;
                }
                if (showsOrigin) {
                    if (queued != null) {
                        clearShowsNext(this, queued.toString());
                        source = queued.optString("source", source);
                        relatedFeedUrl = queued.optString("feed", relatedFeedUrl);
                    }
                    acceptShowsResolved(item, resolved);
                    return;
                }
                if (!showsOrigin) pushCurrentVideo();
                if (!showsOrigin || !showsCompleted) savePlaybackState(false);
                Runnable swap = () -> {
                    if (queued != null) {
                        clearShowsNext(this, queued.toString());
                        source = queued.optString("source", source);
                        relatedFeedUrl = queued.optString("feed", relatedFeedUrl);
                    }
                    mediaUrl = resolved.mediaUrl;
                    pageUrl = item.url;
                    onlyFapContent = item;
                    onlyFapCreator = null;
                    onlyFapSession = "";
                    mediaReferer = resolved.requestReferer;
                    String resolvedPoster = resolvedRelatedThumbnails.get(item.url);
                    posterUrl = clean(resolvedPoster).isEmpty() ? clean(item.imageUrl) : clean(resolvedPoster);
                    title = clean(item.title).isEmpty() ? resolved.title : item.title;
                    views = clean(item.views);
                    uploader = clean(item.uploader);
                    comments = clean(item.comments);
                    userAgent = defaultUserAgent();
                    cookies = cookiesFor(mediaUrl, pageUrl);
                    requestedStartPosition = -1L;
                    showsCompleted = false;
                    if (showsOrigin || queued != null) syncShowsPlaybackIntent();
                    updateMetadataUi();
                    buildPlayer(-1L);
                    if (detailsScroll != null) detailsScroll.smoothScrollTo(0, 0);
                    if (showsOrigin) renderShowsRelated();
                    else loadRelated();
                };
                if (showsOrigin) swap.run();
                else if (queued == null) animateRelatedTransition(true, swap);
                else swap.run();
            });
        });
    }

    private void syncShowsPlaybackIntent() {
        getIntent().putExtra(PlayerActivity.EXTRA_MEDIA_URL, mediaUrl)
                .putExtra(PlayerActivity.EXTRA_PAGE_URL, pageUrl)
                .putExtra(PlayerActivity.EXTRA_TITLE, title)
                .putExtra(EXTRA_POSTER_URL, posterUrl)
                .putExtra(EXTRA_SOURCE, source)
                .putExtra(EXTRA_RELATED_FEED_URL, relatedFeedUrl)
                .putExtra(EXTRA_MEDIA_REFERER, mediaReferer)
                .putExtra(EXTRA_VIEWS, views).putExtra(EXTRA_UPLOADER, uploader)
                .putExtra(EXTRA_COMMENTS, comments)
                .putExtra(PlayerActivity.EXTRA_USER_AGENT, userAgent)
                .putExtra(PlayerActivity.EXTRA_COOKIES, cookies)
                .putExtra(PlayerActivity.EXTRA_START_POSITION, -1L);
    }

    private void pushCurrentVideo() {
        if (mediaUrl == null || mediaUrl.isEmpty()) return;
        long position = player == null ? 0L : Math.max(0L, player.getCurrentPosition());
        relatedHistory.addLast(new VideoHistoryEntry(
                mediaUrl,
                pageUrl,
                title,
                views,
                uploader,
                comments,
                userAgent,
                cookies,
                mediaReferer,
                posterUrl,
                position,
                capturePlayerFrame(), currentContent(), source, relatedFeedUrl
        ));
        while (relatedHistory.size() > RELATED_HISTORY_LIMIT) {
            recycleHistoryPreview(relatedHistory.removeFirst());
        }
    }

    private boolean restorePreviousRelatedVideo(boolean animate) {
        if (relatedTransitionRunning || relatedHistory.isEmpty()) return false;
        if (animate && canAnimateRelatedTransition()) {
            animateRelatedTransition(false, this::restorePreviousRelatedVideoNow);
            return true;
        }
        return restorePreviousRelatedVideoNow();
    }

    private boolean restorePreviousRelatedVideoNow() {
        VideoHistoryEntry previous = relatedHistory.pollLast();
        if (previous == null) return false;

        relatedPlayGeneration++;
        savePlaybackState(false);
        loading.setVisibility(View.GONE);
        mediaUrl = previous.mediaUrl;
        pageUrl = previous.pageUrl;
        onlyFapContent = previous.content;
        onlyFapCreator = null;
        onlyFapSession = "";
        title = previous.title;
        views = previous.views;
        uploader = previous.uploader;
        comments = previous.comments;
        userAgent = previous.userAgent;
        cookies = previous.cookies;
        mediaReferer = previous.mediaReferer;
        posterUrl = previous.posterUrl;
        source = previous.source;
        relatedFeedUrl = previous.relatedFeedUrl;
        if (manualLandscapeFullscreen || showsOrigin) syncShowsPlaybackIntent();
        requestedStartPosition = previous.positionMs;
        updateMetadataUi();
        buildPlayer(previous.positionMs);
        if (detailsScroll != null) detailsScroll.smoothScrollTo(0, 0);
        loadRelated();
        recycleHistoryPreview(previous);
        return true;
    }

    private Bitmap capturePlayerFrame() {
        TextureView texture = findTextureView(legacyVideoLayout == null ? playerView : legacyVideoLayout);
        if (texture == null || !texture.isAvailable() || texture.getWidth() <= 0 || texture.getHeight() <= 0) {
            return null;
        }
        int targetWidth = Math.min(texture.getWidth(), 480);
        int targetHeight = Math.max(1, Math.round(texture.getHeight() * (targetWidth / (float) texture.getWidth())));
        Bitmap frame = null;
        try {
            frame = texture.getBitmap(targetWidth, targetHeight);
            if (frame == null) return null;
            Bitmap compact = frame.copy(Bitmap.Config.RGB_565, false);
            if (compact == null) return frame;
            frame.recycle();
            return compact;
        } catch (Throwable ignored) {
            if (frame != null && !frame.isRecycled()) frame.recycle();
            return null;
        }
    }

    private TextureView findTextureView(View candidate) {
        if (candidate instanceof TextureView) return (TextureView) candidate;
        if (!(candidate instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) candidate;
        for (int i = 0; i < group.getChildCount(); i++) {
            TextureView texture = findTextureView(group.getChildAt(i));
            if (texture != null) return texture;
        }
        return null;
    }

    private void recycleHistoryPreview(VideoHistoryEntry entry) {
        if (entry == null || entry.previewBitmap == null || entry.previewBitmap.isRecycled()) return;
        entry.previewBitmap.recycle();
    }

    boolean canPreviewRelatedBack() {
        return !minimizing
                && !portraitFullscreen
                && root != null
                && shell != null
                && getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE
                && !relatedHistory.isEmpty();
    }

    boolean startRelatedBackPreview(boolean fromRight) {
        if (!canPreviewRelatedBack()) return false;
        VideoHistoryEntry previous = relatedHistory.peekLast();
        if (previous == null) return false;

        clearRelatedBackPreviewLayer();
        resetRelatedBackForeground();
        relatedBackPreviewEntry = previous;
        relatedBackDirection = fromRight ? -1f : 1f;

        FrameLayout preview = new FrameLayout(this);
        preview.setBackgroundColor(oledEnabled() ? Color.BLACK : Color.rgb(13, 13, 15));
        preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);

        FrameLayout mediaPreview = new FrameLayout(this);
        mediaPreview.setBackgroundColor(Color.BLACK);
        FrameLayout.LayoutParams mediaParams = new FrameLayout.LayoutParams(-1, portraitPlayerHeight());
        mediaParams.topMargin = shell.getPaddingTop();
        preview.addView(mediaPreview, mediaParams);

        Bitmap bitmap = previous.previewBitmap;
        if (bitmap != null && !bitmap.isRecycled()) {
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setImageBitmap(bitmap);
            mediaPreview.addView(image, new FrameLayout.LayoutParams(-1, -1));
            relatedBackPreviewImage = image;
        }

        LinearLayout destination = new LinearLayout(this);
        destination.setOrientation(LinearLayout.VERTICAL);
        destination.setPadding(dp(16), dp(15), dp(16), dp(30));
        FrameLayout.LayoutParams destinationParams = new FrameLayout.LayoutParams(-1, -1);
        destinationParams.topMargin = shell.getPaddingTop() + portraitPlayerHeight();
        preview.addView(destination, destinationParams);

        TextView destinationTitle = new TextView(this);
        destinationTitle.setText(previous.title == null || previous.title.isEmpty() ? "Previous video" : previous.title);
        destinationTitle.setTextColor(Color.WHITE);
        destinationTitle.setTextSize(21);
        destinationTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        destination.addView(destinationTitle, new LinearLayout.LayoutParams(-1, -2));

        TextView destinationMeta = new TextView(this);
        StringBuilder previewMeta = new StringBuilder();
        if (previous.uploader != null && !previous.uploader.isEmpty()) previewMeta.append(previous.uploader);
        String count = ZeroChillSocialRepository.videoViewsLabel(previous.pageUrl);
        if (!count.isEmpty()) {
            if (previewMeta.length() > 0) previewMeta.append("  •  ");
            previewMeta.append(count);
        }
        destinationMeta.setText(previewMeta);
        destinationMeta.setTextColor(Color.rgb(165, 165, 174));
        destinationMeta.setTextSize(12);
        destinationMeta.setPadding(0, dp(6), 0, dp(18));
        destination.addView(destinationMeta, new LinearLayout.LayoutParams(-1, -2));

        TextView destinationRelated = new TextView(this);
        destinationRelated.setText("Related videos");
        destinationRelated.setTextColor(Color.WHITE);
        destinationRelated.setTextSize(18);
        destinationRelated.setTypeface(null, android.graphics.Typeface.BOLD);
        destination.addView(destinationRelated, new LinearLayout.LayoutParams(-1, -2));

        preview.setAlpha(0.45f);
        preview.setScaleX(0.985f);
        preview.setScaleY(0.985f);
        preview.setTranslationX(-relatedBackDirection * dp(18));
        root.addView(preview, 0, new FrameLayout.LayoutParams(-1, -1));
        relatedBackPreviewLayer = preview;
        return true;
    }

    void updateRelatedBackPreview(float progress, boolean fromRight) {
        if (relatedBackPreviewLayer == null || relatedBackPreviewEntry == null) return;
        float p = Math.max(0f, Math.min(1f, progress));
        float eased = 1f - (1f - p) * (1f - p);
        relatedBackDirection = fromRight ? -1f : 1f;

        shell.animate().cancel();
        shell.setPivotX(fromRight ? shell.getWidth() : 0f);
        shell.setPivotY(shell.getHeight() * 0.5f);
        float travel = Math.max(dp(48), root.getWidth() * 0.24f);
        shell.setTranslationX(relatedBackDirection * travel * eased);
        float foregroundScale = 1f - (0.04f * eased);
        shell.setScaleX(foregroundScale);
        shell.setScaleY(foregroundScale);
        shell.setAlpha(1f - (0.05f * eased));

        relatedBackPreviewLayer.animate().cancel();
        relatedBackPreviewLayer.setAlpha(0.45f + (0.55f * eased));
        float previewScale = 0.985f + (0.015f * eased);
        relatedBackPreviewLayer.setScaleX(previewScale);
        relatedBackPreviewLayer.setScaleY(previewScale);
        relatedBackPreviewLayer.setTranslationX(-relatedBackDirection * dp(18) * (1f - eased));
    }

    void cancelRelatedBackPreview() {
        if (shell != null) {
            shell.animate().cancel();
            shell.animate()
                    .translationX(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(150L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

        FrameLayout preview = relatedBackPreviewLayer;
        relatedBackPreviewEntry = null;
        if (preview == null) return;
        preview.animate().cancel();
        preview.animate()
                .alpha(0f)
                .translationX(-relatedBackDirection * dp(18))
                .setDuration(130L)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (relatedBackPreviewLayer == preview) clearRelatedBackPreviewLayer();
                })
                .start();
    }

    void commitRelatedBackPreview() {
        VideoHistoryEntry expected = relatedBackPreviewEntry;
        if (expected == null || relatedHistory.peekLast() != expected || shell == null || root == null) {
            abortRelatedBackPreview();
            handleBack();
            return;
        }

        relatedBackPreviewEntry = null;
        shell.animate().cancel();
        shell.animate()
                .translationX(relatedBackDirection * Math.max(dp(64), root.getWidth() * 0.34f))
                .scaleX(0.955f)
                .scaleY(0.955f)
                .alpha(0.9f)
                .setDuration(90L)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    clearRelatedBackPreviewLayer();
                    boolean restored = restorePreviousRelatedVideo(false);
                    resetRelatedBackForeground();
                    if (!restored) handleBack();
                })
                .start();
    }

    void abortRelatedBackPreview() {
        relatedBackPreviewEntry = null;
        clearRelatedBackPreviewLayer();
        resetRelatedBackForeground();
    }

    private void clearRelatedBackPreviewLayer() {
        FrameLayout preview = relatedBackPreviewLayer;
        if (preview != null) {
            preview.animate().cancel();
            if (relatedBackPreviewImage != null) relatedBackPreviewImage.setImageDrawable(null);
            if (root != null) root.removeView(preview);
        }
        relatedBackPreviewLayer = null;
        relatedBackPreviewImage = null;
    }

    private void resetRelatedBackForeground() {
        if (shell == null) return;
        shell.animate().cancel();
        shell.setTranslationX(0f);
        shell.setScaleX(1f);
        shell.setScaleY(1f);
        shell.setAlpha(1f);
    }

    private void openComments() {
        if (pageUrl.isEmpty() || !supportsComments()) return;
        SocialContentContextStore.remember(this, currentContent());
        if (activeComments != null && activeComments.isShowing()) return;
        showCommentSheet(socialEntry ? socialFocusCommentId : "", socialEntry && socialAutoReply);
        socialFocusCommentId = "";
        socialAutoReply = false;
    }

    private void showCommentSheet(String focusId, boolean reply) {
        final InlineCommentsDialog[] opened = new InlineCommentsDialog[1];
        opened[0] = new InlineCommentsDialog(this, pageUrl, title, comments, focusId, reply,
                new InlineCommentsDialog.ResizeListener() {
                    @Override public void onSheetTopChanged(int top) { }
                    @Override public void onSheetClosed() {
                        if (activeComments == opened[0]) activeComments = null;
                        if (!isFinishing() && !isDestroyed()) refreshCommentCount(true);
                    }
                });
        activeComments = opened[0];
        activeComments.show();
    }

    boolean openSocialCommentsIfCurrent(String targetPageUrl, String commentId, boolean reply) {
        if (!ZeroChillSocialRepository.contentKey(targetPageUrl).equals(ZeroChillSocialRepository.contentKey(pageUrl)) || !supportsComments()) return false;
        if (activeComments != null && activeComments.isShowing()) activeComments.dismiss();
        showCommentSheet(commentId, reply);
        return true;
    }

    void prepareForSocialNavigation() {
        socialNavigationPendingReturn = true;
        socialReturnPlayWhenReady = player != null && player.getPlayWhenReady();
        if (player != null) player.pause();
    }

    private void refreshVideoLikeState(boolean force) {
        if (videoLikeButton == null) return;
        String target = pageUrl == null ? "" : pageUrl.trim();
        if (target.isEmpty()) {
            videoLikeButton.setEnabled(false);
            videoLikeButton.setText(" ");
            videoLikeButton.setTextColor(Color.TRANSPARENT);
            videoLikeButton.setCompoundDrawablesWithIntrinsicBounds(
                    0, R.drawable.ic_action_heart_outline, 0, 0
            );
            videoLikeButton.setCompoundDrawableTintList(ColorStateList.valueOf(Color.WHITE));
            return;
        }
        final String summaryOwner = ZeroChillSessionStore.currentUserId(this);
        if (!summaryOwner.equals(videoLikeOwner)) {
            videoLikeOwner = summaryOwner;
            pendingVideoLikeUrl = "";
            videoLiked = false; videoLikeCount = 0; updateVideoLikeButton();
            force = true;
        }
        if (!pendingVideoLikeUrl.isEmpty() && !target.equals(pendingVideoLikeUrl)) pendingVideoLikeUrl = "";
        if (target.equals(pendingVideoLikeUrl)) return;
        if (!force && target.equals(videoLikePageUrl)) return;

        if (showsOrigin && !target.equals(videoLikePageUrl)) {
            videoLiked = false;
            videoLikeCount = 0;
            updateVideoLikeButton();
        }
        videoLikePageUrl = target;
        int generation = ++videoLikeRequestGeneration;
        videoLikeLoader.load(this, target, (state, error) ->
                runOnUiThread(() -> {
                    if (!summaryOwner.equals(ZeroChillSessionStore.currentUserId(this))
                            || generation != videoLikeRequestGeneration || !target.equals(pageUrl)) return;
                    if (error != null || state == null) return;
                    videoLiked = state.liked;
                    if (state.countKnown) videoLikeCount = state.count;
                    updateVideoViewMetadata();
                    updateVideoLikeButton();
                })
        );
    }

    private void updateVideoLikeButton() {
        if (videoLikeButton != null) {
            videoLikeButton.setCompoundDrawablesWithIntrinsicBounds(
                    0,
                    videoLiked ? R.drawable.ic_action_heart_filled : R.drawable.ic_action_heart_outline,
                    0,
                    0
            );
            videoLikeButton.setCompoundDrawableTintList(ColorStateList.valueOf(
                    videoLiked ? AppearanceTheme.accent(this) : Color.WHITE
            ));
            boolean showCount = videoLikeCount > 0;
            videoLikeButton.setText(showCount ? String.valueOf(videoLikeCount)
                    : getString(videoLiked ? R.string.shows_liked : R.string.shows_like));
            videoLikeButton.setTextColor(videoLiked ? AppearanceTheme.accent(this) : AppearanceTheme.secondaryText(this));
            videoLikeButton.setEnabled(!pageUrl.equals(pendingVideoLikeUrl));
            videoLikeButton.setContentDescription(
                    videoLiked ? "Unlike this video" : "Like this video"
            );
        }
        if (showsLandscapeLike != null) {
            showsLandscapeLike.setCompoundDrawablesWithIntrinsicBounds(0,
                    videoLiked ? R.drawable.ic_action_heart_filled : R.drawable.ic_action_heart_outline, 0, 0);
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(showsLandscapeLike,
                    ColorStateList.valueOf(videoLiked ? AppearanceTheme.accent(this) : Color.WHITE));
            showsLandscapeLike.setContentDescription(videoLiked ? "Unlike this video" : "Like this video");
            showsLandscapeLike.setEnabled(!pageUrl.equals(pendingVideoLikeUrl));
        }
        if (fullscreenControls != null) fullscreenControls.syncLiked(videoLiked, !pageUrl.equals(pendingVideoLikeUrl));
    }

    private void setVideoLikeEnabled(boolean enabled) {
        if (videoLikeButton != null) videoLikeButton.setEnabled(enabled);
        if (showsLandscapeLike != null) showsLandscapeLike.setEnabled(enabled);
        if (fullscreenControls != null) fullscreenControls.syncLiked(videoLiked, enabled);
    }

    private void refreshCommentCount(boolean force) {
        if (commentButton == null) return;
        String target = pageUrl == null ? "" : pageUrl.trim();
        if (target.isEmpty()) {
            commentButton.setText(" ");
            commentButton.setTextColor(Color.TRANSPARENT);
            commentButton.setEnabled(false);
            return;
        }
        final String summaryOwner = ZeroChillSessionStore.currentUserId(this);
        if (!summaryOwner.equals(commentCountOwner)) {
            commentCountOwner = summaryOwner;
            commentCount = 0; updateCommentButton();
            force = true;
        }
        if (!force && target.equals(commentCountPageUrl)) return;

        commentCountPageUrl = target;
        commentButton.setText(R.string.shows_comments);
        commentButton.setTextColor(AppearanceTheme.secondaryText(this));
        commentButton.setContentDescription("Open comments");
        commentButton.setEnabled(true);
        int generation = ++commentCountRequestGeneration;
        ZeroChillSocialRepository.loadCommentCount(this, target, (count, error) ->
                runOnUiThread(() -> {
                    if (!summaryOwner.equals(ZeroChillSessionStore.currentUserId(this))
                            || isFinishing() || isDestroyed()) return;
                    if (generation != commentCountRequestGeneration || !target.equals(pageUrl)) return;
                    if (error != null || count == null) return;
                    commentCount = count;
                    updateCommentButton();
                })
        );
    }

    private void updateCommentButton() {
        if (commentButton == null) return;
        commentButton.setCompoundDrawablesWithIntrinsicBounds(
                0, R.drawable.ic_action_comments, 0, 0
        );
        commentButton.setCompoundDrawableTintList(ColorStateList.valueOf(Color.WHITE));
        commentButton.setText(commentCount > 0 ? String.valueOf(commentCount) : getString(R.string.shows_comments));
        commentButton.setTextColor(Color.rgb(238, 238, 242));
        commentButton.setEnabled(true);
        commentButton.setContentDescription(
                commentCount == 1 ? "Open 1 comment" : "Open " + commentCount + " comments"
        );
    }

    private void updateWatchLaterButton() {
        if (watchLaterButton == null) return;
        boolean saved = pageUrl != null && !pageUrl.isEmpty() && FavoriteStore.contains(this, pageUrl);
        watchLaterButton.setCompoundDrawablesWithIntrinsicBounds(
                0,
                saved ? R.drawable.ic_nav_saved : R.drawable.ic_action_save_outline,
                0,
                0
        );
        watchLaterButton.setCompoundDrawableTintList(ColorStateList.valueOf(
                saved ? AppearanceTheme.accent(this) : Color.WHITE
        ));
        watchLaterButton.setText(getString(saved ? R.string.shows_saved : R.string.shows_save));
        watchLaterButton.setTextColor(saved ? AppearanceTheme.accent(this) : AppearanceTheme.secondaryText(this));
        watchLaterButton.setContentDescription(
                showsOrigin ? (saved ? "Saved to Watch Later, save options" : "Save options")
                        : (saved ? "Remove from Watch Later" : "Save to Watch Later")
        );
        if (showsLandscapeSave != null) {
            showsLandscapeSave.setCompoundDrawablesWithIntrinsicBounds(0,
                    saved ? R.drawable.ic_nav_saved : R.drawable.ic_action_save_outline, 0, 0);
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(showsLandscapeSave,
                    ColorStateList.valueOf(saved ? AppearanceTheme.accent(this) : Color.WHITE));
            showsLandscapeSave.setContentDescription(watchLaterButton.getContentDescription());
        }
    }

    private int beginVideoLikeWrite(String target) {
        pendingVideoLikeUrl = target;
        return ++videoLikeRequestGeneration;
    }

    private void toggleVideoLike() {
        if (pageUrl == null || pageUrl.trim().isEmpty() || pageUrl.equals(pendingVideoLikeUrl)) return;
        if (!ZeroChillAccountRepository.hasStoredSession(this)) {
            startActivity(new Intent(this, ZeroChillAccountActivity.class));
            return;
        }

        String target = pageUrl;
        final String owner = ZeroChillSessionStore.currentUserId(this);
        boolean wasLiked = videoLiked;
        int oldCount = videoLikeCount;
        int generation = beginVideoLikeWrite(target);
        if (BuildConfig.ZEROCHILL_V7_TRAFFIC) {
            videoLiked = !wasLiked;
            videoLikeCount = Math.max(0, oldCount + (wasLiked ? -1 : 1));
            updateVideoLikeButton();
        }
        setVideoLikeEnabled(false);
        ZeroChillSocialRepository.toggleVideoLike(this, currentContent(), wasLiked, (state, error) ->
                runOnUiThread(() -> {
                    if (generation != videoLikeRequestGeneration || !target.equals(pageUrl)) return;
                    pendingVideoLikeUrl = "";
                    setVideoLikeEnabled(true);
                    if (!owner.equals(ZeroChillSessionStore.currentUserId(this))) {
                        videoLiked = false; videoLikeCount = 0; updateVideoLikeButton();
                        refreshVideoLikeState(true);
                        return;
                    }
                    if (error != null || state == null) {
                        if (BuildConfig.ZEROCHILL_V7_TRAFFIC) {
                            videoLiked = wasLiked; videoLikeCount = oldCount; updateVideoLikeButton();
                        }
                        ZeroChillToast.makeText(
                                this,
                                error == null ? "Unable to update the like." : error.getMessage(),
                                ZeroChillToast.LENGTH_LONG
                        ).show();
                        return;
                    }
                    videoLikePageUrl = target;
                    videoLiked = state.liked;
                    if (state.countKnown) videoLikeCount = state.count;
                    updateVideoLikeButton();
                })
        );
    }

    private void showSaveOptions() {
        if (!showsOrigin) {
            toggleWatchLater();
            return;
        }
        NativeContentItem target = currentContent();
        saveMenu.show(this, target, () -> toggleWatchLater(target), () -> {
            if (!isFinishing() && !isDestroyed() && fullscreenControls != null && fullscreenChromeActive)
                fullscreenControls.show();
        });
    }

    private void toggleWatchLater() {
        toggleWatchLater(currentContent());
    }

    private void toggleWatchLater(NativeContentItem target) {
        if (target == null || target.url.isEmpty()) return;
        LibrarySaveActions.toggleWatchLater(this, target, () -> {
            if (!target.url.equals(pageUrl)) return;
            updateWatchLaterButton();
            if (fullscreenControls != null)
                fullscreenControls.syncSaved(FavoriteStore.contains(this, pageUrl), showsOrigin);
        });
    }

    private void sharePage() {
        showPlayerMenu();
    }

    private CrazyShitRepository.StreamInfo shareStream() {
        return new CrazyShitRepository.StreamInfo(mediaUrl, pageUrl, title, mediaReferer);
    }

    private void showPlayerMenu() {
        String saveTitle = FavoriteStore.contains(this, pageUrl)
                ? "Remove from Watch Later"
                : "Watch Later";
        NativeContentItem target = currentContent();
        ArrayList<VideoActionSheet.Action> actions = new ArrayList<>();
        actions.add(VideoActionSheet.action(R.drawable.ic_action_download, "Download",
                "Save this video for offline playback", this::downloadCurrentVideo));
        actions.add(VideoActionSheet.action(R.drawable.ic_more_library, saveTitle,
                "Keep this video in your library", () -> toggleWatchLater(target)));
        if (showsOrigin) actions.add(VideoActionSheet.action(R.drawable.ic_more_library, "Collections",
                "Organize your saved content", () -> saveMenu.showCollections(this, target, () -> {
                    if (!isFinishing() && !isDestroyed() && fullscreenControls != null && fullscreenChromeActive)
                        fullscreenControls.show();
                })));
        actions.add(VideoActionSheet.action(R.drawable.ic_action_speed, "Speed",
                "Choose from 0.5× to 2×", this::showSpeedMenu));
        actions.add(VideoActionSheet.action(R.drawable.ic_more_view_style, "Fit / Fill / Zoom",
                "Choose how the video fills the player", this::showResizeMenu));
        actions.add(VideoActionSheet.action(R.drawable.ic_more_view_style,
                effects.ambientEnabled() ? "Use OLED black" : "Use ambient edges",
                "Set the background around fitted video", effects::toggleAmbient));
        if (isBunkrAlbumWatch()) actions.add(VideoActionSheet.action(
                R.drawable.ic_action_link, "Original filename", title,
                () -> BunkrAlbumTitles.showOriginal(this, currentContent())));
        if (supportsComments()) {
            actions.add(VideoActionSheet.action(
                    R.drawable.ic_action_comments,
                    "Comments",
                    "Read and reply without leaving the video",
                    this::openComments
            ));
        }
        if (!manualLandscapeFullscreen && !showsOrigin) actions.add(VideoActionSheet.action(
                R.drawable.ic_more_website,
                "Open source website",
                "Open the original video page",
                () -> openWebsite(pageUrl)
        ));
        if (!showsOrigin &&
                getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE) {
            if (portraitVideo) {
                actions.add(VideoActionSheet.action(
                        portraitFullscreen
                                ? R.drawable.ic_action_fullscreen_exit
                                : R.drawable.ic_action_fullscreen,
                        portraitFullscreen ? "Exit portrait fullscreen" : "Portrait fullscreen",
                        portraitFullscreen
                                ? "Return to the video details"
                                : "Fill the screen without rotating",
                        () -> setPortraitFullscreen(!rotatableFullscreen)
                ));
            }
            if (canDock()) actions.add(VideoActionSheet.action(
                    R.drawable.ic_action_minimize,
                    "Minimize",
                    "Keep playing while you browse",
                    this::minimizeFromMenu
            ));
            if (!portraitVideo) {
                actions.add(VideoActionSheet.action(
                        R.drawable.ic_action_fullscreen,
                        "Fullscreen",
                        "Allow rotation while the video stays fullscreen",
                        () -> setRotatableFullscreen(true)
                ));
            }
        }

        ShitTokShareSheet.share(this, target, shareStream(),
                VideoActionSheet.section("VIDEO ACTIONS", actions.toArray(new VideoActionSheet.Action[0])));
    }

    private void downloadCurrentVideo() {
        VideoDownloadStore.downloadKnown(
                this,
                currentContent(),
                mediaUrl,
                userAgent,
                cookies,
                mediaReferer
        );
    }

    private boolean isEfukt() {
        return NativeFeedBrowserActivity.SOURCE_EFUKT.equals(source) || EfuktRepository.isEfuktUrl(pageUrl);
    }

    private boolean isBunkr() {
        return NativeFeedBrowserActivity.SOURCE_BUNKR.equals(source) || BunkrRepository.isBunkrUrl(pageUrl);
    }

    private boolean isKaotic() {
        return "kaotic".equals(source) || WebVideoSourceRepository.isKaoticUrl(pageUrl);
    }

    private boolean isBaddieHub() {
        return NativeFeedBrowserActivity.SOURCE_BADDIEHUB.equals(source) ||
                BaddieHubRepository.isBaddieHubUrl(pageUrl);
    }

    private boolean isXMegaDrive() {
        return NativeFeedBrowserActivity.SOURCE_XMEGADRIVE.equals(source)
                || XMegaDriveRepository.isXMegaDriveUrl(pageUrl);
    }

    private boolean supportsComments() {
        return pageUrl != null && !pageUrl.trim().isEmpty();
    }

    private void minimizeFromMenu() {
        if (!minimizing) finishSwipeMinimize();
    }

    private void showSpeedMenu() {
        String[] labels = {"0.5×", "0.75×", "1×", "1.25×", "1.5×", "2×"};
        float[] speeds = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f};
        new ZeroChillDialog.Builder(this)
                .setTitle("Playback speed")
                .setItems(labels, (dialog, which) -> {
                    if (player != null) player.setPlaybackParameters(new PlaybackParameters(speeds[which]));
                })
                .show();
    }

    private void showResizeMenu() {
        String[] labels = {"Fit", "Fill", "Zoom"};
        int[] modes = {
                AspectRatioFrameLayout.RESIZE_MODE_FIT,
                AspectRatioFrameLayout.RESIZE_MODE_FILL,
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        };
        new ZeroChillDialog.Builder(this)
                .setTitle("Video size")
                .setItems(labels, (dialog, which) -> {
                    resizeMode = modes[which];
                    playerView.setResizeMode(resizeMode);
                    effects.resetZoom();
                })
                .show();
    }

    private void showPlaybackFailure() {
        if (failureShown || showsSavedOnExit || isFinishing()) return;
        failureShown = true;
        dismissShowsLaunchCurtain(true);
        if (isBunkrStream() && BunkrMaintenanceUi.showIfConfirmed(this, pageUrl, null,
                () -> recoverPlayback(null))) return;
        RatingFeedbackPrompt.recordPlaybackError(this);
        android.app.AlertDialog.Builder failure = new ZeroChillDialog.Builder(this)
                .setTitle("Couldn't play this stream")
                .setMessage(manualLandscapeFullscreen || showsOrigin
                        ? "The native player couldn't continue this episode. Try again."
                        : "The native player couldn't continue this video. You can open the normal webpage instead.")
                .setNegativeButton("Close", null)
                .setNeutralButton("Retry", (dialog, which) -> recoverPlayback(null));
        if (!manualLandscapeFullscreen && !showsOrigin) {
            failure.setPositiveButton("Open page", (dialog, which) -> openWebsite(pageUrl));
        }
        failure.show();
    }

    private void openWebsite(String url) {
        savePlaybackState(false);
        Intent intent = new Intent(this, WebFallbackActivity.class);
        intent.putExtra(WebFallbackActivity.EXTRA_URL,
                url == null || url.isEmpty() ? CrazyShitRepository.HOME : url);
        startActivity(intent);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        saveMenu.dismiss();
        ShowsWatchLaunch.cancel(root);
        if (showsOrigin && showsSavedOnExit) {
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        if (ShowsWatchLaunch.isScoped(this) && root != null) {
            root.setBackgroundColor(Color.BLACK);
            root.animate().cancel();
            root.setAlpha(1f);
            shell.setBackgroundColor(oledEnabled() ? Color.BLACK : Color.rgb(13, 13, 15));
            playerContainer.setScaleX(1f);
            playerContainer.setScaleY(1f);
            playerContainer.setTranslationX(0f);
            playerContainer.setTranslationY(0f);
            if (detailsScroll != null) {
                detailsScroll.setAlpha(1f);
                detailsScroll.setTranslationY(0f);
            }
        }
        abortRelatedBackPreview();
        if (showsOrigin && showsTargetOrientation != Configuration.ORIENTATION_UNDEFINED) {
            showsOrientationSettled = orientationMatches(
                    newConfig.orientation,
                    showsTargetOrientation
            );
        }
        applyOrientation(newConfig.orientation);
        maybeDismissShowsLaunchCurtain();
    }

    private void applyOrientation(int orientation) {
        boolean landscape = orientation == Configuration.ORIENTATION_LANDSCAPE;
        if (landscape) portraitFullscreen = false;
        boolean showsRail = showsOrigin && landscape;
        boolean fullscreen = !showsRail && ((landscape && !showsOrigin) ||
                portraitFullscreen || rotatableFullscreen);
        boolean preserveShowsMotion = showsOrigin && ShowsWatchLaunch.isRunning(root);
        if (preserveShowsMotion && (showsRail || fullscreen)) {
            ShowsWatchLaunch.cancel(root);
            root.setBackgroundColor(Color.BLACK);
            shell.setBackgroundColor(oledEnabled() ? Color.BLACK : Color.rgb(13, 13, 15));
            root.setAlpha(1f);
            preserveShowsMotion = false;
        }
        if (detailsScroll != null) {
            detailsScroll.setVisibility(fullscreen || showsRail ? View.GONE : View.VISIBLE);
            if (!preserveShowsMotion) {
                detailsScroll.setAlpha(1f);
                detailsScroll.setTranslationY(0f);
            }
        }
        if (showsLandscapeMotion != null) {
            if (showsRail) showsLandscapeMotion.enter();
            else showsLandscapeMotion.leave();
        }
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) playerContainer.getLayoutParams();
        if (fullscreen || showsRail) {
            params.height = 0;
            params.weight = 1f;
            setFullscreenUi(fullscreen || showsRail);
        } else {
            params.height = portraitPlayerHeight();
            params.weight = 0f;
            setFullscreenUi(false);
        }
        if (!preserveShowsMotion) {
            playerContainer.setLayoutParams(params);
            playerContainer.setScaleX(1f);
            playerContainer.setScaleY(1f);
            playerContainer.setTranslationX(0f);
            playerContainer.setTranslationY(0f);
            playerContainer.setAlpha(1f);
        }
        updatePortraitFullscreenButton();
        applyPlayerChrome(orientation);
        if (showsOrigin && fullscreenControls != null)
            fullscreenControls.setShowsLandscapeMode(showsRail);
        syncFullscreenChrome(fullscreen || showsRail, landscape);
        updateSwipeEnabled();
        updatePortraitProgress();
        if (canShowPortraitSeekBar()) showPortraitSeekBar();
        shell.requestApplyInsets();
    }

    private void syncFullscreenChrome(boolean fullscreen, boolean landscape) {
        if (fullscreenControls == null) return;
        boolean changed = fullscreenChromeActive != fullscreen;
        fullscreenChromeActive = fullscreen;
        playerView.setUseController(!fullscreen);
        // Media3 refreshes the paused timeline only when show() reveals a hidden view.
        // Setting VISIBLE here would leave the thumb at its last pre-rotation position.
        if (changed) {
            fullscreenControls.suspend(!fullscreen);
            if (fullscreenGestures != null) fullscreenGestures.cancel();
        }
        if (!fullscreen) fullscreenOverlay.setVisibility(View.GONE);
        if (fullscreen) {
            updateFullscreenViewTitle(ZeroChillSocialRepository.videoViewsLabel(pageUrl));
            fullscreenControls.syncSaved(FavoriteStore.contains(this, pageUrl), showsOrigin);
            View toggle = fullscreenOverlay.findViewById(R.id.shows_fullscreen_toggle);
            toggle.setVisibility(showsOrigin || (!landscape && !portraitVideo) ? View.VISIBLE : View.GONE);
            fullscreenOverlay.post(() -> fullscreenControls.applyInsets(
                    androidx.core.view.ViewCompat.getRootWindowInsets(fullscreenOverlay)));
        }
    }

    private void showVideoControls() {
        if (fullscreenChromeActive && fullscreenControls != null) fullscreenControls.show();
        else if (playerView != null) playerView.showController();
    }

    private void hideVideoControls() {
        if (fullscreenChromeActive && fullscreenControls != null) fullscreenControls.hide();
        else if (playerView != null) playerView.hideController();
    }

    private void applyPlayerChrome(int orientation) {
        if (playerView == null) return;
        boolean landscape = orientation == Configuration.ORIENTATION_LANDSCAPE;

        View rewind = playerView.findViewById(androidx.media3.ui.R.id.exo_rew);
        View forward = playerView.findViewById(androidx.media3.ui.R.id.exo_ffwd);
        if (rewind != null) rewind.setVisibility(landscape ? View.VISIBLE : View.GONE);
        if (forward != null) forward.setVisibility(landscape ? View.VISIBLE : View.GONE);

        if (playerTitleView != null) {
            playerTitleView.setVisibility(landscape ? View.VISIBLE : View.INVISIBLE);
        }

        View centerControls = playerView.findViewById(androidx.media3.ui.R.id.exo_center_controls);
        if (centerControls != null &&
                centerControls.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams centerParams =
                    (FrameLayout.LayoutParams) centerControls.getLayoutParams();
            centerParams.gravity = landscape
                    ? Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL
                    : Gravity.CENTER;
            centerParams.bottomMargin = landscape ? dp(62) : 0;
            centerControls.setLayoutParams(centerParams);
        }
    }

    private void maybeDismissShowsLaunchCurtain() {
        if (!playbackIdent || showsLaunchCurtain == null ||
                showsLaunchCurtain.getVisibility() != View.VISIBLE ||
                showsCurtainDismissScheduled ||
                !showsFirstFrameRendered) {
            return;
        }
        if (showsOrigin && (!showsOrientationSettled ||
                showsTargetOrientation == Configuration.ORIENTATION_UNDEFINED)) {
            return;
        }

        showsCurtainDismissScheduled = true;
        long elapsed = Math.max(0L, SystemClock.uptimeMillis() - showsIdentStartedAt);
        long minimumRemaining = Math.max(0L, SHOWS_IDENT_MIN_MS - elapsed);
        long delay = Math.max(90L, minimumRemaining);
        showsLaunchCurtain.postDelayed(() -> {
            showsCurtainDismissScheduled = false;
            if (isFinishing() || showsLaunchCurtain == null ||
                    !showsFirstFrameRendered) {
                return;
            }
            if (showsOrigin && !orientationMatches(
                    getResources().getConfiguration().orientation,
                    showsTargetOrientation
            )) {
                return;
            }
            dismissShowsLaunchCurtain(false);
        }, delay);
    }

    private void dismissShowsLaunchCurtain(boolean immediate) {
        if (showsLaunchCurtain == null ||
                showsLaunchCurtain.getVisibility() != View.VISIBLE) {
            return;
        }
        showsCurtainDismissScheduled = false;

        Runnable finish = () -> {
            if (showsLaunchLoader != null) {
                showsLaunchLoader.stop();
                showsLaunchLoader.setVisibility(View.GONE);
            }
            if (showsLaunchCurtain != null) {
                showsLaunchCurtain.animate().cancel();
                showsLaunchCurtain.setAlpha(1f);
                showsLaunchCurtain.setVisibility(View.GONE);
            }
        };

        if (immediate || !ZeroChillMotion.animationsEnabled(this)) {
            finish.run();
            return;
        }

        showsLaunchCurtain.animate().cancel();
        showsLaunchCurtain.animate()
                .alpha(0f)
                .setDuration(170L)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(finish)
                .start();
    }

    private void setPortraitFullscreen(boolean enabled) {
        boolean portraitOrientation = getResources().getConfiguration().orientation
                != Configuration.ORIENTATION_LANDSCAPE;
        portraitFullscreen = enabled && portraitVideo && portraitOrientation;
        rotatableFullscreen = false;
        sensorFullscreen = false;
        if (portraitFullscreen) {
            PhoneOrientationPolicy.enterPortraitFullscreen(this);
        } else {
            PhoneOrientationPolicy.exitFullscreenVideo(this);
            if (showsOrigin) PhoneOrientationPolicy.enterShowsPlayback(this);
        }
        applyOrientation(getResources().getConfiguration().orientation);
        if (playerView != null) showVideoControls();
    }

    private void setRotatableFullscreen(boolean enabled) {
        if (enabled && portraitVideo) {
            setPortraitFullscreen(true);
            return;
        }
        rotatableFullscreen = enabled;
        sensorFullscreen = false;
        if (enabled) {
            if (ShowsPlaybackOrientationPolicy.shouldForceLandscapeOnFullscreen(
                    manualLandscapeFullscreen,
                    showsOrigin,
                    portraitVideo
            )) {
                // Match ShitTok: an explicit fullscreen tap on horizontal media
                // immediately requests sensor-landscape orientation.
                PhoneOrientationPolicy.enterSensorFullscreen(this);
            } else {
                PhoneOrientationPolicy.enterFullscreenVideo(this);
            }
        } else {
            portraitFullscreen = false;
            PhoneOrientationPolicy.exitFullscreenVideo(this);
            if (showsOrigin) PhoneOrientationPolicy.enterShowsPlayback(this);
        }
        applyOrientation(getResources().getConfiguration().orientation);
        if (playerView != null) showVideoControls();
    }

    private void onPhysicalOrientation(SensorMediaOrientationListener.Position position) {
        // Shows uses Android USER orientation, registered with the shared lifecycle policy.
        // Keep this custom fullscreen sensor exclusive to the other playback surfaces.
        if (showsOrigin) return;
        if (socialEntry && activeComments != null && activeComments.isShowing()) return;
        if (player == null || !videoSizeKnown || !ShowsPlaybackOrientationPolicy.autoRotateEnabled(this)) return;
        if (!ShowsPlaybackOrientationPolicy.shouldAutoRotateFromSensor(
                manualLandscapeFullscreen,
                showsOrigin,
                portraitVideo
        )) return;
        if (position == SensorMediaOrientationListener.Position.LANDSCAPE) {
            sensorFullscreen = true;
            rotatableFullscreen = true;
            portraitFullscreen = false;
            PhoneOrientationPolicy.enterSensorFullscreen(this);
            applyOrientation(getResources().getConfiguration().orientation);
        } else if (sensorFullscreen) {
            sensorFullscreen = false;
            rotatableFullscreen = false;
            portraitFullscreen = false;
            PhoneOrientationPolicy.exitFullscreenVideo(this);
            applyOrientation(getResources().getConfiguration().orientation);
        }
    }

    private void updatePortraitFullscreenButton() {
        if (portraitFullscreenButton == null) return;
        boolean portraitOrientation = getResources().getConfiguration().orientation
                != Configuration.ORIENTATION_LANDSCAPE;
        portraitFullscreenButton.setVisibility(
                showsOrigin || portraitOrientation ? View.VISIBLE : View.GONE
        );
        boolean fullscreen = portraitFullscreen || rotatableFullscreen;
        portraitFullscreenButton.setImageResource(
                fullscreen
                        ? R.drawable.ic_action_fullscreen_exit
                        : R.drawable.ic_action_fullscreen
        );
        portraitFullscreenButton.setContentDescription(
                portraitVideo && portraitOrientation
                        ? (fullscreen ? "Exit portrait fullscreen" : "Fill screen")
                        : (fullscreen ? "Exit fullscreen" : "Fullscreen")
        );
    }

    private void updateSwipeEnabled() {
        if (playerContainer == null) return;
        boolean portrait = getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE;
        boolean enabled = getSharedPreferences("app_prefs", MODE_PRIVATE)
                .getBoolean("swipe_down_minimize", true);
        playerContainer.setSwipeEnabled(
                portrait && enabled && !minimizing && !rotatableFullscreen && !socialEntry
                        && !(player instanceof LegacyWatchPlayer)
        );
    }

    private void setFullscreenUi(boolean enabled) {
        if (showsOrigin && Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                if (enabled) controller.hide(WindowInsets.Type.statusBars());
                else controller.show(WindowInsets.Type.statusBars());
                controller.hide(WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
            return;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                if (enabled) {
                    controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                    controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                } else {
                    controller.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                }
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(enabled
                    ? View.SYSTEM_UI_FLAG_FULLSCREEN |
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    : View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }

    private void configureBackHandling() {
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = this::handleBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    backCallback
            );
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (effects != null && !minimizing && effects.intercept(event, showsLandscapeMotion,
                super::dispatchTouchEvent)) return true;
        return super.dispatchTouchEvent(event);
    }

    private void handleBack() {
        if (minimizing) return;
        if (showsLandscapeMotion != null && showsLandscapeMotion.isOpen()) {
            showsLandscapeMotion.open(false);
            return;
        }
        if (showsOrigin) {
            if (showsSavedOnExit) return;
            showsSavedOnExit = true;
            showsExitSavePending = true;
            deferredShowsResolveGeneration++;
            if (showsRetry != null) showsRetry.setVisibility(View.GONE);
            relatedPlayGeneration++;
            playbackRecovery.cancel();
            if (player != null) player.pause();
            if (startupPosterLoading != null) {
                startupPosterLoading.animate().cancel();
                startupPosterLoading.setVisibility(View.GONE);
            }
            cancelShowsCountdown();
            Runnable finishWatch = () -> {
                flushShowsExitSave();
                finish();
                overridePendingTransition(0, 0);
            };
            if (ShowsWatchLaunch.animateExit(this, getIntent(), root, playerContainer,
                    detailsScroll, startupPoster, finishWatch)) {
                saveAfterShowsExitFrame();
                return;
            }
            ShowsWatchLaunch.cancel(root);
            if (root != null && root.isAttachedToWindow() && ShowsWatchLaunch.isScoped(this)
                    && ZeroChillMotion.animationsEnabled(this)) {
                root.animate().cancel();
                root.animate().alpha(0f).setDuration(140L).withEndAction(finishWatch).start();
                saveAfterShowsExitFrame();
            } else finishWatch.run();
            return;
        }
        if (portraitFullscreen) {
            setPortraitFullscreen(false);
            return;
        }
        if (rotatableFullscreen) {
            setRotatableFullscreen(false);
            return;
        }
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                && PhoneOrientationPolicy.isPhoneSized(this)) {
            PhoneOrientationPolicy.exitFullscreenVideo(this);
            return;
        }
        if (!socialEntry && restorePreviousRelatedVideo(true)) return;
        if (socialEntry) {
            savePlaybackState(false);
            finish();
            return;
        }
        if (canDock() && getSharedPreferences("app_prefs", MODE_PRIVATE).getBoolean("minimize_on_back", true)) {
            minimizing = true;
            minimizeToFeed();
        } else {
            savePlaybackState(false);
            finish();
        }
    }

    private boolean canDock() {
        return player instanceof ExoPlayer && !socialEntry && !isFinishing() && !isDestroyed()
                && !showsSavedOnExit && openingAccount == ZeroChillSessionStore.accountEpoch()
                && player.getPlayerError() == null && !clean(mediaUrl).isEmpty();
    }

    private void minimizeToFeed() {
        if (isFinishing()) return;
        if (!canDock()) {
            minimizing = false;
            updateSwipeEnabled();
            restoreFromSwipe();
            return;
        }
        savePlaybackState(false);
        Intent result = new Intent();
        result.putExtra(PlayerActivity.EXTRA_MINIMIZED, true);
        result.putExtra(PlayerActivity.EXTRA_MEDIA_URL, mediaUrl);
        result.putExtra(PlayerActivity.EXTRA_PAGE_URL, pageUrl);
        result.putExtra(PlayerActivity.EXTRA_TITLE, title);
        result.putExtra(PlayerActivity.EXTRA_USER_AGENT, userAgent);
        result.putExtra(PlayerActivity.EXTRA_COOKIES, cookies);
        result.putExtra(EXTRA_MEDIA_REFERER, mediaReferer);
        result.putExtra(EXTRA_REOPEN_DETAIL, true);
        result.putExtra(EXTRA_VIEWS, views);
        result.putExtra(EXTRA_UPLOADER, uploader);
        result.putExtra(EXTRA_COMMENTS, comments);
        result.putExtra(EXTRA_RELATED_FEED_URL, relatedFeedUrl);
        result.putExtra(EXTRA_SOURCE, source);
        OnlyFapVideoMetadata.put(result, currentContent());
        result.putExtra(EXTRA_SHOWS_ORIGIN, showsOrigin);
        result.putExtra(EXTRA_MANUAL_LANDSCAPE_FULLSCREEN, manualLandscapeFullscreen);
        if (!posterUrl.isEmpty()) result.putExtra(EXTRA_POSTER_URL, posterUrl);
        result.putExtra(EXTRA_LIBRARY_CONTEXT, libraryContext);
        result.putExtra(EXTRA_SUPPRESS_RELATED, suppressRelated);
        if (showsOrigin && showsSession != null) {
            ShowsWatchSession.attach(result, showsSession.items, showsSession.episodic, showsSession.label);
            if (!showsSession.albumSession.isEmpty()) ShowsWatchSession.attachAlbum(result, showsSession.albumSession);
        }
        boolean playing = player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
        result.putExtra(PlayerActivity.EXTRA_START_POSITION, player.getCurrentPosition());
        result.putExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, playing);
        result.putExtra(DockPlayback.EXTRA_SPEED, player.getPlaybackParameters().speed);
        result.putExtra(DockPlayback.EXTRA_VOLUME, player.getVolume());
        player.pause();
        if (DockPlayback.minimize(this, result)) {
            cancelShowsCountdown();
            showsSavedOnExit = showsOrigin;
            playbackRecovery.cancel();
        } else {
            minimizing = false;
            updateSwipeEnabled();
            restoreFromSwipe();
            if (playing && recoveryResumed) player.play();
        }
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean("social_comments_opened", socialCommentsOpened);
        outState.putBoolean("social_comments_visible", activeComments != null && activeComments.isShowing());
        outState.putString("legacy_bunkr_opened_url", legacyBunkrOpenedUrl);
        if (showsOrigin) {
            outState.putString("shows_media", mediaUrl);
            outState.putString("shows_page", pageUrl);
            outState.putString("shows_title", title);
            outState.putString("shows_views", views);
            outState.putString("shows_uploader", uploader);
            outState.putString("shows_comments", comments);
            outState.putString("shows_agent", userAgent);
            outState.putString("shows_cookie", cookies);
            outState.putString("shows_referer", mediaReferer);
            outState.putString("shows_poster", posterUrl);
            outState.putString("shows_source", source);
            outState.putString("shows_feed", relatedFeedUrl);
            if (showsSession != null) {
                Intent context = ShowsWatchSession.attach(new Intent()
                        .putExtra(PlayerActivity.EXTRA_PAGE_URL, pageUrl), showsSession.items,
                        showsSession.episodic, showsSession.label);
                if (!showsSession.albumSession.isEmpty())
                    ShowsWatchSession.attachAlbum(context, showsSession.albumSession);
                outState.putBundle("shows_context", context.getExtras());
            }
            outState.putInt("shows_scroll_y", detailsScroll == null ? 0 : detailsScroll.getScrollY());
            outState.putInt("shows_rail_x", showsRailScroll == null ? 0 : showsRailScroll.getScrollX());
            outState.putLong("shows_position", player == null ? requestedStartPosition : player.getCurrentPosition());
            outState.putBoolean("shows_paused", player == null ? showsRestorePaused
                    : !player.getPlayWhenReady() && !showsResumeAfterStop);
            outState.putFloat("shows_volume", player == null ? showsRestoreVolume : player.getVolume());
            outState.putFloat("shows_speed", player == null ? showsRestoreSpeed : player.getPlaybackParameters().speed);
            outState.putBoolean("shows_complete", showsCompleted);
            outState.putBoolean("shows_next_cancelled", showsCountdownCancelled);
            outState.putStringArrayList("shows_visited", new ArrayList<>(showsVisited));
            outState.putLong("shows_next_remaining", showsCountdownDeadline == 0L ? showsCountdownRemainingMs :
                    Math.max(1L, showsCountdownDeadline - SystemClock.uptimeMillis()));
        }
        super.onSaveInstanceState(outState);
    }

    private void restoreShowsState(Bundle state) {
        mediaUrl = state.getString("shows_media", mediaUrl);
        pageUrl = state.getString("shows_page", pageUrl);
        title = state.getString("shows_title", title);
        views = state.getString("shows_views", views);
        uploader = state.getString("shows_uploader", uploader);
        comments = state.getString("shows_comments", comments);
        userAgent = state.getString("shows_agent", userAgent);
        cookies = state.getString("shows_cookie", cookies);
        mediaReferer = state.getString("shows_referer", mediaReferer);
        posterUrl = state.getString("shows_poster", posterUrl);
        source = state.getString("shows_source", source);
        relatedFeedUrl = state.getString("shows_feed", relatedFeedUrl);
        Bundle context = state.getBundle("shows_context");
        if (context != null) showsSession = ShowsWatchSession.from(new Intent().putExtras(context));
        showsRestoreScrollY = state.getInt("shows_scroll_y", 0);
        showsRestoreRailX = state.getInt("shows_rail_x", 0);
        onlyFapContent = null;
        requestedStartPosition = state.getLong("shows_position", requestedStartPosition);
        showsRestorePaused = state.getBoolean("shows_paused", false);
        showsRestoreVolume = state.getFloat("shows_volume", 1f);
        showsRestoreSpeed = state.getFloat("shows_speed", 1f);
        showsCompleted = state.getBoolean("shows_complete", false);
        showsCountdownCancelled = state.getBoolean("shows_next_cancelled", false);
        ArrayList<String> visited = state.getStringArrayList("shows_visited");
        if (visited != null) showsVisited.addAll(visited);
        showsCountdownRemainingMs = state.getLong("shows_next_remaining", 0L);
    }

    private boolean rememberPositionEnabled() {
        return true;
    }

    private String positionKey() {
        String key = pageUrl == null || pageUrl.isEmpty() ? mediaUrl : pageUrl;
        return "position_" + Integer.toHexString((key == null ? "" : key).hashCode());
    }

    private void savePlaybackState(boolean ended) {
        if (showsOrigin && showsSavedOnExit) return;
        recordPlaybackState(ended, true);
    }

    private void saveAfterShowsExitFrame() {
        // Posting from the animation callback lets that frame's traversal run first.
        View frame = root;
        frame.postOnAnimation(() -> frame.post(this::flushShowsExitSave));
    }

    private void flushShowsExitSave() {
        if (!showsExitSavePending) return;
        showsExitSavePending = false;
        recordPlaybackState(showsCompleted, false);
    }

    private void recordPlaybackState(boolean ended, boolean updateContinueFrame) {
        if (player == null) return;
        long position = Math.max(0L, player.getCurrentPosition());
        long duration = player.getDuration();
        if (duration < 0L) duration = 0L;
        if (showsOrigin && showsCompleted && !ended) {
            // An ended episode must not turn into an incomplete item on stop or destruction.
            if (player.getPlaybackState() == Player.STATE_ENDED ||
                    duration == 0L || position >= duration - 5_000L) return;
            showsCompleted = false; // Explicit replay or a seek away from the ending.
        }

        PlaybackHistoryStore.record(
                this,
                currentContent(),
                position,
                duration,
                ended,
                showsOrigin || manualLandscapeFullscreen
        );
        if (updateContinueFrame) updateShowsContinueFrame(ended, position, duration);

        if (!rememberPositionEnabled()) return;
        SharedPreferences prefs = getSharedPreferences("player_positions", MODE_PRIVATE);
        boolean nearlyFinished = duration > 0L && position >= Math.max(0L, duration - 5000L);
        if (ended || nearlyFinished) {
            prefs.edit().remove(positionKey()).apply();
        } else if (position > 3000L) {
            prefs.edit().putLong(positionKey(), position).apply();
        }
    }

    private void updateShowsContinueFrame(boolean ended, long positionMs, long durationMs) {
        if (!showsOrigin || pageUrl == null || pageUrl.trim().isEmpty()) return;
        boolean complete = ended ||
                (durationMs > 0L && positionMs >= (long) (durationMs * 0.95f));
        if (complete) {
            ShowsContinueFrameStore.deleteAsync(this, pageUrl);
            lastShowsFramePositionMs = positionMs;
            return;
        }
        if (positionMs < 5_000L) return;
        if (lastShowsFramePositionMs >= 0L &&
                Math.abs(positionMs - lastShowsFramePositionMs) < 2_000L) {
            return;
        }
        Bitmap frame = capturePlayerFrame();
        if (frame == null) return;
        lastShowsFramePositionMs = positionMs;
        ShowsContinueFrameStore.saveAsync(this, pageUrl, frame);
    }

    boolean isShowsOrigin() {
        return showsOrigin;
    }

    private boolean recoverPlayback(PlaybackException error) {
        if (showsSavedOnExit) return false;
        if (error != null && isBunkrStream() && BunkrMaintenance.isKnown(pageUrl)) return false;
        if (error == null) failureShown = false;
        if (player instanceof LegacyWatchPlayer) {
            if (error != null) return false;
            showStartupPoster();
            player.prepare();
            return true;
        }
        if (error == null && player == null && mediaUrl.equals(legacyBunkrOpenedUrl)) {
            buildPlayer(requestedStartPosition);
            return true;
        }
        return playbackRecovery.recover(this, error, recovered -> {
            if (showsSavedOnExit) return;
            mediaUrl = recovered.stream.mediaUrl;
            mediaReferer = recovered.stream.requestReferer;
            try { cookies = clean(CookieManager.getInstance().getCookie(mediaUrl)); } catch (Exception ignored) { }
            buildPlayer(recovered.position);
            if (player != null) player.setPlayWhenReady(recovered.playWhenReady && recoveryResumed);
        }, this::showPlaybackFailure);
    }

    private boolean isBunkrStream() {
        return mediaUrl != null && (mediaUrl.startsWith("https://") || mediaUrl.startsWith("http://"))
                && BunkrRepository.isBunkrUrl(pageUrl);
    }

    private void releasePlayer() {
        if (effects != null) effects.bind(null, null);
        communityViews.unbind();
        if (fullscreenGestures != null) fullscreenGestures.cancel();
        if (fullscreenControls != null) fullscreenControls.release();
        playbackRecovery.cancel();
        portraitSeekScrubbing = false;
        if (portraitSeekBar != null) portraitSeekBar.setProgress(0);
        if (playerView != null) playerView.setPlayer(null);
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
        if (legacyVideoLayout != null) {
            ViewGroup parent = (ViewGroup) legacyVideoLayout.getParent();
            if (parent != null) parent.removeView(legacyVideoLayout);
            legacyVideoLayout = null;
            View nativeSurface = playerView.getVideoSurfaceView();
            if (nativeSurface != null) nativeSurface.setVisibility(View.VISIBLE);
        }
    }

    private String defaultUserAgent() {
        try {
            return WebSettings.getDefaultUserAgent(this);
        } catch (Exception e) {
            return THUMB_UA;
        }
    }

    private String cookiesFor(String media, String page) {
        try {
            String value = CookieManager.getInstance().getCookie(media);
            if ((value == null || value.isEmpty()) && page != null) {
                value = CookieManager.getInstance().getCookie(page);
            }
            return value == null ? "" : value;
        } catch (Exception e) {
            return "";
        }
    }

    private LinearLayout.LayoutParams marginParams(int top, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, top, 0, bottom);
        return params;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private int portraitPlayerHeight() {
        int width = getResources().getDisplayMetrics().widthPixels;
        if (showsOrigin) {
            int height = getResources().getDisplayMetrics().heightPixels;
            return Math.min(Math.round(width * 9f / 16f), Math.round(height * 0.6f));
        }
        return Math.max(dp(190), Math.round(width * 9f / 16f));
    }

    private void haptic(View view) {
        if (view == null) return;
        if (!getSharedPreferences("app_prefs", MODE_PRIVATE)
                .getBoolean("haptics_enabled", true)) return;
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private String clean(String value) {
        return value == null ? "" : value.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (effects != null) effects.resume(true);
        communityViews.setForeground(true);
        recoveryResumed = true;
        startResolvedDeferredShowsPlaybackIfResumed();
        if (showsOrigin && fullscreenChromeActive && fullscreenControls != null)
            fullscreenControls.show();
        if (showsOrigin && showsResumeAfterStop && player != null && !showsCompleted) {
            player.setPlayWhenReady(true);
            showsResumeAfterStop = false;
        }
        if (showsOrigin && showsCompleted && !showsCountdownCancelled &&
                (showsCountdownRemainingMs > 0L ||
                        (player != null && player.getPlaybackState() == Player.STATE_ENDED)))
            startShowsCountdown();
        if (player != null && player.getPlaybackState() == Player.STATE_ENDED) playPendingShowsNext();
        if (orientationListener != null) orientationListener.enable();
        if (socialNavigationPendingReturn) {
            socialNavigationPendingReturn = false;
            if (player != null) player.setPlayWhenReady(socialReturnPlayWhenReady);
        }
        if (resumeLibraryContext) {
            resumeLibraryContext = false;
            libraryAlbumOpen = false;
            if (player != null) player.setPlayWhenReady(resumeLibraryPlaying);
        }
        updateSwipeEnabled();
        if (detailsScroll != null) applyDetailsBackground();
        refreshVideoLikeState(true);
        refreshCommentCount(true);
        if (onlyFapCreatorRow != null && OnlyFapVideoMetadata.applies(currentContent())) updateOnlyFapCreatorRow(false);
    }

    @Override
    protected void onPause() {
        // A backgrounded animation must never reopen the host over another app.
        if (minimizing && !isFinishing()) {
            minimizing = false;
            restoreFromSwipe();
            updateSwipeEnabled();
        }
        if (effects != null) effects.resume(false);
        communityViews.setForeground(false);
        if (showsLandscapeMotion != null) showsLandscapeMotion.cancel();
        if (showsOrigin) {
            recoveryResumed = false;
            relatedPlayGeneration++; // Reject a resolver result after the watch page loses focus.
            if (loading != null) loading.setVisibility(View.GONE);
        }
        if (showsOrigin && showsCountdownDeadline > 0L) {
            showsCountdownRemainingMs = Math.max(1L, showsCountdownDeadline - SystemClock.uptimeMillis());
            showsCountdownDeadline = 0L;
            showsCountdownItem = null;
            if (showsNextOverlay != null) {
                showsNextOverlay.removeCallbacks(showsCountdownTick);
                showsNextOverlay.setVisibility(View.GONE);
            }
        }
        if (fullscreenGestures != null) fullscreenGestures.cancel();
        if (orientationListener != null) orientationListener.disable();
        stopPortraitProgressTicker();
        super.onPause();
    }

    @Override
    protected void onStop() {
        recoveryResumed = false;
        if (showsOrigin && player != null) showsResumeAfterStop = player.getPlayWhenReady();
        if (showsOrigin && showsCountdownDeadline > 0L) {
            showsCountdownRemainingMs = Math.max(1L, showsCountdownDeadline - SystemClock.uptimeMillis());
            if (showsNextOverlay != null) {
                showsNextOverlay.removeCallbacks(showsCountdownTick);
                showsNextOverlay.setVisibility(View.GONE);
            }
            showsCountdownDeadline = 0L;
            showsCountdownItem = null;
        }
        flushShowsExitSave();
        savePlaybackState(false);
        if (player != null && !isChangingConfigurations()) player.pause();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        saveMenu.dismiss();
        ShowsWatchLaunch.cancel(root);
        ShowsWatchLaunch.release(getIntent());
        if (showsLandscapeMotion != null) showsLandscapeMotion.leave();
        cancelShowsCountdown();
        if (activeComments != null) activeComments.dismiss();
        if (orientationListener != null) orientationListener.disable();
        abortRelatedBackPreview();
        dismissShowsLaunchCurtain(true);
        if (portraitFullscreen ||
                getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
            setFullscreenUi(false);
        }
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            try {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
            } catch (Exception ignored) {
            }
            backCallback = null;
        }
        relatedPlayGeneration++;
        relatedLoadGeneration++;
        flushShowsExitSave();
        savePlaybackState(false);
        releasePlayer();
        clearRelatedImageTargets();
        if (thumbnailResolvers != null) {
            for (RenderedThumbnailResolver resolver : thumbnailResolvers) {
                if (resolver != null) resolver.close();
            }
        }
        for (VideoHistoryEntry entry : relatedHistory) recycleHistoryPreview(entry);
        relatedHistory.clear();
        requestedRelatedThumbnails.clear();
        io.shutdownNow();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        super.onDestroy();
    }
}
