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
import android.widget.ScrollView;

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
    private static final int WARM_TARGETS = 6;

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
    private boolean active, preloading, closed;
    private int loading, tileCount, columns;
    private ScrollView viewport;
    private final int[] location = new int[2], viewportLocation = new int[2];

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

    void setViewport(ScrollView scroll) { viewport = scroll; }

    int lastRowHeight() {
        View row = getChildCount() == 0 ? null : getChildAt(getChildCount() - 1);
        return row == null ? dp(160) : Math.max(dp(80), row.getHeight());
    }

    // Append without replacing existing ImageViews or their Glide requests.
    void build(List<ProfileContent.Tile> tiles, Consumer<ProfileContent.Tile> open) {
        if (columns == 0) {
            int width = getResources().getConfiguration().screenWidthDp;
            columns = collections ? (width >= 590 ? 4 : width >= 440 ? 3 : 2)
                    : (width >= 650 ? 5 : width >= 480 ? 4 : width >= 300 ? 3 : 2);
        }
        for (ProfileContent.Tile tile : tiles) {
            int column = tileCount % columns;
            LinearLayout row;
            if (column == 0) {
                row = new LinearLayout(host);
                addView(row, new LayoutParams(-1, -2));
                setRowMargins(row, tileCount == 0 ? 0 : edgeToEdge ? 1 : 7);
                for (int c = 0; c < columns; c++) {
                    LayoutParams params = new LayoutParams(0, -2, 1f);
                    if (c > 0) params.setMarginStart(dp(edgeToEdge ? 1 : 5));
                    row.addView(new View(host), params);
                }
            } else row = (LinearLayout) getChildAt(getChildCount() - 1);
            View placeholder = row.getChildAt(column);
            LayoutParams params = (LayoutParams) placeholder.getLayoutParams();
            row.removeViewAt(column);
            row.addView(card(tile, open), column, params);
            tileCount++;
        }
        post(this::showVisible);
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
        if (edgeToEdge && collections && tile.contents != null) {
            buildAlbum(card, tile, open);
            return card;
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

    private void buildAlbum(LinearLayout card, ProfileContent.Tile tile, Consumer<ProfileContent.Tile> open) {
        card.setPadding(dp(6), dp(6), dp(6), dp(8));
        ProfileTileFrame stack = new ProfileTileFrame(host, 1f);
        for (int layer = 0; layer < 2; layer++) {
            View backing = new View(host);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(layer == 0 ? 0xff222931 : 0xff35404a);
            shape.setCornerRadius(dp(7));
            backing.setBackground(shape);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1);
            lp.setMargins(dp(12 - layer * 5), dp(layer * 5), dp(12 - layer * 5), dp(14 - layer * 5));
            stack.addView(backing, lp);
        }
        LinearLayout mosaic = new LinearLayout(host);
        mosaic.setOrientation(VERTICAL);
        GradientDrawable face = new GradientDrawable();
        face.setColor(0xff131a22);
        face.setCornerRadius(dp(7));
        mosaic.setBackground(face);
        mosaic.setClipToOutline(true);
        FrameLayout.LayoutParams coverParams = new FrameLayout.LayoutParams(-1, -1);
        coverParams.topMargin = dp(12);
        stack.addView(mosaic, coverParams);
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(host);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, 0, 1f);
            if (r > 0) rp.topMargin = dp(2);
            mosaic.addView(row, rp);
            for (int c = 0; c < 2; c++) {
                int index = r * 2 + c;
                ImageView image = new ImageView(host);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setBackgroundColor(0xff131a22);
                image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, -1, 1f);
                if (c > 0) ip.setMarginStart(dp(2));
                row.addView(image, ip);
                if (index < tile.contents.size()) {
                    ProfileContent.Tile item = tile.contents.get(index);
                    if (item.media != null) artwork.add(new Artwork(image, item));
                    else placeholder(image, false, false);
                } else placeholder(image, false, true);
            }
        }
        card.addView(stack, new LayoutParams(-1, -2));
        TextView name = ProfilePresentation.text(host, tile.title, 14, AppearanceTheme.primaryText(host), true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(dp(3), dp(6), dp(3), 0);
        card.addView(name);
        String count = tile.contents.size() + (tile.contents.size() == 1 ? " item" : " items");
        TextView caption = ProfilePresentation.text(host, count, 12, AppearanceTheme.secondaryText(host), false);
        caption.setPadding(dp(3), dp(2), dp(3), 0);
        card.addView(caption);
        card.setContentDescription(tile.title + ", " + count);
        card.setFocusable(true);
        card.setOnClickListener(v -> open.accept(tile));
        ZeroChillMotion.installPressFeedback(card);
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

    void setPreloading(boolean value) {
        if (preloading == value) return;
        preloading = value;
        if (value) post(this::showVisible);
    }

    void close() {
        if (closed) return;
        closed = true;
        if (resolver != null) resolver.close();
        if (!host.isDestroyed()) for (Artwork target : artwork) Glide.with(target.image).clear(target.image);
        awaiting.clear();
    }

    private boolean onscreen(Artwork target) {
        return active && isShown() && target.image.getLocalVisibleRect(visible);
    }

    private boolean nearViewport(Artwork target) {
        if (!active || !isShown() || viewport == null || !viewport.isAttachedToWindow()
                || target.image.getHeight() == 0) return false;
        target.image.getLocationInWindow(location);
        viewport.getLocationInWindow(viewportLocation);
        int bottom = viewportLocation[1] + viewport.getHeight();
        return location[1] >= bottom && location[1] <= bottom + 2 * lastRowHeight()
                && location[0] + target.image.getWidth() > viewportLocation[0]
                && location[0] < viewportLocation[0] + viewport.getWidth();
    }

    private boolean eligible(Artwork target) {
        return onscreen(target) || (!target.warmAttempted && (nearViewport(target)
                || (preloading && target.warm)));
    }

    private void showVisible() {
        if ((!active && !preloading) || closed || !isAttachedToWindow()) return;
        int cap = active ? MAX_ARTWORK_READS : 1;
        // Visible artwork always wins over look-ahead work.
        for (int pass = 0; pass < 2; pass++) {
            for (int index = 0; index < artwork.size(); index++) {
                if (loading >= cap) return;
                Artwork target = artwork.get(index);
                target.warm = index < WARM_TARGETS;
                boolean visibleNow = onscreen(target);
                if (target.started || (pass == 0 ? !visibleNow : visibleNow || !eligible(target))) continue;
                if (!visibleNow && !active && preferredImage(target).isEmpty()) {
                    target.warmAttempted = true;
                    continue;
                }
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
        if (!onscreen(target)) {
            target.warmAttempted = true;
            finish(target, false);
            return;
        }
        finish(target, true);
        if (SocialVideoReference.fromItem(media) == null) return;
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
        if (!eligible(target)) {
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
                .priority(onscreen(target) ? com.bumptech.glide.Priority.HIGH : com.bumptech.glide.Priority.LOW)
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
        boolean started, done, warm, warmAttempted;
        Artwork(ImageView image, ProfileContent.Tile tile) { this.image = image; this.tile = tile; }
    }
}
