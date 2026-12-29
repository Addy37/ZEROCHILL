package com.webapp.crazyshit;

import com.webapp.crazyshit.SmartCacheDiagnostics.Provider;
import com.webapp.crazyshit.SmartCacheDiagnostics.Stage;
import android.content.Context;
import android.os.SystemClock;

import java.io.IOException;
import java.util.Deque;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/** Incrementally combines Bunkr, Fapello, OnlyHaven and WikiFeet X media for OnlyFap. */
final class BunkrCreatorGalleryRepository {
    interface ProgressListener {
        /** Called on the fetching thread with newly accepted media. */
        void onItems(List<NativeContentItem> items);
    }
    private static final int MAX_SESSIONS = 4;
    private static final int MAX_SEARCH_PAGES = 5;
    private static final int MAX_DEEP_SEARCH_PAGES = 12;
    private static final int MAX_DUPLICATE_PAGES = 2;
    private static final int CURSOR_VERSION = 3;
    private static final int ALBUMS_PER_BATCH = 4;
    private static final int FAPELLO_MODELS_PER_BATCH = 2;
    private static final int FAPELLO_MODEL_LIMIT = 4;
    private static final int WIKIFEET_CREATORS_PER_BATCH = 2;
    private static final int WIKIFEET_CREATOR_LIMIT = 4;
    private static final int WIKIFEET_PAGE_SIZE = 24;
    private static final int ONLYHAVEN_CREATORS_PER_BATCH = 2;
    private static final int ONLYHAVEN_CREATOR_LIMIT = 4;
    private static final int ONLYHAVEN_PAGE_SIZE = 36;
    private static final int MAX_MERGED_DISCOVERY_QUERIES = 8;
    private static final int MERGED_SOURCE_LIMIT = 2;
    private static final int MAX_FAPELLO_PAGES = 250;
    private static final int MAX_SWEEP_PAGES_PER_PROFILE = 250;
    private static final long RATE_LIMIT_RETRY_MS = 2 * 60 * 1000L;
    private static final int MAX_MEDIA_ITEMS = 10_000;
    private static final long FAST_FIRST_PAINT_BUDGET_MS = 2_500L;
    private static final long ALBUM_BATCH_BUDGET_MS = 16_000L;
    private final long catalogBudgetMs;

    BunkrCreatorGalleryRepository() { this(32_000L); }

    BunkrCreatorGalleryRepository(long catalogBudgetMs) {
        this.catalogBudgetMs = catalogBudgetMs;
    }

    private static final ExecutorService ALBUM_IO = Executors.newFixedThreadPool(8);
    private static final LinkedHashMap<String, State> STATES =
            new LinkedHashMap<>(8, 0.75f, true);

    static final class Batch {
        final ArrayList<NativeContentItem> items;
        final boolean endReached;
        final FapelloSourceException fapelloFailure;
        boolean indexIncomplete;

        Batch(ArrayList<NativeContentItem> items, boolean endReached) {
            this(items, endReached, null);
        }

        Batch(
                ArrayList<NativeContentItem> items,
                boolean endReached,
                FapelloSourceException fapelloFailure
        ) {
            this.items = items;
            this.endReached = endReached;
            this.fapelloFailure = fapelloFailure;
        }
    }

    /** One bounded source batch. The caller commits items before saving the returned cursor. */
    static final class ReconcileBatch {
        final ArrayList<NativeContentItem> items;
        final String cursor;
        final boolean endReached;
        final boolean indexIncomplete;
        final boolean limitReached;
        final boolean sourceUnavailable;
        final long retryAfterMs;

        ReconcileBatch(ArrayList<NativeContentItem> items, String cursor, boolean endReached,
                boolean indexIncomplete, boolean limitReached, boolean sourceUnavailable,
                long retryAfterMs) {
            this.items = items;
            this.cursor = cursor;
            this.endReached = endReached;
            this.indexIncomplete = indexIncomplete;
            this.limitReached = limitReached;
            this.sourceUnavailable = sourceUnavailable;
            this.retryAfterMs = retryAfterMs;
        }
    }

    /**
     * Checks sources independently of the gallery's browsing cursor. A deep sweep keeps paging
     * through repeated media pages because those pages can precede unseen, nonchronological media.
     * The returned cursor is valid only after the caller has durably committed returned items.
     */
    ReconcileBatch fetchReconcilePage(Context context, String query, String profile, String title,
            List<String> names, List<String> urls, List<String> images, List<String> aliases,
            String priorCursor, boolean deep, java.util.function.BooleanSupplier allowed)
            throws IOException {
        return fetchReconcilePage(context, query, profile, title, names, urls, images, aliases,
                priorCursor, deep, allowed, java.util.Collections.emptySet());
    }

    ReconcileBatch fetchReconcilePage(Context context, String query, String profile, String title,
            List<String> names, List<String> urls, List<String> images, List<String> aliases,
            String priorCursor, boolean deep, java.util.function.BooleanSupplier allowed,
            Set<String> knownMedia)
            throws IOException {
        String cleanQuery = query == null ? "" : query.trim();
        if (cleanQuery.isEmpty()) throw new IOException("Creator name was missing");
        if (allowed != null && !allowed.getAsBoolean())
            return new ReconcileBatch(new ArrayList<>(), priorCursor == null ? "" : priorCursor,
                    false, false, false, false, 0);
        String sources = sweepSources(cleanQuery, profile, title, names, urls, aliases);
        State state = decodeCursor(priorCursor, cleanQuery);
        if (priorCursor != null && !priorCursor.isEmpty() && (state == null
                || !state.reconcileSweep || !sources.equals(state.sweepSources)
                || deep != state.deepSweep))
            throw new IOException("Creator source sweep cursor was invalid");
        if (state == null) {
            state = new State(cleanQuery);
            seedKnownProfiles(state, profile, title, names, urls, images, aliases);
            if ((urls != null && urls.size() > MAX_MERGED_DISCOVERY_QUERIES)
                    || (names != null && names.size() > MAX_MERGED_DISCOVERY_QUERIES)
                    || (aliases != null && aliases.size() > MAX_MERGED_DISCOVERY_QUERIES)) {
                state.indexIncomplete = true;
                state.coverageLimited = true;
            }
        }
        state.deepSweep = deep;
        state.reconcileSweep = true;
        // A completed CHECK may stop each source at its first fully known page. This is
        // intentionally separate from loadedMediaUrls: processed items still reach the caller
        // so changed metadata can be reconciled against the durable gallery.
        state.knownMedia = !deep && !state.indexIncomplete && knownMedia != null
                ? knownMedia : java.util.Collections.emptySet();
        state.sweepSources = sources;
        List<PawchiveRepository.Creator> paw = pawchiveProfiles(profile, title, urls);
        // The normal merged batch is already bounded by provider page counts and its media budget.
        Batch batch;
        try {
            batch = paw.isEmpty() ? fetchNextLocked(context, state, null)
                    : standalonePawchive(paw, profile, urls)
                        ? fetchPawchiveWithBunkr(context, state, paw.get(0), null)
                        : fetchGroupedPawchive(context, state, paw, null);
        } catch (IOException failure) {
            markRateLimit(state, failure);
            if (state.retryAfterMs <= 0) throw failure;
            return new ReconcileBatch(new ArrayList<>(), priorCursor == null ? "" : priorCursor,
                    false, true, false, true, state.retryAfterMs);
        }
        return new ReconcileBatch(batch.items, encodeCursor(state), batch.endReached,
                state.indexIncomplete, state.coverageLimited, state.sourceUnavailable,
                state.retryAfterMs);
    }

    // Only the background worker opts in. Parallel source tasks report to its live sample.
    private String diagnosticToken;
    void observeFailures(String token) { diagnosticToken = token; }

    private void recordFailure(State state, Provider provider, Stage stage, Throwable error) {
        ZeroChillDiagnostics.failure(ZeroChillDiagnostics.Area.ONLYFAP, provider, stage, error);
        if (diagnosticToken != null) SmartCacheFeedback.diagnose(diagnosticToken, provider, stage, error);
        if (!(provider == Provider.FAPELLO && stage == Stage.PAGE
                && error instanceof FapelloSourceException missing
                && missing.reason == FapelloSourceException.Reason.NOT_FOUND && missing.statusCode == 404))
            state.otherFailure = true;
        markRateLimit(state, error);
    }

    private static void markRateLimit(State state, Throwable failure) {
        if (!state.reconcileSweep) return;
        long delay = rateLimitDelay(failure);
        if (delay <= 0) return;
        state.sourceUnavailable = true;
        state.retryAfterMs = Math.max(state.retryAfterMs, delay);
    }

