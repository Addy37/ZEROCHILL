package com.webapp.crazyshit;

import android.content.Context;

import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.Random;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Demand-driven favorite creator pages and cached gallery inventory. One worker owns its cursors. */
final class FollowingInventory {
    enum State { MORE, NO_FAVORITES, EMPTY, UNAVAILABLE, FAILED }
    private static final int BATCH_SIZE = 12;
    private static final int CACHE_PER_CREATOR = 6;
    private static final int CACHE_LOOKUPS = 12;
    private static final int RESERVOIR = 60;
    private static final int RECENT_CREATORS = 5;
    private static final int PAGE_LANES = 2;
    private static final int PAGES_PER_REFILL = 6;
    private static final ThreadPoolExecutor PROVIDERS = new ThreadPoolExecutor(
            PAGE_LANES, PAGE_LANES, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(4), task -> {
                Thread thread = new Thread(task, "FollowingProvider");
                thread.setDaemon(true);
                return thread;
            });

    static final class Candidate {
        final NativeContentItem item;
        final CreatorGallerySpec creator;

        Candidate(NativeContentItem item, CreatorGallerySpec creator) {
            this.item = item;
            this.creator = creator;
        }
    }

    static final class Batch {
        final List<Candidate> items;
        final State state;

        Batch(List<Candidate> items, State state) {
            this.items = items;
            this.state = state;
        }
    }

    interface PageLoader {
        List<NativeContentItem> load(FavoriteCreatorUpdateScanner.Profile profile, int page) throws IOException;
    }

    private final Context context;
    private final boolean refresh;
    private final PageLoader loader;
    private final ArrayDeque<Gallery> galleries = new ArrayDeque<>();
    private final Set<String> offered = new LinkedHashSet<>();
    private final Random random;
    private final Map<String, Long> creatorTurns = new LinkedHashMap<>();
    private final ArrayDeque<String> recentCreators = new ArrayDeque<>();
    private long turn;
    private final ArrayList<Candidate> ready = new ArrayList<>();
    private boolean initialized, hasFavorites, loadedPage, unavailable, failed;
    FollowingInventory(Context context, boolean refresh) {
        this(context, refresh, null, new Random());
    }

    FollowingInventory(Context context, boolean refresh, PageLoader loader) {
        this(context, refresh, loader, new Random());
    }

    FollowingInventory(Context context, boolean refresh, PageLoader loader, Random random) {
        this.context = context.getApplicationContext();
        this.refresh = refresh;
        this.loader = loader;
        this.random = random;
    }

    Batch next(BooleanSupplier allowed) {
        ArrayList<Candidate> delivered = new ArrayList<>();
        State state = refill(allowed, () -> false, item -> false, delivered::addAll);
        return new Batch(delivered, state);
    }

