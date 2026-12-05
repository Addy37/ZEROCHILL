package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.media3.common.Player;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w400dp-h800dp-xhdpi")
public class ShitTokGalleryReturnTest {
    private static final String URL = "https://example.invalid/clip";

    @Test public void delayedExactFrameUsesTheExistingTwoDrawHandoff() {
        try (Fixture fixture = new Fixture()) {
            ImageView snapshot = fixture.returnFromGallery();
            fixture.draw();
            fixture.draw();
            assertSame(snapshot, fixture.snapshot());

            fixture.firstFrame();
            fixture.draw();
            assertSame(snapshot, fixture.snapshot());
            fixture.draw();
            fixture.assertReleased(snapshot);
        }
    }

    @Test public void fittedOffsetMustBeStableAndWaitForExactFraming() {
        try (Fixture fixture = new Fixture()) {
            ImageView snapshot = fixture.returnFromGallery();
            fixture.firstFrame();
            fixture.surface.setTranslationY(4f);
            fixture.draw();
            fixture.draw();
            fixture.draw();
            assertSame(snapshot, fixture.snapshot());

            ShadowSystemClock.advanceBy(Duration.ofMillis(150));
            fixture.surface.setTranslationY(6f);
            fixture.draw();
            fixture.draw();
            assertSame(snapshot, fixture.snapshot());
            fixture.draw();
            fixture.assertReleased(snapshot);
            assertEquals(6f, fixture.surface.getTranslationY(), 0f);
        }
    }

    @Test public void missingFrameReleasesAtDeadlineWithoutResumingPausedVideo() {
        try (Fixture fixture = new Fixture()) {
            Map<String, CrazyShitRepository.StreamInfo> streams =
                    ReflectionHelpers.getField(fixture.feed, "streamCache");
            streams.put(URL, new CrazyShitRepository.StreamInfo(URL + ".mp4", URL, "Gallery return fixture"));
            fixture.owner.setUserPaused(URL, true);
            ImageView snapshot = fixture.returnFromGallery();
            assertNotNull(fixture.owner.stream(URL));
            fakeTime(950);
            assertSame(snapshot, fixture.snapshot());
            fakeTime(100);
            fixture.assertReleased(snapshot);
            assertTrue(fixture.owner.isUserPaused(URL));
            assertEquals(0, fixture.player.plays);
        }
    }

    @Test public void wrongPlaybackViewCannotSatisfyTheReturnAndFailureCanInterruptIt() {
        try (Fixture fixture = new Fixture()) {
            ImageView snapshot = fixture.returnFromGallery();
            fixture.owner.attach(URL, new PlayerView(fixture.host.get()));
            for (Player.Listener listener : List.copyOf(fixture.player.callbacks))
                listener.onRenderedFirstFrame();
            fixture.draw();
            fixture.draw();
            assertSame(snapshot, fixture.snapshot());

            View failure = ReflectionHelpers.getField(fixture.holder, "failure");
            failure.setVisibility(View.VISIBLE);
            fixture.draw();
            fixture.assertReleased(snapshot);
        }
    }

    @Test public void staleCallbacksCannotRemoveANewerReturnOfTheSameClip() {
        try (Fixture fixture = new Fixture()) {
            ImageView oldSnapshot = fixture.returnFromGallery();
            ViewTreeObserver.OnPreDrawListener oldWatch = fixture.watch();
            Runnable oldDeadline = ReflectionHelpers.getField(oldWatch, "timeout");
            ShadowSystemClock.advanceBy(Duration.ofMillis(400));
            ReflectionHelpers.callInstanceMethod(fixture.feed, "resetCreatorSwipePreview");
            fixture.assertReleased(oldSnapshot);
            ImageView newSnapshot = fixture.returnFromGallery();
            assertNotSame(oldSnapshot, newSnapshot);

            oldWatch.onPreDraw();
            oldDeadline.run();
            fakeTime(620);
            assertSame(newSnapshot, fixture.snapshot());
            fixture.feed.onSearchOpened();
            fixture.assertReleased(newSnapshot);
        }
    }

