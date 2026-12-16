package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.TextView;
import androidx.core.graphics.Insets;
import androidx.core.view.WindowInsetsCompat;
import androidx.media3.common.Player;
import androidx.media3.common.FlagSet;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerControlView;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.TimeBar;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w800dp-h360dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShowsFullscreenControlsTest {
    private Activity host() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        return activity;
    }

    private PlayerView view(Activity activity) {
        PlayerView view = (PlayerView) activity.getLayoutInflater().inflate(
                R.layout.view_shows_fullscreen_player, null);
        activity.setContentView(view);
        return view;
    }

    private Player player(AtomicBoolean playing) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
                new Class<?>[] { Player.class }, (proxy, method, args) -> {
                    if (method.getName().equals("isPlaying")) return playing.get();
                    if (method.getName().equals("getPlayWhenReady")) return playing.get();
                    if (method.getName().equals("getPlaybackState")) return Player.STATE_READY;
                    if (method.getName().equals("getDuration")) return 28000L;
                    if (method.getName().equals("getCurrentPosition")) return 3000L;
                    if (method.getReturnType() == boolean.class) return false;
                    if (method.getReturnType() == int.class) return 0;
                    if (method.getReturnType() == long.class) return 0L;
                    if (method.getReturnType() == float.class) return 0f;
                    return null;
                });
    }

    @Test public void scrubAndPauseKeepControlsVisibleAndPipCancelsHide() {
        Activity host = host();
        PlayerView view = view(host);
        ShowsFullscreenControls controls = new ShowsFullscreenControls(view);
        AtomicBoolean playing = new AtomicBoolean(true);
        controls.bind(player(playing));
        controls.show();
        assertEquals(View.VISIBLE, view.findViewById(androidx.media3.ui.R.id.exo_center_controls).getVisibility());
        TimeBar bar = view.findViewById(androidx.media3.ui.R.id.exo_progress);
        Set<TimeBar.OnScrubListener> listeners = ReflectionHelpers.getField(bar, "listeners");
        for (TimeBar.OnScrubListener listener : listeners) listener.onScrubStart(bar, 14000L);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2600));
        assertTrue(controls.isVisible());
        assertEquals("-0:14", ((TextView) view.findViewById(R.id.shows_remaining)).getText().toString());
        for (TimeBar.OnScrubListener listener : listeners) listener.onScrubStop(bar, 14000L, false);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2600));
        assertFalse(controls.isVisible());
        assertFalse(view.isControllerFullyVisible());
        controls.show();
        assertEquals(1f, view.findViewById(R.id.shows_fullscreen_chrome).getAlpha(), 0f);
        playing.set(false);
        controls.show();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3000));
        assertTrue(controls.isVisible());
        assertEquals(View.VISIBLE, view.findViewById(androidx.media3.ui.R.id.exo_center_controls).getVisibility());
        controls.suspend(true);
        assertFalse(view.isControllerFullyVisible());
        controls.suspend(false);
        assertTrue(view.isControllerFullyVisible());
        controls.release();
        host.finish();
    }

    @Test public void autoplayChromeCanHideWhileBufferingButNotWhenPausedOrEnded() {
        assertTrue(ShowsFullscreenControls.shouldAutoHide(true, Player.STATE_BUFFERING));
        assertTrue(ShowsFullscreenControls.shouldAutoHide(true, Player.STATE_READY));
        assertFalse(ShowsFullscreenControls.shouldAutoHide(false, Player.STATE_READY));
        assertFalse(ShowsFullscreenControls.shouldAutoHide(true, Player.STATE_ENDED));
    }

    @Test public void landscapeTimerDefersForInteractionAndPausedTapKeepsControlsUsable() {
        Activity host = host();
        PlayerView view = view(host);
        ShowsFullscreenControls controls = new ShowsFullscreenControls(view);
        ArrayList<Boolean> visibility = new ArrayList<>();
        controls.setShowsLandscapeMode(true);
        controls.setLandscapeVisibilityListener(visibility::add);
        AtomicBoolean playing = new AtomicBoolean(true);
        controls.bind(player(playing));
        controls.holdInteraction(true);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3000));
        assertTrue(controls.isVisible());
        controls.holdInteraction(false);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2400));
        assertTrue(controls.isVisible());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
        assertFalse(controls.isVisible());
        controls.onVideoTap();
        assertTrue(controls.isVisible());
        assertTrue(visibility.contains(false));
        playing.set(false);
        controls.onVideoTap();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3000));
        assertTrue(controls.isVisible());
        controls.release();
        host.finish();
    }

    @Test public void legacyPausedPlayerStillTogglesControlsOnTap() {
        Activity host = host();
        PlayerView view = view(host);
        ShowsFullscreenControls controls = new ShowsFullscreenControls(view);
        controls.bind(player(new AtomicBoolean(false)));
        controls.onVideoTap();
        assertFalse(controls.isVisible());
        controls.onVideoTap();
        assertTrue(controls.isVisible());
        controls.release();
        host.finish();
    }

    @Test public void showsSurfaceTapTogglesImmediatelyWhileLegacyGestureWaitsForConfirmation() {
        Activity host = host();
        PlayerView view = view(host);
        ShowsFullscreenControls controls = new ShowsFullscreenControls(view);
        Player player = player(new AtomicBoolean(true));
        controls.bind(player);
        FullscreenVideoGestures shows = new FullscreenVideoGestures(view,
                () -> player, controls::onVideoTap, () -> true, true, () -> {});
        long time = android.os.SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, 30, 30, 0);
        MotionEvent up = MotionEvent.obtain(time, time + 40, MotionEvent.ACTION_UP, 30, 30, 0);
        shows.onTouch(view, down);
        shows.onTouch(view, up);
        assertFalse("Shows tap should not wait for double-tap timeout", controls.isVisible());
        controls.show();
        FullscreenVideoGestures legacy = new FullscreenVideoGestures(view,
                () -> player, controls::onVideoTap, () -> true);
        legacy.onTouch(view, down);
        legacy.onTouch(view, up);
        assertTrue("Legacy tap waits for confirmation", controls.isVisible());
        down.recycle();
        up.recycle();
        controls.release();
        host.finish();
    }

    @Test public void idleHidesTapRestoresAndUnrelatedPlayerEventsDoNotExtendTimeout() {
        Activity host = host();
        PlayerView view = view(host);
        ShowsFullscreenControls controls = new ShowsFullscreenControls(view);
        Player player = player(new AtomicBoolean(true));
        controls.bind(player);
        assertTrue(controls.isVisible());
        Player.Listener listener = ReflectionHelpers.getField(controls, "listener");
        for (int i = 0; i < 5; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            listener.onEvents(player, new Player.Events(new FlagSet.Builder()
                    .add(Player.EVENT_MEDIA_METADATA_CHANGED).build()));
        }
        assertFalse(controls.isVisible());
        assertFalse(view.isControllerFullyVisible());
        controls.onVideoTap();
        assertTrue(controls.isVisible());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2600));
        assertFalse(controls.isVisible());
        assertFalse(view.isControllerFullyVisible());
        controls.release();
        host.finish();
    }

    @Test public void everyHudButtonRestartsIdleTimerWithoutConsumingItsAction() {
        Activity host = host();
        PlayerView view = view(host);
        ShowsFullscreenControls controls = new ShowsFullscreenControls(view);
        controls.bind(player(new AtomicBoolean(true)));
        for (int id : new int[] { R.id.player_back, R.id.player_menu, R.id.shows_save,
                R.id.shows_download, R.id.shows_share, R.id.shows_like,
                R.id.shows_fullscreen_toggle, androidx.media3.ui.R.id.exo_play_pause }) {
            View button = view.findViewById(id);
            button.setVisibility(View.VISIBLE);
            AtomicBoolean clicked = new AtomicBoolean();
            button.setOnClickListener(v -> clicked.set(true));
            controls.show();
            view.findViewById(androidx.media3.ui.R.id.exo_center_controls).setVisibility(View.VISIBLE);
            layout(view, 800, 360);
            // The proxy only supplies timing state, so Media3 disables its playback button.
            // Enable the fixture button to exercise the shared touch observer for each action.
            button.setEnabled(true);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1800));
            MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1, 1, 0);
            MotionEvent up = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, 1, 1, 0);
            button.dispatchTouchEvent(down);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2600));
            assertTrue("Held HUD button " + id, controls.isVisible());
            MotionEvent cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 1, 1, 0);
            button.dispatchTouchEvent(cancel);
            cancel.recycle();
            // A normal tap still reaches the button action after a canceled hold.
            button.dispatchTouchEvent(down);
            button.dispatchTouchEvent(up);
            down.recycle();
            up.recycle();
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue("HUD click " + id, clicked.get());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1800));
            assertTrue(controls.isVisible());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800));
            assertFalse(controls.isVisible());
        }
        controls.release();
        host.finish();
    }

    @Test public void seekResetsTimeoutAndExitReleaseAndRebindCancelOldTimers() {
        Activity host = host();
        PlayerView view = view(host);
        ShowsFullscreenControls controls = new ShowsFullscreenControls(view);
        Player oldPlayer = player(new AtomicBoolean(true));
        controls.bind(oldPlayer);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1800));
        Player.Listener listener = ReflectionHelpers.getField(controls, "listener");
        listener.onEvents(oldPlayer, new Player.Events(new FlagSet.Builder()
                .add(Player.EVENT_POSITION_DISCONTINUITY).build()));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1800));
        assertTrue(controls.isVisible());
        controls.suspend(true);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1000));
        controls.suspend(false);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1800));
        assertTrue(controls.isVisible());
        controls.release();
        Player nextPlayer = player(new AtomicBoolean(true));
        controls.bind(nextPlayer);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1800));
        assertTrue(controls.isVisible());
        listener.onEvents(oldPlayer, new Player.Events(new FlagSet.Builder()
                .add(Player.EVENT_POSITION_DISCONTINUITY).build()));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800));
        assertFalse(controls.isVisible());
        controls.release();
        listener.onEvents(nextPlayer, new Player.Events(new FlagSet.Builder()
                .add(Player.EVENT_PLAY_WHEN_READY_CHANGED).build()));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3000));
        assertFalse(controls.isVisible());
        host.finish();
    }

    @Test public void likeControlMirrorsLikeStateAndEnabledState() {
        Activity host = host();
        PlayerView view = view(host);
        ShowsFullscreenControls controls = new ShowsFullscreenControls(view);
        ImageButton like = view.findViewById(R.id.shows_like);
        controls.syncLiked(false, true);
        assertTrue(like.isEnabled());
        assertEquals("Like this video", like.getContentDescription().toString());
        controls.syncLiked(true, false);
        assertFalse(like.isEnabled());
        assertEquals("Unlike this video", like.getContentDescription().toString());
        controls.release();
        host.finish();
    }

    @Test public void showsLandscapeUsesOneActionStripAndTotalDuration() {
        Activity host = host();
        PlayerView view = view(host);
        ShowsFullscreenControls controls = new ShowsFullscreenControls(view);
        controls.bind(player(new AtomicBoolean(true)));
        controls.setShowsLandscapeMode(true);
        assertEquals(View.GONE, view.findViewById(R.id.shows_action_row).getVisibility());
        assertSame(view.findViewById(R.id.shows_progress_row),
                view.findViewById(R.id.shows_fullscreen_toggle).getParent());
        assertEquals("0:28", ((TextView) view.findViewById(R.id.shows_remaining)).getText().toString());
        controls.setShowsLandscapeMode(false);
        assertSame(view.findViewById(R.id.shows_action_row),
                view.findViewById(R.id.shows_fullscreen_toggle).getParent());
        assertEquals("-0:25", ((TextView) view.findViewById(R.id.shows_remaining)).getText().toString());
        controls.release();
        host.finish();
    }

    @Test public void fittedViewportAndControlsRemainSeparateAcrossAspectRatios() throws Exception {
        Activity host = host();
        PlayerView view = view(host);
        ShowsFullscreenControls controls = new ShowsFullscreenControls(view);
        ((TextView) view.findViewById(R.id.player_title)).setText("Shows fullscreen");
        controls.show();
        AspectRatioFrameLayout content = view.findViewById(androidx.media3.ui.R.id.exo_content_frame);
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, view.getResizeMode());
        for (int[] viewport : new int[][] {{800,360}, {360,800}}) {
            for (float ratio : new float[] {4f/3f, 16f/9f, 9f/16f, 2.76f}) {
                content.setAspectRatio(ratio);
                layout(view, viewport[0], viewport[1]);
                assertEquals(ratio, content.getWidth() / (float) content.getHeight(), 0.02f);
                assertEquals(viewport[0], view.getWidth());
                assertEquals(viewport[1], view.getHeight());
                android.view.ViewGroup.MarginLayoutParams barParams = (android.view.ViewGroup.MarginLayoutParams)
                        view.findViewById(androidx.media3.ui.R.id.exo_progress).getLayoutParams();
                barParams.bottomMargin = 24;
                view.findViewById(androidx.media3.ui.R.id.exo_progress).setLayoutParams(barParams);
                assertEquals(0, barParams.bottomMargin);
                View progress = view.findViewById(R.id.shows_progress_row);
                View actions = view.findViewById(R.id.shows_action_row);
                assertTrue(progress.getBottom() <= actions.getTop());
            }
        }
        for (int mode : new int[] {AspectRatioFrameLayout.RESIZE_MODE_FILL, AspectRatioFrameLayout.RESIZE_MODE_ZOOM}) {
            view.setResizeMode(mode);
            assertEquals(mode, content.getResizeMode());
        }
        view.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        for (int[] viewport : new int[][] {{800,360}, {360,800}}) {
            layout(view, viewport[0], viewport[1]);
            File file = new File("build/reports/visual-tests/shows-fullscreen-" + viewport[0] + ".png");
            file.getParentFile().mkdirs();
            Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
            view.draw(new Canvas(bitmap));
            try (FileOutputStream out = new FileOutputStream(file)) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, out); }
        }
        controls.release();
        host.finish();
    }

    @Test public void bothLandscapeCutoutEdgesAndGestureBottomLeaveActionsSafe() {
        Activity host = host();
        PlayerView view = view(host);
        ShowsFullscreenControls controls = new ShowsFullscreenControls(view);
        controls.show();
        for (int cutoutLeft : new int[] {30, 0}) {
            WindowInsetsCompat insets = new WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(cutoutLeft, 0, 30-cutoutLeft, 0))
                    .setInsets(WindowInsetsCompat.Type.mandatorySystemGestures(), Insets.of(0,0,0,20)).build();
            controls.applyInsets(insets);
            View chrome = view.findViewById(R.id.shows_fullscreen_chrome);
            layout(view, 800, 360);
            for (int id : new int[] {R.id.shows_top_scrim, R.id.shows_bottom_scrim}) {
                View shade = chrome.findViewById(id);
                assertEquals(0, shade.getLeft());
                assertEquals(800, shade.getRight());
            }
            for (int id : new int[] {R.id.player_top_controls, R.id.shows_action_row, R.id.shows_progress_row}) {
                View row = chrome.findViewById(id);
                assertEquals(cutoutLeft + (id == R.id.shows_progress_row ? 8 : 0), row.getLeft());
                assertEquals(800 - (30-cutoutLeft) - (id == R.id.shows_progress_row ? 8 : 0), row.getRight());
            }
            FrameLayout.LayoutParams actions = (FrameLayout.LayoutParams) view.findViewById(R.id.shows_action_row).getLayoutParams();
            FrameLayout.LayoutParams progress = (FrameLayout.LayoutParams) view.findViewById(R.id.shows_progress_row).getLayoutParams();
            assertEquals(24, actions.bottomMargin);
            assertEquals(actions.bottomMargin + 48, progress.bottomMargin);
        }
        assertEquals("-0:00", FullscreenPlayerStyle.remaining(3000, -1));
        assertEquals("-0:25", FullscreenPlayerStyle.remaining(3000, 28000));
        controls.release();
        host.finish();
    }

    private void layout(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }
}
