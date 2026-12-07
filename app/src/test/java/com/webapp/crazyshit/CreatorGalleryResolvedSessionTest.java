package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;
import java.util.Collections;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class CreatorGalleryResolvedSessionTest {
    private static final String PROFILE = "https://fapello.com/fixturecreator/";
    private static final String QUERY = "Fixture creator";
    private static final String FAVORITE = "updated fixture creator";
    private static final String OLD_KEY = "prepared-original-key";

    @Test public void renamedCreatorOpensPreparedSessionButUnrelatedSessionStillRejected() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        String raw = CreatorGallerySpec.sessionKey(QUERY, PROFILE, FAVORITE, null, null, null);
        assertNotEquals(OLD_KEY, raw);
        JSONObject record = new JSONObject().put("key", OLD_KEY).put("profile", PROFILE)
                .put("favorite", "original fixture creator").put("urls", new JSONArray());
        assertTrue(GalleryIndexWorker.preferences(app).edit().putString(OLD_KEY, record.toString()).commit());
        NativeContentItem media = new NativeContentItem(NativeContentItem.KIND_IMAGE, "Fixture",
                "https://fixture.invalid/photo.jpg", "", "", "", "");
        String matched = BunkrGallerySessionStore.createCreator(QUERY, "", OLD_KEY);
        String wrong = BunkrGallerySessionStore.createCreator(QUERY, "", "different-creator-key");
        BunkrGallerySessionStore.replace(matched, Collections.singletonList(media), 1, true);
        BunkrGallerySessionStore.replace(wrong, Collections.singletonList(media), 1, true);
        try {
            assertEquals(OLD_KEY, GalleryIndexWorker.resolvedKey(app, raw, PROFILE, FAVORITE, null));
            try (ActivityController<BunkrGalleryActivity> viewer =
                         Robolectric.buildActivity(BunkrGalleryActivity.class, intent(app, matched, media)).create()) {
                assertFalse(viewer.get().isFinishing());
                BunkrGalleryPagerAdapter adapter = ReflectionHelpers.getField(viewer.get(), "adapter");
                assertNotNull(adapter);
                assertEquals(media.url, adapter.itemAt(0).url);
            }
            try (ActivityController<BunkrGalleryActivity> viewer =
                         Robolectric.buildActivity(BunkrGalleryActivity.class, intent(app, wrong, media)).create()) {
                assertTrue(viewer.get().isFinishing());
            }
        } finally {
            GalleryIndexWorker.preferences(app).edit().remove(OLD_KEY).commit();
        }
    }

    private Intent intent(Context app, String session, NativeContentItem item) {
        return new Intent(app, BunkrGalleryActivity.class)
                .putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, session)
                .putExtra(BunkrGalleryActivity.EXTRA_CREATOR_QUERY, QUERY)
                .putExtra(BunkrGalleryActivity.EXTRA_FAPELLO_PROFILE_URL, PROFILE)
                .putExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_GALLERY_CACHE_KEY, FAVORITE)
                .putExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL, item.url);
    }
}
