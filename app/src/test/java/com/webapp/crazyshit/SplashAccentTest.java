package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.view.View;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.time.Duration;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35,
        shadows = SplashAccentTest.Preloader.class)
public class SplashAccentTest {
    @Implements(value = ChaosStartupPreloader.class, isInAndroidSdk = false)
    public static class Preloader {
        @Implementation protected static void start(Context context) { }
    }

    @Before public void setup() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("app_prefs", 0).edit().clear().commit();
        StartupWizardPolicy.markComplete(context);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void crossResolvesIntoWhiteFeaturesAndThemedWordmark() throws IOException {
        AppearanceTheme.setAccent(RuntimeEnvironment.getApplication(), AppearanceTheme.Accent.PURPLE);
        try (ActivityController<SplashActivity> controller =
                     Robolectric.buildActivity(SplashActivity.class, new Intent()).create()) {
            OverdriveSplash art = controller.get().findViewById(R.id.splashArt);
            Bitmap cross = render(art, 110, 792, 1760);
            save(cross, "overdrive-x");
            assertTrue("Opening X", containsInk(cross, Color.WHITE, 310, 715, 480, 845));
            assertFalse("Wordmark appeared before impact",
                    containsInk(cross, Color.WHITE, 100, 990, 690, 1090));
            Bitmap impact = render(art, 255, 792, 1760);
            save(impact, "overdrive-impact");
            assertFalse(cross.sameAs(impact));
            Bitmap settled = render(art, 750, 792, 1760);
            save(settled, "overdrive-purple");
            assertTrue("X eye", containsInk(settled, Color.WHITE, 296, 745, 373, 830));
            assertTrue("Right eye", containsInk(settled, Color.WHITE, 413, 740, 504, 830));
            assertTrue("Teeth", containsInk(settled, Color.WHITE, 324, 864, 427, 920));
            assertTrue("ZERO", containsInk(settled, Color.WHITE, 126, 1020, 360, 1096));
            assertTrue("CHILL", containsInk(settled, art.getAccent(), 399, 1000, 670, 1075));
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void savedAccentsReachTheArtwork() throws IOException {
        Bitmap sheet = Bitmap.createBitmap(4 * 320, 2 * 400, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sheet);
        canvas.drawColor(Color.BLACK);
        for (AppearanceTheme.Accent accent : AppearanceTheme.Accent.values()) {
            AppearanceTheme.setAccent(RuntimeEnvironment.getApplication(), accent);
            try (ActivityController<SplashActivity> controller =
                         Robolectric.buildActivity(SplashActivity.class, new Intent()).create()) {
                OverdriveSplash art = controller.get().findViewById(R.id.splashArt);
                assertEquals(accent.color, art.getAccent());
                Bitmap frame = render(art, 750, 320, 400);
                assertTrue(accent.name(), containsInk(frame, accent.color, 160, 255, 274, 283));
                int i = accent.ordinal();
                canvas.drawBitmap(frame, (i % 4) * 320, (i / 4) * 400, null);
            }
        }
        save(sheet, "overdrive-accents");
    }

    private static Bitmap render(OverdriveSplash art, float timeMs, int width, int height) {
        art.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        art.layout(0, 0, width, height);
        art.setElapsedMs(timeMs);
        Bitmap frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        art.draw(new Canvas(frame));
        return frame;
    }

    // Require a solid patch of ink, allowing for gradients and antialiasing.
    private static boolean containsInk(Bitmap frame, int color, int left, int top, int right, int bottom) {
        int count = 0;
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                int pixel = frame.getPixel(x, y);
                if (Math.abs(Color.red(pixel) - Color.red(color)) <= 20
                        && Math.abs(Color.green(pixel) - Color.green(color)) <= 20
                        && Math.abs(Color.blue(pixel) - Color.blue(color)) <= 20
                        && ++count >= 100) return true;
            }
        }
        return false;
    }

    private static void save(Bitmap frame, String name) throws IOException {
        File dir = new File("build/reports/visual-tests");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            assertTrue(frame.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
    }

    @Test public void reducedMotionShowsFinalArtImmediatelyAndKeepsLaunchDeadline() {
        RuntimeEnvironment.getApplication().getSharedPreferences("app_prefs", 0).edit()
                .putBoolean("immersive_motion_enabled", false).commit();
        try (ActivityController<SplashActivity> controller =
                     Robolectric.buildActivity(SplashActivity.class, new Intent()).create()) {
            SplashActivity activity = controller.get();
            OverdriveSplash art = activity.findViewById(R.id.splashArt);
            assertEquals(750f, art.getElapsedMs(), 0f);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(749));
            assertEquals(750f, art.getElapsedMs(), 0f);
            assertFalse(activity.isFinishing());
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
            assertTrue(activity.isFinishing());
        }
    }

    @Test public void launcherHandoffIsMarkedButGenericNotificationIsNot() {
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        assertHandoff(launcher, true);
        assertHandoff(new Intent(), false);
    }

    private static void assertHandoff(Intent incoming, boolean launcher) {
        try (ActivityController<SplashActivity> controller =
                     Robolectric.buildActivity(SplashActivity.class, incoming).setup()) {
            SplashActivity activity = controller.get();
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(750));
            Intent outgoing = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(outgoing);
            assertEquals(NativeMainActivity.class.getName(),
                    outgoing.getComponent().getClassName());
            assertEquals(launcher,
                    outgoing.getBooleanExtra(WhatsNewPolicy.EXTRA_LAUNCHER_ENTRY, !launcher));
        }
    }
}
