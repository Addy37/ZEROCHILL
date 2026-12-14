package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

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
}
