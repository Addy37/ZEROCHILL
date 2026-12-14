package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.FutureTarget;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Explicitly requested, preview-sized artwork; no original media is retained. */
final class PreparedGalleryThumbnails {
    private static final int SIZE = GalleryThumbnailPipeline.SIZE;
    private static final java.util.Map<String, Long> COOLDOWNS = new java.util.HashMap<>();
    private static final String COOLDOWN_PREFS = "prepared_gallery_host_cooldowns";

    interface Listener { void onPrepared(java.util.Map<String,File> files); }
    private static final Object EVENTS=new Object();
    private static final java.util.Set<Listener> LISTENERS=java.util.Collections.newSetFromMap(new java.util.WeakHashMap<Listener,Boolean>());
    private static final java.util.Map<String,File> PUBLISHED=new java.util.LinkedHashMap<>();
    private static final android.os.Handler MAIN=new android.os.Handler(android.os.Looper.getMainLooper());
    private static boolean deliveryPosted;
    static void addListener(Listener listener){synchronized(EVENTS){LISTENERS.add(listener);}}
    static void removeListener(Listener listener){synchronized(EVENTS){LISTENERS.remove(listener);if(LISTENERS.isEmpty())PUBLISHED.clear();}}
    private static void published(NativeContentItem item,File file){
        synchronized(EVENTS){
            if(LISTENERS.isEmpty())return;
            PUBLISHED.put(item.url,file);
            if(deliveryPosted)return;
            deliveryPosted=true;
        }
        MAIN.postDelayed(()->{
            java.util.Map<String,File> batch;
            java.util.List<Listener> listeners;
            synchronized(EVENTS){
                batch=new java.util.LinkedHashMap<>(PUBLISHED);PUBLISHED.clear();deliveryPosted=false;
                listeners=new java.util.ArrayList<>(LISTENERS);
            }
            for(Listener listener:listeners)listener.onPrepared(batch);
        },80);
    }
    private PreparedGalleryThumbnails() {}

    private static File directory(Context context) {
        return new File(context.getApplicationContext().getNoBackupFilesDir(), "prepared_gallery_thumbnails");
    }

