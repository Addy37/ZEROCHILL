package com.webapp.crazyshit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;

/** Immutable projections built on the search worker, never when a source chip is tapped. */
final class OnlyFapResultSnapshot {
    private final EnumMap<OnlyFapSearchSource, List<NativeContentItem>> bySource =
            new EnumMap<>(OnlyFapSearchSource.class);

    private final java.util.Map<String, String> availabilityLabels;
    private final List<NativeContentItem> mergeOrder;
    private final java.util.Set<String> currentProfiles;
    private final java.util.Map<String, CreatorProfileAvailability.Status> observations;

    static final OnlyFapResultSnapshot EMPTY = new OnlyFapResultSnapshot(Collections.emptyList());

    private OnlyFapResultSnapshot(List<NativeContentItem> merged) {
        this(merged, java.util.Collections.emptyMap(), merged, Collections.emptySet(), Collections.emptyMap());
    }

    private OnlyFapResultSnapshot(List<NativeContentItem> merged, java.util.Map<String, String> labels,
                                  List<NativeContentItem> mergeOrder, java.util.Set<String> current,
                                  java.util.Map<String, CreatorProfileAvailability.Status> observed) {
        currentProfiles = current;
        observations = observed;
        this.mergeOrder = Collections.unmodifiableList(new ArrayList<>(mergeOrder));
        availabilityLabels = java.util.Collections.unmodifiableMap(new java.util.HashMap<>(labels));
        for (OnlyFapSearchSource source : OnlyFapSearchSource.values())
            bySource.put(source, Collections.unmodifiableList(source.filter(merged)));
    }

    List<NativeContentItem> results(OnlyFapSearchSource source) {
        return bySource.get(source);
    }

    java.util.Map<String, String> availabilityLabels() { return availabilityLabels; }

    OnlyFapResultSnapshot refresh(java.util.Map<String, CreatorProfileAvailability.Status> latest) {
        return observations.equals(latest) ? this : annotate(latest, currentProfiles);
    }

    // Stable sorting retains the existing relevance order within each evidence tier.
    OnlyFapResultSnapshot annotate(java.util.Map<String, CreatorProfileAvailability.Status> observed,
                                    java.util.Set<String> current) {
        List<NativeContentItem> items = new ArrayList<>(mergeOrder);
        java.util.Map<String, String> labels = new java.util.HashMap<>();
        java.util.Map<String, Integer> ranks = new java.util.HashMap<>();
        for (NativeContentItem item : items) {
            String id = OnlyFapCreatorResults.key(item);
            String key = CreatorProfileAvailability.key(item.url);
            CreatorProfileAvailability.Status state = observed.getOrDefault(key, CreatorProfileAvailability.Status.UNKNOWN);
            int rank;
            String label;
            if (state == CreatorProfileAvailability.Status.MISSING) {
                rank = 4;
                label = "Primary profile unavailable (404)";
            } else if (state == CreatorProfileAvailability.Status.LOADED) {
                rank = 0;
                label = "Profile loaded recently";
            } else if (!key.isEmpty() && current.contains(key)) {
                rank = 1;
                label = "Current result · not checked";
            } else if (!OnlyFapCreatorResults.unresolved(item)) {
                rank = 2;
                label = "Saved profile · not checked";
            } else {
                rank = 3;
                label = "Name match · Profile not confirmed";
            }
            ranks.put(id, rank);
            labels.put(id, label);
        }
        items.removeIf(item -> CreatorProfileAvailability.hidden(observed, item));
        items.sort(java.util.Comparator.comparingInt(item -> ranks.get(OnlyFapCreatorResults.key(item))));
        return new OnlyFapResultSnapshot(items, labels, mergeOrder, current, observed);
    }

    OnlyFapResultSnapshot append(List<NativeContentItem> next) {
        if (next == null || next.isEmpty()) return this;
        List<NativeContentItem> merged = OnlyFapCreatorResults.prioritizeConfirmed(
                OnlyFapCreatorResults.merge(mergeOrder, next, 160), 80);
        return new OnlyFapResultSnapshot(merged);
    }
}
