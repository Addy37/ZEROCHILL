package com.webapp.crazyshit;

import android.app.Application;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class MemberBookmarkSyncTest {
    @Test public void remoteMembershipMergesWithDeviceFavoritesWithoutDuplicates() throws Exception {
        String first = "https://efukt.com/123.html";
        String second = "https://efukt.com/456.html";
        FavoriteStore.Item local = new FavoriteStore.Item("Favorite", first, 1L, null, true, false);
        FavoriteStore.Item remote = new FavoriteStore.Item("Saved", first, 4L);
        FavoriteStore.Item other = new FavoriteStore.Item("Another", second, 5L);
        List<FavoriteStore.Item> merged = MemberBookmarkSync.mergeRows(Collections.singletonList(local),
                Map.of(first, remote, second, other), Set.of(first, second), new JSONObject());
        assertEquals(2, merged.size());
        assertTrue(merged.get(1).mediaFavorite);
        assertTrue(merged.get(1).watchLater);

        List<FavoriteStore.Item> cleared = MemberBookmarkSync.mergeRows(Arrays.asList(local, other),
                Map.of(first, remote), Set.of(first, second), new JSONObject().put(first, JSONObject.NULL));
        assertEquals(1, cleared.size());
        assertTrue(cleared.get(0).mediaFavorite);
        assertFalse(cleared.get(0).watchLater);
    }

    @Test public void deltaPreservesUnchangedRowsAndRemovesDeletedReferences() throws Exception {
        String first = "https://efukt.com/123.html";
        String second = "https://efukt.com/456.html";
        String third = "https://efukt.com/789.html";
        JSONArray original = new JSONArray().put(row(first)).put(row(second));
        JSONArray changes = new JSONArray()
                .put(new JSONObject().put("page_url", first).put("video", JSONObject.NULL))
                .put(row(third));
        JSONArray merged = MemberBookmarkSync.applyDelta(original.toString(), changes);
        assertEquals(2, merged.length());
        assertEquals(second, merged.getJSONObject(0).getString("page_url"));
        assertEquals(third, merged.getJSONObject(1).getString("page_url"));
    }

    private static JSONObject row(String url) throws Exception {
        return new JSONObject().put("page_url", url).put("saved_at_ms", 1L).put("video",
                new JSONObject().put("page_url", url).put("title", "Clip").put("source", "efukt"));
    }
}
