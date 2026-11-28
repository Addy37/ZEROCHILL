package com.webapp.crazyshit;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class OnlyFapSourceIdentityTest {
    private NativeContentItem creator(String name, String url, String query) {
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, name, url,
                "", "", url, "", "", query);
    }

    @Test public void sourceControlsMatchApprovedOrder() {
        List<SearchProviderControls.Option> options = SearchProviderControls.supported(SearchPanel.Scope.ONLYFAP);
        assertEquals(Arrays.asList("All", "Fapello", "OnlyHaven", "Pawchive", "WikiFeet X"),
                Arrays.asList(options.get(0).label, options.get(1).label, options.get(2).label,
                        options.get(3).label, options.get(4).label));
        assertTrue(SearchProviderControls.supported(SearchPanel.Scope.BUNKR_ALBUMS).isEmpty());
        assertEquals(5, SearchProviderControls.supported(SearchPanel.Scope.EROME).size());
    }

    @Test public void sameUpstreamAccountAndNameMergeIndependentlyOfResponseOrder() {
        NativeContentItem haven = creator("Sample Creator", "https://cum.st/creators/patreon/123", "sample");
        NativeContentItem paw = creator("Sample Creator", "https://pawchive.pw/patreon/user/123", "pawchive:patreon/123");
        for (List<NativeContentItem> order : Arrays.asList(Arrays.asList(haven, paw), Arrays.asList(paw, haven))) {
            List<NativeContentItem> result = OnlyFapCreatorResults.merge(order, null, 20);
            assertEquals(1, result.size());
            NativeContentItem group = result.get(0);
            assertEquals(haven.url, group.url);
            assertEquals(haven.searchQuery, group.searchQuery);
            assertTrue(group.creatorProfileUrls.containsAll(Arrays.asList(haven.url, paw.url)));
            assertSame(group, OnlyFapSearchSource.ONLYHAVEN.filter(result).get(0));
            assertSame(group, OnlyFapSearchSource.PAWCHIVE.filter(result).get(0));
            assertTrue(OnlyFapSearchSource.FAPELLO.filter(result).isEmpty());
            assertTrue(CreatorFavoriteStore.linkedKeys(group).contains("pawchive:patreon/123"));
        }
    }

    @Test public void ownerReviewedAccountPairLinksButNearbyNamesDoNot() {
        NativeContentItem haven = creator("Eipril", "https://cum.st/creators/patreon/199152", "Eipril");
        NativeContentItem paw = creator("Eipril", "https://pawchive.pw/patreon/user/970980", "pawchive:patreon/970980");
        NativeContentItem fox = creator("Eipril_Fox", "https://pawchive.pw/patreon/user/126065355", "pawchive:patreon/126065355");
        List<NativeContentItem> result = OnlyFapCreatorResults.merge(Arrays.asList(haven, paw, fox), null, 20);
        assertEquals(2, result.size());
        NativeContentItem group = result.get(0);
        assertEquals(haven.url, group.url);
        assertTrue(group.creatorProfileUrls.contains(paw.url));
        assertEquals(2, OnlyFapSearchSource.PAWCHIVE.filter(result).size());
        assertTrue(CreatorFavoriteStore.linkedKeys(group).contains("pawchive:patreon/970980"));
    }

    @Test public void verifiedRowsCannotBeCrowdedOutByNameOnlyEntries() {
        NativeContentItem unresolved = creator("Name", "", "name");
        NativeContentItem verified = creator("Verified", "https://cum.st/creators/patreon/123", "verified");
        assertSame(verified, OnlyFapCreatorResults.prioritizeConfirmed(Arrays.asList(unresolved, verified), 1).get(0));
    }

    @Test public void sharedTitleDoesNotMergeDifferentAccountsOrServices() {
        NativeContentItem haven = creator("Sample Creator", "https://cum.st/creators/patreon/123", "sample");
        NativeContentItem different = creator("Sample Creator", "https://pawchive.pw/patreon/user/456", "pawchive:patreon/456");
        NativeContentItem otherService = creator("Sample Creator", "https://pawchive.pw/fanbox/user/123", "pawchive:fanbox/123");
        NativeContentItem differentName = creator("Another Creator", "https://pawchive.pw/patreon/user/123", "pawchive:patreon/123");
        assertEquals(2, OnlyFapCreatorResults.merge(Arrays.asList(haven, different), null, 20).size());
        assertEquals(2, OnlyFapCreatorResults.merge(Arrays.asList(haven, otherService), null, 20).size());
        assertEquals(2, OnlyFapCreatorResults.merge(Arrays.asList(haven, differentName), null, 20).size());
    }
}
