package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Keeps the full scroll extent while laying out only the rows near the shared viewport. */
final class ProfileGrid extends ViewGroup {
    private static final ExecutorService CACHE = Executors.newSingleThreadExecutor();
    private static final int MAX_REPAIRS = 12;
    private static final int MAX_ARTWORK_READS = 4;
    private static final int WARM_TARGETS = 6;

    static final class RepairBudget {
        private final Set<String> attempted = new HashSet<>();
        boolean take(String url) { return attempted.size() < MAX_REPAIRS && attempted.add(url); }
    }

    private static final int ROW_LOOKAHEAD = 2;
    private final Activity host;
    private final boolean collections;
    private final RepairBudget budget;
    private final List<ProfileContent.Tile> items = new ArrayList<>();
    private final List<Integer> albumRowEnds = new ArrayList<>();
    private final ArrayDeque<Row> pool = new ArrayDeque<>();
    private final List<ProfileContent.Tile> warmItems = new ArrayList<>(WARM_TARGETS);
    private final Set<Artwork> pending = new LinkedHashSet<>();
    private final Map<String, Repair> repairs = new HashMap<>();
    private final Rect visible = new Rect();
    private final int[] location = new int[2], viewportLocation = new int[2];
    private final Runnable artworkCheck = this::showVisible;
    private final int columns, gap;
    private Consumer<ProfileContent.Tile> open;
    private RenderedThumbnailResolver resolver;
    private ScrollView viewport;
    private Row sizingRow;
    private Artwork warming;
    private boolean displayed = true, active, preloading, closed, artworkPosted;
    private int loading, warmIndex, measuredWidth, mediaRowHeight, attachedTiles;
    private int firstAttached, endAttached;

    ProfileGrid(Activity host, boolean collections, RepairBudget budget) {
        super(host);
        this.host = host;
        this.collections = collections;
        this.budget = budget;
        int width = getResources().getConfiguration().screenWidthDp;
        columns = collections ? (width >= 590 ? 4 : width >= 440 ? 3 : 2)
                : (width >= 650 ? 5 : width >= 480 ? 4 : width >= 300 ? 3 : 2);
        gap = dp(1);
    }

    void setViewport(ScrollView scroll) { viewport = scroll; }

    int lastRowHeight() {
        int rows = rowCount();
        return rows == 0 || (collections && albumRowEnds.size() < rows) ? dp(160) : Math.max(dp(80), rowEnd(rows - 1) - rowTop(rows - 1));
    }

    int attachedTileCount() { return attachedTiles; }

    private int rowCount() { return (items.size() + columns - 1) / columns; }

    void build(List<ProfileContent.Tile> tiles, Consumer<ProfileContent.Tile> open) {
        if (closed || tiles.isEmpty()) return;
        this.open = open;
        // Appending can change only the last partial row and the new rows.
        int firstChangedRow = items.size() / columns;
        if (collections) albumRowEnds.subList(Math.min(firstChangedRow, albumRowEnds.size()), albumRowEnds.size()).clear();
        items.addAll(tiles);
        for (ProfileContent.Tile tile : tiles) {
            if (warmItems.size() == WARM_TARGETS) break;
            if (collections) {
                if (tile.contents != null) for (int i = 0; i < Math.min(4, tile.contents.size()); i++) {
                    rememberWarm(tile.contents.get(i));
                }
            } else rememberWarm(tile);
        }
        requestLayout();
        scheduleArtwork();
    }

    private void rememberWarm(ProfileContent.Tile tile) {
        if (tile.creator == null && tile.media != null && warmItems.size() < WARM_TARGETS) warmItems.add(tile);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        if (measuredWidth != width) {
            measuredWidth = width;
            albumRowEnds.clear();
            int widestCell = Math.max(0, (width - gap * (columns - 1) + columns - 1) / columns);
            mediaRowHeight = Math.max(1, Math.round(widestCell * (4f / 3f)));
        }
        int rows = rowCount();
        if (collections && albumRowEnds.size() < rows) {
            if (sizingRow == null) sizingRow = new Row();
            for (int row = albumRowEnds.size(); row < rows; row++) {
                sizingRow.bind(row, false);
                measureRow(sizingRow);
                albumRowEnds.add(rowTop(row) + sizingRow.getMeasuredHeight());
            }
        }
        setMeasuredDimension(width, resolveSize(rows == 0 ? 0 : rowEnd(rows - 1), heightSpec));
    }

