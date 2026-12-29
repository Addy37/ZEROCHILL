package com.webapp.crazyshit;

import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.MediaPlayer;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35,
        shadows = LegacyVlcInitializationTest.NativeLibVlc.class)
public class LegacyVlcInitializationTest {
    @Implements(value = LibVLC.class, isInAndroidSdk = false)
    public static class NativeLibVlc {
        static String[] options;

        @Implementation protected static void loadLibraries() { }

        @Implementation protected void nativeNew(String[] args, String path) {
            options = args;
        }
    }

    @Implements(value = MediaPlayer.class, isInAndroidSdk = false)
    public static class OpeningPlayer extends NativeObject {
        @Implementation protected long getTime() { return -1L; }
        @Implementation protected boolean isPlaying() { return true; }
        @Implementation protected void setEventListener(MediaPlayer.EventListener listener) {}
        @Implementation protected void stop() {}
        @Implementation protected void detachViews() {}
    }

    @Implements(className = "org.videolan.libvlc.VLCObject", isInAndroidSdk = false)
    public static class NativeObject {
        @Implementation protected void release() {}
    }

    @Test public void decoderConstructorCanAppendItsPlatformDefaults() {
        Application app = RuntimeEnvironment.getApplication();
        assertThrows(UnsupportedOperationException.class,
                () -> new LibVLC(app, java.util.Collections.emptyList()));
        LibVLC decoder = LegacyVideoPlayerActivity.createDecoder(app);
        assertNotNull(decoder);
        assertNotNull(NativeLibVlc.options);
        assertTrue(Arrays.asList(NativeLibVlc.options).contains("--android-display-chroma"));
        assertTrue(Arrays.stream(NativeLibVlc.options).anyMatch(option -> option.startsWith("--aout=")));
    }

    private ActivityController<LegacyVideoPlayerActivity> player(Bundle state) {
        String page = "https://bunkr.cr/f/sample";
        Intent intent = LegacyVideoPlayerActivity.intent(RuntimeEnvironment.getApplication(),
                page, "https://fixture.invalid/clip.wmv", page);
        // Leave the view detached so its posted native decoder startup never runs.
        return Robolectric.buildActivity(LegacyVideoPlayerActivity.class, intent)
                .create(state).start().resume();
    }

    @Test public void standaloneScreenFollowsPlaybackAndForegroundOwnership() {
        try (ActivityController<LegacyVideoPlayerActivity> controller = player(null)) {
            LegacyVideoPlayerActivity activity = controller.get();
            View surface = ReflectionHelpers.getField(activity, "videoLayout");
            assertEquals(0, activity.getWindow().getAttributes().flags
                    & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            assertFalse(surface.getKeepScreenOn());
            activity.playbackScreenEvent(MediaPlayer.Event.Opening);
            assertTrue(surface.getKeepScreenOn());
            activity.playbackScreenEvent(MediaPlayer.Event.Buffering);
            assertTrue(surface.getKeepScreenOn());
            for (int event : new int[]{MediaPlayer.Event.Paused, MediaPlayer.Event.Stopped,
                    MediaPlayer.Event.EndReached, MediaPlayer.Event.EncounteredError}) {
                activity.playbackScreenEvent(MediaPlayer.Event.Playing);
                assertTrue(surface.getKeepScreenOn());
                activity.playbackScreenEvent(event);
                assertFalse(surface.getKeepScreenOn());
            }
            activity.playbackScreenEvent(MediaPlayer.Event.Playing);
            controller.pause();
            assertFalse(surface.getKeepScreenOn());
            activity.playbackScreenEvent(MediaPlayer.Event.Buffering);
            assertFalse(surface.getKeepScreenOn());
            controller.resume();
            assertTrue(surface.getKeepScreenOn());
            controller.pause().stop();
            assertFalse(surface.getKeepScreenOn());
        }
    }

    @Test public void primingAfterRestoringUserPauseDoesNotKeepScreenAwake() {
        Bundle state = new Bundle();
        state.putBoolean("legacy_playing", false);
        state.putLong("legacy_time", 42_000L);
        try (ActivityController<LegacyVideoPlayerActivity> controller = player(state)) {
            LegacyVideoPlayerActivity activity = controller.get();
            View surface = ReflectionHelpers.getField(activity, "videoLayout");
            for (int event : new int[]{MediaPlayer.Event.Opening, MediaPlayer.Event.Buffering,
                    MediaPlayer.Event.Playing, MediaPlayer.Event.Paused}) {
                activity.playbackScreenEvent(event);
                assertFalse(surface.getKeepScreenOn());
            }
            Bundle saved = new Bundle();
            controller.saveInstanceState(saved);
            assertFalse(saved.getBoolean("legacy_playing", true));
            assertEquals(42_000L, saved.getLong("legacy_time"));
        }
    }

    @Test @Config(shadows = {OpeningPlayer.class, NativeObject.class})
    public void anotherRecreationBeforeTheFirstPlayingEventPreservesThePausedSeek() {
        Bundle state = new Bundle();
        state.putBoolean("legacy_playing", false);
        state.putLong("legacy_time", 42_000L);
        try (ActivityController<LegacyVideoPlayerActivity> controller = player(state)) {
            LegacyVideoPlayerActivity activity = controller.get();
            MediaPlayer opening = org.robolectric.shadow.api.Shadow.newInstanceOf(MediaPlayer.class);
            ReflectionHelpers.setField(activity, "vlcPlayer", opening);
            ReflectionHelpers.setField(activity, "pauseAfterStart", true);
            activity.playbackScreenEvent(MediaPlayer.Event.Opening);
            Bundle saved = new Bundle();
            controller.pause().saveInstanceState(saved).stop();
            assertFalse(saved.getBoolean("legacy_playing", true));
            assertEquals(42_000L, saved.getLong("legacy_time"));
            assertFalse((boolean) ReflectionHelpers.getField(activity, "playOnStart"));
            assertEquals(42_000L, (long) ReflectionHelpers.getField(activity, "resumeAtMs"));
        }
    }
}
