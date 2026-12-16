package com.webapp.crazyshit;

import android.app.Application;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Looper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import androidx.media3.ui.PlayerView;
import org.junit.Test;
import org.junit.Before;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.util.Arrays;
import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.common.Player;
import androidx.media3.common.PlaybackParameters;
import static org.robolectric.Shadows.shadowOf;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h800dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShowsWatchPageTest {
    @Before public void clearQueuedNext() {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("player_positions", 0)
                .edit().remove("shows_play_next").commit();
    }

    @Test public void bunkrWatchTitlesAreCleanWhileSourceAndOriginalFilenameStayIntact() {
        NativeContentItem first = new NativeContentItem("media", "My_Trip.S01E03.mp4",
                "https://bunkr.cr/f/first", "", "", "Bunkr", "");
        NativeContentItem next = new NativeContentItem("media", "Next_Clip.webm",
                "https://bunkr.cr/f/next", "", "", "Bunkr", "");
        VideoDetailActivity activity = watch(first, next);
        String id = BunkrGallerySessionStore.create("Album", "https://bunkr.cr/a/test");
        BunkrGallerySessionStore.replace(id, Arrays.asList(first, next), 1, true);
        Intent context = ShowsWatchSession.attach(new Intent(), Arrays.asList(first, next), true, "Album");
        ShowsWatchSession.attachAlbum(context, id);
        ReflectionHelpers.setField(activity, "showsSession", ShowsWatchSession.from(context));
        ReflectionHelpers.callInstanceMethod(activity, "updateMetadataUi");
        android.widget.TextView heading = ReflectionHelpers.getField(activity, "titleView");
        assertEquals("My Trip S01E03", heading.getText().toString());
        assertEquals(first.title, ReflectionHelpers.getField(activity, "title"));
        assertEquals(first.url, ReflectionHelpers.getField(activity, "pageUrl"));
        // The fullscreen title includes social metadata when the summary arrives before rotation.
        ReflectionHelpers.callStaticMethod(ZeroChillSocialRepository.class, "cacheViewCount",
                ReflectionHelpers.ClassParameter.from(String.class, ZeroChillSocialRepository.videoViewKey(first.url)),
                ReflectionHelpers.ClassParameter.from(long.class, 42L));
        orient(activity, Configuration.ORIENTATION_LANDSCAPE);
        View overlay = ReflectionHelpers.getField(activity, "fullscreenOverlay");
        assertEquals("My Trip S01E03  ·  42 views", ((android.widget.TextView) overlay.findViewById(R.id.player_title))
                .getText().toString());
        ShowsWatchSession session = ReflectionHelpers.getField(activity, "showsSession");
        assertEquals(next.title, session.next(first.url).title);
    }
    @Test public void legacySurfaceStaysInWatchLayoutThroughRotationAndDetachesOnRelease() {
        VideoDetailActivity activity = watch(item("first"), item("next"));
        PlayerView watchPlayer = ReflectionHelpers.getField(activity, "playerView");
        View details = ReflectionHelpers.getField(activity, "detailsScroll");
        View surface = ReflectionHelpers.callInstanceMethod(activity, "attachLegacyVideoLayout");
        View content = watchPlayer.findViewById(androidx.media3.ui.R.id.exo_content_frame);
        assertSame(content, surface.getParent());
        assertEquals(View.GONE, watchPlayer.getVideoSurfaceView().getVisibility());

        orient(activity, Configuration.ORIENTATION_PORTRAIT);
        assertEquals(View.VISIBLE, details.getVisibility());
        orient(activity, Configuration.ORIENTATION_LANDSCAPE);
        assertSame(content, surface.getParent());
        assertEquals(View.GONE, details.getVisibility());
        orient(activity, Configuration.ORIENTATION_PORTRAIT);
        assertEquals(View.VISIBLE, details.getVisibility());

        ReflectionHelpers.callInstanceMethod(activity, "releasePlayer");
        assertNull(surface.getParent());
        assertEquals(View.VISIBLE, watchPlayer.getVideoSurfaceView().getVisibility());
    }

    public static class WatchProbe extends VideoDetailActivity {
        NativeContentItem dispatched;
        @Override void dispatchShowsSelection(NativeContentItem item) { dispatched = item; }
    }
    private NativeContentItem item(String name) {
        return new NativeContentItem(NativeContentItem.KIND_MEDIA, "Episode " + name,
                "https://example.test/" + name, "https://example.test/" + name + ".jpg", "", "", "");
    }

    private VideoDetailActivity watch(NativeContentItem... episodes) {
        return watch(VideoDetailActivity.class, episodes);
    }

    private VideoDetailActivity watch(Class<? extends VideoDetailActivity> type, NativeContentItem... episodes) {
        // Build the UI without preparing a decoder or fetching a source.
        VideoDetailActivity activity = Robolectric.buildActivity(type, new Intent()).get();
        activity.setTheme(R.style.Theme_CrazyShit);
        ReflectionHelpers.setField(activity, "showsOrigin", true);
        ReflectionHelpers.setField(activity, "showsSession", ShowsWatchSession.from(
                ShowsWatchSession.attach(new Intent(), Arrays.asList(episodes), true, "Season 1")));
        ReflectionHelpers.setField(activity, "pageUrl", episodes[0].url);
        ReflectionHelpers.setField(activity, "title", episodes[0].title);
        for (String field : new String[]{"views", "uploader", "comments", "userAgent", "cookies",
                "relatedFeedUrl", "source", "mediaReferer", "posterUrl"})
            ReflectionHelpers.setField(activity, field, "");
        ReflectionHelpers.callInstanceMethod(activity, "buildUi");
        ReflectionHelpers.callInstanceMethod(activity, "renderShowsRelated");
        return activity;
    }

    private WatchProbe probe(NativeContentItem... episodes) {
        org.robolectric.android.controller.ActivityController<WatchProbe> controller =
                Robolectric.buildActivity(WatchProbe.class, new Intent());
        WatchProbe activity = controller.get();
        activity.setTheme(R.style.Theme_CrazyShit);
        ReflectionHelpers.setField(activity, "showsOrigin", true);
        ReflectionHelpers.setField(activity, "showsSession", ShowsWatchSession.from(
                ShowsWatchSession.attach(new Intent(), Arrays.asList(episodes), true, "Season 1")));
        ReflectionHelpers.setField(activity, "pageUrl", episodes[0].url);
        ReflectionHelpers.setField(activity, "title", episodes[0].title);
        for (String field : new String[]{"views", "uploader", "comments", "userAgent", "cookies",
                "relatedFeedUrl", "source", "mediaReferer", "posterUrl"})
            ReflectionHelpers.setField(activity, field, "");
        ReflectionHelpers.callInstanceMethod(activity, "buildUi");
        controller.visible();
        return activity;
    }

    private void orient(VideoDetailActivity activity, int orientation) {
        ReflectionHelpers.callInstanceMethod(activity, "applyOrientation",
                ReflectionHelpers.ClassParameter.from(int.class, orientation));
    }

    private void render(VideoDetailActivity activity, int width, int height, String name) throws Exception {
        View root = ReflectionHelpers.getField(activity, "root");
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        // The first landscape measure reveals the new viewport to the retained surface.
        forceLayoutTree(root);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        File file = new File("build/reports/visual-tests/" + name);
        assertTrue(file.getParentFile().exists() || file.getParentFile().mkdirs());
        try (FileOutputStream out = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
        bitmap.recycle();
    }

    private void forceLayoutTree(View view) {
        view.forceLayout();
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) forceLayoutTree(group.getChildAt(i));
        }
    }

    @Test public void portraitRelatedCardsHaveFullWidthArtworkAndSocialActions() throws Exception {
        VideoDetailActivity activity = watch(item("1"), item("2"));
        orient(activity, Configuration.ORIENTATION_PORTRAIT);
        LinearLayout related = ReflectionHelpers.getField(activity, "relatedContainer");
        LinearLayout card = (LinearLayout) related.getChildAt(0);
        assertTrue(card.getChildAt(0) instanceof ImageView);
        assertEquals(182, card.getChildAt(0).getLayoutParams().height);
        assertNotNull(ReflectionHelpers.getField(activity, "videoLikeButton"));
        assertNotNull(ReflectionHelpers.getField(activity, "commentButton"));
        assertNotNull(ReflectionHelpers.getField(activity, "watchLaterButton"));
        assertNotNull(activity.findViewById(R.id.player_menu));
        render(activity, 360, 800, "shows-watch-portrait.png");
    }

    @Test public void deferredPosterIsRetainedForItsPageOnly() {
        VideoDetailActivity activity = watch(item("1"), item("2"));
        ImageView poster = ReflectionHelpers.getField(activity, "startupPoster");
        ReflectionHelpers.callInstanceMethod(activity, "showStartupPoster");
        android.graphics.drawable.ColorDrawable cover = new android.graphics.drawable.ColorDrawable(0xff164982);
        poster.setImageDrawable(cover);
        ReflectionHelpers.callInstanceMethod(activity, "showStartupPoster");
        assertSame(cover, poster.getDrawable());
        ReflectionHelpers.setField(activity, "pageUrl", item("2").url);
        ReflectionHelpers.callInstanceMethod(activity, "showStartupPoster");
        assertNull(poster.getDrawable());
    }

    @Test public void onlyVisibleQueueAndAdjacentArtworkBindUntilScrollOrRotation() throws Exception {
        NativeContentItem[] items = new NativeContentItem[20];
        for (int i = 0; i < items.length; i++) {
            items[i] = new NativeContentItem("media", "Episode " + i,
                    "https://example.test/" + i, "", "", "", "");
        }
        VideoDetailActivity activity = watch(items);
        orient(activity, Configuration.ORIENTATION_PORTRAIT);
        LinearLayout list = ReflectionHelpers.getField(activity, "relatedContainer");
        LinearLayout rail = ReflectionHelpers.getField(activity, "showsLandscapeRail");
        ScrollView scroll = ReflectionHelpers.getField(activity, "detailsScroll");
        ImageView first = (ImageView) ((ViewGroup) list.getChildAt(0)).getChildAt(0);
        ImageView last = (ImageView) ((ViewGroup) list.getChildAt(list.getChildCount() - 1)).getChildAt(0);
        ImageView sideways = (ImageView) ((ViewGroup) rail.getChildAt(0)).getChildAt(0);
        render(activity, 360, 800, "shows-watch-queue.png");
        ReflectionHelpers.callInstanceMethod(activity, "bindShowsThumbnails");
        assertNotNull(first.getDrawable());
        assertNull(last.getDrawable());
        assertNull(sideways.getDrawable());
        Object fallback = first.getDrawable();
        ReflectionHelpers.callInstanceMethod(activity, "bindShowsThumbnails");
        assertSame(fallback, first.getDrawable());
        scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
        ReflectionHelpers.callInstanceMethod(activity, "bindShowsThumbnails");
        assertNotNull(last.getDrawable());
        assertNull(sideways.getDrawable());
        orient(activity, Configuration.ORIENTATION_LANDSCAPE);
        assertNull(sideways.getDrawable());
        activity.findViewById(R.id.shows_queue).performClick();
        render(activity, 800, 360, "shows-watch-queue-landscape.png");
        ReflectionHelpers.callInstanceMethod(activity, "bindShowsThumbnails");
        assertNotNull(sideways.getDrawable());
        // Simulate the next page completing while the queue is open.
        ReflectionHelpers.callInstanceMethod(activity, "renderShowsRelated");
        assertTrue(ReflectionHelpers.<ShowsLandscapeMotion>getField(activity, "showsLandscapeMotion").isOpen());
    }

    @Test @Config(qualifiers = "w800dp-h360dp-land-mdpi")
    public void landscapeDrawerStartsRetractedAndDoesNotReservePlayerHeight() throws Exception {
        VideoDetailActivity activity = watch(item("1"), item("2"), item("3"));
        orient(activity, Configuration.ORIENTATION_LANDSCAPE);
        LinearLayout rail = ReflectionHelpers.getField(activity, "showsLandscapeRail");
        LinearLayout actions = ReflectionHelpers.getField(activity, "showsLandscapeActions");
        HorizontalScrollView scroll = ReflectionHelpers.getField(activity, "showsRailScroll");
        ViewGroup video = ReflectionHelpers.getField(activity, "playerContainer");
        float scale = Math.min(800f / 1536f, 360f / 698f);
        assertEquals(Math.round(304f * scale), rail.getChildAt(0).getLayoutParams().width);
        assertEquals(Math.round(171f * scale), rail.getChildAt(0).getLayoutParams().height);
        assertEquals(Math.round(199f * scale), scroll.getLayoutParams().height);
        assertEquals(View.VISIBLE, actions.getVisibility());
        assertEquals(4, actions.getChildCount());
        render(activity, 800, 360, "shows-watch-landscape.png");
        assertEquals(View.GONE, scroll.getVisibility());
        assertEquals(360, video.getHeight());
        PlayerView player = ReflectionHelpers.getField(activity, "playerView");
        assertFalse(player.getUseController());
        assertEquals(video.getWidth(), player.getWidth());
        assertEquals(video.getHeight(), player.getHeight());
        assertEquals("Minimize to Live Dock", activity.findViewById(R.id.shows_minimize).getContentDescription());
        View overlay = ReflectionHelpers.getField(activity, "fullscreenOverlay");
        assertEquals(View.GONE, overlay.findViewById(R.id.shows_action_row).getVisibility());
        assertSame(overlay.findViewById(R.id.shows_progress_row),
                overlay.findViewById(R.id.shows_fullscreen_toggle).getParent());
        assertEquals(((android.widget.FrameLayout.LayoutParams) overlay.findViewById(
                R.id.shows_action_row).getLayoutParams()).bottomMargin,
                ((android.widget.FrameLayout.LayoutParams) overlay.findViewById(
                        R.id.shows_progress_row).getLayoutParams()).bottomMargin);
        assertTrue(((ShowsFullscreenControls) ReflectionHelpers.getField(activity,
                "fullscreenControls")).isVisible());
    }

    @Test public void rotationKeepsSurfaceAndPresentsRelatedInBothOrientations() {
        VideoDetailActivity activity = watch(item("1"), item("2"), item("3"));
        PlayerView player = ReflectionHelpers.getField(activity, "playerView");
        View surface = player.getVideoSurfaceView();
        ScrollView details = ReflectionHelpers.getField(activity, "detailsScroll");
        HorizontalScrollView rail = ReflectionHelpers.getField(activity, "showsRailScroll");
        orient(activity, Configuration.ORIENTATION_PORTRAIT);
        assertEquals(View.VISIBLE, details.getVisibility());
        assertEquals(View.GONE, rail.getVisibility());
        orient(activity, Configuration.ORIENTATION_LANDSCAPE);
        assertEquals(View.GONE, details.getVisibility());
        assertEquals(View.GONE, rail.getVisibility());
        activity.findViewById(R.id.shows_queue).performClick();
        assertEquals(View.VISIBLE, rail.getVisibility());
        assertFalse(player.getUseController());
        assertSame(surface, player.getVideoSurfaceView());
        orient(activity, Configuration.ORIENTATION_PORTRAIT);
        assertTrue(player.getUseController());
        View overlay = ReflectionHelpers.getField(activity, "fullscreenOverlay");
        assertSame(overlay.findViewById(R.id.shows_action_row),
                overlay.findViewById(R.id.shows_fullscreen_toggle).getParent());
        assertSame(surface, player.getVideoSurfaceView());
    }

    @Test public void manualShowsFullscreenOverridesLockAndExitRestoresUserRotation() {
        VideoDetailActivity activity = watch(item("1"), item("2"));
        android.provider.Settings.System.putInt(activity.getContentResolver(),
                android.provider.Settings.System.ACCELEROMETER_ROTATION, 0);
        PlayerView player = ReflectionHelpers.getField(activity, "playerView");
        View surface = player.getVideoSurfaceView();
        ReflectionHelpers.callInstanceMethod(activity, "setRotatableFullscreen",
                ReflectionHelpers.ClassParameter.from(boolean.class, true));
        PhoneOrientationPolicy.applyBrowsingOrientation(activity);
        assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                activity.getRequestedOrientation());
        ReflectionHelpers.callInstanceMethod(activity, "setRotatableFullscreen",
                ReflectionHelpers.ClassParameter.from(boolean.class, false));
        PhoneOrientationPolicy.applyBrowsingOrientation(activity);
        assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER, activity.getRequestedOrientation());
        assertSame(surface, player.getVideoSurfaceView());
        PhoneOrientationPolicy.onActivityDestroyed(activity);
    }

    @Test @Config(qualifiers = "w800dp-h360dp-land-mdpi")
    public void controlsAndDrawerNeverChangeMediaBoundsEvenDuringReversal() throws Exception {
        VideoDetailActivity activity = watch(item("1"), item("2"), item("3"));
        orient(activity, Configuration.ORIENTATION_LANDSCAPE);
        PlayerView player = ReflectionHelpers.getField(activity, "playerView");
        View surface = player.getVideoSurfaceView();
        ShowsFullscreenControls controls = ReflectionHelpers.getField(activity, "fullscreenControls");
        HorizontalScrollView rail = ReflectionHelpers.getField(activity, "showsRailScroll");
        androidx.media3.ui.AspectRatioFrameLayout frame =
                player.findViewById(androidx.media3.ui.R.id.exo_content_frame);
        for (float ratio : new float[] {16f/9, 4f/3, 9f/16, 2.76f}) {
            frame.setAspectRatio(ratio);
            controls.hide();
            render(activity, 800, 360, "shows-watch-hidden.png");
            android.graphics.Rect original = bounds(surface);
            assertTrue(original.width() > 0 && original.height() > 0);
            assertEquals(ratio, original.width() / (float) original.height(), .024);
            controls.show();
            render(activity, 800, 360, "shows-watch-visible.png");
            assertEquals(original, bounds(surface));
            assertTrue(activity.findViewById(R.id.shows_queue).performClick());
            assertEquals(View.VISIBLE, rail.getVisibility());
            render(activity, 800, 360, "shows-watch-expanded.png");
            assertEquals(original, bounds(surface));
            activity.onBackPressed();
            assertFalse(activity.isFinishing());
            assertEquals(View.GONE, rail.getVisibility());
            controls.hide();
            controls.show();
            render(activity, 800, 360, "shows-watch-reversal.png");
            assertEquals(original, bounds(surface));
            assertSame(surface, player.getVideoSurfaceView());
        }
    }

    private android.graphics.Rect bounds(View target) {
        int[] xy = new int[2];
        target.getLocationInWindow(xy);
        return new android.graphics.Rect(xy[0], xy[1], xy[0]+target.getWidth(), xy[1]+target.getHeight());
    }

    @Test public void enteringFullscreenWhilePausedSynchronizesTheThumbWithTheClock() {
        VideoDetailActivity activity = probe(item("1"), item("2"));
        orient(activity, Configuration.ORIENTATION_PORTRAIT);
        Player engine = new androidx.media3.common.SimpleBasePlayer(Looper.getMainLooper()) {
            @Override protected State getState() {
                return new State.Builder()
                        .setAvailableCommands(new Player.Commands.Builder().addAllCommands().build())
                        .setPlaylist(java.util.Collections.singletonList(new MediaItemData.Builder("clip")
                                .setDurationUs(40_000_000L).setIsSeekable(true).build()))
                        .setContentPositionMs(9_000L)
                        .setPlaybackState(Player.STATE_READY)
                        .build();
            }
        };
        androidx.media3.ui.PlayerControlView overlay = ReflectionHelpers.getField(activity, "fullscreenOverlay");
        overlay.setPlayer(engine);
        ReflectionHelpers.<ShowsFullscreenControls>getField(activity, "fullscreenControls").bind(engine);
        FullscreenTimeBar bar = overlay.findViewById(androidx.media3.ui.R.id.exo_progress);
        // The portrait controller owns playback until rotation. A hidden bar can still be at zero.
        bar.setPosition(0);
        orient(activity, Configuration.ORIENTATION_LANDSCAPE);
        assertEquals("0:09", ((android.widget.TextView) overlay.findViewById(
                androidx.media3.ui.R.id.exo_position)).getText().toString());
        assertEquals(9_000L, (long) ReflectionHelpers.<Long>getField(bar, "position"));
        assertEquals(40_000L, (long) ReflectionHelpers.<Long>getField(bar, "duration"));
    }

    @Test public void seekingHasALargeTargetAndCancelRestoresUnobstructedVideo() throws Exception {
        VideoDetailActivity activity = watch(item("1"), item("2"));
        orient(activity, Configuration.ORIENTATION_PORTRAIT);
        PlayerView player = ReflectionHelpers.getField(activity, "playerView");
        player.showController();
        render(activity, 320, 664, "shows-watch-compact.png");
        View frame = player.getVideoSurfaceView();
        android.graphics.Rect original = bounds(frame);
        FullscreenTimeBar bar = player.findViewById(androidx.media3.ui.R.id.exo_progress);
        assertTrue(bar.getHeight() >= 48);
        bar.setEnabled(true);
        bar.setDuration(60_000L);
        PlayerEffects effects = ReflectionHelpers.getField(activity, "effects");
        PlayerScrubber scrub = ReflectionHelpers.getField(effects, "seek");
        View bubble = ReflectionHelpers.getField(scrub, "bubble");
        android.widget.TextView time = ReflectionHelpers.getField(scrub, "label");
        MotionEvent down = MotionEvent.obtain(0, 10, MotionEvent.ACTION_DOWN, bar.getWidth()/2f, 3, 0);
        MotionEvent cancel = MotionEvent.obtain(0, 30, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        try {
            assertTrue(bar.onTouchEvent(down));
            assertEquals(View.VISIBLE, bubble.getVisibility());
            assertTrue(time.getText().toString().matches("0:(29|30)"));
            render(activity, 320, 664, "shows-watch-scrub.png");
            assertEquals(original, bounds(frame));
            bar.onTouchEvent(cancel);
            assertEquals(View.GONE, bubble.getVisibility());
        } finally {
            down.recycle();
            cancel.recycle();
        }
    }

    @Test public void unresolvedLibraryMediaCannotTrapBackOrCreateEmptyDock() {
        VideoDetailActivity activity = watch(item("1"), item("2"));
        ReflectionHelpers.setField(activity, "showsOrigin", false);
        activity.getSharedPreferences("app_prefs", 0).edit().putBoolean("minimize_on_back", true).apply();
        PlayerView player = ReflectionHelpers.getField(activity, "playerView");
        assertEquals(View.GONE, player.findViewById(R.id.player_dock).getVisibility());
        activity.onBackPressed();
        assertTrue(activity.isFinishing());
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    @Test public void scopedBackWithUnavailableOriginUsesBoundedFade() {
        VideoDetailActivity activity = watch(ShowsWatchActivity.class, item("1"), item("2"));
        activity.getSharedPreferences("app_prefs", 0).edit()
                .putBoolean("immersive_motion_enabled", true).commit();
        assertTrue(ZeroChillMotion.animationsEnabled(activity));
        activity.onBackPressed();
        org.robolectric.shadows.ShadowLooper.idleMainLooper(180, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertTrue("Missing artwork must finish after its fallback fade", activity.isFinishing());
        assertTrue(ReflectionHelpers.<Boolean>getField(activity, "showsSavedOnExit"));
        activity.onBackPressed(); // Saved-on-exit guard remains idempotent.
        assertTrue(activity.isFinishing());
    }

    @Test public void backExitsDirectlyAfterSelectionsWithoutRelatedHistory() {
        VideoDetailActivity activity = watch(item("1"), item("2"), item("3"));
        AtomicInteger mediaSwaps = new AtomicInteger();
        AtomicInteger releases = new AtomicInteger();
        java.util.List<Long> soughtPositions = new java.util.ArrayList<>();
        activity.getSharedPreferences("player_positions", 0).edit()
                .putLong("position_" + Integer.toHexString(item("2").url.hashCode()), 45_000L).commit();
        ExoPlayer engine = (ExoPlayer) Proxy.newProxyInstance(ExoPlayer.class.getClassLoader(),
                new Class<?>[]{ExoPlayer.class}, (proxy, method, args) -> {
                    if (method.getName().equals("setMediaSource")) mediaSwaps.incrementAndGet();
                    if (method.getName().equals("release")) releases.incrementAndGet();
                    if (method.getName().equals("seekTo")) soughtPositions.add((Long) args[0]);
                    if (method.getName().equals("getPlaybackState")) return Player.STATE_READY;
                    if (method.getName().equals("getCurrentPosition")) return 12_000L;
                    if (method.getName().equals("getDuration")) return 100_000L;
                    if (method.getName().equals("getPlaybackParameters")) return new PlaybackParameters(1f);
                    if (method.getReturnType() == boolean.class) return false;
                    if (method.getReturnType() == int.class) return 0;
                    if (method.getReturnType() == long.class) return 0L;
                    if (method.getReturnType() == float.class) return 1f;
                    return null;
                });
        ReflectionHelpers.setField(activity, "player", engine);
        ReflectionHelpers.setField(activity, "mediaUrl", "content://example.test/media/1");
        Object surface = ((PlayerView) ReflectionHelpers.getField(activity, "playerView")).getVideoSurfaceView();
        ReflectionHelpers.setField(activity, "deferredShowsResolve", true);
        ReflectionHelpers.setField(activity, "deferredShowsResolveGeneration", 5);
        View retry = ReflectionHelpers.getField(activity, "showsRetry");
        retry.setVisibility(View.VISIBLE);
        activity.acceptShowsResolved(item("2"), new CrazyShitRepository.StreamInfo(
                "content://example.test/media/2", item("2").url, "Episode 2"));
        assertFalse(ReflectionHelpers.<Boolean>getField(activity, "deferredShowsResolve"));
        assertTrue(ReflectionHelpers.<Integer>getField(activity, "deferredShowsResolveGeneration") > 5);
        assertEquals(View.GONE, retry.getVisibility());
        activity.acceptShowsResolved(item("3"), new CrazyShitRepository.StreamInfo(
                "content://example.test/media/3", item("3").url, "Episode 3"));
        assertEquals(2, mediaSwaps.get());
        assertEquals(0, releases.get());
        assertTrue("Related selection must retain existing resume behavior", soughtPositions.contains(45_000L));
        assertSame(engine, ReflectionHelpers.getField(activity, "player"));
        assertSame(surface, ((PlayerView) ReflectionHelpers.getField(activity, "playerView")).getVideoSurfaceView());
        assertNull(shadowOf(activity).getNextStartedActivity());
        assertFalse(activity.isFinishing());
        ReflectionHelpers.callInstanceMethod(activity, "handleBack");
        assertTrue(activity.isFinishing());
        assertTrue(((java.util.ArrayDeque<?>) ReflectionHelpers.getField(activity, "relatedHistory")).isEmpty());
    }

    @Test @Config(qualifiers = "w800dp-h360dp-land-mdpi")
    public void endScreenReplacesTransportAndNeverMovesPictureWhileRotating() throws Exception {
        NativeContentItem next = new NativeContentItem("media", "Episode 2 · Across the Valley and into the Mountains Before Dawn",
                "https://example.test/2", "", "", "", "");
        WatchProbe activity = probe(item("1"), next);
        ReflectionHelpers.setField(activity, "recoveryResumed", true);
        orient(activity, Configuration.ORIENTATION_LANDSCAPE);
        render(activity, 800, 360, "shows-watch-before-end.png");
        View surface = ReflectionHelpers.<PlayerView>getField(activity, "playerView").getVideoSurfaceView();
        android.graphics.Rect original = bounds(surface);
        View controls = ReflectionHelpers.getField(activity, "fullscreenOverlay");
        controls.findViewById(R.id.shows_queue).performClick();
        ReflectionHelpers.callInstanceMethod(activity, "startShowsCountdown");
        ShowsUpNextView overlay = ReflectionHelpers.getField(activity, "showsNextOverlay");
        overlay.animate().cancel();
        overlay.setAlpha(1f);
        render(activity, 800, 360, "shows-watch-end.png");
        assertEquals(View.VISIBLE, overlay.getVisibility());
        assertEquals(View.GONE, controls.getVisibility());
        assertFalse(ReflectionHelpers.<ShowsLandscapeMotion>getField(activity,"showsLandscapeMotion").isOpen());
        assertEquals(original, bounds(surface));
        assertEquals(next.title, overlay.title.getText().toString());
        assertTrue(overlay.artwork.getWidth() > 200);
        assertTrue(overlay.play.getHeight() >= 48);
        assertTrue(overlay.cancel.getLeft() > overlay.play.getRight());
        assertTrue(overlay.title.getBottom() < overlay.play.getTop());
        orient(activity, Configuration.ORIENTATION_PORTRAIT);
        render(activity, 320, 650, "shows-watch-end-compact.png");
        assertTrue(overlay.play.getBottom() <= overlay.getHeight());
        assertTrue(overlay.cancel.getRight() <= overlay.getWidth());
        assertTrue(overlay.title.getBottom() < overlay.play.getTop());
        assertTrue(overlay.artwork.getWidth() > 0);
        orient(activity, Configuration.ORIENTATION_LANDSCAPE);
        render(activity, 640, 285, "shows-watch-end-rotated.png");
        activity.onBackPressed();
        assertEquals(View.GONE, overlay.getVisibility());
        assertEquals(View.VISIBLE, controls.getVisibility());
        assertFalse(activity.isFinishing());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
        assertNull(activity.dispatched);
    }

    @Test public void endScreenLargeTextKeepsActionsReachableOverShortVideo() throws Exception {
        VideoDetailActivity activity = watch(item("1"), item("2"));
        ShowsUpNextView end = ReflectionHelpers.getField(activity, "showsNextOverlay");
        ReflectionHelpers.setField(activity, "recoveryResumed", true);
        orient(activity, Configuration.ORIENTATION_PORTRAIT);
        ReflectionHelpers.callInstanceMethod(activity, "startShowsCountdown");
        end.animate().cancel();
        end.setAlpha(1f);
        end.tick(2500L);
        for (int i = 0; i < end.getChildCount(); i++) {
            if (end.getChildAt(i) instanceof android.widget.TextView label && label != end.title)
                label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, label.getTextSize() * 1.35f);
        }
        render(activity, 320, 664, "shows-watch-end-large.png");
        assertTrue(end.play.getHeight() >= 48);
        assertTrue(end.play.getBottom() <= end.getHeight());
        assertTrue(end.cancel.getLeft() > end.play.getRight());
        assertTrue(end.title.getBottom() < end.play.getTop());
    }

    @Test public void playNowAdvancesOnceWithoutWaitingForTheTimer() {
        WatchProbe activity = probe(item("1"), item("2"));
        ReflectionHelpers.setField(activity, "recoveryResumed", true);
        ReflectionHelpers.callInstanceMethod(activity, "startShowsCountdown");
        ShowsUpNextView overlay = ReflectionHelpers.getField(activity, "showsNextOverlay");
        overlay.play.performClick();
        assertEquals(item("2").url, activity.dispatched.url);
        activity.dispatched = null;
        overlay.play.performClick();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
        assertNull(activity.dispatched);
    }

    @Test public void countdownCanBeCancelledAndLastEpisodeHasNoCountdown() {
        WatchProbe activity = probe(item("1"), item("2"));
        ReflectionHelpers.setField(activity, "recoveryResumed", true);
        ReflectionHelpers.callInstanceMethod(activity, "startShowsCountdown");
        assertNotNull(ReflectionHelpers.getField(activity, "showsCountdownItem"));
        ReflectionHelpers.callInstanceMethod(activity, "cancelShowsCountdown");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
        assertNull(activity.dispatched);
        ReflectionHelpers.callInstanceMethod(activity, "startShowsCountdown");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
        assertEquals(item("2").url, activity.dispatched.url);
        assertNull(ReflectionHelpers.getField(activity, "showsCountdownItem"));
        ReflectionHelpers.setField(activity, "pageUrl", item("2").url);
        ReflectionHelpers.callInstanceMethod(activity, "startShowsCountdown");
        assertNull(ReflectionHelpers.getField(activity, "showsCountdownItem"));
    }

    @Test public void queuedPlayNextOverridesSequenceAndCancelClearsTheQueue() {
        WatchProbe activity = probe(item("1"), item("2"));
        ReflectionHelpers.setField(activity, "recoveryResumed", true);
        VideoDetailActivity.setShowsPlayNext(activity, item("9"), "efukt", "series");
        ReflectionHelpers.callInstanceMethod(activity, "startShowsCountdown");
        NativeContentItem next = ReflectionHelpers.getField(activity, "showsCountdownItem");
        assertEquals(item("9").url, next.url);
        ShowsUpNextView overlay = ReflectionHelpers.getField(activity, "showsNextOverlay");
        overlay.cancel.performClick();
        assertNull(VideoDetailActivity.pendingShowsNext(activity, item("1").url));
        assertNull(ReflectionHelpers.getField(activity, "showsCountdownItem"));
    }

    @Test public void savedSelectionAndPlaybackPreferencesRestoreWithoutHistoryChain() {
        VideoDetailActivity activity = watch(item("1"), item("2"));
        ReflectionHelpers.setField(activity, "mediaUrl", "content://example.test/media/2");
        ReflectionHelpers.setField(activity, "pageUrl", item("2").url);
        ReflectionHelpers.setField(activity, "showsCompleted", true);
        ReflectionHelpers.setField(activity, "showsRestoreVolume", 0f);
        ReflectionHelpers.setField(activity, "showsRestoreSpeed", 1.5f);
        ReflectionHelpers.setField(activity, "relatedFeedUrl", "https://example.test/series");
        ReflectionHelpers.callInstanceMethod(activity, "applyOrientation",
                ReflectionHelpers.ClassParameter.from(int.class, Configuration.ORIENTATION_PORTRAIT));
        Bundle saved = new Bundle();
        activity.onSaveInstanceState(saved);
        VideoDetailActivity restored = watch(item("1"), item("2"));
        ReflectionHelpers.callInstanceMethod(restored, "restoreShowsState",
                ReflectionHelpers.ClassParameter.from(Bundle.class, saved));
        assertEquals(item("2").url, ReflectionHelpers.getField(restored, "pageUrl"));
        assertEquals("content://example.test/media/2", ReflectionHelpers.getField(restored, "mediaUrl"));
        assertTrue(ReflectionHelpers.getField(restored, "showsCompleted"));
        assertEquals(0f, (float) ReflectionHelpers.getField(restored, "showsRestoreVolume"), 0f);
        assertEquals(1.5f, (float) ReflectionHelpers.getField(restored, "showsRestoreSpeed"), 0f);
        assertEquals("https://example.test/series", ReflectionHelpers.getField(restored, "relatedFeedUrl"));
        ShowsWatchSession restoredContext = ReflectionHelpers.getField(restored, "showsSession");
        assertEquals("Season 1", restoredContext.label);
        assertEquals(2, restoredContext.items.size());
    }
}
