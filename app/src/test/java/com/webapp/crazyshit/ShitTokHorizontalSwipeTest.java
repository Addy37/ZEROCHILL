package com.webapp.crazyshit;

import android.app.Application;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;

import androidx.viewpager2.widget.ViewPager2;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static com.webapp.crazyshit.ShitTokCategoryStrip.Tab;
import static com.webapp.crazyshit.ShitTokHorizontalSwipe.Intent;
import static com.webapp.crazyshit.ShitTokHorizontalSwipe.Zone;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.getField;
import static org.robolectric.util.ReflectionHelpers.setField;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w400dp-h800dp-xhdpi")
public class ShitTokHorizontalSwipeTest {
    @Test public void startZonesReserveEdgesAndIncludeFormerGalleryZone() {
        assertEquals(Zone.EDGE, ShitTokHorizontalSwipe.zone(23, 400, 24, 20));
        assertEquals(Zone.CATEGORY, ShitTokHorizontalSwipe.zone(24, 400, 24, 20));
        assertEquals(Zone.CATEGORY, ShitTokHorizontalSwipe.zone(299, 400, 24, 20));
        assertEquals(Zone.CATEGORY, ShitTokHorizontalSwipe.zone(300, 400, 24, 20));
        assertEquals(Zone.CATEGORY, ShitTokHorizontalSwipe.zone(379, 400, 24, 20));
        assertEquals(Zone.EDGE, ShitTokHorizontalSwipe.zone(380, 400, 24, 20));
    }

    @Test public void intentAndReleaseAvoidDiagonalActivationAndAllowFlingOrReversal() {
        assertEquals(Intent.VERTICAL, ShitTokHorizontalSwipe.intent(35, -60, 14));
        assertEquals(Intent.UNDECIDED, ShitTokHorizontalSwipe.intent(-38, 35, 14));
        assertEquals(Intent.UNDECIDED, ShitTokHorizontalSwipe.intent(-10, 1, 14));
        assertEquals(Intent.HORIZONTAL, ShitTokHorizontalSwipe.intent(-60, -20, 14));
        assertEquals(.25f, ShitTokHorizontalSwipe.progress(100, 1, 400), 0);
        assertEquals(0f, ShitTokHorizontalSwipe.progress(100, -1, 400), 0);
        assertEquals(1f, ShitTokHorizontalSwipe.progress(-450, -1, 400), 0);
        assertFalse(ShitTokHorizontalSwipe.completes(.27f, 0, 650));
        assertTrue(ShitTokHorizontalSwipe.completes(.28f, 0, 650));
        assertTrue(ShitTokHorizontalSwipe.completes(.15f, 700, 650));
        assertFalse(ShitTokHorizontalSwipe.completes(.07f, 800, 650));
        assertFalse(ShitTokHorizontalSwipe.completes(.40f, -700, 650));
    }

    @Test public void adjacentTabsRespectBoundariesAndRememberedExplore() {
        Tab[] tabs = {Tab.GUYS, Tab.FOLLOWING, Tab.CHAOS};
        assertEquals(Tab.FOLLOWING, ShitTokHorizontalSwipe.destination(tabs, Tab.CHAOS, 1));
        assertEquals(Tab.GUYS, ShitTokHorizontalSwipe.destination(tabs, Tab.FOLLOWING, 1));
        assertEquals(Tab.CHAOS, ShitTokHorizontalSwipe.destination(tabs, Tab.FOLLOWING, -1));
        assertEquals(Tab.FOLLOWING, ShitTokHorizontalSwipe.destination(tabs, Tab.GUYS, -1));
        assertNull(ShitTokHorizontalSwipe.destination(tabs, Tab.GUYS, 1));
        assertNull(ShitTokHorizontalSwipe.destination(tabs, Tab.CHAOS, -1));
    }

