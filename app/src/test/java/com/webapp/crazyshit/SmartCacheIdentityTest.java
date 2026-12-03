package com.webapp.crazyshit;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

public class SmartCacheIdentityTest {
    private static final String FAPELLO = "https://fapello.com/creator/";
    private static final String HAVEN = "https://cum.st/creators/patreon/123";
    private static final String OTHER = "https://fapello.com/other/";

    private static JSONObject record(String key, String profile, String favorite, String... urls)
            throws Exception {
        return new JSONObject().put("key", key).put("profile", profile)
                .put("favorite", favorite).put("urls", new JSONArray(Arrays.asList(urls)));
    }

    @Test public void exactKeyWinsEvenForManualGroup() throws Exception {
        JSONObject existing = record("requested", "", "merged:v2:one");
        assertEquals("requested", SmartCacheIdentity.findKey("requested", "", "merged:v2:one",
                Collections.emptyList(), Collections.singletonList(existing)));
    }

    @Test public void changedNameReusesUniqueDirectProfileAndAddedSupplement() throws Exception {
        JSONObject old = record("old-key", FAPELLO, "old favorite", FAPELLO);
        assertEquals("old-key", SmartCacheIdentity.findKey("new-key", FAPELLO, "new favorite",
                Arrays.asList(FAPELLO, HAVEN), Collections.singletonList(old)));
    }

    @Test public void removedMemberAndConflictingAccountStaySeparate() throws Exception {
        JSONObject old = record("old-key", FAPELLO, "old", FAPELLO, HAVEN);
        assertEquals("new-key", SmartCacheIdentity.findKey("new-key", FAPELLO, "new",
                Collections.singletonList(FAPELLO), Collections.singletonList(old)));
        assertEquals("new-key", SmartCacheIdentity.findKey("new-key", FAPELLO, "new",
                Arrays.asList(FAPELLO, OTHER, HAVEN), Collections.singletonList(old)));
    }

    @Test public void ambiguousAndManualRecordsStaySeparate() throws Exception {
        JSONObject first = record("old-one", FAPELLO, "name one");
        JSONObject second = record("old-two", FAPELLO, "name two");
        assertEquals("new-key", SmartCacheIdentity.findKey("new-key", FAPELLO, "new",
                Collections.emptyList(), Arrays.asList(first, second)));
        JSONObject manual = record("old-manual", FAPELLO, "merged:v2:one");
        assertEquals("new-key", SmartCacheIdentity.findKey("new-key", FAPELLO, "new",
                Collections.emptyList(), Collections.singletonList(manual)));
        assertEquals("new-key", SmartCacheIdentity.findKey("new-key", FAPELLO, "merged:v2:two",
                Collections.emptyList(), Collections.singletonList(first)));
    }

    @Test public void unknownAndAlbumProfilesDoNotAuthorizeFallback() throws Exception {
        JSONObject old = record("old-key", "https://example.invalid/creator", "same");
        assertEquals("new-key", SmartCacheIdentity.findKey("new-key", "https://example.invalid/creator",
                "same", Collections.emptyList(), Collections.singletonList(old)));
        assertEquals("new-key", SmartCacheIdentity.findKey("new-key", "https://www.erome.com/a/abcdef",
                "same", Collections.emptyList(), Collections.singletonList(old)));
        JSONObject known = record("known", FAPELLO, "old");
        assertEquals("new-key", SmartCacheIdentity.findKey("new-key", FAPELLO, "new",
                Collections.singletonList("https://example.invalid/unknown-profile"),
                Collections.singletonList(known)));
        assertEquals("", SmartCacheIdentity.providerKey("https://bunkr.cr/a/album"));
    }
}
