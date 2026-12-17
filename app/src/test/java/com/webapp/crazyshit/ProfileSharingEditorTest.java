package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h800dp",
        shadows = {ProfileSharingEditorTest.Profiles.class, ProfileSharingEditorTest.Privacy.class,
                ProfileSharingEditorTest.Banners.class})
public class ProfileSharingEditorTest {
    private static final String OWNER = "00000000-0000-0000-0000-000000000001";
    private static final String REMOTE = "00000000-0000-0000-0000-000000000002";
    private static JSONObject profile;
    private static MediaCollectionStore.Group published;
    private static String removed;
    private static Map<String, Object> styleChanges;
    private static JSONObject privacyChanges;
    private static boolean failPrivacy;
    private ProfileSharingEditor editor;
    private int refreshes;

    @Implements(value = ZeroChillSocialRepository.class, isInAndroidSdk = false)
    public static class Profiles {
        @Implementation protected static void loadProfile(Context context, String id,
                ZeroChillSocialRepository.Callback<ZeroChillSocialRepository.PublicProfile> callback) {
            callback.complete(new ZeroChillSocialRepository.PublicProfile(profile, true), null);
        }

        @Implementation protected static void saveProfileStyle(Context context, Map<String, Object> changes,
                ZeroChillSocialRepository.Callback<Boolean> callback) {
            styleChanges = changes;
            for (Map.Entry<String, Object> entry : changes.entrySet()) put(profile, entry.getKey(), entry.getValue());
            callback.complete(true, null);
        }