    /** The coordinator owns gallery rotation and completion order. Workers only fetch a reserved page. */
    State refill(BooleanSupplier allowed, BooleanSupplier background,
            Predicate<NativeContentItem> watched, Consumer<List<Candidate>> deliver) {
        if (!initialized && allowed.getAsBoolean()) initialize();
        if (!allowed.getAsBoolean()) return State.MORE;
        int visits = 0;
        Set<String> identities = new HashSet<>();
        for (Gallery gallery : galleries) {
            if (!allowed.getAsBoolean() || visits == CACHE_LOOKUPS || ready.size() >= RESERVOIR) break;
            if (gallery.cacheRead || refresh && !gallery.profiles.isEmpty()) continue;
            readCache(gallery);
            visits++;
        }
        for (Candidate item : ready) identities.add(item.creator.sessionKey);
        int delivered = 0;
        if (!ready.isEmpty() && (!refresh || identities.size() > 1)) {
            int limit = background.getAsBoolean() ? 3 : ready.size() >= BATCH_SIZE ? BATCH_SIZE : Math.max(1, identities.size());
            delivered += emit(limit, watched, deliver);
        }

        if (delivered >= 3 && (background.getAsBoolean() || galleries.size() <= 1)) return State.MORE;
        ExecutorCompletionService<PageResult> completions = new ExecutorCompletionService<>(PROVIDERS);
        Map<Future<PageResult>, Gallery> pending = new LinkedHashMap<>();
        Set<Gallery> tried = new HashSet<>();
        int requests = 0;
        while (!pending.isEmpty() || delivered < BATCH_SIZE && ready.size() < RESERVOIR) {
            int lanes = background.getAsBoolean() ? 1 : PAGE_LANES;
            int budget = background.getAsBoolean() ? 2 : PAGES_PER_REFILL;
            while (allowed.getAsBoolean() && pending.size() < lanes && requests < budget
                    && delivered < (background.getAsBoolean() ? 3 : BATCH_SIZE) && ready.size() < RESERVOIR) {
                Gallery gallery = reserve(tried);
                if (gallery == null) break;
                ProfileCursor cursor = gallery.profiles.peekFirst();
                try {
                    Future<PageResult> future = completions.submit(() -> fetchPage(cursor));
                    pending.put(future, gallery);
                    requests++;
                } catch (RejectedExecutionException busy) {
                    galleries.addFirst(gallery);
                    break;
                }
            }
            if (pending.isEmpty()) break;
            Future<PageResult> completed;
            try {
                completed = completions.take();
                Gallery gallery = pending.remove(completed);
                PageResult result = completed.get();
                acceptPage(gallery, result);
                readCache(gallery);
                galleries.addLast(gallery);
                // Publish a healthy peer immediately. Keep the rest in reserve until other
                // creators have made progress through this acquisition round.
                boolean newCreatorReady = ready.stream()
                        .anyMatch(item -> !recentCreators.contains(item.creator.sessionKey));
                if (allowed.getAsBoolean() && !ready.isEmpty()
                        && (delivered == 0 || newCreatorReady || galleries.size() <= 1 && pending.isEmpty())
                        && delivered < (background.getAsBoolean() ? 3 : BATCH_SIZE)) {
                    int limit = (background.getAsBoolean() ? 3 : BATCH_SIZE) - delivered;
                    delivered += emit(pending.isEmpty() && galleries.size() <= 1 ? limit : 1, watched, deliver);
                }
            } catch (InterruptedException cancelled) {
                pending.forEach((future, gallery) -> { future.cancel(true); galleries.addLast(gallery); });
                Thread.currentThread().interrupt();
                break;
            } catch (java.util.concurrent.ExecutionException failure) {
                // fetchPage converts provider failures into a result. A programming error
                // must still surface rather than spinning on the same cursor.
                failed = true;
            }
        }
        galleries.removeIf(gallery -> gallery.cacheRead && gallery.profiles.isEmpty());
        int limit = (background.getAsBoolean() ? 3 : BATCH_SIZE) - delivered;
        if (allowed.getAsBoolean() && limit > 0 && !ready.isEmpty()) {
            Set<String> nextCreators = new HashSet<>();
            for (Candidate item : ready) nextCreators.add(item.creator.sessionKey);
            // A refill can advance to further creators before repeating this round's
            // only productive gallery. A lone available creator still gets continuity.
            emit(galleries.size() > 1 ? Math.min(limit, nextCreators.size()) : limit, watched, deliver);
        }
        if (!initialized || !galleries.isEmpty() || !ready.isEmpty()) return State.MORE;
        if (!hasFavorites) return State.NO_FAVORITES;
        if (failed) return State.FAILED;
        return unavailable && !loadedPage ? State.UNAVAILABLE : State.EMPTY;
    }

    private Gallery reserve(Set<Gallery> tried) {
        java.util.Iterator<Gallery> iterator = galleries.iterator();
        while (iterator.hasNext()) {
            Gallery gallery = iterator.next();
            if (!tried.add(gallery)) continue;
            while (!gallery.profiles.isEmpty() && !available(gallery.profiles.peekFirst().source)) {
                gallery.profiles.removeFirst();
                unavailable = true;
            }
            JSONObject record = gallery.record == null ? null
                    : GalleryIndexWorker.record(context, gallery.record.optString("key"));
            if (record != null && GalleryIndexWorker.running(record)) {
                gallery.profiles.clear();
                unavailable = true;
            }
            if (gallery.profiles.isEmpty()) continue;
            iterator.remove();
            return gallery;
        }
        return null;
    }

