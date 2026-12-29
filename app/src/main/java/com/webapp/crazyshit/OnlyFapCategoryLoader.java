package com.webapp.crazyshit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** One bounded sequential category load. Publication still passes the page's UI generation gate. */
final class OnlyFapCategoryLoader {
    static final int PAGE_SIZE = 16;
    static final int SHELF_COUNT = 3;
    static final int PAWCHIVE_SHELF_COUNT = 4;

    static int shelfCount(ContentPreference preference) {
        return preference == ContentPreference.PAWCHIVE ? PAWCHIVE_SHELF_COUNT : SHELF_COUNT;
    }

    interface Source {
        Batch fetch(ContentPreference preference, int limit, int offset) throws Exception;
    }
    interface Listener {
        void shelf(int index, List<NativeContentItem> items, boolean failed);
        void finished(boolean failed);
    }
    static final class Batch {
        final List<NativeContentItem> items;
        final boolean hasMore;
        Batch(List<NativeContentItem> items, boolean hasMore) {
            this.items = items;
            this.hasMore = hasMore;
        }
    }

    static void load(ContentPreference preference, Source source, BooleanSupplier current, Listener listener) {
        if (preference == ContentPreference.ALL) throw new IllegalArgumentException("Category required");
        Set<String> seen = new HashSet<>();
        // OnlyHaven home rows are slices of one ranking, not independent page requests.
        boolean singleRanking = preference == ContentPreference.ONLYHAVEN;
        boolean failed = false;
        for (int index = 0; index < shelfCount(preference); index++) {
            if (!live(current)) return;
            Batch batch;
            try {
                batch = source.fetch(preference, PAGE_SIZE, index * PAGE_SIZE);
            } catch (Exception error) {
                if (!live(current)) return;
                failed = true;
                listener.shelf(index, Collections.emptyList(), true);
                if (singleRanking) break; // Preserve every committed row until a successful refresh.
                continue;
            }
            if (!live(current)) return;
            List<NativeContentItem> unique = new ArrayList<>();
            for (NativeContentItem item : batch.items) {
                if (item == null) continue;
                // Canonical OnlyHaven URLs encode service + provider ID. Never deduplicate by display name.
                String identity = identity(item);
                if (!identity.isEmpty() && seen.add(identity)) unique.add(item);
            }
            listener.shelf(index, Collections.unmodifiableList(unique), false);
            if (!batch.hasMore && preference != ContentPreference.PAWCHIVE) {
                if (singleRanking) {
                    // A shorter replacement must retire the previous ranking's trailing rows.
                    for (int next = index + 1; next < shelfCount(preference); next++) {
                        if (!live(current)) return;
                        listener.shelf(next, Collections.emptyList(), false);
                    }
                }
                break;
            }
        }
        if (live(current)) listener.finished(failed);
    }

    static String identity(NativeContentItem item) {
        PawchiveRepository.Creator paw = PawchiveRepository.profile(item.url, "");
        if (paw != null) return paw.profileUrl();
        return item.url.split("[?#]", 2)[0].replaceAll("/+$", "").toLowerCase(java.util.Locale.US);
    }

    private static boolean live(BooleanSupplier current) {
        return !Thread.currentThread().isInterrupted() && current.getAsBoolean();
    }
}
