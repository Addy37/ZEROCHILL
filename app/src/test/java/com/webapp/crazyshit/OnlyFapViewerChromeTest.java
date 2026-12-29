package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;
import androidx.media3.common.Player;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import java.lang.reflect.Proxy;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {35, 36}, qualifiers = "w360dp-h800dp-mdpi")
public class OnlyFapViewerChromeTest {
    private static class Actions implements OnlyFapViewerChrome.Actions {
        int close, favorite, playback, fullscreen, more, hide, minimized;
        boolean eligible;
        public boolean canMinimize() { return eligible; }
        public void minimize() { minimized++; }
        public void close() { close++; } public void favorite() { favorite++; }
        public void playback() { playback++; } public void fullscreen() { fullscreen++; }
        public void more(View anchor) { more++; } public void hide() { hide++; }
    }
    private View find(View view, String description) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (description.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), description); if (found != null) return found;
            }
        }
        return null;
    }
    @Test public void photoPillsRetainCloseFavoriteOverflowAndSavedCreatorCallbacks() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        Actions actions = new Actions(); OnlyFapViewerChrome dock = new OnlyFapViewerChrome(host, actions);
        host.setContentView(dock); dock.updateMedia("photo", "Photo title", 2, 7, false);
        find(dock, "Close viewer").performClick(); find(dock, "Favorite media").performClick(); find(dock, "More options").performClick();
        assertEquals(1, actions.close); assertEquals(1, actions.favorite); assertEquals(1, actions.more);
        int[] opens = {0}; dock.setCreatorAction("Creator", () -> opens[0]++);
        assertTrue(find(dock, "Open gallery for Creator").performClick()); assertEquals(1, opens[0]);
        dock.updateFavorite(true); assertNotNull(find(dock, "Unfavorite media"));
        dock.dispose(); host.finish();
    }
    @Test public void photoControlsHaveIndependentGlassSurfacesWithoutAnOuterCapsule() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        OnlyFapViewerChrome dock = new OnlyFapViewerChrome(host, new Actions());
        host.setContentView(dock);
        dock.updateMedia("photo", "Photo title", 3, 1551, false);
        View close = find(dock, "Close viewer");
        View favorite = find(dock, "Favorite media");
        View more = find(dock, "More options");
        ViewGroup row = (ViewGroup) close.getParent();
        assertSame(row, favorite.getParent());
        assertSame(row, more.getParent());
        assertNull(row.getBackground());
        assertEquals(4, row.getChildCount());
        View counter = row.getChildAt(1);
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            assertTrue(child.getBackground() instanceof android.graphics.drawable.LayerDrawable);
            assertEquals(48, child.getLayoutParams().height);
            if (child != counter) assertEquals(48, child.getLayoutParams().width);
            if (i > 0) assertNotSame(row.getChildAt(i - 1).getBackground(), child.getBackground());
        }
        android.widget.TextView count = (android.widget.TextView) find(dock, "Photo title, 3 of 1551");
        assertEquals("3 of 1551", count.getText().toString());
        for (int width : new int[]{280, 320, 360, 550}) {
            dock.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.AT_MOST));
            dock.layout(0, 0, dock.getMeasuredWidth(), dock.getMeasuredHeight());
            assertTrue(counter.getMeasuredWidth() > 0);
            assertTrue(close.getRight() < counter.getLeft());
            assertTrue(counter.getRight() < favorite.getLeft());
            assertTrue(favorite.getRight() < more.getLeft());
        }
        dock.dispose(); host.finish();
    }
    @Test @Config(qualifiers = "ar-rEG-ldrtl-w360dp-h800dp-mdpi")
    public void filmstripIconFollowsTheStartEdgeAndClearsOnSingleItems() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            OnlyFapViewerChrome dock = new OnlyFapViewerChrome(host, new Actions());
            dock.setFilmstrip(index -> null, ignored -> {}, Runnable::run);
            dock.updateMedia("video", "Video", 2, 10000, true);
            host.setContentView(dock);
            android.widget.TextView counter = (android.widget.TextView) find(dock, "Show filmstrip, 2 of 10000");
            assertNotNull(counter);
            assertNull(counter.getCompoundDrawables()[0]);
            assertNotNull(counter.getCompoundDrawables()[2]);
            dock.updateMedia("single", "Single", 1, 1, true);
            assertNull(counter.getCompoundDrawables()[2]);
            assertFalse(counter.isClickable());
            dock.dispose();
        }
    }

    @Test public void videoDockUsesSamePlayerForPlaybackSeekAndFullscreenWithoutCreatingOne() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        Actions actions = new Actions(); OnlyFapViewerChrome dock = new OnlyFapViewerChrome(host, actions);
        host.setContentView(dock); dock.updateMedia("video", "Video", 1, 3, true);
        long[] seek = {-1}; int[] listeners = {0};
        Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getDuration": return 120000L;
                case "getCurrentPosition": return 30000L;
                case "getPlayWhenReady": return true;
                case "getPlaybackState": return Player.STATE_READY;
                case "isCommandAvailable": return true;
                case "seekTo": if (args.length == 1) seek[0] = (long) args[0]; return null;
                case "addListener": listeners[0]++; return null;
                case "removeListener": listeners[0]--; return null;
            }
            if (method.getReturnType() == boolean.class) return false;
            if (method.getReturnType() == int.class) return 0;
            if (method.getReturnType() == long.class) return 0L;
            return null;
        });
        dock.updatePlayer(player); dock.updateOrientation(true, false);
        assertNull(find(dock, "Minimize to Live Dock"));
        actions.eligible = true;
        dock.updatePlayer(player);
        assertTrue(find(dock, "Minimize to Live Dock").performClick());
        assertEquals(1, actions.minimized);
        find(dock, "Pause video").performClick(); find(dock, "Fullscreen").performClick();
        assertEquals(1, actions.playback); assertEquals(1, actions.fullscreen);
        SeekBar bar = (SeekBar) find(dock, "Video position"); assertTrue(bar.isEnabled());
        // Accessibility/keyboard adjustment dispatches the same native seek callback.
        bar.onKeyDown(android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
                new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_RIGHT));
        assertTrue(seek[0] > 30000L);
        dock.updatePlayer(null); assertEquals(0, listeners[0]); assertFalse(bar.isEnabled());
        assertNull(find(dock, "Minimize to Live Dock"));
        dock.dispose(); host.finish();
    }
    @Test public void sharedDockKeepsScrubberAndActionsInOneBottomControlGroup() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        Actions actions = new Actions();
        OnlyFapViewerChrome dock = new OnlyFapViewerChrome(host, actions);
        host.setContentView(dock);
        dock.updateMedia("video", "Example video", 2, 5, true);
        SeekBar scrubber = (SeekBar) find(dock, "Video position");
        View play = find(dock, "Play video");
        assertNotNull(scrubber);
        assertNotNull(play);
        assertSame(scrubber.getParent().getParent(), play.getParent().getParent());
        ViewGroup group = (ViewGroup) play.getParent().getParent();
        View timeline = (View) scrubber.getParent();
        assertTrue(group.indexOfChild(timeline) < group.indexOfChild((View) play.getParent()));
        assertEquals(0, ((android.widget.LinearLayout.LayoutParams) timeline.getLayoutParams()).bottomMargin);
        assertNull(timeline.getBackground());
        assertNull(group.getBackground());
        View capsule = (View) play.getParent();
        assertTrue(capsule.getBackground() instanceof android.graphics.drawable.LayerDrawable);
        assertEquals(56, capsule.getLayoutParams().height);
        android.widget.TextView elapsed = (android.widget.TextView) ((ViewGroup) timeline).getChildAt(0);
        android.widget.TextView total = (android.widget.TextView) ((ViewGroup) timeline).getChildAt(2);
        assertEquals(2f, elapsed.getShadowRadius(), 0.01f);
        assertEquals(2f, total.getShadowRadius(), 0.01f);
        assertEquals(36, scrubber.getLayoutParams().height);
        assertEquals(11, scrubber.getThumb().getIntrinsicHeight());
        assertEquals(AppearanceTheme.accent(host),
                ((android.graphics.drawable.GradientDrawable) scrubber.getThumb()).getColor().getDefaultColor());
        android.graphics.drawable.LayerDrawable track =
                (android.graphics.drawable.LayerDrawable) scrubber.getProgressDrawable();
        assertEquals(2, track.getLayerHeight(0));
        assertEquals(2, track.getLayerHeight(1));
        assertEquals(52, play.getLayoutParams().height);
        play.performClick();
        assertEquals(1, actions.playback);
        dock.updateMedia("photo", "Example photo", 3, 5, false);
        assertNull(find(dock, "Video position"));
        assertNotNull(find(dock, "Favorite media"));
        dock.dispose(); host.finish();
    }

    @Test public void photosWaitForArtworkBeforeIdleHideAndHiddenDockCancelsWork() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        Actions actions = new Actions(); OnlyFapViewerChrome dock = new OnlyFapViewerChrome(host, actions);
        host.setContentView(dock); dock.updateMedia("photo", "Photo", 1, 1, false);
        ShadowLooper.idleMainLooper(3500L, TimeUnit.MILLISECONDS); assertEquals(0, actions.hide);
        dock.artworkReady(); ShadowLooper.idleMainLooper(3300L, TimeUnit.MILLISECONDS); assertEquals(1, actions.hide);
        dock.setVisible(false); dock.artworkReady(); ShadowLooper.idleMainLooper(3500L, TimeUnit.MILLISECONDS);
        assertEquals(1, actions.hide); dock.dispose(); host.finish();
    }
    @Test public void openVideoMenuHoldsHideAcrossPlayerEventsAndDismissalRestartsIt() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        Actions actions = new Actions(); OnlyFapViewerChrome dock = new OnlyFapViewerChrome(host, actions);
        host.setContentView(dock); dock.updateMedia("video", "Video", 1, 1, true);
        Player.Listener[] listener = {null}; int[] listeners = {0};
        Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getDuration": return 120000L;
                case "getCurrentPosition": return 30000L;
                case "getPlayWhenReady": return true;
                case "getPlaybackState": return Player.STATE_READY;
                case "isCommandAvailable": return true;
                case "addListener": listener[0] = (Player.Listener) args[0]; listeners[0]++; return null;
                case "removeListener": listeners[0]--; return null;
            }
            if (method.getReturnType() == boolean.class) return false;
            if (method.getReturnType() == int.class) return 0;
            if (method.getReturnType() == long.class) return 0L;
            return null;
        });
        dock.updatePlayer(player); dock.setMenuOpen(true);
        listener[0].onEvents(player, null);
        ShadowLooper.idleMainLooper(6000L, TimeUnit.MILLISECONDS);
        assertEquals(0, actions.hide);
        dock.setMenuOpen(false);
        ShadowLooper.idleMainLooper(3300L, TimeUnit.MILLISECONDS);
        assertEquals(1, actions.hide);
        dock.setMenuOpen(true); dock.hold(); dock.dispose();
        listener[0].onEvents(player, null);
        dock.setMenuOpen(false); dock.setVisible(true);
        ShadowLooper.idleMainLooper(6000L, TimeUnit.MILLISECONDS);
        assertEquals(1, actions.hide); assertEquals(0, listeners[0]);
        assertFalse((Boolean) org.robolectric.util.ReflectionHelpers.getField(dock, "menuHeld"));
        assertFalse((Boolean) org.robolectric.util.ReflectionHelpers.getField(dock, "held"));
        host.finish();
    }
    @Test public void photoMenuDismissalRearmsIdleHideButReturnHoldRemainsIndependent() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        Actions actions = new Actions(); OnlyFapViewerChrome dock = new OnlyFapViewerChrome(host, actions);
        host.setContentView(dock); dock.updateMedia("photo", "Photo", 1, 1, false);
        dock.artworkReady(); dock.setMenuOpen(true);
        ShadowLooper.idleMainLooper(6000L, TimeUnit.MILLISECONDS); assertEquals(0, actions.hide);
        dock.setMenuOpen(false);
        ShadowLooper.idleMainLooper(3300L, TimeUnit.MILLISECONDS); assertEquals(1, actions.hide);
        dock.hold(); dock.setMenuOpen(true); dock.setMenuOpen(false);
        ShadowLooper.idleMainLooper(6000L, TimeUnit.MILLISECONDS); assertEquals(1, actions.hide);
        dock.dispose(); host.finish();
    }
    @Test public void lifecycleHideCancelsInterruptedScrubAndRestoresPlaybackSyncAndIdleTimer() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        Actions actions = new Actions(); OnlyFapViewerChrome dock = new OnlyFapViewerChrome(host, actions);
        host.setContentView(dock); dock.updateMedia("video", "Video", 1, 1, true);
        Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getDuration": return 120000L;
                case "getCurrentPosition": return 60000L;
                case "getPlayWhenReady": return true;
                case "getPlaybackState": return Player.STATE_READY;
                case "isCommandAvailable": return true;
            }
            if (method.getReturnType() == boolean.class) return false;
            if (method.getReturnType() == int.class) return 0;
            if (method.getReturnType() == long.class) return 0L;
            return null;
        });
        dock.updatePlayer(player);
        org.robolectric.util.ReflectionHelpers.setField(dock, "scrubbing", true);
        dock.hold(); dock.setMenuOpen(true);
        SeekBar bar = (SeekBar) find(dock, "Video position"); bar.setProgress(10);
        dock.setVisible(false); dock.setVisible(true);
        assertFalse((Boolean) org.robolectric.util.ReflectionHelpers.getField(dock, "scrubbing"));
        assertFalse((Boolean) org.robolectric.util.ReflectionHelpers.getField(dock, "held"));
        assertFalse((Boolean) org.robolectric.util.ReflectionHelpers.getField(dock, "menuHeld"));
        assertEquals(500, bar.getProgress());
        ShadowLooper.idleMainLooper(3300L, TimeUnit.MILLISECONDS); assertEquals(1, actions.hide);
        dock.dispose(); host.finish();
    }
    @Test public void positionClockSleepsOnPausedVideoAndPhotosAndRestartsOnPlay() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        OnlyFapViewerChrome dock = new OnlyFapViewerChrome(host, new Actions());
        host.setContentView(dock);
        dock.updateMedia("clip", "Clip", 2, 4, true);
        int[] reads = {0};
        boolean[] playing = {false};
        Player.Listener[] listener = {null};
        Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getDuration": return 90000L;
                case "getCurrentPosition": reads[0]++; return 9000L;
                case "getPlayWhenReady": return playing[0];
                case "getPlaybackState": return Player.STATE_READY;
                case "isCommandAvailable": return true;
                case "addListener": listener[0] = (Player.Listener) args[0]; return null;
                default: return null;
            }
        });
        dock.updatePlayer(player);
        int paused = reads[0];
        ShadowLooper.idleMainLooper(1000L, TimeUnit.MILLISECONDS);
        assertEquals(paused, reads[0]);
        playing[0] = true;
        listener[0].onEvents(player, null);
        int started = reads[0];
        ShadowLooper.idleMainLooper(1000L, TimeUnit.MILLISECONDS);
        assertTrue(reads[0] > started);
        dock.updateMedia("photo", "Photo", 3, 4, false);
        int photo = reads[0];
        ShadowLooper.idleMainLooper(1000L, TimeUnit.MILLISECONDS);
        assertEquals(photo, reads[0]);
        dock.dispose();
        host.finish();
    }

    @Test public void clockSupportsHoursAndNativeDockFitsSmallLandscape() {
        assertEquals("0:00", OnlyFapViewerChrome.clock(-1)); assertEquals("1:01:01", OnlyFapViewerChrome.clock(3661000));
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        OnlyFapViewerChrome dock = new OnlyFapViewerChrome(host, new Actions());
        dock.updateMedia("video", "A long title", 9, 20, true); dock.updateOrientation(true, true);
        dock.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.AT_MOST));
        dock.layout(0, 0, dock.getMeasuredWidth(), dock.getMeasuredHeight());
        assertTrue(dock.getMeasuredHeight() < 130); assertEquals(320, dock.getMeasuredWidth());
        assertNotNull(find(dock, "Exit fullscreen")); dock.dispose(); host.finish();
    }
}
