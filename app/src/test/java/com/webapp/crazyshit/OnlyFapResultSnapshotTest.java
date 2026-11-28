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

    @Test public void newQueryStartsEmptyAcrossEverySource() {
        for (OnlyFapSearchSource source : OnlyFapSearchSource.values())
            assertTrue(OnlyFapResultSnapshot.EMPTY.results(source).isEmpty());
    }
}
