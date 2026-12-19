package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.View;
import android.widget.ImageView;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

/** One collection render owns its requests. Never repair all the cards in a ScrollView at once. */
final class CollectionArtwork {
    private final Activity host;
    private final ScrollView viewport;
    private final Map<String, String> successes;
    private final BiConsumer<String, Boolean> orientation;
    private final CollectionOriginRecovery origins;
    private final Map<String, Tile> tiles = new LinkedHashMap<>();
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final Runnable pump = this::showVisible;
    private final android.view.ViewTreeObserver.OnGlobalLayoutListener layout = this::schedule;
    private final Rect rect = new Rect();
    private RenderedThumbnailResolver shows;
    private boolean closed, scheduled;
    private int active, repairs, originChecks;

    CollectionArtwork(Activity host, ScrollView viewport, Map<String, String> successes,
                      BiConsumer<String, Boolean> orientation, CollectionOriginRecovery origins) {
        this.host = host;
        this.viewport = viewport;
        this.successes = successes;
        this.orientation = orientation;
        this.origins = origins;
        viewport.setOnScrollChangeListener((v,x,y,oldX,oldY) -> schedule());
        host.getWindow().getDecorView().getViewTreeObserver().addOnGlobalLayoutListener(layout);
    }

    void bind(ImageView image, NativeContentItem item, FavoriteStore.Item saved,
              java.util.function.Consumer<CollectionOrigin.Result> originChanged) {
        tiles.put(item.url, new Tile(image, item, saved, originChanged));
        schedule();
    }

    private void schedule() {
        if (closed || scheduled) return;
        scheduled = true;
        viewport.postOnAnimation(pump);
    }

    private void showVisible() {
        scheduled = false;
        if (closed || host.isFinishing() || host.isDestroyed()) return;
        for (Tile tile : tiles.values()) {
            if (tile.originChanged != null && !tile.originChecked && !tile.originPending && originChecks < 3 && tile.visible()) {
                originChecks++;
                tile.originPending = true;
                tile.originChecked = origins.visible(tile.saved, result -> {
                    originChecks--;
                    tile.originPending = false;
                    if (closed) return;
                    tile.originChanged.accept(result);
                    schedule();
                });
                if (!tile.originChecked) {
                    tile.originPending = false;
                    originChecks--;
                    viewport.postDelayed(layoutRetry, 250);
                }
            }
            if (tile.done) continue;
            if (tile.frame != null && !tile.visible()) {
                tile.frame.cancel();
                tile.frame = null;
                tile.extracted = false;
                tile.release();
            } else if (!tile.running && active < 4 && (!tile.repair || repairs < 2) && tile.visible()) {
                tile.running = true;
                active++;
                if (tile.repair) repairs++;
                tile.next();
            }
        }
    }

    void refreshOrigins() {
        if (closed) return;
        for (Tile tile : tiles.values()) tile.originChecked = false;
        schedule();
    }

    void showOrigin(FavoriteStore.Item saved, CollectionOrigin.Result origin) {
        Tile tile = tiles.get(saved.url);
        if (!closed && tile != null && tile.originChanged != null) tile.originChanged.accept(origin);
    }

    private final Runnable layoutRetry = this::schedule;

    void close() {
        if (closed) return;
        closed = true;
        viewport.removeCallbacks(pump);
        viewport.removeCallbacks(layoutRetry);
        viewport.setOnScrollChangeListener(null);
        android.view.ViewTreeObserver tree = host.getWindow().getDecorView().getViewTreeObserver();
        if (tree.isAlive()) tree.removeOnGlobalLayoutListener(layout);
        io.shutdownNow();
        if (shows != null) shows.close();
        for (Tile tile : tiles.values()) {
            if (tile.frame != null) tile.frame.cancel();
            Glide.with(host).clear(tile.image);
        }
        tiles.clear();
    }