    @Test public void videoDragRevealsPreviewAndMovesUnderlineWhileCancelKeepsSelectionAndAudio() {
        try (ShitTokAudioOwnershipTest.Fixture fixture = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(fixture);
            ViewPager2 pager = getField(fixture.feed, "pager");
            float start = video.getWidth() * .60f;
            touch(video, MotionEvent.ACTION_DOWN, 100, start, 320);
            // Crossing the 75% boundary after down must keep category ownership.
            touch(video, MotionEvent.ACTION_MOVE, 200, start + 160, 320);
            assertEquals(160f, pager.getTranslationX(), .1f);
            ImageView incoming = getField(fixture.feed, "categoryPreview");
            assertEquals(View.VISIBLE, incoming.getVisibility());
            assertEquals(160f - pager.getWidth(), incoming.getTranslationX(), .1f);
            ShitTokCategoryStrip strip = getField(fixture.feed, "categoryStrip");
            assertEquals(.20f, (float) getField(strip, "dragProgress"), .001f);
            assertEquals(Tab.CHAOS, Tab.selected(fixture.host.get()));
            assertTrue(fixture.selectedPlayer.readyToPlay);
            touch(video, MotionEvent.ACTION_CANCEL, 250, start + 160, 320);
            assertEquals(0f, pager.getTranslationX(), 0);
            assertEquals(View.INVISIBLE, incoming.getVisibility());
            assertEquals(Tab.CHAOS, Tab.selected(fixture.host.get()));
            assertEquals(12_000L, fixture.selectedPlayer.positionMs);
            assertTrue(fixture.selectedPlayer.readyToPlay);
        }
    }

    @Test public void completedVideoDragSavesPositionAndSilencesOutgoingPlayer() {
        try (ShitTokAudioOwnershipTest.Fixture fixture = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(fixture);
            touch(video, MotionEvent.ACTION_DOWN, 100, 200, 320);
            touch(video, MotionEvent.ACTION_MOVE, 200, 500, 320);
            touch(video, MotionEvent.ACTION_UP, 400, 500, 320);
            assertEquals(Tab.FOLLOWING, Tab.selected(fixture.host.get()));
            ShitTokFeedSessionStore sessions = getField(fixture.feed, "feedSessions");
            assertEquals(12_000L, sessions.get(ShitTokSourceMode.ALL, ContentPreference.ALL).positionMs);
            assertEquals(0f, fixture.selectedPlayer.volume, 0f);
        }
    }

    @Test public void verticalIntentAndUnavailableDirectionNeverCommitToCategory() {
        try (ShitTokAudioOwnershipTest.Fixture fixture = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(fixture);
            touch(video, MotionEvent.ACTION_DOWN, 100, 200, 320);
            touch(video, MotionEvent.ACTION_MOVE, 200, 205, 240);
            touch(video, MotionEvent.ACTION_MOVE, 300, 550, 245);
            touch(video, MotionEvent.ACTION_UP, 400, 550, 245);
            touch(video, MotionEvent.ACTION_DOWN, 100, video.getWidth() * .80f, 320);
            touch(video, MotionEvent.ACTION_MOVE, 200, video.getWidth() * .60f, 320);
            touch(video, MotionEvent.ACTION_UP, 300, 500, 320);
            assertEquals(Tab.CHAOS, Tab.selected(fixture.host.get()));
            assertNull(getField(fixture.feed, "categoryDragTarget"));
        }
    }

    @Test public void slowRightSideSwipeAtLastCategoryNeverOpensGallery() {
        try (ShitTokAudioOwnershipTest.Fixture fixture = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(fixture);
            setField(fixture.selected, "creatorIdentity", new NativeContentItem(
                    NativeContentItem.KIND_CREATOR, "Fixture", "https://example.invalid/creator",
                    "", "", "", ""));
            ViewPager2 pager = getField(fixture.feed, "pager");
            float start = video.getWidth() * .8f;
            touch(video, MotionEvent.ACTION_DOWN, 100, start, 320);
            for (int i = 1; i <= 20; i++) {
                touch(video, MotionEvent.ACTION_MOVE, 100 + i * 50, start - i * 10, 320);
                assertFalse(getField(fixture.selected, "creatorSwipeTracking"));
                assertTrue(pager.isUserInputEnabled());
                assertNull(getField(fixture.feed, "creatorSwipeSourceSnapshot"));
                assertNull(getField(fixture.feed, "categoryDragTarget"));
            }
            touch(video, MotionEvent.ACTION_UP, 1200, start - 200, 320);
            assertEquals(Tab.CHAOS, Tab.selected(fixture.host.get()));
            assertTrue(fixture.selectedPlayer.readyToPlay);
            assertNull(org.robolectric.Shadows.shadowOf(fixture.host.get()).getNextStartedActivity());
        }
    }

