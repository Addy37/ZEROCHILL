package com.webapp.crazyshit;

import android.content.Context;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** A bounded race for the first playable ShitTok feed. */
final class ChaosStarterSources {
    interface Loader {
        List<NativeContentItem> load(int source) throws Exception;
    }

    private static final ExecutorService IO = Executors.newFixedThreadPool(3);
    static final long STARTUP_MILLIS = 2500;
    static final int CRAZYSHIT = 1, KAOTIC = 2, FAPELLO = 4;

    private ChaosStarterSources() { }

    static Loader live(Context context, CrazyShitRepository crazyShit, Random random) {
        String[] urls = {CrazyShitRepository.HOME, CrazyShitRepository.TRENDING,
                CrazyShitRepository.BASE + "videos/", CrazyShitRepository.BASE + "submissions/"};
        String url = urls[random.nextInt(urls.length)];
        return source -> {
            AppPerformance.startup("source_request");
            long at = android.os.SystemClock.elapsedRealtime();
            try {
                if (source == CRAZYSHIT) return ShitTokPoolDiagnostics.fetched(source == CRAZYSHIT ? 1 : source == KAOTIC ? 3 : 5, crazyShit.fetchFeed(context, url, 1));
                if (source == KAOTIC) return ShitTokPoolDiagnostics.fetched(source == CRAZYSHIT ? 1 : source == KAOTIC ? 3 : 5, new WebVideoSourceRepository().fetchFeed(
                        context, WebVideoSourceRepository.Source.KAOTIC, 1));
                return ShitTokPoolDiagnostics.fetched(source == CRAZYSHIT ? 1 : source == KAOTIC ? 3 : 5, new FapelloRepository().fetchPopularVideos(context, 1));
            } finally {
                AppPerformance.startupCost("starter_listing_" + source, at);
            }
        };
    }

    static List<NativeContentItem> first(Loader loader, Random random, long budgetMillis)
            throws InterruptedException {
        return first(loader, random, budgetMillis, null);
    }

    static List<NativeContentItem> first(Loader loader, Random random, long budgetMillis,
            java.util.function.Consumer<List<NativeContentItem>> onCandidates) throws InterruptedException {
        return first(loader, random, budgetMillis, onCandidates, new int[]{CRAZYSHIT, KAOTIC, FAPELLO});
    }

    static List<NativeContentItem> first(Loader loader, Random random, long budgetMillis,
            java.util.function.Consumer<List<NativeContentItem>> onCandidates, int[] sources)
            throws InterruptedException {
        CompletionService<StarterBatch> completions = new ExecutorCompletionService<>(IO);
        ArrayList<Future<?>> requests = new ArrayList<>();
        for (int source : sources) {
            final int selected = source;
            requests.add(completions.submit(() -> new StarterBatch(selected, loader.load(selected))));
        }
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budgetMillis);
        LinkedHashMap<String, NativeContentItem> playable = new LinkedHashMap<>();
        try {
            for (int pending = requests.size(); pending > 0; pending--) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) break;
                Future<StarterBatch> done = completions.poll(remaining, TimeUnit.NANOSECONDS);
                if (done == null) break;
                try {
                    StarterBatch batch = done.get();
                    if (batch.items == null) continue;
                    LinkedHashMap<String, NativeContentItem> arrived = new LinkedHashMap<>();
                    for (NativeContentItem item : batch.items) {
                        if (item != null && NativeContentItem.KIND_MEDIA.equals(item.kind)
                                && item.url != null && !item.url.isEmpty()) {
                            playable.putIfAbsent(item.url, item);
                            arrived.putIfAbsent(item.url, item);
                        }
                    }
                    if (onCandidates != null) {
                        ArrayList<NativeContentItem> early = new ArrayList<>(arrived.values());
                        Collections.shuffle(early, random);
                        int limit = ChaosStartupPreloader.STARTER_ITEMS;
                        onCandidates.accept(new ArrayList<>(early.subList(0, Math.min(limit, early.size()))));
                    } else if (!playable.isEmpty()) break;
                } catch (java.util.concurrent.ExecutionException ignored) {
                    // The other two feeds may still be usable.
                }
            }
            ArrayList<NativeContentItem> queue = new ArrayList<>(playable.values());
            Collections.shuffle(queue, random);
            return new ArrayList<>(queue.subList(0,
                    Math.min(ChaosStartupPreloader.STARTER_ITEMS, queue.size())));
        } finally {
            for (Future<?> request : requests) request.cancel(true);
        }
    }

    private static final class StarterBatch {
        final int source;
        final List<NativeContentItem> items;

        StarterBatch(int source, List<NativeContentItem> items) {
            this.source = source;
            this.items = items;
        }
    }
}