    @Test public void rotationAndDetachingTheFeedReleaseTheFrozenOverlay() {
        try (Fixture fixture = new Fixture()) {
            ImageView portrait = fixture.returnFromGallery();
            fixture.feed.onConfigurationChanged();
            fixture.assertReleased(portrait);

            ImageView next = fixture.returnFromGallery();
            fixture.host.get().setContentView(new FrameLayout(fixture.host.get()));
            fixture.assertReleased(next);
        }
    }

    private static void fakeTime(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    private static final class Fixture implements AutoCloseable {
        final ActivityController<Activity> host = Robolectric.buildActivity(Activity.class).setup();
        final ChaosFeedView feed = new ChaosFeedView(host.get(), item -> {}, false);
        final ShitTokPlaybackOwner owner = ReflectionHelpers.getField(feed, "playbackOwner");
        final ShitTokAudioOwnershipTest.FakePlayer player = new ShitTokAudioOwnershipTest.FakePlayer();
        final Object holder;
        final PlayerView playerView;
        final View surface;

        Fixture() {
            owner.setPlayerFactoryForTest(() -> player.player);
            List<NativeContentItem> items = ReflectionHelpers.getField(feed, "items");
            items.add(new NativeContentItem(NativeContentItem.KIND_MEDIA,
                    "Gallery return fixture", URL, "", "", "", "Kaotic", ""));
            RecyclerView.Adapter<?> adapter = ReflectionHelpers.getField(feed, "adapter");
            adapter.notifyDataSetChanged();
            host.get().setContentView(feed);
            layout();
            holder = ReflectionHelpers.callInstanceMethod(feed, "holderAt", from(int.class, 0));
            assertNotNull(holder);
            playerView = ReflectionHelpers.getField(holder, "playerView");
            surface = playerView.getVideoSurfaceView();
            ReflectionHelpers.setField(feed, "selectedUrl", URL);
            ReflectionHelpers.setField(feed, "active", true);
        }

        ImageView returnFromGallery() {
            layout();
            fitSurface();
            ReflectionHelpers.callInstanceMethod(holder, "rememberGalleryBounds", from(View.class, feed));
            String token = ShitTokTransitionSnapshotStore.beginCapture(host.get(), feed, null);
            ReflectionHelpers.callInstanceMethod(feed, "installCreatorSwipeSourceSnapshot", from(String.class, token));
            ShitTokTransitionSnapshotStore.remove(token);
            ImageView snapshot = snapshot();
            assertNotNull(snapshot);
            ReflectionHelpers.setField(feed, "galleryReturnUrl", URL);
            ReflectionHelpers.setField(feed, "creatorGalleryHandoff", true);
            feed.onHostResume();
            layout();
            fitSurface();
            assertNotNull(watch());
            return snapshot;
        }

        void layout() {
            feed.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
            feed.layout(0, 0, 400, 800);
        }

        void fitSurface() {
            surface.layout(0, 100, 400, 325);
            ReflectionHelpers.setField(holder, "videoAspectRatio", 16f / 9);
        }

        void firstFrame() {
            assertTrue(owner.isAttached(URL, playerView));
            for (Player.Listener listener : List.copyOf(player.callbacks)) listener.onRenderedFirstFrame();
            assertTrue(owner.hasRenderedFrame(URL, playerView));
        }

        void draw() { feed.getViewTreeObserver().dispatchOnPreDraw(); }

        ViewTreeObserver.OnPreDrawListener watch() {
            return ReflectionHelpers.getField(feed, "galleryReturnWatch");
        }

        ImageView snapshot() { return ReflectionHelpers.getField(feed, "creatorSwipeSourceSnapshot"); }

        void assertReleased(ImageView snapshot) {
            assertNull(watch());
            assertNull(snapshot());
            assertNull(snapshot.getParent());
            assertNull(snapshot.getDrawable());
            assertNull(ReflectionHelpers.getField(feed, "galleryReturnUrl"));
            assertEquals(1f, feed.getAlpha(), 0f);
        }

        @Override public void close() {
            feed.close();
            host.close();
        }
    }
}
