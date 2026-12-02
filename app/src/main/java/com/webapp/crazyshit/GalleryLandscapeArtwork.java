package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy;
import com.bumptech.glide.request.FutureTarget;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Optional second tier, shared by visible tiles and Smart Cache preparation. */
final class GalleryLandscapeArtwork {
    static final int SIZE = 768;
    private static final int MAX_ACTIVE = 2;
    private static final long TIMEOUT_MS = 25_000L;
    private static final int MAX_POSTER_BYTES = 8 * 1024 * 1024;
    private static final long UNAVAILABLE_MS = TimeUnit.DAYS.toMillis(7);
    private static final int MAX_MISSES = 512;
    private static final String MISSES_PREFS = "landscape_artwork_misses";
    private static final HashSet<File> ACTIVE = new HashSet<>();
    private static boolean backgroundActive;
    private static final ExecutorService IO = Executors.newFixedThreadPool(MAX_ACTIVE, runnable ->
            new Thread(() -> {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                runnable.run();
            }, "gallery-landscape-artwork"));
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private GalleryLandscapeArtwork() {}

    static final class Request {
        private volatile boolean cancelled;
        void cancel() { cancelled = true; }
    }

    // The slot stays occupied until its fetch/decode has actually stopped.
    private static synchronized boolean acquire(File file, boolean background) {
        if (ACTIVE.size() >= MAX_ACTIVE || (background && !ACTIVE.isEmpty())) return false;
        if (!ACTIVE.add(file)) return false;
        if (background) backgroundActive = true;
        return true;
    }

    private static synchronized void release(File file, boolean background) {
        ACTIVE.remove(file);
        if (background) backgroundActive = false;
    }

    private static synchronized boolean backgroundHasTurn() {
        return backgroundActive && ACTIVE.size() == 1;
    }

    static Request request(Context context, NativeContentItem item, Consumer<Bitmap> completed) {
        Context app = context.getApplicationContext();
        File file = PreparedGalleryThumbnails.landscapeFile(PreparedGalleryThumbnails.file(app, item));
        if (!acquire(file, false)) return null;
        Request request = new Request();
        IO.execute(() -> {
            Bitmap bitmap = null;
            try {
                if (!request.cancelled) {
                    if (file.isFile()) bitmap = read(file, false);
                    if (bitmap == null && !request.cancelled)
                        bitmap = fetch(app, item, file, () -> !request.cancelled, true);
                }
            } catch (IOException | RuntimeException ignored) {
                // An optional upgrade failure leaves the immediate preview in place.
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                release(file, false);
                Bitmap result = bitmap;
                MAIN.post(() -> {
                    if (request.cancelled) {
                        if (result != null) result.recycle();
                    } else completed.accept(result);
                });
            }
        });
        return request;
    }

    private static Bitmap read(File file, boolean verify) {
        if (verify && PreparedGalleryThumbnails.verifiedFile(file) == null) return null;
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
        if (bitmap != null && hasMoreDetail(bitmap.getWidth(), bitmap.getHeight())) return bitmap;
        if (bitmap != null) bitmap.recycle();
        synchronized (SmartCacheStorage.LOCK) {
            long size = file.length();
            if (file.delete()) SmartCacheStorage.record(size, 0);
        }
        return null;
    }

    static boolean hasMoreDetail(int width, int height) {
        // CENTER_INSIDE decodes at native size or smaller. A 384px or smaller source
        // cannot improve on the existing tier, regardless of the tile's display size.
        return width > GalleryThumbnailPipeline.SIZE && width <= SIZE && height > 0
                && BunkrGalleryAdapter.fullWidthLandscape(true, true, 2, (float) width / height);
    }

    static boolean eligible(NativeContentItem item) {
        return PreparedGalleryThumbnails.eligible(item) && !item.isGif();
    }

