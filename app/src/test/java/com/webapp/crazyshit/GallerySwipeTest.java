package com.webapp.crazyshit;

import android.app.Application;
import android.content.Intent;
import android.view.MotionEvent;
import android.view.View;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.viewpager2.widget.ViewPager2;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class GallerySwipeTest {
    @Test public void promotedNeighborRunsBeforeBacklogWithoutASecondLookup() throws Exception {
        GalleryMediaQueue pool = new GalleryMediaQueue();
        CountDownLatch occupied = new CountDownLatch(2);
        CountDownLatch unblock = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        try {
            for (int i = 0; i < 2; i++) pool.execute(() -> {
                occupied.countDown();
                try { unblock.await(4, TimeUnit.SECONDS); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
            assertTrue(occupied.await(2, TimeUnit.SECONDS));
            GalleryMediaQueue.resolve(pool, "far", true, () -> {});
            Runnable far = pool.getQueue().peek();
            GalleryMediaQueue.resolve(pool, "reverse", true, () -> { calls.incrementAndGet(); done.countDown(); });
            GalleryMediaQueue.promote(pool, "reverse");
            GalleryMediaQueue.promote(pool, "reverse");
            assertEquals(2, pool.getQueue().size());
            assertNotSame(far, pool.getQueue().peek());
            unblock.countDown();
            assertTrue(done.await(2, TimeUnit.SECONDS));
            pool.shutdown();
            assertTrue(pool.awaitTermination(2, TimeUnit.SECONDS));
            assertEquals(1, calls.get());
        } finally { unblock.countDown(); pool.shutdownNow(); }
    }

    private static NativeContentItem item(String id, boolean video) {
        return new NativeContentItem(video ? NativeContentItem.KIND_MEDIA : NativeContentItem.KIND_IMAGE,
                "Gallery fixture", "https://fixture.invalid/" + id, "", "", "", "");
    }

    @Test public void switchingMediaRetainsOneEngineAndIsolatesPlaybackAndLateFrames() {
        String creator = "Fixture";
        String key = CreatorGallerySpec.sessionKey(creator, "", creator, null, null, null);
        String session = BunkrGallerySessionStore.createCreator(creator, "", key);
        NativeContentItem first = item("a", true), second = item("b", true), photo = item("c", false);
        BunkrGallerySessionStore.replace(session, List.of(first, second, photo), 1, true);
        // Synthetic media locations. Never warm remote media or depend on a running decoder.
        BunkrGallerySessionStore.setResolvedVideo(session, first.url, "asset:///a.mpd", first.url);
        BunkrGallerySessionStore.setResolvedVideo(session, second.url, "asset:///b.mpd", second.url);
        BunkrGallerySessionStore.setResolvedUrl(session, photo.url, "asset:///c.jpg");
        Intent launch = new Intent(RuntimeEnvironment.getApplication(), BunkrGalleryActivity.class)
                .putExtra(BunkrGalleryActivity.EXTRA_CREATOR_QUERY, creator)
                .putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, session)
                .putExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL, first.url);
        try (var controller = Robolectric.buildActivity(BunkrGalleryActivity.class, launch).create().start().resume()) {
            BunkrGalleryActivity activity = controller.get();
            ViewPager2 pager = ReflectionHelpers.getField(activity, "pager");
            BunkrGalleryPagerAdapter adapter = ReflectionHelpers.getField(activity, "adapter");
            assertNotNull(pager);
            ReflectionHelpers.callInstanceMethod(activity, "maybeAutoplayInitialSelection",
                    ReflectionHelpers.ClassParameter.from(int.class, 0));
            ExoPlayer engine = ReflectionHelpers.getField(activity, "player");
            Player.Listener stale = ReflectionHelpers.getField(activity, "videoListener");
            assertNotNull(engine);
            engine.seekTo(12400L);
            engine.pause();
            pager.setCurrentItem(1, false);
            assertSame(engine, ReflectionHelpers.getField(activity, "player"));
            assertTrue(engine.getPlayWhenReady());
            assertEquals("asset:///b.mpd", engine.getCurrentMediaItem().localConfiguration.uri.toString());
            ZeroChillDiagnostics.initialize(activity);
            ZeroChillDiagnostics.setDetailed(activity, true);
            stale.onRenderedFirstFrame();
            assertFalse((Boolean) ReflectionHelpers.getField(adapter, "activeVideoFrameRendered"));
            assertFalse(ZeroChillDiagnostics.report().contains("GALLERY_FIRST_FRAME_MS"));
            Player.Listener current = ReflectionHelpers.getField(activity, "videoListener");
            current.onRenderedFirstFrame();
            String events = ZeroChillDiagnostics.report(ZeroChillDiagnostics.Area.ONLYFAP);
            assertTrue(events, events.contains("GALLERY_FIRST_FRAME_MS ms="));
            assertFalse(events.contains("fixture.invalid"));
            assertFalse(events.contains("asset:///"));
            ZeroChillDiagnostics.setDetailed(activity, false);
            pager.setCurrentItem(0, false);
            assertSame(engine, ReflectionHelpers.getField(activity, "player"));
            assertEquals(12400L, engine.getCurrentPosition());
            assertFalse(engine.getPlayWhenReady());
            controller.pause();
            assertNull(ReflectionHelpers.getField(activity, "player"));
            assertNull(ReflectionHelpers.getField(activity, "idlePlayer"));
            controller.resume();
            ExoPlayer resumed = ReflectionHelpers.getField(activity, "player");
            assertFalse(resumed.getPlayWhenReady());
            assertEquals(12400L, resumed.getCurrentPosition());
            pager.setCurrentItem(2, false);
            assertNull(ReflectionHelpers.getField(activity, "player"));
            assertNull(ReflectionHelpers.getField(activity, "idlePlayer"));
        }
    }

    @Test public void pullDownIgnoresHorizontalPagingZoomAndControls() {
        GalleryDismissLayout host = new GalleryDismissLayout(RuntimeEnvironment.getApplication());
        View page = new View(host.getContext()), dock = new View(host.getContext());
        host.layout(0, 0, 400, 800);
        dock.layout(0, 650, 400, 800);
        boolean[] allow = {true};
        AtomicInteger exits = new AtomicInteger();
        host.enable(page, dock, () -> allow[0], exits::incrementAndGet);
        assertFalse(drag(host, 120, 230, 240));
        assertFalse(drag(host, 700, 10, 250));
        allow[0] = false;
        assertFalse(drag(host, 180, 5, 240));
        allow[0] = true;
        assertTrue(drag(host, 180, 5, 60));
        assertEquals(0, exits.get());
        assertTrue(drag(host, 180, 5, 240));
        assertEquals(1, exits.get());
    }

    private boolean drag(GalleryDismissLayout host, int y, int dx, int dy) {
        MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 100, y, 0);
        MotionEvent move = MotionEvent.obtain(0, 40, MotionEvent.ACTION_MOVE, 100 + dx, y + dy, 0);
        MotionEvent up = MotionEvent.obtain(0, 100, MotionEvent.ACTION_UP, 100 + dx, y + dy, 0);
        try {
            host.onInterceptTouchEvent(down);
            if (!host.onInterceptTouchEvent(move)) return false;
            return host.onTouchEvent(up);
        } finally { down.recycle(); move.recycle(); up.recycle(); }
    }
}