    private int rowTop(int row) {
        return row == 0 ? 0 : rowEnd(row - 1) + gap;
    }

    private int rowEnd(int row) {
        return collections ? albumRowEnds.get(row) : (row + 1) * (mediaRowHeight + gap) - gap;
    }

    private int rowAt(int y) {
        int low = 0, high = rowCount();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (rowEnd(mid) <= y) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    private void measureRow(Row row) {
        row.measure(MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        updateWindow(true);
    }

    void onViewportChanged() {
        updateWindow(false);
        for (Repair repair : repairs.values()) repair.pauseIfHidden();
        pauseHiddenCreators();
    }

    // One row above and two below the viewport can still be attached while scrolling.
    private void pauseHiddenCreators() {
        for (int i = 0; i < getChildCount(); i++) {
            Row row = (Row) getChildAt(i);
            for (Cell cell : row.cells) for (Artwork target : cell.bindings) {
                if (target != null && target.tile.creator != null && target.started && !onscreen(target)) {
                    CreatorCoverArtwork.cancel(target.image);
                    finish(target, false);
                }
            }
        }
    }

    private void updateWindow(boolean layout) {
        if (closed || !displayed || rowCount() == 0 || getWidth() == 0
                || (collections && albumRowEnds.size() != rowCount())) return;
        int top = 0;
        int height = dp(320);
        if (viewport != null) {
            height = viewport.getHeight();
            if (height == 0) return;
            getLocationInWindow(location);
            viewport.getLocationInWindow(viewportLocation);
            top = viewportLocation[1] - location[1];
        }
        boolean intersects = top < getHeight() && top + height > 0;
        int first = intersects ? Math.max(0, rowAt(top) - 1) : 0;
        int end = intersects ? Math.min(rowCount(), rowAt(top + height - 1) + ROW_LOOKAHEAD + 1) : 0;
        if (!layout && first == firstAttached && end == endAttached) {
            scheduleArtwork();
            return;
        }
        firstAttached = first;
        endAttached = end;
        long started = System.nanoTime();
        for (int i = getChildCount() - 1; i >= 0; i--) {
            Row row = (Row) getChildAt(i);
            if (row.index < first || row.index >= end) {
                recycle(row);
            }
        }
        int count = 0;
        for (int index = first; index < end; index++) {
            int slot = index - first;
            Row row = (Row) getChildAt(slot);
            boolean added = row == null || row.index != index;
            if (added) {
                row = pool.pollFirst();
                if (row == null) row = new Row();
                row.bind(index, true);
                addViewInLayout(row, slot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT), true);
            } else if (layout) row.bind(index, true);
            if (added || layout) {
                measureRow(row);
                int y = rowTop(index);
                row.layout(0, y, measuredWidth, y + row.getMeasuredHeight());
            }
            count += row.bound;
        }
        attachedTiles = count;
        if (active) AppPerformance.profileGrid(count, items.size(), System.nanoTime() - started);
        invalidate();
        scheduleArtwork();
    }

    private void recycle(Row row) {
        row.clear();
        removeViewInLayout(row);
        if (pool.size() < ROW_LOOKAHEAD + 2) pool.addLast(row);
    }

    private final class Row extends LinearLayout {
        final Cell[] cells = new Cell[columns];
        int index = -1, bound;

        Row() {
            super(host);
            for (int c = 0; c < columns; c++) {
                Cell cell = new Cell();
                LayoutParams params = new LayoutParams(0, -2, 1f);
                if (c > 0) params.setMarginStart(gap);
                addView(cell, params);
                cells[c] = cell;
            }
        }

        void bind(int row, boolean withArtwork) {
            index = row;
            int start = row * columns;
            bound = Math.min(columns, items.size() - start);
            for (int c = 0; c < columns; c++) cells[c].bind(c < bound ? items.get(start + c) : null, withArtwork);
        }

        void clear() {
            for (Cell cell : cells) cell.bind(null, true);
        }
    }

    private final class Cell extends LinearLayout {
        final ImageView[] images = new ImageView[collections ? 4 : 1];
        final Artwork[] bindings = new Artwork[images.length];
        TextView title, caption;
        ProfileContent.Tile tile;

        Cell() {
            super(host);
            setVisibility(INVISIBLE);
            setOrientation(VERTICAL);
            if (collections) buildAlbum(this);
            else {
                FrameLayout frame = new ProfileTileFrame(host, 4f / 3f);
                frame.setBackgroundColor(0xff131a22);
                ImageView image = new TileImage();
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                images[0] = image;
                frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
                addView(frame, new LayoutParams(-1, -2));
                title = ProfilePresentation.text(host, "", 12, Color.WHITE, true);
                title.setMaxLines(2);
                title.setEllipsize(TextUtils.TruncateAt.END);
                title.setShadowLayer(dp(2), 0f, dp(1), Color.BLACK);
                title.setPadding(dp(7), dp(16), dp(7), dp(7));
                title.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{0x00000000, 0x99000000, 0xee000000}));
                title.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                frame.addView(title, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            }
            ZeroChillMotion.installPressFeedback(this);
        }

        void bind(ProfileContent.Tile value, boolean withArtwork) {
            if (tile == value) return;
            for (int i = 0; i < bindings.length; i++) {
                if (bindings[i] != null) cancel(bindings[i]);
                bindings[i] = null;
            }
            tile = value;
            setVisibility(value == null ? INVISIBLE : VISIBLE);
            if (value == null) {
                title.setText("");
                if (caption != null) caption.setText("");
                setContentDescription(null);
                setOnClickListener(null);
                setClickable(false);
                setFocusable(false);
                for (ImageView image : images) image.setImageDrawable(null);
                return;
            }
            title.setText(value.title);
            title.setVisibility(collections || value.creator != null ? VISIBLE : GONE);
            List<ProfileContent.Tile> contents = value.contents;
            String count = "";
            if (collections) {
                int size = contents == null ? 0 : contents.size();
                count = size + (size == 1 ? " item" : " items");
                caption.setText(count);
            }
            if (!withArtwork) return;
            for (int i = 0; i < images.length; i++) {
                ProfileContent.Tile cover = !collections ? value : contents != null && i < contents.size() ? contents.get(i) : null;
                ImageView image = images[i];
                image.setImageDrawable(null);
                image.clearColorFilter();
                image.setPadding(0, 0, 0, 0);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                if (cover != null && (cover.media != null || cover.creator != null)) {
                    bindings[i] = new Artwork(image, cover, false);
                    pending.add(bindings[i]);
                } else placeholder(image, cover != null && cover.creator != null, cover == null);
            }
            boolean clickable = contents != null || value.creator != null || value.saved != null || value.media != null;
            setContentDescription(clickable ? collections ? value.title + ", " + count : value.title : null);
            setOnClickListener(clickable ? v -> open.accept(tile) : null);
            setClickable(clickable);
            setFocusable(clickable);
        }
    }