    private int emit(int limit, Predicate<NativeContentItem> watched, Consumer<List<Candidate>> deliver) {
        ArrayList<Candidate> batch = new ArrayList<>();
        Predicate<NativeContentItem> isWatched = memoizeWatched(watched);
        while (batch.size() < limit && !ready.isEmpty()) {
            Candidate choice = pick(ready, recentCreators, creatorTurns, isWatched);
            ready.remove(choice);
            batch.add(choice);
            remember(choice.creator.sessionKey, recentCreators, creatorTurns, ++turn);
        }
        if (!batch.isEmpty()) deliver.accept(batch);
        return batch.size();
    }

    private void initialize() {
        initialized = true;
        List<CreatorCatalog.FavoriteGroup> groups = CreatorCatalog.favoriteGroups(context);
        hasFavorites = !groups.isEmpty();
        if (!hasFavorites) return;
        List<JSONObject> records = GalleryIndexWorker.records(context);
        Collections.shuffle(groups, random);
        for (CreatorCatalog.FavoriteGroup group : groups) {
            CreatorGallerySpec spec = CreatorGallerySpec.from(group);
            String key = GalleryIndexWorker.resolvedKey(spec.sessionKey, spec.profileHint,
                    spec.cacheKey, spec.seedUrls, records);
            JSONObject record = null;
            for (JSONObject candidate : records) {
                if (key.equals(candidate.optString("key"))) { record = candidate; break; }
            }
            ArrayDeque<ProfileCursor> profiles = profiles(group, spec);
            unavailable |= profiles.isEmpty();
            galleries.addLast(new Gallery(spec, record, profiles));
        }
    }

    private void readCache(Gallery gallery) {
        if (gallery.cacheRead || ready.size() >= RESERVOIR) return;
        gallery.cacheRead = true;
        int limit = Math.min(RESERVOIR, ready.size() + CACHE_PER_CREATOR);
        if (gallery.record != null) {
            String session = gallery.record.optString("session");
            BunkrGallerySessionStore.Snapshot cached = BunkrGallerySessionStore.restore(context, session);
            if (cached != null) add(gallery, cached.items, limit);
        }
        BunkrGallerySessionStore.Snapshot warm =
                BunkrGallerySessionStore.restoreRecentCreator(context, gallery.spec.sessionKey);
        if (warm != null) add(gallery, warm.items, limit);
        for (String key : gallery.spec.memberSessionKeys) {
            if (ready.size() >= limit) break;
            BunkrGallerySessionStore.Snapshot member = BunkrGallerySessionStore.restoreRecentCreator(context, key);
            if (member != null) add(gallery, member.items, limit);
        }
    }

    private static final class PageResult {
        final List<NativeContentItem> items;
        final boolean more, failed;

        PageResult(List<NativeContentItem> items, boolean more, boolean failed) {
            this.items = items;
            this.more = more;
            this.failed = failed;
        }
    }

    private PageResult fetchPage(ProfileCursor cursor) {
        long started = android.os.SystemClock.elapsedRealtime();
        PageResult result;
        try {
            if ("pawchive".equals(cursor.source)) {
                PawchiveRepository.GalleryPage page = new PawchiveRepository().followingVideos(
                        cursor.pawchive, (cursor.page - 1) * PawchiveRepository.PAGE_SIZE);
                result = new PageResult(page.items, page.hasMore, false);
            } else {
                List<NativeContentItem> items = loader == null ? cursor.profile.fetchPage(context, cursor.page)
                        : loader.load(cursor.profile, cursor.page);
                result = new PageResult(items, !items.isEmpty(), false);
            }
        } catch (IOException | RuntimeException error) {
            result = new PageResult(Collections.emptyList(), false, true);
        }
        long duration = android.os.SystemClock.elapsedRealtime() - started;
        ShitTokPoolDiagnostics.timing("Following provider " + cursor.source, duration);
        ShitTokPoolDiagnostics.record("followingProvider", "source=" + cursor.source
                + " page=" + cursor.page + " rows=" + result.items.size() + " failed=" + result.failed
                + " ms=" + duration);
        return result;
    }

