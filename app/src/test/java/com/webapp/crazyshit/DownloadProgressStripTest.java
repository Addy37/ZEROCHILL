package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class DownloadProgressStripTest {
    @Test public void stripIsAnOverlayAndHidesWithNavigation() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(host);
        FrameLayout dock = new FrameLayout(host);
        root.addView(dock, new FrameLayout.LayoutParams(320, 60));
        host.setContentView(root);
        root.layout(0, 0, 400, 800);
        dock.layout(40, 730, 360, 790);
        host.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).apply();
        DownloadProgressStrip strip = new DownloadProgressStrip(host, root, dock, () -> true);
        try {
            ReflectionHelpers.setField(strip, "resumed", true);
            ReflectionHelpers.callInstanceMethod(strip, "setContent",
                    ReflectionHelpers.ClassParameter.from(String.class, "64% Downloading"),
                    ReflectionHelpers.ClassParameter.from(int.class, 64),
                    ReflectionHelpers.ClassParameter.from(boolean.class, false),
                    ReflectionHelpers.ClassParameter.from(boolean.class, true));
            View bar = ReflectionHelpers.getField(strip, "bar");
            assertEquals(View.VISIBLE, bar.getVisibility());
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) bar.getLayoutParams();
            assertEquals(320, params.width);
            assertTrue(params.topMargin + params.height <= dock.getTop());
            assertEquals(730, dock.getTop());
            assertEquals(790, dock.getBottom());
            dock.setAlpha(0f);
            strip.syncChrome();
            assertEquals(View.GONE, bar.getVisibility());
            dock.setAlpha(1f);
            strip.syncChrome();
            assertEquals(View.VISIBLE, bar.getVisibility());
            strip.pause();
            assertEquals(View.GONE, bar.getVisibility());
        } finally { strip.close(); }
    }
}
