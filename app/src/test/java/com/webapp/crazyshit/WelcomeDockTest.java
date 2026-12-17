package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.view.MotionEvent;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h800dp-mdpi")
public class WelcomeDockTest {
    @Test public void upgradeInvitationDefersToPlaybackAndDoesNotConsumeOnBackground() {
        try (var host = BottomNavigationInsetsTest.createActivity()) {
            NativeMainActivity activity = host.get();
            AppearanceTheme.prefs(activity).edit().putBoolean("immersive_motion_enabled", false).apply();
            BottomNavigationInsetsTest.layoutShell(ReflectionHelpers.getField(activity, "shell"));
            LiveDock dock = ReflectionHelpers.getField(activity, "liveDock");
            ZeroChillBottomNavigationView nav = ReflectionHelpers.getField(activity, "bottomNavigation");
            activity.getSharedPreferences(WhatsNewPolicy.STORE, 0).edit().clear().apply();
            assertTrue(LiveDock.whatsNew(activity, () -> fail("Stale invitation")));
            DockItem stale = ReflectionHelpers.getField(nav, "currentItem");
            dock.player(new DockItem("Playing", 14, "Pause", () -> {}, null, null, null, null));
            nav.dispatchDockAction(stale, stale.click);
            assertFalse(LiveDock.whatsNew(activity, () -> fail()));
            assertEquals("Playing", nav.downloadLabelForTest());
            dock.player(null);
            assertTrue(LiveDock.whatsNew(activity, () -> fail()));
            dock.pause();
            assertFalse(WhatsNewPolicy.announced(activity));
            assertFalse(WhatsNewPolicy.acknowledged(activity));
            dock.resume();
            assertTrue(LiveDock.whatsNew(activity, () -> fail("Drag should dismiss only")));
            long start = android.os.SystemClock.uptimeMillis(), time = start;
            for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP}) {
                MotionEvent e = MotionEvent.obtain(start, time += 10L, action, 40,
                        action == MotionEvent.ACTION_DOWN ? 7 : 55, 0);
                try { nav.dispatchTouchEvent(e); } finally { e.recycle(); }
            }
            assertTrue(WhatsNewPolicy.acknowledged(activity));
            assertNull(nav.downloadLabelForTest());
        }
    }

    @Test public void tapOpensSheetOnceAndExternalIntentDefersItWithoutAcknowledging() {
        try (var host = BottomNavigationInsetsTest.createActivity()) {
            NativeMainActivity activity = host.get();
            activity.setIntent(new Intent().putExtra(WhatsNewPolicy.EXTRA_LAUNCHER_ENTRY, true));
            activity.getSharedPreferences(WhatsNewPolicy.STORE, 0).edit().clear().apply();
            BottomNavigationInsetsTest.layoutShell(ReflectionHelpers.getField(activity, "shell"));
            ZeroChillBottomNavigationView nav = ReflectionHelpers.getField(activity, "bottomNavigation");
            int[] opens = {0};
            assertTrue(LiveDock.whatsNew(activity, () -> {
                opens[0]++;
                assertTrue(WhatsNewDialog.show(activity, true));
            }));
            assertFalse(WhatsNewDialog.visible(activity));
            DockItem item = ReflectionHelpers.getField(nav, "currentItem");
            nav.dispatchDockAction(item, item.expand);
            nav.dispatchDockAction(item, item.click);
            assertEquals(1, opens[0]);
            assertTrue(WhatsNewDialog.visible(activity));
            host.newIntent(new Intent(Intent.ACTION_VIEW));
            activity.getFragmentManager().executePendingTransactions();
            assertFalse(WhatsNewDialog.visible(activity));
            assertFalse(WhatsNewPolicy.acknowledged(activity));
        }
    }

    @Test public void updateProgressAndExplicitInstallCoexistWithMediaWithoutTakingItsActions() {
        try (var host = BottomNavigationInsetsTest.createActivity();
             var other = Robolectric.buildActivity(Activity.class).setup()) {
            NativeMainActivity activity = host.get();
            BottomNavigationInsetsTest.layoutShell(ReflectionHelpers.getField(activity, "shell"));
            LiveDock dock = ReflectionHelpers.getField(activity, "liveDock");
            ZeroChillBottomNavigationView nav = ReflectionHelpers.getField(activity, "bottomNavigation");
            DockItem earlier = new DockItem("Downloading", 100, "View", () -> fail(), null, null, null, null);
            assertTrue(LiveDock.updateTransfer(activity, earlier));
            assertFalse(LiveDock.updateTransfer(other.get(), null));
            assertEquals("Downloading", nav.downloadLabelForTest());
            assertFalse(ReflectionHelpers.<Boolean>getField(nav, "downloadComplete"));
            assertFalse(LiveDock.whatsNew(activity, () -> fail()));
            dock.player(new DockItem("Playing", 80, "Pause", () -> {}, null, null, null, null));
            int[] installs = {0};
            DockItem ready = DockItem.installReady(() -> {
                installs[0]++;
                LiveDock.updateTransfer(activity, null);
            }, () -> {});
            assertTrue(LiveDock.updateTransfer(activity, ready));
            assertEquals("Playing", nav.downloadLabelForTest());
            assertTrue(dock.cycle(1));
            assertEquals("Update ready", nav.downloadLabelForTest());
            nav.dispatchDockAction(earlier, earlier.click);
            assertEquals(0, installs[0]);
            nav.dispatchDockAction(ready, ready.click);
            nav.dispatchDockAction(ready, ready.click);
            assertEquals(1, installs[0]);
            assertEquals("Playing", nav.downloadLabelForTest());
        }
    }
}