    static List<String> alternatives(Context context, NativeContentItem item) {
        Set<String> urls = new LinkedHashSet<>();
        File prepared = PreparedGalleryThumbnails.cached(context, item);
        if (prepared != null) urls.add(Uri.fromFile(prepared).toString());
        if (BunkrMaintenance.isFilePage(item.url) || PawchiveRepository.isDirectMedia(item.url)) {
            File cached = BunkrMediaPreview.cached(context, item);
            if (cached != null) urls.add(Uri.fromFile(cached).toString());
        }
        urls.add(RenderedThumbnailResolver.cachedArtwork(context, item.url));
        urls.addAll(EromeRepository.artworkCandidates(item));
        if (item.isImage()) {
            urls.add(FapelloRepository.photoUrlFromItem(item));
            if (OnlyHavenRepository.isShareableMedia(item.url, false)) urls.add(item.url);
            if (PawchiveRepository.isDirectMedia(item.url))
                urls.add(PawchiveRepository.savedArtwork(item.kind, item.url, ""));
        }
        urls.remove("");
        urls.remove(item.imageUrl);
        return new ArrayList<>(urls);
    }

    static List<String> freshCovers(Context context, NativeContentItem item) throws java.io.IOException {
        Set<String> urls = new LinkedHashSet<>();
        if (item.isSeries() && LibraryPlayback.isBunkrAlbum(item)) {
            for (BunkrRepository.CreatorArtwork preview :
                    new BunkrRepository().fetchCreatorArtworkPreviews(context, item.url)) {
                if (BunkrRepository.isUsableArtwork(preview.imageUrl)) urls.add(preview.imageUrl);
                if (urls.size() >= 4) break;
            }
        } else if (EromeRepository.isAlbumUrl(item.url)) {
            for (NativeContentItem file : new EromeRepository().firstPageForArtwork(context, item.url)) {
                // A single file must never acquire an adjacent file's poster.
                if ((item.isSeries() && LibraryPlayback.isEromeAlbum(item)) || file.url.equals(item.url))
                    urls.addAll(EromeRepository.artworkCandidates(file));
                if (urls.size() >= 4) break;
            }
        }
        urls.remove(item.imageUrl);
        return new ArrayList<>(urls);
    }

    private final class Tile {
        final ImageView image;
        final NativeContentItem item;
        final FavoriteStore.Item saved;
        final java.util.function.Consumer<CollectionOrigin.Result> originChanged;
        final ArrayDeque<String> candidates = new ArrayDeque<>();
        final Set<String> tried = new LinkedHashSet<>();
        boolean running, checkedCache, repair, requested, extracted, done, originChecked, originPending;
        BunkrMediaPreview.Task frame;

        Tile(ImageView image, NativeContentItem item, FavoriteStore.Item saved,
             java.util.function.Consumer<CollectionOrigin.Result> originChanged) {
            this.image = image;
            this.item = item;
            this.saved = saved;
            this.originChanged = originChanged;
            String lastGood = successes.get(item.url);
            if (lastGood != null) candidates.add(lastGood);
            if (!item.imageUrl.isEmpty()) candidates.add(item.imageUrl);
        }

        boolean visible() {
            if (!image.isShown() || !image.getGlobalVisibleRect(rect)) return false;
            if (!LibraryPrivacy.enabled(host)) return true;
            View curtain = host.getWindow().getDecorView().findViewWithTag("library-curtain");
            return curtain != null && !curtain.isShown();
        }

        void release() {
            running = false;
            active--;
            if (repair) repairs--;
            schedule();
        }

