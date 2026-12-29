package com.webapp.crazyshit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Short-lived per-Search-session cache for completed remote source results. */
final class SearchResultCache {
    private static final long TTL_MS = 60_000L;
    private static final int CAPACITY = 64;

    record Page(List<NativeContentItem> items, boolean hasNext) {}

    private static final class CacheEntry {
        final long storedAtMs;
        final List<NativeContentItem> items;
        final boolean hasNext;

        CacheEntry(List<NativeContentItem> items, boolean hasNext) {
            storedAtMs = android.os.SystemClock.elapsedRealtime();
            this.items = new ArrayList<>(items);
            this.hasNext = hasNext;
        }
    }

    private final Map<String, CacheEntry> cache =
            new LinkedHashMap<String, CacheEntry>(CAPACITY, .75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > CAPACITY;
                }
            };

    List<NativeContentItem> get(String source, String query) {
        Page page = getPage(source, query);
        return page == null ? null : page.items();
    }

    synchronized Page getPage(String source, String query) {
        String key = key(source, query);
        if (key.isEmpty()) return null;
        CacheEntry entry = cache.get(key);
        if (entry == null) return null;
        if (android.os.SystemClock.elapsedRealtime() - entry.storedAtMs >= TTL_MS) {
            cache.remove(key);
            return null;
        }
        return new Page(new ArrayList<>(entry.items), entry.hasNext);
    }

    void put(String source, String query, List<NativeContentItem> items) {
        put(source, query, items, false);
    }

    synchronized void put(String source, String query, List<NativeContentItem> items, boolean hasNext) {
        if (items == null || items.isEmpty()) return;
        String key = key(source, query);
        if (key.isEmpty()) return;
        cache.put(key, new CacheEntry(items, hasNext));
    }

    private static String key(String source, String query) {
        String safeSource = source == null ? "" : source.trim().toLowerCase(Locale.US);
        String safeQuery = query == null ? "" : query.trim().toLowerCase(Locale.US)
                .replaceAll("\\s+", " ");
        if (safeSource.isEmpty() || safeQuery.length() < 2) return "";
        return safeSource + "\n" + safeQuery;
    }
}
