package com.webapp.crazyshit;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.core.content.FileProvider;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.ContentMetadata;
import androidx.media3.datasource.cache.SimpleCache;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Bounded on-demand export of local downloads, cached files, and progressive media. */
@UnstableApi
final class ShitTokVideoShare {
    static final long MAX_VIDEO_BYTES = 100L * 1024 * 1024;
    static final long MAX_DIRECTORY_BYTES = 300L * 1024 * 1024;
    static final long RETENTION_MS = 48L * 60 * 60 * 1000;
    private static final long PREPARE_TIMEOUT_MS = 3L * 60 * 1000;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    interface Callback {
        void onProgress(long bytes, long total);
        void onReady(Result result);
        void onError(String message);
    }

    static final class Result {
        final Uri uri;
        final String mime;
        final String title;
        final File file;

        Result(Uri uri, String mime, String title, File file) {
            this.uri = uri;
            this.mime = mime;
            this.title = title;
            this.file = file;
        }
    }

    static final class Job {
        private volatile boolean cancelled;
        private volatile Future<?> future;
        private volatile DataSource source;
        private volatile InputStream input;
        private final long started = SystemClock.elapsedRealtime();

        synchronized void cancel() {
            if (cancelled) return;
            cancelled = true;
            Future<?> current = future;
            if (current != null) current.cancel(true);
            // Closing on a worker keeps cancellation from blocking the UI on network I/O.
            DataSource data = source;
            InputStream stream = input;
            if (data != null || stream != null) {
                Thread closer = new Thread(() -> {
                    try { if (data != null) data.close(); } catch (Exception ignored) { }
                    try { if (stream != null) stream.close(); } catch (Exception ignored) { }
                }, "video-share-cancel");
                closer.setDaemon(true);
                closer.start();
            }
        }

        private void check() throws IOException {
            if (cancelled || Thread.currentThread().isInterrupted()) throw new IOException("Cancelled");
            if (SystemClock.elapsedRealtime() - started > PREPARE_TIMEOUT_MS)
                throw new ShareUnavailable("Preparing this file timed out. Please try again.");
        }
    }

    private ShitTokVideoShare() { }

    static Job prepare(Activity activity, NativeContentItem item,
                       CrazyShitRepository.StreamInfo knownStream, Callback callback) {
        Job job = new Job();
        job.future = WORK.submit(() -> {
            try {
                Result result = prepareBlocking(activity, item, knownStream, job,
                        (bytes, total) -> MAIN.post(() -> {
                            if (!job.cancelled) callback.onProgress(bytes, total);
                        }));
                MAIN.post(() -> { if (!job.cancelled) callback.onReady(result); });
            } catch (Exception error) {
                String message = error instanceof ShareUnavailable ? error.getMessage()
                        : "Couldn't prepare the file. The source may be unavailable or restrict downloads.";
                MAIN.post(() -> { if (!job.cancelled) callback.onError(message); });
            }
        });
        return job;
    }

    interface Progress { void update(long bytes, long total); }