        void next() {
            if (closed || done || host.isFinishing() || host.isDestroyed()) return;
            if (!visible()) { release(); return; }
            while (!candidates.isEmpty()) {
                String url = candidates.remove();
                if (url.isEmpty() || !tried.add(url)) continue;
                load(url);
                return;
            }
            boolean bunkr = BunkrMaintenance.isFilePage(item.url);
            boolean paw = PawchiveRepository.isDirectMedia(item.url) && !PawchiveRepository.original(item).isEmpty();
            if (!checkedCache) {
                checkedCache = true;
                trace(tried.isEmpty() ? ZeroChillDiagnostics.Event.COLLECTION_ARTWORK_MISSING
                        : ZeroChillDiagnostics.Event.COLLECTION_ARTWORK_FAILED, 1);
                lookup(false);
                return;
            }
            // Reserve capacity for healthy thumbnails while slow provider lookups run.
            if (!repair) {
                release();
                repair = true;
                return;
            }
            if (!requested) {
                requested = true;
                if (LibraryPlayback.isBunkrAlbum(item) || EromeRepository.isAlbumUrl(item.url)) {
                    lookup(true);
                    return;
                }
                if (bunkr && !BunkrMaintenance.isKnown(item.url)) {
                    if (BunkrArtworkResolver.request(host, item.url, item.imageUrl, this::accept)) return;
                    extracted = true; // Do not start frame extraction when metadata is saturated.
                } else if (LibraryPlayback.isShowsPage(item.url) || FapelloRepository.isPostUrl(item.url)) {
                    if (shows == null) shows = new RenderedThumbnailResolver(host, (page, poster) -> {
                        Tile tile = tiles.get(page);
                        if (tile != null) tile.accept(poster);
                    }, false);
                    shows.requestAfterCacheMiss(item.url, item.imageUrl, "");
                    return;
                }
            }
            if (!extracted && ((bunkr && !BunkrMaintenance.isKnown(item.url)) || paw)) {
                extracted = true;
                frame = PawchiveRepository.isNativeVideo(item)
                        ? BunkrMediaPreview.requestPawchiveVideo(host, item, this::onFrame)
                        : BunkrMediaPreview.request(host, item, this::onFrame);
                return;
            }
            done = true;
            trace(ZeroChillDiagnostics.Event.COLLECTION_ARTWORK_REPAIR, 0);
            // Videos already have a play button. Give photos and albums a visible fallback too.
            if (!item.isVideo()) {
                image.setScaleType(ImageView.ScaleType.CENTER);
                image.setImageResource(item.isSeries() ? R.drawable.ic_more_library : R.drawable.ic_library_cover);
                image.setColorFilter(AppearanceTheme.secondaryText(host));
            }
            release();
        }

        void lookup(boolean album) {
            Context app = host.getApplicationContext();
            io.execute(() -> {
                List<String> result = new ArrayList<>();
                try { result.addAll(album ? freshCovers(app, item) : alternatives(app, item)); }
                catch (Exception ignored) { /* Continue to the next independent source. */ }
                host.runOnUiThread(() -> {
                    if (closed) return;
                    candidates.addAll(result);
                    next();
                });
            });
        }

        void onFrame(File file) {
            frame = null;
            accept(file == null ? "" : Uri.fromFile(file).toString());
        }

        void accept(String poster) {
            if (closed) return;
            if (poster != null && !poster.isEmpty()) candidates.add(poster);
            next();
        }

        void trace(ZeroChillDiagnostics.Event event, int value) {
            ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.LIBRARY, event,
                    SmartCacheDiagnostics.provider(item.url), value);
        }

        void load(String url) {
            Object model = LibraryHubView.remoteImage(url, BunkrGalleryAdapter.imageReferer(item));
            int size = BrowseUi.dp(host, 512);
            Glide.with(host).load(model).override(size, size).dontTransform()
                    .downsample(DownsampleStrategy.AT_MOST)
                    .listener(new RequestListener<Drawable>() {
                        @Override public boolean onLoadFailed(GlideException error, Object model,
                                Target<Drawable> target, boolean first) {
                            host.getWindow().getDecorView().post(Tile.this::next);
                            return false;
                        }

                        @Override public boolean onResourceReady(Drawable drawable, Object model,
                                Target<Drawable> target, DataSource source, boolean first) {
                            host.getWindow().getDecorView().post(() -> {
                                if (closed) return;
                                done = true;
                                successes.put(item.url, url);
                                if (checkedCache) trace(ZeroChillDiagnostics.Event.COLLECTION_ARTWORK_REPAIR, 1);
                                if (drawable.getIntrinsicWidth() > 0 && drawable.getIntrinsicHeight() > 0)
                                    orientation.accept(item.url, drawable.getIntrinsicHeight() > drawable.getIntrinsicWidth());
                                release();
                            });
                            return false;
                        }
                    })
                    .transition(SharedArtworkReveal.artwork("library-collection", item.url, false))
                    .into(image);
        }
    }
}
