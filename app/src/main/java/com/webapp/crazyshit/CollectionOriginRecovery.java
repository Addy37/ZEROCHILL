package com.webapp.crazyshit;

import static com.webapp.crazyshit.ZeroChillDiagnostics.Event.*;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** A render reads local evidence for visible items. Only an open menu can request a provider page. */
final class CollectionOriginRecovery {
    private static final ThreadPoolExecutor LOCAL = worker("collection-origin-local", 20);
    private static final ThreadPoolExecutor INDEX = worker("collection-gallery-index", 2);
    private static final ThreadPoolExecutor REMOTE = worker("collection-origin-provider", 3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // Main-thread only. Coalesce repeated menu opens even across collection renders.
    private static final Map<String, List<Consumer<CollectionOrigin.Result>>> REQUESTS = new HashMap<>();
    private static final int RESOLVER_VERSION = 3;
    private static final long NO_MATCH_RETRY = TimeUnit.HOURS.toMillis(12);
    private static final long FAILURE_RETRY = TimeUnit.MINUTES.toMillis(30);
    private static final long MAX_AGE = TimeUnit.DAYS.toMillis(90);
    private static final int CACHE_SLOTS = 8192;

    private final Context app;
    private final String owner;
    private final SharedPreferences preferences;
    private final Map<FavoriteStore.Item, CollectionOrigin.Result> results = new LinkedHashMap<>();
    private CollectionOriginLibrary knownMedia;
    private volatile GalleryOriginIndex galleries;
    private volatile List<FavoriteStore.Item> collection;
    private Runnable indexReady;
    private boolean indexing;
    private volatile boolean closed;
    private Map<String, String> albumTitles;
    private Map<String, String> creatorNames;
    private Map<String, CreatorGallerySpec> galleryKeys;
    private Map<String, List<CreatorGallerySpec>> catalogGalleries;

    CollectionOriginRecovery(Context context) {
        app = context.getApplicationContext();
        owner = ZeroChillSessionStore.currentUserId(app);
        preferences = MediaCollectionStore.originCache(app);
    }

    void bind(List<FavoriteStore.Item> items, Runnable onIndexed) {
        collection = items;
        indexReady = onIndexed;
    }

    void close() {
        closed = true;
        collection = null;
        indexReady = null;
    }

    private static boolean eligible(FavoriteStore.Item item) {
        if (item.content != null && item.content.isSeries()) return false;
        return switch (CollectionOrigin.provider(item)) {
            case WIKIFEET -> false;
            case CRAZYSHIT, KAOTIC, EFUKT, SHITSHOW -> !item.galleryKey.isBlank();
            default -> true;
        };
    }

    // Wait for a visible gap, then read gallery metadata once for this collection, off the menu queue.
    private void startIndex(FavoriteStore.Item item, CollectionOrigin.Result result) {
        if (closed || collection == null || indexing || galleries != null || !eligible(item)
                || !needsGallery(item, result)) return;
        List<FavoriteStore.Item> batch = collection;
        indexing = true;
        try {
            INDEX.execute(() -> {
                GalleryOriginIndex index = new GalleryOriginIndex(app);
                try {
                    List<String> urls = new ArrayList<>();
                    for (FavoriteStore.Item candidate : batch) {
                        if (closed) return;
                        if (eligible(candidate)) urls.add(candidate.url);
                    }
                    if (isCurrentOwner()) index.scan(urls, () -> !isCurrentOwner());
                } catch (RuntimeException unavailable) {
                    index = new GalleryOriginIndex(app);
                    log(item, COLLECTION_ORIGIN_LOCAL_FAILURE, 1);
                }
                GalleryOriginIndex complete = index;
                MAIN.post(() -> {
                    indexing = false;
                    if (closed || !isCurrentOwner()) return;
                    galleries = complete;
                    if (indexReady != null) indexReady.run();
                });
            });
        } catch (RejectedExecutionException busy) { indexing = false; }
    }

    private static boolean needsGallery(FavoriteStore.Item item, CollectionOrigin.Result result) {
        return !result.standalone() && !result.ambiguous() && (!result.creator().present()
                || !result.album().present() && CollectionOrigin.provider(item) == CollectionOrigin.Provider.BUNKR);
    }

    boolean checkingGallery(FavoriteStore.Item item) {
        return indexing && eligible(item) && needsGallery(item, current(item));
    }

    CollectionOrigin.Result current(FavoriteStore.Item item) {
        CollectionOrigin.Result cached = isCurrentOwner() ? results.get(item) : null;
        return cached == null ? CollectionOrigin.saved(item) : cached;
    }

    boolean visible(FavoriteStore.Item item, Consumer<CollectionOrigin.Result> callback) {
        CollectionOrigin.Result existing = results.get(item);
        if (existing != null && (galleries == null || !eligible(item) || !needsGallery(item, existing))) {
            callback.accept(existing);
            return true;
        }
        // Never queue a retired source, and avoid work for a known standalone post.
        CollectionOrigin.Result base = CollectionOrigin.saved(item);
        if (base.standalone() || CollectionOrigin.provider(item) == CollectionOrigin.Provider.WIKIFEET) {
            callback.accept(base);
            return true;
        }
        try {
            LOCAL.execute(() -> {
                CollectionOrigin.Result result = local(item, base, key(item), false).result();
                MAIN.post(() -> {
                    if (isCurrentOwner()) startIndex(item, result);
                    callback.accept(isCurrentOwner() ? remember(item, result) : base);
                });
            });
            return true;
        } catch (RejectedExecutionException busy) { return false; }
    }

    void requested(FavoriteStore.Item item, Consumer<CollectionOrigin.Result> callback) {
        startIndex(item, current(item));
        String key = key(item);
        List<Consumer<CollectionOrigin.Result>> waiters = REQUESTS.get(key);
        Consumer<CollectionOrigin.Result> delivery = result -> {
            if (isCurrentOwner()) callback.accept(remember(item, result));
        };
        if (waiters != null) {
            // A second sheet supersedes the first for the same activity.
            if (waiters.size() < 8) waiters.add(delivery);
            else delivery.accept(current(item));
            return;
        }
        REQUESTS.put(key, new ArrayList<>(List.of(delivery)));
        requestLocal(item, key, delivery);
    }

    private void requestLocal(FavoriteStore.Item item, String key, Consumer<CollectionOrigin.Result> delivery) {
        GalleryOriginIndex atStart = galleries;
        try {
            LOCAL.execute(() -> {
                Local result = local(item, CollectionOrigin.saved(item), key, true);
                MAIN.post(() -> {
                    if (!isCurrentOwner()) finish(key, result.result);
                    else if (atStart != galleries) requestLocal(item, key, delivery);
                    // Recheck the open menu on publication. Avoid a redundant request while local proof is pending.
                    else if ((indexing && eligible(item)) || !needsProvider(item, result)) finish(key, result.result);
                    else {
                        if (result.result.creator().present() || result.result.album().present())
                            delivery.accept(result.result);
                        resolveProvider(item, key, result.result);
                    }
                });
            });
        } catch (RejectedExecutionException busy) { finish(key, current(item)); }
    }

    private record Local(CollectionOrigin.Result result, long retryAt) { }

    private Local local(FavoriteStore.Item item, CollectionOrigin.Result saved, String key, boolean requested) {
        long start = SystemClock.elapsedRealtime();
        log(item, COLLECTION_ORIGIN_ATTEMPT, 0);
        Local cached = read(key);
        CollectionOrigin.Result result = saved;
        try {
            if (!isCurrentOwner() || CollectionOrigin.provider(item) == CollectionOrigin.Provider.WIKIFEET
                    || WikiFeetRepository.isRetiredItem(item.content)) return new Local(saved, Long.MAX_VALUE);
            if (cached != null && !saved.ambiguous()) {
                log(item, COLLECTION_ORIGIN_CACHE_HIT, 0);
                result = result.fill(cached.result);
            }
            if (!result.standalone() && (!result.creator().present() || !result.album().present())) {
                if (knownMedia == null) knownMedia = new CollectionOriginLibrary(app, owner);
                CollectionOrigin.Result learned = knownMedia.find(item.url);
                if (learned != null && !result.ambiguous()) {
                    CollectionOrigin.Result combined = result.fill(learned);
                    if (!result.equals(combined)) log(item, COLLECTION_ORIGIN_LIBRARY_MATCH, 1);
                    result = combined;
                }
            }
            if (!result.ambiguous() && !result.creator().present()
                    && CollectionOrigin.provider(item) == CollectionOrigin.Provider.FAPELLO) {
                String post = FapelloRepository.originPost(CollectionOrigin.content(item));
                if (!post.isEmpty()) {
                    String profile = FapelloRepository.creatorProfileFromAsset(
                            RenderedThumbnailResolver.cachedArtwork(app, item.url), post);
                    result = result.fill(new CollectionOrigin.Result(
                            new CollectionOrigin.Link(profile, ""), CollectionOrigin.Link.NONE, "", false, false));
                }
            }
            if (!result.ambiguous() && !result.creator().present() && !item.galleryKey.isBlank()) {
                CollectionOrigin.Link creator = savedGallery(item, requested
                        && (collection == null || item.galleryKey.startsWith("creator-gallery:")));
                result = result.fill(new CollectionOrigin.Result(creator, CollectionOrigin.Link.NONE, "", false, false));
            }
            if (!result.album().present() && CollectionOrigin.provider(item) == CollectionOrigin.Provider.BUNKR)
                result = result.fill(BunkrGallerySessionStore.knownCollectionOrigin(item.url));
            GalleryOriginIndex index = galleries;
            if (index != null && eligible(item) && needsGallery(item, result)) {
                CollectionOrigin.Result match = index.find(item.url);
                CreatorGallerySpec spec = match.creator().gallery();
                if (spec != null && !item.galleryKey.isBlank()
                        && !item.galleryKey.equals(spec.sessionKey) && !item.galleryKey.equals(spec.cacheKey)) {
                    // The same file may be listed in a different gallery than the one recorded on save.
                    match = new CollectionOrigin.Result(CollectionOrigin.Link.NONE, match.album(),
                            match.source(), match.ambiguous(), false);
                }
                CollectionOrigin.Result combined = result.fill(match);
                if (!combined.equals(result)) log(item, COLLECTION_ORIGIN_GALLERY_MATCH, 1);
                result = combined;
            }
            result = titles(result);
            if (!result.equals(saved) && (cached == null || !result.equals(cached.result)) && isCurrentOwner())
                write(key, result, cached == null ? 0 : cached.retryAt);
            return new Local(result, cached == null ? 0 : cached.retryAt);
        } catch (RuntimeException unavailable) {
            log(item, COLLECTION_ORIGIN_LOCAL_FAILURE, 2);
            return new Local(result, cached == null ? 0 : cached.retryAt);
        } finally {
            report(item, saved, result, start);
        }
    }

    private CollectionOrigin.Result titles(CollectionOrigin.Result result) {
        CollectionOrigin.Link album = result.album(), creator = result.creator();
        if (album.present() && album.title().isEmpty()) {
            if (albumTitles == null) {
                albumTitles = new HashMap<>();
                for (MediaCollectionStore.Group group : MediaCollectionStore.load(app))
                    for (FavoriteStore.Item reference : group.albums.values()) albumTitles.putIfAbsent(reference.url, reference.title);
            }
            album = new CollectionOrigin.Link(album.url(), albumTitles.getOrDefault(album.url(), ""));
        }
        if (creator.present() && creator.title().isEmpty()) {
            if (creatorNames == null) {
                creatorNames = new HashMap<>();
                for (NativeContentItem candidate : CreatorCatalog.all(app)) {
                    // Alias text by itself is not evidence. Use only the identical stored profile.
                    addCreatorName(candidate.url, candidate.title);
                    for (String profile : candidate.creatorProfileUrls) addCreatorName(profile, candidate.title);
                }
            }
            String name = creatorNames.getOrDefault(OnlyFapCreatorResults.profileKey(creator.url()), "");
            if (!name.isEmpty()) creator = new CollectionOrigin.Link(creator.url(), name, creator.gallery());
        }
        return new CollectionOrigin.Result(creator, album, result.source(), result.ambiguous(), result.standalone());
    }

    private void addCreatorName(String url, String name) {
        String key = OnlyFapCreatorResults.profileKey(CollectionOrigin.profile(url));
        if (!key.isEmpty()) creatorNames.merge(key, CollectionOrigin.cleanTitle(name),
                (first, next) -> first.equalsIgnoreCase(next) ? first : "");
    }

    private CollectionOrigin.Link savedGallery(FavoriteStore.Item item, boolean requested) {
        if (galleryKeys == null) {
            galleryKeys = new HashMap<>();
            for (CreatorCatalog.FavoriteGroup group : CreatorCatalog.favoriteGroups(app)) {
                CreatorGallerySpec spec = CreatorGallerySpec.from(group);
                if (galleryKeys.containsKey(spec.cacheKey)) {
                    CreatorGallerySpec previous = galleryKeys.get(spec.cacheKey);
                    if (previous != null && !previous.sessionKey.equals(spec.sessionKey))
                        galleryKeys.put(spec.cacheKey, null);
                } else galleryKeys.put(spec.cacheKey, spec);
                galleryKeys.putIfAbsent(spec.sessionKey, spec);
            }
        }
        String key = item.galleryKey.trim();
        boolean sessionKey = key.matches("creator-gallery:[a-z0-9-]+:[a-f0-9]{24}");
        CreatorGallerySpec spec = galleryKeys.get(key);
        if (spec == null && sessionKey && requested) {
            org.json.JSONObject prepared = GalleryIndexWorker.record(app, key);
            spec = CreatorGallerySpec.fromPrepared(prepared);
            List<CreatorGallerySpec> catalog = catalogGalleries(key);
            if (spec == null && catalog.size() == 1) spec = catalog.get(0);
            if (spec == null) {
                String id = CreatorGalleryPreloader.sessionId(app, key);
                if (id.isEmpty() && prepared != null) id = prepared.optString("session");
                String query = BunkrGallerySessionStore.collectionGalleryQuery(app, key, id, item.url);
                if (!query.isBlank()) {
                    CreatorGallerySpec historical = CreatorGallerySpec.from(new NativeContentItem(
                            NativeContentItem.KIND_CREATOR, query, "", "", "", "", "", "", query));
                    if (key.equals(historical.sessionKey)) spec = historical;
                }
            }
        }
        if (spec != null && (sessionKey || spec.grouped && spec.cacheKey.startsWith("merged:v2:")))
            return galleryLink(spec);
        // Plain keys are search queries. A matching name alone cannot prove the saved gallery.
        if (!requested) return spec != null && containsSavedMedia(spec, item.url, false)
                ? galleryLink(spec) : CollectionOrigin.Link.NONE;
        if (sessionKey || key.startsWith("merged:")) return CollectionOrigin.Link.NONE;
        Map<String, CreatorGallerySpec> candidates = new LinkedHashMap<>();
        if (spec != null) candidates.put(spec.sessionKey, spec);
        for (CreatorGallerySpec candidate : catalogGalleries(key))
            candidates.putIfAbsent(candidate.sessionKey, candidate);
        // Do not walk every cached gallery for a shared name.
        if (candidates.size() > 4) return CollectionOrigin.Link.NONE;
        CreatorGallerySpec matched = null;
        for (CreatorGallerySpec candidate : candidates.values()) {
            if (!containsSavedMedia(candidate, item.url, true)) continue;
            if (matched != null) return CollectionOrigin.Link.NONE;
            matched = candidate;
        }
        return matched == null ? CollectionOrigin.Link.NONE : galleryLink(matched);
    }

    private List<CreatorGallerySpec> catalogGalleries(String key) {
        if (catalogGalleries == null) {
            catalogGalleries = new HashMap<>();
            for (NativeContentItem candidate : CreatorCatalog.all(app)) indexGallery(CreatorGallerySpec.from(candidate));
            for (org.json.JSONObject prepared : GalleryIndexWorker.records(app)) {
                CreatorGallerySpec spec = CreatorGallerySpec.fromPrepared(prepared);
                if (spec != null) indexGallery(spec);
            }
        }
        return catalogGalleries.getOrDefault(key, List.of());
    }

    private void indexGallery(CreatorGallerySpec spec) {
        indexGallery(spec.sessionKey, spec);
        if (!spec.cacheKey.isBlank()) indexGallery(spec.cacheKey, spec);
    }

    private void indexGallery(String key, CreatorGallerySpec spec) {
        List<CreatorGallerySpec> matches = catalogGalleries.computeIfAbsent(key, ignored -> new ArrayList<>());
        if (matches.stream().noneMatch(previous -> previous.sessionKey.equals(spec.sessionKey))) matches.add(spec);
    }

    private boolean containsSavedMedia(CreatorGallerySpec spec, String url, boolean readDisk) {
        String session = CreatorGalleryPreloader.sessionId(app, spec.sessionKey);
        if (session.isEmpty() && readDisk) {
            org.json.JSONObject prepared = GalleryIndexWorker.record(app, spec.sessionKey);
            if (prepared != null) session = prepared.optString("session");
        }
        return BunkrGallerySessionStore.cachedCollectionItem(session, url) != null || readDisk
                && !BunkrGallerySessionStore.collectionGalleryQuery(app, spec.sessionKey, session, url).isEmpty();
    }

    private static CollectionOrigin.Link galleryLink(CreatorGallerySpec spec) {
        return new CollectionOrigin.Link(spec.sessionKey, CollectionOrigin.cleanTitle(spec.item.title), spec);
    }

    private static boolean needsProvider(FavoriteStore.Item item, Local local) {
        if (local.result.ambiguous() || local.retryAt > System.currentTimeMillis()) return false;
        return switch (CollectionOrigin.provider(item)) {
            case FAPELLO -> !local.result.creator().present()
                    && !FapelloRepository.originPost(CollectionOrigin.content(item)).isEmpty();
            case BUNKR -> !local.result.album().present() && BunkrMaintenance.isFilePage(item.url)
                    && !BunkrMaintenance.isKnown(item.url);
            default -> false;
        };
    }

    private void resolveProvider(FavoriteStore.Item item, String key, CollectionOrigin.Result local) {
        try {
            REMOTE.execute(() -> {
                CollectionOrigin.Result result = local;
                long start = SystemClock.elapsedRealtime();
                if (isCurrentOwner() && networkAllowed(app)) {
                    log(item, COLLECTION_ORIGIN_ATTEMPT, 1);
                    try {
                        if (CollectionOrigin.provider(item) == CollectionOrigin.Provider.FAPELLO) {
                            FapelloRepository.VideoMetadata fetched = new FapelloRepository()
                                    .recoverCollectionMetadata(app, CollectionOrigin.content(item));
                            result = result.fill(CollectionOrigin.inspect(fetched.item()));
                            if (fetched.ambiguous())
                                result = new CollectionOrigin.Result(result.creator(), result.album(),
                                        result.source(), true, result.standalone());
                        } else {
                            result = result.fill(new BunkrRepository().recoverFileOrigin(app, item.url));
                        }
                        if (isCurrentOwner()) write(key, result, System.currentTimeMillis() + NO_MATCH_RETRY);
                    } catch (Exception failure) {
                        log(item, COLLECTION_ORIGIN_PROVIDER_FAILURE, 0);
                        ZeroChillDiagnostics.failure(ZeroChillDiagnostics.Area.LIBRARY,
                                SmartCacheDiagnostics.provider(item.url), SmartCacheDiagnostics.Stage.PAGE, failure);
                        if (isCurrentOwner()) write(key, result, System.currentTimeMillis() + FAILURE_RETRY);
                    }
                    report(item, local, result, start);
                } else log(item, COLLECTION_ORIGIN_DEFERRED, 1);
                CollectionOrigin.Result resolved = result;
                MAIN.post(() -> finish(key, resolved));
            });
        } catch (RejectedExecutionException busy) { finish(key, local); }
    }

    private static boolean networkAllowed(Context context) {
        ConnectivityManager connection = context.getSystemService(ConnectivityManager.class);
        PowerManager power = context.getSystemService(PowerManager.class);
        if (connection == null || power != null && power.isPowerSaveMode()) return false;
        try {
            NetworkCapabilities caps = connection.getNetworkCapabilities(connection.getActiveNetwork());
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    && (!connection.isActiveNetworkMetered() || connection.getRestrictBackgroundStatus()
                    != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED);
        } catch (SecurityException unavailable) { return false; }
    }

    boolean isCurrentOwner() {
        return !closed && owner.equals(ZeroChillSessionStore.currentUserId(app));
    }

    private CollectionOrigin.Result remember(FavoriteStore.Item item, CollectionOrigin.Result result) {
        CollectionOrigin.Result existing = results.get(item);
        if (existing != null) result = result.fill(existing);
        results.put(item, result);
        if (results.size() > 256) results.remove(results.keySet().iterator().next());
        return result;
    }

    private static void finish(String key, CollectionOrigin.Result result) {
        List<Consumer<CollectionOrigin.Result>> waiters = REQUESTS.remove(key);
        if (waiters != null) for (Consumer<CollectionOrigin.Result> callback : waiters) callback.accept(result);
    }

    private String key(FavoriteStore.Item item) {
        NativeContentItem media = CollectionOrigin.content(item);
        String input = owner + "\n" + item.url + "\n" + item.galleryKey + "\n" + media.kind + "\n"
                + media.sourcePageUrl + "\n" + media.uploader + "\n" + media.searchQuery + "\n" + media.creatorProfileUrls;
        if (CollectionOrigin.provider(item) == CollectionOrigin.Provider.FAPELLO)
            input += "\nfapello-origin-v2\n" + media.imageUrl + "\n" + media.sourceMediaUrl;
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP);
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static String slot(String key) { return Integer.toString(Math.floorMod(key.hashCode(), CACHE_SLOTS)); }

    private Local read(String key) {
        try {
            JSONObject entry = new JSONObject(preferences.getString(slot(key), ""));
            long now = System.currentTimeMillis();
            if (!key.equals(entry.optString("key")) || now > entry.getLong("saved") + MAX_AGE) return null;
            // Retain verified links from earlier betas. A previous parser miss must not suppress a new check.
            boolean current = entry.optInt("version") == RESOLVER_VERSION;
            CreatorGallerySpec spec = CreatorGallerySpec.fromPrepared(entry.optJSONObject("gallery"));
            return new Local(new CollectionOrigin.Result(
                    spec == null ? new CollectionOrigin.Link(entry.optString("creator"), entry.optString("creatorName"))
                            : galleryLink(spec),
                    new CollectionOrigin.Link(entry.optString("album"), entry.optString("albumTitle")),
                    entry.optString("source"), current && entry.optLong("retry") > now && entry.optBoolean("ambiguous"),
                    entry.optBoolean("standalone")),
                    current ? entry.optLong("retry") : 0);
        } catch (Exception unavailable) { return null; }
    }

    private void write(String key, CollectionOrigin.Result result, long retryAt) {
        synchronized (preferences) {
            Local existing = read(key);
            if (existing != null) {
                result = result.fill(existing.result);
                retryAt = Math.max(retryAt, existing.retryAt);
            }
            CollectionOrigin.Link creator = result.creator();
            if (creator.gallery() != null) {
                String profile = CollectionOrigin.profile(creator.gallery().profileHint);
                creator = profile.isEmpty() ? CollectionOrigin.Link.NONE : new CollectionOrigin.Link(profile, creator.title());
            }
            try {
                CreatorGallerySpec gallery = result.creator().gallery();
                JSONObject entry = new JSONObject().put("key", key).put("version", RESOLVER_VERSION)
                        .put("gallery", gallery == null ? null : gallery.originRecord())
                        .put("saved", System.currentTimeMillis())
                        .put("creator", creator.url()).put("creatorName", creator.title())
                        .put("album", result.album().url()).put("albumTitle", result.album().title())
                        .put("source", result.source()).put("ambiguous", result.ambiguous())
                        .put("standalone", result.standalone()).put("retry", retryAt);
                preferences.edit().putString(slot(key), entry.toString()).apply();
            } catch (org.json.JSONException ignored) { }
        }
    }

    private static void report(FavoriteStore.Item item, CollectionOrigin.Result saved,
                               CollectionOrigin.Result result, long start) {
        if (result.ambiguous()) log(item, COLLECTION_ORIGIN_AMBIGUOUS, 0);
        if (result.creator().present()) log(item, COLLECTION_ORIGIN_CREATOR, 1);
        if (result.album().present()) log(item, COLLECTION_ORIGIN_ALBUM, 1);
        if (result.association() == CollectionOrigin.Association.UNRESOLVED)
            log(item, COLLECTION_ORIGIN_UNRESOLVED, 0);
        if (!saved.equals(result) && result.association() == CollectionOrigin.Association.CONFIRMED)
            log(item, COLLECTION_ORIGIN_RECOVERED, 0);
        log(item, COLLECTION_ORIGIN_DURATION_MS, (int) (SystemClock.elapsedRealtime() - start));
    }

    static void log(FavoriteStore.Item item, ZeroChillDiagnostics.Event event, int value) {
        SmartCacheDiagnostics.Provider provider = SmartCacheDiagnostics.provider(item.url);
        if (provider == SmartCacheDiagnostics.Provider.UNKNOWN && OnlyHavenRepository.isOnlyHavenUrl(item.url))
            provider = SmartCacheDiagnostics.Provider.ONLYHAVEN;
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.LIBRARY, event, provider, value);
    }

    private static ThreadPoolExecutor worker(String name, int pending) {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 15, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(pending), task -> new Thread(() -> {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                    task.run();
                }, name));
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }
}
