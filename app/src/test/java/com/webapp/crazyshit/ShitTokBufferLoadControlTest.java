package com.webapp.crazyshit;

import android.app.Application;
import android.os.SystemClock;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Timeline;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.SinglePeriodTimeline;
import java.time.Duration;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class ShitTokBufferLoadControlTest {
    private LoadControl.Parameters sample(String id, long bufferedUs, boolean rebuffering) {
        Timeline timeline = new SinglePeriodTimeline(60_000_000L, true, false, false,
                null, new MediaItem.Builder().setMediaId(id).setUri("https://fixture.invalid/video.mp4").build());
        return new LoadControl.Parameters(PlayerId.UNSET, timeline,
                new MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0)), 0L, bufferedUs,
                1f, true, rebuffering, C.TIME_UNSET, C.TIME_UNSET);
    }
    @Test public void selectedLoadingKeepsPriorityWhileNeighborLoadingStopsAndReturns() {
        try (ShitTokPlayerPoolTest.Harness h = new ShitTokPlayerPoolTest.Harness()) {
            LoadControl control = ReflectionHelpers.getField(h.owner, "control");
            control.onPrepared(PlayerId.UNSET);
            ReflectionHelpers.setField(control, "currentId", "current");
            ReflectionHelpers.setField(control, "currentNeedsBuffer", false);
            ReflectionHelpers.setField(control, "starving", true);
            assertTrue(control.shouldContinueLoading(sample("current", 0, true)));
            assertFalse(control.shouldContinueLoading(sample("neighbor", 0, false)));
            ReflectionHelpers.setField(control, "starving", false);
            assertTrue(control.shouldContinueLoading(sample("neighbor", 0, false)));
            control.onReleased(PlayerId.UNSET);
        }
    }
    @Test public void continuityLoadingHasShortCapAndCannotCompeteWithBufferingCurrent() {
        try (ShitTokPlayerPoolTest.Harness h = new ShitTokPlayerPoolTest.Harness()) {
            LoadControl control = ReflectionHelpers.getField(h.owner, "control");
            control.onPrepared(PlayerId.UNSET);
            ReflectionHelpers.setField(control, "currentId", "current");
            ReflectionHelpers.setField(control, "continuityId", "next");
            ReflectionHelpers.setField(control, "starving", true);
            ReflectionHelpers.setField(control, "currentNeedsBuffer", true);
            assertTrue(control.shouldContinueLoading(sample("current", 0, true)));
            assertFalse(control.shouldContinueLoading(sample("next", 0, false)));
            ReflectionHelpers.setField(control, "currentNeedsBuffer", false);
            assertTrue(control.shouldContinueLoading(sample("next", 0, false)));
            assertFalse(control.shouldContinueLoading(sample("next", 750_000L, false)));
            assertFalse(control.shouldContinueLoading(sample("previous", 0, false)));
            ReflectionHelpers.setField(control, "networkPaused", true);
            assertFalse(control.shouldContinueLoading(sample("next", 0, false)));
            control.onReleased(PlayerId.UNSET);
        }
    }
    @Test public void healthySwipeRetainsOnlyThePredictedExistingLoadAndExpires() {
        try (ShitTokPlayerPoolTest.Harness h = new ShitTokPlayerPoolTest.Harness()) {
            h.select(1);
            h.prepare(1);
            h.prepare(2);
            h.prepare(0);
            h.attach(1);
            h.engine(1).bufferedMs = 5_000;
            for (androidx.media3.common.Player.Listener listener : h.engine(1).listeners)
                listener.onRenderedFirstFrame();
            String previous = ShitTokPlayerPoolTest.id(0), current = ShitTokPlayerPoolTest.id(1);
            String next = ShitTokPlayerPoolTest.id(2);
            LoadControl control = ReflectionHelpers.getField(h.owner, "control");
            control.onPrepared(PlayerId.UNSET);

            h.owner.beginSwipePreparation(true);
            h.owner.permission(false, true);
            assertFalse(control.shouldContinueLoading(sample(next, 0, false)));
            h.owner.preferSwipeSource(next);
            assertTrue(control.shouldContinueLoading(sample(next, 0, false)));
            assertFalse(control.shouldContinueLoading(sample(next, 1_500_000, false)));
            assertFalse(control.shouldContinueLoading(sample(previous, 0, false)));
            h.owner.preferSwipeSource(previous);
            assertFalse(control.shouldContinueLoading(sample(next, 0, false)));
            assertTrue(control.shouldContinueLoading(sample(previous, 0, false)));
            assertFalse(control.shouldContinueLoading(sample(current, 0, false)));
            assertEquals(0, h.audible());
            assertEquals(3, h.engines.size());
            assertEquals(3, h.engines.stream().mapToInt(e -> e.prepares).sum());
            ShadowSystemClock.advanceBy(Duration.ofMillis(751));
            assertFalse(control.shouldContinueLoading(sample(previous, 0, false)));
            h.owner.endSwipePreparation();
            h.owner.permission(true, false);
            assertEquals(1, h.audible());

            ReflectionHelpers.callInstanceMethod(h.owner, "updateResourcePressure",
                    ReflectionHelpers.ClassParameter.from(boolean.class, true));
            assertTrue(control.shouldContinueLoading(sample(current, 0, false)));
            assertFalse(control.shouldContinueLoading(sample(previous, 0, false)));
            ReflectionHelpers.callInstanceMethod(h.owner, "updateResourcePressure",
                    ReflectionHelpers.ClassParameter.from(boolean.class, false));
            assertFalse(control.shouldContinueLoading(sample(previous, 0, false)));
            ReflectionHelpers.callInstanceMethod(h.owner, "updateResourcePressure",
                    ReflectionHelpers.ClassParameter.from(boolean.class, false));
            assertTrue(control.shouldContinueLoading(sample(previous, 0, false)));
            control.onReleased(PlayerId.UNSET);
        }
    }

    @Test public void lowHeapReleasesOnlySpeculativeSamplesAndPreservesExplicitPause() {
        try (ShitTokPlayerPoolTest.Harness h = new ShitTokPlayerPoolTest.Harness()) {
            long mib = 1024L * 1024;
            assertTrue(ReflectionHelpers.callInstanceMethod(h.owner, "heapUnderPressure",
                    ReflectionHelpers.ClassParameter.from(long.class, 128 * mib),
                    ReflectionHelpers.ClassParameter.from(long.class, 8 * mib)));
            assertFalse(ReflectionHelpers.callInstanceMethod(h.owner, "heapUnderPressure",
                    ReflectionHelpers.ClassParameter.from(long.class, 512 * mib),
                    ReflectionHelpers.ClassParameter.from(long.class, 32 * mib)));
            h.select(1);
            h.prepare(1);
            h.attach(1);
            String selected = ShitTokPlayerPoolTest.id(1);
            Object player = h.owner.player(selected);
            h.owner.setUserPaused(selected, true);
            ReflectionHelpers.setField(h.owner, "standbyMedia", MediaItem.fromUri("https://example.invalid/sample"));
            ReflectionHelpers.setField(h.owner, "standbyPositionMs", 1_000L);
            ReflectionHelpers.callInstanceMethod(h.owner, "updateResourcePressure",
                    ReflectionHelpers.ClassParameter.from(boolean.class, true));
            assertNull(ReflectionHelpers.getField(h.owner, "standbyMedia"));
            assertEquals(0L, (long) ReflectionHelpers.getField(h.owner, "standbyPositionMs"));
            assertSame(player, h.owner.player(selected));
            assertTrue(h.owner.isUserPaused(selected));
            assertEquals(0, h.audible());
        }
    }

    @Test public void realMedia3ResumeHookKeepsStartupFastAndBoundsRecoveryWait() {
        try (ShitTokPlayerPoolTest.Harness h = new ShitTokPlayerPoolTest.Harness()) {
            LoadControl control = ReflectionHelpers.getField(h.owner, "control");
            control.onPrepared(PlayerId.UNSET);
            ReflectionHelpers.setField(control, "currentId", "current");
            ReflectionHelpers.setField(control, "recoveryTargetUs", 5_000_000L);
            ReflectionHelpers.setField(control, "recoveryDeadlineMs", SystemClock.elapsedRealtime() + 12_000L);
            assertTrue(control.shouldStartPlayback(sample("current", 1_500_000L, false)));
            assertFalse(control.shouldStartPlayback(sample("current", 3_000_000L, true)));
            assertTrue(control.shouldStartPlayback(sample("current", 5_000_000L, true)));
            assertTrue(control.shouldStartPlayback(sample("neighbor", 3_000_000L, true)));
            ShadowSystemClock.advanceBy(Duration.ofSeconds(13));
            assertTrue(control.shouldStartPlayback(sample("current", 3_000_000L, true)));
            assertFalse(control.shouldStartPlayback(sample("current", 10_000L, true)));
            control.onReleased(PlayerId.UNSET);
        }
    }
}