    static Result prepareBlocking(Context context, NativeContentItem item,
            CrazyShitRepository.StreamInfo knownStream, Job job, Progress progress) throws Exception {
        if (item == null || item.url.isEmpty() || !(item.isImage() || item.isVideo())
                || WikiFeetRepository.isRetiredItem(item)) throw new ShareUnavailable("This file is unavailable.");
        boolean photo = item.isImage();
        Context app = context.getApplicationContext();
        File directory = new File(app.getCacheDir(), "shittok_share");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("No cache directory");
        cleanup(directory, System.currentTimeMillis());
        job.check();
        String key = cacheKey(photo ? "photo:" + item.url : item.url);
        for (String mime : photo ? PHOTO_TYPES : VIDEO_TYPES) {
            File cached = new File(directory, key + extension(mime));
            if (cached.isFile() && cached.length() > 0 && cached.length() <= MAX_VIDEO_BYTES) {
                cached.setLastModified(System.currentTimeMillis());
                return result(app, cached, mime, item.title);
            }
        }
        File partial = new File(directory, key + ".part");
        try {
            boolean copied = !photo && copyDownload(app, completedDownload(app, item.url),
                    partial, directory, job, progress);
            if (!copied) {
                CrazyShitRepository.StreamInfo stream = shareStream(context, item, knownStream);
                job.check();
                if (stream == null || !supportsUrl(stream.mediaUrl))
                    throw new ShareUnavailable(photo ? "This source doesn't provide a shareable photo file."
                            : "This source doesn't provide a shareable video file. Share its link instead.");
                copied = copyDownload(app, completedRequest(app, stream.mediaUrl),
                        partial, directory, job, progress);
                if (!copied && photo) copied = copyCachedPhoto(app, stream.mediaUrl, partial, directory, job, progress);
                if (!copied && !photo) copied = copyCachedVideo(app, stream.mediaUrl, partial, directory, job, progress);
                if (!copied) {
                    DataSource source = (photo
                            ? ShitTokMediaSources.httpFactory(context, stream, null)
                            : ShitTokMediaSources.factory(context, stream, null)).createDataSource();
                    copySource(source, stream.mediaUrl, C.LENGTH_UNSET, partial, directory, job, progress);
                }
            }
            job.check();
            String mime = photo ? validatedPhotoMime(partial) : validatedMime(partial);
            File file = new File(directory, key + extension(mime));
            if (!partial.renameTo(file)) throw new IOException("Unable to retain share file");
            file.setLastModified(System.currentTimeMillis());
            return result(app, file, mime, item.title);
        } finally {
            partial.delete();
        }
    }

    private static final String[] PHOTO_TYPES = {"image/jpeg", "image/png", "image/webp", "image/gif", "image/avif"};
    private static final String[] VIDEO_TYPES = {"video/mp4", "video/webm"};

    private static String extension(String mime) {
        return mime.equals("image/jpeg") ? ".jpg" : "." + mime.substring(mime.indexOf('/') + 1);
    }

    static CrazyShitRepository.StreamInfo shareStream(Context context, NativeContentItem item,
            CrazyShitRepository.StreamInfo known) throws Exception {
        if (known != null && known.mediaUrl != null && !known.mediaUrl.isEmpty()) return known;
        if (item.isImage()) {
            String url = GalleryMediaDownloader.originalPhoto(item);
            if (!url.isEmpty()) return new CrazyShitRepository.StreamInfo(
                    url, item.url, item.title, GalleryMediaDownloader.imageReferer(item));
        }
        SharedContentReference reference = SharedContentReference.fromItem(item);
        if (reference != null && context instanceof Activity) {
            return SocialContentNavigator.resolveShare((Activity) context, reference);
        }
        return PlayableSourceRouter.resolve(context, item);
    }

