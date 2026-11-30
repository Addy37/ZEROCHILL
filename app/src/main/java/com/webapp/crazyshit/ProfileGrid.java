package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** A responsive profile grid. Artwork starts only when the tile intersects the scroll viewport. */
final class ProfileGrid extends LinearLayout {
    private static final ExecutorService CACHE = Executors.newSingleThreadExecutor();
    private static final int MAX_REPAIRS = 12;
    private static final int MAX_ARTWORK_READS = 4;

    static final class RepairBudget {
        private final Set<String> attempted = new HashSet<>();
        boolean take(String url) { return attempted.size() < MAX_REPAIRS && attempted.add(url); }
    }

    private final Activity host;
    private final boolean collections, edgeToEdge;
    private final RepairBudget budget;
    private final List<Artwork> artwork = new ArrayList<>();
    private final Map<String, List<Artwork>> awaiting = new HashMap<>();
    private final Rect visible = new Rect();
    private final ViewTreeObserver.OnScrollChangedListener scrollListener = this::showVisible;
    private RenderedThumbnailResolver resolver;
    private boolean active, closed;
    private int loading;

    ProfileGrid(Activity host, boolean collections, RepairBudget budget) {
        this(host, collections, budget, false);
    }

    ProfileGrid(Activity host, boolean collections, RepairBudget budget, boolean edgeToEdge) {
        super(host);
        this.host = host;
        this.collections = collections;
        this.edgeToEdge = edgeToEdge;
        this.budget = budget;
        setOrientation(VERTICAL);
    }

    void build(List<ProfileContent.Tile> tiles, Consumer<ProfileContent.Tile> open) {
        int width = getResources().getConfiguration().screenWidthDp;
        int columns = collections ? (width >= 590 ? 4 : width >= 440 ? 3 : 2)
                : (width >= 650 ? 5 : width >= 480 ? 4 : width >= 300 ? 3 : 2);
        for (int offset = 0; offset < tiles.size(); offset += columns) {
            LinearLayout row = new LinearLayout(host);
            addView(row, new LayoutParams(-1, -2));
            setRowMargins(row, offset == 0 ? 0 : edgeToEdge ? 1 : 7);
            for (int column = 0; column < columns; column++) {
                int index = offset + column;
                View child = index < tiles.size() ? card(tiles.get(index), open) : new View(host);
                LayoutParams params = new LayoutParams(0, -2, 1f);
                if (column > 0) params.setMarginStart(dp(edgeToEdge ? 1 : 5));
                row.addView(child, params);
            }
        }
    }

    private void setRowMargins(LinearLayout row, int gap) {
        LayoutParams params = (LayoutParams) row.getLayoutParams();
        params.topMargin = dp(gap);
        row.setLayoutParams(params);
    }

