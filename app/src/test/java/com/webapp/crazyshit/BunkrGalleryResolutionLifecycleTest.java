package com.webapp.crazyshit;

import android.app.AlertDialog;
import android.app.Application;
import android.app.Dialog;
import android.content.Intent;
import android.os.Looper;
import android.widget.TextView;

import androidx.viewpager2.widget.ViewPager2;

import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35,
        shadows = BunkrGalleryResolutionLifecycleTest.BlockedBunkrPage.class)
public class BunkrGalleryResolutionLifecycleTest {
    private static final String PAGE = "https://bunkr.cr/f/blocked-video";
    private static final String SECOND_PAGE = "https://bunkr.cr/f/second-fixture";
    private static final String MAINTENANCE_PAGE = "https://bunkr.cr/f/maintenance-fixture";
    private static final String PLAYABLE_PAGE = "https://bunkr.cr/f/playable-fixture";
    private static final String PLAYABLE_VIDEO = "https://legacy.cdn.cr/movie.mp4";

    @Implements(value = Jsoup.class, isInAndroidSdk = false)
    public static class BlockedBunkrPage {
        static CountDownLatch entered;
        static CountDownLatch release;
        static CountDownLatch secondEntered;
        static CountDownLatch secondRelease;

        @Implementation protected static Connection connect(String url) {
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                        if ("get".equals(method.getName())) {
                            if (url.endsWith("/f/maintenance-fixture")) {
                                return Jsoup.parse(BunkrResolutionTest.MAINTENANCE_FILE_PAGE, url);
                            }
                            if (SECOND_PAGE.equals(url)) {
                                secondEntered.countDown();
                                try { secondRelease.await(5, TimeUnit.SECONDS); }
                                catch (InterruptedException error) { Thread.currentThread().interrupt(); }
                                throw new IOException("independent second page fixture");
                            }
                            entered.countDown();
                            try {
                                if (!release.await(3, TimeUnit.SECONDS))
                                    throw new IOException("fixture timed out");
                            } catch (InterruptedException error) {
                                Thread.currentThread().interrupt();
                                throw new IOException(error);
                            }
                            if (PLAYABLE_PAGE.equals(url)) {
                                return Jsoup.parse("<h1>Movie</h1><video src='" + PLAYABLE_VIDEO + "'></video>", url);
                            }
                            throw new IOException("fixture resolution failed");
                        }
                        if (method.getReturnType().isInstance(proxy)) return proxy;
                        return null;
                    });
        }
    }

    @Test public void queuedFilteredPageRetryCannotSubmitToTheRetiredWorker() {
        String session = BunkrGallerySessionStore.create("Gallery", "");
        BunkrGallerySessionStore.replace(session, Collections.singletonList(video(PAGE)), 1, true);
        Intent intent = new Intent(RuntimeEnvironment.getApplication(), BunkrGalleryActivity.class)
                .putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, session);
        try (ActivityController<BunkrGalleryActivity> controller =
                     Robolectric.buildActivity(BunkrGalleryActivity.class, intent).create()) {
            BunkrGalleryActivity activity = controller.get();
            BunkrGalleryPagerAdapter adapter = ReflectionHelpers.getField(activity, "adapter");
            assertEquals(1, adapter.getItemCount());
            ReflectionHelpers.setField(activity, "albumUrl", "https://bunkr.cr/a/retry");
            ReflectionHelpers.setField(activity, "endReached", false);
            Runnable retry = ReflectionHelpers.getField(activity, "retryFilteredPage");
            ExecutorService pageIo = ReflectionHelpers.getField(activity, "pageIo");
            pageIo.shutdownNow();
            // The executor shuts down before the framework marks the activity destroyed.
            assertFalse(activity.isFinishing());
            assertFalse(activity.isDestroyed());
            retry.run();
            assertFalse(ReflectionHelpers.getField(activity, "loadingMore"));
        }
    }

    @Test public void tappingMaintenanceFileShowsRetryInGallery() throws Exception {
        BunkrMaintenance.retry(MAINTENANCE_PAGE);
        NativeContentItem item = video(MAINTENANCE_PAGE);
        String session = BunkrGallerySessionStore.create("Gallery", "");
        BunkrGallerySessionStore.replace(session, Collections.singletonList(item), 1, true);
        Intent intent = new Intent(RuntimeEnvironment.getApplication(), BunkrGalleryActivity.class)
                .putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, session);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ActivityController<BunkrGalleryActivity> controller =
                     Robolectric.buildActivity(BunkrGalleryActivity.class, intent).create()) {
            BunkrGalleryActivity activity = controller.get();
            ReflectionHelpers.setField(activity, "mediaIo", worker);
            ReflectionHelpers.callInstanceMethod(activity, "onMediaTap",
                    ReflectionHelpers.ClassParameter.from(int.class, 0),
                    ReflectionHelpers.ClassParameter.from(NativeContentItem.class, item));
            worker.submit(() -> { }).get(2, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();

            assertTrue(BunkrMaintenance.isKnown(MAINTENANCE_PAGE));
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            assertNotNull(dialog);
            TextView message = dialog.findViewById(android.R.id.message);
            assertEquals(activity.getString(R.string.bunkr_maintenance_message), message.getText());
            assertEquals(activity.getString(R.string.bunkr_maintenance_retry),
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText());
            dialog.dismiss();
        } finally {
            worker.shutdownNow();
            BunkrMaintenance.retry(MAINTENANCE_PAGE);
        }
    }

    @Test public void failedOnDemandResolutionAfterSwipeDoesNotShowDialogOrFailEitherPage()
            throws Exception {
        BlockedBunkrPage.entered = new CountDownLatch(1);
        BlockedBunkrPage.release = new CountDownLatch(1);
        NativeContentItem first = video(PAGE);
        BlockedBunkrPage.secondEntered = new CountDownLatch(1);
        BlockedBunkrPage.secondRelease = new CountDownLatch(1);
        NativeContentItem second = video(SECOND_PAGE);
        String session = BunkrGallerySessionStore.create("Gallery", "");
        BunkrGallerySessionStore.replace(session, Arrays.asList(first, second), 1, true);
        Intent intent = new Intent(RuntimeEnvironment.getApplication(), BunkrGalleryActivity.class)
                .putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, session);
        ActivityController<BunkrGalleryActivity> controller =
                Robolectric.buildActivity(BunkrGalleryActivity.class, intent).create();
        BunkrGalleryActivity activity = controller.get();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        ReflectionHelpers.setField(activity, "mediaIo", worker);
        try {
            ViewPager2 pager = ReflectionHelpers.getField(activity, "pager");
            BunkrGalleryPagerAdapter adapter = ReflectionHelpers.getField(activity, "adapter");
            Dialog previousDialog = ShadowDialog.getLatestDialog();
            ReflectionHelpers.callInstanceMethod(activity, "playVideo",
                    ReflectionHelpers.ClassParameter.from(int.class, 0),
                    ReflectionHelpers.ClassParameter.from(NativeContentItem.class, first));
            assertTrue("resolver should start", BlockedBunkrPage.entered.await(2, TimeUnit.SECONDS));
            pager.setCurrentItem(1, false);
            assertEquals(1, pager.getCurrentItem());
            BlockedBunkrPage.release.countDown();
            // Swipe starts a separate resolution. Hold that request pending while
            // the stale first result reaches the UI.
            assertTrue("second resolver should start", BlockedBunkrPage.secondEntered.await(3, TimeUnit.SECONDS));
            shadowOf(Looper.getMainLooper()).idle();

            assertFalse(adapter.isFailed(0));
            assertFalse(adapter.isFailed(1));
            assertTrue("second request must still be loading", adapter.isLoading(1));
            assertSame(previousDialog, ShadowDialog.getLatestDialog());
        } finally {
            BlockedBunkrPage.release.countDown();
            controller.destroy();
            BlockedBunkrPage.secondRelease.countDown();
            worker.shutdownNow();
        }
    }

    @Test public void resolutionFinishingWhilePausedWaitsToCreatePlayer() throws Exception {
        BlockedBunkrPage.entered = new CountDownLatch(1);
        BlockedBunkrPage.release = new CountDownLatch(1);
        NativeContentItem item = video(PLAYABLE_PAGE);
        String session = BunkrGallerySessionStore.create("Gallery", "");
        BunkrGallerySessionStore.replace(session, Collections.singletonList(item), 1, true);
        Intent intent = new Intent(RuntimeEnvironment.getApplication(), BunkrGalleryActivity.class)
                .putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, session);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ActivityController<BunkrGalleryActivity> controller =
                     Robolectric.buildActivity(BunkrGalleryActivity.class, intent).create().start().resume()) {
            BunkrGalleryActivity activity = controller.get();
            ReflectionHelpers.setField(activity, "mediaIo", worker);
            ReflectionHelpers.callInstanceMethod(activity, "playVideo",
                    ReflectionHelpers.ClassParameter.from(int.class, 0),
                    ReflectionHelpers.ClassParameter.from(NativeContentItem.class, item));
            try {
                assertTrue("resolver should start", BlockedBunkrPage.entered.await(2, TimeUnit.SECONDS));
                controller.pause();
            } finally {
                BlockedBunkrPage.release.countDown();
            }
            worker.submit(() -> {}).get(3, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();

            assertEquals(PLAYABLE_VIDEO, BunkrGallerySessionStore.snapshot(session).resolvedUrls.get(item.url));
            assertNull("paused gallery must not allocate a player", ReflectionHelpers.getField(activity, "player"));

            controller.resume();
            androidx.media3.exoplayer.ExoPlayer player = ReflectionHelpers.getField(activity, "player");
            assertNotNull(player);
            assertTrue(player.getPlayWhenReady());
        } finally {
            worker.shutdownNow();
        }
    }

    private static NativeContentItem video(String url) {
        return new NativeContentItem(NativeContentItem.KIND_MEDIA, "Video", url,
                "", "", "", "");
    }
}
