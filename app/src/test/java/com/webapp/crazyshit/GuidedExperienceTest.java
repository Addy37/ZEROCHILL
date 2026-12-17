package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w320dp-h800dp-xhdpi")
public class GuidedExperienceTest {
    @Test public void cacheSettingsStayOpenAndReturnToDashboardAfterRecreation() {
        try (var controller = Robolectric.buildActivity(SmartCacheActivity.class).setup()) {
            SmartCacheActivity dashboard = controller.get();
            find(dashboard.getWindow().getDecorView(), "Smart Cache settings", true).performClick();
            assertNotNull(find(dashboard.getWindow().getDecorView(), "Automatic preparation", false));

            dashboard = controller.recreate().get();
            assertNotNull(find(dashboard.getWindow().getDecorView(), "Automatic preparation", false));
            dashboard.onBackPressed();
            assertFalse(dashboard.isFinishing());
            assertNotNull(find(dashboard.getWindow().getDecorView(), "More scan options", false));
        }
    }

    @Test public void popupsShareOneVisitAcrossScreensAndRotation() {
        FocusActivity main = new FocusActivity();
        FocusActivity dashboard = new FocusActivity();
        GuidedPopups.activityStarted(main);
        try {
            assertFalse(GuidedPopups.offer(main, () -> failIfShown()));
            main.focused = true;
            assertFalse(GuidedPopups.offer(main, () -> false));
            assertTrue(GuidedPopups.offer(main, () -> true));
            GuidedPopups.activityStarted(dashboard);
            dashboard.focused = true;
            assertFalse(GuidedPopups.offer(dashboard, () -> failIfShown()));
            GuidedPopups.activityStopped(dashboard);
            main.recreating = true;
        } finally {
            GuidedPopups.activityStopped(main);
        }

        FocusActivity recreated = new FocusActivity();
        recreated.focused = true;
        GuidedPopups.activityStarted(recreated);
        try {
            assertFalse(GuidedPopups.offer(recreated, () -> failIfShown()));
        } finally {
            GuidedPopups.activityStopped(recreated);
        }

        GuidedPopups.activityStarted(dashboard);
        try {
            assertTrue(GuidedPopups.offer(dashboard, () -> true));
        } finally {
            GuidedPopups.activityStopped(dashboard);
        }
    }

    @Test public void incomingNavigationDefersOnlyTheOwningOptionalDialog() {
        Activity owner = Robolectric.buildActivity(Activity.class).setup().get();
        Activity elsewhere = Robolectric.buildActivity(Activity.class).setup().get();
        android.app.Dialog dialog = new android.app.Dialog(owner);
        dialog.setOwnerActivity(owner);
        dialog.show();
        GuidedPopups.track(dialog);
        GuidedPopups.defer(elsewhere);
        assertTrue(dialog.isShowing());
        GuidedPopups.defer(owner);
        assertFalse(dialog.isShowing());
        assertTrue(GuidedPopups.wasDeferred(dialog));
    }

    private static void awaitDashboard(SmartCacheActivity dashboard) throws Exception {
        // The first frame posts refresh(), which reads the queue on the serial IO executor.
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        java.util.concurrent.ExecutorService io =
                org.robolectric.util.ReflectionHelpers.getField(dashboard, "io");
        io.submit(() -> {}).get(5, java.util.concurrent.TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void introCanBeDismissedAndPermanentHelpRemainsAvailableAfterReopening() throws Exception {
        var controller = Robolectric.buildActivity(SmartCacheActivity.class).setup();
        SmartCacheActivity dashboard = controller.get();
        awaitDashboard(dashboard);
        View root = dashboard.getWindow().getDecorView();
        assertTrue(find(root, "Got it", false).isShown());
        assertFalse(SmartCacheAutomation.enabled(dashboard, SmartCacheAutomation.FAVORITES));
        find(root, "Got it", false).performClick();
        assertTrue(SmartCacheGuide.introduced(dashboard));
        assertFalse(find(root, "Got it", false).isShown());

        dashboard = controller.recreate().get();
        awaitDashboard(dashboard);
        root = dashboard.getWindow().getDecorView();
        assertFalse(find(root, "Got it", false).isShown());
        find(root, "Smart Cache help", true).performClick();
        assertNotNull(ShadowAlertDialog.getLatestAlertDialog());
    }

    @Test public void manualHelpOpensDashboardWithoutRepeatingFirstUseAndReturningQueuesSkipIt() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        assertTrue(SmartCacheGuide.offerDashboardIntro(activity, false));
        assertFalse(SmartCacheGuide.offerDashboardIntro(activity, true));
        SmartCacheGuide.showHelp(activity, false);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(intent);
        assertEquals(SmartCacheActivity.class.getName(), intent.getComponent().getClassName());
        assertFalse(SmartCacheGuide.offerDashboardIntro(activity, false));
        assertFalse(SmartCacheAutomation.enabled(activity, SmartCacheAutomation.FAVORITES));
    }

    @Test public void existingCreatorTipAcknowledgementSkipsDashboardIntroduction() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.getSharedPreferences("smart_cache_settings", 0).edit()
                .putBoolean(SmartCacheGuide.LEGACY_CREATOR_TIP, true).commit();
        assertTrue(SmartCacheGuide.introduced(activity));
        assertFalse(SmartCacheGuide.offerDashboardIntro(activity, false));
    }

    @Test public void guidedUpdateNotesDescribeWhereToFindHelp() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        var notes = WhatsNewDialog.notes(activity, "7.5.1-guided-experience.22-dev");
        assertTrue(notes.stream().anyMatch(line -> line.contains("Help & support")));
        assertFalse(notes.stream().anyMatch(line -> line.contains("Prepare gallery")));
        assertFalse(SmartCacheGuide.introduced(activity));
    }

    private static boolean failIfShown() { throw new AssertionError("An automatic popup was offered"); }

    public static class FocusActivity extends Activity {
        boolean focused, recreating;
        @Override public boolean hasWindowFocus() { return focused; }
        @Override public boolean isChangingConfigurations() { return recreating; }
    }

    private static View find(View root, String value, boolean description) {
        if (description ? value.contentEquals(root.getContentDescription() == null ? "" : root.getContentDescription())
                : root instanceof TextView && value.contentEquals(((TextView) root).getText())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = find(group.getChildAt(i), value, description);
                if (child != null) return child;
            }
        }
        return null;
    }
}