    @Test public void formerGalleryZoneOwnsNormalCategoryDragAndCancelsCleanly() {
        try (ShitTokAudioOwnershipTest.Fixture fixture = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(fixture);
            ViewPager2 pager = getField(fixture.feed, "pager");
            float start = video.getWidth() * .80f;
            touch(video, MotionEvent.ACTION_DOWN, 100, start, 320);
            touch(video, MotionEvent.ACTION_MOVE, 200, start + 100, 320);
            assertEquals(100f, pager.getTranslationX(), .1f);
            assertEquals(Tab.FOLLOWING, getField(fixture.feed, "categoryDragTarget"));
            assertFalse((boolean) getField(fixture.selected, "creatorSwipeTracking"));
            assertNull(getField(fixture.feed, "creatorSwipeSourceSnapshot"));
            touch(video, MotionEvent.ACTION_CANCEL, 250, start + 100, 320);
            assertEquals(0f, pager.getTranslationX(), .1f);
            assertTrue(pager.isUserInputEnabled());
            assertEquals(Tab.CHAOS, Tab.selected(fixture.host.get()));
        }
    }

    @Test public void reversalTracksFirstPixelAcrossOriginWithoutSecondSlop() {
        try (ShitTokAudioOwnershipTest.Fixture fixture = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(fixture);
            Tab.select(fixture.host.get(), Tab.FOLLOWING);
            setField(fixture.feed, "queuePreference", ContentPreference.FOLLOWING);
            ViewPager2 pager = getField(fixture.feed, "pager");
            touch(video, MotionEvent.ACTION_DOWN, 100, 400, 320);
            touch(video, MotionEvent.ACTION_MOVE, 150, 250, 320);
            ImageView leftward = getField(fixture.feed, "categoryPreview");
            assertEquals(-150f, pager.getTranslationX(), .1f);
            touch(video, MotionEvent.ACTION_MOVE, 200, 401, 320);
            assertEquals(1f, pager.getTranslationX(), .1f);
            assertEquals(Tab.LADIES, getField(fixture.feed, "categoryDragTarget"));
            assertEquals(View.INVISIBLE, leftward.getVisibility());
            touch(video, MotionEvent.ACTION_MOVE, 230, 395, 320);
            assertSame(leftward, getField(fixture.feed, "categoryPreview"));
            assertEquals(-5f, pager.getTranslationX(), .1f);
            touch(video, MotionEvent.ACTION_CANCEL, 260, 395, 320);
            assertEquals(Tab.FOLLOWING, Tab.selected(fixture.host.get()));
            assertTrue(pager.isUserInputEnabled());
        }
    }

    @Test public void canSwipeBackFromUnresolvedDestinationWithoutWaitingForPlayer() {
        try (ShitTokAudioOwnershipTest.Fixture fixture = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(fixture);
            touch(video, MotionEvent.ACTION_DOWN, 100, 200, 320);
            touch(video, MotionEvent.ACTION_MOVE, 200, 500, 320);
            touch(video, MotionEvent.ACTION_UP, 400, 500, 320);
            assertTrue((boolean) getField(fixture.feed, "pendingCategoryActivation"));
            fixture.feed.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
            fixture.feed.layout(0, 0, 800, 1600);
            touch(fixture.feed, MotionEvent.ACTION_DOWN, 500, 600, 320);
            touch(fixture.feed, MotionEvent.ACTION_MOVE, 540, 300, 320);
            ViewPager2 pager = getField(fixture.feed, "pager");
            assertEquals(-300f, pager.getTranslationX(), .1f);
            touch(fixture.feed, MotionEvent.ACTION_UP, 620, 300, 320);
            assertEquals(Tab.CHAOS, Tab.selected(fixture.host.get()));
            ShitTokFeedSessionStore sessions = getField(fixture.feed, "feedSessions");
            assertEquals(12_000L, sessions.get(ShitTokSourceMode.ALL, ContentPreference.ALL).positionMs);
            assertEquals(0f, fixture.selectedPlayer.volume, 0);
        }
    }

    private View prepare(ShitTokAudioOwnershipTest.Fixture fixture) {

        ContentPreference.prefs(fixture.host.get()).edit().putBoolean("immersive_motion_enabled", false).apply();
        Tab.select(fixture.host.get(), Tab.CHAOS);
        fixture.feed.bindCategoryStrip(new ShitTokCategoryStrip(fixture.host.get()));
        setField(fixture.feed, "queuePreference", ContentPreference.ALL);
        fixture.selectedPlayer.readyToPlay = true;
        return getField(fixture.selected, "playerView");
    }

    private void touch(View view, int action, long time, float x, float y) {
        MotionEvent event = MotionEvent.obtain(100, time, action, x, y, 0);
        try {
            view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }
}
