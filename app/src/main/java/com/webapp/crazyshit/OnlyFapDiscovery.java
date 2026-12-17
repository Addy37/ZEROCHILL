package com.webapp.crazyshit;

import android.content.Context;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

/** One All Content refresh. Source workers publish complete, generation-scoped allocations. */
final class OnlyFapDiscovery {
    static final int HAVEN = 4;
    private static final int ROW = 30;
    private static final int HAVEN_SHARE = 12;
    private final Map<Integer, List<NativeContentItem>> pools = new HashMap<>();
    private final Map<String, String> links = new HashMap<>();
    private final long seed;
    private final Consumer<Rows> publish;
    private boolean rankingsComplete;
    private Rows last;

    static final class Rows {
        final List<NativeContentItem> recent, hot, popular, discover;
        Rows(List<NativeContentItem> recent, List<NativeContentItem> hot,
                List<NativeContentItem> popular, List<NativeContentItem> discover) {
            this.recent = recent;
            this.hot = hot;
            this.popular = popular;
            this.discover = discover;
        }
    }

    static OnlyFapDiscovery create(Context context, Rows previous, Consumer<Rows> publish) {
        List<ManualCreatorMergeStore.Group> manual = ManualCreatorMergeStore.load(context);
        OnlyFapDiscovery session = new OnlyFapDiscovery(CreatorCatalog.discovery(context), manual,
                new Random().nextLong(), publish);
        if (previous != null) session.retain(previous);
        return session;
    }

    // Auto-refresh keeps the last good rankings until each independent source replaces its pool.
    private void retain(Rows previous) {
        pools.put(FapzoneCreatorRepository.MODE_NEW, previous.recent);
        pools.put(FapzoneCreatorRepository.MODE_HOT, previous.hot);
        List<NativeContentItem> popular = new ArrayList<>(), discover = new ArrayList<>(), haven = new ArrayList<>();
        for (NativeContentItem item : previous.popular) {
            if (OnlyHavenRepository.isOnlyHavenUrl(item.url)) haven.add(item);
            else popular.add(item);
        }
        for (NativeContentItem item : previous.discover) {
            if (FapelloRepository.isModelUrl(item.url)) discover.add(item);
        }
        pools.put(FapzoneCreatorRepository.MODE_POPULAR, popular);
        pools.put(FapzoneCreatorRepository.MODE_TOP_50, discover);
        if (RemoteSourceConfigManager.snapshot().onlyHaven.enabled) pools.put(HAVEN, haven);
        rankingsComplete = true;
    }

    OnlyFapDiscovery(List<NativeContentItem> catalog, List<ManualCreatorMergeStore.Group> manual,
            long seed, Consumer<Rows> publish) {
        this.seed = seed;
        this.publish = publish;
        Map<String, String> routes = new HashMap<>();
        for (NativeContentItem item : catalog) {
            if (manual.isEmpty() && item.creatorProfileUrls.size() <= 1
                    && (item.creatorProfileUrls.isEmpty() || item.url.equals(item.creatorProfileUrls.get(0)))) continue;
            if (!eligible(item)) continue;
            associate(item);
            // Manual groups store favorite keys. Ambiguous legacy names cannot identify a route.
            if (!manual.isEmpty()) routes.merge(CreatorFavoriteStore.key(item), profile(item.url), (a, b) -> a.equals(b) ? a : "");
        }
        for (ManualCreatorMergeStore.Group group : manual) {
            String first = "";
            for (String key : group.keys) {
                String route = routes.getOrDefault(key, "");
                if (route.isEmpty()) continue;
                if (first.isEmpty()) first = route;
                else join(first, route);
            }
        }
    }

    private static String profile(String url) {
        if (FapelloRepository.isModelUrl(url)) return OnlyFapCreatorResults.profileKey(url);
        if (!OnlyHavenRepository.isOnlyHavenUrl(url)) return "";
        String key = OnlyFapCreatorResults.profileKey(url);
        return key.matches("cum[.]st/creators/[^/]+/[^/]+") ? key : "";
    }

