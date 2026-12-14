package com.webapp.crazyshit;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class OnlyFapResultSnapshotTest {
    private NativeContentItem creator(String name, String url) {
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, name, url, "", "", "", "", "", name);
    }

    @Test public void sourceSwitchReusesImmutableListsAndSameCombinedIdentity() {
        NativeContentItem haven = creator("Sample", "https://cum.st/creators/patreon/123");
        NativeContentItem paw = creator("Sample", "https://pawchive.pw/patreon/user/123");
        NativeContentItem fapello = creator("Other", "https://fapello.com/other/");
        OnlyFapResultSnapshot initial = OnlyFapResultSnapshot.EMPTY.append(Arrays.asList(haven, fapello));
        OnlyFapResultSnapshot updated = initial.append(Collections.singletonList(paw));
        List<NativeContentItem> all = updated.results(OnlyFapSearchSource.ALL);
        assertEquals(2, all.size());
        assertSame(updated.results(OnlyFapSearchSource.ALL), all);
        assertSame(all.get(0), updated.results(OnlyFapSearchSource.ONLYHAVEN).get(0));
        assertSame(all.get(0), updated.results(OnlyFapSearchSource.PAWCHIVE).get(0));
        assertSame(fapello, updated.results(OnlyFapSearchSource.FAPELLO).get(0));
        assertTrue(initial.results(OnlyFapSearchSource.PAWCHIVE).isEmpty());
        assertSame(updated, updated.append(null));
    }

    @Test public void availabilityRanksCurrentAboveSavedAndKeepsDistinctProfiles() {
        NativeContentItem stale = creator("Fixture Person", "https://fapello.com/fixture-1/");
        NativeContentItem live = creator("Fixture Person", "https://fapello.com/fixture-2/");
        NativeContentItem saved = creator("Another Fixture", "https://fapello.com/other-fixture/");
        String staleKey = CreatorProfileAvailability.key(stale.url);
        String liveKey = CreatorProfileAvailability.key(live.url);
        assertNotEquals(staleKey, liveKey);
        assertEquals(64, staleKey.length());
        assertEquals(staleKey, CreatorProfileAvailability.key("https://fapello.com/fixture-1"));
        OnlyFapResultSnapshot snapshot = OnlyFapResultSnapshot.EMPTY.append(Arrays.asList(stale, saved, live))
                .annotate(Collections.singletonMap(staleKey, CreatorProfileAvailability.Status.MISSING),
                        Collections.singleton(liveKey));
        List<NativeContentItem> results = snapshot.results(OnlyFapSearchSource.ALL);
        assertEquals(2, results.size());
        assertEquals(live.url, results.get(0).url);
        assertEquals(saved.url, results.get(1).url);
        assertFalse(results.contains(stale));
        assertTrue(snapshot.refresh(Collections.emptyMap()).results(OnlyFapSearchSource.ALL).contains(stale));
        NativeContentItem linked = stale.withCreatorIdentity(Collections.emptyList(),
                Arrays.asList(stale.url, "https://cum.st/creators/patreon/123"));
        assertFalse(CreatorProfileAvailability.hidden(
                Collections.singletonMap(staleKey, CreatorProfileAvailability.Status.MISSING), linked));
        assertTrue(snapshot.availabilityLabels().get(OnlyFapCreatorResults.key(stale)).contains("404"));
        assertEquals(results, snapshot.results(OnlyFapSearchSource.FAPELLO));
        assertEquals(3, snapshot.append(Collections.singletonList(live)).results(OnlyFapSearchSource.ALL).size());
    }

    @Test public void observationsExpireAndRejectMalformedOrFutureRecords() {
        long now = 1700000000000L;
        assertEquals(CreatorProfileAvailability.Status.MISSING, CreatorProfileAvailability.status(-now, now));
        assertEquals(CreatorProfileAvailability.Status.LOADED, CreatorProfileAvailability.status(now, now));
        assertEquals(CreatorProfileAvailability.Status.UNKNOWN, CreatorProfileAvailability.status(
                -(now - CreatorProfileAvailability.MISSING_TTL), now));
        assertEquals(CreatorProfileAvailability.Status.UNKNOWN, CreatorProfileAvailability.status(
                now - CreatorProfileAvailability.LOADED_TTL, now));
        assertEquals(CreatorProfileAvailability.Status.UNKNOWN, CreatorProfileAvailability.status(now + 1, now));
        assertEquals(CreatorProfileAvailability.Status.UNKNOWN, CreatorProfileAvailability.status("bad", now));
        assertEquals(CreatorProfileAvailability.Status.UNKNOWN, CreatorProfileAvailability.status(Long.MIN_VALUE, now));
    }

    @Test public void newQueryStartsEmptyAcrossEverySource() {
        for (OnlyFapSearchSource source : OnlyFapSearchSource.values())
            assertTrue(OnlyFapResultSnapshot.EMPTY.results(source).isEmpty());
    }
}