    private View card(ProfileContent.Tile tile, Consumer<ProfileContent.Tile> open) {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(VERTICAL);
        if (!edgeToEdge) {
            card.setBackground(ProfilePresentation.panel(host, AppearanceTheme.outline(host)));
            card.setClipToOutline(true);
        }
        FrameLayout frame;
        if (edgeToEdge && !collections) {
            frame = new ProfileTileFrame(host, 4f / 3f);
            frame.setBackgroundColor(0xff131a22);
        } else {
            LibraryAspectMediaCard mediaFrame = new LibraryAspectMediaCard(host);
            mediaFrame.setCardBackgroundColor(0xff131a22);
            mediaFrame.setCardElevation(0f);
            mediaFrame.setRadius(0f);
            mediaFrame.setStrokeWidth(0);
            mediaFrame.setUniform(!collections);
            frame = mediaFrame;
        }
        ImageView image = new ImageView(host);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
        card.addView(frame, new LayoutParams(-1, -2));

        ProfileContent.Tile cover = tile.contents != null && !tile.contents.isEmpty() ? tile.contents.get(0) : tile;
        if (cover.media != null) artwork.add(new Artwork(image, cover));
        else placeholder(image, tile.creator != null, tile.contents != null);
        TextView title = ProfilePresentation.text(host, tile.title, 12, AppearanceTheme.primaryText(host), true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(7), dp(5), dp(7), dp(tile.contents == null ? 7 : 3));
        if (edgeToEdge && tile.creator != null) {
            title.setTextColor(Color.WHITE);
            title.setShadowLayer(dp(2), 0f, dp(1), Color.BLACK);
            title.setPadding(dp(7), dp(16), dp(7), dp(7));
            title.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x00000000, 0x99000000, 0xee000000}));
            title.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            frame.addView(title, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        } else if (!edgeToEdge || tile.contents != null) {
            card.addView(title, new LayoutParams(-1, -2));
        }
        if (tile.contents != null) {
            TextView count = ProfilePresentation.text(host, tile.contents.size()
                    + (tile.contents.size() == 1 ? " item" : " items"), 11, AppearanceTheme.secondaryText(host), false);
            count.setPadding(dp(7), 0, dp(7), dp(7));
            card.addView(count);
        }
        if (tile.contents != null || tile.creator != null || tile.saved != null || tile.media != null) {
            card.setFocusable(true);
            card.setContentDescription(tile.title);
            card.setOnClickListener(v -> open.accept(tile));
            ZeroChillMotion.installPressFeedback(card);
        }
        return card;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnScrollChangedListener(scrollListener);
        post(this::showVisible);
    }

    @Override protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnScrollChangedListener(scrollListener);
        super.onDetachedFromWindow();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        post(this::showVisible);
    }

    void setActive(boolean value) {
        active = value;
        if (resolver != null) resolver.setActive(value);
        if (value) post(this::showVisible);
    }

    void close() {
        if (closed) return;
        closed = true;
        if (resolver != null) resolver.close();
        if (!host.isDestroyed()) for (Artwork target : artwork) Glide.with(target.image).clear(target.image);
        awaiting.clear();
    }

    private void showVisible() {
        if (!active || closed || !isShown() || !isAttachedToWindow()) return;
        for (Artwork target : artwork) {
            if (loading >= MAX_ARTWORK_READS) return;
            if (!target.started && target.image.getLocalVisibleRect(visible)) {
                target.started = true;
                loading++;
                readArtwork(target);
            }
        }
    }

    private void readArtwork(Artwork target) {
        String preferred = preferredImage(target);
        if (!preferred.isEmpty()) load(target, preferred, true, () -> cachedOrPreferred(target, preferred));
        else cachedOrPreferred(target, "");
    }

    private String preferredImage(Artwork target) {
        String image = target.tile.media.imageUrl;
        return image.isEmpty() && target.tile.video != null ? target.tile.video.thumbnailUrl : image;
    }

    private void cachedOrPreferred(Artwork target, String preferred) {
        NativeContentItem item = target.tile.media;
        if (!item.isVideo() || item.url.isEmpty()) {
            loadPreferred(target, preferred);
            return;
        }
        Context app = host.getApplicationContext();
        CACHE.execute(() -> {
            String cached = RenderedThumbnailResolver.cachedArtwork(app, item.url);
            host.runOnUiThread(() -> {
                if (closed) return;
                if (!cached.isEmpty() && !cached.equals(preferred)) {
                    load(target, cached, false, () -> loadPreferred(target, preferred));
                } else loadPreferred(target, preferred);
            });
        });
    }

    private void loadPreferred(Artwork target, String preferred) {
        if (!preferred.isEmpty()) load(target, preferred, false, () -> queueRepair(target, preferred));
        else queueRepair(target, "");
    }

    private void queueRepair(Artwork target, String rejected) {
        if (closed) return;
        NativeContentItem media = target.tile.media;
        finish(target, true);
        if (!active || !target.image.getLocalVisibleRect(visible)
                || SocialVideoReference.fromItem(media) == null) return;
        List<Artwork> inFlight = awaiting.get(media.url);
        if (inFlight != null) {
            inFlight.add(target);
            return;
        }
        if (!budget.take(media.url)) return;
        if (resolver == null) resolver = new RenderedThumbnailResolver(host, this::onRepaired, false);
        awaiting.computeIfAbsent(media.url, key -> new ArrayList<>()).add(target);
        resolver.request(media.url, rejected);
    }

    private void onRepaired(String page, String poster) {
        List<Artwork> targets = awaiting.remove(page);
        if (closed || !active || targets == null || poster.isEmpty()) return;
        for (Artwork target : targets) if (target.image.getLocalVisibleRect(visible)) {
            load(target, poster, false, () -> placeholder(target.image, false, false));
        }
    }

    private void load(Artwork target, String poster, boolean cacheOnly, Runnable miss) {
        if (closed) return;
        if (!active || !target.image.getLocalVisibleRect(visible)) {
            finish(target, false);
            return;
        }
        NativeContentItem item = target.tile.media;
        String referer = item.isCreator() && !item.uploader.isEmpty() ? item.uploader : item.url;
        Object model = poster.startsWith("file:") || !poster.startsWith("http")
                ? poster : LibraryHubView.remoteImage(poster, referer);
        target.image.setPadding(0, 0, 0, 0);
        target.image.clearColorFilter();
        target.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Glide.with(target.image).load(model).onlyRetrieveFromCache(cacheOnly).dontTransform()
                .downsample(DownsampleStrategy.AT_MOST).override(dp(256), dp(256))
                .listener(new RequestListener<Drawable>() {
                    @Override public boolean onLoadFailed(GlideException e, Object model, Target<Drawable> glide, boolean first) {
                        target.image.post(miss);
                        return false;
                    }
                    @Override public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> glide,
                            DataSource source, boolean first) {
                        target.image.post(() -> finish(target, true));
                        return false;
                    }
                }).dontAnimate().into(target.image);
    }

    private void finish(Artwork target, boolean done) {
        if (closed || !target.started || target.done) return;
        target.done = done;
        target.started = done;
        loading = Math.max(0, loading - 1);
        if (done && target.image.getDrawable() == null) placeholder(target.image, target.tile.creator != null, false);
        post(this::showVisible);
    }

    private void placeholder(ImageView image, boolean creator, boolean collection) {
        image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        if (edgeToEdge) image.setPadding(dp(22), dp(22), dp(22), dp(22));
        image.setImageResource(creator ? R.drawable.ic_more_account
                : collection ? android.R.drawable.ic_menu_slideshow : android.R.drawable.ic_media_play);
        image.setColorFilter(Color.rgb(101, 126, 146));
    }

    private int dp(int value) { return ProfilePresentation.dp(host, value); }

    private static final class ProfileTileFrame extends FrameLayout {
        private final float heightRatio;
        ProfileTileFrame(Context context, float heightRatio) {
            super(context);
            this.heightRatio = heightRatio;
        }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            if (width > 0 && MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                heightSpec = MeasureSpec.makeMeasureSpec(Math.round(width * heightRatio), MeasureSpec.EXACTLY);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private static final class Artwork {
        final ImageView image;
        final ProfileContent.Tile tile;
        boolean started, done;
        Artwork(ImageView image, ProfileContent.Tile tile) { this.image = image; this.tile = tile; }
    }
}