    static long rateLimitDelay(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof PawchiveRepository.RateLimited)
                return Math.max(RATE_LIMIT_RETRY_MS, ((PawchiveRepository.RateLimited) cause).delayMs);
            boolean limited = cause instanceof FapelloSourceException
                    && (((FapelloSourceException) cause).reason == FapelloSourceException.Reason.RATE_LIMITED
                    || ((FapelloSourceException) cause).statusCode == 429);
            if (cause instanceof org.jsoup.HttpStatusException)
                limited |= ((org.jsoup.HttpStatusException) cause).getStatusCode() == 429;
            String message = cause.getMessage();
            if (message != null) limited |= message.matches("(?is).*\\bHTTP\\s+429\\b.*");
            if (limited) return RATE_LIMIT_RETRY_MS;
        }
        return 0;
    }

    private static String sweepSources(String query, String profile, String title,
            List<String> names, List<String> urls, List<String> aliases) {
        String encoded = new org.json.JSONArray().put(query).put(profile).put(title)
                .put(new org.json.JSONArray(names == null ? new ArrayList<>() : names))
                .put(new org.json.JSONArray(urls == null ? new ArrayList<>() : urls))
                .put(new org.json.JSONArray(aliases == null ? new ArrayList<>() : aliases))
                .toString();
        return java.util.UUID.nameUUIDFromBytes(
                encoded.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    void reset(String sessionId, String query) {
        reset(sessionId, query, "", query);
    }

    void reset(String sessionId, String query, String sourceProfileUrl, String creatorName) {
        reset(sessionId, query, sourceProfileUrl, creatorName, null, null, null);
    }

    void reset(
            String sessionId,
            String query,
            String sourceProfileUrl,
            String creatorName,
            List<String> seedNames,
            List<String> seedUrls,
            List<String> seedImages
    ) {
        reset(sessionId, query, sourceProfileUrl, creatorName, seedNames, seedUrls, seedImages, null);
    }

    void reset(String sessionId, String query, String sourceProfileUrl, String creatorName,
               List<String> seedNames, List<String> seedUrls, List<String> seedImages, List<String> aliases) {
        if (sessionId == null || sessionId.trim().isEmpty()) return;
        synchronized (STATES) {
            State state = new State(query);
            seedKnownProfiles(
                    state,
                    sourceProfileUrl,
                    creatorName,
                    seedNames,
                    seedUrls,
                    seedImages,
                    aliases
            );
            STATES.put(sessionId, state);
            trimLocked();
        }
    }

    Batch fetchNext(Context context, String sessionId, String query) throws IOException {
        return fetchNext(context, sessionId, query, "", query);
    }

    Batch fetchNext(Context context, String sessionId, String query,
            String sourceProfileUrl, String creatorName) throws IOException {
        return fetchNext(context, sessionId, query, sourceProfileUrl, creatorName, null);
    }

    Batch fetchNext(Context context, String sessionId, String query,
            String sourceProfileUrl, String creatorName, ProgressListener listener) throws IOException {
        return fetchNext(
                context,
                sessionId,
                query,
                sourceProfileUrl,
                creatorName,
                null,
                null,
                null,
                listener
        );
    }

    Batch fetchNext(
            Context context,
            String sessionId,
            String query,
            String sourceProfileUrl,
            String creatorName,
            List<String> seedNames,
            List<String> seedUrls,
            List<String> seedImages,
            ProgressListener listener
    ) throws IOException {
        return fetchNext(context, sessionId, query, sourceProfileUrl, creatorName,
                seedNames, seedUrls, seedImages, null, listener);
    }

    Batch fetchNext(Context context, String sessionId, String query, String sourceProfileUrl,
                    String creatorName, List<String> seedNames, List<String> seedUrls,
                    List<String> seedImages, List<String> aliases, ProgressListener listener)
            throws IOException {
        return fetchNext(context, sessionId, query, sourceProfileUrl, creatorName,
                seedNames, seedUrls, seedImages, aliases, -1, listener);
    }

    Batch fetchNext(Context context, String sessionId, String query, String sourceProfileUrl,
                    String creatorName, List<String> seedNames, List<String> seedUrls,
                    List<String> seedImages, List<String> aliases, int seenPage, ProgressListener listener)
            throws IOException {
        if (sessionId == null || sessionId.isEmpty()) throw new IOException("Creator gallery session was missing");
        BunkrGallerySessionStore.PageAccess access = BunkrGallerySessionStore.pageAccess(sessionId);
        try {
            access.acquireForeground();
            try {
                BunkrGallerySessionStore.Snapshot shared = BunkrGallerySessionStore.committedSnapshot(sessionId);
                // An in-flight preparation batch can satisfy the same demand while browsing waits.
                if (shared != null && (shared.endReached || (seenPage >= 0 && shared.currentPage > seenPage))) {
                    Batch reused = new Batch(new ArrayList<>(), shared.endReached,
                            shared.items.isEmpty() ? missingProfileFailure(shared.cursor) : null);
                    reused.indexIncomplete = cursorIncomplete(shared.cursor);
                    ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.SESSION_REUSED, shared.items.size());
                    ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.GALLERY_END, shared.endReached ? 1 : 0);
                    return reused;
                }
                Batch batch = fetchNextPage(context, sessionId, query, sourceProfileUrl, creatorName,
                        seedNames, seedUrls, seedImages, aliases, listener);
                if (shared != null && GalleryIndexWorker.owns(context, shared.creatorQuery, sessionId)) {
                    BunkrGallerySessionStore.enqueueIndexCheckpoint(context, sessionId);
                }
                return batch;
            } finally {
                access.release();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new java.io.InterruptedIOException("Creator gallery request interrupted");
        } finally {
            BunkrGallerySessionStore.unpin(sessionId);
        }
    }

    // The caller holds page access for this session.
    Batch fetchNextPage(Context context, String sessionId, String query, String sourceProfileUrl,
                    String creatorName, List<String> seedNames, List<String> seedUrls,
                    List<String> seedImages, List<String> aliases, ProgressListener listener)
            throws IOException {
        List<PawchiveRepository.Creator> paw = pawchiveProfiles(sourceProfileUrl, creatorName, seedUrls);
        if (standalonePawchive(paw, sourceProfileUrl, seedUrls)) {
            State guard = state(context, sessionId, query);
            synchronized (guard) {
                Batch batch = fetchPawchiveWithBunkr(context, guard, paw.get(0), listener);
                batch.indexIncomplete = guard.indexIncomplete;
                saveCursor(context, sessionId, guard, batch);
                return batch;
            }
        }
        State state = state(context, sessionId, query);
        synchronized (state) {
            seedKnownProfiles(state, sourceProfileUrl, creatorName, seedNames, seedUrls, seedImages, aliases);
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.IDENTITY_ALIASES,
                    Provider.BUNKR, state.discoveryQueries.size());
            Batch batch;
            try {
                batch = paw.isEmpty() ? fetchNextLocked(context, state, listener)
                        : fetchGroupedPawchive(context, state, paw, listener);
            } catch (IOException failure) {
                // No page was committed. After a cooldown, restore the last committed
                // cursor instead of reusing flags from the failed discovery attempt.
                if (rateLimitDelay(failure) > 0) {
                    synchronized (STATES) { STATES.remove(sessionId, state); }
                }
                throw failure;
            }
            batch.indexIncomplete = state.indexIncomplete;
            saveCursor(context, sessionId, state, batch);
            return batch;
        }
    }

    private static List<PawchiveRepository.Creator> pawchiveProfiles(String profile, String name, List<String> urls) {
        LinkedHashMap<String, PawchiveRepository.Creator> profiles = new LinkedHashMap<>();
        PawchiveRepository.Creator first = PawchiveRepository.profile(profile, name);
        if (first != null) profiles.put(first.profileUrl(), first);
        if (urls != null) for (String url : urls) {
            if (profiles.size() >= MAX_MERGED_DISCOVERY_QUERIES) break;
            PawchiveRepository.Creator creator = PawchiveRepository.profile(url, name);
            if (creator != null) profiles.putIfAbsent(creator.profileUrl(), creator);
        }
        return new ArrayList<>(profiles.values());
    }

    private static boolean standalonePawchive(List<PawchiveRepository.Creator> paw, String profile, List<String> urls) {
        if (paw.size() != 1 || !PawchiveRepository.isProfile(profile)) return false;
        if (urls != null) for (String url : urls) {
            if (FapelloRepository.isModelUrl(url) || OnlyHavenRepository.isOnlyHavenUrl(url)
                    || WikiFeetRepository.isXProfileUrl(url) || BunkrRepository.isAlbumUrl(url)) return false;
        }
        return true;
    }

    /** Keep one bounded Pawchive request per mixed-source batch and save the current profile. */
    private Batch fetchGroupedPawchive(Context context, State state, List<PawchiveRepository.Creator> profiles,
            ProgressListener listener) throws IOException {
        int current = 0;
        for (int i = 1; i < profiles.size(); i++) {
            if (profiles.get(i).profileUrl().equals(state.pawProfile)) {
                current = i;
                break;
            }
        }
        PawchiveRepository.Creator paw = profiles.get(current);
        if (!paw.profileUrl().equals(state.pawProfile)) {
            state.pawProfile = paw.profileUrl();
            state.pawOffset = 0;
            state.pawFinished = false;
        }
        ArrayList<NativeContentItem> items = new ArrayList<>();
        IOException pawFailure = null;
        if (!state.pawFinished) {
            try {
                PawchiveRepository.GalleryPage page = new PawchiveRepository().galleryPage(paw, state.pawOffset);
                for (NativeContentItem item : page.items)
                    if (item != null && !item.url.isEmpty() && state.loadedMediaUrls.add(item.url)) items.add(item);
                state.indexIncomplete |= page.unresolvedDetails;
                state.pawOffset += PawchiveRepository.PAGE_SIZE;
                state.pawFinished = !page.hasMore || knownFrontier(state, page.items);
                if (state.reconcileSweep && !state.pawFinished && page.hasMore
                        && state.pawOffset / PawchiveRepository.PAGE_SIZE >= MAX_SWEEP_PAGES_PER_PROFILE) {
                    state.pawFinished = true;
                    state.indexIncomplete = true;
                    state.coverageLimited = true;
                }
                if (state.pawFinished && current + 1 < profiles.size()) {
                    state.pawProfile = profiles.get(current + 1).profileUrl();
                    state.pawOffset = 0;
                    state.pawFinished = false;
                }
                if (listener != null && !items.isEmpty()) listener.onItems(new ArrayList<>(items));
            } catch (IOException failure) { pawFailure = failure; recordFailure(state, Provider.PAWCHIVE, Stage.PAGE, failure); }
        }
        Batch other;
        try { other = fetchNextLocked(context, state, listener); }
        catch (IOException failure) {
            if (items.isEmpty()) throw failure;
            return new Batch(items, false);
        }
        items.addAll(other.items);
        if (pawFailure != null && items.isEmpty() && other.endReached) throw pawFailure;
        return new Batch(items, state.pawFinished && other.endReached, other.fapelloFailure);
    }

    // Pawchive's service/id is a storage identity, never a Bunkr search term.
    static String pawchiveBunkrQuery(PawchiveRepository.Creator creator) {
        if (creator == null) return "";
        String name = creator.name.trim();
        return name.length() >= 3 && !name.matches("[0-9]+")
                && !name.startsWith("pawchive:") ? name : "";
    }

    private Batch fetchPawchiveWithBunkr(Context context, State state, PawchiveRepository.Creator paw,
            ProgressListener listener) throws IOException {
        if (!paw.profileUrl().equals(state.pawProfile)) {
            state.pawProfile = paw.profileUrl();
            state.pawOffset = 0;
            state.pawFinished = false;
            // The other catalogs are intentionally excluded from this provider-specific lane.
            state.discoveryQueries.clear();
            state.verifiedHandles.clear();
            state.pending.clear();
            state.albumUrls.clear();
            state.nextSearchPage = 1;
            state.nextBunkrAlias = 1;
            state.searchFinished = false;
            state.bunkrSearchFailures = 0;
            String name = pawchiveBunkrQuery(paw);
            if (!name.isEmpty()) addDiscoveryQuery(state, name);
        }
        ArrayList<NativeContentItem> result = new ArrayList<>();
        IOException pawFailure = null;
        if (!state.pawFinished) {
            try {
                PawchiveRepository.GalleryPage page = new PawchiveRepository().galleryPage(paw, state.pawOffset);
                for (NativeContentItem item : page.items) {
                    if (item != null && !item.url.isEmpty() && state.loadedMediaUrls.add(item.url))
                        result.add(item);
                }
                state.indexIncomplete |= page.unresolvedDetails;
                state.pawOffset += PawchiveRepository.PAGE_SIZE;
                state.pawFinished = !page.hasMore || knownFrontier(state, page.items);
                if (state.reconcileSweep && !state.pawFinished && page.hasMore
                        && state.pawOffset / PawchiveRepository.PAGE_SIZE >= MAX_SWEEP_PAGES_PER_PROFILE) {
                    state.pawFinished = true;
                    state.indexIncomplete = true;
                    state.coverageLimited = true;
                }
                if (listener != null && !result.isEmpty()) listener.onItems(new ArrayList<>(result));
            } catch (IOException failure) {
                pawFailure = failure;
                recordFailure(state, Provider.PAWCHIVE, Stage.PAGE, failure);
            }
        }

        // Deliver Pawchive immediately, then reuse the existing confirmed-album search and pagination.
        // Limit supplementary work per batch; a Bunkr outage must never hide a native Pawchive page.
        if (!Thread.currentThread().isInterrupted() && !state.discoveryQueries.isEmpty()) {
            Context app = context.getApplicationContext();
            try {
                loadAlbumsIfNeeded(app, state);
                state.bunkrSearchFailures = 0;
            } catch (IOException failure) {
                recordFailure(state, Provider.BUNKR, Stage.DISCOVERY, failure);
                if (++state.bunkrSearchFailures >= 2) {
                    state.indexIncomplete = true;
                    state.sourceUnavailable = true;
                    state.searchFinished = true;
                    state.nextBunkrAlias = state.discoveryQueries.size();
                }
            }
            BatchWork work = new BatchWork();
            for (int i = 0; i < 2 && !state.pending.isEmpty(); i++) requestAlbum(app, state, work);
            long deadline = SystemClock.elapsedRealtime() + ALBUM_BATCH_BUDGET_MS;
            try {
                while (!work.requests.isEmpty()) {
                    long remaining = deadline - SystemClock.elapsedRealtime();
                    if (remaining <= 0) break;
                    Future<MediaPage> future = work.completed.poll(remaining, TimeUnit.MILLISECONDS);
                    if (future == null) break;
                    applyCompletedPage(state, work, future, listener, app);
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                for (Future<MediaPage> future : new ArrayList<>(work.requests.keySet())) {
                    if (future.isDone() || !future.cancel(true)) applyCompletedPage(state, work, future, listener, null);
                    else {
                        work.requests.remove(future).onFailure.accept(new TimeoutException("Bunkr album timed out"));
                    }
                }
            }
            result.addAll(work.bunkrItems);
        } else if (state.discoveryQueries.isEmpty()) state.searchFinished = true;

        if (pawFailure != null && result.isEmpty()) throw pawFailure;
        boolean bunkrFinished = state.searchFinished && state.pending.isEmpty()
                && state.nextBunkrAlias >= state.discoveryQueries.size();
        return new Batch(result, state.pawFinished && bunkrFinished);
    }

    private Batch fetchNextLocked(Context context, State state, ProgressListener listener) throws IOException {
        if (state.finished()) return new Batch(new ArrayList<>(), true, visibleFailure(state));

        Context appContext = context.getApplicationContext();

        // All catalog discovery runs concurrently. If we already know a creator profile from
        // the tapped card or a restored cursor, use that known profile as a fast lane while the
        // broader catalogs keep loading in parallel.
        boolean bunkrReady = !state.pending.isEmpty();
        boolean fapelloReady = !state.fapelloPending.isEmpty();
        boolean wikiFeetReady = !state.wikiFeetPending.isEmpty();
        boolean onlyHavenReady = !state.onlyHavenPending.isEmpty();
        long catalogDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(catalogBudgetMs);
        Catalog wikiCatalog = new Catalog(appContext, state, Provider.WIKIFEET_X);
        Catalog havenCatalog = new Catalog(appContext, state, Provider.ONLYHAVEN);
        Catalog fapelloCatalog = new Catalog(appContext, state, Provider.FAPELLO);
        Catalog bunkrCatalog = new Catalog(appContext, state, Provider.BUNKR);

        BatchWork batch = new BatchWork();
        Set<Catalog> pendingCatalogs = new LinkedHashSet<>(
                Arrays.asList(bunkrCatalog, fapelloCatalog, wikiCatalog, havenCatalog));
        Map<Catalog, IOException> catalogErrors = new LinkedHashMap<>();
        long deadline = 0L;
        try {
            if (listener != null) {
                runFastFirstPaint(context, state, listener, batch, catalogDeadline,
                        bunkrCatalog, fapelloCatalog, wikiCatalog, havenCatalog,
                        bunkrReady, fapelloReady, wikiFeetReady, onlyHavenReady);
            }
            while (!pendingCatalogs.isEmpty() || !batch.requests.isEmpty()) {
                for (Iterator<Catalog> catalogs = pendingCatalogs.iterator();
                        catalogs.hasNext(); ) {
                    Catalog catalog = catalogs.next();
                    if (!catalog.collect(state, System.nanoTime() >= catalogDeadline)) continue;
                    catalogErrors.put(catalog, catalog.error);
                    catalogs.remove();
                    if (catalog == bunkrCatalog) {
                        for (int i = batch.inFlight(MediaSource.BUNKR);
                                i < ALBUMS_PER_BATCH && !state.pending.isEmpty(); i++) {
                            requestAlbum(appContext, state, batch);
                        }
                    } else if (catalog == fapelloCatalog) {
                        for (int i = batch.inFlight(MediaSource.FAPELLO);
                                i < FAPELLO_MODELS_PER_BATCH && !state.fapelloPending.isEmpty(); i++) {
                            requestFapello(context, state, batch);
                        }
                    } else if (catalog == havenCatalog) {
                        for (int i = batch.inFlight(MediaSource.ONLYHAVEN);
                                i < ONLYHAVEN_CREATORS_PER_BATCH && !state.onlyHavenPending.isEmpty(); i++) {
                            requestOnlyHaven(appContext, state, batch);
                        }
                    } else {
                        for (int i = batch.inFlight(MediaSource.WIKIFEET_X);
                                i < WIKIFEET_CREATORS_PER_BATCH && !state.wikiFeetPending.isEmpty(); i++) {
                            requestWikiFeet(appContext, state, batch);
                        }
                    }
                }

                if (pendingCatalogs.isEmpty() && batch.requests.isEmpty()) break;
                // Accept ready pages while other sources are still discovering profiles.
                // The existing media budget starts once all catalogs have returned.
                long wait = 60L;
                if (pendingCatalogs.isEmpty()) {
                    if (deadline == 0L) deadline = SystemClock.elapsedRealtime() + ALBUM_BATCH_BUDGET_MS;
                    wait = deadline - SystemClock.elapsedRealtime();
                    if (wait <= 0L) break;
                }
                Future<MediaPage> future = batch.completed.poll(wait, TimeUnit.MILLISECONDS);
                if (future != null) {
                    applyCompletedPage(state, batch, future, listener, appContext);
                } else if (pendingCatalogs.isEmpty()) {
                    break;
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            for (Catalog catalog : pendingCatalogs) catalog.cancel();
            for (Future<MediaPage> future : new ArrayList<>(batch.requests.keySet())) {
                if (future.isDone() || !future.cancel(true)) {
                    applyCompletedPage(state, batch, future, listener, null);
                } else {
                    batch.requests.remove(future).onFailure.accept(
                            new TimeoutException("Creator media request timed out"));
                }
            }
        }

        ArrayList<NativeContentItem> result = listener == null
                ? interleave(batch.bunkrItems, batch.fapelloItems, batch.onlyHavenItems, batch.wikiFeetItems)
                : batch.progressiveItems;

        if (state.loadedMediaUrls.size() >= MAX_MEDIA_ITEMS) {
            state.indexIncomplete = true;
            state.coverageLimited = true;
            state.pending.clear();
            state.fapelloPending.clear();
            state.wikiFeetPending.clear();
            state.onlyHavenPending.clear();
            state.searchFinished = true;
            state.nextBunkrAlias = state.discoveryQueries.size();
            state.fapelloCatalogLoaded = true;
            state.wikiFeetXCatalogLoaded = true;
            state.onlyHavenCatalogLoaded = true;
        }
        if (result.isEmpty() && state.loadedMediaUrls.isEmpty() && catalogErrors.size() == 4
                && !catalogErrors.containsValue(null)) {
            throw catalogFailure(catalogErrors.values());
        }
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.GALLERY_BATCH,
                Provider.BUNKR, batch.bunkrItems.size());
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.GALLERY_BATCH,
                Provider.FAPELLO, batch.fapelloItems.size());
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.GALLERY_BATCH,
                Provider.ONLYHAVEN, batch.onlyHavenItems.size());
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.GALLERY_BATCH,
                Provider.WIKIFEET_X, batch.wikiFeetItems.size());
        return new Batch(result, state.finished(), visibleFailure(state));
    }

    /** The worker inspects the cause chain for cooldowns. Preserve the longest one on total failure. */
    static IOException catalogFailure(Iterable<IOException> errors) {
        IOException limited = null;
        long longest = 0;
        for (IOException error : errors) {
            long delay = rateLimitDelay(error);
            if (delay > longest) {
                longest = delay;
                limited = error;
            }
        }
        IOException failure = new IOException("OnlyFap sources could not be reached", limited);
        for (IOException error : errors) if (error != limited) failure.addSuppressed(error);
        return failure;
    }

    private void runFastFirstPaint(
            Context context, State state, ProgressListener listener, BatchWork batch, long catalogDeadline,
            Catalog bunkrCatalog, Catalog fapelloCatalog, Catalog wikiCatalog, Catalog havenCatalog,
            boolean bunkrReady, boolean fapelloReady, boolean wikiFeetReady, boolean onlyHavenReady
    ) {
        boolean bunkrStarted = false;
        boolean fapelloStarted = false;
        boolean wikiFeetStarted = false;
        boolean onlyHavenStarted = false;

        long deadline = Math.min(catalogDeadline,
                System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(FAST_FIRST_PAINT_BUDGET_MS));
        while (batch.progressiveItems.isEmpty()) {
            if (!bunkrStarted && (bunkrReady || bunkrCatalog.collect(state, false)) && !state.pending.isEmpty()) {
                requestAlbum(context.getApplicationContext(), state, batch);
                bunkrStarted = true;
            }
            if (!fapelloStarted && (fapelloReady || fapelloCatalog.collect(state, false)) && !state.fapelloPending.isEmpty()) {
                requestFapello(context, state, batch);
                fapelloStarted = true;
            }
            if (!onlyHavenStarted && (onlyHavenReady || havenCatalog.collect(state, false)) && !state.onlyHavenPending.isEmpty()) {
                requestOnlyHaven(context.getApplicationContext(), state, batch);
                onlyHavenStarted = true;
            }
            if (!wikiFeetStarted && (wikiFeetReady || wikiCatalog.collect(state, false)) && !state.wikiFeetPending.isEmpty()) {
                requestWikiFeet(context.getApplicationContext(), state, batch);
                wikiFeetStarted = true;
            }

            long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (remaining <= 0L || batch.requests.isEmpty()
                    && bunkrCatalog.collect(state, false) && fapelloCatalog.collect(state, false)
                    && wikiCatalog.collect(state, false) && havenCatalog.collect(state, false)) break;
            try {
                Future<MediaPage> future = batch.completed.poll(Math.min(remaining, 60L),
                        TimeUnit.MILLISECONDS);
                if (future != null) applyCompletedPage(state, batch, future, listener, context);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void requestAlbum(Context context, State state, BatchWork batch) {
        AlbumCursor cursor = state.pending.removeFirst();
        batch.submit(MediaSource.BUNKR, () -> MediaPage.album(new AlbumPage(cursor,
                new BunkrRepository().fetchAlbum(context, cursor.albumUrl, cursor.nextPage), null)),
                error -> { recordFailure(state, Provider.BUNKR, Stage.PAGE, error); retry(state, cursor); });
    }

    private void requestFapello(Context context, State state, BatchWork batch) {
        FapelloCursor cursor = state.fapelloPending.removeFirst();
        batch.submit(MediaSource.FAPELLO, () -> MediaPage.fapello(fetchFapelloPage(context, cursor)),
                error -> {
                    recordFailure(state, Provider.FAPELLO, Stage.PAGE, error);
                    state.lastFapelloFailure = fapelloFailure(error);
                    retryFapello(state, cursor);
                });
    }

    private void requestOnlyHaven(Context context, State state, BatchWork batch) {
        OnlyHavenCursor cursor = state.onlyHavenPending.removeFirst();
        batch.submit(MediaSource.ONLYHAVEN, () -> MediaPage.onlyHaven(new OnlyHavenPage(cursor,
                new OnlyHavenRepository().fetchCreatorMediaPage(
                        context, cursor.creator, cursor.nextPage, ONLYHAVEN_PAGE_SIZE), null)),
                error -> { recordFailure(state, Provider.ONLYHAVEN, Stage.PAGE, error); retryOnlyHaven(state, cursor); });
    }

    private void requestWikiFeet(Context context, State state, BatchWork batch) {
        WikiFeetCursor cursor = state.wikiFeetPending.removeFirst();
        batch.submit(MediaSource.WIKIFEET_X, () -> MediaPage.wikiFeet(new WikiFeetPage(cursor,
                new WikiFeetRepository().fetchCreatorMedia(
                        context, cursor.creator, cursor.nextPage, WIKIFEET_PAGE_SIZE), null)),
                error -> { recordFailure(state, Provider.WIKIFEET_X, Stage.PAGE, error); retryWikiFeet(state, cursor); });
    }

    private void applyCompletedPage(State state, BatchWork batch, Future<MediaPage> future,
            ProgressListener listener, Context continuation) {
        PageRequest request = batch.requests.remove(future);
        MediaPage page;
        try {
            page = future.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            request.onFailure.accept(interrupted);
            return;
        } catch (Exception error) {
            request.onFailure.accept(error);
            return;
        }

        ArrayList<NativeContentItem> items;
        int before;
        if (page.albumPage != null) {
            items = batch.bunkrItems;
            before = items.size();
            applyPage(state, items, page.albumPage);
        } else if (page.fapelloPage != null) {
            // A selected profile and a parallel alias search can resolve to the
            // same replacement. Only the gallery owner may claim its first page.
            if (page.fapelloPage.replacement) {
                FapelloCursor recovered = page.fapelloPage.cursor;
                if (state.fapelloModelUrls.add(recovered.model.url)) {
                    state.fapelloPending.addFirst(recovered);
                    // During final drain, save the pending cursor for the next batch.
                    if (continuation != null) requestFapello(continuation, state, batch);
                }
                return;
            }
            items = batch.fapelloItems;
            before = items.size();
            applyFapelloPage(state, items, page.fapelloPage);
        } else if (page.onlyHavenPage != null) {
            items = batch.onlyHavenItems;
            before = items.size();
            applyOnlyHavenPage(state, items, page.onlyHavenPage);
        } else {
            items = batch.wikiFeetItems;
            before = items.size();
            applyWikiFeetPage(state, items, page.wikiFeetPage);
        }
        if (listener != null && items.size() > before) {
            ArrayList<NativeContentItem> added = new ArrayList<>(items.subList(before, items.size()));
            batch.progressiveItems.addAll(added);
            listener.onItems(added);
        }
    }

    /**
     * Catalog HTTP calls may outlive cancellation. Each provider works only on its own
     * discovery inputs. The thread holding the gallery lock publishes completed work
     * once, without copying the media history or replacing already advanced page cursors.
     */
    private final class Catalog {
        final Provider provider;
        private State draft;
        private Future<?> request;
        private IOException error;

        Catalog(Context context, State state, Provider provider) {
            this.provider = provider;
            if (provider == Provider.BUNKR && (!state.pending.isEmpty()
                    || state.searchFinished && state.nextBunkrAlias >= state.discoveryQueries.size())
                    || provider == Provider.FAPELLO && state.fapelloCatalogLoaded
                    || provider == Provider.ONLYHAVEN && state.onlyHavenCatalogLoaded
                    || provider == Provider.WIKIFEET_X && state.wikiFeetXCatalogLoaded) return;
            State work = new State(state.query);
            work.discoveryQueries.addAll(state.discoveryQueries);
            work.verifiedHandles.addAll(state.verifiedHandles);
            switch (provider) {
                case BUNKR:
                    work.albumUrls.addAll(state.albumUrls);
                    work.nextSearchPage = state.nextSearchPage;
                    work.nextBunkrAlias = state.nextBunkrAlias;
                    work.searchFinished = state.searchFinished;
                    work.reconcileSweep = state.reconcileSweep;
                    work.deepSweep = state.deepSweep;
                    break;
                case FAPELLO: work.fapelloModelUrls.addAll(state.fapelloModelUrls); break;
                case ONLYHAVEN: work.onlyHavenProfileUrls.addAll(state.onlyHavenProfileUrls); break;
                case WIKIFEET_X: work.wikiFeetProfileUrls.addAll(state.wikiFeetProfileUrls); break;
                default: throw new IllegalArgumentException("Unknown creator source");
            }
            draft = work;
            request = ALBUM_IO.submit(() -> {
                switch (provider) {
                    case BUNKR: loadAlbumsIfNeeded(context, work); break;
                    case FAPELLO: loadFapelloModelsIfNeeded(context, work); break;
                    case ONLYHAVEN: loadOnlyHavenCatalog(context, work); break;
                    case WIKIFEET_X: loadWikiFeetCatalog(context, work); break;
                    default: throw new IllegalStateException();
                }
                return null;
            });
        }

        void cancel() {
            if (request != null) request.cancel(true);
        }

        boolean collect(State state, boolean expired) {
            if (request == null) return true;
            if (!request.isDone() && !expired) return false;
            boolean timedOut = !request.isDone() && request.cancel(true);
            if (timedOut) {
                error = new java.net.SocketTimeoutException("Creator discovery timed out");
            } else {
                try {
                    request.get();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                } catch (java.util.concurrent.ExecutionException failed) {
                    Throwable cause = failed.getCause();
                    error = cause instanceof IOException io ? io : new IOException("Creator discovery failed", cause);
                }
            }
            request = null;
            if (error != null) recordFailure(state, provider, Stage.DISCOVERY, error);
            // The concurrent queues contain only complete, newly discovered cursors.
            // Keep earlier aliases after a timeout, but don't copy mutable counters from
            // a cancelled worker. A foreground page may already have recovered the URL.
            switch (provider) {
                case BUNKR:
                    for (AlbumCursor cursor : draft.pending)
                        if (state.albumUrls.add(cursor.albumUrl)) state.pending.addLast(cursor);
                    if (!timedOut) {
                        state.nextSearchPage = draft.nextSearchPage;
                        state.searchFinished = draft.searchFinished;
                        state.nextBunkrAlias = draft.nextBunkrAlias;
                        state.indexIncomplete |= draft.indexIncomplete;
                        state.coverageLimited |= draft.coverageLimited;
                    }
                    if (error == null) state.bunkrSearchFailures = 0;
                    else if (++state.bunkrSearchFailures >= 2) {
                        state.searchFinished = true;
                        state.nextBunkrAlias = state.discoveryQueries.size();
                        state.indexIncomplete = state.sourceUnavailable = true;
                    }
                    break;
                case FAPELLO:
                    for (FapelloCursor cursor : draft.fapelloPending)
                        if (state.fapelloModelUrls.add(cursor.model.url)) state.fapelloPending.addLast(cursor);
                    if (error == null) {
                        state.fapelloCatalogLoaded = true;
                        state.fapelloSearchFailures = 0;
                    } else {
                        state.lastFapelloFailure = fapelloFailure(error);
                        boolean retryable = retryableFapello(state.lastFapelloFailure);
                        if (++state.fapelloSearchFailures >= 2 || !retryable) {
                            state.fapelloCatalogLoaded = state.indexIncomplete = true;
                            if (retryable) state.sourceUnavailable = true;
                        }
                    }
                    break;
                case ONLYHAVEN:
                    for (OnlyHavenCursor cursor : draft.onlyHavenPending)
                        if (state.onlyHavenProfileUrls.add(cursor.creator.url)) state.onlyHavenPending.addLast(cursor);
                    if (error == null) {
                        state.onlyHavenCatalogLoaded = true;
                        state.onlyHavenSearchFailures = 0;
                    } else if (++state.onlyHavenSearchFailures >= 2)
                        state.onlyHavenCatalogLoaded = state.indexIncomplete = state.sourceUnavailable = true;
                    break;
                case WIKIFEET_X:
                    for (WikiFeetCursor cursor : draft.wikiFeetPending)
                        if (state.wikiFeetProfileUrls.add(cursor.creator.url)) state.wikiFeetPending.addLast(cursor);
                    if (error == null) {
                        state.wikiFeetXCatalogLoaded = true;
                        state.wikiFeetXSearchFailures = 0;
                    } else if (++state.wikiFeetXSearchFailures >= 2)
                        state.wikiFeetXCatalogLoaded = state.indexIncomplete = state.sourceUnavailable = true;
                    break;
                default: throw new IllegalStateException();
            }
            draft = null;
            return true;
        }
    }

    private void loadAlbumsIfNeeded(Context context, State state) throws IOException {
        if (state.discoveryQueries.isEmpty()) {
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.IDENTITY_ALIASES, Provider.BUNKR, 0);
            state.searchFinished = true;
            return;
        }
        BunkrRepository repository = new BunkrRepository();
        List<String> queries = new ArrayList<>(state.discoveryQueries);
        int searchLimit = state.reconcileSweep && state.deepSweep
                ? MAX_DEEP_SEARCH_PAGES : MAX_SEARCH_PAGES;
        for (int attempt = 0; state.pending.isEmpty() && attempt < 2; attempt++) {
            if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
            if (!state.searchFinished) {
                int page = state.nextSearchPage;
                ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.BUNKR_SEARCH_PAGE, Provider.BUNKR, page);
                ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.NUMBERED_HANDLE, Provider.BUNKR, queries.get(0).matches(".*-[0-9]{1,3}$") ? 1 : 0);
                List<NativeContentItem> albums = repository.searchAlbums(context, queries.get(0), page);
                state.nextSearchPage = page + 1;
                state.searchFinished = albums == null || albums.isEmpty() || page >= searchLimit;
                // A bounded discovery window is not proof that the source has no more results.
                if (page >= searchLimit && albums != null && !albums.isEmpty()) {
                    state.indexIncomplete = true;
                    state.coverageLimited = true;
                }
                addBunkrAlbums(state, albums);
            } else if (state.nextBunkrAlias < queries.size()) {
                ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.BUNKR_SEARCH_PAGE, Provider.BUNKR, 1);
                ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.NUMBERED_HANDLE, Provider.BUNKR, queries.get(state.nextBunkrAlias).matches(".*-[0-9]{1,3}$") ? 1 : 0);
                List<NativeContentItem> albums = repository.searchAlbums(
                        context, queries.get(state.nextBunkrAlias), 1);
                state.nextBunkrAlias++;
                addBunkrAlbums(state, albums);
            } else {
                break;
            }
        }
    }

    private void addBunkrAlbums(State state, List<NativeContentItem> albums) {
        int accepted = 0, rejected = 0, duplicates = 0;
        if (albums != null) for (NativeContentItem album : albums) {
            if (!confirmedAlbum(album, state.discoveryQueries)) { rejected++; continue; }
            if (state.albumUrls.add(album.url)) {
                state.pending.addLast(new AlbumCursor(album.url));
                accepted++;
            } else duplicates++;
        }
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.ALBUMS_RETURNED, Provider.BUNKR, albums == null ? 0 : albums.size());
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.ALBUMS_ACCEPTED, Provider.BUNKR, accepted);
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.ALBUMS_REJECTED, Provider.BUNKR, rejected);
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.ALBUMS_DUPLICATE, Provider.BUNKR, duplicates);
    }

    static boolean confirmedAlbum(NativeContentItem album, Iterable<String> identities) {
        if (album == null || !BunkrRepository.isAlbumUrl(album.url)) return false;
        for (String identity : identities) {
            if (CreatorGalleryMatch.albumMatches(album.title, identity)) return true;
        }
        return false;
    }

    private void loadFapelloModelsIfNeeded(Context context, State state) throws IOException {
        if (state.fapelloCatalogLoaded) return;
        FapelloRepository repository = new FapelloRepository();
        int index = 0;
        for (String query : state.discoveryQueries) {
            if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
            int limit = index++ == 0 ? FAPELLO_MODEL_LIMIT : MERGED_SOURCE_LIMIT;
            List<FapelloRepository.Model> models = repository.searchGalleryModels(context, query, limit);
            if (models == null) continue;
            int accepted = 0;
            for (FapelloRepository.Model model : models) {
                if (model == null || !FapelloRepository.isModelUrl(model.url)
                        || state.verifiedHandles.contains(CreatorGalleryMatch.handle(query))
                            && CreatorGalleryMatch.fapelloRank(model, query) != CreatorGalleryMatch.HANDLE
                        || !state.fapelloModelUrls.add(model.url)) continue;
                state.fapelloPending.addLast(new FapelloCursor(model));
                if (++accepted >= limit) break;
            }
        }
        state.fapelloCatalogLoaded = true;
    }

    private void loadOnlyHavenCatalog(Context context, State state) throws IOException {
        if (state.onlyHavenCatalogLoaded) return;
        OnlyHavenRepository repository = new OnlyHavenRepository();
        int index = 0;
        for (String query : state.discoveryQueries) {
            if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
            int limit = index++ == 0 ? ONLYHAVEN_CREATOR_LIMIT : MERGED_SOURCE_LIMIT;
            List<OnlyHavenRepository.Creator> creators =
                    repository.searchGalleryCreators(context, query, limit);
            if (creators == null) continue;
            int accepted = 0;
            for (OnlyHavenRepository.Creator creator : creators) {
                if (creator == null || !OnlyHavenRepository.isOnlyHavenUrl(creator.url)
                        || state.verifiedHandles.contains(CreatorGalleryMatch.handle(query))
                            && CreatorGalleryMatch.onlyHavenRank(creator, query) != CreatorGalleryMatch.HANDLE
                        || !state.onlyHavenProfileUrls.add(creator.url)) continue;
                state.onlyHavenPending.addLast(new OnlyHavenCursor(creator));
                if (++accepted >= limit) break;
            }
        }
        state.onlyHavenCatalogLoaded = true;
        state.onlyHavenSearchFailures = 0;
    }

    private void loadWikiFeetCatalog(Context context, State state) throws IOException {
        if (state.wikiFeetXCatalogLoaded) return;
        WikiFeetRepository repository = new WikiFeetRepository();
        int index = 0;
        for (String query : state.discoveryQueries) {
            if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
            int limit = index++ == 0 ? WIKIFEET_CREATOR_LIMIT : MERGED_SOURCE_LIMIT;
            for (WikiFeetRepository.Creator creator : repository.searchConfirmedCreators(context, query, limit)) {
                if (creator == null || !WikiFeetRepository.isXProfileUrl(creator.url)
                        || state.verifiedHandles.contains(CreatorGalleryMatch.handle(query))
                            && !CreatorGalleryMatch.exactHandle(query, creator.profileHandle)
                        || !state.wikiFeetProfileUrls.add(creator.url)) continue;
                state.wikiFeetPending.addLast(new WikiFeetCursor(creator));
            }
        }
        state.wikiFeetXCatalogLoaded = true;
        state.wikiFeetXSearchFailures = 0;
    }

    private void applyPage(
            State state,
            ArrayList<NativeContentItem> destination,
            AlbumPage page
    ) {
        if (page == null || page.cursor == null) return;
        if (page.error != null) {
            recordFailure(state, Provider.BUNKR, Stage.PAGE, page.error);
            retry(state, page.cursor);
            return;
        }
        if (page.items == null || page.items.isEmpty()) {
            if (page.cursor.nextPage == 1) retry(state, page.cursor);
            return;
        }

        int added = 0;
        for (NativeContentItem item : page.items) {
            if (item == null || item.url == null || item.url.isEmpty() ||
                    !state.loadedMediaUrls.add(item.url)) continue;
            destination.add(item);
            added++;
            if (state.loadedMediaUrls.size() >= MAX_MEDIA_ITEMS) break;
        }
        page.cursor.duplicatePages = duplicatePages(page.cursor.duplicatePages, added);
        if (!knownFrontier(state, page.items)
                && (state.reconcileSweep || page.cursor.duplicatePages <= MAX_DUPLICATE_PAGES)
                && state.loadedMediaUrls.size() < MAX_MEDIA_ITEMS
                && (!state.reconcileSweep || page.cursor.nextPage < MAX_SWEEP_PAGES_PER_PROFILE)) {
            page.cursor.failures = 0;
            page.cursor.nextPage++;
            state.pending.addLast(page.cursor);
        } else if (state.reconcileSweep && !knownFrontier(state, page.items)
                && page.cursor.nextPage >= MAX_SWEEP_PAGES_PER_PROFILE) {
            state.indexIncomplete = true;
            state.coverageLimited = true;
        }
    }

    private static int duplicatePages(int previous, int added) {
        return added == 0 ? previous + 1 : 0;
    }

    private static boolean knownFrontier(State state, List<NativeContentItem> items) {
        if (!state.reconcileSweep || state.deepSweep || state.indexIncomplete
                || state.knownMedia.isEmpty() || items == null || items.isEmpty()) return false;
        boolean sawMedia = false;
        for (NativeContentItem item : items) {
            if (item == null || item.url == null || item.url.isEmpty()) continue;
            sawMedia = true;
            if (!state.knownMedia.contains(item.url)) return false;
        }
        return sawMedia;
    }

    private void retry(State state, AlbumCursor cursor) {
        if (cursor == null) return;
        cursor.failures++;
        if (cursor.failures <= 1) state.pending.addLast(cursor);
        else { state.indexIncomplete = true; state.sourceUnavailable = true; }
    }

    private FapelloPage fetchFapelloPage(Context context, FapelloCursor cursor) {
        FapelloRepository repository = new FapelloRepository();
        try {
            return new FapelloPage(cursor,
                    repository.fetchGalleryModelMediaPage(context, cursor.model, cursor.nextPage), null);
        } catch (Exception error) {
            if (!cursor.selectedProfile || cursor.nextPage != 1
                    || fapelloFailure(error).reason != FapelloSourceException.Reason.NOT_FOUND
                    || Thread.currentThread().isInterrupted()) {
                return new FapelloPage(cursor, null, error);
            }
            try {
                FapelloRepository.Model replacement = repository.findReplacementProfile(context, cursor.model);
                if (replacement == null) return new FapelloPage(cursor, null, error);
                return new FapelloPage(new FapelloCursor(replacement));
            } catch (Exception recoveryFailure) {
                return new FapelloPage(cursor, null, error);
            }
        }
    }

    private void applyFapelloPage(
            State state,
            ArrayList<NativeContentItem> destination,
            FapelloPage page
    ) {
        if (page == null || page.cursor == null) return;
        if (page.error != null) {
            recordFailure(state, Provider.FAPELLO, Stage.PAGE, page.error);
            state.lastFapelloFailure = fapelloFailure(page.error);
            if (page.cursor.selectedProfile && page.cursor.nextPage == 1
                    && state.lastFapelloFailure.reason == FapelloSourceException.Reason.NOT_FOUND
                    && state.lastFapelloFailure.statusCode == 404)
                state.missingProfileAt = System.currentTimeMillis();
            retryFapello(state, page.cursor);
            return;
        }
        FapelloRepository.MediaPage media = page.media;
        if (media == null) {
            state.lastFapelloFailure = new FapelloSourceException(
                    FapelloSourceException.Reason.MALFORMED,
                    "Fapello returned no media page"
            );
            if (diagnosticToken != null) SmartCacheFeedback.diagnose(diagnosticToken,
                    Provider.FAPELLO, Stage.PAGE, state.lastFapelloFailure);
            return;
        }
        state.lastFapelloFailure = null;
        state.fapelloModelUrls.add(page.cursor.model.url);

        int added = 0;
        for (NativeContentItem item : media.items) {
            if (item == null || item.url == null || item.url.isEmpty() ||
                    !state.loadedMediaUrls.add(item.url)) continue;
            destination.add(item);
            added++;
            if (state.loadedMediaUrls.size() >= MAX_MEDIA_ITEMS) break;
        }
        page.cursor.duplicatePages = duplicatePages(page.cursor.duplicatePages, added);
        boolean frontier = knownFrontier(state, media.items);
        if (!frontier && (state.reconcileSweep || page.cursor.duplicatePages <= MAX_DUPLICATE_PAGES)
                && media.hasNext && state.loadedMediaUrls.size() < MAX_MEDIA_ITEMS &&
                page.cursor.nextPage < MAX_FAPELLO_PAGES) {
            page.cursor.failures = 0;
            page.cursor.nextPage++;
            state.fapelloPending.addLast(page.cursor);
        } else if (media.hasNext && !frontier) {
            // The provider still reports more content: the cap or duplicate-page guard stopped us.
            state.indexIncomplete = true;
            if (page.cursor.nextPage >= MAX_FAPELLO_PAGES || state.loadedMediaUrls.size() >= MAX_MEDIA_ITEMS)
                state.coverageLimited = true;
        }
    }

    // Only a typed 404 for a selected profile's first page qualifies. Do not
    // infer a deleted profile from an empty result, optional catalog or later page.
    private static FapelloSourceException visibleFailure(State state) {
        return state.missingProfileAt > 0 && state.loadedMediaUrls.isEmpty()
                ? missingProfileException() : state.lastFapelloFailure;
    }

    private static FapelloSourceException missingProfileException() {
        return new FapelloSourceException(FapelloSourceException.Reason.NOT_FOUND, 404,
                "Selected profile returned HTTP 404");
    }

    static long missingProfileTime(String cursor) {
        if (cursor == null || cursor.isEmpty()) return 0;
        try { return Math.max(0L, new org.json.JSONObject(cursor).optLong("missingProfileAt")); }
        catch (org.json.JSONException invalid) { return 0; }
    }

    static FapelloSourceException missingProfileFailure(String cursor) {
        return missingProfileTime(cursor) > 0 ? missingProfileException() : null;
    }

    static boolean cursorIncomplete(String cursor) {
        if (cursor == null || cursor.isEmpty()) return false;
        try { return new org.json.JSONObject(cursor).optBoolean("indexIncomplete"); }
        catch (org.json.JSONException invalid) { return false; }
    }

    static boolean onlyPermanentFailure(String cursor) {
        if (missingProfileTime(cursor) <= 0) return false;
        try {
            org.json.JSONObject data = new org.json.JSONObject(cursor);
            return data.optBoolean("indexIncomplete") && !data.optBoolean("sourceUnavailable")
                    && !data.optBoolean("coverageLimited") && !data.optBoolean("otherFailure")
                    && data.optJSONArray("models") != null && data.optJSONArray("models").length() == 1;
        } catch (org.json.JSONException invalid) { return false; }
    }

    private void retryFapello(State state, FapelloCursor cursor) {
        if (cursor == null) return;
        if (!retryableFapello(state.lastFapelloFailure)) { state.indexIncomplete = true; return; }
        cursor.failures++;
        if (cursor.failures <= 1) state.fapelloPending.addLast(cursor);
        else { state.indexIncomplete = true; state.sourceUnavailable = true; }
    }

    private boolean retryableFapello(FapelloSourceException failure) {
        return failure == null || failure.reason == FapelloSourceException.Reason.NETWORK ||
                failure.reason == FapelloSourceException.Reason.HTTP;
    }

    private FapelloSourceException fapelloFailure(Exception error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof FapelloSourceException) {
                return (FapelloSourceException) current;
            }
            current = current.getCause();
        }
        return new FapelloSourceException(
                FapelloSourceException.Reason.NETWORK,
                "Fapello request failed",
                error
        );
    }

    private void applyOnlyHavenPage(
            State state,
            ArrayList<NativeContentItem> destination,
            OnlyHavenPage page
    ) {
        if (page == null || page.cursor == null) return;
        if (page.error != null) {
            recordFailure(state, Provider.ONLYHAVEN, Stage.PAGE, page.error);
            retryOnlyHaven(state, page.cursor);
            return;
        }
        SourceConfig.OnlyHaven config = OnlyHavenMedia.currentConfig();
        if (state.onlyHavenMediaIds == null) {
            state.onlyHavenMediaIds = new HashSet<>();
            for (String url : state.loadedMediaUrls) {
                String identity = OnlyHavenMedia.identity(url, config);
                if (!identity.startsWith("url:")) state.onlyHavenMediaIds.add(identity);
            }
        }
        int added = 0;
        for (NativeContentItem item : page.items) {
            if (item == null || item.url.isEmpty() ||
                    !state.onlyHavenMediaIds.add(OnlyHavenMedia.identity(item.url, config)) ||
                    !state.loadedMediaUrls.add(item.url)) continue;
            destination.add(item);
            added++;
            if (state.loadedMediaUrls.size() >= MAX_MEDIA_ITEMS) break;
        }
        if (!page.items.isEmpty()) page.cursor.duplicatePages = duplicatePages(page.cursor.duplicatePages, added);
        if (!knownFrontier(state, page.items)
                && (state.reconcileSweep || page.cursor.duplicatePages <= MAX_DUPLICATE_PAGES)
                && page.hasNext &&
                state.loadedMediaUrls.size() < MAX_MEDIA_ITEMS
                && page.cursor.nextPage < MAX_SWEEP_PAGES_PER_PROFILE) {
            page.cursor.failures = 0;
            page.cursor.nextPage++;
            state.onlyHavenPending.addLast(page.cursor);
        } else if (!knownFrontier(state, page.items)
                && page.hasNext
                && page.cursor.nextPage >= MAX_SWEEP_PAGES_PER_PROFILE) {
            state.indexIncomplete = true;
            state.coverageLimited = true;
        }
    }

    private void retryOnlyHaven(State state, OnlyHavenCursor cursor) {
        if (cursor == null) return;
        cursor.failures++;
        if (cursor.failures <= 1) state.onlyHavenPending.addLast(cursor);
        else { state.indexIncomplete = true; state.sourceUnavailable = true; }
    }

    private void applyWikiFeetPage(
            State state,
            ArrayList<NativeContentItem> destination,
            WikiFeetPage page
    ) {
        if (page == null || page.cursor == null) return;
        if (page.error != null) {
            recordFailure(state, Provider.WIKIFEET_X, Stage.PAGE, page.error);
            retryWikiFeet(state, page.cursor);
            return;
        }
        if (page.items == null || page.items.isEmpty()) return;
        for (NativeContentItem item : page.items) {
            if (item == null || item.url == null || item.url.isEmpty() ||
                    !state.loadedMediaUrls.add(item.url)) continue;
            destination.add(item);
            if (state.loadedMediaUrls.size() >= MAX_MEDIA_ITEMS) break;
        }
        if (!knownFrontier(state, page.items) && page.items.size() >= WIKIFEET_PAGE_SIZE &&
                state.loadedMediaUrls.size() < MAX_MEDIA_ITEMS
                && (!state.reconcileSweep || page.cursor.nextPage < MAX_SWEEP_PAGES_PER_PROFILE)) {
            page.cursor.failures = 0;
            page.cursor.nextPage++;
            state.wikiFeetPending.addLast(page.cursor);
        } else if (state.reconcileSweep && !knownFrontier(state, page.items)
                && page.items.size() >= WIKIFEET_PAGE_SIZE
                && page.cursor.nextPage >= MAX_SWEEP_PAGES_PER_PROFILE) {
            state.indexIncomplete = true;
            state.coverageLimited = true;
        }
    }

    private void retryWikiFeet(State state, WikiFeetCursor cursor) {
        if (cursor == null) return;
        cursor.failures++;
        if (cursor.failures <= 1) state.wikiFeetPending.addLast(cursor);
        else { state.indexIncomplete = true; state.sourceUnavailable = true; }
    }

    private ArrayList<NativeContentItem> interleave(
            List<NativeContentItem> bunkr,
            List<NativeContentItem> fapello,
            List<NativeContentItem> onlyHaven,
            List<NativeContentItem> wikiFeet
    ) {
        ArrayList<NativeContentItem> result = new ArrayList<>();
        int count = Math.max(Math.max(size(bunkr), size(fapello)),
                Math.max(size(onlyHaven), size(wikiFeet)));
        for (int i = 0; i < count; i++) {
            addAt(result, bunkr, i);
            addAt(result, fapello, i);
            addAt(result, onlyHaven, i);
            addAt(result, wikiFeet, i);
        }
        return result;
    }

    private int size(List<NativeContentItem> items) {
        return items == null ? 0 : items.size();
    }

    private void addAt(
            List<NativeContentItem> output,
            List<NativeContentItem> source,
            int index
    ) {
        if (source != null && index < source.size()) output.add(source.get(index));
    }

    private State state(Context context, String sessionId, String query) throws IOException {
        if (sessionId == null || sessionId.trim().isEmpty()) {
            throw new IOException("Creator gallery session was missing");
        }
        String cleanQuery = query == null ? "" : query.trim();
        if (cleanQuery.isEmpty()) throw new IOException("Creator name was missing");
        synchronized (STATES) {
            State current = STATES.get(sessionId);
            if (current == null || !cleanQuery.equalsIgnoreCase(current.query)) {
                current = restoreCursor(context, sessionId, cleanQuery);
                STATES.put(sessionId, current);
                trimLocked();
            }
            return current;
        }
    }

    private void seedKnownProfiles(
            State state, String sourceProfileUrl, String creatorName,
            List<String> seedNames, List<String> seedUrls, List<String> seedImages,
            List<String> aliases
    ) {
        if (state.initialized) return;
        state.initialized = true;
        if (aliases != null) for (String alias : aliases) {
            addDiscoveryQuery(state, alias);
            String handle = CreatorGalleryMatch.handle(alias);
            if (!handle.isEmpty()) state.verifiedHandles.add(handle);
        }
        boolean hasVerifiedAlias = !state.discoveryQueries.isEmpty();
        if (!hasVerifiedAlias || aliasCorroboratesName(state, state.query)) {
            addDiscoveryQuery(state, state.query);
        }
        if (hasVerifiedAlias && aliasCorroboratesName(state, creatorName)) {
            addDiscoveryQuery(state, creatorName);
        }
        if (seedNames != null) {
            for (String name : seedNames) {
                boolean selectedName = name != null && (name.equalsIgnoreCase(state.query)
                        || name.equalsIgnoreCase(creatorName));
                if (!hasVerifiedAlias || !selectedName || aliasCorroboratesName(state, name)) {
                    addDiscoveryQuery(state, name);
                }
            }
        }

        seedKnownProfile(state, sourceProfileUrl, creatorName, "");
        if (seedUrls == null || seedUrls.isEmpty()) return;
        int limit = Math.min(MAX_MERGED_DISCOVERY_QUERIES, seedUrls.size());
        for (int i = 0; i < limit; i++) {
            String url = seedUrls.get(i);
            String name = seedNames != null && i < seedNames.size()
                    ? seedNames.get(i)
                    : creatorName;
            String image = seedImages != null && i < seedImages.size()
                    ? seedImages.get(i)
                    : "";
            seedKnownProfile(state, url, name, image);
        }
    }

    private boolean aliasCorroboratesName(State state, String name) {
        for (String alias : state.discoveryQueries) {
            if (ShitTokFilteredIdentity.strong(alias, name)) return true;
        }
        return false;
    }

    private void addDiscoveryQuery(State state, String value) {
        if (state == null || value == null) return;
        String query = value.trim();
        if (query.length() < 2 || state.discoveryQueries.size() >= MAX_MERGED_DISCOVERY_QUERIES) {
            return;
        }
        for (String existing : state.discoveryQueries) {
            if (existing.equalsIgnoreCase(query) || CreatorGalleryMatch.exactHandle(existing, query)) return;
        }
        state.discoveryQueries.add(query);
    }

    private void seedKnownProfile(
            State state,
            String profileUrl,
            String creatorName,
            String imageUrl
    ) {
        if (state == null || profileUrl == null || profileUrl.trim().isEmpty()) return;
        String url = profileUrl.trim();
        if (FapelloRepository.isModelUrl(url)) {
            seedFapelloProfile(state, url, creatorName);
            return;
        }
        if (OnlyHavenRepository.isOnlyHavenUrl(url)) {
            seedOnlyHavenProfile(state, url, creatorName);
            return;
        }
        if (BunkrRepository.isAlbumUrl(url)) {
            if (state.albumUrls.add(url)) state.pending.addFirst(new AlbumCursor(url));
            return;
        }
        if (!WikiFeetRepository.isXProfileUrl(url) || !state.wikiFeetProfileUrls.add(url)) return;
        String name = creatorName == null || creatorName.trim().isEmpty()
                ? state.query
                : creatorName.trim();
        state.wikiFeetPending.addFirst(new WikiFeetCursor(
                new WikiFeetRepository.Creator(WikiFeetRepository.Site.WIKIFEET_X, name, url, imageUrl, 0)
        ));
        if (state.discoveryQueries.size() <= 1) state.wikiFeetXCatalogLoaded = true;
    }

    private void seedFapelloProfile(State state, String profileUrl, String creatorName) {
        if (state == null || !FapelloRepository.isModelUrl(profileUrl) ||
                !state.fapelloModelUrls.add(profileUrl)) return;
        String name = creatorName == null || creatorName.trim().isEmpty()
                ? state.query
                : creatorName.trim();
        FapelloRepository.Model model = new FapelloRepository.Model(name, profileUrl, "");
        state.fapelloPending.addFirst(new FapelloCursor(model, true));
        String galleryHandle = FapelloRepository.galleryHandle(model);
        if (state.discoveryQueries.size() <= 1 || state.discoveryQueries.stream().allMatch(query ->
                CreatorGalleryMatch.exactHandle(query, model.username)
                        || CreatorGalleryMatch.exactHandle(query, galleryHandle))) {
            state.fapelloCatalogLoaded = true;
        }
    }

    private void seedOnlyHavenProfile(State state, String profileUrl, String creatorName) {
        if (state == null || !OnlyHavenRepository.isOnlyHavenUrl(profileUrl) ||
                !state.onlyHavenProfileUrls.add(profileUrl)) return;
        try {
            java.net.URI parsed = new java.net.URI(profileUrl);
            String path = parsed.getPath();
            String[] raw = path == null ? new String[0] : path.split("/");
            ArrayList<String> parts = new ArrayList<>();
            for (String part : raw) if (part != null && !part.trim().isEmpty()) parts.add(part.trim());
            int marker = parts.indexOf("creators");
            if (marker < 0 || marker + 2 >= parts.size()) {
                state.onlyHavenProfileUrls.remove(profileUrl);
                return;
            }
            String service = parts.get(marker + 1);
            String id = parts.get(marker + 2);
            if (service.isEmpty() || id.isEmpty()) {
                state.onlyHavenProfileUrls.remove(profileUrl);
                return;
            }
            String name = creatorName == null || creatorName.trim().isEmpty()
                    ? state.query
                    : creatorName.trim();
            state.onlyHavenPending.addFirst(new OnlyHavenCursor(
                    new OnlyHavenRepository.Creator(
                            service, id, name, profileUrl, "")));
            if (state.discoveryQueries.size() <= 1) state.onlyHavenCatalogLoaded = true;
        } catch (Exception ignored) {
            state.onlyHavenProfileUrls.remove(profileUrl);
        }
    }

    private void saveCursor(Context context, String id, State state, Batch batch) {
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.GALLERY_BATCH, batch.items.size());
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.GALLERY_END, batch.endReached ? 1 : 0);
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP, ZeroChillDiagnostics.Event.GALLERY_INCOMPLETE, state.indexIncomplete ? 1 : 0);
        try {
            BunkrGallerySessionStore.recordCreatorBatch(context, id, batch.items, batch.endReached,
                    new org.json.JSONObject(encodeCursor(state)));
        } catch (Exception ignored) { }
    }

    private String encodeCursor(State state) throws IOException {
        try {
            org.json.JSONObject json = new org.json.JSONObject().put("query", state.query).put("version", CURSOR_VERSION)
                    .put("indexIncomplete", state.indexIncomplete)
                    .put("missingProfileAt", state.missingProfileAt)
                    .put("otherFailure", state.otherFailure)
                    .put("coverageLimited", state.coverageLimited)
                    .put("sourceUnavailable", state.sourceUnavailable)
                    .put("reconcileSweep", state.reconcileSweep)
                    .put("deepSweep", state.deepSweep)
                    .put("sweepSources", state.sweepSources)
                    .put("next", state.nextSearchPage).put("searchFinished", state.searchFinished)
                    .put("pawProfile", state.pawProfile).put("pawOffset", state.pawOffset)
                    .put("pawFinished", state.pawFinished)
                    .put("nextBunkrAlias", state.nextBunkrAlias)
                    .put("bunkrSearchFailures", state.bunkrSearchFailures)
                    .put("fapelloSearchFailures", state.fapelloSearchFailures)
                    .put("wikiFeetXSearchFailures", state.wikiFeetXSearchFailures)
                    .put("onlyHavenSearchFailures", state.onlyHavenSearchFailures)
                    .put("discoveryQueries", new org.json.JSONArray(state.discoveryQueries))
                    .put("verifiedHandles", new org.json.JSONArray(state.verifiedHandles))
                    .put("fapelloLoaded", state.fapelloCatalogLoaded)
                    .put("wikiFeetXLoaded", state.wikiFeetXCatalogLoaded)
                    .put("onlyHavenLoaded", state.onlyHavenCatalogLoaded)
                    .put("albums", new org.json.JSONArray(state.albumUrls))
                    .put("models", new org.json.JSONArray(state.fapelloModelUrls))
                    .put("wikiFeetProfiles", new org.json.JSONArray(state.wikiFeetProfileUrls))
                    .put("onlyHavenProfiles", new org.json.JSONArray(state.onlyHavenProfileUrls));
            // Reconciliation owns a separate cursor and the caller deduplicates against the
            // durable gallery. Keep that cursor bounded by omitting media URL history.
            if (!state.reconcileSweep) json.put("media", new org.json.JSONArray(state.loadedMediaUrls));
            org.json.JSONArray pending = new org.json.JSONArray();
            for (AlbumCursor cursor : state.pending) pending.put(new org.json.JSONObject()
                    .put("url", cursor.albumUrl).put("next", cursor.nextPage)
                    .put("failures", cursor.failures)
                    .put("duplicates", cursor.duplicatePages));
            json.put("pending", pending);
            org.json.JSONArray models = new org.json.JSONArray();
            for (FapelloCursor cursor : state.fapelloPending) models.put(new org.json.JSONObject()
                    .put("name", cursor.model.name).put("url", cursor.model.url)
                    .put("image", cursor.model.imageUrl).put("next", cursor.nextPage)
                    .put("selectedProfile", cursor.selectedProfile)
                    .put("failures", cursor.failures)
                    .put("duplicates", cursor.duplicatePages));
            json.put("pendingModels", models);
            org.json.JSONArray wikiFeet = new org.json.JSONArray();
            for (WikiFeetCursor cursor : state.wikiFeetPending) {
                WikiFeetRepository.Creator creator = cursor.creator;
                wikiFeet.put(new org.json.JSONObject()
                        .put("site", creator.site.id).put("name", creator.name)
                        .put("url", creator.url).put("image", creator.imageUrl)
                        .put("photos", creator.photoCount).put("profileId", creator.profileId)
                        .put("failures", cursor.failures)
                        .put("next", cursor.nextPage));
            }
            json.put("pendingWikiFeet", wikiFeet);
            org.json.JSONArray onlyHaven = new org.json.JSONArray();
            for (OnlyHavenCursor cursor : state.onlyHavenPending) {
                OnlyHavenRepository.Creator creator = cursor.creator;
                onlyHaven.put(new org.json.JSONObject()
                        .put("service", creator.service).put("id", creator.id)
                        .put("name", creator.name).put("url", creator.url)
                        .put("image", creator.imageUrl).put("next", cursor.nextPage)
                        .put("failures", cursor.failures)
                        .put("duplicates", cursor.duplicatePages));
            }
            json.put("pendingOnlyHaven", onlyHaven);
            return json.toString();
        } catch (Exception failure) { throw new IOException("Could not encode creator cursor", failure); }
    }

    private State restoreCursor(Context context, String id, String query) {
        BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.restore(context, id);
        State state = decodeCursor(snapshot == null ? "" : snapshot.cursor, query);
        if (state == null) return new State(query);
        if (state.loadedMediaUrls.isEmpty() && snapshot != null)
            for (NativeContentItem item : snapshot.items) if (item != null && !item.url.isEmpty()) state.loadedMediaUrls.add(item.url);
        return state;
    }

    private State decodeCursor(String encoded, String query) {
        org.json.JSONObject json;
        try { json = new org.json.JSONObject(encoded); }
        catch (Exception ignored) { return null; }
        if (json.optInt("version") != CURSOR_VERSION
                || !query.equalsIgnoreCase(json.optString("query"))) return null;
        State state = new State(query);
        state.initialized = true;
        state.reconcileSweep = json.optBoolean("reconcileSweep");
        state.deepSweep = json.optBoolean("deepSweep");
        state.sweepSources = json.optString("sweepSources");
        state.indexIncomplete = json.optBoolean("indexIncomplete");
        state.missingProfileAt = Math.max(0L, json.optLong("missingProfileAt"));
        state.otherFailure = json.optBoolean("otherFailure");
        state.coverageLimited = json.optBoolean("coverageLimited");
        state.sourceUnavailable = json.optBoolean("sourceUnavailable");
        state.pawProfile = json.optString("pawProfile");
        state.pawOffset = Math.max(0, json.optInt("pawOffset"));
        state.pawFinished = json.optBoolean("pawFinished");
        state.nextSearchPage = Math.max(1, json.optInt("next", 1));
        state.searchFinished = json.optBoolean("searchFinished");
        state.nextBunkrAlias = Math.max(1, json.optInt("nextBunkrAlias", 1));
        state.bunkrSearchFailures = Math.max(0, json.optInt("bunkrSearchFailures"));
        state.fapelloSearchFailures = Math.max(0, json.optInt("fapelloSearchFailures"));
        state.wikiFeetXSearchFailures = Math.max(0, json.optInt("wikiFeetXSearchFailures"));
        state.onlyHavenSearchFailures = Math.max(0, json.optInt("onlyHavenSearchFailures"));
        org.json.JSONArray discovery = json.optJSONArray("discoveryQueries");
        if (discovery != null) {
            for (int i = 0; i < Math.min(MAX_MERGED_DISCOVERY_QUERIES, discovery.length()); i++) {
                addDiscoveryQuery(state, discovery.optString(i));
            }
        }
        restoreSet(json.optJSONArray("verifiedHandles"), state.verifiedHandles);
        state.fapelloCatalogLoaded = json.optBoolean("fapelloLoaded");
        state.wikiFeetXCatalogLoaded = json.optBoolean("wikiFeetXLoaded");
        state.onlyHavenCatalogLoaded = json.optBoolean("onlyHavenLoaded");
        restoreSet(json.optJSONArray("albums"), state.albumUrls);
        restoreSet(json.optJSONArray("models"), state.fapelloModelUrls);
        restoreSet(json.optJSONArray("wikiFeetProfiles"), state.wikiFeetProfileUrls);
        restoreSet(json.optJSONArray("onlyHavenProfiles"), state.onlyHavenProfileUrls);
        restoreSet(json.optJSONArray("media"), state.loadedMediaUrls);
        org.json.JSONArray pending = json.optJSONArray("pending");
        if (pending != null) for (int i = 0; i < pending.length(); i++) {
            org.json.JSONObject item = pending.optJSONObject(i);
            if (item == null || !BunkrRepository.isAlbumUrl(item.optString("url"))) continue;
            AlbumCursor cursor = new AlbumCursor(item.optString("url"));
            cursor.nextPage = Math.max(1, item.optInt("next", 1));
            cursor.failures = Math.max(0, item.optInt("failures"));
            cursor.duplicatePages = item.optInt("duplicates");
            state.pending.add(cursor);
        }
        org.json.JSONArray models = json.optJSONArray("pendingModels");
        if (models != null) for (int i = 0; i < models.length(); i++) {
            org.json.JSONObject item = models.optJSONObject(i);
            if (item == null || !FapelloRepository.isModelUrl(item.optString("url"))) continue;
            FapelloCursor cursor = new FapelloCursor(new FapelloRepository.Model(
                    item.optString("name"), item.optString("url"), item.optString("image")),
                    item.optBoolean("selectedProfile"));
            cursor.nextPage = Math.max(1, item.optInt("next", 1));
            cursor.failures = Math.max(0, item.optInt("failures"));
            cursor.duplicatePages = item.optInt("duplicates");
            state.fapelloPending.add(cursor);
        }
        org.json.JSONArray wikiFeet = json.optJSONArray("pendingWikiFeet");
        if (wikiFeet != null) for (int i = 0; i < wikiFeet.length(); i++) {
            org.json.JSONObject item = wikiFeet.optJSONObject(i);
            if (item == null) continue;
            if (!"wikifeetx".equals(item.optString("site"))
                    || !WikiFeetRepository.isXProfileUrl(item.optString("url"))) continue;
            WikiFeetCursor cursor = new WikiFeetCursor(new WikiFeetRepository.Creator(
                    WikiFeetRepository.Site.WIKIFEET_X, item.optString("name"), item.optString("url"),
                    item.optString("image"), item.optInt("photos"), item.optLong("profileId")));
            cursor.nextPage = Math.max(1, item.optInt("next", 1));
            cursor.failures = Math.max(0, item.optInt("failures"));
            state.wikiFeetPending.add(cursor);
        }
        org.json.JSONArray onlyHaven = json.optJSONArray("pendingOnlyHaven");
        if (onlyHaven != null) for (int i = 0; i < onlyHaven.length(); i++) {
            org.json.JSONObject item = onlyHaven.optJSONObject(i);
            if (item == null || !OnlyHavenRepository.isOnlyHavenUrl(item.optString("url"))) continue;
            OnlyHavenCursor cursor = new OnlyHavenCursor(new OnlyHavenRepository.Creator(
                    item.optString("service"), item.optString("id"), item.optString("name"),
                    item.optString("url"), item.optString("image")));
            cursor.nextPage = Math.max(1, item.optInt("next", 1));
            cursor.failures = Math.max(0, item.optInt("failures"));
            cursor.duplicatePages = item.optInt("duplicates");
            state.onlyHavenPending.add(cursor);
        }
        return state;
    }

    private void restoreSet(org.json.JSONArray values, Set<String> output) {
        if (values != null) for (int i = 0; i < Math.min(10000, values.length()); i++) output.add(values.optString(i));
    }

    private void trimLocked() {
        while (STATES.size() > MAX_SESSIONS) {
            String oldest = null;
            for (String id : STATES.keySet()) {
                if (!BunkrGallerySessionStore.isPinned(id)) { oldest = id; break; }
            }
            if (oldest == null) break;
            STATES.remove(oldest);
        }
    }

    private enum MediaSource { BUNKR, FAPELLO, ONLYHAVEN, WIKIFEET_X }

    private static final class BatchWork {
        final ExecutorCompletionService<MediaPage> completed = new ExecutorCompletionService<>(ALBUM_IO);
        final Map<Future<MediaPage>, PageRequest> requests = new LinkedHashMap<>();
        final ArrayList<NativeContentItem> progressiveItems = new ArrayList<>();
        final ArrayList<NativeContentItem> bunkrItems = new ArrayList<>();
        final ArrayList<NativeContentItem> fapelloItems = new ArrayList<>();
        final ArrayList<NativeContentItem> onlyHavenItems = new ArrayList<>();
        final ArrayList<NativeContentItem> wikiFeetItems = new ArrayList<>();

        void submit(MediaSource source, Callable<MediaPage> fetch, Consumer<Exception> onFailure) {
            requests.put(completed.submit(fetch), new PageRequest(source, onFailure));
        }

        int inFlight(MediaSource source) {
            int count = 0;
            for (PageRequest request : requests.values()) {
                if (request.source == source) count++;
            }
            return count;
        }
    }

    private static final class PageRequest {
        final MediaSource source;
        final Consumer<Exception> onFailure;

        PageRequest(MediaSource source, Consumer<Exception> onFailure) {
            this.source = source;
            this.onFailure = onFailure;
        }
    }

    private static final class MediaPage {
        final AlbumPage albumPage;
        final FapelloPage fapelloPage;
        final OnlyHavenPage onlyHavenPage;
        final WikiFeetPage wikiFeetPage;

        private MediaPage(AlbumPage albumPage, FapelloPage fapelloPage,
                OnlyHavenPage onlyHavenPage, WikiFeetPage wikiFeetPage) {
            this.albumPage = albumPage;
            this.fapelloPage = fapelloPage;
            this.onlyHavenPage = onlyHavenPage;
            this.wikiFeetPage = wikiFeetPage;
        }

        static MediaPage album(AlbumPage page) {
            return new MediaPage(page, null, null, null);
        }

        static MediaPage fapello(FapelloPage page) {
            return new MediaPage(null, page, null, null);
        }

        static MediaPage onlyHaven(OnlyHavenPage page) {
            return new MediaPage(null, null, page, null);
        }

        static MediaPage wikiFeet(WikiFeetPage page) {
            return new MediaPage(null, null, null, page);
        }
    }

    private static final class State {
        final String query;
        final LinkedHashSet<String> discoveryQueries = new LinkedHashSet<>();
        final Set<String> verifiedHandles = new HashSet<>();
        final Deque<AlbumCursor> pending = new ConcurrentLinkedDeque<>();
        final Deque<FapelloCursor> fapelloPending = new ConcurrentLinkedDeque<>();
        final Deque<WikiFeetCursor> wikiFeetPending = new ConcurrentLinkedDeque<>();
        final Deque<OnlyHavenCursor> onlyHavenPending = new ConcurrentLinkedDeque<>();
        final Set<String> albumUrls = new HashSet<>();
        final Set<String> fapelloModelUrls = java.util.concurrent.ConcurrentHashMap.newKeySet();
        final Set<String> wikiFeetProfileUrls = new HashSet<>();
        final Set<String> onlyHavenProfileUrls = new HashSet<>();
        final Set<String> loadedMediaUrls = new HashSet<>();
        Set<String> onlyHavenMediaIds;
        Set<String> knownMedia = java.util.Collections.emptySet();
        String pawProfile = "";
        int pawOffset;
        boolean pawFinished;
        int nextSearchPage = 1;
        int nextBunkrAlias = 1;
        int bunkrSearchFailures;
        int fapelloSearchFailures;
        int wikiFeetXSearchFailures;
        int onlyHavenSearchFailures;
        boolean searchFinished;
        boolean initialized;
        boolean fapelloCatalogLoaded;
        boolean wikiFeetXCatalogLoaded;
        boolean onlyHavenCatalogLoaded;
        FapelloSourceException lastFapelloFailure;
        long missingProfileAt;
        volatile boolean otherFailure;
        volatile boolean indexIncomplete;
        volatile boolean coverageLimited;
        volatile boolean sourceUnavailable;
        volatile long retryAfterMs;
        boolean deepSweep;
        boolean reconcileSweep;
        String sweepSources = "";

        State(String query) {
            this.query = query == null ? "" : query.trim();
        }

        boolean finished() {
            return nextBunkrAlias >= discoveryQueries.size() && searchFinished && pending.isEmpty() &&
                    fapelloCatalogLoaded && fapelloPending.isEmpty() &&
                    wikiFeetXCatalogLoaded &&
                    wikiFeetPending.isEmpty() &&
                    onlyHavenCatalogLoaded && onlyHavenPending.isEmpty();
        }
    }

    private static final class AlbumCursor {
        final String albumUrl;
        int nextPage = 1;
        int failures;
        int duplicatePages;

        AlbumCursor(String albumUrl) {
            this.albumUrl = albumUrl;
        }
    }

    private static final class AlbumPage {
        final AlbumCursor cursor;
        final List<NativeContentItem> items;
        final Exception error;

        AlbumPage(AlbumCursor cursor, List<NativeContentItem> items, Exception error) {
            this.cursor = cursor;
            this.items = items;
            this.error = error;
        }
    }

    private static final class FapelloCursor {
        final FapelloRepository.Model model;
        final boolean selectedProfile;
        int nextPage = 1;
        int failures;
        int duplicatePages;

        FapelloCursor(FapelloRepository.Model model) {
            this(model, false);
        }

        FapelloCursor(FapelloRepository.Model model, boolean selectedProfile) {
            this.model = model;
            this.selectedProfile = selectedProfile;
        }
    }

    private static final class FapelloPage {
        final FapelloCursor cursor;
        final FapelloRepository.MediaPage media;
        final Exception error;
        final boolean replacement;

        FapelloPage(FapelloCursor replacement) {
            this.cursor = replacement;
            this.media = null;
            this.error = null;
            this.replacement = true;
        }

        FapelloPage(
                FapelloCursor cursor,
                FapelloRepository.MediaPage media,
                Exception error
        ) {
            this.cursor = cursor;
            this.media = media;
            this.error = error;
            this.replacement = false;
        }
    }

    private static final class OnlyHavenCursor {
        final OnlyHavenRepository.Creator creator;
        int nextPage = 1;
        int failures;
        int duplicatePages;

        OnlyHavenCursor(OnlyHavenRepository.Creator creator) {
            this.creator = creator;
        }
    }

    private static final class OnlyHavenPage {
        final OnlyHavenCursor cursor;
        final List<NativeContentItem> items;
        final boolean hasNext;
        final Exception error;

        OnlyHavenPage(OnlyHavenCursor cursor, OnlyHavenRepository.MediaPage page, Exception error) {
            this.cursor = cursor;
            this.items = page == null ? java.util.Collections.emptyList() : page.items;
            this.hasNext = page != null && page.hasNext;
            this.error = error;
        }
    }

    private static final class WikiFeetCursor {
        final WikiFeetRepository.Creator creator;
        int nextPage = 1;
        int failures;

        WikiFeetCursor(WikiFeetRepository.Creator creator) {
            this.creator = creator;
        }
    }

    private static final class WikiFeetPage {
        final WikiFeetCursor cursor;
        final List<NativeContentItem> items;
        final Exception error;

        WikiFeetPage(WikiFeetCursor cursor, List<NativeContentItem> items, Exception error) {
            this.cursor = cursor;
            this.items = items;
            this.error = error;
        }
    }
}
