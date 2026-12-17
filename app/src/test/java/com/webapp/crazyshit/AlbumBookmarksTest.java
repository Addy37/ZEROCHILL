package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.io.IOException;
import java.util.Collections;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class AlbumBookmarksTest {
    private static NativeContentItem album(String url) {
        return new NativeContentItem(NativeContentItem.KIND_SERIES, "Travel", url,
                "https://static.scdn.st/thumbs/file.jpg?token=private", "", "", "", "");
    }

    @Test public void onePrivateLinkSurvivesRenameAndDoesNotFavoriteOrShareFiles() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        String url = "https://bunkr.cr/a/Album42";
        MediaCollectionStore.assignAlbum(context, album(url + "/?page=3"), Collections.emptySet(), "Trips");
        MediaCollectionStore.Group group = MediaCollectionStore.load(context).get(0);
        MediaCollectionStore.assignAlbum(context, album(url), Collections.singleton(group.id), null);
        MediaCollectionStore.rename(context, group.id, "Travel");
        assertEquals(1, MediaCollectionStore.items(context, group.id, true).size());
        FavoriteStore.Item link = MediaCollectionStore.items(context, group.id, true).get(0);
        assertEquals(url, link.url);
        assertEquals(LibraryPlayback.Route.BUNKR_ALBUM, LibraryPlayback.route(link.content));
        assertTrue(MediaCollectionStore.setCover(context, group.id, link));
        MediaCollectionStore.Preview preview = MediaCollectionStore.previews(context).get(0);
        assertEquals("Travel", preview.group.name);
        assertEquals(1, preview.count);
        assertTrue(preview.customCover);
        assertEquals("https://static.scdn.st/thumbs/file.jpg", preview.images.get(0));
        assertTrue(FavoriteStore.mediaFavorites(context).isEmpty());
        assertTrue(FavoriteStore.watchLater(context).isEmpty());
        assertTrue(MediaCollectionStore.previews(context, false).isEmpty());
        assertTrue(ProfileContent.local(context, "collections").isEmpty());
        org.json.JSONObject refresh = MemberCollectionSync.refreshArguments(context, group.id, group);
        assertTrue(refresh.isNull("collection_name"));
        assertTrue(refresh.isNull("video_refs"));
        assertEquals(0, ZeroChillSocialRepository.collectionReferences(context, group.id, 20).length());
    }

    @Test public void mixedCollectionKeepsAlbumsWhenFavoriteIsPruned() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        String id = MediaCollectionStore.create(context, "Trips");
        String url = "https://www.erome.com/a/Abcd1234";
        MediaCollectionStore.assignAlbum(context, album(url), Collections.singleton(id), null);
        NativeContentItem video = OnlyFapVideoMetadata.basic("Video", "https://example.com/video/one", "");
        MediaCollectionStore.assign(context, video, "", Collections.singleton(id));
        assertEquals(2, MediaCollectionStore.previews(context).get(0).count);
        assertEquals(1, MediaCollectionStore.previews(context, false).get(0).count);
        FavoriteStore.setMediaFavorite(context, video, false);
        FavoriteStore.Item link = MediaCollectionStore.items(context, id, true).get(0);
        assertEquals(LibraryPlayback.Route.EROME_ALBUM, LibraryPlayback.route(link.content));
        assertEquals("", link.content.imageUrl);
        MediaCollectionStore.remove(context, id, url);
        assertTrue(MediaCollectionStore.items(context, id, true).isEmpty());
    }

    @Test public void backupRetainsOnlyValidatedAlbumReferences() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        String url = "https://bunkr.cr/a/Album42";
        MediaCollectionStore.assignAlbum(context, album(url), Collections.emptySet(), "Trips");
        JSONArray saved = MediaCollectionStore.encode(MediaCollectionStore.load(context));
        assertFalse(saved.toString().contains("token"));
        JSONArray merged = MediaCollectionStore.merge(saved, Collections.emptyList(), Collections.emptySet());
        assertTrue(MediaCollectionStore.decode(merged.toString()).get(0).albums.containsKey(url));
        assertEquals("", AlbumBookmarks.canonical(url + "#file"));
        assertEquals("", AlbumBookmarks.canonical("https://user@bunkr.cr/a/Abcd"));
        saved.getJSONObject(0).getJSONArray("albums").getJSONObject(0).put("url", "https://other.invalid/a/Abcd");
        try {
            MediaCollectionStore.validate(saved);
            fail("Expected invalid album to be rejected");
        } catch (IOException expected) { }
    }
}
