package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class AppUpdaterDockTest {
    @Test
    public void eachVersionRemainsEligibleUntilShownAndOnlyAppearsOnce() {
        Context app = RuntimeEnvironment.getApplication();
        AppUpdater.recordDockRelease(app, "8.4.1", "8.4.0");
        assertEquals("8.4.1", AppUpdater.dockUpdateCandidate(app, "8.4.0"));
        assertEquals("8.4.1", AppUpdater.dockUpdateCandidate(app, "8.4.0"));

        AppUpdater.markDockUpdateShown(app, "8.4.1");
        assertEquals("", AppUpdater.dockUpdateCandidate(app, "8.4.0"));

        AppUpdater.recordDockRelease(app, "8.4.2", "8.4.0");
        assertEquals("8.4.2", AppUpdater.dockUpdateCandidate(app, "8.4.0"));
        AppUpdater.markDockUpdateShown(app, "8.4.2");
        AppUpdater.recordDockRelease(app, "8.4.1", "8.4.0");
        assertEquals("", AppUpdater.dockUpdateCandidate(app, "8.4.0"));
    }

    @Test
    public void installedOrWithdrawnReleaseIsNotOffered() {
        Context app = RuntimeEnvironment.getApplication();
        AppUpdater.recordDockRelease(app, "8.4.0", "8.4.0-beta.1");
        assertEquals("8.4.0", AppUpdater.dockUpdateCandidate(app, "8.4.0-beta.1"));
        assertEquals("", AppUpdater.dockUpdateCandidate(app, "8.4.0"));

        AppUpdater.recordDockRelease(app, null, "8.4.0-beta.1");
        assertEquals("", AppUpdater.dockUpdateCandidate(app, "8.4.0-beta.1"));
    }

    @Test public void dockTracksTransferAcrossPauseAndRequiresExplicitInstall() {
        var host = BottomNavigationInsetsTest.createActivity();
        try {
            NativeMainActivity activity = host.get();
            BottomNavigationInsetsTest.layoutShell(ReflectionHelpers.getField(activity, "shell"));
            LiveDock dock = ReflectionHelpers.getField(activity, "liveDock");
            ZeroChillBottomNavigationView nav = ReflectionHelpers.getField(activity, "bottomNavigation");
            AppUpdater updater = ReflectionHelpers.getField(activity, "appUpdater");
            UpdateCardController controller = ReflectionHelpers.callInstanceMethod(updater, "updateCard");
            int[] installs = {0};
            controller.showDownloading("8.4.0", 0, 1234, -1, () -> fail("cancelled"));
            DockItem unknown = ReflectionHelpers.getField(nav, "currentItem");
            assertEquals(-1, unknown.percent);
            assertFalse(unknown.title.contains("%"));
            controller.showDownloading("8.4.0", 54, 540, 1000, () -> fail("cancelled"));
            DockItem progress = ReflectionHelpers.getField(nav, "currentItem");
            assertEquals(54, progress.percent);
            assertTrue(progress.title.contains("54%"));
            dock.pause();
            controller.showReady("8.4.0", () -> installs[0]++, () -> fail("opened Downloads"));
            dock.resume();
            updater.offerDockUpdate();
            DockItem ready = ReflectionHelpers.getField(nav, "currentItem");
            assertTrue(ready.readyToInstall);
            assertEquals("Install now", ready.action);
            nav.dispatchDockAction(progress, progress.click);
            assertEquals(0, installs[0]);
            nav.dispatchDockAction(ready, ready.click);
            nav.dispatchDockAction(ready, ready.click);
            assertEquals(1, installs[0]);
            assertFalse(controller.resumeTransfer());
        } finally { host.pause().stop().destroy(); }
    }
}
