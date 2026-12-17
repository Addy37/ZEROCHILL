package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.CompoundButton;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.annotation.Implements;

import java.lang.reflect.Method;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w320dp-h800dp-xhdpi",
        shadows = {StartupWizardUiTest.Accounts.class, StartupWizardUiTest.Sessions.class})
public class StartupWizardUiTest {
    private static final String OWNER = "00000000-0000-0000-0000-000000000001";
    private static boolean signedIn;

    @Implements(value = ZeroChillAccountRepository.class, isInAndroidSdk = false)
    public static class Accounts {
        @Implementation protected static boolean isConfigured() { return true; }
        @Implementation protected static boolean hasStoredSession(Context context) { return signedIn; }
        @Implementation protected static void current(
                Context context,
                ZeroChillAccountRepository.Callback<ZeroChillAccountRepository.AccountState> callback
        ) {
            if (!signedIn) {
                callback.complete(new ZeroChillAccountRepository.AccountState(
                        false, false, "", "", "", "", "", "", ""), null);
                return;
            }
            callback.complete(new ZeroChillAccountRepository.AccountState(
                    true, false, OWNER, "addy@example.com", "addy37test", "Addy37", "",
                    "2026-09-30", "Here for creators."), null);
        }
    }

    @Implements(value = ZeroChillSessionStore.class, isInAndroidSdk = false)
    public static class Sessions {
        @Implementation protected static String currentUserId(Context context) {
            return signedIn ? OWNER : "";
        }
    }