    private void acceptPage(Gallery gallery, PageResult result) {
        ProfileCursor cursor = gallery.profiles.removeFirst();
        if (!result.failed) loadedPage = true;
        failed |= result.failed;
        int newRows = 0;
        for (NativeContentItem item : result.items)
            if (item != null && cursor.rows.add(CreatorUpdateIdentity.key(cursor.source, item))) newRows++;
        cursor.repeatedPages = newRows > 0 ? 0 : cursor.repeatedPages + 1;
        cursor.photoPages = result.items.stream().anyMatch(item -> item != null && item.isVideo())
                ? 0 : cursor.photoPages + 1;
        if (result.more && cursor.repeatedPages < 2 && cursor.photoPages < 3) {
            cursor.page++;
            gallery.profiles.addLast(cursor);
        }
        add(gallery, result.items, Math.min(RESERVOIR, ready.size() + BATCH_SIZE));
    }

    private void add(Gallery gallery, List<NativeContentItem> items, int limit) {
        // Provider order is the fallback where timestamps are absent.
        for (NativeContentItem item : orderPage(items)) {
            if (ready.size() >= limit) break;
            if (!available(source(item))) { unavailable = true; continue; }
            String url = ShitTokContentIdentity.page(item.url);
            String post = CreatorUpdateIdentity.key(source(item), item);
            String media = ShitTokContentIdentity.media(item.sourceMediaUrl);
            if (offered.contains(url) || offered.contains(post)
                    || (!media.isEmpty() && offered.contains(media))) continue;
            offered.add(url);
            offered.add(post);
            if (!media.isEmpty()) offered.add(media);
            while (offered.size() > 32768) offered.remove(offered.iterator().next());
            ready.add(new Candidate(item, gallery.spec));
        }
    }

    private static List<NativeContentItem> orderPage(List<NativeContentItem> items) {
        ArrayList<NativeContentItem> videos = new ArrayList<>();
        for (NativeContentItem item : items) if (item != null && item.isVideo() && !item.url.trim().isEmpty()) videos.add(item);
        videos.sort(Comparator.comparingLong((NativeContentItem item) -> item.publishedAtMillis).reversed());
        return videos;
    }

    static List<Candidate> order(List<Candidate> items, String precedingCreator) {
        return order(items, precedingCreator.isEmpty() ? Collections.emptyList()
                : Collections.singletonList(precedingCreator), item -> false);
    }

    static List<Candidate> order(List<Candidate> items, List<String> precedingCreators,
            Predicate<NativeContentItem> watched) {
        ArrayDeque<String> recent = new ArrayDeque<>();
        Map<String, Long> turns = new LinkedHashMap<>();
        long turn = 0;
        for (String key : precedingCreators) remember(key, recent, turns, ++turn);
        ArrayList<Candidate> remaining = new ArrayList<>(items);
        ArrayList<Candidate> result = new ArrayList<>(items.size());
        Predicate<NativeContentItem> isWatched = memoizeWatched(watched);
        while (!remaining.isEmpty()) {
            Candidate choice = pick(remaining, recent, turns, isWatched);
            remaining.remove(choice);
            result.add(choice);
            remember(choice.creator.sessionKey, recent, turns, ++turn);
        }
        return result;
    }

    private static Predicate<NativeContentItem> memoizeWatched(Predicate<NativeContentItem> watched) {
        Map<String, Boolean> status = new java.util.HashMap<>();
        return item -> status.computeIfAbsent(item.url, ignored -> watched.test(item));
    }

