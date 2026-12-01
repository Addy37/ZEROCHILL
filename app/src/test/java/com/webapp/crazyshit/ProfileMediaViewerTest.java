package com.webapp.crazyshit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.util.Arrays;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = android.app.Application.class, sdk = 35)
public class ProfileMediaViewerTest {
    private ProfileContent.Tile tile(String key, String kind, String url) {
        ProfileContent.Tile tile = new ProfileContent.Tile(key, key);
        tile.media = new NativeContentItem(kind, key, url, "", "", "", "");
        return tile;
    }

    @Test public void queuePreservesDisclosedMediaOrderAndSkipsDeadAndCreatorTiles() {
        ProfileContent.Tile one = tile("first", NativeContentItem.KIND_MEDIA, "https://fixture.invalid/first");
        ProfileContent.Tile two = tile("second", NativeContentItem.KIND_IMAGE, "https://fixture.invalid/second.jpg");
        ProfileContent.Tile dead = new ProfileContent.Tile("legacy", "Unavailable");
        ProfileContent.Tile creator = tile("creator", NativeContentItem.KIND_CREATOR, "https://fixture.invalid/creator");
        assertEquals(Arrays.asList(one.media, two.media),
                ProfileMediaViewer.queue(Arrays.asList(one, dead, creator, two, one), two));
        assertNull(ProfileMediaViewer.item(dead));
        assertNull(ProfileMediaViewer.item(creator));
    }
}
