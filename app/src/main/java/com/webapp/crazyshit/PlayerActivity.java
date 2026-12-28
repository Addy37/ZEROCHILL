package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Rational;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@UnstableApi
public class PlayerActivity extends Activity {
    public static final String EXTRA_MEDIA_URL = "media_url";
    public static final String EXTRA_PAGE_URL = "page_url";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_USER_AGENT = "user_agent";
    public static final String EXTRA_COOKIES = "cookies";
    public static final String EXTRA_FALLBACK_PAGE = "fallback_page";
    public static final String EXTRA_MINIMIZED = "minimized";
    public static final String EXTRA_START_POSITION = "start_position";

    private ExoPlayer player;
    private final PlaybackScreen playbackScreen = new PlaybackScreen();
    private PlayerView playerView;
    private PlayerEffects effects;
    private long openingAccount;
    private ShowsFullscreenControls fullscreenControls;
    private FullscreenVideoGestures seekGestures;
    private FrameLayout videoSurface;
    private View menuButton;
    private TextView titleView;
    private TextView gestureLabel;

    private String mediaUrl;
    private String pageUrl;
    private final ForegroundVideoViews communityViews = new ForegroundVideoViews(this);
    private String title;
    private String userAgent;
    private String cookies;

    private boolean failureShown;
    private boolean minimizing;
    private boolean dragMinimize;
    private boolean resumed;
    private boolean sensorFullscreen;
    private SensorMediaOrientationListener orientationListener;
    private float dragStartY;
    private float dragLastY;
    private int resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT;
    private AudioManager audioManager;
    private OnBackInvokedCallback systemBackCallback;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        openingAccount = ZeroChillSessionStore.accountEpoch();

        mediaUrl = getIntent().getStringExtra(EXTRA_MEDIA_URL);
        pageUrl = getIntent().getStringExtra(EXTRA_PAGE_URL);
        title = getIntent().getStringExtra(EXTRA_TITLE);
        userAgent = getIntent().getStringExtra(EXTRA_USER_AGENT);
        cookies = getIntent().getStringExtra(EXTRA_COOKIES);

        if (mediaUrl == null || mediaUrl.trim().isEmpty()) {
            finish();
            return;
        }
        if (title == null || title.trim().isEmpty()) title = "Video";

        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        PhoneOrientationPolicy.applyBrowsingOrientation(this);
        orientationListener = new SensorMediaOrientationListener(this, this::onPhysicalOrientation);

