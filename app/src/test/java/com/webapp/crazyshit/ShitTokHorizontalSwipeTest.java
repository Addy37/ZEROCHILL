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

    private NativeContentItem creator(String name) {
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, name,
                "https://example.invalid/" + name, "", "", "", "");
    }

    @Test public void creatorPullTracksOnlyFeedbackUntilReleaseAndHandsOffOnce() {
        try (ShitTokAudioOwnershipTest.Fixture f = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(f);
            setField(f.selected, "creatorIdentity", creator("Nova"));
            ViewPager2 pager = getField(f.feed, "pager");
            float start = video.getWidth() * .8f;
            touch(video, MotionEvent.ACTION_DOWN, 100, start, 320);
            for (int i = 1; i <= 20; i++) {
                touch(video, MotionEvent.ACTION_MOVE, 100 + i * 30, start - i * 10, 320);
                assertNull(getField(f.feed, "creatorSwipeSourceSnapshot"));
                assertNull(getField(f.feed, "creatorSwipePreview"));
                assertNull(getField(f.feed, "categoryDragTarget"));
                assertEquals(0, pager.getTranslationX(), 0);
                assertTrue(f.selectedPlayer.readyToPlay);
            }
            assertFalse(pager.isUserInputEnabled());
            View hint = getField(f.selected, "galleryPull");
            assertTrue(hint.isSelected());
            touch(video, MotionEvent.ACTION_UP, 800, start - 200, 320);
            assertEquals(View.INVISIBLE, hint.getVisibility());
            assertEquals(Tab.CHAOS, Tab.selected(f.host.get()));
            assertTrue(getField(f.feed, "creatorGalleryHandoff"));
            assertFalse(f.selectedPlayer.readyToPlay);
            var host = org.robolectric.Shadows.shadowOf(f.host.get());
            assertEquals(NativeFeedBrowserActivity.class.getName(),
                    host.getNextStartedActivity().getComponent().getClassName());
            assertNull(host.getNextStartedActivity());
        }
    }

    @Test public void shortPullReverseCancelAndStaleCreatorKeepPlaybackAndUnlockPager() {
        for (String reason : new String[]{"short", "reverse", "cancel", "replaced", "background"}) {
            try (ShitTokAudioOwnershipTest.Fixture f = new ShitTokAudioOwnershipTest.Fixture()) {
                View video = prepare(f);
                setField(f.selected, "creatorIdentity", creator("Nova"));
                ViewPager2 pager = getField(f.feed, "pager");
                float start = video.getWidth() * .82f;
                touch(video, MotionEvent.ACTION_DOWN, 100, start, 320);
                touch(video, MotionEvent.ACTION_MOVE, 200, start - (reason.equals("short") ? 60 : 240), 320);
                assertTrue(getField(f.selected, "creatorSwipeTracking"));
                if (reason.equals("replaced")) setField(f.selected, "creatorIdentity", creator("Other"));
                if (reason.equals("background")) f.feed.onHostPause();
                touch(video, reason.equals("cancel") ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_UP,
                        300, start - (reason.equals("short") || reason.equals("reverse") ? 60 : 240), 320);
                assertFalse(getField(f.selected, "creatorSwipeTracking"));
                assertNull(getField(f.feed, "creatorSwipeSourceSnapshot"));
                assertNull(org.robolectric.Shadows.shadowOf(f.host.get()).getNextStartedActivity());
                if (!reason.equals("background")) {
                    assertTrue(f.selectedPlayer.readyToPlay);
                    assertTrue(pager.isUserInputEnabled());
                }
            }
        }
    }

    @Test public void eligibleCreatorStillAllowsCentralLeftSwipeAndBothSystemEdges() {
        try (ShitTokAudioOwnershipTest.Fixture f = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(f);
            setField(f.selected, "creatorIdentity", creator("Nova"));
            Tab.select(f.host.get(), Tab.FOLLOWING);
            setField(f.feed, "queuePreference", ContentPreference.FOLLOWING);
            for (float start : new float[]{1, video.getWidth() - 1, video.getWidth() * .55f}) {
                touch(video, MotionEvent.ACTION_DOWN, 100, start, 320);
                touch(video, MotionEvent.ACTION_MOVE, 200, start - 200, 320);
                assertFalse(getField(f.selected, "creatorSwipeTracking"));
                assertEquals(start == video.getWidth() * .55f ? Tab.CHAOS : null, getField(f.feed, "categoryDragTarget"));
                touch(video, MotionEvent.ACTION_CANCEL, 300, start - 200, 320);
            }
        }
    }

    @Test public void rightwardDragSwitchesCategoryEvenOnCreatorClip() {
        try (ShitTokAudioOwnershipTest.Fixture fixture = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(fixture);
            ViewPager2 pager = getField(fixture.feed, "pager");
            setField(fixture.selected, "creatorIdentity", creator("Nova"));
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

    @Test public void regrabKeepsLiveOffsetAndCanReverseACommittingSlide() {
        try (ShitTokAudioOwnershipTest.Fixture f = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(f);
            ViewPager2 pager = getField(f.feed, "pager");
            ContentPreference.prefs(f.host.get()).edit().putBoolean("immersive_motion_enabled", true).apply();
            touch(video, MotionEvent.ACTION_DOWN, 100, 200, 320);
            touch(video, MotionEvent.ACTION_MOVE, 200, 550, 320);
            touch(video, MotionEvent.ACTION_UP, 250, 550, 320);
            assertNotNull(getField(f.feed, "categoryDragSettle"));
            float offset = pager.getTranslationX();
            assertTrue(offset > 0 && offset < 800);
            touch(f.feed, MotionEvent.ACTION_DOWN, 270, 600, 320);
            assertNull(getField(f.feed, "categoryDragSettle"));
            assertEquals(offset, pager.getTranslationX(), .1f);
            touch(f.feed, MotionEvent.ACTION_MOVE, 300, 580, 320);
            assertEquals(offset - 20, pager.getTranslationX(), .1f);
            touch(f.feed, MotionEvent.ACTION_MOVE, 350, 600 - offset, 320);
            touch(f.feed, MotionEvent.ACTION_UP, 400, 600 - offset, 320);
            assertEquals(Tab.CHAOS, Tab.selected(f.host.get()));
            assertNull(getField(f.feed, "categoryDragTarget"));
            assertEquals(0, pager.getTranslationX(), .1f);
            assertTrue(pager.isUserInputEnabled());
            assertTrue(f.selectedPlayer.readyToPlay);
        }
    }

    @Test public void pendingFeedCanCrossAllThreeSlotsAndCancelAtSystemEdge() {
        try (ShitTokAudioOwnershipTest.Fixture f = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(f);
            ViewPager2 pager = getField(f.feed, "pager");
            touch(video, MotionEvent.ACTION_DOWN, 100, 200, 320);
            touch(video, MotionEvent.ACTION_MOVE, 150, 550, 320);
            touch(video, MotionEvent.ACTION_UP, 180, 550, 320);
            ShitTokCategoryPage cover = getField(f.feed, "categoryCover");
            touch(f.feed, MotionEvent.ACTION_DOWN, 200, 1, 320);
            touch(f.feed, MotionEvent.ACTION_MOVE, 230, 500, 320);
            touch(f.feed, MotionEvent.ACTION_CANCEL, 250, 500, 320);
            assertEquals(0, pager.getTranslationX(), 0);
            assertSame(cover, getField(f.feed, "categoryCover"));
            touch(f.feed, MotionEvent.ACTION_DOWN, 280, 200, 320);
            touch(f.feed, MotionEvent.ACTION_MOVE, 300, 330, 320);
            assertEquals(130, cover.getTranslationX(), .1f);
            touch(f.feed, MotionEvent.ACTION_CANCEL, 320, 330, 320);
            assertSame(cover, getField(f.feed, "categoryCover"));
            assertEquals(0, cover.getTranslationX(), 0);
            int children = f.feed.getChildCount();
            for (int i = 0; i < 12; i++) {
                boolean right = i % 4 == 0 || i % 4 == 3;
                float start = right ? 200 : 600, end = 800 - start;
                long now = 400 + i * 100L;
                touch(f.feed, MotionEvent.ACTION_DOWN, now, start, 320);
                touch(f.feed, MotionEvent.ACTION_MOVE, now + 25, end, 320);
                touch(f.feed, MotionEvent.ACTION_UP, now + 50, end, 320);
                Tab selected = i % 4 == 0 ? Tab.LADIES : i % 4 == 2 ? Tab.CHAOS : Tab.FOLLOWING;
                assertEquals(selected, Tab.selected(f.host.get()));
                ShitTokCategoryPage page = getField(f.feed, "categoryCover");
                assertEquals(selected, page.tab());
                assertEquals(0, page.getTranslationX(), 0);
                assertEquals(children, f.feed.getChildCount());
                assertFalse(pager.isUserInputEnabled());
                assertEquals(0, f.selectedPlayer.volume, 0);
            }
        }
    }

    @Test public void fiveHundredReversalsRetainTwoPagesAndExplicitPause() {
        try (ShitTokAudioOwnershipTest.Fixture f = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(f);
            Tab.select(f.host.get(), Tab.FOLLOWING);
            setField(f.feed, "queuePreference", ContentPreference.FOLLOWING);
            ShitTokPlaybackOwner owner = getField(f.feed, "playbackOwner");
            NativeContentItem item = getField(f.selected, "item");
            owner.setUserPaused(item.url, true);
            ViewPager2 pager = getField(f.feed, "pager");
            int children = f.feed.getChildCount();
            ShitTokCategoryPage[] pages = getField(f.feed, "categoryPages");
            touch(video, MotionEvent.ACTION_DOWN, 100, 400, 320);
            for (int i = 0; i < 500; i++) {
                int dx = (i % 2 == 0 ? 1 : -1) * (60 + i % 280);
                touch(video, MotionEvent.ACTION_MOVE, 120 + i * 10L, 400 + dx, 320);
                ShitTokCategoryPage page = getField(f.feed, "categoryPreview");
                assertSame(pages[dx > 0 ? 0 : 2], page);
                assertEquals(dx, pager.getTranslationX(), .1f);
                assertEquals(dx - Math.signum(dx) * 800, page.getTranslationX(), .1f);
                assertEquals(children, f.feed.getChildCount());
            }
            f.feed.onConfigurationChanged();
            assertEquals(0, pager.getTranslationX(), 0);
            assertTrue(owner.isUserPaused(item.url));
            assertTrue(pager.isUserInputEnabled());
            assertEquals(Tab.FOLLOWING, Tab.selected(f.host.get()));
        }
    }

    @Test public void backgroundDuringDragDoesNotCommitOrLeaveAVisiblePage() {
        try (ShitTokAudioOwnershipTest.Fixture f = new ShitTokAudioOwnershipTest.Fixture()) {
            View video = prepare(f);
            touch(video, MotionEvent.ACTION_DOWN, 100, 200, 320);
            touch(video, MotionEvent.ACTION_MOVE, 200, 600, 320);
            f.feed.onHostPause();
            touch(video, MotionEvent.ACTION_UP, 300, 600, 320);
            assertEquals(Tab.CHAOS, Tab.selected(f.host.get()));
            assertNull(getField(f.feed, "categoryDragTarget"));
            ViewPager2 pager = getField(f.feed, "pager");
            assertEquals(0, pager.getTranslationX(), 0);
            ShitTokCategoryPage[] pages = getField(f.feed, "categoryPages");
            for (View page : pages) assertEquals(View.INVISIBLE, page.getVisibility());
            assertEquals(0, f.selectedPlayer.volume, 0);
        }
    }

    @Test public void settlingPreservesReleaseSpeedWithoutOvershoot() {
        for (float slope : new float[]{-2f, 0f, .5f, 1f, 2.7f, 7f}) {
            float last = ShitTokHorizontalSwipe.settleFraction(0f, slope);
            assertEquals(0f, last, 0);
            for (int i = 1; i <= 120; i++) {
                float position = ShitTokHorizontalSwipe.settleFraction(i / 120f, slope);
                assertTrue(position >= last && position <= 1f);
                last = position;
            }
            assertEquals(1f, last, 0);
        }
        assertEquals(1.5f, ShitTokHorizontalSwipe.settleFraction(.001f, 1.5f) / .001f, .005f);
    }

    @Test public void actualFeedDispatchKeepsRawTrackingAndReturnsVerticalInputOnCancel() {
        try (ShitTokAudioOwnershipTest.Fixture f = new ShitTokAudioOwnershipTest.Fixture()) {
            prepare(f);
            ViewPager2 pager = getField(f.feed, "pager");
            f.feed.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
            f.feed.layout(0, 0, 800, 1600);
            touch(f.feed, MotionEvent.ACTION_DOWN, 100, 280, 550);
            int slop = getField(f.selected, "horizontalSlop");
            touch(f.feed, MotionEvent.ACTION_MOVE, 110, 280 + slop, 550);
            assertEquals(0f, pager.getTranslationX(), 0f);
            for (int i = 1; i <= 12; i++) {
                int dx = slop + 1 + (i - 1) * 32;
                touch(f.feed, MotionEvent.ACTION_MOVE, 100 + i * 20, 280 + dx, 550);
                assertEquals(dx, pager.getTranslationX(), .1f);
                assertFalse(pager.isUserInputEnabled());
            }
            touch(f.feed, MotionEvent.ACTION_CANCEL, 350, 664, 550);
            assertEquals(0, pager.getTranslationX(), 0);
            assertTrue(pager.isUserInputEnabled());
            touch(f.feed, MotionEvent.ACTION_DOWN, 400, 320, 650);
            touch(f.feed, MotionEvent.ACTION_MOVE, 430, 320, 550);
            assertEquals(ViewPager2.SCROLL_STATE_DRAGGING, pager.getScrollState());
            assertNull(getField(f.feed, "categoryDragTarget"));
            touch(f.feed, MotionEvent.ACTION_CANCEL, 450, 320, 550);
        }
    }

    @Test public void pageIdentityChangeClearsIneligibleFrameAndPreservesFit() {
        try (ShitTokAudioOwnershipTest.Fixture f = new ShitTokAudioOwnershipTest.Fixture()) {
            ShitTokCategoryPage page = new ShitTokCategoryPage(f.host.get());
            android.graphics.Bitmap frame = android.graphics.Bitmap.createBitmap(
                    100, 200, android.graphics.Bitmap.Config.ARGB_8888);
            page.bind(Tab.LADIES, "first", frame, null, false, 84);
            assertEquals(0, page.getPaddingBottom());
            assertSame(frame, page.frame());
            page.bind(Tab.GUYS, "second", null, null, true, 84);
            assertNull(page.getDrawable());
            assertNull(page.frame());
            assertFalse(page.matches("first"));
            assertEquals(84, page.getPaddingBottom());
            assertEquals(ImageView.ScaleType.FIT_CENTER, page.getScaleType());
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
