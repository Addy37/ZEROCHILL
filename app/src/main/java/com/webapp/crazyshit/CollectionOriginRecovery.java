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
    private static final ThreadPoolExecutor REMOTE = worker("collection-origin-provider", 3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // Main-thread only. Coalesce repeated menu opens even across collection renders.
    private static final Map<String, List<Consumer<CollectionOrigin.Result>>> REQUESTS = new HashMap<>();
    private static final long NO_MATCH_RETRY = TimeUnit.DAYS.toMillis(7);
    private static final long FAILURE_RETRY = TimeUnit.MINUTES.toMillis(30);
    private static final long MAX_AGE = TimeUnit.DAYS.toMillis(90);
    private static final int CACHE_SLOTS = 8192;

    private final Context app;
    private final String owner;
    private final SharedPreferences preferences;
    private final Map<FavoriteStore.Item, CollectionOrigin.Result> results = new LinkedHashMap<>();
    private Map<String, NativeContentItem> knownMedia;
    private Map<String, String> albumTitles;
    private Map<String, String> creatorNames;
    private Map<String, CreatorGallerySpec> galleryKeys;

    CollectionOriginRecovery(Context context) {
        app = context.getApplicationContext();
        owner = ZeroChillSessionStore.currentUserId(app);
        preferences = MediaCollectionStore.originCache(app);
    }

    CollectionOrigin.Result current(FavoriteStore.Item item) {
        CollectionOrigin.Result cached = isCurrentOwner() ? results.get(item) : null;
        return cached == null ? CollectionOrigin.saved(item) : cached;
    }

    boolean visible(FavoriteStore.Item item, Consumer<CollectionOrigin.Result> callback) {
        CollectionOrigin.Result existing = results.get(item);
        if (existing != null) {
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
                CollectionOrigin.Result result = local(item, base, key(item)).result();
                MAIN.post(() -> {
                    callback.accept(isCurrentOwner() ? remember(item, result) : base);
                });
            });
            return true;
        } catch (RejectedExecutionException busy) { return false; }
    }

    void requested(FavoriteStore.Item item, Consumer<CollectionOrigin.Result> callback) {
        String key = key(item);
        List<Consumer<CollectionOrigin.Result>> waiters = REQUESTS.get(key);
        Consumer<CollectionOrigin.Result> delivery = result -> {
            if (isCurrentOwner()) callback.accept(remember(item, result));
        };
        if (waiters != null) {
            // A second sheet supersedes the first for the same activity.
            if (waiters.size() < 8) waiters.add(delivery);
            return;
        }
        REQUESTS.put(key, new ArrayList<>(List.of(delivery)));
        try {
            LOCAL.execute(() -> {
                Local result = local(item, CollectionOrigin.saved(item), key);
                MAIN.post(() -> {
                    if (!isCurrentOwner()) finish(key, result.result);
                    else if (!needsProvider(item, result)) finish(key, result.result);
                    else {
                        delivery.accept(result.result);
                        resolveProvider(item, key, result.result);
                    }
                });
            });
        } catch (RejectedExecutionException busy) { finish(key, current(item)); }
    }

    private record Local(CollectionOrigin.Result result, long retryAt) { }

    private Local local(FavoriteStore.Item item, CollectionOrigin.Result saved, String key) {
        long start = SystemClock.elapsedRealtime();
        log(item, COLLECTION_ORIGIN_ATTEMPT, 0);
        Local cached = read(key);
        CollectionOrigin.Result result = saved;
        try {
            if (!isCurrentOwner() || CollectionOrigin.provider(item) == CollectionOrigin.Provider.WIKIFEET
                    || WikiFeetRepository.isRetiredItem(item.content)) return new Local(saved, Long.MAX_VALUE);
            if (cached != null) {
                log(item, COLLECTION_ORIGIN_CACHE_HIT, 0);
                result = result.fill(cached.result);
            }
            if (!result.standalone() && (!result.creator().present() || !result.album().present())) {
                NativeContentItem learned = knownMedia().get(item.url);
                if (learned != null) result = result.fill(CollectionOrigin.inspect(learned));
            }
            if (!result.ambiguous() && !result.creator().present() && !item.galleryKey.isBlank()) {
                CollectionOrigin.Link creator = savedGallery(item);
                result = result.fill(new CollectionOrigin.Result(creator, CollectionOrigin.Link.NONE, "", false, false));
            }
            if (!result.album().present() && CollectionOrigin.provider(item) == CollectionOrigin.Provider.BUNKR)
                result = result.fill(BunkrGallerySessionStore.knownCollectionOrigin(item.url));
            result = titles(result);
            if (!result.equals(saved) && (cached == null || !result.equals(cached.result)) && isCurrentOwner())
                write(key, result, cached == null ? 0 : cached.retryAt);
            return new Local(result, cached == null ? 0 : cached.retryAt);
        } catch (RuntimeException unavailable) {
            return new Local(result, cached == null ? 0 : cached.retryAt);
        } finally {
            report(item, saved, result, start);
        }
    }

    private Map<String, NativeContentItem> knownMedia() {
        if (knownMedia == null) {
            knownMedia = new HashMap<>(SocialContentContextStore.knownVideos(app, owner));
            for (NativeContentItem downloaded : VideoDownloadStore.savedContent(app)) {
                knownMedia.merge(downloaded.url, downloaded, OnlyFapVideoMetadata::merge);
            }
        }
        return knownMedia;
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
            creator = new CollectionOrigin.Link(creator.url(), name);
        }
        return new CollectionOrigin.Result(creator, album, result.source(), result.ambiguous(), result.standalone());
    }

    private void addCreatorName(String url, String name) {
        String key = OnlyFapCreatorResults.profileKey(CollectionOrigin.profile(url));
        if (!key.isEmpty()) creatorNames.merge(key, CollectionOrigin.cleanTitle(name),
                (first, next) -> first.equalsIgnoreCase(next) ? first : "");
    }

    private CollectionOrigin.Link savedGallery(FavoriteStore.Item item) {
        if (galleryKeys == null) {
            galleryKeys = new HashMap<>();
            for (CreatorCatalog.FavoriteGroup group : CreatorCatalog.favoriteGroups(app)) {
                CreatorGallerySpec spec = CreatorGallerySpec.from(group);
                if (galleryKeys.containsKey(spec.cacheKey)) galleryKeys.put(spec.cacheKey, null);
                else galleryKeys.put(spec.cacheKey, spec);
            }
        }
        CreatorGallerySpec spec = galleryKeys.get(item.galleryKey);
        if (spec == null) return CollectionOrigin.Link.NONE;
        if (spec.grouped && spec.cacheKey.startsWith("merged:v2:")
                && (!spec.profileHint.isEmpty() || !spec.seedUrls.isEmpty()))
            return new CollectionOrigin.Link(spec.cacheKey, CollectionOrigin.cleanTitle(spec.item.title));
        // Old plain keys are search queries. Require exact membership and a matching profile.
        String session = CreatorGalleryPreloader.sessionId(app, spec.sessionKey);
        NativeContentItem cached = BunkrGallerySessionStore.cachedCollectionItem(session, item.url);
        if (cached == null) return CollectionOrigin.Link.NONE;
        CollectionOrigin.Link creator = CollectionOrigin.inspect(cached).creator();
        String profile = CollectionOrigin.profile(spec.profileHint);
        if (!creator.present() || profile.isEmpty() || !OnlyFapCreatorResults.profileKey(profile)
                .equals(OnlyFapCreatorResults.profileKey(creator.url()))) return CollectionOrigin.Link.NONE;
        return new CollectionOrigin.Link(profile, CollectionOrigin.cleanTitle(spec.item.title));
    }

    private static boolean needsProvider(FavoriteStore.Item item, Local local) {
        if (local.retryAt > System.currentTimeMillis()) return false;
        return switch (CollectionOrigin.provider(item)) {
            case FAPELLO -> !local.result.creator().present() && FapelloRepository.isPostUrl(item.url);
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
                        if (isCurrentOwner()) write(key, result, System.currentTimeMillis() + FAILURE_RETRY);
                    }
                    report(item, local, result, start);
                }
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
        return owner.equals(ZeroChillSessionStore.currentUserId(app));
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
            return new Local(new CollectionOrigin.Result(
                    new CollectionOrigin.Link(entry.optString("creator"), entry.optString("creatorName")),
                    new CollectionOrigin.Link(entry.optString("album"), entry.optString("albumTitle")),
                    entry.optString("source"), entry.optBoolean("ambiguous"), entry.optBoolean("standalone")),
                    entry.optLong("retry"));
        } catch (Exception unavailable) { return null; }
    }

    private void write(String key, CollectionOrigin.Result result, long retryAt) {
        synchronized (preferences) {
            Local existing = read(key);
            if (existing != null) {
                result = result.fill(existing.result);
                retryAt = Math.max(retryAt, existing.retryAt);
            }
            CollectionOrigin.Link creator = result.creator().url().startsWith("merged:v2:")
                    ? CollectionOrigin.Link.NONE : result.creator();
            try {
                JSONObject entry = new JSONObject().put("key", key).put("saved", System.currentTimeMillis())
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
        if (result.association() == CollectionOrigin.Association.UNRESOLVED)
            log(item, COLLECTION_ORIGIN_UNRESOLVED, 0);
        if (!saved.equals(result) && result.association() == CollectionOrigin.Association.CONFIRMED)
            log(item, COLLECTION_ORIGIN_RECOVERED, 0);
        log(item, COLLECTION_ORIGIN_DURATION_MS, (int) (SystemClock.elapsedRealtime() - start));
    }

    static void log(FavoriteStore.Item item, ZeroChillDiagnostics.Event event, int value) {
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.LIBRARY, event,
                SmartCacheDiagnostics.provider(item.url), value);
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
