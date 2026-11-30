package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowDialog;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, shadows = ProfileSharingEditorTest.Profiles.class)
public class ProfileSharingEditorTest {
    private static final String OWNER = "00000000-0000-0000-0000-000000000001";
    private static final String REMOTE = "00000000-0000-0000-0000-000000000002";
    private static ZeroChillSocialRepository.PublicProfile profile;
    private static MediaCollectionStore.Group published;
    private static String removed;
    private static Map<String, Object> styleChanges;
    private ProfileSharingEditor editor;

    @Implements(value = ZeroChillSocialRepository.class, isInAndroidSdk = false)
    public static class Profiles {
        @Implementation protected static void loadProfile(Context context, String id,
                ZeroChillSocialRepository.Callback<ZeroChillSocialRepository.PublicProfile> callback) {
            callback.complete(profile, null);
        }

        @Implementation protected static void saveProfileStyle(Context context, Map<String, Object> changes,
                ZeroChillSocialRepository.Callback<Boolean> callback) {
            styleChanges = changes;
            callback.complete(true, null);
        }

        @Implementation protected static void publishCollection(Context context, MediaCollectionStore.Group group,
                ZeroChillSocialRepository.Callback<Boolean> callback) {
            published = group;
            callback.complete(true, null);
        }

        @Implementation protected static void unpublishCollection(Context context, String id,
                ZeroChillSocialRepository.Callback<Boolean> callback) {
            removed = id;
            callback.complete(true, null);
        }
    }

    @Before public void setUp() throws Exception {
        published = null;
        removed = null;
        styleChanges = null;
        profile = new ZeroChillSocialRepository.PublicProfile(new JSONObject().put("user_id", OWNER)
                .put("avatar_preset", "").put("shared_collections", new JSONArray()
                        .put(new JSONObject().put("id", REMOTE).put("name", "Remote copy"))), true);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        editor = new ProfileSharingEditor(activity, OWNER, () -> true, value -> {});
        activity.setContentView(editor);
        editor.load(false);
    }

    @Test public void selectsOneCollectionAndWaitsForExplicitPublish() throws Exception {
        MediaCollectionStore.Group first = new MediaCollectionStore.Group("one", "Private one", Collections.emptyList());
        MediaCollectionStore.Group second = new MediaCollectionStore.Group("two", "Private two", Collections.emptyList());
        showChoices(java.util.Arrays.asList(first, second));
        assertNull(published);
        select(2);
        assertNull(published);
        latest().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(published);

        showChoices(java.util.Arrays.asList(first, second));
        select(2);
        assertEquals("Publish", latest().getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertSame(second, published);
        assertNull(removed);
    }

    @Test public void removesRemoteCopyWithoutLocalCollection() throws Exception {
        showChoices(Collections.emptyList());
        select(0);
        assertNull(removed);
        latest().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(REMOTE, removed);
        assertNull(published);
    }

    @Test public void visibilitySaveSendsOnlyExplicitlyChangedFields() throws Exception {
        Method method = ProfileSharingEditor.class.getDeclaredMethod("showVisibilityChoices");
        method.setAccessible(true);
        method.invoke(editor);
        latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(styleChanges);

        method.invoke(editor);
        select(3);
        latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(Collections.singletonMap("share_mutual_creators", true), styleChanges);
    }

    private void showChoices(List<MediaCollectionStore.Group> groups) throws Exception {
        Method method = ProfileSharingEditor.class.getDeclaredMethod("showCollectionChoices", List.class);
        method.setAccessible(true);
        method.invoke(editor, groups);
    }

    private static AlertDialog latest() { return (AlertDialog) ShadowDialog.getLatestDialog(); }

    private static void select(int index) {
        android.widget.ListView list = latest().getListView();
        android.view.View row = list.getChildAt(index - list.getFirstVisiblePosition());
        if (row == null) row = list.getAdapter().getView(index, null, list);
        list.performItemClick(row, index, list.getItemIdAtPosition(index));
    }
}
