package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.core.widget.NestedScrollView;
import org.robolectric.annotation.GraphicsMode;
import static com.webapp.crazyshit.LibraryProfileTest.description;
import static com.webapp.crazyshit.ZeroChillPublicProfileUiTest.capture;
import android.widget.LinearLayout;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class WhatsNewTest {
    private Context context;

    @Before public void setup() throws Exception {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(WhatsNewPolicy.STORE, 0).edit().clear().commit();
        context.getSharedPreferences("app_prefs", 0).edit().clear().commit();
        install(10000L, 20000L);
    }

    private void install(long first, long update) throws Exception {
        PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
        info.firstInstallTime = first;
        info.lastUpdateTime = update;
        Shadows.shadowOf(context.getPackageManager()).installPackage(info);
    }

    @Test public void freshInstallBaselinesWithoutPopupThenUpgradeIsPending() throws Exception {
        install(10000L, 10000L);
        assertFalse(WhatsNewPolicy.pending(context));
        assertEquals(BuildConfig.VERSION_CODE, context.getSharedPreferences(WhatsNewPolicy.STORE, 0).getLong(WhatsNewPolicy.ACK, 0));
        context.getSharedPreferences(WhatsNewPolicy.STORE, 0).edit().putLong(WhatsNewPolicy.ACK, BuildConfig.VERSION_CODE - 1L).commit();
        install(10000L, 30000L);
        assertTrue(WhatsNewPolicy.pending(context));
    }

    @Test public void existingInstallShowsOnceUntilNextVersionAndKeepsUserPreferences() {
        AppearanceTheme.setAccent(context, AppearanceTheme.Accent.PURPLE);
        assertTrue(WhatsNewPolicy.pending(context));
        assertTrue(WhatsNewPolicy.pending(context));
        WhatsNewPolicy.suppressForCurrentVersion(context);
        assertFalse(WhatsNewPolicy.pending(context));
        assertFalse(WhatsNewPolicy.pending(context));
        assertEquals(AppearanceTheme.Accent.PURPLE, AppearanceTheme.accentChoice(context));
    }

    @Test public void restoredAcknowledgementCannotSuppressUpdatesOnDifferentInstall() throws Exception {
        WhatsNewPolicy.acknowledge(context, BuildConfig.VERSION_CODE + 10L);
        install(50000L, 50000L);
        assertFalse(WhatsNewPolicy.pending(context));
        assertEquals(BuildConfig.VERSION_CODE, context.getSharedPreferences(WhatsNewPolicy.STORE, 0).getLong(WhatsNewPolicy.ACK, 0));
        // Restored user preferences do not cause a first-install popup.
        context.getSharedPreferences("app_prefs", 0).edit().putBoolean(StartupWizardPolicy.PREF_COMPLETE, true).commit();
        assertFalse(WhatsNewPolicy.pending(context));
    }

    @Test public void futureAcknowledgementSurvivesDowngradeWithinSameInstall() {
        WhatsNewPolicy.acknowledge(context, BuildConfig.VERSION_CODE + 10L);
        WhatsNewPolicy.suppressForCurrentVersion(context);
        assertFalse(WhatsNewPolicy.pending(context));
    }

    @Test public void onlyOrdinaryLauncherEntryMayInterruptWithPopup() {
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        assertTrue(WhatsNewPolicy.isLauncherEntry(launcher));
        assertTrue(WhatsNewPolicy.allowsAutomaticDisplay(launcher));
        assertFalse(WhatsNewPolicy.allowsAutomaticDisplay(new Intent())); // generic notification
        assertFalse(WhatsNewPolicy.allowsAutomaticDisplay(new Intent(AppShortcuts.ACTION_CHAOS)));
        assertFalse(WhatsNewPolicy.allowsAutomaticDisplay(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"))));
        Intent handoff = new Intent().putExtra(WhatsNewPolicy.EXTRA_LAUNCHER_ENTRY, true);
        assertTrue(WhatsNewPolicy.allowsAutomaticDisplay(handoff));
        assertFalse(WhatsNewPolicy.allowsAutomaticDisplay(handoff.putExtra("notification", true)));
        assertFalse(WhatsNewPolicy.isLauncherEntry(launcher.putExtra("notification", true)));
    }

    @Test public void launcherEntrySurvivesOneTimeSourceAccessRepair() {
        Intent entry = new Intent().putExtra(WhatsNewPolicy.EXTRA_LAUNCHER_ENTRY, true);
        XMegaDriveAccessSetupActivity repair =
                Robolectric.buildActivity(XMegaDriveAccessSetupActivity.class, entry).get();
        repair.onBackPressed();
        Intent forwarded = Shadows.shadowOf(repair).getNextStartedActivity();
        assertEquals(NativeMainActivity.class.getName(), forwarded.getComponent().getClassName());
        assertTrue(WhatsNewPolicy.allowsAutomaticDisplay(forwarded));
    }

    @Test public void mainGateRespectsOnboardingNavigationAndSettingsAcknowledgement() throws Exception {
        Intent launcher = new Intent().putExtra(WhatsNewPolicy.EXTRA_LAUNCHER_ENTRY, true);
        NativeMainActivity activity = Robolectric.buildActivity(NativeMainActivity.class, launcher).get();
        java.lang.reflect.Field pending = NativeMainActivity.class.getDeclaredField("whatsNewPending");
        pending.setAccessible(true);
        pending.setBoolean(activity, true);
        java.lang.reflect.Method gate = NativeMainActivity.class.getDeclaredMethod("shouldOfferWhatsNew");
        gate.setAccessible(true);
        assertFalse((boolean) gate.invoke(activity)); // access has not been accepted
        AccessNoticeDialog.markAccepted(context);
        StartupWizardPolicy.markComplete(context);
        assertTrue((boolean) gate.invoke(activity));
        activity.setIntent(new Intent()); // notification navigation
        assertFalse((boolean) gate.invoke(activity));
        activity.setIntent(launcher);
        WhatsNewPolicy.suppressForCurrentVersion(context); // acknowledged from Settings
        assertFalse((boolean) gate.invoke(activity));
    }

    @Test public void uncertainInstallMetadataDoesNotInventUpgrade() {
        assertFalse(WhatsNewPolicy.isUpgrade(0, 20000));
        assertFalse(WhatsNewPolicy.isUpgrade(10000, 10000));
        assertFalse(WhatsNewPolicy.isUpgrade(10000, 10500));
        assertTrue(WhatsNewPolicy.isUpgrade(10000, 20000));
    }

    @Test public void dialogRestoresWithoutAcknowledgingAndCanBeDeferredForNavigation() {
        context.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).commit();
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        assertTrue(WhatsNewDialog.show(activity, true));
        assertTrue(WhatsNewDialog.show(activity, true));
        assertTrue(WhatsNewDialog.visible(activity));
        controller.recreate();
        activity = controller.get();
        assertTrue(WhatsNewDialog.visible(activity));
        assertTrue(WhatsNewPolicy.pending(context));
        WhatsNewDialog.deferAutomatic(activity);
        activity.getFragmentManager().executePendingTransactions();
        assertFalse(WhatsNewDialog.visible(activity));
        assertTrue(WhatsNewPolicy.pending(context));
        controller.pause().stop().destroy();
    }

    @Test public void taskSavedBeforeUpdateRestoresCurrentVersionHighlights() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        WhatsNewDialog.show(activity, false);
        WhatsNewDialog fragment = (WhatsNewDialog) activity.getFragmentManager().findFragmentByTag(WhatsNewDialog.TAG);
        fragment.getArguments().putLong("code", BuildConfig.VERSION_CODE - 1L);
        fragment.getArguments().putString("version", "previous-version");
        controller.recreate();
        fragment = (WhatsNewDialog) controller.get().getFragmentManager().findFragmentByTag(WhatsNewDialog.TAG);
        assertEquals(BuildConfig.VERSION_CODE, fragment.getArguments().getLong("code"));
        assertEquals(BuildConfig.VERSION_NAME, fragment.getArguments().getString("version"));
        assertTrue(WhatsNewPolicy.pending(context));
        controller.pause().stop().destroy();
    }

    @Test public void explicitAcknowledgementAndManualReopeningWorkOffline() {
        context.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).commit();
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        assertTrue(WhatsNewDialog.show(activity, false));
        WhatsNewDialog fragment = (WhatsNewDialog) activity.getFragmentManager().findFragmentByTag(WhatsNewDialog.TAG);
        java.util.List<String> notes = WhatsNewDialog.notes(activity, "7.0-test");
        assertEquals(5, notes.size());
        assertTrue(notes.get(0).contains("larger gallery thumbnails"));
        assertTrue(notes.get(1).contains("original gallery"));
        assertTrue(notes.get(notes.size() - 1).contains("hearts and view counts"));
        assertEquals("Larger gallery previews, links to original galleries, steadier Smart Cache notifications, and fixes for password recovery and video counts.",
                WhatsNewDialog.summary(activity, BuildConfig.VERSION_NAME));
        assertNotNull(find(fragment.getDialog().getWindow().getDecorView(),
                WhatsNewDialog.summary(activity, BuildConfig.VERSION_NAME)));
        assertEquals(notes, WhatsNewDialog.notes(activity, "6.0.1-dev"));
        description(fragment.getDialog().getWindow().getDecorView(), "Close What’s New").performClick();
        activity.getFragmentManager().executePendingTransactions();
        assertFalse(WhatsNewPolicy.pending(context));
        assertTrue(WhatsNewDialog.show(activity, false));
        fragment = (WhatsNewDialog) activity.getFragmentManager().findFragmentByTag(WhatsNewDialog.TAG);
        View root = fragment.getDialog().getWindow().getDecorView();
        description(root, "Next highlight").performClick();
        find(root, "Customize appearance").performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        activity.getFragmentManager().executePendingTransactions();
        Intent next = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(AppearanceActivity.class.getName(), next.getComponent().getClassName());
        controller.pause().stop().destroy();
    }

    @Test public void longWhatsNewCopyScrollsWithoutEllipsisOnSmallViewport() {
        context.getSharedPreferences("app_prefs", 0).edit()
                .putBoolean("immersive_motion_enabled", false).commit();
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        assertTrue(WhatsNewDialog.show(activity, false));
        WhatsNewDialog fragment = (WhatsNewDialog) activity.getFragmentManager()
                .findFragmentByTag(WhatsNewDialog.TAG);
        View sheet = fragment.getDialog().getWindow().getDecorView().findViewWithTag("whats-new-sheet");
        find(sheet, "All release notes").performClick();
        NestedScrollView scroll = findScroll(sheet);
        assertNotNull("What's New must use a vertical ScrollView", scroll);
        assertTrue("Scroll indicator should be available", scroll.isVerticalScrollBarEnabled());

        LinearLayout content = (LinearLayout) scroll.getChildAt(0);
        TextView longNote = new TextView(activity);
        StringBuilder longCopy = new StringBuilder();
        for (int i = 0; i < 35; i++) {
            longCopy.append("A full release note about the updated app that stays available. ");
        }
        longNote.setText(longCopy.toString());
        content.addView(longNote, content.getChildCount() - 2);

        int width = 280;
        int height = 260;
        scroll.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        scroll.layout(0, 0, width, height);
        assertTrue("Long notes should exceed a compact viewport",
                content.getHeight() > scroll.getHeight());
        scroll.scrollTo(0, content.getHeight());
        assertTrue("Users must be able to scroll to the bottom", scroll.getScrollY() > 0);
        assertEquals(longCopy.toString(), longNote.getText().toString());
        assertNull("Notes must not use ellipsizing", longNote.getEllipsize());
        assertNotNull(find(content, "Try the tour"));
        assertNotNull(find(content, "Hide release notes"));
        controller.pause().stop().destroy();
    }

    @Test @Config(qualifiers = "w360dp-h780dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void highlightsRouteToReplayAndResumeAndSurviveRotation() throws Exception {
        context.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).commit();
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            assertTrue(WhatsNewDialog.show(activity, false));
            View sheet = panel(activity);
            render(sheet, 360, 710, "tour");
            LinearLayout dots = sheet.findViewWithTag("whats-new-position");
            assertTrue(dots.getChildAt(0).getWidth() > dots.getChildAt(1).getWidth());
            assertFalse(description(sheet, "Previous highlight").isEnabled());
            assertTrue(description(sheet, "Next highlight").performClick());
            render(sheet, 360, 710, "dock");
            assertTrue(dots.getChildAt(1).getWidth() > dots.getChildAt(0).getWidth());
            assertNotNull(find(sheet, "Customize appearance"));
            controller.recreate();
            activity = controller.get();
            sheet = panel(activity);
            assertTrue(WhatsNewPolicy.pending(context));
            assertNotNull(find(sheet, "Customize appearance"));
            description(sheet, "Next highlight").performClick();
            render(sheet, 360, 710, "library");
            assertFalse(description(sheet, "Next highlight").isEnabled());
            find(sheet, "Open Continue Watching").performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Intent resume = Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(FavoritesActivity.class.getName(), resume.getComponent().getClassName());
            assertEquals(FavoritesActivity.START_CONTINUE, resume.getIntExtra(FavoritesActivity.EXTRA_START_TAB, -1));
            assertFalse(WhatsNewPolicy.pending(context));

            assertTrue(WhatsNewDialog.show(activity, false));
            find(panel(activity), "Try the tour").performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Intent tour = Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(StartupWizardActivity.class.getName(), tour.getComponent().getClassName());
            assertTrue(tour.getBooleanExtra(StartupWizardPolicy.EXTRA_PREVIEW, false));
        }
    }

    @Test @Config(qualifiers = "w320dp-h610dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void compactLargeTextNotesSurviveRecreationAndCancelAcknowledges() throws Exception {
        RuntimeEnvironment.setFontScale(1.35f);
        AppearanceTheme.setAccent(context, AppearanceTheme.Accent.PURPLE);
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            assertTrue(WhatsNewDialog.show(activity, false));
            View panel = panel(activity);
            render(panel, 320, 540, "narrow");
            find(panel, "All release notes").performClick();
            render(panel, 320, 540, "expanded");
            NestedScrollView opened = findScroll(panel);
            opened.scrollTo(0, find(panel, "Hide release notes").getTop());
            assertTrue(opened.getScrollY() > 0);
            controller.recreate();
            activity = controller.get();
            panel = panel(activity);
            assertNotNull(find(panel, "Hide release notes"));
            render(panel, 320, 540, "notes");
            NestedScrollView scroll = findScroll(panel);
            assertTrue("Release note position restored", scroll.getScrollY() > 0);
            scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
            assertTrue(scroll.getScrollY() > 0);
            assertTrue(WhatsNewPolicy.pending(context));
            WhatsNewDialog fragment = (WhatsNewDialog) activity.getFragmentManager().findFragmentByTag(WhatsNewDialog.TAG);
            fragment.getDialog().cancel();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse(WhatsNewPolicy.pending(context));
            assertFalse(WhatsNewDialog.visible(activity));
        } finally { RuntimeEnvironment.setFontScale(1f); }
    }

    private static View panel(Activity activity) {
        WhatsNewDialog fragment = (WhatsNewDialog) activity.getFragmentManager().findFragmentByTag(WhatsNewDialog.TAG);
        return fragment.getDialog().getWindow().getDecorView().findViewWithTag("whats-new-sheet");
    }

    private static void render(View panel, int width, int max, String name) throws Exception {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST));
        capture(panel, "whats-new-" + name + ".png", width, panel.getMeasuredHeight());
    }

    private NestedScrollView findScroll(View view) {
        if (view instanceof NestedScrollView) return (NestedScrollView) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            NestedScrollView found = findScroll(((ViewGroup) view).getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private View find(View view, String label) {
        if (view instanceof TextView && label.contentEquals(((TextView) view).getText())) return view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            View found = find(((ViewGroup) view).getChildAt(i), label);
            if (found != null) return found;
        }
        return null;
    }
}
