package com.webapp.crazyshit;

import static com.webapp.crazyshit.LibraryProfileTest.text;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.card.MaterialCardView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, sdk = 35, qualifiers = "w320dp-h480dp-mdpi")
public final class UpdateCardOverflowTest {
    @Test
    public void longReleaseNotesRemainReadableAndActionsAreReachableByScrolling() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        UpdateCardController controller = new UpdateCardController(activity);

        StringBuilder summary = new StringBuilder();
        for (int i = 0; i < 24; i++) {
            summary.append("Long update note ").append(i)
                    .append(" stays in the card, even with a small viewport and larger copy. ");
        }
        controller.showAvailable("7.0.5", summary.toString(), () -> { }, () -> { });
        MaterialCardView card = ShadowDialog.getLatestDialog().getWindow().getDecorView()
                .findViewWithTag("zerochill_update_card");
        assertNotNull(card);

        int width = Math.min(activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 28),
                dp(activity, 420));
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.AT_MOST));
        card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());

        ScrollView scroll = (ScrollView) card.getChildAt(0);
        LinearLayout content = (LinearLayout) scroll.getChildAt(0);
        TextView body = (TextView) content.getChildAt(3);
        assertEquals(summary.toString().trim(), body.getText().toString());
        assertNull("Update copy must not ellipsize", body.getEllipsize());
        assertTrue("Update copy must allow more than seven lines", body.getMaxLines() > 7);
        assertTrue("Card must fit on a small phone",
                card.getMeasuredHeight() <= Math.round(
                        activity.getResources().getDisplayMetrics().heightPixels * 0.80f));
        assertTrue("Long notes must overflow the scroll viewport. Content "
                        + content.getMeasuredHeight() + ", body lines " + body.getLineCount()
                        + ", viewport " + scroll.getMeasuredHeight(),
                content.getMeasuredHeight() > scroll.getMeasuredHeight());
        scroll.scrollTo(0, content.getMeasuredHeight());
        assertTrue("Scrolling must reach the actions", scroll.getScrollY() > 0);
        LinearLayout actions = (LinearLayout) content.getChildAt(content.getChildCount() - 1);
        assertEquals(2, actions.getChildCount());
        assertEquals("Download update", ((TextView) actions.getChildAt(0)).getText().toString());
        assertEquals("Later", ((TextView) actions.getChildAt(1)).getText().toString());
        controller.detachImmediately();
    }

    @Test
    @Config(qualifiers = "w320dp-h800dp-mdpi")
    public void shortUpdateStaysCompactOnOrdinaryPhoneHeight() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        UpdateCardController controller = new UpdateCardController(activity);
        controller.showAvailable("7.0.5", "A small release summary.", () -> { }, () -> { });
        MaterialCardView card = ShadowDialog.getLatestDialog().getWindow().getDecorView()
                .findViewWithTag("zerochill_update_card");
        assertNotNull(card);
        int width = Math.min(activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 28),
                dp(activity, 420));
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.AT_MOST));
        assertTrue(card.getMeasuredHeight() > 0);
        ScrollView scroll = (ScrollView) card.getChildAt(0);
        LinearLayout content = (LinearLayout) scroll.getChildAt(0);
        int cap = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.80f);
        assertTrue("Short updates must remain compact: card=" + card.getMeasuredHeight()
                + ", scroll=" + scroll.getMeasuredHeight()
                + ", content=" + content.getMeasuredHeight()
                + ", cap=" + cap,
                card.getMeasuredHeight() < cap);
        controller.detachImmediately();
    }

    @Test @Config(qualifiers = "w390dp-h840dp-mdpi")
    public void manualUpdateShowsRealProgressAndExplicitActionsWithoutDock() throws Exception {
        try (var host = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = host.get();
            activity.setTheme(R.style.Theme_CrazyShit);
            AppearanceTheme.setAccent(activity, AppearanceTheme.Accent.PURPLE);
            AppearanceTheme.prefs(activity).edit().putBoolean("immersive_motion_enabled", false).apply();
            UpdateCardController controller = new UpdateCardController(activity);
            int[] actions = {0, 0, 0, 0};
            controller.showAvailable("8.4.0", "Try the new startup tour • See updates in Live Dock",
                    () -> actions[0]++, () -> actions[1]++);
            View card = ShadowDialog.getLatestDialog().getWindow().getDecorView()
                    .findViewWithTag("zerochill_update_card");
            capture(card, "available");
            text(card, "Download update").performClick();
            assertEquals(1, actions[0]);
            controller.showDownloading("8.4.0", 0, 100, -1L, () -> actions[2]++);
            assertNull(text(card, "0%"));
            controller.showDownloading("8.4.0", 63, 75600000, 120000000, () -> actions[2]++);
            assertNotNull(text(card, "63%"));
            capture(card, "progress");
            text(card, "Cancel").performClick();
            assertEquals(1, actions[2]);
            controller.showError("8.4.0", () -> actions[0]++, controller::dismiss);
            capture(card, "error");
            text(card, "Try again").performClick();
            assertEquals(2, actions[0]);
            controller.showReady("8.4.0", () -> actions[3]++, controller::dismiss);
            capture(card, "ready");
            assertEquals(0, actions[3]);
            text(card, "Install now").performClick();
            assertEquals(1, actions[3]);
            controller.detachImmediately();
        }
    }

    private static void capture(View card, String stage) throws Exception {
        int width = ZeroChillDialog.bottomWidth(card.getContext());
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(840, View.MeasureSpec.AT_MOST));
        ZeroChillPublicProfileUiTest.capture(card, "update-sheet-" + stage + ".png",
                width, card.getMeasuredHeight());
    }

    private static int dp(Activity activity, int dp) {
        return Math.round(dp * activity.getResources().getDisplayMetrics().density);
    }
}