        buildUi();
        buildPlayer();
        configurePip();
        setFullscreenUi(true);
        configureBackHandling();
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(8, 8, 10));

        videoSurface = new FrameLayout(this);
        videoSurface.setBackgroundColor(Color.BLACK);
        videoSurface.setPivotX(getResources().getDisplayMetrics().widthPixels / 2f);
        videoSurface.setPivotY(0f);
        root.addView(videoSurface, new FrameLayout.LayoutParams(-1, -1));

        playerView = (PlayerView) getLayoutInflater().inflate(
                R.layout.view_shows_fullscreen_player,
                videoSurface,
                false
        );
        playerView.setBackgroundColor(Color.BLACK);
        playerView.setUseController(true);
        playerView.setControllerAutoShow(false);
        playerView.setControllerHideOnTouch(false);
        playerView.setControllerShowTimeoutMs(0);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        playerView.setResizeMode(resizeMode);
        videoSurface.addView(playerView, new FrameLayout.LayoutParams(-1, -1));

        fullscreenControls = new ShowsFullscreenControls(playerView);
        View backButton = playerView.findViewById(R.id.player_back);
        titleView = playerView.findViewById(R.id.player_title);
        menuButton = playerView.findViewById(R.id.player_menu);
        updateViewTitle();
        backButton.setOnClickListener(v -> {
            haptic(v);
            handleBackNavigation();
        });
        menuButton.setOnClickListener(v -> {
            haptic(v);
            showPlayerMenu();
        });

        playerView.findViewById(R.id.shows_save).setOnClickListener(v -> {
            toggleWatchLater();
            fullscreenControls.show();
        });
        playerView.findViewById(R.id.shows_download).setOnClickListener(v -> {
            haptic(v);
            downloadCurrentVideo();
            fullscreenControls.show();
        });
        playerView.findViewById(R.id.shows_share).setOnClickListener(v -> {
            haptic(v);
            sharePage();
        });
        fullscreenControls.installCinema(() -> {
            if (minimizing || player == null) return;
            haptic(playerView);
            minimizing = true;
            fullscreenControls.hide();
            videoSurface.setPivotX(videoSurface.getWidth() / 2f);
            videoSurface.animate().scaleX(.45f).scaleY(.45f)
                    .translationY(videoSurface.getHeight() * .5f).alpha(0f)
                    .setDuration(ZeroChillMotion.duration(this, 175L))
                    .withEndAction(this::minimizeToBrowser).start();
        });
        effects = new PlayerEffects(videoSurface, playerView, null);
        fullscreenControls.syncSaved(FavoriteStore.contains(this, pageUrl));

        gestureLabel = new TextView(this);
        gestureLabel.setTextColor(Color.WHITE);
        gestureLabel.setTextSize(17);
        gestureLabel.setTypeface(null, android.graphics.Typeface.BOLD);
        gestureLabel.setGravity(Gravity.CENTER);
        gestureLabel.setPadding(dp(18), dp(12), dp(18), dp(12));
        gestureLabel.setBackground(rounded(Color.argb(205, 20, 20, 24), dp(18)));
        gestureLabel.setVisibility(View.GONE);
        gestureLabel.setElevation(dp(12));
        FrameLayout.LayoutParams gestureParams = new FrameLayout.LayoutParams(-2, -2);
        gestureParams.gravity = Gravity.CENTER;
        videoSurface.addView(gestureLabel, gestureParams);

        setContentView(root);
        configureGestures();
        playerView.post(fullscreenControls::show);
    }

    private void buildPlayer() {
        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory();
        if (userAgent != null && !userAgent.isEmpty()) httpFactory.setUserAgent(userAgent);

        Map<String, String> headers = new HashMap<>();
        String referer = getIntent().getStringExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER);
        String requestPage = referer == null || referer.isEmpty() ? pageUrl : referer;
        if (requestPage != null && !requestPage.isEmpty()) {
            headers.put("Referer", requestPage);
            try {
                Uri page = Uri.parse(requestPage);
                if (page.getScheme() != null && page.getHost() != null) {
                    headers.put("Origin", page.getScheme() + "://" + page.getHost());
                }
            } catch (Exception ignored) {
            }
        }
        if (cookies != null && !cookies.isEmpty()) headers.put("Cookie", cookies);
        if (!headers.isEmpty()) httpFactory.setDefaultRequestProperties(headers);

        DefaultDataSource.Factory dataSourceFactory =
                new DefaultDataSource.Factory(this, httpFactory);
        DefaultMediaSourceFactory mediaSourceFactory =
                new DefaultMediaSourceFactory(this).setDataSourceFactory(dataSourceFactory);

        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(mediaSourceFactory)
                .build();
        playerView.setPlayer(player);
        playbackScreen.bind(playerView, player);
        effects.bind(player, dataSourceFactory);
        player.setVolume(DockPlayback.volume(getIntent()));
        player.setPlaybackSpeed(DockPlayback.speed(getIntent()));
        fullscreenControls.bind(player);

        MediaItem.Builder item = new MediaItem.Builder().setUri(mediaUrl);
        String lower = mediaUrl.toLowerCase(Locale.US);
        if (lower.contains(".m3u8")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        else if (lower.contains(".mpd")) item.setMimeType(MimeTypes.APPLICATION_MPD);
        player.setMediaItem(item.build());
        communityViews.bind(pageUrl, player, () -> playerView.isShown() && !fullscreenControls.isScrubbing(),
                this::updateViewTitle);

        long requestedPosition = getIntent().getLongExtra(EXTRA_START_POSITION, -1L);
        long savedPosition = 0L;
        if (rememberPositionEnabled()) {
            savedPosition = getSharedPreferences("player_positions", MODE_PRIVATE)
                    .getLong(positionKey(), 0L);
        }
        long startPosition = requestedPosition >= 0L ? requestedPosition : savedPosition;
        if (startPosition > 0L) player.seekTo(startPosition);

        player.setPlayWhenReady(getIntent().getBooleanExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, true));
        player.prepare();

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_READY) {
                    RatingFeedbackPrompt.recordSuccessfulPlayback(PlayerActivity.this, mediaUrl);
                } else if (playbackState == Player.STATE_ENDED) {
                    if (rememberPositionEnabled()) {
                        getSharedPreferences("player_positions", MODE_PRIVATE)
                                .edit()
                                .remove(positionKey())
                                .apply();
                    }
                    recordHistory(true);
                }
            }

            @Override
            public void onVideoSizeChanged(VideoSize videoSize) {
                if (titleView != null && videoSize.width > 0 && videoSize.height > 0) {
                    titleView.setContentDescription(
                            title + ", " + videoSize.width + " by " + videoSize.height
                    );
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                ZeroChillDiagnostics.playback(error);
                showPlaybackFailure();
            }
        });
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (effects != null && !minimizing && !isInPictureInPictureMode()
                && effects.intercept(event, null, super::dispatchTouchEvent)) return true;
        return super.dispatchTouchEvent(event);
    }

    private void configureGestures() {
        seekGestures = new FullscreenVideoGestures(playerView, () -> player,
                fullscreenControls::onVideoTap,
                () -> !dragMinimize && !minimizing && !isInPictureInPictureMode(), false,
                () -> haptic(playerView));

        playerView.setOnTouchListener(new View.OnTouchListener() {
            float downX;
            float downY;
            long downPosition;
            int startVolume;
            float startBrightness;
            boolean moved;
            boolean horizontal;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                seekGestures.onTouch(v, event);

                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getX();
                        downY = event.getY();
                        dragStartY = downY;
                        dragLastY = downY;
                        downPosition = player == null ? 0L : player.getCurrentPosition();
                        startVolume = audioManager == null
                                ? 0
                                : audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
                        startBrightness = getWindow().getAttributes().screenBrightness;
                        if (startBrightness < 0f) startBrightness = 0.5f;
                        moved = false;
                        horizontal = false;
                        dragMinimize = false;
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getX() - downX;
                        float dy = event.getY() - downY;
                        dragLastY = event.getY();

                        if (!moved && Math.hypot(dx, dy) > dp(18)) {
                            moved = true;
                            horizontal = Math.abs(dx) > Math.abs(dy);
                            boolean upperStart = downY < playerView.getHeight() * 0.38f;
                            if (!horizontal && dy > 0 && upperStart &&
                                    getSharedPreferences("app_prefs", MODE_PRIVATE)
                                            .getBoolean("swipe_down_minimize", true)) {
                                dragMinimize = true;
                                fullscreenControls.hide();
                            }
                        }
                        if (!moved) return true;

                        if (dragMinimize) {
                            if (dy < 0f) dy = 0f;
                            applyMinimizeDrag(dy);
                            return true;
                        }

                        if (horizontal) {
                            if (player == null) return true;
                            long duration = player.getDuration();
                            long range = duration > 0L ? Math.min(duration, 180_000L) : 120_000L;
                            long delta = (long) ((dx / Math.max(1f, playerView.getWidth())) * range);
                            long target = Math.max(0L, downPosition + delta);
                            if (duration > 0L) target = Math.min(duration, target);
                            player.seekTo(target);
                            showGesture(formatTime(target));
                        } else if (event.getX() < playerView.getWidth() / 2f) {
                            float change = -dy / Math.max(1f, playerView.getHeight());
                            WindowManager.LayoutParams attrs = getWindow().getAttributes();
                            attrs.screenBrightness = clamp(startBrightness + change, 0.02f, 1f);
                            getWindow().setAttributes(attrs);
                            showGesture("Brightness  " + Math.round(attrs.screenBrightness * 100f) + "%");
                        } else if (audioManager != null) {
                            int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                            float change = -dy / Math.max(1f, playerView.getHeight());
                            int value = Math.max(0, Math.min(max,
                                    startVolume + Math.round(change * max)));
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0);
                            showGesture("Volume  " + Math.round((value * 100f) / Math.max(1, max)) + "%");
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (dragMinimize) {
                            float drag = Math.max(0f, event.getY() - downY);
                            finishMinimizeDrag(drag);
                            return true;
                        }
                        if (moved) {
                            haptic(playerView);
                            hideGestureSoon();
                        }
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    private void applyMinimizeDrag(float dy) {
        if (videoSurface == null) return;
        float height = Math.max(1f, playerView.getHeight());
        float progress = clamp(dy / (height * 0.55f), 0f, 1f);
        float scale = 1f - (0.30f * progress);
        videoSurface.setScaleX(scale);
        videoSurface.setScaleY(scale);
        videoSurface.setTranslationY(dy * 0.62f);
        videoSurface.setAlpha(1f - (0.08f * progress));
    }

    private void finishMinimizeDrag(float dy) {
        float threshold = playerView.getHeight() * 0.20f;
        if (dy >= threshold) {
            haptic(playerView);
            minimizing = true;
            recordHistory(false);
            videoSurface.animate()
                    .scaleX(0.68f)
                    .scaleY(0.68f)
                    .translationY(playerView.getHeight() * 0.34f)
                    .alpha(0.96f)
                    .setDuration(170L)
                    .withEndAction(this::minimizeToBrowser)
                    .start();
        } else {
            videoSurface.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(180L)
                    .withEndAction(() -> {
                        dragMinimize = false;
                        fullscreenControls.show();
                    })
                    .start();
        }
    }

    private void showPlayerMenu() {
        String saveTitle = FavoriteStore.contains(this, pageUrl)
                ? "Remove from Watch Later"
                : "Watch Later";
        ShitTokShareSheet.share(
                this, shareItem(), shareStream(),
                VideoActionSheet.section(
                        "PLAYBACK",
                        VideoActionSheet.action(
                                R.drawable.ic_action_speed,
                                "Playback speed",
                                "Choose from 0.5× to 2×",
                                this::showSpeedMenu
                        ),
                        VideoActionSheet.action(
                                R.drawable.ic_more_view_style,
                                "Fit / Fill / Zoom",
                                qualityLabel(),
                                this::showResizeMenu
                        ),
                        PlaybackQuality.action(this),
                        VideoActionSheet.action(R.drawable.ic_more_view_style,
                                effects.ambientEnabled() ? "Use OLED black" : "Use ambient edges",
                                "Set the background around fitted video", effects::toggleAmbient)
                ),
                VideoActionSheet.section(
                        "SAVE",
                        VideoActionSheet.action(
                                R.drawable.ic_action_download,
                                "Download",
                                "Save this video for offline playback",
                                this::downloadCurrentVideo
                        ),
                        VideoActionSheet.action(
                                R.drawable.ic_more_library,
                                saveTitle,
                                "Keep this video in your library",
                                this::toggleWatchLater
                        )
                ),
                VideoActionSheet.section(
                        "ACTIONS",
                        VideoActionSheet.action(
                                R.drawable.ic_action_minimize,
                                "Minimize to Live Dock",
                                "Keep playing while you browse",
                                this::minimizeToBrowser
                        ),
                        VideoActionSheet.action(
                                R.drawable.ic_more_website,
                                "Video details",
                                "Return to the website view",
                                this::returnToWebPage
                        )
                )
        );
    }

    private void restartVideo() {
        if (player == null) return;
        player.seekTo(0L);
        player.play();
    }

    private void downloadCurrentVideo() {
        VideoDownloadStore.downloadKnown(
                this,
                title,
                pageUrl,
                "",
                mediaUrl,
                userAgent,
                cookies
        );
    }

    private String qualityLabel() {
        if (player == null) return "Quality: Auto";
        VideoSize size = player.getVideoSize();
        if (size.width <= 0 || size.height <= 0) return "Quality: Auto";
        return "Playing: " + size.width + "×" + size.height;
    }

    private void showSpeedMenu() {
        String[] labels = {"0.5×", "0.75×", "1×", "1.25×", "1.5×", "2×"};
        float[] speeds = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f};
        new ZeroChillDialog.Builder(this)
                .setTitle("Playback speed")
                .setItems(labels, (dialog, which) -> {
                    if (player != null) {
                        player.setPlaybackParameters(new PlaybackParameters(speeds[which]));
                        haptic(playerView);
                        showGesture(labels[which]);
                    }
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
                    showGesture(labels[which]);
                    haptic(playerView);
                })
                .show();
    }

    private void toggleWatchLater() {
        if (pageUrl == null || pageUrl.isEmpty()) {
            ZeroChillToast.makeText(this, "This video has no page to save.", ZeroChillToast.LENGTH_SHORT).show();
            return;
        }
        LibrarySaveActions.toggleWatchLater(this, OnlyFapVideoMetadata.basic(title, pageUrl, ""),
                () -> fullscreenControls.syncSaved(FavoriteStore.contains(this, pageUrl)));
        haptic(playerView);
    }

    private void sharePage() {
        ShitTokShareSheet.share(this, shareItem(), shareStream());
    }

    private NativeContentItem shareItem() {
        return new NativeContentItem(NativeContentItem.KIND_MEDIA,
                title, pageUrl, getIntent().getStringExtra(VideoDetailActivity.EXTRA_POSTER_URL),
                "", getIntent().getStringExtra(VideoDetailActivity.EXTRA_UPLOADER), "");
    }

    private CrazyShitRepository.StreamInfo shareStream() {
        return new CrazyShitRepository.StreamInfo(mediaUrl, pageUrl, title,
                getIntent().getStringExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER));
    }

    private void showPlaybackFailure() {
        if (failureShown || isFinishing()) return;
        failureShown = true;
        RatingFeedbackPrompt.recordPlaybackError(this);
        new ZeroChillDialog.Builder(this)
                .setTitle("Couldn't play this stream")
                .setMessage("This video isn't exposing a stream the native player can use. You can open the normal webpage instead.")
                .setCancelable(false)
                .setNegativeButton("Close", (dialog, which) -> finish())
                .setPositiveButton("Open page", (dialog, which) -> returnToWebPage())
                .show();
    }

    private void returnToWebPage() {
        recordHistory(false);
        if (pageUrl != null && !pageUrl.isEmpty()) {
            Intent result = new Intent();
            result.putExtra(EXTRA_FALLBACK_PAGE, pageUrl);
            setResult(RESULT_CANCELED, result);
        }
        finish();
    }

    private void minimizeToBrowser() {
        if (isFinishing() || isDestroyed()) return;
        if (openingAccount != ZeroChillSessionStore.accountEpoch()) {
            finish();
            return;
        }
        minimizing = true;
        savePosition();
        recordHistory(false);
        Intent result = new Intent();
        result.putExtra(EXTRA_MINIMIZED, true);
        result.putExtra(EXTRA_MEDIA_URL, mediaUrl);
        result.putExtra(EXTRA_PAGE_URL, pageUrl);
        result.putExtra(EXTRA_TITLE, title);
        result.putExtra(EXTRA_USER_AGENT, userAgent);
        result.putExtra(EXTRA_COOKIES, cookies);
        result.putExtra(VideoDetailActivity.EXTRA_POSTER_URL,
                getIntent().getStringExtra(VideoDetailActivity.EXTRA_POSTER_URL));
        result.putExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER,
                getIntent().getStringExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER));
        if (player != null) {
            result.putExtra(EXTRA_START_POSITION, player.getCurrentPosition());
            result.putExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, player.getPlayWhenReady()
                    && player.getPlaybackState() != Player.STATE_ENDED);
            result.putExtra(DockPlayback.EXTRA_SPEED, player.getPlaybackParameters().speed);
            result.putExtra(DockPlayback.EXTRA_VOLUME, player.getVolume());
            player.pause();
        }
        if (!DockPlayback.minimize(this, result)) {
            minimizing = false;
            resetMinimizeTransform();
            if (player != null && resumed && result.getBooleanExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, false))
                player.play();
            fullscreenControls.show();
        }
    }

    private boolean rememberPositionEnabled() {
        return true;
    }

    private String positionKey() {
        return "position_" + Integer.toHexString(mediaUrl.hashCode());
    }

    private void savePosition() {
        if (player == null || !rememberPositionEnabled()) return;
        long position = player.getCurrentPosition();
        long duration = safeDuration();
        SharedPreferences prefs = getSharedPreferences("player_positions", MODE_PRIVATE);
        if (position > 3000L && (duration <= 0L || position < duration - 5000L)) {
            prefs.edit().putLong(positionKey(), position).apply();
        }
    }

    private void recordHistory(boolean ended) {
        if (player == null || pageUrl == null || pageUrl.trim().isEmpty()) return;
        PlaybackHistoryStore.record(
                this,
                title,
                pageUrl,
                Math.max(0L, player.getCurrentPosition()),
                safeDuration(),
                ended
        );
    }

    private long safeDuration() {
        if (player == null) return 0L;
        long duration = player.getDuration();
        return duration > 0L && duration < Long.MAX_VALUE / 2 ? duration : 0L;
    }

    private boolean pipSupported() {
        return Build.VERSION.SDK_INT >= 26 &&
                getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }

    private boolean autoPipEnabled() {
        return getSharedPreferences("app_prefs", MODE_PRIVATE)
                .getBoolean("player_auto_pip", true);
    }

    private void configurePip() {
        if (!pipSupported()) return;
        try {
            PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder()
                    .setAspectRatio(new Rational(16, 9));
            if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(autoPipEnabled());
            setPictureInPictureParams(builder.build());
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (minimizing) return;
        if (autoPipEnabled() && pipSupported() && Build.VERSION.SDK_INT < 31 &&
                player != null && player.isPlaying()) {
            try {
                enterPictureInPictureMode(
                        new PictureInPictureParams.Builder()
                                .setAspectRatio(new Rational(16, 9))
                                .build()
                );
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (orientationListener != null) {
            if (isInPictureInPictureMode) orientationListener.disable();
            else if (resumed) orientationListener.enable();
        }
        resetMinimizeTransform();
        if (seekGestures != null) seekGestures.cancel();
        if (gestureLabel != null) gestureLabel.setVisibility(View.GONE);
        if (fullscreenControls != null) fullscreenControls.suspend(isInPictureInPictureMode);
        if (playerView != null) playerView.setUseController(!isInPictureInPictureMode);
        if (!isInPictureInPictureMode && fullscreenControls != null) fullscreenControls.show();
    }

    private void configureBackHandling() {
        if (Build.VERSION.SDK_INT >= 33) {
            systemBackCallback = this::handleBackNavigation;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    systemBackCallback
            );
        }
    }

    private void handleBackNavigation() {
        if (getSharedPreferences("app_prefs", MODE_PRIVATE)
                .getBoolean("minimize_on_back", true)) {
            minimizeToBrowser();
        } else {
            recordHistory(false);
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        handleBackNavigation();
    }

    private void setFullscreenUi(boolean enabled) {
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

    private void onPhysicalOrientation(SensorMediaOrientationListener.Position position) {
        if (position == SensorMediaOrientationListener.Position.LANDSCAPE) {
            sensorFullscreen = true;
            PhoneOrientationPolicy.enterSensorFullscreen(this);
        } else if (sensorFullscreen) {
            sensorFullscreen = false;
            PhoneOrientationPolicy.exitFullscreenVideo(this);
        }
    }

    private void showGesture(String text) {
        if (gestureLabel == null || dragMinimize) return;
        gestureLabel.setText(text);
        gestureLabel.setAlpha(1f);
        gestureLabel.setVisibility(View.VISIBLE);
        hideGestureSoon();
    }

    private void hideGestureSoon() {
        if (gestureLabel == null) return;
        gestureLabel.removeCallbacks(hideGestureRunnable);
        gestureLabel.postDelayed(hideGestureRunnable, 650L);
    }

    private final Runnable hideGestureRunnable = () -> {
        if (gestureLabel != null) {
            gestureLabel.animate()
                    .alpha(0f)
                    .setDuration(180L)
                    .withEndAction(() -> {
                        if (gestureLabel != null) gestureLabel.setVisibility(View.GONE);
                    })
                    .start();
        }
    };

    private void resetMinimizeTransform() {
        dragMinimize = false;
        if (videoSurface == null) return;
        videoSurface.animate().cancel();
        videoSurface.setScaleX(1f);
        videoSurface.setScaleY(1f);
        videoSurface.setTranslationY(0f);
        videoSurface.setAlpha(1f);
    }

    private String formatTime(long millis) {
        long total = Math.max(0L, millis / 1000L);
        long hours = total / 3600L;
        long minutes = (total % 3600L) / 60L;
        long seconds = total % 60L;
        if (hours > 0) return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    private void haptic(View view) {
        if (!getSharedPreferences("app_prefs", MODE_PRIVATE)
                .getBoolean("haptics_enabled", true)) return;
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private void updateViewTitle() {
        String displayedTitle = title == null || title.trim().isEmpty() ? "Video" : title;
        String count = ZeroChillSocialRepository.videoViewsLabel(pageUrl);
        if (titleView != null) titleView.setText(count.isEmpty() ? displayedTitle : displayedTitle + "  ·  " + count);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (effects != null) effects.resume(true);
        resumed = true;
        communityViews.setForeground(true);
        if (fullscreenControls != null) fullscreenControls.refreshAccount();
        if (orientationListener != null && !isInPictureInPictureMode()) {
            orientationListener.enable();
        }
    }

    @Override
    protected void onPause() {
        if (minimizing && !isFinishing()) {
            minimizing = false;
            resetMinimizeTransform();
            fullscreenControls.show();
        }
        if (effects != null) effects.resume(false);
        communityViews.setForeground(false);
        resumed = false;
        if (seekGestures != null) seekGestures.cancel();
        if (orientationListener != null) orientationListener.disable();
        super.onPause();
    }

    @Override
    protected void onStop() {
        savePosition();
        recordHistory(false);
        if (player != null && !isInPictureInPictureMode()) player.pause();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (effects != null) effects.bind(null, null);
        communityViews.unbind();
        if (orientationListener != null) orientationListener.disable();
        if (Build.VERSION.SDK_INT >= 33 && systemBackCallback != null) {
            try {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(systemBackCallback);
            } catch (Exception ignored) {
            }
            systemBackCallback = null;
        }
        savePosition();
        recordHistory(false);
        if (fullscreenControls != null) fullscreenControls.release();
        playbackScreen.clear();
        if (playerView != null) playerView.setPlayer(null);
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
