package com.webapp.crazyshit;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.PlayerControlView;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.TimeBar;

/** Shows chrome uses ShitTok's timing and layout without owning playback or orientation. */
@UnstableApi
final class ShowsFullscreenControls {
    private static final int LANDSCAPE_END_GUTTER_DP = 20;

    private final PlayerControlView view;
    private final View chrome;
    private final PlayerControlView controller;
    private int progressBaseEndPadding;
    private int drawerHeight;
    private ShowsLandscapeMotion drawer;
    private final TextView elapsed;
    private final TextView remaining;
    private Player player;
    private boolean scrubbing;
    private boolean touchingControl;
    private boolean visible;
    private boolean suspended;
    private boolean showsLandscapeMode;
    private long hideDelayMs = FullscreenPlayerStyle.HIDE_DELAY_MS;
    private java.util.function.Consumer<Boolean> visibilityListener;
    private boolean standaloneLiked;
    private String standaloneOwner;
    private String standaloneLikeTarget = "";
    private int standaloneLikeGeneration;
    private final Runnable autoHide = this::hide;
    private final Player.Listener listener = new Player.Listener() {
        @Override public void onEvents(Player player, Player.Events events) {
            if (player != ShowsFullscreenControls.this.player || suspended) return;
            syncPausedChrome();
            if (!events.containsAny(Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_POSITION_DISCONTINUITY)) return;
            if (!shouldAutoHide(player.getPlayWhenReady(), player.getPlaybackState())) {
                show();
            } else {
                scheduleHide();
            }
        }
    };

    ShowsFullscreenControls(PlayerView playerView) {
        this((PlayerControlView) playerView.findViewById(androidx.media3.ui.R.id.exo_controller));
        playerView.setControllerShowTimeoutMs(0);
        playerView.setControllerHideOnTouch(false);
    }

