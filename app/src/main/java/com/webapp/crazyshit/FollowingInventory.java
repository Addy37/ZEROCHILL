package com.webapp.crazyshit;

import android.content.Context;
import android.os.SystemClock;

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
    enum State { MORE, INDEX_PENDING, NO_FAVORITES, EMPTY, UNAVAILABLE, FAILED }
    static final int BATCH_SIZE = 12;
    private static final int CACHE_PER_CREATOR = 6;
    private static final int CACHE_LOOKUPS = 12;
    private static final int RESERVOIR = 60;
    static final int RECENT_CREATORS = 8;
    private static final int PAGE_LANES = 2;
    private static final int PAGES_PER_REFILL = 6;
    static final long INDEX_WAIT_MS = 8_000L;
    private static final ThreadPoolExecutor PROVIDERS = new ThreadPoolExecutor(
            PAGE_LANES, PAGE_LANES, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(4), task -> {
                Thread thread = new Thread(task, "FollowingProvider");
                thread.setDaemon(true);
                return thread;
            });

    static final class Candidate {
        final NativeContentItem item;
        final CreatorGallerySpec creator;
        final String source;

        Candidate(NativeContentItem item, CreatorGallerySpec creator) {
            this(item, creator, source(item));
        }

        private Candidate(NativeContentItem item, CreatorGallerySpec creator, String source) {
            this.item = item;
            this.creator = creator;
            this.source = source;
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

        default List<NativeContentItem> searchBunkr(String name) throws IOException {
            return Collections.emptyList();
        }

        default OnlyHavenRepository.MediaPage loadOnlyHaven(FavoriteCreatorUpdateScanner.Profile profile, int page)
                throws IOException {
            List<NativeContentItem> items = load(profile, page);
            return new OnlyHavenRepository.MediaPage(items, !items.isEmpty());
        }
    }

    private final Context context;
    private final boolean refresh;
    private final PageLoader loader;
    private final ArrayDeque<Gallery> galleries = new ArrayDeque<>();
    private final Set<String> offered = new LinkedHashSet<>();
    private final Random random;
    private final Map<String, Long> creatorTurns = new LinkedHashMap<>();
    private final Map<String, Long> sourceTurns = new LinkedHashMap<>();
    private final ArrayDeque<String> recentCreators = new ArrayDeque<>();
    private long turn;
    private final ArrayList<Candidate> ready = new ArrayList<>();
    private boolean initialized, hasFavorites, loadedPage, unavailable, failed;
    private volatile Map<String, String> deferredIndex = Collections.emptyMap();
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
        Set<Gallery> cacheFirst = new HashSet<>();
        Set<Gallery> checked = new HashSet<>();
        for (Gallery gallery : galleries) {
            if (!allowed.getAsBoolean() || visits == CACHE_LOOKUPS || ready.size() >= RESERVOIR) break;
            checkIndex(gallery, checked);
            if (readRefillCache(gallery, cacheFirst)) visits++;
        }
        for (Candidate item : ready) identities.add(item.creator.sessionKey);
        int delivered = 0;
        if (!ready.isEmpty() && (!refresh || identities.size() > 1)) {
            int limit = background.getAsBoolean() ? 3 : BATCH_SIZE;
            // A full cache from a fast gallery must not consume the entire discovery
            // budget before other favorites get a turn. Still publish immediately.
            if (hasAlternative() && identities.size() < ShitTokRunwayPolicy.NORMAL)
                limit = Math.min(limit, Math.max(2, identities.size())); // Keep a swipe ready even if a peer stalls.
            delivered += emit(limit, watched, deliver);
        }

        if (delivered >= 3 && (background.getAsBoolean() || !hasAlternative())) return State.MORE;
        ExecutorCompletionService<PageResult> completions = new ExecutorCompletionService<>(PROVIDERS);
        Map<Future<PageResult>, Gallery> pending = new LinkedHashMap<>();
        Map<Gallery, Set<String>> tried = new LinkedHashMap<>();
        int requests = 0;
        while (!pending.isEmpty() || delivered < BATCH_SIZE && ready.size() < RESERVOIR) {
            int lanes = background.getAsBoolean() ? 1 : PAGE_LANES;
            int budget = background.getAsBoolean() ? 2 : PAGES_PER_REFILL;
            while (allowed.getAsBoolean() && pending.size() < lanes && requests < budget
                    && delivered < (background.getAsBoolean() ? 3 : BATCH_SIZE)
                    && ready.size() + (pending.size() + 1) * BATCH_SIZE <= RESERVOIR) {
                Gallery gallery = reserve(tried, checked, cacheFirst, background.getAsBoolean());
                if (gallery == null) break;
                ProfileCursor cursor = gallery.profiles.peekFirst();
                try {
                    Future<PageResult> future = completions.submit(() -> fetchReservedPage(gallery, cursor));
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
                if (result == PageResult.INDEX_BUSY) {
                    deferIndex(gallery);
                    gallery.record = GalleryIndexWorker.record(context, gallery.indexKey);
                } else {
                    acceptPage(gallery, result, watched);
                }
                readCache(gallery, true);
                galleries.addLast(gallery);
                // Publish a healthy peer immediately. Keep the rest in reserve until other
                // creators have made progress through this acquisition round.
                boolean newCreatorReady = ready.stream()
                        .anyMatch(item -> !recentCreators.contains(item.creator.sessionKey));
                boolean loneAvailable = pending.isEmpty() && !hasAlternative();
                if (allowed.getAsBoolean() && !ready.isEmpty()
                        && (delivered == 0 || newCreatorReady || loneAvailable)
                        && delivered < (background.getAsBoolean() ? 3 : BATCH_SIZE)) {
                    int limit = (background.getAsBoolean() ? 3 : BATCH_SIZE) - delivered;
                    delivered += emit(loneAvailable ? limit : 1, watched, deliver);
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
        galleries.removeIf(gallery -> gallery.cacheRead && gallery.profiles.isEmpty() && gallery.indexWaitStarted < 0);
        int limit = (background.getAsBoolean() ? 3 : BATCH_SIZE) - delivered;
        if (allowed.getAsBoolean() && limit > 0 && !ready.isEmpty()) {
            Set<String> nextCreators = new HashSet<>();
            for (Candidate item : ready) nextCreators.add(item.creator.sessionKey);
            // A refill can advance to further creators before repeating this round's
            // only productive gallery. A lone available creator still gets continuity.
            emit(hasAlternative() ? Math.min(limit, nextCreators.size()) : limit, watched, deliver);
        }
        if (!initialized || !ready.isEmpty()) return State.MORE;
        if (!galleries.isEmpty()) {
            long now = SystemClock.elapsedRealtime();
            Map<String, String> deferred = new LinkedHashMap<>();
            for (Gallery gallery : galleries) {
                if (gallery.indexWaitStarted < 0 || now - gallery.indexWaitStarted < INDEX_WAIT_MS) return State.MORE;
                deferred.put(gallery.indexKey, indexSignal(gallery.record));
            }
            deferredIndex = deferred;
            return State.INDEX_PENDING;
        }
        if (!hasFavorites) return State.NO_FAVORITES;
        if (failed) return State.FAILED;
        return unavailable && !loadedPage ? State.UNAVAILABLE : State.EMPTY;
    }

    private boolean hasAlternative() {
        int available = 0;
        Gallery sole = null;
        for (Gallery gallery : galleries) {
            if (gallery.indexWaitStarted >= 0) continue;
            if (++available == 2) return true;
            sole = gallery;
        }
        if (sole == null || sole.profiles.isEmpty()) return false;
        String nextSource = sole.profiles.peekFirst().source;
        if (sourceTurns.containsKey(nextSource)) return false;
        for (Candidate clip : ready) if (nextSource.equals(clip.source)) return false;
        return available(nextSource);
    }

    private Gallery reserve(Map<Gallery, Set<String>> tried, Set<Gallery> checked, Set<Gallery> cacheFirst,
                            boolean background) {
        java.util.Iterator<Gallery> iterator = galleries.iterator();
        while (iterator.hasNext()) {
            Gallery gallery = iterator.next();
            checkIndex(gallery, checked);
            while (!gallery.profiles.isEmpty() && !available(gallery.profiles.peekFirst().source)) {
                gallery.profiles.removeFirst();
                unavailable = true;
            }
            if (gallery.indexWaitStarted >= 0) continue;
            if (gallery.awaitingIndexCache) readRefillCache(gallery, cacheFirst);
            if (ready.size() >= RESERVOIR) return null;
            if (gallery.profiles.isEmpty() || cacheFirst.contains(gallery)) continue;
            // A linked second provider gets a turn in the same foreground refill. The
            // gallery remains exclusively reserved and the total page budget is unchanged.
            ProfileCursor cursor = gallery.profiles.peekFirst();
            Set<String> attempted = tried.computeIfAbsent(gallery, ignored -> new HashSet<>());
            if ((background && !attempted.isEmpty()) || !attempted.add(cursor.source)) continue;
            iterator.remove();
            return gallery;
        }
        return null;
    }

    private void checkIndex(Gallery gallery, Set<Gallery> checked) {
        if (!checked.add(gallery)) return;
        gallery.record = GalleryIndexWorker.record(context, gallery.indexKey);
        if (GalleryIndexWorker.acquiringPages(gallery.record)) {
            deferIndex(gallery);
        } else if (gallery.indexWaitStarted >= 0) {
            gallery.indexWaitStarted = -1;
        }
    }

    private boolean readRefillCache(Gallery gallery, Set<Gallery> cacheFirst) {
        if (ready.size() >= RESERVOIR) return false;
        int before = ready.size();
        boolean read = readCache(gallery, gallery.awaitingIndexCache);
        if (gallery.awaitingIndexCache && ready.size() > before) cacheFirst.add(gallery);
        if (gallery.indexWaitStarted < 0) gallery.awaitingIndexCache = false;
        return read;
    }

    private static void deferIndex(Gallery gallery) {
        gallery.awaitingIndexCache = true;
        if (gallery.indexWaitStarted < 0) gallery.indexWaitStarted = SystemClock.elapsedRealtime();
    }

    boolean indexChanged(String key) {
        Map<String, String> waiting = deferredIndex;
        if (key != null && !waiting.containsKey(key)) return false;
        for (Map.Entry<String, String> entry : waiting.entrySet()) {
            if (key != null && !key.equals(entry.getKey())) continue;
            if (!entry.getValue().equals(indexSignal(GalleryIndexWorker.record(context, entry.getKey())))) return true;
        }
        return false;
    }

    private String indexSignal(JSONObject record) {
        return cacheVersion(record) + "\n" + GalleryIndexWorker.acquiringPages(record);
    }

    private static String cacheVersion(JSONObject record) {
        if (record == null) return "";
        String session = record.optString("session");
        int items = Math.max(record.optInt("items"), BunkrGallerySessionStore.committedItemCount(session));
        return session + "\n" + record.optString("token") + "\n" + record.optString("status") + "\n"
                + record.optLong("progressVersion") + "\n" + items;
    }

    private int emit(int limit, Predicate<NativeContentItem> watched, Consumer<List<Candidate>> deliver) {
        ArrayList<Candidate> batch = new ArrayList<>();
        Predicate<NativeContentItem> isWatched = memoizeWatched(watched);
        while (batch.size() < limit && !ready.isEmpty()) {
            Candidate choice = pick(ready, recentCreators, creatorTurns, sourceTurns, isWatched, null);
            ready.remove(choice);
            batch.add(choice);
            remember(choice.creator.sessionKey, recentCreators, creatorTurns, ++turn);
            sourceTurns.put(choice.source, turn);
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
        Map<String, ArrayDeque<Gallery>> starts = new LinkedHashMap<>();
        for (CreatorCatalog.FavoriteGroup group : groups) {
            CreatorGallerySpec spec = CreatorGallerySpec.from(group);
            String key = GalleryIndexWorker.resolvedKey(spec.sessionKey, spec.profileHint,
                    spec.cacheKey, spec.seedUrls, records);
            ArrayDeque<ProfileCursor> profiles = profiles(group, spec);
            unavailable |= profiles.isEmpty();
            // Spread the first requests across already linked providers, instead of
            // always starting a multi-source favorite at its display profile.
            ProfileCursor first = null;
            int fewest = Integer.MAX_VALUE;
            for (ProfileCursor cursor : profiles) {
                if (!available(cursor.source)) continue;
                ArrayDeque<Gallery> bucket = starts.get(cursor.source);
                int size = bucket == null ? 0 : bucket.size();
                if (size < fewest) { first = cursor; fewest = size; }
            }
            if (first != null) {
                profiles.remove(first);
                profiles.addFirst(first);
            }
            starts.computeIfAbsent(first == null ? "" : first.source, ignored -> new ArrayDeque<>())
                    .addLast(new Gallery(spec, key, profiles));
        }
        // Keep the shuffle within each source, even when one provider has far more favorites.
        while (!starts.isEmpty()) {
            for (ArrayDeque<Gallery> bucket : starts.values()) galleries.addLast(bucket.removeFirst());
            starts.values().removeIf(ArrayDeque::isEmpty);
        }
    }

    private boolean readCache(Gallery gallery, boolean afterIndexOrPage) {
        if (ready.size() >= RESERVOIR || refresh && !afterIndexOrPage && !gallery.profiles.isEmpty()) return false;
        String version = cacheVersion(gallery.record);
        boolean readIndex = !version.equals(gallery.cachedIndexVersion);
        boolean readWarm = !gallery.cacheRead;
        if (!readIndex && !readWarm) return false;
        int limit = Math.min(RESERVOIR, ready.size() + CACHE_PER_CREATOR);
        if (readIndex && gallery.record != null) {
            String session = gallery.record.optString("session");
            BunkrGallerySessionStore.Snapshot cached = BunkrGallerySessionStore.committedSnapshot(session);
            if (cached == null && !session.isEmpty()) cached = BunkrGallerySessionStore.restore(context, session);
            if (cached != null) add(gallery, cached.items, limit);
        }
        gallery.cachedIndexVersion = version;
        if (!readWarm) return true;
        gallery.cacheRead = true;
        BunkrGallerySessionStore.Snapshot warm =
                BunkrGallerySessionStore.restoreRecentCreator(context, gallery.spec.sessionKey);
        if (warm != null) add(gallery, warm.items, limit);
        for (String key : gallery.spec.memberSessionKeys) {
            if (ready.size() >= limit) break;
            BunkrGallerySessionStore.Snapshot member = BunkrGallerySessionStore.restoreRecentCreator(context, key);
            if (member != null) add(gallery, member.items, limit);
        }
        return true;
    }

    private static final class PageResult {
        static final PageResult INDEX_BUSY = new PageResult(Collections.emptyList(), false, false);
        final List<NativeContentItem> items;
        final boolean more, failed;

        PageResult(List<NativeContentItem> items, boolean more, boolean failed) {
            this.items = items;
            this.more = more;
            this.failed = failed;
        }
    }

    private PageResult fetchReservedPage(Gallery gallery, ProfileCursor cursor) {
        if (!GalleryIndexWorker.tryFollowingPage(context, gallery.indexKey)) return PageResult.INDEX_BUSY;
        try {
            return fetchPage(cursor);
        } finally {
            GalleryIndexWorker.releaseFollowingPage(context, gallery.indexKey);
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
            } else if ("onlyhaven".equals(cursor.source)) {
                OnlyHavenRepository.MediaPage page = loader == null ? cursor.profile.fetchOnlyHavenPage(context, cursor.page)
                        : loader.loadOnlyHaven(cursor.profile, cursor.page);
                result = new PageResult(page.items, page.hasNext, false);
            } else {
                FavoriteCreatorUpdateScanner.Profile profile = profileForPage(cursor);
                List<NativeContentItem> items = profile == null ? Collections.emptyList()
                        : loader == null ? profile.fetchPage(context, cursor.page)
                        : loader.load(profile, cursor.page);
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

    private FavoriteCreatorUpdateScanner.Profile profileForPage(ProfileCursor cursor) throws IOException {
        FavoriteCreatorUpdateScanner.Profile profile = cursor.profile;
        if (!"bunkr".equals(cursor.source) || BunkrRepository.isAlbumUrl(profile.item.url)) return profile;
        // Only legacy saved Bunkr routes need a lookup. The generic favorite scanner
        // picks the first similar album. Following needs one exact, unambiguous match.
        if (!available("bunkr") || profile.name.trim().isEmpty() || profile.name.contains("://")) return null;
        List<NativeContentItem> albums = loader == null
                ? new BunkrRepository().searchAlbums(context, profile.name, 1)
                : loader.searchBunkr(profile.name);
        NativeContentItem album = ShitTokFilteredIdentity.uniqueBunkr(profile.name, albums);
        if (album == null || Thread.currentThread().isInterrupted() || !available("bunkr")) return null;
        NativeContentItem verified = new NativeContentItem(NativeContentItem.KIND_CREATOR,
                profile.name, album.url, profile.item.imageUrl, "", "", "", "", profile.item.searchQuery);
        cursor.profile = new FavoriteCreatorUpdateScanner.Profile("bunkr", verified);
        return cursor.profile;
    }

    private void acceptPage(Gallery gallery, PageResult result, Predicate<NativeContentItem> watched) {
        ProfileCursor cursor = gallery.profiles.removeFirst();
        if (!result.failed) loadedPage = true;
        failed |= result.failed;
        int newRows = 0;
        for (NativeContentItem item : result.items)
            if (item != null && cursor.rows.add(CreatorUpdateIdentity.key(cursor.source, item))) newRows++;
        boolean filteredOnlyHavenPage = "onlyhaven".equals(cursor.source) && result.more && result.items.isEmpty();
        if (!filteredOnlyHavenPage) cursor.repeatedPages = newRows > 0 ? 0 : cursor.repeatedPages + 1;
        cursor.photoPages = result.items.stream().anyMatch(item -> item != null && item.isVideo())
                ? 0 : cursor.photoPages + 1;
        if (result.more && cursor.repeatedPages < 2 && cursor.photoPages < 3) {
            cursor.page++;
            gallery.profiles.addLast(cursor);
        }
        add(gallery, result.items, Math.min(RESERVOIR, ready.size() + BATCH_SIZE), watched);
    }

    private void add(Gallery gallery, List<NativeContentItem> items, int limit) {
        add(gallery, items, limit, null);
    }

    private void add(Gallery gallery, List<NativeContentItem> items, int limit, Predicate<NativeContentItem> watched) {
        List<NativeContentItem> ordered = orderPage(items);
        // A provider page can contain more than a whole batch. Check the bounded live
        // page before truncation so recent repeats don't displace its first unseen clip.
        // Cached snapshots may be much larger and are prioritized later, at emission.
        if (watched != null && ordered.size() > limit - ready.size()) {
            int scan = Math.min(ordered.size(), BATCH_SIZE * 4);
            List<NativeContentItem> window = ordered.subList(0, scan);
            Predicate<NativeContentItem> seen = memoizeWatched(watched);
            window.sort(Comparator.comparing(seen::test));
        }
        for (NativeContentItem item : ordered) {
            if (ready.size() >= limit) break;
            String provider = source(item);
            if (!available(provider)) { unavailable = true; continue; }
            String url = ShitTokContentIdentity.page(item.url);
            String post = CreatorUpdateIdentity.key(provider, item);
            String media = ShitTokContentIdentity.media(item.sourceMediaUrl);
            if (offered.contains(url) || offered.contains(post)
                    || (!media.isEmpty() && offered.contains(media))) continue;
            offered.add(url);
            offered.add(post);
            if (!media.isEmpty()) offered.add(media);
            while (offered.size() > 32768) offered.remove(offered.iterator().next());
            ready.add(new Candidate(item, gallery.spec, provider));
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
        return order(items, precedingCreators, "", watched);
    }

    static List<Candidate> order(List<Candidate> items, List<String> precedingCreators,
            String precedingSource, Predicate<NativeContentItem> watched) {
        ArrayDeque<String> recent = new ArrayDeque<>();
        Map<String, Long> turns = new LinkedHashMap<>();
        Map<String, Long> providers = new LinkedHashMap<>();
        long turn = 0;
        for (String key : precedingCreators) remember(key, recent, turns, ++turn);
        if (!precedingSource.isEmpty()) providers.put(precedingSource, ++turn);
        ArrayList<Candidate> remaining = new ArrayList<>(items);
        ArrayList<Candidate> result = new ArrayList<>(items.size());
        Predicate<NativeContentItem> isWatched = memoizeWatched(watched);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Candidate clip : items) counts.merge(clip.creator.sessionKey, 1, Integer::sum);
        while (!remaining.isEmpty()) {
            // Spending scarce alternatives first strands a run of repeats at
            // the end. Use a majority clip between them, never twice in a row.
            String majority = null;
            for (Map.Entry<String, Integer> entry : counts.entrySet()) {
                if (entry.getValue() > remaining.size() / 2 && !entry.getKey().equals(recent.peekLast())) {
                    majority = entry.getKey();
                    break;
                }
            }
            Candidate choice = pick(remaining, recent, turns, providers, isWatched, majority);
            remaining.remove(choice);
            counts.merge(choice.creator.sessionKey, -1, Integer::sum);
            result.add(choice);
            remember(choice.creator.sessionKey, recent, turns, ++turn);
            providers.put(choice.source, turn);
        }
        return result;
    }

    private static Predicate<NativeContentItem> memoizeWatched(Predicate<NativeContentItem> watched) {
        Map<String, Boolean> status = new java.util.HashMap<>();
        return item -> status.computeIfAbsent(item.url, ignored -> watched.test(item));
    }

    private static Candidate pick(List<Candidate> items, ArrayDeque<String> recent,
            Map<String, Long> turns, Map<String, Long> providers,
            Predicate<NativeContentItem> watched, String majority) {
        // Space recent creators furthest apart, then favor unseen and newer clips.
        // Preserve provider order on ties and keep watched clips eligible.
        return Collections.min(items, Comparator
                .comparing((Candidate item) -> majority != null && !majority.equals(item.creator.sessionKey))
                .thenComparingLong(item -> recent.contains(item.creator.sessionKey)
                        ? turns.get(item.creator.sessionKey) : 0L)
                .thenComparing(item -> watched.test(item.item))
                .thenComparingLong(item -> providers.getOrDefault(item.source, 0L))
                .thenComparingLong(item -> turns.getOrDefault(item.creator.sessionKey, 0L))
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
        String source = ShitTokAspectPriority.sourceKey(item);
        return source.endsWith("fapello.com") ? "fapello" : source;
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
        urls.addAll(spec.item.creatorProfileUrls);
        for (NativeContentItem member : group.members.values()) {
            urls.add(member.url);
            urls.addAll(member.creatorProfileUrls);
        }
        urls.addAll(spec.seedUrls);
        ArrayDeque<ProfileCursor> profiles = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        for (String url : urls) {
            if (url == null || url.trim().isEmpty() || !seen.add(CreatorUpdateIdentity.canonical(url))) continue;
            PawchiveRepository.Creator paw = PawchiveRepository.profile(url, spec.query);
            NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_CREATOR,
                    spec.item.title, url, spec.item.imageUrl, "", "", "", "", spec.query);
            String source = paw == null ? FavoriteCreatorUpdateScanner.profileSource(item) : "pawchive";
            if ("bunkr".equals(source) && !BunkrRepository.isAlbumUrl(url) && group.manual) continue;
            if (!source.isEmpty()) profiles.addLast(new ProfileCursor(source, item, paw));
        }
        if (profiles.isEmpty() && spec.item.url.isEmpty() && !spec.query.isEmpty())
            profiles.add(new ProfileCursor("fapello", spec.item, null));
        return profiles;
    }

    private static final class ProfileCursor {
        final String source;
        volatile FavoriteCreatorUpdateScanner.Profile profile;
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
        final String indexKey;
        final ArrayDeque<ProfileCursor> profiles;
        JSONObject record;
        String cachedIndexVersion = "";
        long indexWaitStarted = -1;
        boolean cacheRead, awaitingIndexCache;

        Gallery(CreatorGallerySpec spec, String indexKey, ArrayDeque<ProfileCursor> profiles) {
            this.spec = spec;
            this.indexKey = indexKey;
            this.profiles = profiles;
        }
    }
}