    /** Called only from a preparation run, after its ordinary preview work. */
    static boolean prepare(Context context, NativeContentItem item, BooleanSupplier allowed)
            throws InterruptedException, PreparedGalleryThumbnails.CacheFull {
        if (!eligible(item)) return false;
        String artwork = PreparedGalleryThumbnails.artwork(item);
        if (artwork.isEmpty() || artwork.equals(item.url)) return false;
        File preview = PreparedGalleryThumbnails.verified(context, item);
        if (preview == null) return false;
        File file = PreparedGalleryThumbnails.landscapeFile(preview);
        if (file.isFile()) {
            Bitmap existing = read(file, true);
            if (existing != null) { existing.recycle(); return false; }
        }
        if (unavailable(context, file, artwork)) return false;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(preview.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;
        float ratio = BunkrGalleryAdapter.displayedTileAspect(item.url, item.aspectRatioHint,
                bounds.outWidth, bounds.outHeight);
        if (!BunkrGalleryAdapter.fullWidthLandscape(true, true, 2, ratio)
                || !allowed.getAsBoolean() || !acquire(file, true)) return false;
        try {
            fetch(context, item, file, () -> backgroundHasTurn() && allowed.getAsBoolean(), false);
        } catch (PreparedGalleryThumbnails.CacheFull full) {
            throw full;
        } catch (IOException | RuntimeException ignored) {
            // An optional quality miss does not change the gallery's prepared status.
        } finally {
            release(file, true);
        }
        return true;
    }

    private static Bitmap fetch(Context context, NativeContentItem item, File file,
            BooleanSupplier wanted, boolean deliver) throws IOException, InterruptedException {
        String artwork = PreparedGalleryThumbnails.artwork(item);
        if (artwork.isEmpty() || unavailable(context, file, artwork) || !wanted.getAsBoolean()) return null;
        Uri uri = Uri.parse(artwork);
        String host = uri.getHost();
        if (host == null || (!"https".equalsIgnoreCase(uri.getScheme())
                && !"http".equalsIgnoreCase(uri.getScheme()))) return null;

        synchronized (SmartCacheStorage.LOCK) {
            String blocked = SmartCacheStorage.blocked(context, file, 1, false);
            if (!blocked.isEmpty()) throw new PreparedGalleryThumbnails.CacheFull(blocked);
        }
        // Try data already fetched by the regular 384px pipeline first. Only provider
        // artwork can use the network. Original photos and video streams stay out of this lane.
        String referer = BunkrGalleryAdapter.imageReferer(item);
        GlideUrl source = BunkrGalleryAdapter.withHeaders(artwork, referer);
        try {
            return decode(context, item, file, artwork, source, wanted, deliver);
        } catch (ExecutionException cacheMiss) { /* Try the provider's poster below. */ }
        if (artwork.equals(item.url) || !wanted.getAsBoolean()
                || !GalleryIndexWorker.deviceBlocker(context).isEmpty()
                || PreparedGalleryThumbnails.hostCoolingDown(context, host)) return null;
        if (PawchiveRepository.isArtwork(artwork) || PawchiveRepository.isDeliveryFor(referer, artwork))
            PawchiveMediaRequests.awaitStart(() -> !wanted.getAsBoolean());
        if (!wanted.getAsBoolean()) return null;
        // Read on this slot so cancellation cannot leave a detached Glide network transfer running.
        File poster = File.createTempFile("landscape-", ".tmp", context.getCacheDir());
        try {
            if (!download(context, source, host, file, poster, wanted)) return null;
            return decode(context, item, file, artwork, poster, wanted, deliver);
        } catch (ExecutionException badPoster) {
            return null;
        } finally {
            poster.delete();
        }
    }

    private static boolean download(Context context, GlideUrl source,
            String host, File file, File poster, BooleanSupplier wanted) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(source.toStringUrl()).openConnection();
        connection.setConnectTimeout(2500);
        connection.setReadTimeout(2500);
        for (Map.Entry<String, String> header : source.getHeaders().entrySet())
            connection.setRequestProperty(header.getKey(), header.getValue());
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        try {
            int status = connection.getResponseCode();
            if (status == 429) PreparedGalleryThumbnails.deferHost(context, host);
            if (status == 404 || status == 410 || connection.getContentLength() > MAX_POSTER_BYTES)
                rememberUnavailable(context, file, source.getCacheKey());
            if (status != 200 || connection.getContentLength() > MAX_POSTER_BYTES) return false;
            try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(poster)) {
                byte[] buffer = new byte[16 * 1024];
                int total = 0;
                long nextPolicyCheck = 0;
                while (true) {
                    long now = SystemClock.elapsedRealtime();
                    if (now >= deadline) return false;
                    if (now >= nextPolicyCheck) {
                        if (!wanted.getAsBoolean() || !GalleryIndexWorker.deviceBlocker(context).isEmpty()) return false;
                        nextPolicyCheck = now + 250L;
                    }
                    int length = input.read(buffer);
                    if (length == -1) return total > 0 && wanted.getAsBoolean();
                    if ((total += length) > MAX_POSTER_BYTES) {
                        rememberUnavailable(context, file, source.getCacheKey());
                        return false;
                    }
                    output.write(buffer, 0, length);
                }
            }
        } finally {
            connection.disconnect();
        }
    }

    private static Bitmap decode(Context context, NativeContentItem item, File file, String artwork,
            Object source, BooleanSupplier wanted, boolean deliver)
            throws IOException, InterruptedException, ExecutionException {
        boolean cacheOnly = source instanceof GlideUrl;
        FutureTarget<Bitmap> target = Glide.with(context).asBitmap().load(source)
                .downsample(DownsampleStrategy.CENTER_INSIDE).dontTransform().disallowHardwareConfig()
                .skipMemoryCache(true).diskCacheStrategy(cacheOnly ? DiskCacheStrategy.DATA : DiskCacheStrategy.NONE)
                .onlyRetrieveFromCache(cacheOnly).priority(Priority.LOW).submit(SIZE, SIZE);
        try {
            Bitmap bitmap = await(target, wanted);
            if (bitmap == null || !wanted.getAsBoolean()) return null;
            Bitmap prepared = item.isImage() && BunkrRepository.isBunkrUrl(item.url)
                    ? BunkrThumbnailMatte.trim(bitmap) : bitmap;
            try {
                if (!hasMoreDetail(prepared.getWidth(), prepared.getHeight())
                        || !BunkrMediaPreview.hasVisiblePixels(prepared)) {
                    rememberUnavailable(context, file, artwork);
                    return null;
                }
                if (!wanted.getAsBoolean() || !PreparedGalleryThumbnails.write(context, file, prepared, wanted)
                        || !deliver || !wanted.getAsBoolean()) return null;
                // Keep a private copy when Glide owns the source. A trimmed bitmap is already ours.
                if (prepared == bitmap) return bitmap.copy(Bitmap.Config.ARGB_8888, false);
                Bitmap cropped = prepared;
                prepared = bitmap;
                return cropped;
            } finally {
                if (prepared != bitmap) prepared.recycle();
            }
        } finally {
            Glide.with(context).clear(target);
        }
    }

    private static Bitmap await(FutureTarget<Bitmap> target, BooleanSupplier wanted)
            throws ExecutionException, InterruptedException {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (wanted.getAsBoolean() && SystemClock.elapsedRealtime() < deadline) {
            try {
                return target.get(150, TimeUnit.MILLISECONDS);
            } catch (TimeoutException ignored) {
                // Stop outstanding Glide work quickly when the viewport or device policy changes.
            }
        }
        return null;
    }

    private static String missKey(File file, String artwork) {
        return file.getName() + ':' + Integer.toHexString(artwork.hashCode());
    }

    private static boolean unavailable(Context context, File file, String artwork) {
        return context.getSharedPreferences(MISSES_PREFS, Context.MODE_PRIVATE)
                .getLong(missKey(file, artwork), 0) > System.currentTimeMillis();
    }

    private static synchronized void rememberUnavailable(Context context, File file, String artwork) {
        android.content.SharedPreferences preferences = context.getSharedPreferences(MISSES_PREFS, Context.MODE_PRIVATE);
        android.content.SharedPreferences.Editor editor = preferences.edit();
        long now = System.currentTimeMillis();
        int live = 0;
        String oldest = null;
        long oldestExpiry = Long.MAX_VALUE;
        for (java.util.Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            long expiry = (long) entry.getValue();
            if (expiry <= now) editor.remove(entry.getKey());
            else {
                live++;
                if (expiry < oldestExpiry) {
                    oldest = entry.getKey();
                    oldestExpiry = expiry;
                }
            }
        }
        if (live >= MAX_MISSES) editor.remove(oldest);
        editor.putLong(missKey(file, artwork), now + UNAVAILABLE_MS).apply();
    }
}
