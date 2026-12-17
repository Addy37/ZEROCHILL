package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.Color;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static com.webapp.crazyshit.ZeroChillPublicProfileUiTest.capture;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, sdk = 35, qualifiers = "w390dp-h844dp-mdpi")
public class CinematicTourTest {
    @Test public void swipesInsideTheFeedAndSwipesAcrossFeaturesHaveSeparateEffects() throws Exception {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            AtomicInteger scene = new AtomicInteger();
            CinematicTourView tour = new CinematicTourView(host, AppearanceTheme.accent(host), 0, scene::set);
            host.setContentView(tour);
            tour.setBackgroundColor(Color.BLACK);
            capture(tour, "tour-preview-feed.png", 390, 650);
            View screen = ReflectionHelpers.getField(tour, "phone");
            screen.performClick();
            assertEquals("ShitTok preview. Play clip", screen.getContentDescription());
            drag(screen, 170, 260, 175, 100);
            assertEquals(0, scene.get());
            assertEquals(1, (int) ReflectionHelpers.getField(screen, "clip"));
            assertEquals("ShitTok preview. Pause clip", screen.getContentDescription());
            drag(screen, 250, 200, 60, 200);
            assertEquals(1, scene.get());
            assertEquals("Shows preview. Resume show", screen.getContentDescription());
            tour.resumeTour();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8));
            assertEquals(1, scene.get());
            tour.pauseTour();
            String[] actions = {"Play clip", "Return to Shows", "See all results", "Show two columns",
                    "Return to Library", "Restore player", "Reset preview"};
            for (int i = 1; i < actions.length; i++) {
                tour.select(i);
                capture(tour, "tour-preview-" + i + ".png", 390, 650);
                screen.performClick();
                assertTrue(screen.getContentDescription().toString().endsWith(actions[i]));
                if (i == 5) capture(tour, "tour-preview-minimized.png", 390, 650);
                screen.performClick();
                assertFalse(screen.getContentDescription().toString().endsWith(actions[i]));
            }
            tour.select(0);
            drag(screen, 90, 120, 210, 120);
            assertEquals(CinematicTourView.SMART_CACHE_SCENE, scene.get());
        }
    }

    @Test @Config(qualifiers = "w320dp-h640dp-mdpi")
    public void pinchResizesGalleryWithoutSwitchingSceneOrTriggeringAnExtraClick() throws Exception {
        RuntimeEnvironment.setFontScale(1.35f);
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            CinematicTourView tour = new CinematicTourView(host, 0xffa879ff, 3, i -> fail());
            host.setContentView(tour);
            tour.setBackgroundColor(Color.BLACK);
            capture(tour, "tour-preview-narrow.png", 320, 460);
            View screen = ReflectionHelpers.getField(tour, "phone");
            assertTrue(screen.getHeight() > 100);
            send(screen, MotionEvent.ACTION_DOWN, 90, 90);
            int second = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
            pinch(screen, MotionEvent.ACTION_POINTER_DOWN | second, 200);
            pinch(screen, MotionEvent.ACTION_MOVE, 150);
            pinch(screen, MotionEvent.ACTION_POINTER_UP | second, 150);
            send(screen, MotionEvent.ACTION_UP, 90, 90);
            assertEquals("OnlyFap preview. Show two columns", screen.getContentDescription());
            capture(tour, "tour-preview-pinched.png", 320, 460);
        } finally {
            RuntimeEnvironment.setFontScale(1f);
        }
    }

    @Test @Config(qualifiers = "w640dp-h320dp-land-mdpi")
    public void rotatedTourKeepsPreviewAndInstructionsSeparateAtLargeType() throws Exception {
        RuntimeEnvironment.setFontScale(1.35f);
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            CinematicTourView tour = new CinematicTourView(host, AppearanceTheme.accent(host),
                    CinematicTourView.SMART_CACHE_SCENE, i -> fail());
            host.setContentView(tour);
            tour.setBackgroundColor(Color.BLACK);
            capture(tour, "tour-preview-landscape.png", 640, 194);
            View screen = ReflectionHelpers.getField(tour, "phone");
            View instructions = ReflectionHelpers.getField(tour, "instructions");
            assertTrue(screen.getHeight() > 80);
            assertTrue(screen.getRight() <= instructions.getLeft());
            assertTrue(instructions.getHeight() > 80);
        } finally {
            RuntimeEnvironment.setFontScale(1f);
        }
    }

    private static void drag(View screen, int x, int y, int toX, int toY) {
        send(screen, MotionEvent.ACTION_DOWN, x, y);
        send(screen, MotionEvent.ACTION_MOVE, toX, toY);
        send(screen, MotionEvent.ACTION_UP, toX, toY);
    }

    private static void send(View screen, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(0, 20, action, x, y, 0);
        try { assertTrue(screen.dispatchTouchEvent(event)); }
        finally { event.recycle(); }
    }

    private static void pinch(View screen, int action, float secondX) {
        MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()};
        props[1].id = 1;
        props[0].id = 0;
        MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()};
        coords[0].x = 90;
        coords[1].x = secondX;
        coords[0].y = coords[1].y = 90;
        MotionEvent event = MotionEvent.obtain(0, 12, action, 2, props, coords, 0, 0, 1, 1, 0, 0, 0, 0);
        try { assertTrue(screen.dispatchTouchEvent(event)); }
        finally { event.recycle(); }
    }
}