    private static Candidate pick(List<Candidate> items, ArrayDeque<String> recent,
            Map<String, Long> turns, Predicate<NativeContentItem> watched) {
        // Least recently served wins across creators. Among equally eligible
        // creators prefer unwatched and newer uploads, preserving provider order on ties.
        return Collections.min(items, Comparator
                .comparing((Candidate item) -> recent.contains(item.creator.sessionKey))
                .thenComparingLong(item -> turns.getOrDefault(item.creator.sessionKey, 0L))
                .thenComparing(item -> watched.test(item.item))
                .thenComparingLong(item -> -item.item.publishedAtMillis));
    }

    private static void remember(String key, ArrayDeque<String> recent, Map<String, Long> turns, long turn) {
        turns.put(key, turn);
        recent.addLast(key);
        if (recent.size() > RECENT_CREATORS) recent.removeFirst();
    }

    static String source(NativeContentItem item) {
        if (PawchiveRepository.isDirectMedia(item.url)) return "pawchive";
        if (OnlyHavenRepository.isOnlyHavenUrl(item.url)) return "onlyhaven";
        if (WikiFeetRepository.isXMediaUrl(item.url) || WikiFeetRepository.isXPageUrl(item.url)) return "wikifeetx";
        return ShitTokAspectPriority.sourceKey(item);
    }

    static boolean available(String source) {
        SourceConfig config = RemoteSourceConfigManager.snapshotOrNull();
        if (config == null) return true;
        if ("onlyhaven".equals(source)) return config.onlyHaven.enabled;
        if (!config.sourceKillSwitchesEnabled) return true;
        if (source.equals("fapello") || source.endsWith("fapello.com")) return config.fapello.enabled;
        if ("bunkr".equals(source)) return config.bunkr.enabled;
        if ("wikifeetx".equals(source)) return config.wikiFeetX.enabled;
        return true;
    }

    private static ArrayDeque<ProfileCursor> profiles(CreatorCatalog.FavoriteGroup group, CreatorGallerySpec spec) {
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        urls.add(spec.item.url);
        for (NativeContentItem member : group.members.values()) {
            urls.add(member.url);
            urls.addAll(member.creatorProfileUrls);
        }
        urls.addAll(spec.seedUrls);
        ArrayDeque<ProfileCursor> profiles = new ArrayDeque<>();
        for (String url : urls) {
            if (url.trim().isEmpty()) continue;
            PawchiveRepository.Creator paw = PawchiveRepository.profile(url, spec.query);
            NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_CREATOR,
                    spec.item.title, url, spec.item.imageUrl, "", "", "", "", spec.query);
            String source = paw == null ? FavoriteCreatorUpdateScanner.profileSource(item) : "pawchive";
            if (!source.isEmpty()) profiles.addLast(new ProfileCursor(source, item, paw));
        }
        if (profiles.isEmpty() && spec.item.url.isEmpty() && !spec.query.isEmpty())
            profiles.add(new ProfileCursor("fapello", spec.item, null));
        return profiles;
    }

    private static final class ProfileCursor {
        final String source;
        final FavoriteCreatorUpdateScanner.Profile profile;
        final PawchiveRepository.Creator pawchive;
        final Set<String> rows = new HashSet<>();
        int page = 1, repeatedPages, photoPages;

        ProfileCursor(String source, NativeContentItem item, PawchiveRepository.Creator pawchive) {
            this.source = source;
            this.profile = new FavoriteCreatorUpdateScanner.Profile(source, item);
            this.pawchive = pawchive;
        }
    }

    private static final class Gallery {
        final CreatorGallerySpec spec;
        final JSONObject record;
        final ArrayDeque<ProfileCursor> profiles;
        boolean cacheRead;

        Gallery(CreatorGallerySpec spec, JSONObject record, ArrayDeque<ProfileCursor> profiles) {
            this.spec = spec;
            this.record = record;
            this.profiles = profiles;
        }
    }
}