    ShowsFullscreenControls(PlayerControlView view) {
        this.view = view;
        chrome = view.findViewById(R.id.shows_fullscreen_chrome);
        controller = view;
        elapsed = view.findViewById(androidx.media3.ui.R.id.exo_position);
        remaining = view.findViewById(R.id.shows_remaining);
        LinearLayout progress = view.findViewById(R.id.shows_progress_row);
        progressBaseEndPadding = progress.getPaddingEnd();
        controller.setAnimationEnabled(false);
        controller.setShowTimeoutMs(0);
        observeControlTouches(chrome);
        view.findViewById(R.id.shows_top_scrim).setBackground(FullscreenPlayerStyle.topScrim());
        view.findViewById(R.id.shows_bottom_scrim).setBackground(FullscreenPlayerStyle.bottomScrim());
        controller.setProgressUpdateListener((position, buffered) -> {
            if (!scrubbing) updateTimes(position);
        });
        TimeBar progressBar = view.findViewById(androidx.media3.ui.R.id.exo_progress);
        if (progressBar instanceof androidx.media3.ui.DefaultTimeBar) {
            androidx.media3.ui.DefaultTimeBar themed = (androidx.media3.ui.DefaultTimeBar) progressBar;
            int accent = AppearanceTheme.accent(view.getContext());
            themed.setPlayedColor(accent);
            themed.setScrubberColor(accent);
        }
        progressBar.addListener(new TimeBar.OnScrubListener() {
            @Override public void onScrubStart(TimeBar timeBar, long position) {
                scrubbing = true;
                show();
                updateTimes(position);
            }
            @Override public void onScrubMove(TimeBar timeBar, long position) {
                updateTimes(position);
            }
            @Override public void onScrubStop(TimeBar timeBar, long position, boolean canceled) {
                scrubbing = false;
                updateTimes(canceled && player != null ? player.getCurrentPosition() : position);
                scheduleHide();
            }
        });
        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            applyInsets(insets);
            return insets;
        });
        view.post(() -> {
            applyInsets(ViewCompat.getRootWindowInsets(view));
            ViewCompat.requestApplyInsets(view);
        });
        if (view.getContext() instanceof PlayerActivity) {
            bindStandaloneLike((PlayerActivity) view.getContext());
        }
    }

    /** Stronger contrast for Shows without changing the standalone and gallery controller layouts. */
    void styleForShows() {
        TextView title = view.findViewById(R.id.player_title);
        title.setTextSize(16);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        for (TextView label : new TextView[]{title, elapsed, remaining}) {
            label.setShadowLayer(dp(3), 0f, dp(1), Color.BLACK);
        }
        for (TextView time : new TextView[]{elapsed, remaining}) {
            time.setTextSize(13);
            time.setFontFeatureSettings("tnum");
        }
        elapsed.setText(FullscreenPlayerStyle.time(0));
        remaining.setText("–:––");
        view.findViewById(R.id.shows_top_scrim).setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xB8000000, 0x65000000, 0x20000000, Color.TRANSPARENT}));
        view.findViewById(R.id.shows_bottom_scrim).setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, 0x1F000000, 0x60000000, 0xBC000000}));
        androidx.media3.ui.DefaultTimeBar bar = view.findViewById(androidx.media3.ui.R.id.exo_progress);
        bar.setUnplayedColor(0x55FFFFFF);
        bar.setBufferedColor(0xADFFFFFF);
    }

    void installCinema(Runnable minimize) {
        CinemaChrome.install(view, true, minimize);
        observeControlTouches(chrome);
        progressBaseEndPadding = view.findViewById(R.id.shows_progress_row).getPaddingEnd();
    }

    void setDrawer(ShowsLandscapeMotion drawer) { this.drawer = drawer; }

    void setDrawerHeight(int height) {
        if (height == drawerHeight) return;
        drawerHeight = height;
        applyInsets(ViewCompat.getRootWindowInsets(view));
    }

    boolean isScrubbing() { return scrubbing; }

    void bind(Player player) {
        view.removeCallbacks(autoHide);
        scrubbing = false;
        touchingControl = false;
        if (this.player != null) this.player.removeListener(listener);
        this.player = player;
        player.addListener(listener);
        syncPausedChrome();
        if (!suspended) show();
    }

    boolean isVisible() { return visible; }

    void setLandscapeVisibilityListener(java.util.function.Consumer<Boolean> listener) {
        visibilityListener = listener;
        hideDelayMs = listener == null ? FullscreenPlayerStyle.HIDE_DELAY_MS : 2500L;
    }

    void setShowsLandscapeMode(boolean enabled) {
        if (showsLandscapeMode == enabled) return;
        showsLandscapeMode = enabled;
        LinearLayout actions = view.findViewById(R.id.shows_action_row);
        LinearLayout progress = view.findViewById(R.id.shows_progress_row);
        View toggle = view.findViewById(R.id.shows_fullscreen_toggle);
        ((ViewGroup) toggle.getParent()).removeView(toggle);
        if (enabled) progress.addView(toggle);
        else actions.addView(toggle);
        progress.setPaddingRelative(
                progress.getPaddingStart(),
                progress.getPaddingTop(),
                progressBaseEndPadding + (enabled ? dp(LANDSCAPE_END_GUTTER_DP) : 0),
                progress.getPaddingBottom()
        );
        actions.setVisibility(enabled ? View.GONE : View.VISIBLE);
        applyInsets(ViewCompat.getRootWindowInsets(view));
        if (player != null) updateTimes(player.getCurrentPosition());
    }

    void holdInteraction(boolean holding) {
        touchingControl = holding;
        if (!suspended) show();
    }

    void show() {
        if (suspended) return;
        visible = true;
        if (visibilityListener != null) visibilityListener.accept(true);
        chrome.animate().cancel();
        chrome.setAlpha(1f);
        view.show();
        syncPausedChrome();
        scheduleHide();
    }

    void hide() {
        view.removeCallbacks(autoHide);
        if (!visible) return;
        visible = false;
        if (visibilityListener != null) visibilityListener.accept(false);
        chrome.animate().cancel();
        chrome.animate().alpha(0f).setDuration(ZeroChillMotion.duration(view.getContext(), FullscreenPlayerStyle.FADE_MS))
                .withEndAction(() -> { if (!visible) view.hide(); }).start();
    }

    void suspend(boolean suspended) {
        this.suspended = suspended;
        if (suspended) {
            scrubbing = false;
            touchingControl = false;
            visible = false;
            view.removeCallbacks(autoHide);
            chrome.animate().cancel();
            view.hide();
        } else show();
    }

    void release() {
        view.removeCallbacks(autoHide);
        chrome.animate().cancel();
        visible = false;
        scrubbing = false;
        touchingControl = false;
        view.hide();
        standaloneLikeGeneration++;
        if (player != null) player.removeListener(listener);
        controller.setPlayer(null);
        player = null;
    }

    void onVideoTap() {
        if (!visible || (showsLandscapeMode && (player == null ||
                !shouldAutoHide(player.getPlayWhenReady(), player.getPlaybackState())))) show();
        else hide();
    }

    static boolean shouldAutoHide(boolean playWhenReady, int playbackState) {
        return playWhenReady && playbackState != Player.STATE_ENDED;
    }

    private void scheduleHide() {
        view.removeCallbacks(autoHide);
        if (visible && !suspended && !scrubbing && !touchingControl && player != null &&
                shouldAutoHide(player.getPlayWhenReady(), player.getPlaybackState())) {
            view.postDelayed(autoHide, hideDelayMs);
        }
    }

    private void observeControlTouches(View child) {
        if (child instanceof ImageButton) {
            Object feedback = child.getTag(R.id.zerochill_motion_installed);
            child.setOnTouchListener((v, event) -> {
                if (feedback instanceof View.OnTouchListener press) press.onTouch(v, event);
                if (suspended || player == null) return false;
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    touchingControl = true;
                    show();
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    touchingControl = false;
                    show();
                }
                // Observe without consuming: Media3 and the host still own each button action.
                return false;
            });
        } else if (child instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) child;
            for (int i = 0; i < group.getChildCount(); i++) observeControlTouches(group.getChildAt(i));
        }
    }

    private void syncPausedChrome() {
        // Keep transport available while paused.
        view.findViewById(androidx.media3.ui.R.id.exo_center_controls).setVisibility(View.VISIBLE);
    }

    private void updateTimes(long position) {
        long duration = player == null ? 0L : Math.max(0L, player.getDuration());
        String positionText = FullscreenPlayerStyle.time(position);
        if (!positionText.contentEquals(elapsed.getText())) elapsed.setText(positionText);
        String endText = showsLandscapeMode ? FullscreenPlayerStyle.time(duration)
                : FullscreenPlayerStyle.remaining(position, duration);
        if (!endText.contentEquals(remaining.getText())) remaining.setText(endText);
    }

    void syncSaved(boolean saved) {
        syncSaved(saved, false);
    }

    void syncSaved(boolean saved, boolean options) {
        ImageButton save = view.findViewById(R.id.shows_save);
        save.setImageResource(saved ? R.drawable.ic_nav_saved : R.drawable.ic_action_save_outline);
        save.setSelected(saved);
        save.setColorFilter(saved ? AppearanceTheme.accent(view.getContext()) : Color.WHITE);
        save.setContentDescription(options ? (saved ? "Saved to Watch Later, save options" : "Save options")
                : (saved ? "Remove from Watch Later" : "Save to Watch Later"));
    }

    void syncLiked(boolean liked, boolean enabled) {
        ImageButton like = view.findViewById(R.id.shows_like);
        like.setImageResource(liked ? R.drawable.ic_action_heart_filled : R.drawable.ic_action_heart_outline);
        like.setColorFilter(AppearanceTheme.reaction(view.getContext(), liked));
        like.setSelected(liked);
        like.setEnabled(enabled);
        like.setContentDescription(liked ? "Unlike this video" : "Like this video");
    }

    void refreshAccount() {
        if (view.getContext() instanceof PlayerActivity) {
            PlayerActivity host = (PlayerActivity) view.getContext();
            if (!ZeroChillSessionStore.currentUserId(host).equals(standaloneOwner)) bindStandaloneLike(host);
        }
    }

    private void bindStandaloneLike(PlayerActivity host) {
        String target = host.getIntent().getStringExtra(PlayerActivity.EXTRA_PAGE_URL);
        target = target == null ? "" : target.trim();
        standaloneLikeTarget = target;
        standaloneOwner = ZeroChillSessionStore.currentUserId(host);
        ImageButton like = view.findViewById(R.id.shows_like);
        if (target.isEmpty()) {
            syncLiked(false, false);
            return;
        }

        standaloneLiked = false;
        syncLiked(false, false);
        final String owner = ZeroChillSessionStore.currentUserId(host);
        final String page = target;
        int generation = ++standaloneLikeGeneration;
        ZeroChillSocialRepository.videoLikeState(host, page, (state, error) ->
                host.runOnUiThread(() -> {
                    if (generation != standaloneLikeGeneration || !page.equals(standaloneLikeTarget)) return;
                    if (!owner.equals(ZeroChillSessionStore.currentUserId(host))) {
                        bindStandaloneLike(host); return;
                    }
                    if (error == null && state != null) standaloneLiked = state.liked;
                    syncLiked(standaloneLiked, true);
                })
        );

        like.setOnClickListener(v -> {
            if (!ZeroChillAccountRepository.hasStoredSession(host)) {
                host.startActivity(new Intent(host, ZeroChillAccountActivity.class));
                return;
            }
            final String writeOwner = ZeroChillSessionStore.currentUserId(host);
            boolean wasLiked = standaloneLiked;
            int writeGeneration = ++standaloneLikeGeneration; // Supersede pre-write reads.
            if (BuildConfig.ZEROCHILL_V7_TRAFFIC) standaloneLiked = !wasLiked;
            syncLiked(standaloneLiked, false);
            ZeroChillSocialRepository.toggleVideoLike(host, page, wasLiked, (state, error) ->
                    host.runOnUiThread(() -> {
                        if (writeGeneration != standaloneLikeGeneration || !page.equals(standaloneLikeTarget)) return;
                        if (!writeOwner.equals(ZeroChillSessionStore.currentUserId(host))) {
                            bindStandaloneLike(host); return;
                        }
                        if (error != null || state == null) {
                            standaloneLiked = wasLiked;
                            syncLiked(standaloneLiked, true);
                            ZeroChillToast.makeText(
                                    host,
                                    error == null ? "Unable to update the like." : error.getMessage(),
                                    ZeroChillToast.LENGTH_LONG
                            ).show();
                            return;
                        }
                        standaloneLiked = state.liked;
                        syncLiked(standaloneLiked, true);
                        show();
                    })
            );
        });
    }

    void applyInsets(WindowInsetsCompat insets) {
        Insets edges = insets == null ? Insets.NONE : insets.getInsets(
                WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.systemBars());
        int bottom = FullscreenPlayerStyle.bottomInset(insets) + dp(4);
        if (insets != null) bottom = Math.max(bottom, edges.bottom + dp(4));
        // The scrims and center transport follow the picture. Only interactive rows
        // need to clear the cutout, including when the device rotates to the other side.
        safeRow(R.id.player_top_controls, edges, 0);
        safeRow(R.id.shows_action_row, edges, 0);
        safeRow(R.id.shows_progress_row, edges, dp(8));
        if (drawer != null) drawer.insets(edges.left, edges.right, bottom);
        View center = view.findViewById(androidx.media3.ui.R.id.exo_center_controls);
        if (center.getParent() == chrome)
            center.setTranslationY((edges.top - drawerHeight - bottom - (showsLandscapeMode ? 0 : dp(36))) / 2f);
        View header = view.findViewById(R.id.player_top_controls);
        FrameLayout.LayoutParams headerParams = (FrameLayout.LayoutParams) header.getLayoutParams();
        headerParams.topMargin = edges.top;
        header.setLayoutParams(headerParams);
        setBottomMargin(R.id.shows_action_row, bottom);
        setBottomMargin(R.id.shows_progress_row, bottom + drawerHeight +
                (showsLandscapeMode ? 0 : dp(FullscreenPlayerStyle.ACTION_ROW_DP)));
        view.findViewById(R.id.shows_top_scrim).getLayoutParams().height =
                dp(FullscreenPlayerStyle.TOP_SCRIM_DP) + edges.top;
        view.findViewById(R.id.shows_bottom_scrim).getLayoutParams().height =
                dp(FullscreenPlayerStyle.BOTTOM_SCRIM_DP) + bottom + drawerHeight;
        chrome.requestLayout();
    }

    private void safeRow(int id, Insets edges, int gap) {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) view.findViewById(id).getLayoutParams();
        params.setMarginStart(edges.left + gap);
        params.setMarginEnd(edges.right + gap);
    }

    private void setBottomMargin(int id, int margin) {
        View child = view.findViewById(id);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) child.getLayoutParams();
        params.bottomMargin = margin;
        child.setLayoutParams(params);
    }

    private int dp(int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }
}
