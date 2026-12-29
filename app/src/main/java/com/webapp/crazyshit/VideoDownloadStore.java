package com.webapp.crazyshit;

import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebSettings;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Resolves, queues, tracks and opens native video downloads. */
final class VideoDownloadStore {
    private static final String PREFS = "native_video_downloads";
    private static final String KEY_IDS = "ids";
    private static final String KEY_PREFIX = "entry_";
    private static final ExecutorService RESOLVER = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<Long> RESTARTING = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final AtomicInteger CUSTOM_ID_SEQUENCE = new AtomicInteger();
    private static final Set<Long> REMOVING = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private VideoDownloadStore() {
    }

    static void downloadPage(Context context, NativeContentItem item) {
        if (item == null) return;
        downloadPage(context, item.title, item.url, item.imageUrl, item);
    }

    static void downloadPage(Context context, String title, String pageUrl, String imageUrl) {
        downloadPage(context, title, pageUrl, imageUrl, null);
    }

    private static void downloadPage(Context context, String title, String pageUrl, String imageUrl,
                                     NativeContentItem content) {
        if (context == null || pageUrl == null || pageUrl.trim().isEmpty()) return;
        Context app = context.getApplicationContext();
        ZeroChillToast.downloadPreparing(app, "Preparing download…");
        RESOLVER.execute(() -> {
            CrazyShitRepository.StreamInfo stream = null;
            try {
                stream = content == null ? PlayableSourceRouter.resolve(context, pageUrl)
                        : PlayableSourceRouter.resolve(context, content);
            } catch (Exception ignored) {
            }
            CrazyShitRepository.StreamInfo resolved = stream;
            NativeContentItem enriched = OnlyFapVideoMetadata.restore(app,
                    content == null ? OnlyFapVideoMetadata.basic(title, pageUrl, imageUrl) : content);
            MAIN.post(() -> {
                if (resolved == null || resolved.mediaUrl == null || resolved.mediaUrl.isEmpty()) {
                    ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.DOWNLOAD, ZeroChillDiagnostics.Event.RESOLVE_FAILED);
                    toast(app, "Couldn't find a downloadable video file.");
                    return;
                }
                String finalTitle = cleanTitle(title, resolved.title);
                enqueue(
                        app,
                        finalTitle,
                        pageUrl,
                        imageUrl,
                        resolved.mediaUrl,
                        defaultUserAgent(app),
                        PawchiveRepository.isDirectMedia(pageUrl) ? "" : cookiesFor(resolved.mediaUrl, pageUrl),
                        resolved.requestReferer, enriched
                );
            });
        });
    }

    static void downloadKnown(
            Context context,
            String title,
            String pageUrl,
            String imageUrl,
            String mediaUrl,
            String userAgent,
            String cookies
    ) {
        if (context == null) return;
        enqueue(
                context.getApplicationContext(),
                cleanTitle(title, "Video"),
                safe(pageUrl),
                safe(imageUrl),
                safe(mediaUrl),
                safe(userAgent).isEmpty() ? defaultUserAgent(context) : userAgent,
                safe(cookies).isEmpty() ? cookiesFor(mediaUrl, pageUrl) : cookies,
                safe(pageUrl)
        );
    }

    static void downloadKnown(
            Context context,
            String title,
            String pageUrl,
            String imageUrl,
            String mediaUrl,
            String userAgent,
            String cookies,
            String requestReferer
    ) {
        if (context == null) return;
        enqueue(
                context.getApplicationContext(),
                cleanTitle(title, "Video"),
                safe(pageUrl),
                safe(imageUrl),
                safe(mediaUrl),
                safe(userAgent).isEmpty() ? defaultUserAgent(context) : userAgent,
                safe(cookies).isEmpty() ? cookiesFor(mediaUrl, pageUrl) : cookies,
                safe(requestReferer).isEmpty() ? safe(pageUrl) : requestReferer
        );
    }

    private static void enqueue(
            Context context,
            String title,
            String pageUrl,
            String imageUrl,
            String mediaUrl,
            String userAgent,
            String cookies,
            String requestReferer
    ) {
        enqueue(context, title, pageUrl, imageUrl, mediaUrl, userAgent, cookies, requestReferer, null);
    }

    static void downloadKnown(Context context, NativeContentItem content, String mediaUrl,
                              String userAgent, String cookies, String requestReferer) {
        if (context == null || content == null) return;
        enqueue(context.getApplicationContext(), content.title, content.url, content.imageUrl,
                safe(mediaUrl), safe(userAgent).isEmpty() ? defaultUserAgent(context) : userAgent,
                PawchiveRepository.isDirectMedia(content.url) ? ""
                        : safe(cookies).isEmpty() ? cookiesFor(mediaUrl, content.url) : cookies,
                safe(requestReferer).isEmpty() ? content.url : requestReferer, content);
    }

    private static void enqueue(
            Context context,
            String title,
            String pageUrl,
            String imageUrl,
            String mediaUrl,
            String userAgent,
            String cookies,
            String requestReferer, NativeContentItem content
    ) {
        enqueue(context, title, pageUrl, imageUrl, mediaUrl, userAgent, cookies, requestReferer,
                content, DownloadDestination.selected(context));
    }

    private static void enqueue(
            Context context, String title, String pageUrl, String imageUrl, String mediaUrl,
            String userAgent, String cookies, String requestReferer, NativeContentItem content,
            String destinationTree
    ) {
        RESOLVER.execute(() -> {
            if (!DownloadDestination.hasGrant(context, destinationTree)) {
                toast(context, "Download folder access is unavailable. Select the folder again in Settings.");
                return;
            }
            // One lookup for a new transfer. Only a completed duplicate needs a slow
            // provider check, outside the store lock, and a second atomic lookup.
            Entry previous;
            synchronized (VideoDownloadStore.class) {
                previous = findExisting(context, pageUrl, mediaUrl);
                if (previous == null || previous.status != DownloadManager.STATUS_SUCCESSFUL) {
                    enqueueChecked(context, title, pageUrl, imageUrl, mediaUrl, userAgent, cookies,
                            requestReferer, content, destinationTree, previous);
                    return;
                }
            }
            reconcileCompleted(context, previous);
            synchronized (VideoDownloadStore.class) {
                enqueueChecked(context, title, pageUrl, imageUrl, mediaUrl, userAgent, cookies,
                        requestReferer, content, destinationTree, findExisting(context, pageUrl, mediaUrl));
            }
        });
    }

    private static void enqueueChecked(
            Context context, String title, String pageUrl, String imageUrl, String mediaUrl,
            String userAgent, String cookies, String requestReferer, NativeContentItem content,
            String destinationTree, Entry existing
    ) {
        String lower = mediaUrl.toLowerCase(Locale.US);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            toast(context, "This video source can't be downloaded.");
            return;
        }
        if (lower.contains(".m3u8") || lower.contains(".mpd")) {
            toast(context, "This clip uses a streaming playlist and can't be saved as one video file.");
            return;
        }

        if (existing != null) {
            if (REMOVING.contains(existing.id) || RESTARTING.contains(existing.id)) {
                toast(context, "This download is changing. Try again in a moment.");
                return;
            }
            if (existing.status != DownloadManager.STATUS_FAILED) {
                toast(context, existing.status == DownloadManager.STATUS_SUCCESSFUL
                        ? "This video is already downloaded."
                        : "This video is already downloading.");
                return;
            }
            if (!existing.destinationTree.isEmpty()) {
                toast(context, "Resume or remove the existing download in Library.");
                return;
            }
            if (!removeNow(context, existing)) return;
        }

        String mime = mimeType(mediaUrl);
        String fileName = fileName(title, pageUrl.isEmpty() ? mediaUrl : pageUrl, mime);
        boolean pawchive = PawchiveRepository.isDirectMedia(pageUrl);
        Map<String, String> requestHeaders = requestHeaders(
                mediaUrl, requestReferer, pawchive ? PawchiveMediaRequests.USER_AGENT : userAgent, cookies
        );

        // Default routes stay unchanged. SAF folders require the app's own writer.
        // Pawchive must remain single-stream even when using that writer.
        if (DownloadDestination.usesService(Build.VERSION.SDK_INT, pawchive, destinationTree)) {
            long id = nextCustomId();
            try {
                saveMetadata(context, new Entry(
                        id,
                        title,
                        pageUrl,
                        imageUrl,
                        mediaUrl,
                        mime,
                        System.currentTimeMillis(),
                        DownloadManager.STATUS_PENDING,
                        0L,
                        -1L,
                        "",
                        0, OnlyFapVideoMetadata.applies(content) ? content : null, destinationTree
                ));
                AcceleratedDownloadService.start(
                        context,
                        id,
                        title,
                        fileName,
                        mediaUrl,
                        mime,
                        requestHeaders
                );
                DownloadIndicatorState.accepted(id);
                ZeroChillToast.downloadAccepted(context, destinationTree.isEmpty() ? "Fast download started in Downloads."
                        : "Download started in your selected folder.");
            } catch (Exception ignored) {
                removeMetadata(context, id);
                toast(context, "Couldn't start the download.");
            }
            return;
        }

        DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        if (manager == null) {
            toast(context, "Android's download service isn't available.");
            return;
        }

        try {
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(mediaUrl));
            request.setTitle(title);
            request.setDescription("ZeroChill video");
            request.setMimeType(mime);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(false);
            request.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
            );
            request.setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    fileName
            );
            for (Map.Entry<String, String> header : requestHeaders.entrySet()) {
                addHeader(request, header.getKey(), header.getValue());
            }

            long id = manager.enqueue(request);
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.DOWNLOAD, ZeroChillDiagnostics.Event.DOWNLOAD_QUEUED, 1);
            saveMetadata(context, new Entry(
                    id,
                    title,
                    pageUrl,
                    imageUrl,
                    mediaUrl,
                    mime,
                    System.currentTimeMillis(),
                    DownloadManager.STATUS_PENDING,
                    0L,
                    -1L,
                    "",
                    0, OnlyFapVideoMetadata.applies(content) ? content : null
            ));
            DownloadIndicatorState.accepted(id);
            ZeroChillToast.downloadAccepted(context, "Download started in Downloads.");
        } catch (Exception ignored) {
            toast(context, "Couldn't start the download.");
        }
    }

    /** Read exactly one transfer for the foreground progress strip; never delete saved metadata. */
    static synchronized Entry indicatorEntry(Context context, long id) {
        Entry base = entry(context, id);
        if (base == null || id < 0L) return base;
        DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        if (manager == null) throw new IllegalStateException("Download service unavailable");
        try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
            if (!DownloadDestination.complete(cursor)) throw new IllegalStateException("Download query unavailable");
            if (cursor.getCount() == 0) return null;
            int statusColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS);
            if (cursor.getCount() != 1 || !cursor.moveToFirst() || cursor.isNull(statusColumn)
                    || cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)) != id)
                throw new IllegalStateException("Unexpected download query result");
            return base.withState(
                    cursor.getInt(statusColumn),
                    longValue(cursor, cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR), 0L),
                    longValue(cursor, cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES), -1L),
                    stringValue(cursor, cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)),
                    value(cursor, cursor.getColumnIndex(DownloadManager.COLUMN_REASON), 0));
        }
    }

    /** Keep an explicit cancellation alive if its Activity pauses or is recreated. */
    static void cancelFromIndicatorAsync(Context context, long id, long token, Runnable complete) {
        Context app = context.getApplicationContext();
        RESOLVER.execute(() -> {
            try {
                cancelFromIndicator(app, id, token);
            } finally {
                complete.run();
            }
        });
    }

    /** Recheck the displayed transfer immediately before cancellation. */
    private static void cancelFromIndicator(Context context, long id, long token) {
        try {
            Entry current;
            synchronized (VideoDownloadStore.class) {
                if (!DownloadIndicatorState.current(id, token)) return;
                current = indicatorEntry(context, id);
                if (current == null || !DownloadIndicatorState.active(id, current.status)
                        || RESTARTING.contains(id) || REMOVING.contains(id)) return;
                if (id >= 0L) {
                    DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
                    if (manager != null && manager.remove(id) > 0) removeMetadata(context, id);
                    else toast(context, "Couldn't cancel this download.");
                    return;
                }
                // A dock poll may retire the token as soon as the writer reports PAUSED.
                // Reserve this transfer before signalling it so cleanup survives that poll.
                if (!REMOVING.add(id)) return;
            }
            removeCustomDestination(context, current);
        } catch (Exception unavailable) {
            toast(context, "Couldn't cancel this download. Check Downloads in Library.");
        }
    }

    static synchronized List<Entry> entries(Context context) {
        if (context == null) return Collections.emptyList();
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> rawIds = prefs.getStringSet(KEY_IDS, Collections.emptySet());
        if (rawIds == null || rawIds.isEmpty()) return Collections.emptyList();

        ArrayList<Long> ids = new ArrayList<>();
        ArrayList<Entry> custom = new ArrayList<>();
        HashMap<Long, Entry> metadata = new HashMap<>();
        for (String rawId : new HashSet<>(rawIds)) {
            try {
                long id = Long.parseLong(rawId);
                Entry entry = metadata(prefs.getString(KEY_PREFIX + id, ""));
                if (entry != null) {
                    metadata.put(id, entry);
                    if (id < 0L) custom.add(entry);
                    else ids.add(id);
                }
            } catch (Exception ignored) {
            }
        }
        if (ids.isEmpty()) {
            custom.sort(Comparator.comparingLong((Entry item) -> item.createdAt).reversed());
            return custom;
        }

        long[] filter = new long[ids.size()];
        for (int i = 0; i < ids.size(); i++) filter[i] = ids.get(i);
        DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        if (manager == null) return new ArrayList<>(metadata.values());

        ArrayList<Entry> result = new ArrayList<>(custom);
        HashSet<Long> found = new HashSet<>();
        boolean complete = false;
        try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(filter))) {
            if (cursor != null) {
                int idColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID);
                int statusColumn = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                int downloadedColumn = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
                int totalColumn = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
                int localColumn = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI);
                int reasonColumn = cursor.getColumnIndex(DownloadManager.COLUMN_REASON);
                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idColumn);
                    Entry base = metadata.get(id);
                    if (base == null || id < 0L || found.contains(id)) break;
                    result.add(base.withState(
                            value(cursor, statusColumn, DownloadManager.STATUS_PENDING),
                            longValue(cursor, downloadedColumn, 0L),
                            longValue(cursor, totalColumn, -1L),
                            stringValue(cursor, localColumn),
                            value(cursor, reasonColumn, 0)
                    ));
                    found.add(id);
                }
                complete = found.size() == cursor.getCount() && DownloadDestination.complete(cursor);
            }
        } catch (RuntimeException unavailable) {
            complete = false;
        }

        // Preserve unread rows for duplicate detection if the provider failed
        // mid-row, returned a partial history or could not answer at all.
        for (Long id : ids) {
            if (found.contains(id)) continue;
            if (complete) removeMetadata(context, id);
            else result.add(metadata.get(id));
        }
        result.sort(Comparator.comparingLong((Entry item) -> item.createdAt).reversed());
        return result;
    }

    /** Worker only. Drop stale metadata without ever deleting or opening a replacement file. */
    static boolean reconcileCompleted(Context context, Entry observed) {
        if (observed.status != DownloadManager.STATUS_SUCCESSFUL || observed.localUri.isEmpty()
                || REMOVING.contains(observed.id) || RESTARTING.contains(observed.id)) return false;
        if (!DownloadDestination.definitelyMissing(context, observed.destinationTree,
                Uri.parse(observed.localUri))) return false;
        return !Thread.currentThread().isInterrupted() && forgetCompleted(context, observed);
    }

    static void forgetCompletedAsync(Context context, Entry observed) {
        Context app = context.getApplicationContext();
        RESOLVER.execute(() -> {
            if (!forgetCompleted(app, observed) && entry(app, observed.id) != null)
                toast(app, "Couldn't remove this entry. Check Downloads and try again.");
        });
    }

    private static boolean sameTransfer(Entry current, Entry observed) {
        return current != null && current.id == observed.id && current.createdAt == observed.createdAt
                && current.pageUrl.equals(observed.pageUrl) && current.mediaUrl.equals(observed.mediaUrl)
                && current.destinationTree.equals(observed.destinationTree);
    }

    /** Worker only. DownloadManager can rename a completed file while its old path is being checked. */
    static synchronized boolean forgetCompleted(Context context, Entry observed) {
        if (observed.status != DownloadManager.STATUS_SUCCESSFUL || REMOVING.contains(observed.id)
                || RESTARTING.contains(observed.id)) return false;
        Entry current;
        try {
            current = indicatorEntry(context, observed.id);
        } catch (RuntimeException unavailable) {
            return false;
        }
        if (!sameTransfer(current, observed) || current.status != DownloadManager.STATUS_SUCCESSFUL
                || !current.localUri.equals(observed.localUri)
                || (current.id < 0L && AcceleratedDownloadService.isActive(current.id))) return false;
        removeMetadata(context, current.id);
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.DOWNLOAD,
                ZeroChillDiagnostics.Event.DOWNLOAD_RECORD_REMOVED, 1);
        return true;
    }

    static void open(android.app.Activity activity, Entry entry) {
        if (activity == null || entry == null) return;
        if (entry.status != DownloadManager.STATUS_SUCCESSFUL) {
            toast(activity, statusText(entry));
            return;
        }
        if (!DownloadDestination.hasGrant(activity, entry.destinationTree)) {
            toast(activity, "Download folder access is unavailable. Select the original folder again in Settings.");
            return;
        }
        DownloadManager manager = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
        Uri uri = entry.id < 0L || manager == null ? null : manager.getUriForDownloadedFile(entry.id);
        if (uri == null && !entry.localUri.isEmpty()) uri = Uri.parse(entry.localUri);
        if (uri == null) {
            toast(activity, "The downloaded file is no longer available.");
            return;
        }
        NativeContentItem content = entry.content == null
                ? OnlyFapVideoMetadata.basic(entry.title, entry.pageUrl, entry.imageUrl) : entry.content;
        LibraryPlayback.Route route = LibraryPlayback.route(content);
        Intent player = new Intent(activity, VideoDetailActivity.class);
        player.putExtra(PlayerActivity.EXTRA_MEDIA_URL, uri.toString());
        player.putExtra(PlayerActivity.EXTRA_PAGE_URL, entry.pageUrl);
        player.putExtra(PlayerActivity.EXTRA_TITLE, entry.title);
        player.putExtra(VideoDetailActivity.EXTRA_POSTER_URL, entry.imageUrl);
        player.putExtra(VideoDetailActivity.EXTRA_SHOWS_ORIGIN, route == LibraryPlayback.Route.SHOWS);
        if (route != LibraryPlayback.Route.SHOWS && !OnlyFapVideoMetadata.applies(content)) {
            player.putExtra(VideoDetailActivity.EXTRA_SUPPRESS_RELATED, true);
        }
        OnlyFapVideoMetadata.put(player, entry.content);
        player.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        activity.startActivity(player);
    }

    /** A cancellation dialog must not turn into permission to delete a completed file. */
    static void remove(Context context, Entry observed) {
        if (context == null || observed == null) return;
        Context app = context.getApplicationContext();
        RESOLVER.execute(() -> removeConfirmed(app, observed));
    }

    static void removeConfirmed(Context app, Entry observed) {
        Entry current;
        synchronized (VideoDownloadStore.class) {
            if (REMOVING.contains(observed.id)) return;
            try {
                current = indicatorEntry(app, observed.id);
            } catch (RuntimeException unavailable) {
                toast(app, "Couldn't check this download. Try again.");
                return;
            }
            if (current == null) return;
            if (!sameRemovalTarget(current, observed)) {
                toast(app, "This download changed. Check Downloads before removing it.");
                return;
            }
            if (current.id >= 0L) {
                removeNow(app, current);
                return;
            }
            if (!REMOVING.add(current.id)) return;
        }
        removeCustomDestination(app, current);
    }

    private static boolean sameRemovalTarget(Entry current, Entry observed) {
        if (!sameTransfer(current, observed)) return false;
        if (observed.status != DownloadManager.STATUS_SUCCESSFUL)
            return current.status != DownloadManager.STATUS_SUCCESSFUL;
        return current.status == DownloadManager.STATUS_SUCCESSFUL && current.localUri.equals(observed.localUri);
    }

    /** Caller holds the store lock. Only system downloads or stopped, failed default transfers. */
    private static boolean removeNow(Context context, Entry entry) {
        boolean removed;
        try {
            if (entry.id < 0L) {
                if (!entry.destinationTree.isEmpty() || AcceleratedDownloadService.isActive(entry.id)) return false;
                removed = entry.localUri.isEmpty()
                        || DownloadDestination.deleteIfPresent(context, "", Uri.parse(entry.localUri));
                if (removed && Build.VERSION.SDK_INT >= 29) AcceleratedDownloadService.cancel(context, entry.id);
            } else {
                DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
                removed = manager != null && manager.remove(entry.id) > 0;
            }
        } catch (RuntimeException unavailable) {
            removed = false;
        }
        if (removed) removeMetadata(context, entry.id);
        else toast(context, "Couldn't remove this download. Try again.");
        return removed;
    }

    /** Worker only. Caller reserved this ID under the store lock. */
    private static void removeCustomDestination(Context context, Entry observed) {
        long id = observed.id;
        try {
            // A writer must keep staged parts until we know whether the destination
            // can be removed. Folder access may have changed during the transfer.
            if (AcceleratedDownloadService.isActive(id)) AcceleratedDownloadService.pause(context, id);
            long until = android.os.SystemClock.elapsedRealtime() + 5000L;
            while (AcceleratedDownloadService.isActive(id)
                    && android.os.SystemClock.elapsedRealtime() < until) {
                Thread.sleep(100L);
            }
            if (AcceleratedDownloadService.isActive(id)) {
                toast(context, "Finishing download cancellation. Try Remove again.");
                return;
            }
            Entry current = entry(context, id);
            if (current == null) return;
            if (!sameRemovalTarget(current, observed)) {
                toast(context, "This download changed. Check Downloads before removing it.");
                return;
            }
            if (!current.localUri.isEmpty()
                    && !DownloadDestination.deleteIfPresent(context, current.destinationTree, Uri.parse(current.localUri))) {
                toast(context, "Couldn't delete the file. Check access to its original download folder.");
                return;
            }
            AcceleratedDownloadService.cancel(context, id);
            synchronized (VideoDownloadStore.class) { removeMetadata(context, id); }
        } catch (Exception unavailable) {
            toast(context, "Couldn't remove this download. Try again.");
        } finally {
            REMOVING.remove(id);
            // A cancelled start may never reach the writer. If folder access
            // prevented removal, leave its retained checkpoint resumable.
            if (observed.status == DownloadManager.STATUS_PENDING) pauseInterruptedStart(context, id);
        }
    }

    static synchronized void pause(Context context, Entry entry) {
        if (entry == null || entry.id >= 0L || REMOVING.contains(entry.id)) return;
        entry = entry(context, entry.id);
        if (entry == null || (entry.status != DownloadManager.STATUS_RUNNING
                && entry.status != DownloadManager.STATUS_PENDING)) return;
        AcceleratedDownloadService.pause(context, entry.id);
        updateCustom(context, entry.id, DownloadManager.STATUS_PAUSED,
                entry.downloadedBytes, entry.totalBytes, entry.localUri, 2);
    }

    static void interruptedStart(Context context, long id) {
        if (id >= 0L) return;
        Context app = context.getApplicationContext();
        RESOLVER.execute(() -> pauseInterruptedStart(app, id));
    }

    static synchronized void pauseInterruptedStart(Context context, long id) {
        // A later attempt may own this ID by the time the resolver runs.
        if (id >= 0L || REMOVING.contains(id) || AcceleratedDownloadService.isActive(id)) return;
        Entry current = entry(context, id);
        if (current == null || current.status != DownloadManager.STATUS_PENDING) return;
        updateCustom(context, id, DownloadManager.STATUS_PAUSED,
                current.downloadedBytes, current.totalBytes, current.localUri, 3);
    }

    static synchronized void recoverInterrupted(Context context) {
        for (Entry entry : entries(context)) {
            if (entry.id < 0 && (entry.status == DownloadManager.STATUS_RUNNING || entry.status == DownloadManager.STATUS_PENDING)
                    && !AcceleratedDownloadService.isActive(entry.id) && !RESTARTING.contains(entry.id)) {
                updateCustom(context, entry.id, DownloadManager.STATUS_PAUSED,
                        entry.downloadedBytes, entry.totalBytes, entry.localUri, 3);
            }
        }
    }

    // Pawchive's saved identity is not a playable URL. Retain the verified delivery
    // route from older download rows and use the item-aware resolver for its metadata.
    static CrazyShitRepository.StreamInfo resolveRetry(Context context, Entry entry) throws java.io.IOException {
        if (entry == null || entry.pageUrl.isEmpty()) return null;
        if (!PawchiveRepository.isDirectMedia(entry.pageUrl))
            return PlayableSourceRouter.resolve(context, entry.pageUrl);
        NativeContentItem item = entry.content != null && entry.pageUrl.equals(entry.content.url)
                ? entry.content : OnlyFapVideoMetadata.basic(entry.title, entry.pageUrl, entry.imageUrl);
        if (PawchiveRepository.original(item).isEmpty()
                && PawchiveRepository.isDeliveryFor(entry.pageUrl, entry.mediaUrl))
            item = item.withSourceMedia(entry.mediaUrl, item.sourcePageUrl);
        return PlayableSourceRouter.resolve(context, item);
    }

    static void retry(Context context, Entry entry) {
        if (entry == null) return;
        Context app = context.getApplicationContext();
        if (REMOVING.contains(entry.id)) return;
        if (entry.id < 0 && AcceleratedDownloadService.isActive(entry.id)) {
            toast(app, "Finishing the pause. Try Resume in a moment."); return;
        }
        if (!RESTARTING.add(entry.id)) return;
        ZeroChillToast.downloadPreparing(app, "Refreshing download link…");
        RESOLVER.execute(() -> {
            try {
                if (!DownloadDestination.hasGrant(app, entry.destinationTree)) {
                    toast(app, "Download folder access is unavailable. Select the original folder again in Settings.");
                    return;
                }
                boolean pawchive = PawchiveRepository.isDirectMedia(entry.pageUrl);
                boolean legacyParts = pawchive && entry.id < 0L && entry.destinationTree.isEmpty()
                        && (entry.downloadedBytes > 0L || !entry.localUri.isEmpty()
                        || AcceleratedDownloadService.hasPartialDownload(app, entry.id));
                CrazyShitRepository.StreamInfo stream = null;
                try { if (!legacyParts) stream = resolveRetry(app, entry); }
                catch (Exception ignored) { }
                String media = stream == null ? "" : safe(stream.mediaUrl);
                String agent = pawchive ? PawchiveMediaRequests.USER_AGENT : defaultUserAgent(app);
                String cookies = pawchive || media.isEmpty() ? "" : cookiesFor(media, entry.pageUrl);
                // Resolution may outlive a removal or a transfer finishing. Commit
                // the checked restart under the same lock as new enqueues and removals.
                synchronized (VideoDownloadStore.class) {
                    Entry current;
                    try {
                        current = indicatorEntry(app, entry.id);
                    } catch (RuntimeException unavailable) {
                        toast(app, "Couldn't restart the download. Try again.");
                        return;
                    }
                    if (!canRestart(current, entry)) return;
                    if (pawchive && current.id < 0L && current.destinationTree.isEmpty()
                            && (legacyParts || current.downloadedBytes > 0L || !current.localUri.isEmpty())) {
                        toast(app, "This older download cannot be resumed. Your saved progress is still available.");
                        return;
                    }
                    if (media.isEmpty()) {
                        toast(app, "Couldn't refresh this link. Your saved progress is still available."); return;
                    }
                    String lower = media.toLowerCase(Locale.US);
                    if ((!lower.startsWith("https://") && !lower.startsWith("http://"))
                            || lower.contains(".m3u8") || lower.contains(".mpd")) {
                        toast(app, "This source doesn't provide a downloadable video file."); return;
                    }
                    if (current.destinationTree.isEmpty() && (pawchive || entry.id >= 0L || Build.VERSION.SDK_INT < 29)) {
                        if (!removeNow(app, current)) return;
                        enqueue(app, entry.title, entry.pageUrl, entry.imageUrl, media, agent, cookies,
                                stream.requestReferer, entry.content, current.destinationTree);
                    } else {
                        try {
                            saveMetadata(app, new Entry(entry.id, entry.title, entry.pageUrl, entry.imageUrl, media,
                                    mimeType(media), entry.createdAt, DownloadManager.STATUS_PENDING,
                                    current.downloadedBytes, current.totalBytes, current.localUri, 0, current.content, current.destinationTree));
                            AcceleratedDownloadService.start(app, entry.id, entry.title,
                                    fileName(entry.title, entry.pageUrl, mimeType(media)), media, mimeType(media),
                                    requestHeaders(media, stream.requestReferer, agent, cookies));
                        } catch (Exception error) {
                            updateCustom(app, entry.id, DownloadManager.STATUS_PAUSED,
                                    current.downloadedBytes, current.totalBytes, current.localUri, 3);
                            toast(app, "Couldn't restart the download. Try again.");
                            return;
                        }
                        DownloadIndicatorState.accepted(entry.id);
                        ZeroChillToast.downloadAccepted(app, "Download resumed.");
                    }
                }
            } finally { RESTARTING.remove(entry.id); }
        });
    }

    private static boolean canRestart(Entry current, Entry observed) {
        return sameTransfer(current, observed) && current.status == observed.status
                && (current.status == DownloadManager.STATUS_FAILED
                    || (current.id < 0L && current.status == DownloadManager.STATUS_PAUSED))
                && current.localUri.equals(observed.localUri) && !REMOVING.contains(current.id)
                && (current.id >= 0L || !AcceleratedDownloadService.isActive(current.id));
    }

    static String statusText(Entry entry) {
        if (entry == null) return "Unavailable";
        switch (entry.status) {
            case DownloadManager.STATUS_RUNNING:
                if (entry.totalBytes > 0L) {
                    return "Downloading  " + Math.round(entry.downloadedBytes * 100f / entry.totalBytes) + "%";
                }
                return "Downloading";
            case DownloadManager.STATUS_PAUSED:
                return entry.id < 0L ? (AcceleratedDownloadService.isActive(entry.id) ? "Pausing…"
                        : entry.reason == 3 ? "Interrupted · Tap Resume" : "Paused · Tap Resume") : "Paused by Android";
            case DownloadManager.STATUS_SUCCESSFUL:
                return "Ready offline";
            case DownloadManager.STATUS_FAILED:
                return !entry.destinationTree.isEmpty() && entry.reason == DownloadDestination.FOLDER_UNAVAILABLE
                        ? "Download folder unavailable · Check Settings"
                        : "Download failed · Progress kept for retry";
            case DownloadManager.STATUS_PENDING:
            default:
                return "Waiting to download";
        }
    }

    private static Entry findExisting(Context context, String pageUrl, String mediaUrl) {
        for (Entry entry : entries(context)) {
            if (!pageUrl.isEmpty() && pageUrl.equals(entry.pageUrl)) return entry;
            if (!mediaUrl.isEmpty() && mediaUrl.equals(entry.mediaUrl)) return entry;
        }
        return null;
    }

    private static void saveMetadata(Context context, Entry entry) throws Exception {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> storedIds = prefs.getStringSet(KEY_IDS, Collections.emptySet());
        HashSet<String> ids = storedIds == null
                ? new HashSet<>()
                : new HashSet<>(storedIds);
        ids.add(Long.toString(entry.id));
        JSONObject json = new JSONObject();
        json.put("id", entry.id);
        json.put("title", entry.title);
        json.put("page", entry.pageUrl);
        json.put("image", entry.imageUrl);
        json.put("media", entry.mediaUrl);
        json.put("mime", entry.mimeType);
        json.put("created", entry.createdAt);
        json.put("status", entry.status);
        json.put("downloaded", entry.downloadedBytes);
        json.put("total", entry.totalBytes);
        json.put("local", entry.localUri);
        json.put("reason", entry.reason);
        json.put("destinationTree", entry.destinationTree);
        if (entry.content != null) json.put("content", ContentItemCodec.encode(entry.content));
        prefs.edit()
                .putStringSet(KEY_IDS, ids)
                .putString(KEY_PREFIX + entry.id, json.toString())
                .apply();
    }

    private static Entry metadata(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            JSONObject json = new JSONObject(raw);
            return new Entry(
                    json.getLong("id"),
                    json.optString("title", "Video"),
                    json.optString("page", ""),
                    json.optString("image", ""),
                    json.optString("media", ""),
                    json.optString("mime", "video/mp4"),
                    json.optLong("created", 0L),
                    json.optInt("status", DownloadManager.STATUS_PENDING),
                    json.optLong("downloaded", 0L),
                    json.optLong("total", -1L),
                    json.optString("local", ""),
                    json.optInt("reason", 0),
                    OnlyFapVideoMetadata.decode(json.optJSONObject("content"), json.optString("page", "")),
                     json.optString("destinationTree", "")
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    static List<NativeContentItem> savedContent(Context context) {
        return savedContent(context, false);
    }

    // Inspect legacy "page"/"media" pairs without putting signed delivery URLs into a saved item or backup.
    static List<NativeContentItem> collectionEvidence(Context context) {
        return savedContent(context, true);
    }

    private static List<NativeContentItem> savedContent(Context context, boolean includeLegacy) {
        List<NativeContentItem> out = new ArrayList<>();
        for (Map.Entry<String, ?> row : context.getSharedPreferences(PREFS, 0).getAll().entrySet()) {
            if (!row.getKey().startsWith(KEY_PREFIX) || !(row.getValue() instanceof String)) continue;
            Entry item = metadata((String) row.getValue());
            if (item == null) continue;
            NativeContentItem content = item.content;
            if (includeLegacy && !item.pageUrl.isEmpty()) {
                if (content == null) content = OnlyFapVideoMetadata.basic(item.title, item.pageUrl, item.imageUrl);
                if (content.sourceMediaUrl.isEmpty() && !item.mediaUrl.isEmpty())
                    content = content.withSourceMedia(item.mediaUrl, content.sourcePageUrl);
            }
            if (content != null) out.add(content);
        }
        return out;
    }

    static synchronized void enrich(Context context, NativeContentItem content) {
        for (Map.Entry<String, ?> row : context.getSharedPreferences(PREFS, 0).getAll().entrySet()) {
            if (!row.getKey().startsWith(KEY_PREFIX) || !(row.getValue() instanceof String)) continue;
            Entry entry = metadata((String) row.getValue());
            if (entry == null || !entry.pageUrl.equals(content.url)) continue;
            try {
                saveMetadata(context, new Entry(entry.id, entry.title, entry.pageUrl, entry.imageUrl,
                        entry.mediaUrl, entry.mimeType, entry.createdAt, entry.status,
                        entry.downloadedBytes, entry.totalBytes, entry.localUri, entry.reason,
                        OnlyFapVideoMetadata.merge(content, entry.content), entry.destinationTree));
            } catch (Exception ignored) { }
        }
    }

    private static void removeMetadata(Context context, long id) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> storedIds = prefs.getStringSet(KEY_IDS, Collections.emptySet());
        HashSet<String> ids = storedIds == null
                ? new HashSet<>()
                : new HashSet<>(storedIds);
        ids.remove(Long.toString(id));
        prefs.edit().putStringSet(KEY_IDS, ids).remove(KEY_PREFIX + id).apply();
    }

    private static void addHeader(DownloadManager.Request request, String name, String value) {
        String cleanName = safe(name).replace("\r", "").replace("\n", "").trim();
        String clean = safe(value).replace("\r", "").replace("\n", "");
        if (!cleanName.isEmpty() && !clean.isEmpty()) request.addRequestHeader(cleanName, clean);
    }

    private static Map<String, String> requestHeaders(
            String mediaUrl,
            String pageUrl,
            String userAgent,
            String cookies
    ) {
        LinkedHashMap<String, String> headers = new LinkedHashMap<>(
                ShitShowPlayableResolver.playbackHeaders(mediaUrl)
        );
        putHeaderIfMissing(headers, "User-Agent", userAgent);
        putHeaderIfMissing(headers, "Cookie", cookies);
        putHeaderIfMissing(headers, "Referer", pageUrl);
        try {
            Uri page = Uri.parse(pageUrl);
            if (page.getScheme() != null && page.getHost() != null) {
                putHeaderIfMissing(
                        headers,
                        "Origin",
                        page.getScheme() + "://" + page.getHost()
                );
            }
        } catch (Exception ignored) {
        }
        return headers;
    }

    private static void putHeaderIfMissing(Map<String, String> headers, String name, String value) {
        for (String existing : headers.keySet()) {
            if (name.equalsIgnoreCase(safe(existing))) return;
        }
        String clean = safe(value).replace("\r", "").replace("\n", "");
        if (!clean.isEmpty()) headers.put(name, clean);
    }

    private static long nextCustomId() {
        long base = System.currentTimeMillis() * 1_000L;
        return -(base + CUSTOM_ID_SEQUENCE.incrementAndGet() % 1_000);
    }

    static synchronized Entry entry(Context context, long id) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return metadata(prefs.getString(KEY_PREFIX + id, ""));
    }

    static synchronized void updateCustom(
            Context context,
            long id,
            int status,
            long downloaded,
            long total,
            String localUri,
            int reason
    ) {
        Entry current = entry(context, id);
        if (current == null) return;
        try {
            saveMetadata(context, current.withState(status, downloaded, total, localUri, reason));
            if (status == DownloadManager.STATUS_SUCCESSFUL || status == DownloadManager.STATUS_FAILED)
                ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.DOWNLOAD, ZeroChillDiagnostics.Event.DOWNLOAD_STATE, status);
        } catch (Exception ignored) {
        }
    }

    private static String cookiesFor(String mediaUrl, String pageUrl) {
        try {
            String cookies = CookieManager.getInstance().getCookie(mediaUrl);
            if ((cookies == null || cookies.isEmpty()) && pageUrl != null) {
                cookies = CookieManager.getInstance().getCookie(pageUrl);
            }
            return safe(cookies);
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String defaultUserAgent(Context context) {
        try {
            return WebSettings.getDefaultUserAgent(context);
        } catch (Exception ignored) {
            return "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/139 Mobile Safari/537.36";
        }
    }

    private static String mimeType(String url) {
        String lower = safe(url).toLowerCase(Locale.US);
        if (lower.contains(".webm")) return "video/webm";
        if (lower.contains(".m4v")) return "video/x-m4v";
        return "video/mp4";
    }

    private static String fileName(String title, String identity, String mime) {
        String clean = safe(title)
                .replaceAll("[^A-Za-z0-9._ -]+", "")
                .replaceAll("\\s+", " ")
                .trim();
        if (clean.isEmpty()) clean = "ZeroChill video";
        if (clean.length() > 70) clean = clean.substring(0, 70).trim();
        String extension = "video/webm".equals(mime) ? ".webm"
                : "video/x-m4v".equals(mime) ? ".m4v" : ".mp4";
        return clean + "-" + Integer.toHexString(safe(identity).hashCode()) + extension;
    }

    private static String cleanTitle(String preferred, String fallback) {
        String title = safe(preferred).trim();
        if (title.isEmpty()) title = safe(fallback).trim();
        return title.isEmpty() ? "Video" : title;
    }

    private static int value(Cursor cursor, int column, int fallback) {
        return column < 0 || cursor.isNull(column) ? fallback : cursor.getInt(column);
    }

    private static long longValue(Cursor cursor, int column, long fallback) {
        return column < 0 || cursor.isNull(column) ? fallback : cursor.getLong(column);
    }

    private static String stringValue(Cursor cursor, int column) {
        return column < 0 || cursor.isNull(column) ? "" : safe(cursor.getString(column));
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static void toast(Context context, String message) {
        MAIN.post(() -> ZeroChillToast.makeText(context, message, ZeroChillToast.LENGTH_SHORT).show());
    }

    static final class Entry {
        final long id;
        final String title;
        final String pageUrl;
        final String imageUrl;
        final String mediaUrl;
        final String mimeType;
        final long createdAt;
        final int status;
        final long downloadedBytes;
        final long totalBytes;
        final String localUri;
        final int reason;
        final NativeContentItem content;
        final String destinationTree;

        Entry(
                long id,
                String title,
                String pageUrl,
                String imageUrl,
                String mediaUrl,
                String mimeType,
                long createdAt,
                int status,
                long downloadedBytes,
                long totalBytes,
                String localUri,
                int reason
        ) {
            this(id, title, pageUrl, imageUrl, mediaUrl, mimeType, createdAt, status, downloadedBytes,
                    totalBytes, localUri, reason, null);
        }

        Entry(long id, String title, String pageUrl, String imageUrl, String mediaUrl, String mimeType,
              long createdAt, int status, long downloadedBytes, long totalBytes, String localUri,
              int reason, NativeContentItem content) {
            this(id, title, pageUrl, imageUrl, mediaUrl, mimeType, createdAt, status, downloadedBytes,
                    totalBytes, localUri, reason, content, "");
        }

        Entry(long id, String title, String pageUrl, String imageUrl, String mediaUrl, String mimeType,
              long createdAt, int status, long downloadedBytes, long totalBytes, String localUri,
              int reason, NativeContentItem content, String destinationTree) {
            this.content = content;
            this.destinationTree = safe(destinationTree);
            this.id = id;
            this.title = safe(title);
            this.pageUrl = safe(pageUrl);
            this.imageUrl = safe(imageUrl);
            this.mediaUrl = safe(mediaUrl);
            this.mimeType = safe(mimeType);
            this.createdAt = createdAt;
            this.status = status;
            this.downloadedBytes = downloadedBytes;
            this.totalBytes = totalBytes;
            this.localUri = safe(localUri);
            this.reason = reason;
        }

        Entry withState(int status, long downloaded, long total, String localUri, int reason) {
            return new Entry(
                    id, title, pageUrl, imageUrl, mediaUrl, mimeType, createdAt,
                    status, downloaded, total, localUri, reason, content, destinationTree
            );
        }
    }
}
