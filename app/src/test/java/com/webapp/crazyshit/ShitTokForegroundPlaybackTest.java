package com.webapp.crazyshit;

import android.app.Application;
import android.os.SystemClock;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import androidx.media3.common.Player;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.util.ReflectionHelpers;
import java.time.Duration;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class ShitTokForegroundPlaybackTest {
    @Test public void mutedFirstFrameAndBufferingYieldAtSmartCacheBoundary() {
        Application app = RuntimeEnvironment.getApplication();
        ConnectivityManager connectivity = app.getSystemService(ConnectivityManager.class);
        NetworkCapabilities wifi = ShadowNetworkCapabilities.newInstance();
        shadowOf(wifi).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        shadowOf(wifi).addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
        shadowOf(connectivity).setNetworkCapabilities(connectivity.getActiveNetwork(), wifi);
        SmartCachePolicy.set(app, SmartCachePolicy.PROTECT_BATTERY, false);
        assertEquals("", GalleryIndexWorker.deviceBlocker(app));

        String clip = ShitTokPlayerPoolTest.id(1);
        try (ShitTokPlayerPoolTest.Harness h = new ShitTokPlayerPoolTest.Harness()) {
            h.owner.setForegroundActive(true);
            h.owner.permission(true, true);
            h.select(1);
            h.prepare(1);
            h.attach(1);
            assertEquals(0f, h.engine(1).volume, 0f);
            assertTrue(GalleryIndexWorker.creatorLimit(RuntimeEnvironment.getApplication()) <= 2);
            assertEquals("Foreground video is preparing", workerBlocker());
            for (Player.Listener listener : h.engine(1).listeners) listener.onRenderedFirstFrame();
            assertTrue(ShitTokForegroundPlayback.shouldYield(SystemClock.elapsedRealtime()));
            ShadowSystemClock.advanceBy(Duration.ofMillis(1_501));
            assertFalse(ShitTokForegroundPlayback.shouldYield(SystemClock.elapsedRealtime()));
            assertTrue(ShitTokForegroundPlayback.isActive());
            ShitTokContinuityTest.state(h.engine(1), Player.STATE_BUFFERING);
            assertEquals("Foreground video is preparing", workerBlocker());
            SmartCachePolicy.set(app, SmartCachePolicy.PAUSED, true);
            assertEquals("Preparation paused", workerBlocker());
            SmartCachePolicy.set(app, SmartCachePolicy.PAUSED, false);
            h.owner.setUserPaused(clip, true);
            assertFalse(ShitTokForegroundPlayback.isActive());
            h.owner.setUserPaused(clip, false);
            assertTrue(ShitTokForegroundPlayback.isActive());
            h.owner.setForegroundActive(false);
            assertFalse(ShitTokForegroundPlayback.isActive());
        }
    }

    private static String workerBlocker() {
        return ReflectionHelpers.callStaticMethod(GalleryIndexWorker.class, "blocked",
                from(android.content.Context.class, RuntimeEnvironment.getApplication()), from(String.class, "fixture"));
    }

    @Test public void repeatedScrollDoesNotExtendHoldAndOldOwnerCannotClearNewOwner() {
        ShitTokForegroundPlayback first = new ShitTokForegroundPlayback();
        ShitTokForegroundPlayback second = new ShitTokForegroundPlayback();
        try {
            first.update(ShitTokForegroundPlayback.State.WAITING, 100);
            first.update(ShitTokForegroundPlayback.State.ACTIVE, 200);
            first.update(ShitTokForegroundPlayback.State.WAITING, 1_000);
            first.update(ShitTokForegroundPlayback.State.WAITING, 4_999);
            assertTrue(ShitTokForegroundPlayback.shouldYield(5_099));
            assertFalse(ShitTokForegroundPlayback.shouldYield(5_100));
            second.update(ShitTokForegroundPlayback.State.WAITING, 5_200);
            first.update(ShitTokForegroundPlayback.State.INACTIVE, 5_300);
            assertTrue(ShitTokForegroundPlayback.isActive());
            assertTrue(ShitTokForegroundPlayback.shouldYield(5_300));
        } finally {
            first.update(ShitTokForegroundPlayback.State.INACTIVE, 10_300);
            second.update(ShitTokForegroundPlayback.State.INACTIVE, 10_300);
        }
    }
}
