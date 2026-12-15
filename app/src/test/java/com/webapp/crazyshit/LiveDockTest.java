package com.webapp.crazyshit;

import android.app.Application;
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
}
