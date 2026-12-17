package com.webapp.crazyshit;

import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.GraphicsMode;

import java.lang.reflect.Method;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w320dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ZeroChillPublicProfileUiTest {
    @Test public void publicBioIsPlainTextAndEmptyBioHasNoArea() throws Exception {
        ZeroChillPublicProfileActivity activity = create();
        render(activity, profile(false, "Miami. Here for chaos and creators."));
        assertNotNull(find(activity.getWindow().getDecorView(), "Miami. Here for chaos and creators."));
        assertNotNull(find(activity.getWindow().getDecorView(), "@addy37test"));
        assertNotNull(findType(activity.getWindow().getDecorView(), ScrollView.class));
        capture(activity.findViewById(android.R.id.content), "profile-account-2-public.png", 320, 800);

        render(activity, profile(false, ""));
        assertNull(find(activity.getWindow().getDecorView(), "Miami. Here for chaos and creators."));
    }

    @Test public void ownProfileRoutesToAccountWithoutOtherUsersActions() throws Exception {
        ZeroChillPublicProfileActivity activity = create();
        render(activity, profile(true, "My bio"));
        assertNull(find(activity.getWindow().getDecorView(), "Send message"));
        assertNull(findType(activity.getWindow().getDecorView(), LibraryCoverArtwork.class));
        assertNotEquals(View.VISIBLE, findDescription(activity.getWindow().getDecorView(), "Profile options").getVisibility());
        assertEquals(View.VISIBLE, findDescription(activity.getWindow().getDecorView(), "Share profile").getVisibility());
        View edit = find(activity.getWindow().getDecorView(), "Edit profile");
        assertNotNull(edit);
        edit.performClick();
        Intent started = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(ZeroChillAccountActivity.class.getName(), started.getComponent().getClassName());
        assertTrue(started.getBooleanExtra(ZeroChillAccountActivity.EXTRA_EDIT_PROFILE, false));
    }

    @Test public void publicProfileUsesCompactHeroAndMessageSizing() throws Exception {
        ZeroChillPublicProfileActivity activity = create();
        render(activity, profile(false, ""));

        View root = activity.getWindow().getDecorView();
        View message = find(root, "Send message");
        assertNotNull(message);
        assertEquals(dp(activity, 48), message.getMinimumHeight());
        assertEquals(View.VISIBLE, findDescription(root, "Profile options").getVisibility());
        assertNull(find(root, "Block"));
        assertNull(find(root, "Report"));

        ImageView avatar = (ImageView) findDescription(activity.getWindow().getDecorView(), "Profile avatar");
        assertNotNull(avatar);
        View halo = (View) avatar.getParent();
        assertEquals(dp(activity, 76), halo.getLayoutParams().width);
        assertEquals(dp(activity, 76), halo.getLayoutParams().height);
    }

    @Test public void publicProfileCreatorUsesTheDirectOnlyFapSessionAndSourceEvidence() throws Exception {
        ZeroChillPublicProfileActivity activity = create();
        String onlyHaven = "https://cum.st/creators/fansly/42";
        String album = "https://bunkr.cr/a/MixedCreator";
        NativeContentItem creator = new NativeContentItem(NativeContentItem.KIND_CREATOR, "ryn! >_<",
                onlyHaven, "", "", onlyHaven, "", "", "rynkerbelle")
                .withCreatorIdentity(java.util.Collections.singletonList("rynkerbelle"),
                        java.util.Arrays.asList(onlyHaven, album));
        CreatorGallerySpec spec = CreatorGallerySpec.from(creator);
        String session = BunkrGallerySessionStore.createCreator(creator.title,
                BunkrRepository.searchUrl(spec.query), spec.sessionKey);
        NativeContentItem photo = new NativeContentItem(NativeContentItem.KIND_IMAGE, "A photo",
                "https://img.cum.st/fixture/photo.jpg", "", "", onlyHaven, "");
        NativeContentItem video = new NativeContentItem(NativeContentItem.KIND_MEDIA, "A video",
                "https://bunkr.cr/f/fixture-video", "", "", "Bunkr", "");
        BunkrGallerySessionStore.recordCreatorBatch(activity, session,
                java.util.Collections.singletonList(photo), false, new JSONObject().put("cursor", 1));
        BunkrGallerySessionStore.recordCreatorBatch(activity, session,
                java.util.Collections.singletonList(video), true, new JSONObject().put("cursor", 2));

        Intent direct = NativeFeedBrowserActivity.createCreatorGallery(activity, creator);
        ZeroChillSocialRepository.SharedCreator entry = new ZeroChillSocialRepository.SharedCreator(
                new JSONObject().put("creator_key", "rynkerbelle").put("creator_name", "Different display name"), creator);
        Method open = ZeroChillPublicProfileActivity.class.getDeclaredMethod("openSharedCreator",
                ZeroChillSocialRepository.SharedCreator.class);
        open.setAccessible(true);
        open.invoke(activity, entry);
        Intent fromProfile = Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(fromProfile);
        assertEquals(direct.getComponent(), fromProfile.getComponent());
        assertEquals(spec.query, fromProfile.getStringExtra(NativeFeedBrowserActivity.EXTRA_BUNKR_CREATOR_QUERY));
        assertEquals(onlyHaven, fromProfile.getStringExtra(NativeFeedBrowserActivity.EXTRA_FAPELLO_PROFILE_URL));
        assertEquals(spec.seedUrls,
                fromProfile.getStringArrayListExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_SEED_URLS));
        assertEquals(spec.aliases,
                fromProfile.getStringArrayListExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_ALIASES));
        String profileSession = fromProfile.getStringExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_GALLERY_SESSION);
        assertEquals(session, profileSession);
        assertEquals(direct.getStringExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_GALLERY_SESSION), profileSession);
        BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.committedSnapshot(profileSession);
        assertEquals(2, snapshot.currentPage);
        assertTrue(snapshot.endReached);
        assertEquals(java.util.Arrays.asList(photo, video), snapshot.items);
    }

    @Test public void nameOnlyCreatorUsesTheDisclosedKeyWithoutGuessingAProvider() throws Exception {
        ZeroChillSocialRepository.SharedCreator entry = new ZeroChillSocialRepository.SharedCreator(
                new JSONObject().put("creator_key", "rynkerbelle").put("creator_name", "ryn! >_<"));
        CreatorGallerySpec result = CreatorGallerySpec.from(entry.galleryItem());
        assertEquals("ryn! >_<", result.item.title);
        assertEquals("rynkerbelle", result.query);
        assertEquals("", result.profileHint);
        assertTrue(result.seedUrls.isEmpty());
    }

    @Test public void sharedCreatorsOpenInZeroChillSheet() throws Exception {
        ZeroChillPublicProfileActivity activity = create();
        render(activity, profile(false, ""));

        ArrayList<ZeroChillSocialRepository.SharedCreator> rows = new ArrayList<>();
        rows.add(new ZeroChillSocialRepository.SharedCreator(
                new JSONObject().put("creator_key", "haesicks").put("creator_name", "haesicks")));
        rows.add(new ZeroChillSocialRepository.SharedCreator(
                new JSONObject().put("creator_key", "kira").put("creator_name", "kira pregiato")));

        Method method = ZeroChillPublicProfileActivity.class.getDeclaredMethod(
                "showCreatorSheet",
                String.class,
                String.class,
                ArrayList.class
        );
        method.setAccessible(true);
        method.invoke(activity, "Shared creators", "2 creators in common", rows);

        Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertEquals(Dialog.class, dialog.getClass());
        assertNotNull(find(dialog.getWindow().getDecorView(), "Shared creators"));
        assertNotNull(find(dialog.getWindow().getDecorView(), "haesicks"));
        assertNotNull(find(dialog.getWindow().getDecorView(), "kira pregiato"));
        assertNotNull(find(dialog.getWindow().getDecorView(), "CLOSE"));
    }

    @Test public void legacyFeaturedCreatorsDoNotAppearOnPublicProfile() throws Exception {
        ZeroChillPublicProfileActivity activity = create();
        JSONArray rows = new JSONArray();
        for (int i = 0; i < 5; i++) rows.put(new JSONObject()
                .put("creator_key", "key" + i).put("creator_name", "Creator " + i));
        render(activity, new ZeroChillSocialRepository.PublicProfile(profileJson("")
                .put("featured_creators", rows), false));
        View root = activity.getWindow().getDecorView();
        assertNull(find(root, "Creator 0"));
        assertNull(find(root, "Creator 2"));
        assertNull(find(root, "Creator 3"));
        assertNull(findDescription(root, "View all featured creators"));
        assertNull(find(root, "Featured creators"));
    }

    @Test public void memberStyleKeepsMascotAndBadgesWithoutLegacyActivityTotals() throws Exception {
        ZeroChillPublicProfileActivity activity = create();
        activity.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).commit();
        render(activity, new ZeroChillSocialRepository.PublicProfile(profileJson("A member bio")
                .put("avatar_preset", "lightning").put("accent_preset", "purple")
                .put("banner_preset", "grid").put("badges", new JSONArray().put("founder").put("bug_hunter"))
                .put("comment_count", 0).put("favorite_creator_count", 12), false));
        View root = activity.getWindow().getDecorView();
        assertNotNull(findDescription(root, "Lightning mascot avatar"));
        assertNotNull(find(root, "Joined September 2026"));
        assertNotNull(find(root, "Founder"));
        assertNotNull(find(root, "Bug Hunter"));
        assertNull(findType(root, LibraryCoverArtwork.class));
        capture(activity.findViewById(android.R.id.content), "library-profile25-member.png", 360, 740);
        assertNull(find(root, "0 comments  ·  12 favorite creators"));
        assertNull(find(root, "12 favorite creators"));
        assertEquals(ProfilePresentation.highlight(AppearanceTheme.Accent.PURPLE.color),
                ((TextView) find(root, "Send message")).getCurrentTextColor());
    }

    @Implements(value = ZeroChillSessionStore.class, isInAndroidSdk = false)
    public static class Viewer {
        @Implementation protected static String currentUserId(Context context) {
            return "00000000-0000-0000-0000-000000000002";
        }
    }

    @Implements(value = ZeroChillSocialRepository.class, isInAndroidSdk = false)
    public static class PublicIdentity {
        static String banner = "orbit";
        @Implementation protected static void loadProfile(Context context, String target,
                ZeroChillSocialRepository.Callback<ZeroChillSocialRepository.PublicProfile> callback) throws Exception {
            callback.complete(new ZeroChillSocialRepository.PublicProfile(profileJson("Here for creators.")
                    .put("avatar_preset", "skate").put("accent_preset", "purple")
                    .put("banner_preset", banner).put("badges", new JSONArray().put("founder").put("bug_hunter")), false), null);
        }

        @Implementation protected static void blockState(Context context, String target,
                ZeroChillSocialRepository.Callback<Boolean> callback) {
            callback.complete(false, null);
        }
    }

    @Implements(value = MemberProfileRepository.class, isInAndroidSdk = false)
    public static class Relationships {
        @Implementation protected static void loadState(Context context, String target,
                ZeroChillSocialRepository.Callback<MemberProfileRepository.State> callback) throws Exception {
            callback.complete(new MemberProfileRepository.State(new JSONObject()
                    .put("follow_state", "follow").put("followers", 25).put("following_count", 12).put("friends", 5)
                    .put("section_access", new JSONObject().put("creators", false).put("liked", false)
                            .put("saved", false).put("collections", false))), null);
        }
    }

    @Implements(value = FollowRelationshipUpdates.class, isInAndroidSdk = false)
    public static class Updates {
        @Implementation protected static Runnable observe(Context context, Runnable listener) { return () -> {}; }
    }

    @Test @Config(qualifiers = "w390dp-h840dp-mdpi", shadows = {Viewer.class, PublicIdentity.class, Relationships.class, Updates.class})
    public void signedInMemberShowsAllowedCountsAndKeepsHiddenTabsPrivate() throws Exception {
        PublicIdentity.banner = "orbit";
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("app_prefs", 0)
                .edit().putBoolean("immersive_motion_enabled", false).commit();
        ZeroChillPublicProfileActivity activity = create();
        try {
            View root = activity.findViewById(android.R.id.content);
            assertNotNull(findType(root, LibraryCoverArtwork.class));
            assertTrue(findDescription(root, "Followers · 25").isShown());
            assertTrue(find(root, "Follow").isShown());
            assertTrue(find(root, "Send message").isShown());
            assertTrue(find(root, "This tab is private.").isShown());
            capture(root, "library-profile25-signed-in.png", 390, 840);
            find(root, "Liked").performClick();
            assertTrue(find(root, "Liked").isSelected());
        } finally {
            activity.finish();
        }
    }

    @Implements(value = ZeroChillAccountRepository.class, isInAndroidSdk = false)
    public static class PublicImage {
        static String url, requested;
        @Implementation protected static String avatarUrl(String path) {
            if (!ProfileBannerUpload.path("00000000-0000-0000-0000-000000000001", PublicIdentity.banner).equals(path))
                return "";
            requested = path;
            return url;
        }
    }

    @Test @Config(qualifiers = "w390dp-h840dp-mdpi",
            shadows = {Viewer.class, PublicIdentity.class, PublicImage.class, Relationships.class, Updates.class})
    public void visitorLoadsTheMembersPublishedBannerInsteadOfTheViewers() throws Exception {
        Context app = org.robolectric.RuntimeEnvironment.getApplication();
        app.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).commit();
        PublicIdentity.banner = "photo_abcdef0123456789abcdef0123456789";
        File file = new File(app.getCacheDir(), "member-landscape.png");
        try (FileOutputStream out = new FileOutputStream(file)) {
            assertTrue(ShowsPosterGalleryTest.artwork(3, false).compress(Bitmap.CompressFormat.PNG, 100, out));
        }
        PublicImage.url = file.toURI().toString();
        ZeroChillPublicProfileActivity activity = create();
        try {
            View root = activity.findViewById(android.R.id.content);
            ZeroChillAccountUiTest.awaitPublicPhoto(root);
            String member = "00000000-0000-0000-0000-000000000001";
            assertNotEquals(Viewer.currentUserId(app), member);
            assertEquals(ProfileBannerUpload.path(member, PublicIdentity.banner), PublicImage.requested);
            assertTrue(find(root, "Follow").isShown());
            assertTrue(find(root, "This tab is private.").isShown());
            capture(root, "library-profile25-visitor-photo.png", 390, 840);
        } finally {
            activity.finish();
        }
    }

    private static ZeroChillPublicProfileActivity create() {
        Intent intent = new Intent();
        intent.putExtra(ZeroChillPublicProfileActivity.EXTRA_USER_ID, "00000000-0000-0000-0000-000000000001");
        return Robolectric.buildActivity(ZeroChillPublicProfileActivity.class, intent).setup().get();
    }

    private static ZeroChillSocialRepository.PublicProfile profile(boolean mine, String bio) throws Exception {
        return new ZeroChillSocialRepository.PublicProfile(profileJson(bio), mine);
    }

    private static JSONObject profileJson(String bio) throws Exception {
        return new JSONObject()
                .put("user_id", "00000000-0000-0000-0000-000000000001")
                .put("username", "addy37test")
                .put("display_name", "Addy37")
                .put("bio", bio)
                .put("created_at", "2026-09-30T00:00:00Z");
    }

    private static void render(ZeroChillPublicProfileActivity activity,
            ZeroChillSocialRepository.PublicProfile profile) throws Exception {
        Method render = ZeroChillPublicProfileActivity.class.getDeclaredMethod("render",
                ZeroChillSocialRepository.PublicProfile.class);
        render.setAccessible(true);
        render.invoke(activity, profile);
        Method busy = ZeroChillPublicProfileActivity.class.getDeclaredMethod("showBusy", boolean.class);
        busy.setAccessible(true);
        busy.invoke(activity, false);
    }

    private static int dp(ZeroChillPublicProfileActivity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static View find(View root, String text) {
        if (root instanceof TextView && text.equals(((TextView) root).getText().toString())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = find(group.getChildAt(i), text);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static View findDescription(View root, String description) {
        if (description.equals(root.getContentDescription())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = findDescription(group.getChildAt(i), description);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static View findType(View root, Class<?> type) {
        if (type.isInstance(root)) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = findType(group.getChildAt(i), type);
                if (result != null) return result;
            }
        }
        return null;
    }

    static void capture(View root, String name, int widthDp, int heightDp) throws Exception {
        int width = Math.round(widthDp * root.getResources().getDisplayMetrics().density);
        int height = Math.round(heightDp * root.getResources().getDisplayMetrics().density);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        File dir = new File("build/reports/visual-tests");
        assertTrue(dir.exists() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, name))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
        bitmap.recycle();
    }
}
