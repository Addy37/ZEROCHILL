package com.webapp.crazyshit;

import android.app.Application;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;

import org.junit.Test;
import org.junit.Before;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Implementation;
import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w320dp-h800dp-xhdpi",
        shadows = {ZeroChillAccountUiTest.Accounts.class, ZeroChillAccountUiTest.Sessions.class})
public class ZeroChillAccountUiTest {
    private static final String OWNER = "00000000-0000-0000-0000-000000000001";

    @Implements(value = ZeroChillAccountRepository.class, isInAndroidSdk = false)
    public static class Accounts {
        static String publishedImage = "";
        @Implementation protected static String avatarUrl(String path) {
            return ProfileBannerUpload.isPhoto(Style.published) && ProfileBannerUpload.path(OWNER, Style.published).equals(path)
                    ? publishedImage : "";
        }
        @Implementation protected static boolean isConfigured() { return true; }
        @Implementation protected static boolean hasStoredSession(Context context) { return true; }
        @Implementation protected static void current(Context context,
                ZeroChillAccountRepository.Callback<ZeroChillAccountRepository.AccountState> callback) {
            String owner = Sessions.current;
            callback.complete(owner.isEmpty() ? ZeroChillAccountRepository.AccountState.signedOut()
                    : new ZeroChillAccountRepository.AccountState(true, false,
                    owner, "addy@example.com", "addy37test", OWNER.equals(owner) ? "Addy37" : "Second user",
                    "", "2026-09-30", "Here for creators."), null);
        }
    }
    @Implements(value = ZeroChillSessionStore.class, isInAndroidSdk = false)
    public static class Sessions {
        static String current = OWNER;
        @Implementation protected static String currentUserId(Context context) { return current; }
    }
    @Before public void resetAccount() { Sessions.current = OWNER; }

    @Test public void sessionChangeClosesPreviousSocialHubAndSignedOutRemovesPersonalContent() {
        ZeroChillAccountActivity activity = create(null);
        LibrarySocialHubView old = org.robolectric.util.ReflectionHelpers.getField(activity, "socialHub");
        Sessions.current = "00000000-0000-0000-0000-000000000002";
        ZeroChillSessionStore.preferences(activity).edit().putString("test-owner", Sessions.current).apply();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue(org.robolectric.util.ReflectionHelpers.getField(old, "closed"));
        assertNotNull(find(activity.getWindow().getDecorView(), "Second user"));
        LibrarySocialHubView next = org.robolectric.util.ReflectionHelpers.getField(activity, "socialHub");
        assertNotSame(old, next);
        Sessions.current = "";
        ZeroChillSessionStore.preferences(activity).edit().putString("test-owner", "").apply();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue(org.robolectric.util.ReflectionHelpers.getField(next, "closed"));
        assertNull(org.robolectric.util.ReflectionHelpers.getField(activity, "socialHub"));
        assertNull(findDescriptionPrefix(activity.getWindow().getDecorView(), "Messages."));
        assertNull(find(activity.getWindow().getDecorView(), "Second user"));
    }

    @Test public void ownIdentityAndProfileFieldsRenderAndOpenPublicProfile() throws Exception {
        ZeroChillAccountActivity activity = create(null);
        render(activity);
        View root = activity.getWindow().getDecorView();
        assertNotNull(find(root, "Addy37"));
        assertNotNull(find(root, "@addy37test"));
        assertNotNull(find(root, "Here for creators."));
        assertNull(find(root, "YOUR IDENTITY"));
        assertNull(find(root, "ACCOUNT & SECURITY"));
        assertNotNull(findDescription(root, "Profile settings"));
        assertTrue(findDescription(root, "Profile settings").isShown());
        assertNotNull(find(root, "SOCIAL"));
        assertNotNull(find(root, "View public profile"));
        assertNotNull(findType(root, ScrollView.class));
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
                activity.getWindow().getAttributes().softInputMode
                        & WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);
        assertFalse(findDescription(root, "Display name").isShown());
        find(root, "Edit profile").performClick();
        assertTrue(findDescription(root, "Display name").isShown());
        assertFalse(find(root, "View public profile").isShown());
        EditText name = (EditText) findDescription(root, "Display name");
        EditText bio = (EditText) findDescription(root, "Bio");
        assertEquals("Addy37", name.getText().toString());
        assertEquals("Here for creators.", bio.getText().toString());
        name.setText("12345678901234567890123456789012345678901");
        bio.setText(new String(new char[161]).replace('\0', 'b'));
        assertEquals(40, name.length());
        assertEquals(160, bio.length());
        assertNotNull(find(root, "160/160"));

