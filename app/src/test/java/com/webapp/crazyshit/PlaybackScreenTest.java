package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.view.View;

import androidx.media3.common.C;
import androidx.media3.common.FlagSet;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.Tracks;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class PlaybackScreenTest {
    private final Context app = RuntimeEnvironment.getApplication();
    private final PlaybackScreen screen = new PlaybackScreen();
    private final View surface = new View(app);
    private final ShitTokPlayerPoolTest.Engine engine = new ShitTokPlayerPoolTest.Engine();

    private void notifyState() {
        screen.onEvents(engine.player, new Player.Events(
                new FlagSet.Builder().add(Player.EVENT_PLAYBACK_STATE_CHANGED).build()));
    }

    @Test public void screenFollowsBufferPlayPauseEndAndOwnership() {
        screen.bind(surface, engine.player);
        assertFalse(surface.getKeepScreenOn());
        engine.play = true;
        engine.state = Player.STATE_BUFFERING;
        notifyState();
        assertTrue(surface.getKeepScreenOn());
        engine.state = Player.STATE_READY;
        notifyState();
        assertTrue(surface.getKeepScreenOn());
        engine.play = false;
        notifyState();
        assertFalse(surface.getKeepScreenOn());
        engine.play = true;
        engine.state = Player.STATE_ENDED;
        notifyState();
        assertFalse(surface.getKeepScreenOn());
        engine.state = Player.STATE_READY;
        notifyState();
        View replacement = new View(app);
        ShitTokPlayerPoolTest.Engine second = new ShitTokPlayerPoolTest.Engine();
        screen.bind(replacement, second.player);
        notifyState();
        assertFalse(surface.getKeepScreenOn());
        assertFalse(replacement.getKeepScreenOn());
        assertTrue(engine.listeners.isEmpty());
        screen.clear();
        assertTrue(second.listeners.isEmpty());
    }

    @Test public void adaptiveLimitChangesWithoutRestartingOrResumingPausedPlayback() {
        engine.position = 17777;
        engine.tracks = tracks(false);
        assertTrue(PlaybackQuality.offersChoice(engine.player));
        screen.bind(surface, engine.player);
        select(2);
        assertEquals(480, engine.parameters.maxVideoHeight);
        assertEquals(854, engine.parameters.maxVideoWidth);
        assertFalse(engine.parameters.forceLowestBitrate);
        assertFalse(engine.parameters.forceHighestSupportedBitrate);
        engine.tracks = tracks(true);
        screen.onEvents(engine.player, new Player.Events(new FlagSet.Builder()
                .add(Player.EVENT_TRACKS_CHANGED).build()));
        assertEquals(480, engine.parameters.maxVideoWidth);
        assertEquals(854, engine.parameters.maxVideoHeight);
        select(0);
        assertEquals(Integer.MAX_VALUE, engine.parameters.maxVideoHeight);
        assertEquals(17777, engine.position);
        assertEquals(0, engine.prepares + engine.sourceAssignments);
        assertFalse(engine.play);
        screen.clear();
        select(3);
        assertEquals(Integer.MAX_VALUE, engine.parameters.maxVideoHeight);
    }

    @Test public void unknownOrFixedQualityDoesNotOfferFakeTrackSelection() {
        assertFalse(PlaybackQuality.offersChoice(engine.player));
        engine.tracks = new Tracks(Collections.singletonList(new Tracks.Group(
                new TrackGroup("fixed", video(1920, 1080)), false,
                new int[]{C.FORMAT_HANDLED}, new boolean[]{true})));
        assertFalse(PlaybackQuality.offersChoice(engine.player));
        select(99);
        assertEquals("Auto", PlaybackQuality.label(app));
        PlaybackQuality.apply(app, engine.player, true);
        assertEquals(1080, engine.parameters.maxVideoHeight);
        assertEquals(8_000_000, engine.parameters.maxVideoBitrate);
    }

    @Test public void playerMenuOnlyShowsTheLimitForDifferentAvailableResolutions() {
        android.app.Activity activity = org.robolectric.Robolectric
                .buildActivity(android.app.Activity.class).setup().get();
        VideoActionSheet.Action speed = VideoActionSheet.action(0, "Playback speed", "", () -> { });
        assertEquals(Collections.singletonList(speed),
                PlaybackQuality.playbackSection(activity, engine.player, speed).actions);
        engine.tracks = tracks(false);
        VideoActionSheet.Section playback = PlaybackQuality.playbackSection(activity, engine.player, speed);
        assertEquals(2, playback.actions.size());
        assertSame(speed, playback.actions.get(0));
        assertEquals("Video quality", playback.actions.get(1).title);
        activity.finish();
    }

    @Test public void savedPreferenceRoundTripsThroughExistingBackups() throws Exception {
        select(1);
        org.json.JSONObject backup = AppBackupStore.export(app);
        select(0);
        AppBackupStore.restore(app, backup);
        assertEquals("Up to 720p", PlaybackQuality.label(app));
        backup.getJSONObject("settings").put(PlaybackQuality.KEY, 4);
        assertThrows(java.io.IOException.class, () -> BackupDocument.validate(backup));
    }

    private void select(int choice) {
        app.getSharedPreferences("app_prefs", 0).edit().putInt(PlaybackQuality.KEY, choice).apply();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static Format video(int width, int height) {
        return new Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264)
                .setWidth(width).setHeight(height).build();
    }

    private static Tracks tracks(boolean portrait) {
        return new Tracks(Collections.singletonList(new Tracks.Group(
                new TrackGroup("variants", portrait ? video(1080, 1920) : video(1920, 1080),
                        portrait ? video(480, 854) : video(854, 480)), true,
                new int[]{C.FORMAT_HANDLED, C.FORMAT_HANDLED}, new boolean[]{true, false})));
    }
}
