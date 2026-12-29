package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.media3.common.Player;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** Shared photo and video controls for native gallery viewers. */
final class OnlyFapViewerChrome extends FrameLayout {
    interface Actions {
        void close(); void favorite(); void playback(); void fullscreen();
        default void collections() { }
        default boolean canMinimize() { return false; }
        default void minimize() { }
        void more(View anchor); void hide();
    }
    private final Actions actions;
    private final LinearLayout stack, photoRow, photoPill, videoDock, transport, videoInfo;
    private final LinearLayout videoTools, timeline;
    private final TextView videoCount;
    private OnlyFapFilmstrip filmstrip;
    private IntFunction<NativeContentItem> itemAt;
    private IntConsumer jump;
    private Executor previewIo;
    private final int accent;
    private boolean stripOpen;
    private long elapsedSecond = -1, totalSecond = -1;
    private boolean playIcon;
    private final TextView photoName, photoPosition, videoTitle, videoPosition, elapsed, total;
    private String videoContextAction = "";
    private final ImageButton photoFavorite, videoFavorite, play, fullscreen, minimize;
    private final SeekBar seek;
    private Player player;
    private boolean video, shown = true, scrubbing, favorite, isFullscreen;
    private boolean artworkReady;
    private boolean menuHeld, held, disposed;
    private String key = "";
    private int position, count;
    private boolean contextReserved;
    private final Runnable hide = this::hideIfIdle;
    private void hideIfIdle() { if (shown && canAutoHide()) actions.hide(); }
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!shown || !video || player == null || !isAttachedToWindow()) return;
            updatePlayback();
            if (player.getPlayWhenReady() && player.getPlaybackState() == Player.STATE_READY)
                postDelayed(this, 250L);
        }
    };
    private final Player.Listener playerListener = new Player.Listener() {
        @Override public void onEvents(Player player, Player.Events events) {
            if (player != OnlyFapViewerChrome.this.player) return;
            refreshPlayback(); restartHide();
        }
    };

    OnlyFapViewerChrome(Context context, Actions actions) {
        super(context);
        this.actions = actions;
        accent = AppearanceTheme.accent(context);
        stack = new LinearLayout(context);
        stack.setOrientation(LinearLayout.VERTICAL);
        addView(stack, new LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
        // One lightweight, fixed shade behind both docks. Never samples live frames.
        setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0x66000000, 0x88000000, 0x99000000}));
        setTag("galleryViewerGlassControls");
        setPadding(dp(14), dp(6), dp(14), dp(14));
        photoRow = new LinearLayout(context);
        photoRow.setGravity(Gravity.CENTER_VERTICAL);
        // Photo controls float independently; only videos use a surrounding capsule.
        photoRow.setPadding(dp(3), dp(2), dp(3), dp(2));
        stack.addView(photoRow, new LinearLayout.LayoutParams(-1, -2));
        photoRow.addView(button(R.drawable.ic_more_close, "Close viewer", actions::close, true), cell());
        photoPosition = label(14, Color.WHITE);
        photoPosition.setGravity(Gravity.CENTER);
        photoPosition.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        photoPill = new LinearLayout(context); photoPill.setOrientation(LinearLayout.VERTICAL);
        photoPill.setGravity(Gravity.CENTER); photoPill.setBackground(dockGlass(context, 24));
        photoPill.setPadding(dp(8), 0, dp(8), 0);
        photoName = label(12, Color.WHITE); photoName.setGravity(Gravity.CENTER); photoName.setVisibility(GONE);
        photoPill.addView(photoName, new LinearLayout.LayoutParams(-1, -2));
        photoPill.addView(photoPosition, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams pill = new LinearLayout.LayoutParams(0, dp(48), 1f);
        pill.setMargins(dp(9), 0, dp(9), 0);
        photoRow.addView(photoPill, pill);
        photoFavorite = button(R.drawable.ic_action_heart_outline, "Favorite media", actions::favorite, true);
        photoFavorite.setOnLongClickListener(v -> { actions.collections(); return true; });
        photoRow.addView(photoFavorite, cell());
        ImageButton photoMore = button(R.drawable.ic_more_overflow, "More options", null, true);
        photoMore.setOnClickListener(v -> { setMenuOpen(true); actions.more(v); });
        LinearLayout.LayoutParams moreCell = cell(); moreCell.leftMargin = dp(9);
        photoRow.addView(photoMore, moreCell);

        videoDock = new LinearLayout(context);
        videoDock.setOrientation(LinearLayout.VERTICAL);
        videoDock.setPadding(0, dp(2), 0, dp(2));
        stack.addView(videoDock, new LinearLayout.LayoutParams(-1, -2));
        videoInfo = new LinearLayout(context);
        videoInfo.setGravity(Gravity.CENTER_VERTICAL);
        videoInfo.setPadding(dp(8), 0, dp(4), 0);
        LinearLayout text = new LinearLayout(context);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setGravity(Gravity.CENTER_VERTICAL);
        videoTitle = label(17, Color.WHITE);
        videoTitle.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD_ITALIC));
        videoTitle.setLetterSpacing(-.025f);
        videoTitle.setShadowLayer(dp(4), 0, dp(1), Color.BLACK);
        videoTitle.setPadding(0, 0, dp(4), 0);
        videoPosition = label(12, 0xDDFFFFFF);
        videoPosition.setShadowLayer(dp(3), 0, dp(1), Color.BLACK);
        text.addView(videoTitle, new LinearLayout.LayoutParams(-1, -2));
        text.addView(videoPosition, new LinearLayout.LayoutParams(-1, -2));
        videoInfo.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        videoCount = label(13, Color.WHITE);
        videoCount.setGravity(Gravity.CENTER);
        videoCount.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        videoCount.setBackground(new android.graphics.drawable.InsetDrawable(dockGlass(context, 19), 0, dp(5), 0, dp(5)));
        videoCount.setPadding(dp(10), 0, dp(10), 0);
        videoTools = new LinearLayout(context);
        videoTools.addView(videoCount, new LinearLayout.LayoutParams(-2, dp(48)));
        // Keep the primary transport centered and the filmstrip reachable even at 320dp.
        minimize = button(R.drawable.ic_action_minimize, "Minimize to Live Dock", actions::minimize, false);
        minimize.setBackground(new android.graphics.drawable.InsetDrawable(dockGlass(context, 19), dp(5)));
        minimize.setColorFilter(accent);
        videoTools.addView(minimize, cell());
        videoInfo.addView(videoTools, new LinearLayout.LayoutParams(-2, dp(48)));
        videoDock.addView(videoInfo, new LinearLayout.LayoutParams(-1, -2));
        timeline = new LinearLayout(context);
        timeline.setPadding(dp(8), 0, dp(8), 0);
        timeline.setGravity(Gravity.CENTER_VERTICAL);
        elapsed = label(12, Color.WHITE);
        total = label(12, 0xDDFFFFFF);
        elapsed.setTypeface(android.graphics.Typeface.MONOSPACE);
        total.setTypeface(android.graphics.Typeface.MONOSPACE);
        elapsed.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        // Keep time labels readable over bright video without a timeline-sized scrim.
        elapsed.setShadowLayer(dp(2), 0, dp(1), 0xD9000000);
        total.setShadowLayer(dp(2), 0, dp(1), 0xD9000000);
        timeline.addView(elapsed, new LinearLayout.LayoutParams(-2, dp(36)));
        seek = new SeekBar(context);
        seek.setMax(1000); seek.setMinimumHeight(0);
        seek.setContentDescription("Video position");
        GradientDrawable thumb = new GradientDrawable(); thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(accent); thumb.setSize(dp(11), dp(11)); seek.setThumb(thumb);
        int trackHeight = dp(2);
        GradientDrawable track = new GradientDrawable(); track.setColor(0x66FFFFFF); track.setSize(dp(1), trackHeight); track.setCornerRadius(trackHeight);
        GradientDrawable active = new GradientDrawable(); active.setColor(accent); active.setSize(dp(1), trackHeight);
        android.graphics.drawable.ClipDrawable progress = new android.graphics.drawable.ClipDrawable(active,
                Gravity.LEFT, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        LayerDrawable layers = new LayerDrawable(new android.graphics.drawable.Drawable[]{track, progress});
        layers.setId(0, android.R.id.background); layers.setId(1, android.R.id.progress);
        layers.setLayerGravity(0, Gravity.FILL_HORIZONTAL | Gravity.CENTER_VERTICAL); layers.setLayerHeight(0, trackHeight);
        layers.setLayerGravity(1, Gravity.FILL_HORIZONTAL | Gravity.CENTER_VERTICAL); layers.setLayerHeight(1, trackHeight);
        seek.setProgressDrawable(layers); seek.setSplitTrack(false);
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(0, dp(36), 1f);
        trackParams.setMargins(dp(5), 0, dp(5), 0); timeline.addView(seek, trackParams);
        timeline.addView(total, new LinearLayout.LayoutParams(-2, dp(36)));
        videoDock.addView(timeline, new LinearLayout.LayoutParams(-1, -2));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { scrubbing = true; hold(); }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (player != null && canSeek()) player.seekTo(player.getDuration() * bar.getProgress() / 1000L);
                scrubbing = false; interact();
            }
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (user && player != null && player.getDuration() > 0) {
                    setElapsed(player.getDuration() * value / 1000L);
                    if (!scrubbing && canSeek()) player.seekTo(player.getDuration() * value / 1000L);
                    interact();
                }
            }
        });
        transport = new LinearLayout(context);
        transport.setGravity(Gravity.CENTER_VERTICAL);
        transport.setBackground(dockGlass(context, 28));
        transport.setPadding(dp(4), 0, dp(4), 0);
        ImageButton close = button(R.drawable.ic_more_close, "Close viewer", actions::close, false);
        play = button(R.drawable.ic_player_play, "Play video", actions::playback, false);
        GradientDrawable hero = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{androidx.core.graphics.ColorUtils.blendARGB(accent, Color.WHITE, .36f), accent});
        hero.setShape(GradientDrawable.OVAL);
        hero.setStroke(dp(1), 0x60FFFFFF);
        play.setBackground(new android.graphics.drawable.InsetDrawable(hero, dp(3)));
        play.setColorFilter(AppearanceTheme.onAccent(context));
        play.setPadding(dp(11), dp(11), dp(11), dp(11));
        videoFavorite = button(R.drawable.ic_action_heart_outline, "Favorite media", actions::favorite, false);
        videoFavorite.setOnLongClickListener(v -> { actions.collections(); return true; });
        fullscreen = button(R.drawable.ic_action_fullscreen, "Fullscreen", actions::fullscreen, false);
        ImageButton more = button(R.drawable.ic_more_overflow, "More options", null, false);
        more.setOnClickListener(v -> { setMenuOpen(true); actions.more(v); });
        for (ImageButton button : new ImageButton[]{close, videoFavorite, play, fullscreen, more}) {
            transport.addView(button, button == play ? new LinearLayout.LayoutParams(dp(52), dp(52))
                    : new LinearLayout.LayoutParams(0, dp(48), 1f));
        }
        videoDock.addView(transport, new LinearLayout.LayoutParams(-1, dp(56)));
        ViewCompat.setOnApplyWindowInsetsListener(this, (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            setPadding(dp(14) + safe.left, dp(6), dp(14) + safe.right, dp(14) + safe.bottom);
            return insets;
        });
        updateMedia("", "", 0, 0, false);
    }

    void updateMedia(String key, String title, int position, int count, boolean video) {
        if (!this.key.equals(key)) { favorite = false; artworkReady = video; }
        this.key = key; this.position = position; this.count = count; this.video = video;
        photoRow.setVisibility(video ? GONE : VISIBLE); videoDock.setVisibility(video ? VISIBLE : GONE);
        String countLabel = position > 0 ? position + " of " + count : "Media";
        photoPosition.setText(countLabel); photoPosition.setContentDescription(title + ", " + countLabel);
        videoTitle.setText(title.isEmpty() ? "Video" : title);
        videoCount.setText(countLabel);
        if (stripOpen && !canBrowse()) collapseFilmstrip();
        if (stripOpen) filmstrip.show(position - 1, count);
        updateStripToggle();
        videoContextAction = "";
        updateVideoViews();
        updateFavorite(favorite); refreshPlayback(); restartHide();
    }
    void setFilmstrip(IntFunction<NativeContentItem> itemAt, IntConsumer jump, Executor io) {
        this.itemAt = itemAt;
        this.jump = jump;
        previewIo = io;
        updateStripToggle();
    }

    private boolean canBrowse() { return itemAt != null && position > 0 && count > 1; }

    private void updateStripToggle() {
        boolean enabled = canBrowse();
        View target = video ? videoCount : photoPill;
        TextView counter = video ? videoCount : photoPosition;
        target.setOnClickListener(enabled ? v -> toggleFilmstrip() : null);
        target.setClickable(enabled);
        target.setFocusable(enabled);
        target.setContentDescription(enabled ? (stripOpen ? "Hide filmstrip, " : "Show filmstrip, ")
                + counter.getText() : null);
        // A relative icon may resolve only after the first layout, clipping the
        // last digits of a centered counter. Include it in the initial measurement.
        boolean rtl = (counter.isLayoutDirectionResolved() ? counter.getLayoutDirection()
                : getResources().getConfiguration().getLayoutDirection()) == LAYOUT_DIRECTION_RTL;
        android.graphics.drawable.Drawable[] icons = counter.getCompoundDrawables();
        if (enabled != (icons[rtl ? 2 : 0] != null) || icons[rtl ? 0 : 2] != null) {
            int icon = enabled ? R.drawable.ic_gallery_strip : 0;
            counter.setCompoundDrawablesWithIntrinsicBounds(rtl ? 0 : icon, 0, rtl ? icon : 0, 0);
            counter.setCompoundDrawablePadding(dp(6));
            counter.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(accent));
        }
    }

    private void toggleFilmstrip() {
        if (disposed || !shown || !canBrowse()) return;
        if (collapseFilmstrip()) return;
        if (filmstrip == null) {
            filmstrip = new OnlyFapFilmstrip(getContext(), itemAt, index -> {
                collapseFilmstrip();
                if (index != position - 1) jump.accept(index);
            }, previewIo);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(OnlyFapFilmstrip.HEIGHT_DP));
            params.bottomMargin = dp(6);
            stack.addView(filmstrip, 0, params);
        }
        stripOpen = true;
        removeCallbacks(hide);
        filmstrip.setVisibility(VISIBLE);
        filmstrip.show(position - 1, count);
        updateStripToggle();
    }

    boolean collapseFilmstrip() {
        if (!stripOpen) return false;
        stripOpen = false;
        filmstrip.clear();
        filmstrip.setVisibility(GONE);
        updateStripToggle();
        restartHide();
        return true;
    }

    TextView creatorLabel() { return photoName; }
    void reserveContextLine() {
        contextReserved = true;
        if (photoName.getVisibility() != VISIBLE) photoName.setVisibility(INVISIBLE);
        photoPosition.setTextSize(10);
    }
    void setCreatorAction(String name, Runnable action) {
        photoName.setText(name);
        boolean show = name != null && !name.isEmpty() && action != null;
        if (contextReserved) {
            photoName.setVisibility(show ? VISIBLE : INVISIBLE);
            photoPosition.setTextSize(10);
        } else {
            photoName.setVisibility(show ? VISIBLE : GONE);
            photoPosition.setTextSize(show ? 10 : 14);
        }
        String description = !show ? name
                : "View Album".equals(name) || name.startsWith("View Album") || name.startsWith("View Creator")
                ? name : "Open gallery for " + name;
        photoName.setContentDescription(description);
        photoName.setOnClickListener(!show ? null : v -> { interact(); action.run(); });
        photoName.setClickable(show);
        photoName.setFocusable(show);
        videoContextAction = show && video ? name : "";
        updateVideoViews();
        if (show && video) {
            videoPosition.setTextColor(AppearanceTheme.accent(getContext()));
            videoPosition.setContentDescription(description);
            videoPosition.setOnClickListener(v -> { interact(); action.run(); });
            videoPosition.setClickable(true);
            videoPosition.setFocusable(true);
        } else {
            videoPosition.setTextColor(0xDDFFFFFF);
            videoPosition.setContentDescription(null);
            videoPosition.setOnClickListener(null);
            videoPosition.setClickable(false);
            videoPosition.setFocusable(false);
        }
    }
    boolean isScrubbing() { return scrubbing; }

    void updateVideoViews() {
        if (!video) return;
        String views = ZeroChillSocialRepository.videoViewsLabel(key);
        String subtitle = videoContextAction.isEmpty() ? views
                : views.isEmpty() ? videoContextAction : videoContextAction + "  ·  " + views;
        videoPosition.setText(subtitle);
        videoPosition.setVisibility(subtitle.isEmpty() ? GONE : VISIBLE);
    }

    void updateFavorite(boolean value) {
        favorite = value;
        for (ImageButton button : new ImageButton[]{photoFavorite, videoFavorite}) {
            button.setImageResource(value ? R.drawable.ic_action_heart_filled : R.drawable.ic_action_heart_outline);
            button.setColorFilter(AppearanceTheme.reaction(getContext(), value));
            button.setSelected(value);
            button.setContentDescription(value ? "Unfavorite media" : "Favorite media");
            button.setEnabled(position > 0); button.setAlpha(position > 0 ? 1f : .35f);
        }
    }
    void updatePlayer(Player incoming) {
        if (player != null) player.removeListener(playerListener);
        player = incoming;
        if (player != null) player.addListener(playerListener);
        refreshPlayback(); restartHide();
    }
    void updateOrientation(boolean canFullscreen, boolean fullscreen) {
        if (isFullscreen != fullscreen) {
            isFullscreen = fullscreen;
            requestLayout();
        }
        this.fullscreen.setVisibility(canFullscreen ? VISIBLE : GONE);
        this.fullscreen.setImageResource(fullscreen ? R.drawable.ic_action_fullscreen_exit : R.drawable.ic_action_fullscreen);
        this.fullscreen.setContentDescription(fullscreen ? "Exit fullscreen" : "Fullscreen");
    }
    void setVisible(boolean visible) {
        if (disposed) return;
        if (visible) held = false;
        else {
            // A canceled touch stream need not deliver SeekBar.onStopTrackingTouch.
            // Never carry a stale drag or window hold into the next resume.
            collapseFilmstrip();
            scrubbing = held = menuHeld = false;
            updatePlayback();
        }
        shown = visible; animate().cancel(); removeCallbacks(tick); removeCallbacks(hide);
        if (visible) { setVisibility(VISIBLE); setAlpha(1f); refreshPlayback(); restartHide(); }
        else if (ZeroChillMotion.animationsEnabled(getContext())) {
            animate().alpha(0f).setDuration(140L).withEndAction(() -> { if (!shown) setVisibility(INVISIBLE); }).start();
        } else { setAlpha(0f); setVisibility(INVISIBLE); }
    }
    void artworkReady() { artworkReady = true; restartHide(); }
    void setMenuOpen(boolean open) {
        if (disposed) return;
        menuHeld = open;
        if (open) removeCallbacks(hide); else restartHide();
    }
    void hold() { held = true; removeCallbacks(hide); }
    void interact() { held = false; restartHide(); }
    void dispose() {
        disposed = true; collapseFilmstrip(); shown = false; menuHeld = held = scrubbing = false;
        removeCallbacks(tick); removeCallbacks(hide); animate().cancel(); updatePlayer(null);
    }
    private boolean canSeek() { return player != null && player.getDuration() > 0
            && player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM); }
    private boolean canAutoHide() {
        AccessibilityManager manager = getContext().getSystemService(AccessibilityManager.class);
        return !disposed && !stripOpen && !menuHeld && !held && !scrubbing && (manager == null || !manager.isTouchExplorationEnabled())
                && (video ? player != null && player.getPlayWhenReady() && player.getPlaybackState() == Player.STATE_READY : artworkReady);
    }
    private void restartHide() { removeCallbacks(hide); if (shown && canAutoHide() && isAttachedToWindow()) postDelayed(hide, 3200L); }
    private void refreshPlayback() {
        removeCallbacks(tick);
        updatePlayback();
        if (shown && video && isAttachedToWindow() && player != null && player.getPlayWhenReady()
                && player.getPlaybackState() == Player.STATE_READY) postDelayed(tick, 250L);
    }
    private void setElapsed(long time) {
        if (time / 1000L == elapsedSecond) return;
        elapsedSecond = time / 1000L;
        elapsed.setText(clock(time));
    }
    private void updatePlayback() {
        minimize.setVisibility(video && player != null && actions.canMinimize() ? VISIBLE : INVISIBLE);
        boolean playing = player != null && player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
        if (playIcon != playing) {
            playIcon = playing;
            play.setImageResource(playing ? R.drawable.ic_player_pause : R.drawable.ic_player_play);
            play.setContentDescription(playing ? "Pause video" : "Play video");
        }
        long duration = player == null ? 0 : Math.max(0, player.getDuration());
        long current = player == null ? 0 : Math.max(0, player.getCurrentPosition());
        seek.setEnabled(canSeek());
        if (!scrubbing) { seek.setProgress(duration > 0 ? (int) (current * 1000L / duration) : 0); setElapsed(current); }
        long seconds = duration > 0 ? duration / 1000L : -2;
        if (seconds != totalSecond) {
            totalSecond = seconds;
            String label = duration > 0 ? clock(duration) : "--:--";
            total.setText(label);
            // Reserve a stable timeline width across 9:59 → 10:00 and hour boundaries.
            int width = (int) Math.ceil(total.getPaint().measureText(label.length() < 5 ? "00:00" : label));
            elapsed.setMinWidth(width);
            total.setMinWidth(width);
        }
    }
    static String clock(long milliseconds) {
        long seconds = Math.max(0, milliseconds) / 1000L;
        return seconds >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
    private ImageButton button(int icon, String description, Runnable action, boolean glass) {
        ImageButton button = new ImageButton(getContext()); button.setImageResource(icon);
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        int padding = dp(12);
        button.setPadding(padding, padding, padding, padding); button.setColorFilter(Color.WHITE);
        button.setContentDescription(description);
        button.setBackground(glass ? dockGlass(getContext(), 24) : null);
        if (action != null) button.setOnClickListener(v -> { interact(); action.run(); });
        ZeroChillMotion.installPressFeedback(button); return button;
    }
    /** Readable static optics: never samples a playing video or continuously records the pager. */
    static android.graphics.drawable.Drawable watchGlass(Context c, int radius) {
        int accent = AppearanceTheme.accent(c);
        float transparency = AppearanceTheme.glassTransparency(c);
        boolean off = AppearanceTheme.glassPreset(c) == AppearanceTheme.GlassPreset.OFF;
        int opacity = off ? 250 : Math.round(205 + AppearanceTheme.menuTint(c) * 30 - transparency * 58);
        GradientDrawable base = new GradientDrawable(); base.setCornerRadius(Math.round(radius * c.getResources().getDisplayMetrics().density));
        base.setColor(Color.argb(opacity, 14, 18, 24));
        base.setStroke(Math.round(c.getResources().getDisplayMetrics().density), Color.argb(Math.round(28 + AppearanceTheme.glassEdge(c) * 35), 220, 236, 255));
        GradientDrawable sheen = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{off ? Color.TRANSPARENT : 0x16FFFFFF, Color.TRANSPARENT, off ? Color.TRANSPARENT : (accent & 0xFFFFFF) | 0x10000000});
        sheen.setCornerRadius(Math.round(radius * c.getResources().getDisplayMetrics().density));
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{base, sheen});
    }
    private static android.graphics.drawable.Drawable dockGlass(Context context, int radius) {
        if (AppearanceTheme.glassPreset(context) == AppearanceTheme.GlassPreset.OFF)
            return watchGlass(context, radius);
        int accent = AppearanceTheme.accent(context);
        float density = context.getResources().getDisplayMetrics().density;
        int alpha = Math.max(0, Math.min(255, Math.round(238 - AppearanceTheme.glassTransparency(context) * 54
                + AppearanceTheme.menuTint(context) * 10)));
        int color = Color.argb(alpha, 7, 11, 17);
        GradientDrawable edge = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{(accent & 0xffffff) | 0xB0000000, 0x44FFFFFF,
                        (accent & 0xffffff) | 0x54000000});
        edge.setCornerRadius(radius * density);
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.argb(alpha, 28, 27, 39), color, color});
        base.setCornerRadius((radius - 1) * density);
        GradientDrawable sheen = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x16FFFFFF, Color.TRANSPARENT, (accent & 0xffffff) | 0x14000000});
        sheen.setCornerRadius((radius - 1) * density);
        int inset = Math.max(1, Math.round(density));
        LayerDrawable layers = new LayerDrawable(new android.graphics.drawable.Drawable[]{edge, base, sheen});
        layers.setLayerInset(1, inset, inset, inset, inset);
        layers.setLayerInset(2, inset, inset, inset, inset);
        return layers;
    }

    private TextView label(int size, int color) {
        TextView label = new TextView(getContext()); label.setTextColor(color); label.setTextSize(size);
        label.setSingleLine(true);
        // Measure centered counters against the chip, without waiting for a pre-draw scroll correction.
        label.setHorizontallyScrolling(false);
        label.setEllipsize(TextUtils.TruncateAt.END); label.setGravity(Gravity.CENTER_VERTICAL); return label;
    }
    private LinearLayout.LayoutParams cell() { return new LinearLayout.LayoutParams(dp(48), dp(48)); }
    private int dp(int value) { return Math.round(getResources().getDisplayMetrics().density * value); }
    private void foldInformation(boolean folded) {
        if ((videoInfo.getParent() == transport) == folded) return;
        // Fold the information into the transport row in landscape to leave more of the frame visible.
        ((LinearLayout) videoInfo.getParent()).removeView(videoInfo);
        videoTitle.setTextSize(folded ? 14 : 17);
        for (int i = 0; i < transport.getChildCount(); i++) {
            View button = transport.getChildAt(i);
            if (button != play) button.setLayoutParams(folded ? cell() : new LinearLayout.LayoutParams(0, dp(48), 1f));
        }
        if (folded) transport.addView(videoInfo, 1, new LinearLayout.LayoutParams(0, -1, 1f));
        else videoDock.addView(videoInfo, 0, new LinearLayout.LayoutParams(-1, -2));
    }

    @Override protected void onMeasure(int width, int height) {
        // Limit the controls, not the bottom shade, on wide screens.
        int room = MeasureSpec.getSize(width) - getPaddingLeft() - getPaddingRight();
        stack.getLayoutParams().width = Math.max(0, Math.min(room, dp(video ? 592 : 522)));
        foldInformation(isFullscreen);
        // On short, narrow landscape windows move the two chips beside the timeline, leaving
        // room for the creator link without adding an extra row over the video.
        boolean compact = isFullscreen && (room < dp(532) || getResources().getConfiguration().fontScale > 1.25f);
        LinearLayout toolsParent = compact ? timeline : videoInfo;
        if (toolsParent != videoTools.getParent()) {
            ((LinearLayout) videoTools.getParent()).removeView(videoTools);
            toolsParent.addView(videoTools, new LinearLayout.LayoutParams(-2, dp(48)));
        }
        super.onMeasure(width, height);
    }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); if (shown) refreshPlayback(); restartHide(); ViewCompat.requestApplyInsets(this); }
    @Override protected void onDetachedFromWindow() { collapseFilmstrip(); removeCallbacks(tick); removeCallbacks(hide); animate().cancel(); super.onDetachedFromWindow(); }
}