    @Before public void reset() {
        signedIn = false;
    }


    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h780dp-mdpi")
    public void welcomeAndAccessNeverAllowSkippingConfirmation() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        AppearanceTheme.prefs(app).edit().putBoolean("immersive_motion_enabled", false).commit();
        try (var controller = Robolectric.buildActivity(StartupWizardActivity.class).setup()) {
            StartupWizardActivity activity = controller.get();
            View root = ReflectionHelpers.getField(activity, "root");
            ZeroChillPublicProfileUiTest.capture(root, "wizard38-welcome.png", 360, 780);
            find(root, "GET STARTED").performClick();
            ZeroChillPublicProfileUiTest.capture(root, "wizard38-access.png", 360, 780);
            assertFalse(find(root, "TAKE THE TOUR").isEnabled());
            View skip = find(root, "Skip tour and customize");
            assertEquals(View.GONE, skip.getVisibility());
            skip.performClick();
            assertNotNull(find(root, "Before you continue"));
            assertFalse(AccessNoticeDialog.isAccepted(activity));
            assertFalse(StartupWizardPolicy.isComplete(activity));
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h780dp-mdpi")
    public void tourOptionalAfterAccessAndBackRestoresSkippedPath() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        AppearanceTheme.prefs(app).edit().putBoolean("immersive_motion_enabled", false).commit();
        AccessNoticeDialog.markAccepted(app);
        XMegaDriveAgeSession.markSetupComplete(app);
        try (var controller = Robolectric.buildActivity(StartupWizardActivity.class).setup()) {
            StartupWizardActivity activity = controller.get();
            View root = ReflectionHelpers.getField(activity, "root");
            find(root, "GET STARTED").performClick();
            assertTrue(find(root, "TAKE THE TOUR").isEnabled());
            find(root, "Skip tour and customize").performClick();
            assertNotNull(find(root, "Make it yours"));
            assertFalse(StartupWizardPolicy.isComplete(activity));
            activity = controller.recreate().get();
            root = ReflectionHelpers.getField(activity, "root");
            activity.onBackPressed();
            find(root, "TAKE THE TOUR").performClick();
            ZeroChillPublicProfileUiTest.capture(root, "wizard38-tour.png", 360, 780);
            find(root, "CONTINUE").performClick();
            findDescription(root, "Purple accent").performClick();
            ZeroChillPublicProfileUiTest.capture(root, "wizard38-setup.png", 360, 780);
            assertEquals(AppearanceTheme.Accent.PURPLE, AppearanceTheme.accentChoice(activity));
            android.graphics.drawable.GradientDrawable accountButton = (android.graphics.drawable.GradientDrawable)
                    find(root, "CREATE ACCOUNT").getBackground();
            assertEquals(AppearanceTheme.Accent.PURPLE.color, accountButton.getColor().getDefaultColor());
            ZeroChillSwitch alert = (ZeroChillSwitch) findSwitch(root, "Favorite creator alerts");
            assertEquals(AppearanceTheme.Accent.PURPLE.color, alert.getTrackTintList()
                    .getColorForState(new int[]{android.R.attr.state_checked}, 0));
            findDescription(root, "Back").performClick();
            assertNotNull(findDescription(root, "Next preview"));
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h690dp-mdpi")
    public void largeTextFitsReplayFooterOnNarrowPhone() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        AppearanceTheme.prefs(app).edit().putBoolean("immersive_motion_enabled", false).commit();
        AppearanceTheme.setAccent(app, AppearanceTheme.Accent.PURPLE);
        RuntimeEnvironment.setFontScale(1.35f);
        Intent intent = new Intent(app, StartupWizardActivity.class)
                .putExtra(StartupWizardPolicy.EXTRA_PREVIEW, true);
        try (var controller = Robolectric.buildActivity(StartupWizardActivity.class, intent).setup()) {
            StartupWizardActivity activity = controller.get();
            View root = ReflectionHelpers.getField(activity, "root");
            ZeroChillPublicProfileUiTest.capture(root, "wizard38-narrow.png", 320, 690);
            showSettings(activity);
            ZeroChillPublicProfileUiTest.capture(root, "wizard38-narrow-setup.png", 320, 690);
            assertTrue(find(root, "FINISH TOUR").getHeight() >= 48);
            assertTrue(findDescription(root, "Back").getWidth() >= 48);
            assertTrue(find(root, "Purple").getHeight() > 0);
        } finally { RuntimeEnvironment.setFontScale(1f); }
    }

    @Test public void accessPageUsesUnifiedSetupActionInsteadOfCheckbox() throws Exception {
        StartupWizardActivity activity = create();
        Method showPage = StartupWizardActivity.class.getDeclaredMethod(
                "showPage", int.class, boolean.class);
        showPage.setAccessible(true);
        showPage.invoke(activity, 1, true);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        View root = activity.getWindow().getDecorView();
        assertNotNull(find(root, "CONFIRM 18+ & SET UP ACCESS"));
        assertNull(find(root, "I confirm that I am 18 or older."));
    }

    @Test public void tourExplainsCurrentFeaturesAndUsesStaticPreviewsWithMotionOff() throws Exception {
        Context context = org.robolectric.RuntimeEnvironment.getApplication();
        context.getSharedPreferences("app_prefs", 0).edit()
                .putBoolean("immersive_motion_enabled", false).commit();
        try {
            StartupWizardActivity activity = create();
            Method showPage = StartupWizardActivity.class.getDeclaredMethod("showPage", int.class, boolean.class);
            showPage.setAccessible(true);
            showPage.invoke(activity, 2, true);
            View root = activity.getWindow().getDecorView();
            CinematicTourView tour = org.robolectric.util.ReflectionHelpers.getField(activity, "tour");
            assertEquals(0, tour.currentScene());
            assertNull(org.robolectric.util.ReflectionHelpers.getField(tour, "animation"));
            assertNotNull(find(root, "Find your feed."));
            for (int i = 1; i < CinematicTourView.TITLES.length; i++) {
                findDescription(root, "Next preview").performClick();
                assertEquals(i, tour.currentScene());
                assertNotNull(find(root, CinematicTourView.TITLES[i]));
            }
            assertEquals(CinematicTourView.SMART_CACHE_SCENE, tour.currentScene());
            assertNotNull(find(root, CinematicTourView.COPY[CinematicTourView.SMART_CACHE_SCENE]));
            findDescription(root, "Next preview").performClick();
            assertEquals(0, tour.currentScene());
            find(root, "CONTINUE").performClick();
            assertNotNull(find(root, "Make it yours"));
            assertNull(org.robolectric.util.ReflectionHelpers.getField(activity, "tour"));
            activity.finish();
        } finally {
            context.getSharedPreferences("app_prefs", 0).edit().remove("immersive_motion_enabled").commit();
        }
    }

    @Test public void fullCharacterCartoonsDrawAllPosesWithExistingAccents() {
        Context context = org.robolectric.RuntimeEnvironment.getApplication();
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
        for (AppearanceTheme.Accent accent : AppearanceTheme.Accent.values()) {
            WizardMascotArt art = new WizardMascotArt(context, accent.color);
            for (int pose = 0; pose <= WizardMascotArt.LIGHTNING; pose++) {
                for (float phase : new float[]{0f, .48f, 1f})
                    art.draw(canvas, 0, 0, 200, pose, phase);
            }
        }
        bitmap.recycle();
    }

    @Test public void finalPageOffersOptionalCreateAndSignInEntries() throws Exception {
        StartupWizardActivity activity = create();
        showSettings(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        View root = activity.getWindow().getDecorView();
        assertNotNull(find(root, "YOUR ZEROCHILL ID"));
        assertNotNull(find(root, "Take your identity with you"));
        assertNotNull(find(root, "Optional. You can always do this later."));
        assertNotNull(find(root, "ENTER ZEROCHILL"));

        View create = find(root, "CREATE ACCOUNT");
        assertNotNull(create);
        create.performClick();
        Intent createIntent = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(ZeroChillAccountActivity.class.getName(),
                createIntent.getComponent().getClassName());
        assertTrue(createIntent.getBooleanExtra(
                ZeroChillAccountActivity.EXTRA_START_CREATE, false));

        View signIn = find(root, "SIGN IN");
        assertNotNull(signIn);
        signIn.performClick();
        Intent signInIntent = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(ZeroChillAccountActivity.class.getName(),
                signInIntent.getComponent().getClassName());
        assertFalse(signInIntent.getBooleanExtra(
                ZeroChillAccountActivity.EXTRA_START_CREATE, true));
    }

    @Test public void returningSignedInRefreshesIdentityCard() throws Exception {
        StartupWizardActivity activity = create();
        showSettings(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(find(activity.getWindow().getDecorView(), "CREATE ACCOUNT"));

        signedIn = true;
        activity.onResume();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        View root = activity.getWindow().getDecorView();
        assertNotNull(find(root, "ZEROCHILL ID CONNECTED"));
        assertNotNull(find(root, "Signed in as Addy37"));
        assertNotNull(find(root, "MANAGE ACCOUNT"));
        assertNull(find(root, "CREATE ACCOUNT"));
        assertNotNull(find(root, "ENTER ZEROCHILL"));
    }

    @Test public void accentChoicesSaveOnlyAfterSelectionAndKeepOtherControls() throws Exception {
        StartupWizardActivity activity = create();
        showSettings(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        View root = activity.getWindow().getDecorView();
        assertFalse(AppearanceTheme.prefs(activity).contains(AppearanceTheme.KEY_ACCENT));
        assertNotNull(find(root, "MAKE IT YOUR COLOR"));
        assertNotNull(find(root, "Favorite creator alerts"));
        assertNotNull(find(root, "ZEROCHILL update alerts"));
        assertNotNull(find(root, "Haptic feedback"));
        for (AppearanceTheme.Accent accent : AppearanceTheme.Accent.values()) {
            assertNotNull(findDescription(root, accent.label + " accent"
                    + (accent == AppearanceTheme.Accent.CYAN ? ", selected" : "")));
        }
        findDescription(root, "Purple accent").performClick();
        assertEquals(AppearanceTheme.Accent.PURPLE, AppearanceTheme.accentChoice(activity));
        assertNotNull(findDescription(root, "Purple accent, selected"));
    }

    @Test public void recreationRestoresFinalPageAndUnsavedAlertChoice() throws Exception {
        org.robolectric.android.controller.ActivityController<StartupWizardActivity> controller =
                Robolectric.buildActivity(StartupWizardActivity.class).setup();
        StartupWizardActivity activity = controller.get();
        showSettings(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        View root = activity.getWindow().getDecorView();
        find(root, "+  Notification & haptic preferences").performClick();
        View switchView = findSwitch(root, "Favorite creator alerts");
        assertNotNull(switchView);
        boolean before = ((CompoundButton) switchView).isChecked();
        switchView.performClick();
        controller = controller.recreate();
        activity = controller.get();
        root = activity.getWindow().getDecorView();
        assertNotNull(find(root, "Make it yours"));
        assertEquals(!before, ((CompoundButton) findSwitch(root,
                "Favorite creator alerts")).isChecked());
    }

    @Test public void smartCacheOptInSurvivesRecreationAndIsSavedOnlyOnCompletion() throws Exception {
        var controller = Robolectric.buildActivity(StartupWizardActivity.class).setup();
        StartupWizardActivity activity = controller.get();
        showSettings(activity);
        find(activity.getWindow().getDecorView(), "+  Smart Cache setup").performClick();
        CompoundButton optIn = (CompoundButton) findSwitch(activity.getWindow().getDecorView(),
                "Prepare favorites automatically");
        assertFalse(optIn.isChecked());
        optIn.performClick();
        assertFalse(SmartCacheAutomation.enabled(activity, SmartCacheAutomation.FAVORITES));

        activity = controller.recreate().get();
        assertTrue(((CompoundButton) findSwitch(activity.getWindow().getDecorView(),
                "Prepare favorites automatically")).isChecked());
        assertFalse(SmartCacheAutomation.enabled(activity, SmartCacheAutomation.FAVORITES));
        completeWithoutNotificationPrompt(activity);
        assertTrue(SmartCacheAutomation.enabled(activity, SmartCacheAutomation.FAVORITES));
        assertTrue(SmartCacheGuide.introduced(activity));
        assertTrue(WhatsNewPolicy.acknowledged(activity));
        assertFalse(SmartCacheGuide.offerDashboardIntro(activity, false));
    }

    @Test public void skippingSmartCacheRetainsExistingPreferencesAndLeavesDashboardIntroAvailable() throws Exception {
        StartupWizardActivity activity = create();
        SmartCachePolicy.set(activity, SmartCachePolicy.WIFI_ONLY, false);
        activity.getSharedPreferences("smart_cache_settings", 0).edit()
                .putBoolean(SmartCacheAutomation.RECENT, true).commit();
        showSettings(activity);
        completeWithoutNotificationPrompt(activity);
        assertFalse(SmartCachePolicy.enabled(activity, SmartCachePolicy.WIFI_ONLY));
        assertTrue(SmartCacheAutomation.enabled(activity, SmartCacheAutomation.RECENT));
        assertFalse(SmartCacheAutomation.enabled(activity, SmartCacheAutomation.FAVORITES));
        assertTrue(SmartCacheGuide.offerDashboardIntro(activity, false));
    }

    @Test public void replayShowsSmartCacheSetupWithoutChangingSettingsOrCompletingIntro() throws Exception {
        Intent intent = new Intent(org.robolectric.RuntimeEnvironment.getApplication(), StartupWizardActivity.class)
                .putExtra(StartupWizardPolicy.EXTRA_PREVIEW, true);
        StartupWizardActivity activity = Robolectric.buildActivity(StartupWizardActivity.class, intent).setup().get();
        showSettings(activity);
        View root = activity.getWindow().getDecorView();
        find(root, "+  Smart Cache setup").performClick();
        assertNull(findSwitch(root, "Prepare favorites automatically"));
        completeWithoutNotificationPrompt(activity);
        assertFalse(SmartCacheAutomation.enabled(activity, SmartCacheAutomation.FAVORITES));
        assertFalse(SmartCacheGuide.introduced(activity));
        assertFalse(StartupWizardPolicy.isComplete(activity));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    private static void completeWithoutNotificationPrompt(StartupWizardActivity activity) {
        org.robolectric.util.ReflectionHelpers.setField(activity, "ageConfirmed", true);
        org.robolectric.util.ReflectionHelpers.setField(activity, "favoriteAlerts", false);
        org.robolectric.util.ReflectionHelpers.setField(activity, "updateAlerts", false);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(activity, "finishWizard");
    }

    private static StartupWizardActivity create() {
        return Robolectric.buildActivity(StartupWizardActivity.class)
                .setup()
                .get();
    }

    private static void showSettings(StartupWizardActivity activity) throws Exception {
        Method showPage = StartupWizardActivity.class.getDeclaredMethod(
                "showPage", int.class, boolean.class);
        showPage.setAccessible(true);
        showPage.invoke(activity, 3, true);
    }

    private static View find(View root, String text) {
        if (root instanceof TextView && text.equals(((TextView) root).getText().toString())) {
            return root;
        }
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

    private static View findSwitch(View root, String description) {
        if (root instanceof CompoundButton && description.equals(root.getContentDescription())) {
            return root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = findSwitch(group.getChildAt(i), description);
                if (result != null) return result;
            }
        }
        return null;
    }
}
