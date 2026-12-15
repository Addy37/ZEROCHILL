package com.webapp.crazyshit;

import android.app.Application;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class OnlyFapDiscoveryTest {
    private OnlyFapDiscovery.Rows rows;
    private int publications;

    private OnlyFapDiscovery session(List<NativeContentItem> catalog, List<ManualCreatorMergeStore.Group> groups) {
        return new OnlyFapDiscovery(catalog, groups, 42, next -> {
            publications++;
            rows = next;
            Set<String> seen = new HashSet<>();
            for (List<NativeContentItem> row : List.of(next.recent, next.hot, next.popular, next.discover))
                for (NativeContentItem item : row) assertTrue(seen.add(item.url));
        });
    }

    private NativeContentItem creator(boolean haven, int index) {
        String url = haven ? "https://cum.st/creators/patreon/" + index : "https://fapello.com/test" + index + "/";
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, "Same", url,
                url + "/portrait.jpg", "", url, "", "", "user" + index);
    }

    private List<NativeContentItem> pool(boolean haven, int start, int count) {
        List<NativeContentItem> items = new ArrayList<>();
        for (int i = start; i < start + count; i++) items.add(creator(haven, i));
        return items;
    }

    @Test public void weightedRanksAndRandomDiscoveryBackfillWithoutCrossingCategories() {
        OnlyFapDiscovery discovery = session(List.of(), List.of());
        discovery.update(4, pool(true, 0, 50), false);
        assertEquals(12, rows.popular.size());
        assertEquals(16, rows.discover.size());
        assertTrue(rows.hot.isEmpty());
        assertTrue(rows.recent.isEmpty());
        discovery.update(1, pool(false, 0, 30), false);
        discovery.update(2, pool(false, 27, 33), false);
        discovery.update(3, pool(false, 55, 30), true);
        discovery.update(0, pool(false, 85, 48), false);
        assertEquals(5, publications);
        assertEquals(30, rows.recent.size());
        assertEquals(30, rows.hot.size());
        assertEquals(creator(false, 30).url, rows.hot.get(0).url);
        assertEquals(30, rows.popular.size());
        assertEquals(12, rows.popular.stream().filter(item -> OnlyHavenRepository.isOnlyHavenUrl(item.url)).count());
        assertEquals(creator(false, 60).url, rows.popular.get(0).url);
        assertEquals(16, rows.discover.size());
        assertTrue(rows.discover.stream().anyMatch(item -> OnlyHavenRepository.isOnlyHavenUrl(item.url)));
        assertTrue(rows.discover.stream().anyMatch(item -> FapelloRepository.isModelUrl(item.url)));
        assertEquals(6, rows.discover.stream().filter(item -> OnlyHavenRepository.isOnlyHavenUrl(item.url)).count());
    }

    @Test public void preserveUnverifiedNamesAndGalleryTargetsButHonorExactLinks() {
        NativeContentItem first = creator(false, 1), other = creator(true, 1);
        OnlyFapDiscovery discovery = session(List.of(), List.of());
        discovery.update(1, List.of(first), false);
        discovery.update(4, List.of(other), false);
        assertSame(other, rows.popular.get(0));
        assertEquals(other.url, CreatorGallerySpec.from(rows.popular.get(0)).profileHint);
        assertEquals(first.imageUrl, rows.recent.get(0).imageUrl);
        NativeContentItem linked = first.withCreatorIdentity(List.of(), List.of(first.url, other.url));
        discovery = session(List.of(linked), List.of());
        discovery.update(4, List.of(other, creator(true, 2)), false);
        discovery.update(1, List.of(first), false);
        assertEquals(1, rows.popular.size());
        assertEquals(creator(true, 2).url, rows.popular.get(0).url);
    }

    @Test public void manualGroupsRequireUnambiguousCatalogRoutesAndUnmergeRestoresBoth() {
        NativeContentItem a = creator(false, 1), b = creator(true, 2);
        ManualCreatorMergeStore.Group pair = new ManualCreatorMergeStore.Group(
                Set.of("user1", "user2"), "user1", "user2");
        for (int state = 0; state < 3; state++) {
            OnlyFapDiscovery discovery = session(state == 2 ? List.of(a, b, creator(true, 1)) : List.of(a, b),
                    state == 1 ? List.of() : List.of(pair));
            discovery.update(1, List.of(a), false);
            discovery.update(4, List.of(b), false);
            assertEquals(state == 0, rows.popular.isEmpty());
        }
    }

    @Test public void independentFallbackFillsRowsAndRejectsDedicatedProfiles() {
        OnlyFapDiscovery discovery = session(List.of(), List.of());
        discovery.update(3, List.of(), true);
        List<NativeContentItem> items = pool(true, 0, 48);
        items.add(0, new NativeContentItem(NativeContentItem.KIND_CREATOR, "Dedicated",
                "https://pawchive.pw/patreon/user/123", "", "", "", ""));
        discovery.update(4, items, false);
        assertEquals(30, rows.popular.size());
        assertEquals(16, rows.discover.size());
        assertTrue(rows.popular.stream().allMatch(item -> OnlyHavenRepository.isOnlyHavenUrl(item.url)));
    }

    @Test public void onePopularityCallServesWarmStartupAndStaleFailure() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        FapzoneCreatorRepository repository = new FapzoneCreatorRepository();
        OnlyFapDiscovery discovery = session(List.of(), List.of());
        int[] requests = {0};
        FapzoneCreatorRepository.PopularSource source = () -> {
            if (++requests[0] > 1) throw new IOException("offline");
            return List.of(new OnlyHavenRepository.Creator("patreon", "7", "Seven", creator(true, 7).url, ""));
        };
        FapzoneCreatorRepository.ProgressListener emit = list -> discovery.update(4, list, false);
        repository.loadHaven(app, source, emit);
        repository.loadHaven(app, source, emit);
        assertEquals(1, requests[0]);
        app.getSharedPreferences("onlyfap_haven_popular_v1", 0).edit().putLong("updated", 0).commit();
        assertThrows(IOException.class, () -> repository.loadHaven(app, source, emit));
        assertEquals(3, publications);
        assertEquals(creator(true, 7).url, rows.popular.get(0).url);
    }
}
