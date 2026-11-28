package com.webapp.crazyshit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;

/** Immutable projections built on the search worker, never when a source chip is tapped. */
final class OnlyFapResultSnapshot {
    private final EnumMap<OnlyFapSearchSource, List<NativeContentItem>> bySource =
            new EnumMap<>(OnlyFapSearchSource.class);

    static final OnlyFapResultSnapshot EMPTY = new OnlyFapResultSnapshot(Collections.emptyList());

    private OnlyFapResultSnapshot(List<NativeContentItem> merged) {
        for (OnlyFapSearchSource source : OnlyFapSearchSource.values())
            bySource.put(source, Collections.unmodifiableList(source.filter(merged)));
    }

    List<NativeContentItem> results(OnlyFapSearchSource source) {
        return bySource.get(source);
    }

    OnlyFapResultSnapshot append(List<NativeContentItem> next) {
        if (next == null || next.isEmpty()) return this;
        List<NativeContentItem> merged = OnlyFapCreatorResults.prioritizeConfirmed(
                OnlyFapCreatorResults.merge(results(OnlyFapSearchSource.ALL), next, 160), 80);
        return new OnlyFapResultSnapshot(merged);
    }
}