        @Implementation protected static void saveFeaturedCreators(Context context,
                List<ZeroChillSocialRepository.SharedCreator> creators, ZeroChillSocialRepository.Callback<Boolean> callback) {
            JSONArray featured = new JSONArray();
            for (ZeroChillSocialRepository.SharedCreator creator : creators) {
                JSONObject item = new JSONObject();
                put(item, "creator_key", creator.key);
                put(item, "creator_name", creator.name);
                featured.put(item);
            }
            put(profile, "featured_creators", featured);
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

    @Implements(value = LibraryBanner.class, isInAndroidSdk = false)
    public static class Banners {
        @Implementation protected static void publishPreset(Context context, String owner, String id,
                ZeroChillSocialRepository.Callback<Boolean> callback) {
            assertEquals(OWNER, owner);
            Profiles.saveProfileStyle(context, Collections.singletonMap("banner_preset", id), callback);
        }
    }

    @Implements(value = MemberProfileRepository.class, isInAndroidSdk = false)
    public static class Privacy {
        @Implementation protected static void savePrivacy(Context context, JSONObject changes,
                ZeroChillSocialRepository.Callback<Boolean> callback) {
            privacyChanges = changes;
            callback.complete(!failPrivacy, null);
        }
    }

    @Before public void setUp() throws Exception {
        published = null;
        removed = null;
        styleChanges = null;
        privacyChanges = null;
        failPrivacy = false;
        profile = new JSONObject().put("user_id", OWNER).put("display_name", "My profile")
                .put("avatar_preset", "").put("shared_collections", new JSONArray()
                        .put(new JSONObject().put("id", REMOTE).put("name", "Remote copy")));
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        editor = new ProfileSharingEditor(activity, OWNER, () -> true, value -> {}, () -> {});
        activity.setContentView(editor);
        editor.setEditing(true);
        editor.setMemberState(new MemberProfileRepository.State(new JSONObject()
                .put("require_follow_approval", false)
                .put("legacy_creators_shared", true)
                .put("visibility", new JSONObject().put("collections", "friends"))), () -> refreshes++);
        editor.load(false);
    }

    @Test public void nestedPageEntrancePreservesControlStateAndCanBeCleared() {
        Context context = editor.getContext();
        context.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", true).commit();
        org.junit.Assume.assumeTrue(ZeroChillMotion.animationsEnabled(context));
        ProfileEditorPage page = new ProfileEditorPage(context, "Audience", () -> {}, true);
        android.widget.LinearLayout group = new android.widget.LinearLayout(context);
        group.setOrientation(android.widget.LinearLayout.VERTICAL);
        page.body.addView(group);
        page.entranceGroup(group);
        View first = new View(context), second = new View(context);
        group.addView(first);
        group.addView(second);
        second.setAlpha(.55f);
        second.setEnabled(false);
        page.playEntrance(false);
        assertNotNull(first.getAnimation());
        assertNotNull(second.getAnimation());
        assertEquals(55L, second.getAnimation().getStartOffset());
        assertEquals(.55f, second.getAlpha(), 0f);
        assertFalse(second.isEnabled());
        page.clearEntrance();
        assertNull(first.getAnimation());
        assertNull(second.getAnimation());
        page.playEntrance(true);
        assertNotNull(second.getAnimation());
        page.clearEntrance();
    }

    @Test public void collectionCardsPreviewWithoutPublishingAndRequireExplicitAction() {
        MediaCollectionStore.Group group = new MediaCollectionStore.Group("local", "Private picks", Collections.emptyList());
        showCollections(Collections.singletonList(new MediaCollectionStore.Preview(group, 1, Collections.emptyList())));
        assertNotNull(findText(menu(), "Private · On this device"));
        assertNotNull(findText(menu(), "Published · Friends only"));

        SocialVideoReference video = SocialVideoReference.fromItem(new NativeContentItem(
                NativeContentItem.KIND_MEDIA, "Preview clip", "https://efukt.com/12345_Clip.html", "", "", "", ""));
        assertNotNull(video);
        ReflectionHelpers.callInstanceMethod(editor, "showCollectionPreview",
                ReflectionHelpers.ClassParameter.from(String.class, group.name),
                ReflectionHelpers.ClassParameter.from(MediaCollectionStore.Group.class, group),
                ReflectionHelpers.ClassParameter.from(ZeroChillSocialRepository.SharedCollection.class, null),
                ReflectionHelpers.ClassParameter.from(List.class, Collections.singletonList(video)));
        assertNotNull(findText(menu(), "Preview clip"));
        assertNull(published);
        Dialog active = ShadowDialog.getLatestDialog();
        active.onBackPressed();
        assertNotNull(findText(menu(), "Private picks"));
        assertNull(published);

        ReflectionHelpers.callInstanceMethod(editor, "showCollectionPreview",
                ReflectionHelpers.ClassParameter.from(String.class, group.name),
                ReflectionHelpers.ClassParameter.from(MediaCollectionStore.Group.class, group),
                ReflectionHelpers.ClassParameter.from(ZeroChillSocialRepository.SharedCollection.class, null),
                ReflectionHelpers.ClassParameter.from(List.class, Collections.singletonList(video)));
        tapText(menu(), "Publish collection");
        assertSame(group, published);
        assertNull(removed);
    }

    @Test public void removesRemoteCopyWithoutLocalCollection() {
        showCollections(Collections.emptyList());
        tapRow(menu(), "Preview Remote copy,");
        assertNotNull(findText(menu(), "Collection preview"));
        assertNull(removed);
        tapText(menu(), "Remove from profile");
        assertEquals(REMOTE, removed);
        assertNull(published);
    }

    @Test public void featuredSelectionSurvivesSearchLimitAndSave() {
        List<NativeContentItem> favorites = new ArrayList<>();
        for (int i = 1; i <= 7; i++) favorites.add(new NativeContentItem(
                NativeContentItem.KIND_CREATOR, "Creator " + i, "https://fapello.com/creator-" + i + "/", "", "", "", ""));
        showFeatured(favorites);
        EditText search = (EditText) find(menu(), view -> view instanceof EditText);
        for (int i = 1; i <= 7; i++) {
            search.setText("Creator " + i);
            creatorCard(i).performClick();
        }
        assertNotNull(findText(menu(), "6/6 selected · Remove one to add another"));
        assertFalse(creatorCard(7).isSelected());
        search.setText("Creator 1");
        assertTrue(creatorCard(1).isSelected());
        creatorCard(1).performClick();
        search.setText("Creator 7");
        creatorCard(7).performClick();
        assertTrue(creatorCard(7).isSelected());
        assertNull(profile.optJSONArray("featured_creators"));

        Bundle draft = editor.saveDraft();
        editor.close();
        editor.restoreDraft(draft);
        showFeatured(favorites);
        assertTrue(creatorCard(7).isSelected());
        tapText(menu(), "Save featured creators");
        assertEquals(6, profile.optJSONArray("featured_creators").length());

        showFeatured(favorites);
        search = (EditText) find(menu(), view -> view instanceof EditText);
        search.setText("Creator 7");
        assertTrue(creatorCard(7).isSelected());
    }

    @Test public void privacyAndSyncSaveOneSettingAndRetainFailedDraft() throws Exception {
        tapRow(editor, "Profile privacy,");
        tapRow(menu(), "Favorite Creators, Previously shared highlights");
        tapRow(menu(), "Friends only,");
        assertNull(privacyChanges);
        failPrivacy = true;
        tapText(menu(), "Save audience");
        assertEquals("friends", privacyChanges.getString("creators"));
        assertNotNull(findText(menu(), "Save audience"));
        assertEquals(0, refreshes);
        failPrivacy = false;
        tapText(menu(), "Save audience");
        assertEquals(1, privacyChanges.length());
        assertNotNull(find(menu(), view -> descriptionStarts(view, "Favorite Creators, Friends only")));
        assertEquals(1, refreshes);

        ShadowDialog.getLatestDialog().onBackPressed();
        tapRow(editor, "Bookmark sync, Off");
        assertNotNull(findText(menu(),
                "Existing device-only bookmarks, unsupported saves, downloads and watch history stay on this device."));
        tapText(menu(), "Turn on bookmark sync");
        assertTrue(privacyChanges.getBoolean("bookmark_sync"));
        assertEquals(1, privacyChanges.length());
        assertNotNull(find(editor, view -> descriptionStarts(view, "Bookmark sync, On")));
    }

    @Test public void followApprovalSavesSeparatelyFromProfileAudiences() throws Exception {
        tapRow(editor, "Profile privacy,");
        tapRow(menu(), "Require follow approval, Off");
        tapText(menu(), "Require approval");
        assertTrue(privacyChanges.getBoolean("require_follow_approval"));
        assertEquals(1, privacyChanges.length());
        assertNotNull(find(menu(), view -> descriptionStarts(view, "Require follow approval, On")));
        assertNotNull(find(menu(), view -> descriptionStarts(view, "Collections, Friends only")));
    }

    @Test public void legacyProfilePrivacyKeepsExistingAudiencesWithoutOfferingApproval() {
        editor.setMemberState(new MemberProfileRepository.State(new JSONObject()), () -> {});
        tapRow(editor, "Profile privacy,");
        assertNull(find(menu(), view -> descriptionStarts(view, "Require follow approval,")));
        assertNotNull(find(menu(), view -> descriptionStarts(view, "Watch Later, Only me")));
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void bannerPreviewDoesNotPublishUntilApply() throws Exception {
        editor.getContext().getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).commit();
        editor.setBannerPicker(() -> fail("No photo upload before explicit selection"));
        tapRow(editor, "Banner,");
        for (LibraryCoverArtwork.Style style : LibraryCoverArtwork.Style.values()) {
            View tile = find(menu(), view -> descriptionStarts(view, style.label));
            assertNotNull(style.label, tile);
            LibraryCoverArtwork art = (LibraryCoverArtwork) find(tile, view -> view instanceof LibraryCoverArtwork);
            assertEquals(style, art.style());
            assertTrue(tile.performClick());
        }
        assertNotNull(findText(menu(), "Upload banner photo"));
        ZeroChillPublicProfileUiTest.capture(menu(), "library-profile25-banner.png", 360, 780);
        assertNull(styleChanges);
        tapText(menu(), "Apply banner");
        assertEquals(Collections.singletonMap("banner_preset", "waves"), styleChanges);
    }

    @Implements(value = LibraryBanner.class, isInAndroidSdk = false)
    public static class ExistingPhoto {
        @Implementation protected static void bindPublic(LibraryCoverArtwork art, String owner, String token) {
            assertEquals(OWNER, owner);
            art.setBanner(token, true);
        }
        @Implementation protected static void publishPreset(Context context, String owner, String id,
                ZeroChillSocialRepository.Callback<Boolean> callback) {
            fail("An unchanged photo must never publish a placeholder token.");
        }
    }

    @Test @Config(shadows = {Profiles.class, Privacy.class, ExistingPhoto.class})
    public void existingPhotoCannotBePublishedAsAPreset() throws Exception {
        String token = "photo_0123456789abcdef0123456789abcdef";
        profile.put("banner_preset", token);
        editor.load(false);
        tapRow(editor, "Banner, Custom photo");
        View apply = findText(menu(), "Apply banner");
        assertFalse(apply.isEnabled());
        apply.performClick();
        assertNull(styleChanges);
        assertEquals(token, profile.getString("banner_preset"));
        tapRow(menu(), "Orbit");
        assertTrue(apply.isEnabled());
    }

    @Test public void visualPickersOpenAndSaveOnlyAfterApply() {
        tapRow(editor, "Avatar,");
        tapRow(menu(), "Lightning");
        assertNull(styleChanges);
        tapText(menu(), "Apply avatar");
        assertEquals(Collections.singletonMap("avatar_preset", "lightning"), styleChanges);
        tapRow(editor, "Banner,");
        tapRow(menu(), "Aurora");
        tapText(menu(), "Apply banner");
        assertEquals(Collections.singletonMap("banner_preset", "aurora"), styleChanges);
        tapRow(editor, "Accent,");
        AppearanceTheme.Accent choice = AppearanceTheme.Accent.values()[1];
        tapText(menu(), choice.label);
        assertEquals(Collections.singletonMap("banner_preset", "aurora"), styleChanges);
        tapText(menu(), "Apply accent");
        assertEquals(Collections.singletonMap("accent_preset", choice.name().toLowerCase(java.util.Locale.ROOT)), styleChanges);
    }

    @Test public void legacyActivityCanOnlyBeRevokedWhenPreviouslyShared() throws Exception {
        tapRow(editor, "Profile privacy,");
        assertNull(findText(menu(), "Previously shared activity"));
        ShadowDialog.getLatestDialog().onBackPressed();

        profile.put("comment_count", 0).put("reaction_count", 5)
                .put("share_mutual_creators", true);
        editor.load(false);
        tapRow(editor, "Profile privacy,");
        tapRow(menu(), "Previously shared activity,");
        assertNotNull(findText(menu(), "Stop sharing old activity"));
        assertNull(styleChanges);
        tapText(menu(), "Stop sharing old activity");
        assertEquals(3, styleChanges.size());
        assertEquals(Boolean.FALSE, styleChanges.get("show_comments"));
        assertEquals(Boolean.FALSE, styleChanges.get("show_reactions"));
        assertEquals(Boolean.FALSE, styleChanges.get("share_mutual_creators"));
        assertFalse(styleChanges.containsKey("show_favorite_creators"));
        assertNull(privacyChanges);
        assertEquals(1, refreshes);
    }

    private void showCollections(List<MediaCollectionStore.Preview> groups) {
        ReflectionHelpers.callInstanceMethod(editor, "showCollectionChoices",
                ReflectionHelpers.ClassParameter.from(List.class, groups));
    }

    private void showFeatured(List<NativeContentItem> favorites) {
        ReflectionHelpers.callInstanceMethod(editor, "showFeaturedChoices",
                ReflectionHelpers.ClassParameter.from(List.class, favorites));
    }

    private View creatorCard(int number) {
        View root = menu();
        root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 360, 800);
        RecyclerView grid = (RecyclerView) find(root, view -> view instanceof RecyclerView);
        View card = find(grid, view -> descriptionStarts(view, "Creator " + number + ","));
        assertNotNull(card);
        return card;
    }

    private static View menu() { return ShadowDialog.getLatestDialog().getWindow().getDecorView(); }

    private static void tapText(View root, String text) {
        View found = findText(root, text);
        assertNotNull(text, found);
        assertTrue(found.performClick());
    }

    private static void tapRow(View root, String description) {
        View found = find(root, view -> descriptionStarts(view, description));
        assertNotNull(description, found);
        assertTrue(found.performClick());
    }

    private static boolean descriptionStarts(View view, String prefix) {
        return view.getContentDescription() != null && view.getContentDescription().toString().startsWith(prefix);
    }

    private static View findText(View root, String text) {
        return find(root, view -> view instanceof TextView && text.contentEquals(((TextView) view).getText()));
    }

    private static View find(View root, java.util.function.Predicate<View> matches) {
        if (matches.test(root)) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = find(group.getChildAt(i), matches);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static void put(JSONObject json, String field, Object value) {
        try { json.put(field, value); }
        catch (org.json.JSONException error) { throw new AssertionError(error); }
    }
}
