package com.webapp.crazyshit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public final class MoreMenuLayoutTest {
    @Test
    public void primaryGridAndSecondaryRowsPreserveActionsAndBadges() {
        try (var host = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = host.get();
            Dialog dialog = new Dialog(activity);
            LinearLayout content = new LinearLayout(activity);
            content.setOrientation(LinearLayout.VERTICAL);
            AtomicInteger invoked = new AtomicInteger();
            List<LandscapeMoreDialog.Action> actions = Arrays.asList(
                    action("Downloads", 0, invoked), action("Messages", 104, invoked),
                    action("Settings", 0, invoked), action("Account", 0, invoked),
                    action("Send feedback", 0, invoked), action("Support ZEROCHILL", 0, invoked));
            TextView downloadBadge = LandscapeMoreDialog.populateActions(activity, dialog, content, actions);
            assertEquals(6, content.getChildCount());
            assertEquals(View.GONE, downloadBadge.getVisibility());
            LinearLayout first = (LinearLayout) content.getChildAt(0);
            LinearLayout second = (LinearLayout) content.getChildAt(1);
            assertEquals(2, first.getChildCount());
            assertEquals(2, second.getChildCount());
            String[] titles = {"Downloads", "Messages", "Settings", "Account"};
            for (int i = 0; i < 4; i++) {
                LinearLayout tile = (LinearLayout) ((i < 2) ? first : second).getChildAt(i % 2);
                assertEquals(titles[i], ((TextView) tile.getChildAt(1)).getText().toString());
                assertEquals(1f, ((LinearLayout.LayoutParams) tile.getLayoutParams()).weight, 0f);
                assertTrue(tile.isClickable());
            }
            LinearLayout messages = (LinearLayout) first.getChildAt(1);
            TextView messageBadge = (TextView) ((FrameLayout) messages.getChildAt(0)).getChildAt(1);
            assertEquals("99+", messageBadge.getText().toString());
            assertEquals(View.VISIBLE, messageBadge.getVisibility());
            LinearLayout smartCache = (LinearLayout) content.getChildAt(2);
            LinearLayout cacheCopy = (LinearLayout) smartCache.getChildAt(1);
            assertEquals("Smart Cache", ((TextView) cacheCopy.getChildAt(0)).getText().toString());
            assertTrue(smartCache.isClickable());
            LinearLayout feedback = (LinearLayout) content.getChildAt(4);
            LinearLayout support = (LinearLayout) content.getChildAt(5);
            assertEquals("Send feedback", ((TextView) feedback.getChildAt(1)).getText().toString());
            assertEquals("Support ZEROCHILL", ((TextView) support.getChildAt(1)).getText().toString());
            GalleryIndexWorker.preferences(activity).edit().putString("waiting-gallery",
                    "{\"status\":\"Waiting\",\"detail\":\"Waiting for Wi-Fi\"}").commit();
            dialog.setContentView(content);
            dialog.show();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("0 ready · 1 waiting", ((TextView) cacheCopy.getChildAt(1)).getText().toString());
            SmartCachePolicy.set(activity, SmartCachePolicy.PAUSED, true);
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
            assertEquals("0 ready · 1 paused", ((TextView) cacheCopy.getChildAt(1)).getText().toString());
            assertTrue(first.getChildAt(0).performClick());
            assertEquals(1, invoked.get());
            assertFalse(dialog.isShowing());
            dialog.show();
            assertTrue(smartCache.performClick());
            assertFalse(dialog.isShowing());
            assertEquals(SmartCacheActivity.class.getName(),
                    shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
            for (View secondary : new View[]{feedback, support}) {
                dialog.show();
                assertTrue(secondary.performClick());
                assertFalse(dialog.isShowing());
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertEquals(3, invoked.get());
        }
    }

    @Test public void staggerIsBoundedAndRespectsDisabledMotion() {
        assertEquals(0f, ZeroChillMotion.staggerProgress(0f, 0), 0f);
        assertEquals(0f, ZeroChillMotion.staggerProgress(55f, 1), 0f);
        assertTrue(ZeroChillMotion.staggerProgress(55f, 0) > 0f);
        assertEquals(685, ZeroChillMotion.staggerDuration(100));
        assertEquals(1f, ZeroChillMotion.staggerProgress(685f, 7), 0f);
        assertEquals(1f, ZeroChillMotion.staggerProgress(0f, 8), 0f);
        try (var host = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = host.get();
            activity.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).commit();
            LinearLayout parent = new LinearLayout(activity);
            View row = new View(activity);
            row.setAlpha(.6f);
            row.setTranslationY(3f);
            parent.addView(row);
            ZeroChillMotion.staggerChildren(parent, 0);
            assertEquals(.6f, row.getAlpha(), 0f);
            assertEquals(3f, row.getTranslationY(), 0f);
        }
    }

    private static LandscapeMoreDialog.Action action(String title, int badge, AtomicInteger invoked) {
        return new LandscapeMoreDialog.Action(R.drawable.ic_action_download, title,
                "Accessible description", badge, invoked::incrementAndGet);
    }
}
