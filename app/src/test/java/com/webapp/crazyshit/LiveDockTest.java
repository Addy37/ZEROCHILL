package com.webapp.crazyshit;

import android.app.Application;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.robolectric.shadows.ShadowAlertDialog;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class LiveDockTest {
    @Test public void singleOwnerRejectsStaleActionsAndPrivatePreviews() {
        ActivityController<NativeMainActivity> host = BottomNavigationInsetsTest.createActivity();
        try {
            NativeMainActivity activity = host.get();
            BottomNavigationInsetsTest.layoutShell(ReflectionHelpers.getField(activity, "shell"));
            LiveDock dock = ReflectionHelpers.getField(activity, "liveDock");
            ZeroChillBottomNavigationView nav = ReflectionHelpers.getField(activity, "bottomNavigation");
            int[] calls = {0};
            assertTrue(LiveDock.message(activity, "1", "Message", () -> fail("stale reply")));
            DockItem old = ReflectionHelpers.getField(nav, "currentItem");
            LiveDock.preview("2", "Other account");
            assertEquals("Message", nav.downloadLabelForTest());
            LiveDock.preview("1", "Preview");
            assertEquals("Preview", nav.downloadLabelForTest());
            assertTrue(LiveDock.confirm(activity, "Saved", () -> calls[0]++));
            nav.dispatchDockAction(old, old.click);
            assertFalse(LiveDock.update(activity, "9", () -> fail()));
            DockItem undo = ReflectionHelpers.getField(nav, "currentItem");
            DockItem player = new DockItem("Player", 30, null, null, null, null, null, null);
            dock.player(player);
            assertEquals("Saved", nav.downloadLabelForTest());
            nav.dispatchDockAction(undo, undo.click);
            nav.dispatchDockAction(undo, undo.click);
            assertEquals(1, calls[0]);
            assertEquals("Player", nav.downloadLabelForTest());
            assertFalse(LiveDock.message(activity, "2", "Message", () -> fail()));
            dock.player(null);
            dock.cache(null, true, false);
            assertNull(nav.downloadLabelForTest());
            DockItem manual = new DockItem("Manual", 14, null, null, null, null, null, null);
            dock.cache(manual, true, true);
            assertEquals("Manual", nav.downloadLabelForTest());
            dock.cache(null, false, false);
            dock.cache(manual, true, false);
            assertNull(nav.downloadLabelForTest());
            dock.pause();
            assertFalse(LiveDock.confirm(activity, "Saved", () -> fail()));
        } finally { host.pause().stop().destroy(); }
    }

    @Test public void swipesSelectOwnersAcrossProgressChangesAndNeverPressAnAction() {
        var host = BottomNavigationInsetsTest.createActivity();
        try {
            NativeMainActivity activity = host.get();
            ZeroChillDiagnostics.initialize(activity);
            AppearanceTheme.prefs(activity).edit().putBoolean("immersive_motion_enabled", false).apply();
            BottomNavigationInsetsTest.layoutShell(ReflectionHelpers.getField(activity, "shell"));
            LiveDock dock = ReflectionHelpers.getField(activity, "liveDock");
            ZeroChillBottomNavigationView nav = ReflectionHelpers.getField(activity, "bottomNavigation");
            Runnable stale = () -> fail("Unexpected action");
            dock.player(new DockItem("Paused", 15, "Play", stale, "Close", stale, null, stale));
            assertFalse(dock.canCycle());
            int originalTab = nav.getSelectedItemId();
            dock.cache(new DockItem("Queued", -1, "Pause", stale, null, null, null, stale), true, false);
            assertTrue(dock.canCycle());
            assertTrue(nav.downloadExtensionHeight() > 0);
            long start = SystemClock.uptimeMillis();
            int x = nav.getWidth() * 3 / 4;
            long time = start;
            for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP}) {
                MotionEvent event = MotionEvent.obtain(start, time += 10L, action,
                        action == MotionEvent.ACTION_DOWN ? x : x / 3, nav.downloadExtensionHeight() / 2f, 0);
                try { nav.dispatchTouchEvent(event); } finally { event.recycle(); }
            }
            assertEquals("Queued", nav.downloadLabelForTest());
            assertEquals(originalTab, nav.getSelectedItemId());
            dock.cache(new DockItem("Preparing", 10, "Pause", stale, null, null, null, stale), true, false);
            assertEquals("Preparing", nav.downloadLabelForTest());
            dock.download(new DockItem("Transfer", 9, "Cancel", stale, null, null, null, null), 7, false);
            assertTrue(dock.showingTransfer());
            assertTrue(dock.cycle(-1));
            assertEquals("Paused", nav.downloadLabelForTest());
            assertTrue(LiveDock.confirm(activity, "Saved", stale));
            assertTrue(dock.cycle(1));
            assertEquals("Paused", nav.downloadLabelForTest());
            assertTrue(dock.cycle(-1));
            assertEquals("Saved", nav.downloadLabelForTest());
            ReflectionHelpers.<Runnable>getField(dock, "expire").run();
            assertTrue(dock.showingTransfer());
            ReflectionHelpers.<Runnable>getField(dock, "yieldTransfer").run();
            assertEquals("Paused", nav.downloadLabelForTest());
            dock.download(null, 0, false);
            assertTrue(dock.cycle(1));
            ReflectionHelpers.<Runnable>getField(dock, "followPriority").run();
            assertEquals("Paused", nav.downloadLabelForTest());
            dock.cache(null, false, false);
            assertFalse(dock.cycle(1));
            String diagnostics = ZeroChillDiagnostics.report(ZeroChillDiagnostics.Area.DOCK);
            assertTrue(diagnostics.contains("DOCK_CYCLED value=2"));
            assertFalse(diagnostics.contains("Queued"));
        } finally { host.pause().stop().destroy(); }
    }

    @Test public void controlCenterUsesCurrentSnapshotsAndDropsPrivatePreviews() {
        var host = BottomNavigationInsetsTest.createActivity();
        try {
            NativeMainActivity activity = host.get();
            BottomNavigationInsetsTest.layoutShell(ReflectionHelpers.getField(activity, "shell"));
            LiveDock dock = ReflectionHelpers.getField(activity, "liveDock");
            dock.openControls();
            var dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(dialog.isShowing());
            View root = dialog.getWindow().getDecorView();
            assertNotNull(find(root, "Appearance"));
            assertTrue(LiveDock.message(activity, "1", "Private message", () -> fail("stale")));
            assertNotNull(find(root, "Private message"));
            LiveDock.clearMessage();
            assertNull(find(root, "Private message"));

            int[] calls = {0};
            DockItem old = new DockItem("Old", 10, "Pause", () -> fail("stale"), null, null, null, null);
            dock.player(old);
            dock.player(new DockItem("New", 30, "Play", () -> calls[0]++, null, null, null, null));
            dock.cache(new DockItem("Preparing", 52, "Pause", null, null, null, null, null), true, true);
            DockControls sheet = ReflectionHelpers.getField(dock, "controls");
            dock.dispatch(sheet, old, old.click);
            assertTrue(dialog.isShowing());
            assertNull(find(root, "Old"));
            assertNotNull(find(root, "New"));
            View play = find(root, "Play");
            assertNotNull(play);
            play.performClick();
            play.performClick();
            assertEquals(1, calls[0]);
            assertFalse(dialog.isShowing());
            dock.openControls();
            var current = ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(current.isShowing());
            dock.pause();
            assertFalse(current.isShowing());
            assertFalse(dock.canCycle());
        } finally { host.pause().stop().destroy(); }
    }

    private static TextView find(View root, String value) {
        if (root instanceof TextView text && value.contentEquals(text.getText())) return text;
        if (root instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView result = find(group.getChildAt(i), value);
            if (result != null) return result;
        }
        return null;
    }
}
