package com.webapp.crazyshit;

import android.content.Context;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** Session admission gate. Call from a background feed worker, never the UI/playback looper. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class ShitTokOrientationAdmission {
    static final int CACHE_LIMIT = 512;
    static final int MAX_PROBES_PER_BATCH = 8;
    static final long UNKNOWN_COOLDOWN_MS = 5 * 60_000L;
    static final long BATCH_MILLIS = 6000L;
    private static final long STARTER_STREAM_TTL_MS = 60_000L;

    interface Resolver { CrazyShitRepository.StreamInfo resolve(NativeContentItem item) throws Exception; }
    interface Probe {
        float inspect(CrazyShitRepository.StreamInfo stream, BooleanSupplier allowedWork) throws Exception;
    }
    static final class Deferred extends Exception {}
    static final class Filtered extends Exception {}
    static final class History {
        final Set<String> known = java.util.concurrent.ConcurrentHashMap.newKeySet();
        final boolean fillAfterDry;
        private final java.util.function.BiPredicate<NativeContentItem, CrazyShitRepository.StreamInfo> watched;
        History(java.util.function.BiPredicate<NativeContentItem, CrazyShitRepository.StreamInfo> watched) {
            this(false, watched);
        }
        History(boolean fillAfterDry,
                java.util.function.BiPredicate<NativeContentItem, CrazyShitRepository.StreamInfo> watched) {
            this.fillAfterDry = fillAfterDry;
            this.watched = watched;
        }
        boolean defer(Result result) {
            if (result.items.isEmpty()) return false;
            NativeContentItem item = result.items.get(0); // Each lane verifies one clip.
            if (known.contains(item.url)) return true;
            if (!watched.test(item, result.streams.get(item.url))) return false;
            known.add(item.url);
            return true;
        }
    }
    static final class Result {
        final List<NativeContentItem> items;
        final Map<String, CrazyShitRepository.StreamInfo> streams;
        final List<NativeContentItem> remaining;
        final boolean deferred;
        Result(List<NativeContentItem> items, Map<String, CrazyShitRepository.StreamInfo> streams,
               List<NativeContentItem> remaining, boolean deferred) {
            this.items = Collections.unmodifiableList(new ArrayList<>(items));
            this.streams = Collections.unmodifiableMap(new LinkedHashMap<>(streams));
            this.remaining = Collections.unmodifiableList(new ArrayList<>(remaining));
            this.deferred = deferred;
        }
    }

    interface Observer { void event(String phase, NativeContentItem item, String detail); }
    private final Observer observer;
    private void event(String phase, NativeContentItem item, String detail) {
        if (observer != null) observer.event(phase, item, detail);
    }
    private final Probe probe;
    private final LongSupplier clock;
    private final ShitTokAdmissionHealth health;
    private volatile boolean creatorScheduling;
    void setCreatorFocused(boolean value) { creatorScheduling = value; }
    private volatile boolean following;
    void setFollowing(boolean value) { following = value; }
    private volatile boolean allowLandscape;
    void setLandscapeAllowed(boolean enabled) { allowLandscape = enabled; }
    private boolean isEligible(float aspect) { return isEligible(aspect, allowLandscape); }
    private static boolean isEligible(float aspect, boolean landscape) {
        return landscape
                ? ShitTokOrientation.immersiveEligible(aspect)
                : ShitTokOrientation.eligible(aspect);
    }
    private final LinkedHashMap<String, Entry> cache = new LinkedHashMap<String, Entry>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, ShitTokOrientationAdmission.Entry> eldest) {
            return size() > CACHE_LIMIT;
        }
    };

    ShitTokOrientationAdmission(Context context) {
        this(new ShitTokOrientationProbe(context), () -> System.nanoTime() / 1_000_000L,
                (phase, item, detail) -> AppPerformance.startupItem(phase, item.url, detail));
        ShitTokPoolDiagnostics.resetAdmissionOutcomes();
    }
    ShitTokOrientationAdmission(Probe probe, LongSupplier clock) {
        this(probe, clock, null);
    }
    ShitTokOrientationAdmission(Probe probe, LongSupplier clock, Observer observer) {
        this.probe = probe;
        this.clock = clock;
        this.health = new ShitTokAdmissionHealth(clock);
        this.observer = observer;
    }

    Result admit(List<NativeContentItem> candidates, Resolver resolver,
                 BooleanSupplier allowedWork, Random random) {
        return admit(candidates, resolver, allowedWork, random, null);
    }

    Result admit(List<NativeContentItem> candidates, Resolver resolver, BooleanSupplier allowedWork,
                 Random random, Consumer<Result> onVerified) {
        return admit(candidates, resolver, allowedWork, random, Integer.MAX_VALUE, false, onVerified);
    }

    Result admit(List<NativeContentItem> candidates, Resolver resolver, BooleanSupplier allowedWork,
                 Random random, int maxItems, boolean requireStreams, Consumer<Result> onVerified) {
        return admit(candidates, resolver, allowedWork, random, maxItems, requireStreams, onVerified,
                ShitTokPoolDiagnostics.modeToken(), allowLandscape, false);
    }

    Result preparePreferenceStarter(List<NativeContentItem> candidates, Resolver resolver,
                                    BooleanSupplier allowedWork, boolean landscape) {
        return admit(candidates, resolver, allowedWork, new Random(0), 1, true, null,
                -1L, landscape, true);
    }

    private Result admit(List<NativeContentItem> candidates, Resolver resolver, BooleanSupplier allowedWork,
                 Random random, int maxItems, boolean requireStreams, Consumer<Result> onVerified,
                 long diagnosticToken, boolean landscape, boolean starter) {
        final long workGeneration = admissionGeneration;
        List<NativeContentItem> ordered = candidateOrder(candidates, random);
        ArrayList<NativeContentItem> admitted = new ArrayList<>();
        ArrayList<NativeContentItem> remaining = new ArrayList<>();
        LinkedHashMap<String, CrazyShitRepository.StreamInfo> streams = new LinkedHashMap<>();
        long started = clock.getAsLong();
        int probes = 0;
        boolean deferred = false;
        for (NativeContentItem item : ordered) {
            if (admitted.size() >= maxItems) { remaining.add(item); continue; }
            if (starter && !allowedWork.getAsBoolean()) {
                deferred = true;
                remaining.add(item);
                continue;
            }
            Entry known;
            synchronized (cache) { known = cached(item.url); }
            if (trustedHint(item)) {
                CrazyShitRepository.StreamInfo reusable = known != null
                        && Float.compare(known.aspect, item.aspectRatioHint) == 0 ? known.stream : null;
                Entry hint = new Entry(item.aspectRatioHint, reusable, 0L, "metadata",
                        known == null ? 0L : known.starterExpiresAt);
                synchronized (cache) { cache.put(item.url, hint); }
                if (!isEligible(hint.aspect, landscape)) {
                    orientationRejected.incrementAndGet();
                    ShitTokPoolDiagnostics.admissionOutcome(item, "orientation", diagnosticToken);
                    continue;
                }
                if (!requireStreams || reusable != null) {
                    accept(item, hint, admitted, streams, onVerified, diagnosticToken);
                    continue;
                }
                known = hint;
            }
            if (known != null && (known.aspect > 0f || known.retryAt > clock.getAsLong())
                    && (!requireStreams || known.stream != null || !isEligible(known.aspect, landscape))) {
                if (isEligible(known.aspect, landscape)) {
                    if (!starter && known.starterExpiresAt > 0)
                        ShitTokPoolDiagnostics.modeEvent(diagnosticToken, "starterStreamReused", 1);
                    accept(item, known, admitted, streams, onVerified, diagnosticToken);
                } else if (known.stream == null || known.stream.mediaUrl == null || known.stream.mediaUrl.isEmpty()) {
                    unplayableRejected.incrementAndGet();
                    ShitTokPoolDiagnostics.admissionOutcome(item, "unplayable", diagnosticToken);
                } else if (known.aspect > 0f) {
                    orientationRejected.incrementAndGet();
                    ShitTokPoolDiagnostics.admissionOutcome(item, "orientation", diagnosticToken);
                } else {
                    ShitTokPoolDiagnostics.modeEvent(diagnosticToken, "cachedUnknown", 1);
                }
                continue;
            }
            if (!allowedWork.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                deferred = true;
                remaining.add(item);
                continue;
            }
            if (probes >= MAX_PROBES_PER_BATCH || clock.getAsLong() - started >= BATCH_MILLIS) {
                remaining.add(item);
                continue;
            }
            probes++;
            long candidateStarted = clock.getAsLong();
            CrazyShitRepository.StreamInfo stream = known != null && known.provenance.equals("pending") ? known.stream : null;
            float aspect = known != null && isEligible(known.aspect, landscape) ? known.aspect : 0f;
            boolean terminalError = false;
            try {
                event("resolve_start", item, "source=" + ShitTokAspectPriority.sourceKey(item));
                if (stream == null) stream = resolver.resolve(item);
                event("resolve_end", item, "playable=" + (stream != null));
                if (!allowedWork.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new Deferred();
                if (stream != null && stream.mediaUrl != null && !stream.mediaUrl.isEmpty()) {
                    if (!(aspect > 0f)) {
                        Float prepared = ChaosStartupPreloader.preparedAspect(item.url, stream);
                        if (prepared != null) {
                            aspect = prepared;
                            event("early_probe_reused", item, "aspect=" + aspect);
                        } else {
                            event("probe_start", item, "");
                            aspect = probe.inspect(stream, allowedWork);
                            event("probe_end", item, "aspect=" + aspect);
                        }
                    }
                } else aspect = 0f;
            } catch (Exception failure) {
                if (failure instanceof Filtered) {
                    ShitTokPoolDiagnostics.admissionOutcome(item, "filtered", diagnosticToken);
                    continue;
                }
                if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
                event("candidate_error", item, "type=" + failure.getClass().getSimpleName());
                if (!allowedWork.getAsBoolean() || Thread.currentThread().isInterrupted() || deferred(failure)) {
                    deferred = true;
                    if (stream != null) synchronized (cache) {
                        cache.put(item.url, new Entry(0f, stream, 0L, "pending",
                                starter ? clock.getAsLong() + STARTER_STREAM_TTL_MS : 0L));
                    }
                    remaining.add(item);
                    continue;
                }
                terminalError = true;
                ShitTokPoolDiagnostics.modeEvent(diagnosticToken,
                        "error." + ShitTokAspectPriority.sourceKey(item) + "." + failureKind(failure), 1);
                aspect = 0f;
            }
            // Keep an already completed probe when demand/permission closes. Only an actual
            // lifecycle/selection cancellation invalidates its result and source health.
            if ((!starter && workGeneration != admissionGeneration) || Thread.currentThread().isInterrupted()) {
                deferred = true; remaining.add(item); continue;
            }
            if (!(aspect > 0f) || !Float.isFinite(aspect)) aspect = 0f;
            String provenance = stream != null && stream.mediaUrl != null
                    && (stream.mediaUrl.contains(".m3u8") || stream.mediaUrl.contains(".mpd"))
                    ? "manifest" : "extractor";
            Entry result = new Entry(aspect, stream,
                    aspect > 0f ? 0L : clock.getAsLong() + UNKNOWN_COOLDOWN_MS, provenance,
                    starter && isEligible(aspect, landscape) ? clock.getAsLong() + STARTER_STREAM_TTL_MS : 0L);
            // A speculative timeout must not blacklist a clip for later foreground admission.
            if (!starter || isEligible(aspect, landscape)) synchronized (cache) {
                cache.put(item.url, result);
            }
            if (!isEligible(aspect, landscape)) {
                boolean missingStream = stream == null || stream.mediaUrl == null || stream.mediaUrl.isEmpty();
                if (missingStream) unplayableRejected.incrementAndGet();
                else orientationRejected.incrementAndGet();
                if (terminalError) {
                    ShitTokPoolDiagnostics.admissionOutcome(item, missingStream ? "resolve_error" : "probe_error", diagnosticToken);
                } else {
                    ShitTokPoolDiagnostics.admissionOutcome(item, missingStream ? "unplayable" : "orientation", diagnosticToken);
                }
            }
            if (!starter && creatorScheduling) health.result(ShitTokAspectPriority.sourceKey(item), isEligible(aspect, landscape),
                    terminalError, clock.getAsLong() - candidateStarted);
            event(isEligible(aspect, landscape) ? "verified" : "rejected", item, "aspect=" + aspect);
            if (isEligible(aspect, landscape)) accept(item, result, admitted, streams, onVerified, diagnosticToken);
        }
        return new Result(admitted, streams, remaining, deferred);
    }

    private final java.util.concurrent.ThreadPoolExecutor inventoryIo =
            new java.util.concurrent.ThreadPoolExecutor(3, 3, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
                    new java.util.concurrent.ArrayBlockingQueue<>(3));
    private final java.util.concurrent.atomic.AtomicInteger rejectedCount = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger orientationRejected = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger unplayableRejected = new java.util.concurrent.atomic.AtomicInteger();
    int rejectedCount() { return rejectedCount.get(); }
    int orientationRejectedCount() { return orientationRejected.get(); }
    int unplayableRejectedCount() { return unplayableRejected.get(); }

    Result admitConcurrent(java.util.concurrent.BlockingQueue<NativeContentItem> candidates,
            BooleanSupplier productionDone, Resolver resolver, BooleanSupplier allowedWork,
            int maxItems, Consumer<Result> onVerified, java.util.function.IntConsumer activeCount) {
        return admitConcurrent(candidates, productionDone, resolver, allowedWork, () -> maxItems, onVerified, activeCount);
    }

    Result admitConcurrent(java.util.concurrent.BlockingQueue<NativeContentItem> candidates,
            BooleanSupplier productionDone, Resolver resolver, BooleanSupplier allowedWork,
            java.util.function.IntSupplier maxItems, Consumer<Result> onVerified, java.util.function.IntConsumer activeCount) {
        return admitConcurrent(candidates, productionDone, resolver, allowedWork, () -> true,
                maxItems, onVerified, activeCount);
    }

    // Demand governs NEW work only. Playback/lifecycle permission still governs in-flight work;
    // a full runway must not discard a useful slow result or restart its resolver later.
    Result admitConcurrent(java.util.concurrent.BlockingQueue<NativeContentItem> candidates,
            BooleanSupplier productionDone, Resolver resolver, BooleanSupplier allowedWork,
            BooleanSupplier demand, java.util.function.IntSupplier maxItems,
            Consumer<Result> onVerified, java.util.function.IntConsumer activeCount) {
        return admitConcurrent(candidates, productionDone, resolver, allowedWork, demand, maxItems,
                onVerified, activeCount, null);
    }

    Result admitConcurrent(java.util.concurrent.BlockingQueue<NativeContentItem> candidates,
            BooleanSupplier productionDone, Resolver resolver, BooleanSupplier allowedWork,
            BooleanSupplier demand, java.util.function.IntSupplier maxItems,
            Consumer<Result> onVerified, java.util.function.IntConsumer activeCount, History history) {
        ArrayList<NativeContentItem> admitted = new ArrayList<>(), remaining = new ArrayList<>();
        Map<String, CrazyShitRepository.StreamInfo> streams = new LinkedHashMap<>();
        Set<String> watched = history == null ? Collections.emptySet() : history.known;
        boolean fillAfterDry = history != null && history.fillAfterDry;
        Result fallback = null;
        boolean historyOnly = false;
        long started = clock.getAsLong();
        int attempts = 0;
        int waitingSize = -1;
        boolean waitingDone = false;
        long retrySelectionAt = 0;
        try {
            while (allowedWork.getAsBoolean() && !Thread.currentThread().isInterrupted()
                    && admitted.size() < maxItems.getAsInt() && clock.getAsLong() - started < BATCH_MILLIS) {
                synchronized (pending) {
                    if (!allowedWork.getAsBoolean()) break;
                    if (!demand.getAsBoolean()) { demandPauses.incrementAndGet(); break; }
                    for (int i = 0; i < pending.size() && admitted.size() < maxItems.getAsInt()
                            && demand.getAsBoolean();) {
                        Pending task = pending.get(i);
                        if (!task.future.isDone()) { i++; continue; }
                        pending.remove(i);
                        waitingSize = -1;
                        Result result;
                        try { result = task.future.get(); }
                        catch (java.util.concurrent.ExecutionException failed) {
                            if (failed.getCause() instanceof OutOfMemoryError)
                                throw (OutOfMemoryError) failed.getCause();
                            continue;
                        } catch (java.util.concurrent.CancellationException cancelled) { continue; }
                        if (!allowedWork.getAsBoolean()) { remaining.add(task.item); break; }
                        if (result.items.isEmpty() && result.remaining.isEmpty()) rejectedCount.incrementAndGet();
                        // The media identity may only become known after resolution. Never spend
                        // the fresh clip budget on a fast, previously watched result.
                        if (history != null && history.defer(result)) {
                            // Once discovery has exhausted every fresh alternative, publish
                            // a short playable runway without waiting on a slower old clip.
                            if (!historyOnly && (admitted.isEmpty() || fillAfterDry) && productionDone.getAsBoolean()
                                    && onlyHistoryRemains(candidates, watched)) historyOnly = true;
                            if (!historyOnly) {
                                if (fallback == null) fallback = result;
                                continue;
                            }
                        }
                        admitted.addAll(result.items); streams.putAll(result.streams); remaining.addAll(result.remaining);
                        if (onVerified != null && !result.items.isEmpty()) onVerified.accept(result);
                    }
                    boolean waitingForHealth = false;
                    while (pending.size() < 3 && attempts < 24 && admitted.size() < maxItems.getAsInt()
                            && demand.getAsBoolean()) {
                        boolean done = productionDone.getAsBoolean();
                        if (candidates.isEmpty()) break;
                        if (waitingSize == candidates.size() && waitingDone == done
                                && clock.getAsLong() < retrySelectionAt) {
                            waitingForHealth = true;
                            break;
                        }
                        // After consecutive dry refills the remaining slots can use history,
                        // still behind every fresh clip in the queue and in-flight lanes.
                        boolean skipHistory = !fillAfterDry && (historyOnly
                                ? admitted.size() + pending.size() >= 3 : fallback != null || !admitted.isEmpty());
                        NativeContentItem item = nextCandidate(candidates, done, attempts, watched, skipHistory);
                        if (item == null) {
                            waitingForHealth = true;
                            waitingSize = candidates.size();
                            waitingDone = done;
                            retrySelectionAt = clock.getAsLong() + 250L;
                            break;
                        }
                        waitingSize = -1;
                        String source = sourceOf(item);
                        if (alreadyPending(item.url)) continue;
                        attempts++;
                        final long token = admissionGeneration;
                        final long diagnosticToken = ShitTokPoolDiagnostics.modeToken();
                        try {
                            java.util.concurrent.Future<Result> future = inventoryIo.submit(() -> {
                                // A queued lane may run after the UI publishes the last needed clip.
                                if (!demand.getAsBoolean()) {
                                    startDeferrals.incrementAndGet();
                                    return new Result(Collections.emptyList(), Collections.emptyMap(),
                                            Collections.singletonList(item), true);
                                }
                                admissionStarts.incrementAndGet();
                                verificationActive.incrementAndGet();
                                try {
                                    return admit(Collections.singletonList(item), resolver,
                                            () -> token == admissionGeneration && allowedWork.getAsBoolean(),
                                            new Random(0), 1, true, null, diagnosticToken, allowLandscape, false);
                                } finally { verificationActive.decrementAndGet(); }
                            });
                            pending.add(new Pending(item, source, future));
                        } catch (java.util.concurrent.RejectedExecutionException full) { remaining.add(item); break; }
                    }
                    activeCount.accept(pending.size());
                    if (pending.isEmpty() && ((productionDone.getAsBoolean()
                            && (candidates.isEmpty() || waitingForHealth && waitingDone && waitingSize == candidates.size()))
                            || attempts >= 24)) break;
                }
                Thread.sleep(25L);
            }
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        catch (OutOfMemoryError pressure) {
            // Reclaim speculative state without allocating a second snapshot under pressure.
            // Keep current playback and let the normal deferred refill path resume later.
            synchronized (cache) { cache.clear(); }
            synchronized (sources) { sources.clear(); }
            synchronized (pending) { stopPending(); }
            memoryDeferrals.incrementAndGet();
            activeCount.accept(0);
            return MEMORY_DEFERRED;
        }
        // Normal runway completion does not cancel slow verification. Its bounded result is
        // collected by a later refill; only cancelPending() ends a lifecycle/category generation.
        if (fallback != null && (admitted.isEmpty() || fillAfterDry && admitted.size() < maxItems.getAsInt())
                && allowedWork.getAsBoolean() && demand.getAsBoolean()
                && !Thread.currentThread().isInterrupted()) {
            admitted.addAll(fallback.items);
            streams.putAll(fallback.streams);
            if (onVerified != null) onVerified.accept(fallback);
        }
        return new Result(admitted, streams, remaining,
                !allowedWork.getAsBoolean() || !demand.getAsBoolean());
    }

    private final java.util.concurrent.atomic.AtomicInteger verificationActive = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicLong admissionStarts = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong demandPauses = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong startDeferrals = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong memoryDeferrals = new java.util.concurrent.atomic.AtomicLong();
    private static final Result MEMORY_DEFERRED = new Result(Collections.emptyList(), Collections.emptyMap(),
            Collections.emptyList(), true);
    String schedulingSummary() {
        return "admissionStarts=" + admissionStarts.get() + " runwayPauses=" + demandPauses.get()
                + " startDeferrals=" + startDeferrals.get() + " memoryDeferrals=" + memoryDeferrals.get()
                + " verificationActive=" + verificationActive.get()
                + " " + health.summary();
    }

    private static final class Pending {
        final NativeContentItem item;
        final String source;
        final java.util.concurrent.Future<Result> future;
        Pending(NativeContentItem item, String source, java.util.concurrent.Future<Result> future) {
            this.item = item; this.source = source; this.future = future;
        }
    }
    private final ArrayList<Pending> pending = new ArrayList<>(3);
    private boolean alreadyPending(String url) {
        for (int i = 0; i < pending.size(); i++) if (pending.get(i).item.url.equals(url)) return true;
        return false;
    }
    /** Called under the pending lock, after the producer has stopped adding candidates. */
    private boolean onlyHistoryRemains(java.util.concurrent.BlockingQueue<NativeContentItem> candidates,
                                       Set<String> watched) {
        for (int i = 0; i < pending.size(); i++)
            if (!watched.contains(pending.get(i).item.url)) return false;
        for (NativeContentItem item : candidates) if (!watched.contains(item.url)) return false;
        return true;
    }
    private volatile long admissionGeneration;
    boolean hasPending() { synchronized (pending) { return !pending.isEmpty(); } }
    // canOffer and nextCandidate both revisit the same small queue. Avoid parsing every
    // provider URL again for every offer and scheduler tick while a lane is busy.
    private final LinkedHashMap<NativeContentItem, String> sources =
            new LinkedHashMap<NativeContentItem, String>(64, .75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<NativeContentItem, String> eldest) {
                    return size() > 64;
                }
            };
    private String sourceOf(NativeContentItem item) {
        synchronized (sources) { return sources.computeIfAbsent(item, ShitTokAspectPriority::sourceKey); }
    }
    boolean canOffer(NativeContentItem item, java.util.Collection<NativeContentItem> candidates) {
        String source = sourceOf(item);
        if (!health.allowed(source)) return false;
        int count = 0, maximum = source.equals("bunkr") ? 2 : 12;
        for (NativeContentItem queued : candidates)
            if (source.equals(sourceOf(queued)) && ++count >= maximum) return false;
        return true;
    }

    boolean rejectsKnown(NativeContentItem item) {
        if (trustedHint(item, sourceOf(item)) && isEligible(item.aspectRatioHint)) return false;
        synchronized (cache) {
            Entry known = cached(item.url);
            return known != null && !isEligible(known.aspect)
                    && (known.aspect > 0f || known.retryAt > clock.getAsLong());
        }
    }

    List<NativeContentItem> cancelPending() {
        synchronized (pending) {
            ArrayList<NativeContentItem> abandoned = new ArrayList<>();
            for (Pending task : pending) abandoned.add(task.item);
            health.reset();
            stopPending();
            inventoryIo.purge();
            return abandoned;
        }
    }

    private void stopPending() {
        admissionGeneration++;
        for (int i = 0; i < pending.size(); i++) pending.get(i).future.cancel(true);
        pending.clear();
    }

    // Caller holds pending. Producers synchronize on candidates, so remove only the winner.
    // Rebuilding and re-offering the entire queue every 25 ms used to amplify heap pressure
    // while one slow provider occupied a lane.
    private NativeContentItem nextCandidate(java.util.concurrent.BlockingQueue<NativeContentItem> candidates,
            boolean productionDone, int attempt, Set<String> history, boolean skipHistory) {
        synchronized (candidates) {
            boolean creators = creatorScheduling;
            String fullSource = null;
            boolean bunkrBusy = false;
            for (int i = 0; i < pending.size(); i++) {
                String source = pending.get(i).source;
                if (source.equals("bunkr")) bunkrBusy = true;
                if (i == 1 && source.equals(pending.get(0).source)) fullSource = source;
            }
            if (fullSource != null && (productionDone || creators)) {
                // A sole productive primary can use all three lanes, even if supplemental
                // Bunkr is cooling down. Otherwise reserve a turn for an alternative.
                boolean alternative = false;
                for (NativeContentItem item : candidates) {
                    String source = sourceOf(item);
                    if (!source.equals(fullSource) && (!creators || !source.equals("bunkr")
                            && health.allowed(source))) { alternative = true; break; }
                }
                if (!alternative) fullSource = null;
            }
            NativeContentItem selected = null;
            int bestTier = -1;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (NativeContentItem item : candidates) {
                if (skipHistory && history.contains(item.url)) continue;
                String source = sourceOf(item);
                if (source.equals(fullSource) || creators && (source.equals("bunkr") && bunkrBusy
                        || !health.allowed(source))) continue;
                boolean hint = trustedHint(item, source);
                boolean prepared;
                synchronized (cache) {
                    Entry entry = cached(item.url);
                    prepared = entry != null && entry.starterExpiresAt > 0 && entry.stream != null
                            && isEligible(entry.aspect);
                }
                // Previously a popular watched clip with a known aspect could beat a fresh
                // clip that needed probing. Fallback history stays available on a dry refill.
                int tier = (history.contains(item.url) ? 0 : 3)
                        + (prepared ? 2 : creators && hint && isEligible(item.aspectRatioHint) ? 1 : 0);
                if (tier < bestTier) continue;
                boolean explore = attempt % 4 == 3;
                // Following already balanced the gallery order by creator and provider.
                double score = following || prepared || explore ? 0 : opportunity(item, source, hint, creators);
                if (tier > bestTier || score > bestScore) {
                    bestTier = tier;
                    bestScore = score;
                    selected = item;
                }
            }
            if (selected != null) {
                if (bestTier < 3) {
                    for (int i = 0; i < pending.size(); i++)
                        if (!history.contains(pending.get(i).item.url)) return null;
                }
                if (!candidates.remove(selected)) return null;
                admissionTurns.put(sourceOf(selected), ++admissionTurn);
                while (admissionTurns.size() > 32) admissionTurns.remove(admissionTurns.keySet().iterator().next());
                ShitTokSmartRanker.register(selected);
            }
            return selected;
        }
    }

    private final Map<String, Long> admissionTurns = new LinkedHashMap<>();
    private long admissionTurn;
    private double opportunity(NativeContentItem item, String source, boolean hint, boolean creators) {
        long age = admissionTurn - admissionTurns.getOrDefault(source, 0L);
        return Math.min(8, age) + Math.max(-2f, Math.min(2f, ShitTokSmartRanker.score(item)))
                + (hint ? .5 : 0) - (creators ? health.cost(source) : 0);
    }
    void close() { cancelPending(); inventoryIo.shutdownNow(); }

    String describe(String url) {
        synchronized (cache) {
            Entry entry = cache.get(url);
            if (entry == null) return "unknown";
            return entry.aspect > 0f ? "aspect=" + entry.aspect + " via=" + entry.provenance + " cache=session"
                    : "unknown cooldown=" + (entry.retryAt > clock.getAsLong());
        }
    }

    private static void accept(NativeContentItem item, Entry entry, List<NativeContentItem> items,
                               Map<String, CrazyShitRepository.StreamInfo> streams, Consumer<Result> callback, long diagnosticToken) {
        NativeContentItem copy = ShitTokOrientation.copy(item, entry.aspect);
        items.add(copy);
        ShitTokPoolDiagnostics.admissionOutcome(item, "accepted", diagnosticToken);
        if (entry.stream != null) streams.put(item.url, entry.stream);
        if (callback != null) callback.accept(new Result(Collections.singletonList(copy),
                entry.stream == null ? Collections.emptyMap() : Collections.singletonMap(item.url, entry.stream),
                Collections.emptyList(), false));
    }

    private static boolean trustedHint(NativeContentItem item) {
        if (!(item.aspectRatioHint > 0f) || !Float.isFinite(item.aspectRatioHint)) return false;
        return trustedHint(item, ShitTokAspectPriority.sourceKey(item));
    }

    private static boolean trustedHint(NativeContentItem item, String source) {
        return item.aspectRatioHint > 0f && Float.isFinite(item.aspectRatioHint)
                && (source.equals("shit-show") || source.equals("baddiehub"));
    }

    private static boolean deferred(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof Deferred || cause instanceof ShitTokOrientationProbe.DeferredIOException) return true;
        }
        return false;
    }

    private static String failureKind(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ShitTokOrientationProbe.MetadataBudgetIOException)
                return "budget_" + ((ShitTokOrientationProbe.MetadataBudgetIOException) cause).limit;
            if (cause instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                int code = ((androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) cause).responseCode;
                return code >= 500 ? "http5xx" : "http4xx";
            }
            if (cause instanceof java.net.SocketTimeoutException) return "timeout";
        }
        return "other";
    }

    private static List<NativeContentItem> candidateOrder(List<NativeContentItem> candidates, Random random) {
        if (candidates != null && candidates.size() == 1) {
            NativeContentItem item = candidates.get(0);
            return item != null && item.isVideo() && !item.url.isEmpty() ? candidates : Collections.emptyList();
        }
        LinkedHashMap<String, ArrayList<NativeContentItem>> groups = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        if (candidates != null) for (NativeContentItem item : candidates) {
            if (item == null || !item.isVideo() || item.url.isEmpty() || !seen.add(item.url)) continue;
            groups.computeIfAbsent(ShitTokAspectPriority.sourceKey(item), ignored -> new ArrayList<>()).add(item);
        }
        Random rng = random == null ? new Random() : random;
        ArrayList<ArrayDeque<NativeContentItem>> queues = new ArrayList<>();
        for (ArrayList<NativeContentItem> group : groups.values()) {
            Collections.shuffle(group, rng);
            group.sort((a, b) -> Boolean.compare(trustedHint(b), trustedHint(a)));
            queues.add(new ArrayDeque<>(group));
        }
        Collections.shuffle(queues, rng);
        ArrayList<NativeContentItem> result = new ArrayList<>();
        boolean haveHints;
        do {
            haveHints = false;
            for (ArrayDeque<NativeContentItem> queue : queues) {
                if (!queue.isEmpty() && trustedHint(queue.peekFirst())) {
                    result.add(queue.removeFirst());
                    haveHints = true;
                }
            }
        } while (haveHints);
        while (!queues.isEmpty()) {
            for (ArrayDeque<NativeContentItem> queue : queues)
                if (!queue.isEmpty()) result.add(queue.removeFirst());
            queues.removeIf(ArrayDeque::isEmpty);
        }
        return result;
    }

    // Caller holds the cache lock. Warm links expire even when the process stays open.
    private Entry cached(String url) {
        Entry entry = cache.get(url);
        if (entry != null && entry.starterExpiresAt > 0 && clock.getAsLong() >= entry.starterExpiresAt) {
            cache.remove(url);
            return null;
        }
        return entry;
    }

    private static final class Entry {
        final float aspect;
        final CrazyShitRepository.StreamInfo stream;
        final long retryAt;
        final String provenance;
        final long starterExpiresAt;
        Entry(float aspect, CrazyShitRepository.StreamInfo stream, long retryAt, String provenance,
              long starterExpiresAt) {
            this.aspect = aspect; this.stream = stream; this.retryAt = retryAt; this.provenance = provenance;
            this.starterExpiresAt = starterExpiresAt;
        }
    }
}
