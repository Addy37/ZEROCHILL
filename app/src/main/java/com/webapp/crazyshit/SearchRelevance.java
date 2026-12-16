package com.webapp.crazyshit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;

/** Stable title match ordering. Does not drop results or call the network. */
final class SearchRelevance {
    private SearchRelevance() {}

    static List<NativeContentItem> prefer(String query, List<NativeContentItem> items) {
        if (items == null || items.size() < 2) return items;
        if (query == null || query.trim().length() < 2) return items;
        SpotlightMatch.Query needle = new SpotlightMatch.Query(query);
        // Multiple sections can rebind during a search. Normalize each title once per pass.
        IdentityHashMap<NativeContentItem, Integer> scores = new IdentityHashMap<>();
        for (NativeContentItem item : items) scores.put(item, needle.score(item == null ? "" : item.title));
        ArrayList<NativeContentItem> ordered = new ArrayList<>(items);
        ordered.sort(Comparator.comparingInt(scores::get));
        return ordered;
    }
}
