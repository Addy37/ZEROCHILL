package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.util.Set;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35,
        shadows = {FavoriteMembershipTest.Metadata.class, FavoriteMembershipTest.Session.class})
public class FavoriteMembershipTest {
    @Implements(OnlyFapVideoMetadata.class)
    public static class Metadata {
        @Implementation protected static NativeContentItem decode(JSONObject data, String url) {
            throw new AssertionError("Membership checks must skip embedded item metadata");
        }
    }

    @Implements(ZeroChillSessionStore.class)
    public static class Session {
        static String owner = "";
        @Implementation protected static String currentUserId(Context context) { return owner; }
    }

    private final Context context = RuntimeEnvironment.getApplication();
    private final SharedPreferences prefs = context.getSharedPreferences(MemberBookmarkSync.PREFS, 0);

    @Test public void largeSavedLibraryDoesNotDecodeCardsToCheckOneButton() throws Exception {
        JSONArray library = new JSONArray();
        for (int i = 0; i < 600; i++) {
            JSONObject content = new JSONObject().put("url", "nested").put("references", new JSONArray().put(i));
            library.put(new JSONObject().put("content", content).put("url", "video-" + i));
        }
        library.put(new JSONObject().put("watchLater", "true").put("mediaFavorite", true).put("url", "both"));
        library.put(new JSONObject().put("url", "favorite").put("mediaFavorite", true));
        library.put(new JSONObject().put("url", "removed").put("watchLater", false));
        String saved = library.toString();
        prefs.edit().putString("items", saved).apply();
        assertTrue(FavoriteStore.contains(context, "video-599"));
        assertTrue(FavoriteStore.contains(context, "both"));
        assertFalse(FavoriteStore.contains(context, "favorite"));
        assertFalse(FavoriteStore.contains(context, "removed"));
        assertFalse(FavoriteStore.contains(context, "nested"));
        assertEquals(saved, prefs.getString("items", ""));
    }

    @Test public void pendingRemovalAndRemoteOnlyBookmarksRemainAccountScoped() throws Exception {
        String own = "https://efukt.com/123.html", remote = "https://efukt.com/456.html";
        String member = "member_bookmarks:fixture:";
        JSONObject row = new JSONObject().put("page_url", remote).put("saved_at_ms", 1L).put("video",
                new JSONObject().put("page_url", remote).put("title", "Clip").put("source", "efukt"));
        prefs.edit().putString("items", new JSONArray().put(new JSONObject().put("url", own)).toString())
                .putBoolean(member + "enabled", true)
                .putStringSet(member + "managed", Set.of(own, remote))
                .putString(member + "pending", new JSONObject().put(own, JSONObject.NULL).toString())
                .putString(member + "rows", new JSONArray().put(row).toString()).apply();
        Session.owner = "fixture";
        try {
            assertFalse(FavoriteStore.contains(context, own));
            assertTrue(FavoriteStore.contains(context, remote));
            Session.owner = "another";
            assertTrue(FavoriteStore.contains(context, own));
            assertFalse(FavoriteStore.contains(context, remote));
        } finally {
            Session.owner = "";
        }
    }
}
