package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import java.util.function.Consumer;

@UnstableApi
final class PlayerEffects implements Player.Listener {
    private static final String AMBIENT = "player_ambient_edges";
    private final PlayerView surface;
    private final View content;
    private final PlayerScrubber seek;
    private final GalleryVideoAmbient ambient;
    private final TextView zoom;
    private final ScaleGestureDetector pinch;
    private final Rect bounds = new Rect();
    private final Runnable hideZoom;
    private Player player;
    private boolean resumed, enabled, inside, intercepting, scaling;
    private float scale = 1f, startX, startY;

    PlayerEffects(FrameLayout host, PlayerView surface, View fullscreen) {
        this.surface = surface;
        Context c = host.getContext();
        content = surface.findViewById(androidx.media3.ui.R.id.exo_content_frame);
        enabled = AppearanceTheme.prefs(c).getBoolean(AMBIENT, DockTheme.read(c).getStyle() != DockStyle.OLED);
        ambient = new GalleryVideoAmbient(c);
        surface.setBackgroundColor(Color.TRANSPARENT);
        host.addView(ambient, 0, new FrameLayout.LayoutParams(-1,-1));
        surface.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (r-l != or-ol || b-t != ob-ot) sync();
        });
        seek = new PlayerScrubber(host);
        seek.attach(surface);
        if (fullscreen != null) seek.attach(fullscreen);
        zoom = new TextView(c);
        zoom.setTextColor(Color.WHITE);
        zoom.setGravity(Gravity.CENTER);
        zoom.setTextSize(14);
        zoom.setBackground(CinemaChrome.glass(c, 20, true));
        zoom.setVisibility(View.GONE);
        zoom.setContentDescription("Reset zoom");
        zoom.setOnClickListener(v -> resetZoom());
        hideZoom = () -> zoom.setVisibility(View.GONE);
        host.addView(zoom, new FrameLayout.LayoutParams(dp(98),dp(48),Gravity.CENTER));
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float factor = detector.getScaleFactor();
                if (!Float.isFinite(factor)) return false;
                setScale(Math.min(3f, Math.max(1f, scale * factor)));
                zoom.setText(scale <= 1.01f ? "Fit" :
                        String.format(java.util.Locale.ROOT, "%.1f×", scale));
                zoom.setVisibility(View.VISIBLE);
                zoom.removeCallbacks(hideZoom);
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
    }

    private int dp(int n) { return BrowseUi.dp(surface.getContext(), n); }

    void bind(Player current, DataSource.Factory upstream) {
        if (player != null) player.removeListener(this);
        player = current;
        ambient.clear();
        seek.bind(current, upstream);
        resetZoom();
        if (current != null) current.addListener(this);
    }

    void resume(boolean active) {
        resumed = active;
        if (!active) {
            seek.cancel();
            zoom.removeCallbacks(hideZoom);
            zoom.setVisibility(View.GONE);
        }
        sync();
    }

    void setShowsLandscape(boolean landscape) {
        // Shade the existing side fill without an extra compositing layer.
        if (ambient.getForeground() instanceof android.graphics.drawable.ColorDrawable shade)
            shade.setColor(landscape ? 0xBE000000 : 0x99000000);
    }

    boolean ambientEnabled() { return enabled; }

    void toggleAmbient() {
        enabled = !enabled;
        AppearanceTheme.prefs(surface.getContext()).edit().putBoolean(AMBIENT,enabled).apply();
        sync();
    }

    @Override public void onEvents(Player owner, Player.Events events) {
        if (player == owner && events.containsAny(Player.EVENT_VIDEO_SIZE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_RENDERED_FIRST_FRAME)) sync();
    }

    private void sync() {
        if (enabled && resumed && player instanceof ExoPlayer && scale == 1f
                && surface.getResizeMode() == AspectRatioFrameLayout.RESIZE_MODE_FIT
                && surface.getVideoSurfaceView() instanceof TextureView texture
                && GalleryVideoAmbient.hasUnusedSpace(player.getVideoSize(), surface.getWidth(), surface.getHeight())) {
            // The existing GPU sampler has a slow-frame cutoff. No second poster or decoder.
            ambient.present(player, texture, true, false, false, "", () -> null);
        } else ambient.hide();
    }

    private void setScale(float value) {
        boolean wasFit = scale == 1f;
        scale = value;
        content.setScaleX(value);
        content.setScaleY(value);
        if (wasFit != (value == 1f)) sync();
    }

    void resetZoom() {
        setScale(1f);
        zoom.removeCallbacks(hideZoom);
        zoom.setVisibility(View.GONE);
        sync();
    }

    /** Intercept only a committed vertical drawer drag or a two-finger zoom on the video. */
    boolean intercept(MotionEvent event, ShowsLandscapeMotion drawer, Consumer<MotionEvent> dispatch) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            startX = event.getRawX();
            startY = event.getRawY();
            intercepting = scaling = false;
            inside = surface.getGlobalVisibleRect(bounds) && bounds.contains((int) startX, (int) startY);
        }
        if (!inside || !(player instanceof ExoPlayer)) return false;
        if (action == MotionEvent.ACTION_DOWN || scaling || event.getPointerCount() >= 2)
            pinch.onTouchEvent(event);
        if (!intercepting) {
            boolean multi = action == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() == 2;
            float dy = event.getRawY() - startY;
            boolean swipe = drawer != null && drawer.canSwipe() && action == MotionEvent.ACTION_MOVE
                    && startY < bounds.bottom - dp(56) && Math.abs(dy) > dp(46)
                    && Math.abs(dy) > Math.abs(event.getRawX() - startX) * 1.6f
                    && (dy < 0) != drawer.isOpen();
            if (!multi && !swipe) return false;
            intercepting = true;
            scaling = multi;
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            try { dispatch.accept(cancel); } finally { cancel.recycle(); }
            if (swipe) drawer.open(dy < 0);
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (scaling) {
                if (scale < 1.04f) resetZoom();
                else zoom.postDelayed(hideZoom, 900);
            }
            inside = intercepting = scaling = false;
        }
        return true;
    }
}