    static File file(Context context, NativeContentItem item) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(("v1\n" + item.kind + "\n" + item.url).getBytes(StandardCharsets.UTF_8));
            final String hex="0123456789abcdef";
            char[] name=new char[hash.length*2];
            for(int i=0;i<hash.length;i++){
                int b=hash[i]&255;name[i*2]=hex.charAt(b>>>4);name[i*2+1]=hex.charAt(b&15);
            }
            return new File(directory(context), new String(name) + ".jpg");
        } catch (Exception impossible) { throw new IllegalStateException(impossible); }
    }

    static boolean eligible(NativeContentItem item) {
        return item != null && (item.isImage() || item.isVideo()) && !item.url.isEmpty();
    }

    static File landscapeFile(File preview) {
        String name = preview.getName();
        return new File(preview.getParentFile(), name.substring(0, name.length() - 4) + "-768.jpg");
    }

    static String artwork(NativeContentItem item) {
        String artwork = EromeRepository.gridArtwork(item);
        if (artwork.isEmpty()) artwork = item.imageUrl == null ? "" : item.imageUrl.trim();
        return !BunkrRepository.isBunkrUrl(item.url) || BunkrRepository.isUsableArtwork(artwork)
                ? artwork : "";
    }

    static boolean canPrepare(NativeContentItem item) {
        String url = artwork(item);
        return (!url.isEmpty() && !url.equals(item.url)) || canExtractFrame(item);
    }

    private static boolean canExtractFrame(NativeContentItem item) {
        return item.isVideo() && (PawchiveRepository.isNativeVideo(item) || BunkrRepository.isBunkrUrl(item.url));
    }

    static File cached(Context context, NativeContentItem item) {
        if (!eligible(item)) return null;
        File file = file(context, item);
        return file.isFile() && file.length() > 0 ? file : null;
    }

    /** Worker-thread integrity check. Keep cached() cheap for scrolling and image binding. */
    static File verified(Context context, NativeContentItem item) {
        return eligible(item) ? verifiedFile(file(context, item)) : null;
    }

    /** Also used by the optional 768px tier, whose reads already run on its IO pool. */
    static File verifiedFile(File file) {
        synchronized (SmartCacheStorage.LOCK) {
            if (!file.isFile()) return null;
            if (completeJpeg(file)) return file;
            long size = file.length();
            if (file.delete()) SmartCacheStorage.record(size, 0);
            return null;
        }
    }

    /** Fast existence and boundary check during ordinary refresh. Explicit verification decodes the image. */
    static boolean present(Context context, NativeContentItem item) {
        return eligible(item) && hasJpegBoundaries(file(context, item));
    }

    private static boolean hasJpegBoundaries(File file) {
        long length = file.length();
        if (length < 4 || length > 8L * 1024 * 1024) return false;
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            if (input.readUnsignedByte() != 0xff || input.readUnsignedByte() != 0xd8) return false;
            input.seek(length - 2);
            if (input.readUnsignedByte() != 0xff || input.readUnsignedByte() != 0xd9) return false;
        } catch (IOException error) { return false; }
        return true;
    }

    private static boolean completeJpeg(File file) {
        if (!hasJpegBoundaries(file)) return false;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0
                || bounds.outWidth > 4096 || bounds.outHeight > 4096
                || (long) bounds.outWidth * bounds.outHeight > 16L * 1024 * 1024) return false;
        BitmapFactory.Options sampled = new BitmapFactory.Options();
        sampled.inSampleSize = Math.max(1, (Math.max(bounds.outWidth, bounds.outHeight) + 767) / 768);
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), sampled);
        if (bitmap == null) return false;
        bitmap.recycle();
        return true;
    }

    static int count(Context context, List<NativeContentItem> items) {
        int count = 0;
        for (NativeContentItem item : items) if (eligible(item)) count++;
        return count;
    }

    static int ready(Context context, List<NativeContentItem> items) {
        int count = 0;
        for (NativeContentItem item : items) if (cached(context, item) != null) count++;
        return count;
    }

    static final class ProviderCooldown extends Exception {
        final long delayMs;
        final boolean requestFailed;

        ProviderCooldown(long delayMs, boolean requestFailed) {
            this.delayMs = delayMs;
            this.requestFailed = requestFailed;
        }
    }

    /** Worker-thread only. Uses the same provider headers and bounded video extractor as the gallery. */
    static boolean prepare(Context context, NativeContentItem item,
            java.util.function.Consumer<Throwable> feedback) throws InterruptedException, CacheFull, ProviderCooldown {
        if (!eligible(item)) return true;
        if (verified(context, item) != null) return true;
        Context app = context.getApplicationContext();
        String artwork = artwork(item);
        boolean distinctArtwork = !artwork.isEmpty() && !artwork.equals(item.url);
        if (distinctArtwork) {
            String host = android.net.Uri.parse(artwork).getHost();
            if (host == null) return false;
            // A provider's HTTP 429 pauses new background poster requests to that host.
            // Keep the existing shared Pawchive cadence intact.
            long cooldown = hostCooldownRemaining(app, host);
            if (cooldown > 0) throw new ProviderCooldown(cooldown, false);
            if (PawchiveRepository.isArtwork(artwork) || PawchiveRepository.isDeliveryFor(BunkrGalleryAdapter.imageReferer(item), artwork)) {
                try { PawchiveMediaRequests.awaitStart(); }
                catch (java.io.InterruptedIOException stopped) { throw new InterruptedException(); }
            }
            FutureTarget<Bitmap> target = Glide.with(app).asBitmap()
                    .load(BunkrGalleryAdapter.withHeaders(artwork, BunkrGalleryAdapter.imageReferer(item)))
                    .override(SIZE, SIZE).fitCenter().disallowHardwareConfig()
                    .diskCacheStrategy(DiskCacheStrategy.NONE).skipMemoryCache(true)
                    .priority(com.bumptech.glide.Priority.LOW).submit(SIZE, SIZE);
            try {
                Bitmap bitmap = target.get(35, TimeUnit.SECONDS);
                if (bitmap != null && BunkrMediaPreview.hasVisiblePixels(bitmap)) {
                    write(app, item, bitmap);
                    return true;
                }
            } catch (InterruptedException error) { throw error; }
            catch (CacheFull error) { throw error; }
            catch (Exception error) {
                feedback.accept(error);
                if (isRateLimited(error)) {
                    deferHost(app, host);
                    throw new ProviderCooldown(hostCooldownRemaining(app, host), true);
                }
            }
            finally { Glide.with(app).clear(target); }
        }
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        // Original-only static pictures are not bulk downloaded. Video fallback uses range-based
        // frame extraction, not a full-file download. Unsupported sources remain explicitly missing.
        if (canExtractFrame(item)) {
            File preview = BunkrMediaPreview.cached(app, item);
            if (preview == null) {
                try { preview = BunkrMediaPreview.generateForIndex(app, item); }
                catch (Exception error) { feedback.accept(error); }
            }
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if (preview != null) {
                Bitmap bitmap = BitmapFactory.decodeFile(preview.getAbsolutePath());
                if (bitmap != null) try {
                    if (BunkrMediaPreview.hasVisiblePixels(bitmap)) {
                        write(app, item, bitmap);
                        return true;
                    }
                } catch (CacheFull full) { throw full; }
                catch (IOException error) { feedback.accept(error); }
                finally { bitmap.recycle(); }
            }
        }
        return false;
    }

    static boolean hostCoolingDown(String host) {
        synchronized (COOLDOWNS) {
            return COOLDOWNS.getOrDefault(host, 0L) > android.os.SystemClock.elapsedRealtime();
        }
    }

    static boolean hostCoolingDown(Context context, String host) {
        return hostCooldownRemaining(context, host) > 0;
    }

    private static long hostCooldownRemaining(Context context, String host) {
        long process;
        synchronized (COOLDOWNS) {
            process = COOLDOWNS.getOrDefault(host, 0L) - android.os.SystemClock.elapsedRealtime();
        }
        long expiry = context.getSharedPreferences(COOLDOWN_PREFS, Context.MODE_PRIVATE).getLong(host, 0);
        return Math.max(0, Math.max(process, expiry - System.currentTimeMillis()));
    }

    static void deferHost(Context context, String host) {
        deferHost(host);
        android.content.SharedPreferences preferences = context.getSharedPreferences(
                COOLDOWN_PREFS, Context.MODE_PRIVATE);
        android.content.SharedPreferences.Editor editor = preferences.edit();
        long now = System.currentTimeMillis();
        java.util.Map<String, ?> values = preferences.getAll();
        if (values.size() >= 128) {
            String oldest = null;
            long oldestExpiry = Long.MAX_VALUE;
            for (java.util.Map.Entry<String, ?> entry : values.entrySet()) {
                if (!(entry.getValue() instanceof Long)) { editor.remove(entry.getKey()); continue; }
                long expiry = (Long) entry.getValue();
                if (expiry <= now) editor.remove(entry.getKey());
                else if (expiry < oldestExpiry) { oldest = entry.getKey(); oldestExpiry = expiry; }
            }
            if (oldest != null && values.size() >= 128) editor.remove(oldest);
        }
        editor.putLong(host, now + 30_000L).commit();
    }

    static void deferHost(String host) {
        synchronized (COOLDOWNS) {
            if (COOLDOWNS.size() >= 128) COOLDOWNS.entrySet().removeIf(e -> e.getValue() <= android.os.SystemClock.elapsedRealtime());
            COOLDOWNS.put(host, android.os.SystemClock.elapsedRealtime() + 30_000L);
        }
    }

    static boolean isRateLimited(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof com.bumptech.glide.load.HttpException
                    && ((com.bumptech.glide.load.HttpException) cause).getStatusCode() == 429) return true;
            if (cause instanceof com.bumptech.glide.load.engine.GlideException)
                for (Throwable root : ((com.bumptech.glide.load.engine.GlideException) cause).getRootCauses())
                    if (root instanceof com.bumptech.glide.load.HttpException
                            && ((com.bumptech.glide.load.HttpException) root).getStatusCode() == 429) return true;
        }
        return false;
    }

    static final class CacheFull extends IOException {
        CacheFull(String reason) { super(reason); }
    }

    private static void write(Context context, NativeContentItem item, Bitmap bitmap) throws IOException {
        File destination = file(context, item);
        if (write(context, destination, bitmap, () -> true)) published(item, destination);
    }

    static boolean write(Context context, File destination, Bitmap bitmap,
            java.util.function.BooleanSupplier wanted) throws IOException {
        File dir = destination.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory())
            throw new IOException("Prepared cache unavailable");
        if (context.getNoBackupFilesDir().getUsableSpace() < SmartCacheStorage.RESERVE)
            throw new CacheFull("Device storage reserve reached");
        File temporary = File.createTempFile("prepare-", ".tmp", dir);
        try {
            try (FileOutputStream stream = new FileOutputStream(temporary)) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 82, stream))
                    throw new IOException("Preview encode failed");
            }
            synchronized (SmartCacheStorage.LOCK) {
                if (!wanted.getAsBoolean()) return false;
                if (destination.isFile() && destination.length() > 0) return false;
                String blocked = SmartCacheStorage.blocked(context, destination, temporary.length(), true);
                if (!blocked.isEmpty()) throw new CacheFull(blocked);
                long previous = destination.length();
                if (!temporary.renameTo(destination)) throw new IOException("Preview cache write failed");
                SmartCacheStorage.record(previous, destination.length());
            }
            return true;
        } finally { temporary.delete(); }
    }
}
