package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.os.Parcel;

import androidx.media3.exoplayer.ExoPlayer;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class DockPlaybackTest {
    // Local 10 ms WAV lets the production Media3 dock run without any provider or network.
    private static final String CLIP = "data:audio/wav;base64,"
            + "UklGRnQAAABXQVZFZm10IBAAAAABAAEAQB8AAEAfAAABAAgAZGF0YVAAAACAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgA==";

    @Test public void nestedShowsReturnToExistingDockThenExpandWithQueueAndCurrentPosition() {
        var host = BottomNavigationInsetsTest.createActivity();
        var child = Robolectric.buildActivity(Activity.class).setup();
        try {
            NativeMainActivity main = host.get();
            NativeContentItem first = episode("one");
            Intent payload = new Intent()
                    .putExtra(PlayerActivity.EXTRA_MEDIA_URL, CLIP)
                    .putExtra(PlayerActivity.EXTRA_PAGE_URL, first.url)
                    .putExtra(PlayerActivity.EXTRA_COOKIES, "test-only")
                    .putExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER, "https://example.test/")
                    .putExtra(VideoDetailActivity.EXTRA_REOPEN_DETAIL, true)
                    .putExtra(PlayerActivity.EXTRA_START_POSITION, 2L)
                    .putExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, false)
                    .putExtra(DockPlayback.EXTRA_SPEED, 1.5f)
                    .putExtra(DockPlayback.EXTRA_VOLUME, 0f);
            ShowsWatchSession.attach(payload, Arrays.asList(first, episode("two")), true, "Examples");

            assertTrue(DockPlayback.minimize(child.get(), payload));
            assertTrue(child.get().isFinishing());
            Intent envelope = shadowOf(child.get()).getNextStartedActivity();
            assertEquals(NativeMainActivity.class.getName(), envelope.getComponent().getClassName());
            assertTrue((envelope.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0);
            assertTrue((envelope.getFlags() & Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0);
            assertFalse(envelope.hasExtra(PlayerActivity.EXTRA_COOKIES));
            assertFalse(envelope.hasExtra(PlayerActivity.EXTRA_MEDIA_URL));
            main.onNewIntent(parcelCopy(envelope));
            assertNull(DockPlayback.take(envelope)); // A replay cannot replace the current dock item.

            NativeMiniPlayer mini = ReflectionHelpers.getField(main, "miniPlayer");
            ExoPlayer player = ReflectionHelpers.getField(mini, "player");
            assertNotNull(player);
            assertFalse(player.getPlayWhenReady());
            assertEquals(2L, player.getCurrentPosition());
            assertEquals(1.5f, player.getPlaybackParameters().speed, .001f);
            assertEquals(0f, player.getVolume(), 0f);
            player.seekTo(6L);
            ZeroChillBottomNavigationView nav = ReflectionHelpers.getField(main, "bottomNavigation");
            DockItem dock = ReflectionHelpers.getField(nav, "currentItem");
            nav.dispatchDockAction(dock, dock.expand);
            assertFalse(mini.isVisible());
            Intent expanded = shadowOf(main).getNextStartedActivity();
            assertEquals(VideoDetailActivity.class.getName(), expanded.getComponent().getClassName());
            assertFalse(expanded.hasExtra(PlayerActivity.EXTRA_MINIMIZED));
            assertEquals(6L, expanded.getLongExtra(PlayerActivity.EXTRA_START_POSITION, -1L));
            assertFalse(expanded.getBooleanExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, true));
            assertEquals("test-only", expanded.getStringExtra(PlayerActivity.EXTRA_COOKIES));
            assertEquals("https://example.test/", expanded.getStringExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER));
            assertEquals(1.5f, DockPlayback.speed(expanded), .001f);
            assertEquals(0f, DockPlayback.volume(expanded), 0f);
            ShowsWatchSession queue = ShowsWatchSession.from(expanded);
            assertEquals(2, queue.items.size());
            assertTrue(queue.episodic);
            assertEquals("Examples", queue.label);
        } finally {
            child.pause().stop().destroy();
            host.pause().stop().destroy();
        }
    }

    @Test public void gallerySessionIsPinnedBetweenOwnersAndReleasedAfterExpansion() {
        var child = Robolectric.buildActivity(Activity.class).setup();
        String session = BunkrGallerySessionStore.create("Album", "https://example.test/album");
        final Intent[] expanded = {null};
        NativeMiniPlayer mini = new NativeMiniPlayer(child.get(), new NativeMiniPlayer.Host() {
            @Override public void onMiniDock(DockItem item) {}
            @Override public void reopenMiniPlayer(Intent intent) { expanded[0] = intent; }
        });
        try {
            Intent payload = new Intent().putExtra(PlayerActivity.EXTRA_MEDIA_URL, CLIP)
                    .putExtra(PlayerActivity.EXTRA_PAGE_URL, "https://example.test/play")
                    .putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, session)
                    .putExtra(BunkrGalleryActivity.EXTRA_INITIAL_POSITION, 7)
                    .putExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, false);
            assertTrue(DockPlayback.minimizeGallery(child.get(), payload));
            assertTrue(BunkrGallerySessionStore.isPinned(session));
            Intent result = DockPlayback.take(shadowOf(child.get()).getNextStartedActivity());
            assertTrue(DockPlayback.isGallery(result));
            mini.onResume();
            mini.start(result);
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(BunkrGallerySessionStore.isPinned(session));
            ReflectionHelpers.callInstanceMethod(mini, "reopen");
            assertEquals(BunkrGalleryActivity.class.getName(), expanded[0].getComponent().getClassName());
            assertEquals(7, expanded[0].getIntExtra(BunkrGalleryActivity.EXTRA_INITIAL_POSITION, -1));
            assertTrue(BunkrGallerySessionStore.isPinned(session));
            mini.onPause();
            mini.onResume();
            assertFalse(BunkrGallerySessionStore.isPinned(session));
        } finally {
            mini.stop();
            child.pause().stop().destroy();
        }
    }

    @Test public void accountSwitchRejectsLateTicketAndReleasesItsPin() {
        var child = Robolectric.buildActivity(Activity.class).setup();
        AtomicLong epoch = ReflectionHelpers.getStaticField(ZeroChillSessionStore.class, "ACCOUNT_EPOCH");
        long before = epoch.get();
        String id = BunkrGallerySessionStore.create("Album", "");
        try {
            Intent data = new Intent().putExtra(PlayerActivity.EXTRA_MEDIA_URL, "content://downloads/42");
            ShowsWatchSession.attachAlbum(data, id);
            assertTrue(DockPlayback.minimize(child.get(), data));
            assertTrue(BunkrGallerySessionStore.isPinned(id));
            epoch.incrementAndGet();
            assertNull(DockPlayback.take(shadowOf(child.get()).getNextStartedActivity()));
            assertFalse(BunkrGallerySessionStore.isPinned(id));
        } finally {
            epoch.set(before);
            child.pause().stop().destroy();
        }
    }

    private static Intent parcelCopy(Intent source) {
        Parcel parcel = Parcel.obtain();
        try {
            source.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return Intent.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }

    private static NativeContentItem episode(String id) {
        return new NativeContentItem(NativeContentItem.KIND_MEDIA, id,
                "https://example.test/episode/" + id, "", "", "", "");
    }
}