    private static boolean copyDownload(Context context, Uri uri, File output, File directory,
                                        Job job, Progress progress) throws IOException {
        if (uri == null) return false;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) return false;
            job.input = input;
            copy(input::read, output, C.LENGTH_UNSET, directory, job, progress);
            return true;
        } catch (ShareUnavailable error) {
            throw error;
        } catch (IOException | SecurityException error) {
            job.check();
            output.delete();
            return false;
        } finally {
            job.input = null;
        }
    }

    private static Uri completedRequest(Context context, String mediaUrl) {
        DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        if (manager == null) return null;
        try (Cursor cursor = manager.query(new DownloadManager.Query()
                .setFilterByStatus(DownloadManager.STATUS_SUCCESSFUL))) {
            if (cursor == null) return null;
            int uriColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_URI);
            int idColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID);
            while (cursor.moveToNext()) {
                if (!mediaUrl.equals(cursor.getString(uriColumn))) continue;
                Uri uri = manager.getUriForDownloadedFile(cursor.getLong(idColumn));
                if (uri != null) return uri;
            }
        } catch (IllegalArgumentException | SecurityException ignored) { }
        return null;
    }

    private static boolean copyCachedPhoto(Context context, String url, File output, File directory,
                                           Job job, Progress progress) throws IOException {
        com.bumptech.glide.RequestManager images = com.bumptech.glide.Glide.with(context);
        com.bumptech.glide.request.FutureTarget<File> target = images.downloadOnly().load(url)
                .onlyRetrieveFromCache(true).submit();
        try {
            File file = target.get(4, java.util.concurrent.TimeUnit.SECONDS);
            try (FileInputStream input = new FileInputStream(file)) {
                job.input = input;
                copy(input::read, output, file.length(), directory, job, progress);
                return true;
            }
        } catch (ShareUnavailable error) {
            throw error;
        } catch (Exception ignored) {
            job.check();
            output.delete();
            return false;
        } finally {
            job.input = null;
            images.clear(target);
        }
    }

    private static boolean copyCachedVideo(Context context, String url, File output, File directory,
                                           Job job, Progress progress) throws IOException {
        for (SimpleCache cache : new SimpleCache[]{GalleryVideoCache.existing(), ShitTokMediaCache.existing()}) {
            if (cache == null) continue;
            long length = ContentMetadata.getContentLength(cache.getContentMetadata(url));
            if (length <= 0 || !cache.isCached(url, 0, length)) continue;
            CacheDataSource reader = new CacheDataSource.Factory().setCache(cache)
                    .setCacheWriteDataSinkFactory(null).createDataSource();
            try {
                copySource(reader, url, length, output, directory, job, progress);
                return true;
            } catch (ShareUnavailable error) {
                throw error;
            } catch (IOException ignored) {
                job.check();
                output.delete(); // Playback may evict a span between the coverage check and the read.
            }
        }
        return false;
    }

    private static void copySource(DataSource source, String url, long length, File output,
                                   File directory, Job job, Progress progress) throws IOException {
        if (isPawchiveRequest(url)) PawchiveMediaRequests.awaitStart();
        job.source = source;
        try {
            long total = source.open(new DataSpec.Builder().setUri(Uri.parse(url)).setLength(length).build());
            copy(source::read, output, total, directory, job, progress);
        } finally {
            try { source.close(); } finally { job.source = null; }
        }
    }

    private static boolean isPawchiveRequest(String url) {
        String host = Uri.parse(url).getHost();
        return host != null && host.endsWith(".pawchive.pw");
    }

    static String validatedPhotoMime(File file) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            for (String mime : PHOTO_TYPES) if (mime.equals(bounds.outMimeType)) return mime;
        }
        throw new ShareUnavailable("This source didn't return a supported photo file.");
    }

    private static Result result(Context context, File file, String mime, String title) {
        Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".video-share", file);
        return new Result(uri, mime, title, file);
    }

    static Intent sendIntent(Result result) {
        Intent intent = new Intent(Intent.ACTION_SEND).setType(result.mime)
                .putExtra(Intent.EXTRA_STREAM, result.uri)
                .putExtra(Intent.EXTRA_SUBJECT, result.title)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(new ClipData("ZEROCHILL media", new String[]{result.mime}, new ClipData.Item(result.uri)));
        return intent;
    }

    static boolean launch(Activity activity, Result result, String targetPackage) {
        Intent intent = sendIntent(result);
        if (targetPackage != null && !targetPackage.isEmpty()) intent.setPackage(targetPackage);
        try {
            activity.startActivity(targetPackage == null || targetPackage.isEmpty()
                    ? Intent.createChooser(intent, result.mime.startsWith("image/") ? "Share photo" : "Share video") : intent);
            // Keep the same file for repeat shares and give the receiving app a long read window.
            result.file.setLastModified(System.currentTimeMillis());
            return true;
        } catch (android.content.ActivityNotFoundException | SecurityException error) {
            ZeroChillToast.makeText(activity,
                    "No compatible app is available to share this file.", ZeroChillToast.LENGTH_LONG).show();
            return false;
        }
    }

    static boolean supportsUrl(String value) {
        if (value == null) return false;
        Uri uri = Uri.parse(value);
        String scheme = uri.getScheme();
        if (!("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) return false;
        String path = uri.getPath();
        if (uri.getHost() == null || uri.getUserInfo() != null) return false;
        String lower = value.toLowerCase(Locale.US);
        String pathLower = path == null ? "" : path.toLowerCase(Locale.US);
        return !lower.contains(".m3u8") && !lower.contains(".mpd") && !pathLower.endsWith(".ism")
                && !pathLower.contains("/manifest") && !pathLower.endsWith(".m3u");
    }

    private static Uri completedDownload(Context context, String pageUrl) {
        DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        for (VideoDownloadStore.Entry entry : VideoDownloadStore.entries(context)) {
            if (!pageUrl.equals(entry.pageUrl) || entry.status != DownloadManager.STATUS_SUCCESSFUL) continue;
            if (entry.id >= 0 && manager != null) {
                Uri uri = manager.getUriForDownloadedFile(entry.id);
                if (uri != null) return uri;
            }
            if (!entry.localUri.isEmpty()) return Uri.parse(entry.localUri);
        }
        return null;
    }

    interface Reader { int read(byte[] buffer, int offset, int length) throws IOException; }

    static void copy(Reader reader, File output, long total, File directory,
                     Job job, Progress progress) throws IOException {
        long retained = directoryBytes(directory) - output.length();
        checkSize(total, retained);
        long bytes = 0;
        long lastProgress = 0;
        try (FileOutputStream out = new FileOutputStream(output)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while (true) {
                job.check();
                count = reader.read(buffer, 0, buffer.length);
                if (count == -1) break;
                if (count == 0) continue;
                bytes += count;
                checkSize(bytes, retained);
                out.write(buffer, 0, count);
                long now = SystemClock.elapsedRealtime();
                if (now - lastProgress >= 200) {
                    progress.update(bytes, total);
                    lastProgress = now;
                }
            }
            if (bytes == 0 || (total != C.LENGTH_UNSET && bytes != total))
                throw new ShareUnavailable("The file transfer was incomplete. Please try again.");
        }
        progress.update(bytes, total);
    }

    private static void checkSize(long bytes, long retained) throws ShareUnavailable {
        if (bytes > MAX_VIDEO_BYTES) throw new ShareUnavailable("This file is too large to share here. The limit is 100 MB.");
        if (bytes > 0 && bytes + retained > MAX_DIRECTORY_BYTES)
            throw new ShareUnavailable("Temporary sharing storage is full. Try again after older shared files expire.");
    }

    static String sniffMime(byte[] header) {
        if (header.length >= 12 && header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p')
            return "video/mp4";
        if (header.length >= 4 && (header[0] & 255) == 0x1a && (header[1] & 255) == 0x45
                && (header[2] & 255) == 0xdf && (header[3] & 255) == 0xa3
                && new String(header, StandardCharsets.ISO_8859_1).contains("webm")) return "video/webm";
        return "";
    }

    private static String validatedMime(File file) throws IOException {
        byte[] header = new byte[4096];
        try (FileInputStream in = new FileInputStream(file)) {
            if (in.read(header) < 12) throw new ShareUnavailable("This source didn't return a playable video file.");
        }
        String mime = sniffMime(header);
        if (mime.isEmpty()) throw new ShareUnavailable("This source's video format can't be shared. Only MP4 and WebM files are supported.");
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(file.getAbsolutePath());
            if (extractor.getDrmInitData() != null || (extractor.getPsshInfo() != null && !extractor.getPsshInfo().isEmpty()))
                throw new ShareUnavailable("Protected videos can't be shared.");
            for (int index = 0; index < extractor.getTrackCount(); index++) {
                MediaFormat format = extractor.getTrackFormat(index);
                String trackMime = format.getString(MediaFormat.KEY_MIME);
                if (trackMime != null && trackMime.startsWith("video/")) return mime;
            }
            throw new ShareUnavailable("This source didn't return a playable video track.");
        } finally { extractor.release(); }
    }

    static String cacheKey(String value) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder key = new StringBuilder();
        for (byte part : digest) key.append(String.format(Locale.US, "%02x", part & 255));
        return key.toString();
    }

    static void cleanup(File directory, long now) {
        File[] files = directory.listFiles();
        if (files == null) return;
        for (File file : files) {
            // Never evict a recently shared file to make space: recipients may still be reading.
            if (file.isFile() && now - file.lastModified() > RETENTION_MS) file.delete();
        }
    }

    private static long directoryBytes(File directory) {
        long size = 0;
        File[] files = directory.listFiles();
        if (files != null) for (File file : files) if (file.isFile()) size += file.length();
        return size;
    }

    private static final class ShareUnavailable extends IOException {
        ShareUnavailable(String message) { super(message); }
    }
}