    private void buildAlbum(Cell card) {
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
        mosaic.setOrientation(LinearLayout.VERTICAL);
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
                ImageView image = new TileImage();
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setBackgroundColor(0xff131a22);
                image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, -1, 1f);
                if (c > 0) ip.setMarginStart(dp(2));
                row.addView(image, ip);
                card.images[index] = image;
            }
        }
        card.addView(stack, new LinearLayout.LayoutParams(-1, -2));
        card.title = ProfilePresentation.text(host, "", 14, AppearanceTheme.primaryText(host), true);
        card.title.setMaxLines(2);
        card.title.setEllipsize(TextUtils.TruncateAt.END);
        card.title.setPadding(dp(3), dp(6), dp(3), 0);
        card.addView(card.title);
        card.caption = ProfilePresentation.text(host, "", 12, AppearanceTheme.secondaryText(host), false);
        card.caption.setPadding(dp(3), dp(2), dp(3), 0);
        card.addView(card.caption);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        scheduleArtwork();
    }

    @Override protected void onDetachedFromWindow() {
        clearWindow();
        super.onDetachedFromWindow();
    }

    private void clearWindow() {
        removeCallbacks(artworkCheck);
        artworkPosted = false;
        for (int i = getChildCount() - 1; i >= 0; i--) recycle((Row) getChildAt(i));
        attachedTiles = 0;
        firstAttached = endAttached = 0;
        stopWarming();
    }

    void setDisplayed(boolean value) {
        if (displayed == value) return;
        displayed = value;
        if (!value) clearWindow();
    }

    void setActive(boolean value) {
        if (active == value) return;
        active = value;
        if (resolver != null) resolver.setActive(value);
        if (!value) {
            for (Repair repair : repairs.values()) repair.pauseIfHidden();
            pauseHiddenCreators();
        }
        if (value) {
            stopWarming();
            if (displayed && attachedTiles > 0) AppPerformance.profileGrid(attachedTiles, items.size(), 0);
        }
        scheduleArtwork();
    }

    void setPreloading(boolean value) {
        if (preloading == value) return;
        preloading = value;
        if (value) scheduleArtwork();
        else stopWarming();
    }

    void close() {
        if (closed) return;
        closed = true;
        if (resolver != null) resolver.close();
        clearWindow();
        repairs.clear();
        pool.clear();
        items.clear();
        albumRowEnds.clear();
        warmItems.clear();
        sizingRow = null;
        open = null;
    }

    private void stopWarming() {
        if (warming == null) return;
        cancel(warming);
        warming = null;
    }

    private void cancel(Artwork target) {
        target.cancelled = true;
        pending.remove(target);
        if (target.started && !target.recovering) loading--;
        if (target.repair != null) {
            target.repair.waiting.remove(target);
            target.repair.pauseIfHidden();
        }
        if (target.tile.creator != null) CreatorCoverArtwork.cancel(target.image);
        else if (target.hasRequest && !host.isDestroyed()) Glide.with(host).clear(target.image);
    }

    private boolean onscreen(Artwork target) {
        return active && displayed && !target.warm && target.image.isShown()
                && target.image.getLocalVisibleRect(visible);
    }

    private boolean scheduleArtworkNeeded() {
        return active ? loading < MAX_ARTWORK_READS && !pending.isEmpty()
                : preloading && warming == null && warmIndex < warmItems.size();
    }

    private void scheduleArtwork() {
        if (closed || artworkPosted || !isAttachedToWindow() || !scheduleArtworkNeeded()) return;
        artworkPosted = true;
        postOnAnimation(artworkCheck);
    }

    private void showVisible() {
        artworkPosted = false;
        if (closed) return;
        if (!active) {
            if (!preloading || warming != null) return;
            while (warmIndex < warmItems.size()) {
                Artwork target = new Artwork(new ImageView(host), warmItems.get(warmIndex++), true);
                if (preferredImage(target).isEmpty()) continue;
                warming = target;
                startArtwork(target);
                break;
            }
            return;
        }
        if (!displayed || !isShown()) return;
        // Only pending, attached artwork participates. Look-ahead stays in the
        // recycled window and never uses up the last visible request slot.
        var iterator = pending.iterator();
        while (loading < MAX_ARTWORK_READS && iterator.hasNext()) {
            Artwork target = iterator.next();
            target.visibleNow = onscreen(target);
            if (!target.visibleNow) continue;
            iterator.remove();
            startArtwork(target);
        }
        if (loading != 0 || pending.isEmpty()) return;
        iterator = pending.iterator();
        while (iterator.hasNext()) {
            Artwork target = iterator.next();
            if (target.tile.creator != null || target.repair != null || target.lookedAhead
                    || !aheadOfViewport(target) || preferredImage(target).isEmpty()) continue;
            target.lookedAhead = true;
            iterator.remove();
            startArtwork(target);
            break;
        }
    }

    private boolean aheadOfViewport(Artwork target) {
        if (viewport == null || !target.image.isShown()) return false;
        target.image.getLocationInWindow(location);
        viewport.getLocationInWindow(viewportLocation);
        return location[1] >= viewportLocation[1] + viewport.getHeight()
                && location[0] < viewportLocation[0] + viewport.getWidth()
                && location[0] + target.image.getWidth() > viewportLocation[0];
    }

    private void startArtwork(Artwork target) {
        target.started = true;
        loading++;
        if (target.repair != null) {
            target.repair.bind(target);
        } else if (target.tile.creator != null) {
            CreatorCatalog.FavoriteGroup group = CreatorCoverArtwork.sharedGroup(target.tile.creator);
            CreatorCoverArtwork.bind(target.image, group,
                    null, false, true, "profile-creator",
                    () -> !closed && !target.cancelled && active && displayed,
                    () -> {
                        // Slow discovery has its own bounded worker pool. Free the foreground
                        // slot for other visible portraits while keeping this binding cancellable.
                        if (target.recovering) return;
                        target.recovering = true;
                        loading--;
                        scheduleArtwork();
                    },
                    drawable -> {
                        if (drawable == null) placeholder(target.image, true, false);
                        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.LIBRARY,
                                ZeroChillDiagnostics.Event.PROFILE_CREATOR_COVER,
                                SmartCacheDiagnostics.provider(group == null ? "" : group.item.url),
                                drawable == null ? 0 : 1);
                        finish(target, true);
                    });
        } else readArtwork(target);
    }

    private void readArtwork(Artwork target) {
        String preferred = preferredImage(target);
        if (!preferred.isEmpty()) load(target, preferred, true, () -> cachedOrPreferred(target, preferred));
        else cachedOrPreferred(target, "");
    }

    private String preferredImage(Artwork target) {
        String image = target.tile.media == null ? "" : target.tile.media.imageUrl;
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
            String cached = cachedPoster(app, item);
            host.runOnUiThread(() -> {
                if (closed || target.cancelled) return;
                if (!cached.isEmpty() && !cached.equals(preferred)) {
                    load(target, cached, false, () -> {
                        target.failedCache = cached;
                        loadPreferred(target, preferred);
                    });
                } else loadPreferred(target, preferred);
            });
        });
    }

    private static String cachedPoster(Context context, NativeContentItem item) {
        File file = PreparedGalleryThumbnails.cached(context, item);
        if (file == null && BunkrMaintenance.isFilePage(item.url)) file = BunkrMediaPreview.cached(context, item);
        return file == null ? RenderedThumbnailResolver.cachedArtwork(context, item.url) : Uri.fromFile(file).toString();
    }

    private void loadPreferred(Artwork target, String preferred) {
        if (!preferred.isEmpty()) load(target, preferred, false, () -> queueRepair(target, preferred));
        else queueRepair(target, "");
    }

    private void queueRepair(Artwork target, String rejected) {
        if (closed || target.cancelled) return;
        NativeContentItem media = target.tile.media;
        if (!onscreen(target)) {
            finish(target, target.warm);
            return;
        }
        finish(target, true);
        if (SocialVideoReference.fromItem(media) == null) return;
        Repair repair = repairs.get(media.url);
        if (repair != null) {
            repair.join(target);
            return;
        }
        if (!budget.take(media.url)) {
            traceRepair(media, 3);
            return;
        }
        repair = new Repair(media);
        repairs.put(media.url, repair);
        repair.join(target);
        if (repair.canExtract) {
            String failed = rejected.isEmpty() ? target.failedCache : rejected;
            if (!BunkrArtworkResolver.request(host, media.url, failed, repair::publish)) {
                // The metadata queue is full. Do not add frame traffic on top of it.
                repair.canExtract = false;
                repair.publish("");
            }
        } else {
            if (resolver == null) resolver = new RenderedThumbnailResolver(host, (page, poster) -> {
                Repair result = repairs.get(page);
                if (result != null) result.publish(poster);
            }, false);
            resolver.requestAfterCacheMiss(media.url, rejected, target.failedCache);
        }
    }

    /** One bounded repair per page. Only a currently visible binding can start frame extraction. */
    private final class Repair {
        final NativeContentItem media;
        final Set<Artwork> waiting = new HashSet<>();
        String poster; // null while metadata or a frame is in flight
        boolean canExtract;
        BunkrMediaPreview.Task frame;
        int request;

        Repair(NativeContentItem media) {
            this.media = media;
            canExtract = BunkrMaintenance.isFilePage(media.url);
        }

        void join(Artwork target) {
            target.repair = this;
            if (poster == null) waiting.add(target);
            else enqueue(target);
        }

        void publish(String result) {
            if (closed) return;
            poster = result;
            for (Artwork target : waiting) enqueue(target);
            waiting.clear();
        }

        private void enqueue(Artwork target) {
            if (target.cancelled) return;
            if (!onscreen(target)) traceRepair(media, 2);
            target.done = false;
            pending.add(target);
            scheduleArtwork();
        }

        void bind(Artwork target) {
            if (poster == null) {
                finish(target, true);
                waiting.add(target);
            } else if (poster.isEmpty() || poster.equals(target.failedCache) || poster.equals(preferredImage(target))) {
                missing(target);
            } else {
                load(target, poster, false, () -> missing(target));
            }
        }

        private void missing(Artwork target) {
            finish(target, true);
            if (!canExtract || BunkrMaintenance.isKnown(media.url)) {
                traceRepair(media, 0);
                return;
            }
            waiting.add(target);
            if (frame != null) return;
            if (!onscreen(target)) {
                publish("");
                return;
            }
            poster = null;
            int token = ++request;
            frame = BunkrMediaPreview.request(host, media, file -> {
                if (closed || token != request) return;
                frame = null;
                canExtract = false;
                publish(file == null ? "" : Uri.fromFile(file).toString());
            });
        }

        void pauseIfHidden() {
            if (frame == null) return;
            for (Artwork target : waiting) if (onscreen(target)) return;
            request++;
            frame.cancel();
            frame = null;
            publish("");
        }
    }

    private static void traceRepair(NativeContentItem media, int value) {
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.LIBRARY,
                ZeroChillDiagnostics.Event.PROFILE_PREVIEW_REPAIR, SmartCacheDiagnostics.provider(media.url), value);
    }

    private void load(Artwork target, String poster, boolean cacheOnly, Runnable miss) {
        if (closed || target.cancelled) return;
        if (target.warm ? !preloading || active : !active || !displayed) {
            finish(target, target.warm);
            return;
        }
        NativeContentItem item = target.tile.media;
        String referer = item.isCreator() && !item.uploader.isEmpty() ? item.uploader : item.url;
        Object model = poster.startsWith("file:") || !poster.startsWith("http")
                ? poster : LibraryHubView.remoteImage(poster, referer);
        target.image.setPadding(0, 0, 0, 0);
        target.image.clearColorFilter();
        target.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        target.hasRequest = true;
        Glide.with(host).load(model).onlyRetrieveFromCache(cacheOnly).dontTransform()
                .downsample(DownsampleStrategy.AT_MOST).override(dp(256), dp(256))
                .priority((target.visibleNow || target.done) ? com.bumptech.glide.Priority.HIGH : com.bumptech.glide.Priority.LOW)
                .listener(new RequestListener<Drawable>() {
                    @Override public boolean onLoadFailed(GlideException e, Object model, Target<Drawable> glide, boolean first) {
                        post(() -> { if (!target.cancelled && !closed) miss.run(); });
                        return false;
                    }
                    @Override public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> glide,
                            DataSource source, boolean first) {
                        post(() -> {
                            if (target.repair != null && !closed && !target.cancelled) traceRepair(item, 1);
                            finish(target, true);
                        });
                        return false;
                    }
                }).dontAnimate().into(target.image);
    }

    private void finish(Artwork target, boolean done) {
        if (closed || target.cancelled || !target.started || target.done) return;
        target.done = done;
        target.started = false;
        if (!target.recovering) loading--;
        target.recovering = false;
        if (target.warm) {
            Glide.with(host).clear(target.image);
            warming = null;
        } else if (!done) pending.add(target);
        else if (target.image.getDrawable() == null) placeholder(target.image, target.tile.creator != null, false);
        scheduleArtwork();
    }

    private void placeholder(ImageView image, boolean creator, boolean collection) {
        image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        image.setPadding(dp(22), dp(22), dp(22), dp(22));
        image.setImageResource(creator ? R.drawable.ic_more_account
                : collection ? android.R.drawable.ic_menu_slideshow : android.R.drawable.ic_media_play);
        image.setColorFilter(Color.rgb(101, 126, 146));
    }

    private int dp(int value) { return ProfilePresentation.dp(host, value); }

    private final class TileImage extends ImageView {
        private boolean updatingDrawable;

        TileImage() { super(host); }

        @Override public void setImageDrawable(Drawable drawable) {
            updatingDrawable = true;
            try {
                super.setImageDrawable(drawable);
            } finally {
                updatingDrawable = false;
            }
        }

        @Override public void requestLayout() {
            if (!updatingDrawable) super.requestLayout();
        }
    }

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
        final boolean warm;
        boolean started, recovering, done, lookedAhead, visibleNow, cancelled, hasRequest;
        String failedCache = "";
        Repair repair;
        Artwork(ImageView image, ProfileContent.Tile tile, boolean warm) {
            this.image = image;
            this.tile = tile;
            this.warm = warm;
        }
    }
}