        activity.onBackPressed();
        assertTrue(find(root, "View public profile").isShown());
        find(root, "View public profile").performClick();
        Intent launched = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(ZeroChillPublicProfileActivity.class.getName(),
                launched.getComponent().getClassName());
        assertEquals(OWNER, launched.getStringExtra(ZeroChillPublicProfileActivity.EXTRA_USER_ID));
    }

    @Test public void socialCardsReuseDestinationsBelowIdentityWithSeparateAccountControls() throws Exception {
        ZeroChillAccountActivity activity = create(null);
        View root = activity.getWindow().getDecorView();
        View messages = findDescriptionPrefix(root, "Messages.");
        View notifications = findDescriptionPrefix(root, "Notifications.");
        assertNotNull(messages);
        assertNotNull(notifications);
        UpdateInboxStore.recordAppUpdate(activity, "profile-hub-test", "Recent update", false);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        LibrarySocialHubView stateHub = org.robolectric.util.ReflectionHelpers.getField(activity, "socialHub");
        TextView notificationBadge = org.robolectric.util.ReflectionHelpers.getField(stateHub, "notificationBadge");
        assertEquals(View.VISIBLE, notificationBadge.getVisibility());
        assertEquals("1", notificationBadge.getText().toString());
        assertTrue(notifications.getContentDescription().toString().contains("Recent update"));
        android.widget.LinearLayout content = org.robolectric.util.ReflectionHelpers.getField(activity, "content");
        LibrarySocialHubView hub = org.robolectric.util.ReflectionHelpers.getField(activity, "socialHub");
        View hero = findType(root, ProfilePresentation.Hero.class);
        assertTrue(content.indexOfChild(hero) >= 0);
        assertTrue(content.indexOfChild(hub) > content.indexOfChild(hero));
        assertNull(find(root, "ACCOUNT & SECURITY"));
        assertNull(find(root, "SIGN OUT"));
        assertNull(find(root, "Sign out"));
        View settings = findDescription(root, "Profile settings");
        assertNotNull(settings);
        assertTrue(settings.performClick());
        assertEquals(ProfileAccountSettingsActivity.class.getName(), Shadows.shadowOf(activity)
                .getNextStartedActivity().getComponent().getClassName());
        ProfileAccountSettingsActivity accountSettings = Robolectric.buildActivity(ProfileAccountSettingsActivity.class)
                .setup().get();
        try {
            View settingsRoot = accountSettings.getWindow().getDecorView();
            assertNotNull(find(settingsRoot, "ACCOUNT & SECURITY"));
            assertNotNull(find(settingsRoot, "Sign out"));
            assertNotNull(findDescription(settingsRoot, "Change password"));
        } finally { accountSettings.finish(); }
        View field = findDescription(root, "Display name");
        MemberProfilePanel panel = org.robolectric.util.ReflectionHelpers.getField(activity, "memberPanel");
        assertFalse(field.isShown());
        find(root, "Edit profile").performClick();
        assertTrue(field.isShown());
        assertFalse(messages.isShown());
        activity.onBackPressed();
        assertFalse(field.isShown());
        assertTrue(messages.isShown());
        assertSame(panel, org.robolectric.util.ReflectionHelpers.getField(activity, "memberPanel"));
        messages.performClick();
        assertEquals(ZeroChillInboxActivity.class.getName(), Shadows.shadowOf(activity)
                .getNextStartedActivity().getComponent().getClassName());
        notifications.performClick();
        assertEquals(UpdateInboxActivity.class.getName(), Shadows.shadowOf(activity)
                .getNextStartedActivity().getComponent().getClassName());
        activity.onPause();
        assertFalse(org.robolectric.util.ReflectionHelpers.getField(hub, "active"));
        activity.onResume();
        assertTrue(org.robolectric.util.ReflectionHelpers.getField(hub, "active"));
    }

    private static View findDescriptionPrefix(View root, String prefix) {
        if (root.getContentDescription() != null && root.getContentDescription().toString().startsWith(prefix)) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findDescriptionPrefix(group.getChildAt(i), prefix);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test public void draftSurvivesRecreationForSameUser() throws Exception {
        ZeroChillAccountActivity before = create(null);
        render(before);
        find(before.getWindow().getDecorView(), "Edit profile").performClick();
        ((EditText) findDescription(before.getWindow().getDecorView(), "Display name")).setText("Draft name");
        ((EditText) findDescription(before.getWindow().getDecorView(), "Bio")).setText("Draft bio");
        Bundle state = new Bundle();
        before.onSaveInstanceState(state);
        before.finish();
        ZeroChillAccountActivity after = create(state);
        render(after);
        assertTrue(findDescription(after.getWindow().getDecorView(), "Display name").isShown());
        assertEquals("Draft name", ((EditText) findDescription(
                after.getWindow().getDecorView(), "Display name")).getText().toString());
        assertEquals("Draft bio", ((EditText) findDescription(
                after.getWindow().getDecorView(), "Bio")).getText().toString());
        render(after, new ZeroChillAccountRepository.AccountState(true, false,
                "00000000-0000-0000-0000-000000000002", "another@example.com",
                "another", "Other", "", "2026-09-30", "Other bio"));
        assertEquals("Other bio", ((EditText) findDescription(
                after.getWindow().getDecorView(), "Bio")).getText().toString());
    }

    @Implements(value = ZeroChillSocialRepository.class, isInAndroidSdk = false)
    public static class Style {
        static String published = "moonrise";
        @Implementation protected static void loadInbox(Context context,
                ZeroChillSocialRepository.Callback<java.util.ArrayList<ZeroChillSocialRepository.Conversation>> callback) {
            callback.complete(new java.util.ArrayList<>(), null);
        }
        @Implementation protected static void loadProfile(Context context, String id,
                ZeroChillSocialRepository.Callback<ZeroChillSocialRepository.PublicProfile> callback) throws Exception {
            callback.complete(new ZeroChillSocialRepository.PublicProfile(new org.json.JSONObject()
                    .put("user_id", id).put("display_name", "Addy37").put("username", "addy37test")
                    .put("avatar_preset", "").put("banner_preset", published).put("created_at", "2026-09-30T00:00:00Z"), true), null);
        }
    }

    @Implements(value = MemberProfileRepository.class, isInAndroidSdk = false)
    public static class Member {
        @Implementation protected static void loadState(Context context, String owner,
                ZeroChillSocialRepository.Callback<MemberProfileRepository.State> cb) throws Exception {
            cb.complete(new MemberProfileRepository.State(new org.json.JSONObject()
                    .put("followers", 25).put("following_count", 12).put("friends", 5)), null);
        }
        @Implementation protected static void loadPage(Context context, String owner, String section, String cursor,
                ZeroChillSocialRepository.Callback<MemberProfileRepository.Page> cb) throws Exception {
            cb.complete(new MemberProfileRepository.Page(new org.json.JSONObject().put("visible", true)), null);
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w390dp-h840dp-mdpi", shadows = {Accounts.class, Sessions.class, Style.class, Member.class})
    public void draftNameOnlyUpdatesPreview() throws Exception {
        Style.published = "moonrise";
        ProfileSetupActivity.markIntroduced(org.robolectric.RuntimeEnvironment.getApplication(), OWNER);
        ZeroChillAccountActivity activity = create(null);
        render(activity);
        View root = activity.findViewById(android.R.id.content);
        activity.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).commit();
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline && find(root, "Nothing here yet.") == null) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertNotNull(find(root, "Nothing here yet."));
        ZeroChillPublicProfileUiTest.capture(root, "library-profile25-account.png", 390, 840);
        find(root, "Edit profile").performClick();
        ProfileEditorPage page = (ProfileEditorPage) findType(root, ProfileEditorPage.class);
        assertNotNull(findType(page, LibraryCoverArtwork.class));
        EditText field = (EditText) findDescription(page, "Display name");
        field.setText("Nico Rivers");
        View preview = findType(page, ProfileEditorPage.Preview.class);
        assertNotNull(find(preview, "Nico Rivers"));
        assertNotNull(find(findType(root, ProfilePresentation.Hero.class), "Addy37"));
        ZeroChillPublicProfileUiTest.capture(root, "library-profile25-edit.png", 390, 840);

        findDescriptionPrefix(page, "Banner, Moonrise").performClick();
        View picker = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertTrue(find(picker, "Upload banner photo").performClick());
        var upload = Shadows.shadowOf(activity).getNextStartedActivityForResult();
        assertEquals(LibraryBannerActivity.class.getName(), upload.intent.getComponent().getClassName());
        File banner = new File(activity.getCacheDir(), "public-banner.png");
        try (FileOutputStream out = new FileOutputStream(banner)) {
            assertTrue(ShowsPosterGalleryTest.artwork(3, false).compress(Bitmap.CompressFormat.PNG, 100, out));
        }
        Accounts.publishedImage = banner.toURI().toString();
        Style.published = "photo_0123456789abcdef0123456789abcdef";
        activity.onActivityResult(upload.requestCode, android.app.Activity.RESULT_CANCELED, null);
        assertNotNull(findDescriptionPrefix(page, "Banner, Moonrise"));
        activity.onActivityResult(upload.requestCode, android.app.Activity.RESULT_OK, null);
        assertNotNull(findDescriptionPrefix(page, "Banner, Custom photo"));
        assertEquals("Nico Rivers", field.getText().toString());
        assertTrue(page.isShown());
        awaitPublicPhoto(preview);
        activity.onBackPressed();
        View hero = findType(root, ProfilePresentation.Hero.class);
        assertTrue(hero.isShown());
        awaitPublicPhoto(hero);
        ZeroChillPublicProfileUiTest.capture(root, "library-profile25-photo.png", 390, 840);
    }

    static void awaitPublicPhoto(View parent) throws Exception {
        LibraryCoverArtwork art = (LibraryCoverArtwork) findType(parent, LibraryCoverArtwork.class);
        assertTrue(art.isShown());
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(6);
        while (System.nanoTime() < deadline && org.robolectric.util.ReflectionHelpers.getField(art, "photo") == null) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertNotNull(org.robolectric.util.ReflectionHelpers.getField(art, "photo"));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void settingsPreserveIdentityAndSecurityActions() throws Exception {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("app_prefs", 0)
                .edit().putBoolean("immersive_motion_enabled", false).commit();
        try (var controller = Robolectric.buildActivity(ProfileAccountSettingsActivity.class).setup()) {
            View root = controller.get().findViewById(android.R.id.content);
            assertNotNull(findDescription(root, "Change password"));
            assertNotNull(find(root, "Profile privacy"));
            assertNotNull(find(root, "Delete account"));
            ZeroChillPublicProfileUiTest.capture(root, "library-profile25-settings.png", 360, 840);
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void accountRendersAtNarrowWidthAndLargeFont() throws Exception {
        ZeroChillAccountActivity activity = create(null);
        activity.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).commit();
        activity.getResources().getConfiguration().fontScale = 1.5f;
        render(activity);
        View root = activity.findViewById(android.R.id.content);
        find(root, "Edit profile").performClick();
        int width = 640, height = 1600;
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(image));
        File folder = new File("build/reports/visual-tests");
        assertTrue(folder.exists() || folder.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(folder, "profile-account-2-narrow.png"))) {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
        image.recycle();
        assertTrue(find(root, "Save profile").isShown());
    }

    private static ZeroChillAccountActivity create(Bundle state) {
        return Robolectric.buildActivity(ZeroChillAccountActivity.class)
                .create(state).start().resume().visible().get();
    }

    private static void render(ZeroChillAccountActivity activity) throws Exception {
        render(activity, new ZeroChillAccountRepository.AccountState(true, false,
                OWNER, "addy@example.com", "addy37test", "Addy37", "", "2026-09-30",
                "Here for creators."));
    }

    private static void render(ZeroChillAccountActivity activity,
            ZeroChillAccountRepository.AccountState account) throws Exception {
        Method render = ZeroChillAccountActivity.class.getDeclaredMethod("showProfile",
                ZeroChillAccountRepository.AccountState.class);
        render.setAccessible(true);
        render.invoke(activity, account);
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

    private static View findDescription(View root, String text) {
        if (text.equals(root.getContentDescription())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = findDescription(group.getChildAt(i), text);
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
}
