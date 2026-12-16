package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.effect.Presentation;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.TimeBar;

/** A timestamp appears immediately. Only a sustained seek asks for a preview frame. */
@UnstableApi
final class PlayerScrubber implements TimeBar.OnScrubListener {
    private final FrameLayout host;
    private final LinearLayout bubble;
    private final ImageView image;
    private final TextView label;
    private final ShitTokScrubPreview previews;
    private Player player;
    private DataSource.Factory upstream;
    private TimeBar active;
    private long target;
    private boolean started;
    private final Runnable start = this::extract;

    PlayerScrubber(FrameLayout host) {
        this.host = host;
        Context c = host.getContext();
        bubble = new LinearLayout(c);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setGravity(Gravity.CENTER);
        bubble.setPadding(dp(5),dp(5),dp(5),dp(5));
        bubble.setBackground(CinemaChrome.glass(c, 14, true));
        bubble.setVisibility(View.GONE);
        bubble.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        image = new ImageView(c);
        image.setVisibility(View.GONE);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackground(BrowseUi.rounded(c, Color.BLACK, 10));
        image.setClipToOutline(true);
        bubble.addView(image, new LinearLayout.LayoutParams(dp(132),dp(74)));
        label = new TextView(c);
        label.setTextSize(14);
        label.setTextColor(Color.WHITE);
        label.setTypeface(null, android.graphics.Typeface.BOLD);
        label.setFontFeatureSettings("tnum");
        label.setPadding(dp(10),dp(3),dp(10),dp(3));
        bubble.addView(label);
        host.addView(bubble, new FrameLayout.LayoutParams(-2,-2, Gravity.CENTER));
        previews = new ShitTokScrubPreview(bitmap -> {
            image.setImageBitmap(bitmap);
            image.setVisibility(bitmap == null ? View.GONE : View.VISIBLE);
        });
    }

    void attach(View controls) {
        FullscreenTimeBar bar = controls.findViewById(androidx.media3.ui.R.id.exo_progress);
        bar.enhance();
        bar.addListener(this);
    }

    void bind(Player owner, DataSource.Factory source) {
        cancel();
        player = owner;
        upstream = source;
    }

    @Override public void onScrubStart(TimeBar bar, long position) {
        cancel();
        active = bar;
        onScrubMove(bar, position);
        bubble.setVisibility(View.VISIBLE);
        bubble.bringToFront();
        bubble.postDelayed(start, 180L);
    }

    @Override public void onScrubMove(TimeBar bar, long position) {
        if (bar != active) return;
        target = position;
        String time = FullscreenPlayerStyle.time(position);
        if (!time.contentEquals(label.getText())) label.setText(time);
        if (started) previews.request(target);
    }

    private void extract() {
        Player owner = player;
        DataSource.Factory source = upstream;
        if (active == null || source == null || !(owner instanceof ExoPlayer)
                || !owner.isCurrentMediaItemSeekable() || owner.isCurrentMediaItemLive()
                || owner.getDuration() <= 0 || host.getHeight() < dp(180)) return;
        MediaItem item = owner.getCurrentMediaItem();
        if (item == null || item.localConfiguration == null || item.localConfiguration.drmConfiguration != null) return;
        started = true;
        previews.begin(item.localConfiguration.uri.toString(),
                () -> ShitTokScrubPreview.media3(host.getContext(), item, source,
                        Presentation.createForWidthAndHeight(240,135,Presentation.LAYOUT_SCALE_TO_FIT)),
                () -> active != null && player == owner && host.isShown()
                        && item.equals(owner.getCurrentMediaItem()));
        previews.request(target);
    }

    @Override public void onScrubStop(TimeBar bar, long position, boolean canceled) {
        if (active == bar) cancel();
    }

    void cancel() {
        active = null;
        bubble.removeCallbacks(start);
        bubble.setVisibility(View.GONE);
        if (started) previews.end();
        started = false;
    }

    private int dp(int value) { return BrowseUi.dp(host.getContext(), value); }
}