    static boolean eligible(NativeContentItem item) {
        return item != null && item.isCreator() && !item.title.trim().isEmpty() && !profile(item.url).isEmpty();
    }

    private void associate(NativeContentItem item) {
        if (item.creatorProfileUrls.isEmpty()) return;
        String key = profile(item.url);
        for (String url : item.creatorProfileUrls) {
            String other = profile(url);
            if (!other.isEmpty()) join(key, other);
        }
    }

    private String root(String key) {
        String current = key;
        while (links.containsKey(current)) current = links.get(current);
        if (!key.equals(current)) links.put(key, current);
        return current;
    }

    private void join(String a, String b) {
        String left = root(a), right = root(b);
        if (!left.equals(right)) links.put(right, left);
    }

    synchronized void update(int mode, List<NativeContentItem> items, boolean finishedRanks) {
        if (Thread.currentThread().isInterrupted()) return;
        List<NativeContentItem> valid = new ArrayList<>();
        for (NativeContentItem item : items) {
            if (!eligible(item) || (mode == HAVEN) != OnlyHavenRepository.isOnlyHavenUrl(item.url)) continue;
            associate(item);
            valid.add(item);
        }
        if (!valid.isEmpty()) pools.put(mode, valid);
        rankingsComplete |= finishedRanks;
        Set<String> used = new HashSet<>();
        List<NativeContentItem> recent = take(pool(FapzoneCreatorRepository.MODE_NEW), used, ROW);
        List<NativeContentItem> hot = take(pool(FapzoneCreatorRepository.MODE_HOT), used, ROW);
        // Reserve the head of OnlyHaven's ranking while Fapello is still resolving.
        List<NativeContentItem> ranked = interleave(
                take(pool(FapzoneCreatorRepository.MODE_POPULAR), new HashSet<>(used), ROW),
                take(pool(HAVEN), new HashSet<>(used), ROW));
        List<NativeContentItem> popular = take(ranked, used, rankingsComplete ? ROW : HAVEN_SHARE);
        List<NativeContentItem> fapello = new ArrayList<>(pool(FapzoneCreatorRepository.MODE_TOP_50));
        fapello.addAll(pool(FapzoneCreatorRepository.MODE_POPULAR));
        List<NativeContentItem> haven = new ArrayList<>(pool(HAVEN));
        // Shuffle each eligible pool once per refresh, independent of callback order.
        Random random = new Random(seed);
        Collections.shuffle(haven, random);
        Collections.shuffle(fapello, random);
        List<NativeContentItem> left = take(fapello, new HashSet<>(used), ROW);
        List<NativeContentItem> right = take(haven, new HashSet<>(used), ROW);
        List<NativeContentItem> discover = take(interleave(left, right), used, FapzoneCreatorRepository.DISCOVER_ITEMS);
        if (last != null && last.recent.equals(recent) && last.hot.equals(hot)
                && last.popular.equals(popular) && last.discover.equals(discover)) return;
        last = new Rows(recent, hot, popular, discover);
        publish.accept(last);
    }

    private List<NativeContentItem> pool(int mode) {
        return pools.getOrDefault(mode, Collections.emptyList());
    }

    private List<NativeContentItem> take(List<NativeContentItem> items, Set<String> used, int limit) {
        List<NativeContentItem> row = new ArrayList<>();
        for (NativeContentItem item : items) {
            if (used.add(root(profile(item.url)))) row.add(item);
            if (row.size() == limit) break;
        }
        return row;
    }

    // Weighted round robin preserves provider order and drains either source on exhaustion.
    private static List<NativeContentItem> interleave(List<NativeContentItem> a, List<NativeContentItem> b) {
        List<NativeContentItem> result = new ArrayList<>(a.size() + b.size());
        int left = 0, right = 0;
        while (left < a.size() || right < b.size()) {
            int slot = result.size() % 5;
            if (left == a.size() || right < b.size() && (slot == 1 || slot == 3)) result.add(b.get(right++));
            else result.add(a.get(left++));
        }
        return result;
    }
}
