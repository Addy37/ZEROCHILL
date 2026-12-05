package com.webapp.crazyshit;

import java.util.*;

/** Already-admitted future clips only; all exclusions are rechecked on restore. No disk writes. */
final class ShitTokWarmCategoryCache {
    static final int MAX_PER_CATEGORY = 10;
    static final long MAX_AGE_MS = 60_000L;
    static final class Entry {
        final NativeContentItem item;
        final CrazyShitRepository.StreamInfo stream;
        final long at;
        Entry(NativeContentItem item, CrazyShitRepository.StreamInfo stream, long at) {
            this.item = item; this.stream = stream; this.at = at;
        }
    }
    private final Map<String, List<Entry>> categories = new LinkedHashMap<>();
    void save(ContentPreference mode, List<NativeContentItem> future,
              Map<String, CrazyShitRepository.StreamInfo> streams, long now) {
        if (mode != ContentPreference.ALL) save(ShitTokSourceMode.ALL, mode, future, streams, now);
    }
    void save(ShitTokSourceMode sources, ContentPreference mode, List<NativeContentItem> future,
              Map<String, CrazyShitRepository.StreamInfo> streams, long now) {
        if (mode == null) return;
        ArrayList<Entry> entries = new ArrayList<>();
        for (NativeContentItem item : future) {
            CrazyShitRepository.StreamInfo stream = streams.get(item.url);
            boolean eligible = ChaosFeedView.allowsLandscape(mode)
                    ? ShitTokOrientation.immersiveEligible(item.aspectRatioHint)
                    : ShitTokOrientation.eligible(item.aspectRatioHint);
            if (stream == null || !eligible) continue;
            entries.add(new Entry(item, stream, now));
            if (entries.size() == MAX_PER_CATEGORY) break;
        }
        // An empty visit must not destroy an earlier still-warm category.
        if (!entries.isEmpty()) categories.put(sources.key(mode), entries);
    }
    void remove(ShitTokSourceMode sources, ContentPreference mode) {
        if (sources != null && mode != null) categories.remove(sources.key(mode));
    }

    List<Entry> peek(ShitTokSourceMode sources, ContentPreference mode) {
        List<Entry> entries = categories.get(sources.key(mode));
        return entries == null ? Collections.emptyList() : entries;
    }

    List<Entry> take(ContentPreference mode, long now) {
        return take(ShitTokSourceMode.ALL, mode, now);
    }
    List<Entry> take(ShitTokSourceMode sources, ContentPreference mode, long now) {
        List<Entry> saved = categories.remove(sources.key(mode));
        ArrayList<Entry> result = new ArrayList<>();
        if (saved != null) for (Entry entry : saved)
            if (now - entry.at <= MAX_AGE_MS) result.add(entry);
        return result;
    }
}
