package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public final class ProfileCreatorMetadataTest {
    private final Context context = RuntimeEnvironment.getApplication();

    private ProfileContent.Tile creator(String key, String name) throws Exception {
        JSONObject row = new JSONObject().put("creator_key", key).put("creator_name", name);
        return ProfileContent.remote(context, "other-member", "creators", new JSONArray().put(row)).get(0);
    }

    @Test public void publicPawchiveKeyRestoresOfficialPortraitWithoutChangingLocalLibrary() throws Exception {
        String key = "pawchive:patreon/123";
        ProfileContent.Tile tile = creator(key, "Sample artist");
        assertEquals("Sample artist", tile.title);
        assertEquals(key, CreatorFavoriteStore.key(tile.media));
        assertEquals("https://pawchive.pw/icons/patreon/123", tile.media.imageUrl);
        assertEquals("https://pawchive.pw/patreon/user/123", tile.creator.galleryItem().url);
        assertEquals("https://pawchive.pw/icons/fanbox/123", creator("pawchive:fanbox/123", "").media.imageUrl);
        assertTrue(CreatorFavoriteStore.names(context).isEmpty());
        assertTrue(CreatorCatalog.profileCandidates(context).isEmpty());
    }

    @Test public void sourceIsNeverInferredFromNamesOrMalformedKeys() throws Exception {
        for (String key : new String[]{"sample", "123", "patreon/123", "onlyhaven:patreon/123",
                "pawchive:patreon/abc", "pawchive:../123", "pawchive:patreon/123/",
                "pawchive:patreon/123?x", "pawchive:/123", "pawchive:patreon/"}) {
            ProfileContent.Tile tile = creator(key, "pawchive:patreon/123");
            assertNull(key, tile.media);
            assertEquals(key, "", tile.creator.galleryItem().url);
            assertEquals(key, tile.creator.galleryItem().searchQuery);
        }
    }

    @Test public void existingLocalMetadataKeepsPriority() throws Exception {
        NativeContentItem known = PawchiveRepository.creatorItem(
                new PawchiveRepository.Creator("patreon", "123", "Known artist", 0));
        CreatorCatalog.remember(context, Collections.singletonList(known));
        ProfileContent.Tile tile = creator("pawchive:patreon/123", "Public name");
        assertEquals("Public name", tile.title);
        assertEquals("Known artist", tile.media.title);
    }
}
