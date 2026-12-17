package com.webapp.crazyshit;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import androidx.viewpager2.widget.ViewPager2;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class DownloadProgressStripTest {
    @Test public void extensionPreservesPageAndDockBottomInBothFoldStates() {
        ActivityController<NativeMainActivity> host = BottomNavigationInsetsTest.createActivity();
        try {
            NativeMainActivity activity = host.get();
            activity.getSharedPreferences("app_prefs", 0).edit()
                    .putBoolean("immersive_motion_enabled", false).apply();
            FrostedNavigationLayout shell = ReflectionHelpers.getField(activity, "shell");
            ZeroChillBottomNavigationView dock = ReflectionHelpers.getField(activity, "bottomNavigation");
            ViewPager2 pager = ReflectionHelpers.getField(activity, "primaryPager");
            DownloadProgressStrip strip = ReflectionHelpers.getField(activity, "downloadProgressStrip");
            shell.dispatchApplyWindowInsets(BottomNavigationInsetsTest.systemInsets(activity, 24));
            for (float fold : new float[]{0f, 1f}) {
                dock.setCollapseProgressForTest(fold);
                BottomNavigationInsetsTest.layoutShell(shell);
                int bottom = dock.getBottom();
                int baseTop = dock.getTop();
                int pageHeight = pager.getHeight();
                int pageTop = pager.getTop();
                int pageBottom = pager.getBottom();
                int occupied = occupied(dock);
                ReflectionHelpers.callInstanceMethod(strip, "setContent",
                        ReflectionHelpers.ClassParameter.from(String.class, "64% Downloading"),
                        ReflectionHelpers.ClassParameter.from(int.class, 64),
                        ReflectionHelpers.ClassParameter.from(boolean.class, false),
                        ReflectionHelpers.ClassParameter.from(boolean.class, true));
                BottomNavigationInsetsTest.layoutShell(shell);
                int extension = dock.downloadExtensionHeight();
                assertTrue(extension > 0);
                assertEquals("64% Downloading", dock.downloadLabelForTest());
                assertEquals(bottom, dock.getBottom());
                assertEquals(baseTop - extension, dock.getTop());
                assertEquals(occupied, occupied(dock));
                assertEquals(pageHeight, pager.getHeight());
                assertEquals(pageTop, pager.getTop());
                assertEquals(pageBottom, pager.getBottom());
                dock.setAlpha(0f);
                strip.syncChrome();
                BottomNavigationInsetsTest.layoutShell(shell);
                assertEquals(0, dock.downloadExtensionHeight());
                assertNull(dock.downloadLabelForTest());
                assertEquals(baseTop, dock.getTop());
                dock.setAlpha(1f);
                strip.syncChrome();
                assertTrue(dock.downloadExtensionHeight() > 0);
                strip.pause();
                BottomNavigationInsetsTest.layoutShell(shell);
                assertEquals(0, dock.downloadExtensionHeight());
                assertEquals(occupied, occupied(dock));
                assertEquals(pageHeight, pager.getHeight());
                strip.resume();
            }
        } finally { host.pause().stop().destroy(); }
    }

    @Test public void foldChangesDoNotDoubleCountDownloadExtension() {
        ActivityController<NativeMainActivity> host = BottomNavigationInsetsTest.createActivity();
        try {
            NativeMainActivity activity = host.get();
            ZeroChillBottomNavigationView dock = ReflectionHelpers.getField(activity, "bottomNavigation");
            dock.setCollapseProgressForTest(0f);
            int occupied = occupied(dock);
            dock.showDownload("Downloading", 43, false, true, true, () -> {}, false);
            int extra = dock.downloadExtensionHeight();
            assertTrue(extra > 0);
            dock.setCollapseProgressForTest(1f);
            assertEquals(extra, dock.downloadExtensionHeight());
            assertEquals(occupied, occupied(dock));
            dock.setCollapseProgressForTest(0f);
            dock.showDownload(null, -1, false, false, false, null, false);
            assertEquals(0, dock.downloadExtensionHeight());
            assertEquals(occupied, occupied(dock));
        } finally { host.pause().stop().destroy(); }
    }

    @Test public void acceptedDownloadClearsOnlyDownloadPreparationOnMainDock() {
        ActivityController<NativeMainActivity> host = BottomNavigationInsetsTest.createActivity();
        NativeMainActivity activity = host.get();
        try {
            FrostedNavigationLayout shell = ReflectionHelpers.getField(activity, "shell");
            BottomNavigationInsetsTest.layoutShell(shell);
            ZeroChillToast.onResumed(activity);
            assertTrue(activity.canPresentDownloadDock());
            ZeroChillToast.downloadPreparing(activity, "Preparing download…");
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            assertEquals("Preparing download…",
                    ReflectionHelpers.getStaticField(ZeroChillToast.class, "visibleText"));
            ZeroChillToast.downloadAccepted(activity, "Fast download started in Downloads.");
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            assertNull(ReflectionHelpers.getStaticField(ZeroChillToast.class, "visibleText"));
            ZeroChillToast.makeText(activity, "Unrelated error", ZeroChillToast.LENGTH_SHORT).show();
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            ZeroChillToast.downloadAccepted(activity, "Fast download started in Downloads.");
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            assertEquals("Unrelated error",
                    ReflectionHelpers.getStaticField(ZeroChillToast.class, "visibleText"));
            ZeroChillBottomNavigationView dock = ReflectionHelpers.getField(activity, "bottomNavigation");
            dock.setAlpha(0f);
            ZeroChillToast.downloadAccepted(activity, "Fast download started in Downloads.");
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            assertEquals("Fast download started in Downloads.",
                    ReflectionHelpers.getStaticField(ZeroChillToast.class, "visibleText"));
        } finally {
            ZeroChillToast.onPaused(activity);
            host.pause().stop().destroy();
        }
    }

    private static int occupied(View view) {
        ViewGroup.MarginLayoutParams p = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
        return p.height + p.topMargin + p.bottomMargin;
    }
}
