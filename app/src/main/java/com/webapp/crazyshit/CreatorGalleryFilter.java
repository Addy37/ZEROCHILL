package com.webapp.crazyshit;

import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Local view of loaded creator posts. The gallery session and its cursors stay in source order. */
final class CreatorGalleryFilter {
    static final int SOURCE = 0, NEWEST = 1, OLDEST = 2;
    static final int MAX_QUERY = 100;
    static final CreatorGalleryFilter DEFAULT = new CreatorGalleryFilter("", SOURCE);

    final String query;
    final int order;
    private final String[] terms;

    CreatorGalleryFilter(String query, int order) {
        String raw = query == null ? "" : query.trim();
        this.query = raw.substring(0, Math.min(raw.length(), MAX_QUERY));
        this.order = order == NEWEST || order == OLDEST ? order : SOURCE;
        terms = this.query.toLowerCase(Locale.ROOT).split("\\s+");
    }

    boolean active() { return order != SOURCE || !query.isEmpty(); }

    boolean matches(NativeContentItem item) {
        if (query.isEmpty()) return true;
        String text = (item.title + " " + item.description).toLowerCase(Locale.ROOT);
        String keywords = item.galleryPost.keywords.toLowerCase(Locale.ROOT);
        for (String term : terms) {
            if (term.startsWith("#") && term.length() > 1) {
                if (!hasWord(text, term) && !hasWord(keywords, term.substring(1))) return false;
            } else if (!text.contains(term) && !keywords.contains(term)) return false;
        }
        return true;
    }

    private static boolean hasWord(String text, String word) {
        for (int start = text.indexOf(word); start >= 0; start = text.indexOf(word, start + 1)) {
            int end = start + word.length();
            if ((start == 0 || !wordChar(text.charAt(start - 1)))
                    && (end == text.length() || !wordChar(text.charAt(end)))) return true;
        }
        return false;
    }

    private static boolean wordChar(char c) { return c == '_' || Character.isLetterOrDigit(c); }

    Comparator<NativeContentItem> comparator(Map<String, Integer> sourceOrder, Set<String> favorites) {
        Comparator<NativeContentItem> primary;
        if (order == SOURCE) {
            primary = Comparator.comparingInt(item -> favorites.contains(item.url) ? 0 : 1);
        } else {
            // Undated posts stay together in source order after dated posts in either direction.
            primary = Comparator.comparingLong(item -> item.publishedAtMillis <= 0 ? Long.MAX_VALUE
                    : order == NEWEST ? -item.publishedAtMillis : item.publishedAtMillis);
        }
        return primary.thenComparingInt(item -> sourceOrder.getOrDefault(item.url, Integer.MAX_VALUE));
    }
}
