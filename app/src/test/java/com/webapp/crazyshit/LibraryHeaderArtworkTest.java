package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.app.DownloadManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w390dp-h840dp-mdpi",
        shadows = LibraryHeaderArtworkTest.Session.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LibraryHeaderArtworkTest {
    @Implements(value = ZeroChillSessionStore.class, isInAndroidSdk = false)
    public static class Session {
        @Implementation protected static String currentUserId(Context context) { return "owner"; }
    }

    @Test public void themedCoversKeepTheSameSummaryAndDoNotChangeAccountOrMedia() throws Exception {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            AccountProfileCache.preferences(host).edit().putString("owner", "owner").putString("name", "Alex Rivera").commit();
            AppearanceTheme.setAccent(host, AppearanceTheme.Accent.PURPLE);
            LinearLayout body = new LinearLayout(host);
            body.setBackgroundColor(0xff000000);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(16, 12, 16, 0);
            LibraryProfileHeader profile = new LibraryProfileHeader(host);
            LibraryCollectionView grid = grid(host);
            body.addView(profile, new LinearLayout.LayoutParams(-1, -2));
            body.addView(grid, new LinearLayout.LayoutParams(-1, -2));
            LibraryCacheRow queue = new LibraryCacheRow(host);
            body.addView(queue, new LinearLayout.LayoutParams(-1, -2));
            host.setContentView(body);
            GalleryIndexWorker.preferences(host).edit().putString("sample", new JSONObject()
                    .put("status", "Preparing thumbnails").put("ready", 7).put("total", 10).toString()).commit();
            queue.setActive(true);
            java.util.concurrent.ExecutorService reader = ReflectionHelpers.getField(queue, "worker");
            reader.submit(() -> {}).get(5, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            TextView cacheStatus = ReflectionHelpers.getField(queue, "status");
            assertEquals("Loading previews · 70%", cacheStatus.getText().toString());
            profile.setActive(true);
            profile.setStats(1, 23, 4);
            TextView stats = profile.findViewWithTag("library-profile-stats");
            assertTrue(stats.getText().toString().contains("1\u00a0collection "));
            assertTrue(stats.getText().toString().contains("23\u00a0favorites"));
            assertTrue(stats.getText().toString().contains("4\u00a0creators"));
            String history = art(host, 1);
            grid.bind(List.of(saved(host, 2)), List.of(saved(host, 3)),
                    List.of(new PlaybackHistoryStore.Item("Media", "https://fixture.invalid/history", history,
                            84_000L, 120_000L, 100L, false, false)),
                    List.of(download(3, 10, DownloadManager.STATUS_RUNNING, art(host, 4))), 25, 23);
            assertEquals("25", summary(grid, "watch-later"));
            assertEquals("23", summary(grid, "favorites"));
            assertEquals("1 active · 30%", summary(grid, "downloads"));
            LibraryCoverArtwork cover = ReflectionHelpers.getField(profile, "cover");
            View editor = profile.findViewWithTag("library-edit-cover");
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            while (loadedPreviews(grid) < 4 && System.nanoTime() < until) {
                shadowOf(Looper.getMainLooper()).idle();
                Thread.sleep(10);
            }
            assertEquals(4, loadedPreviews(grid));
            for (LibraryCoverArtwork.Style style : LibraryCoverArtwork.Style.values()) {
                AppearanceTheme.prefs(host).edit().putInt(LibraryCoverArtwork.PREF, style.ordinal()).apply();
                if (style == LibraryCoverArtwork.Style.ORBIT) {
                    AppearanceTheme.setAccent(host, AppearanceTheme.Accent.CYAN);
                    grid.applyTheme();
                    queue.applyTheme();
                }
                shadowOf(Looper.getMainLooper()).idle();
                assertEquals(style, cover.style());
                assertTrue(editor.getContentDescription().toString().endsWith(style.label));
                ZeroChillPublicProfileUiTest.capture(body,
                        "library-header-" + style.name().toLowerCase(java.util.Locale.ROOT) + ".png", 390, 470);
                assertEquals(140, cover.getHeight());
                assertTrue(editor.getWidth() >= 48 && editor.getHeight() >= 48);
                assertTrue(grid.getHeight() > 140);
                assertTrue(queue.getHeight() >= 58);
                assertTrue(queue.getBottom() <= body.getHeight());
            }
            profile.setScrollOffset(80);
            profile.setScrollOffset(0);
            assertEquals(1f, cover.getAlpha(), .001f);
            assertEquals("Alex Rivera", AccountProfileCache.preferences(host).getString("name", ""));
            profile.setStats(0, 0, 1);
            assertEquals("1\u00a0creator", stats.getText().toString());
            profile.setStats(0, 0, 0);
            assertEquals(View.GONE, stats.getVisibility());
            grid.clear();
            assertEquals("", summary(grid, "watch-later"));
            assertEquals(0, loadedPreviews(grid));
            profile.close();
            queue.setActive(false);
            GalleryIndexWorker.preferences(host).edit().remove("sample").commit();
            shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);
            assertEquals("Loading previews · 70%", cacheStatus.getText().toString());
            queue.setActive(true);
            reader.submit(() -> {}).get(5, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("Manage gallery previews", cacheStatus.getText().toString());
            assertTrue(queue.performClick());
            assertEquals(SmartCacheActivity.class.getName(), shadowOf(host).getNextStartedActivity().getComponent().getClassName());
            queue.close();
        }
    }

    @Test public void cacheNeverInventsProgressForPausedOrUnknownWork() throws Exception {
        JSONObject preparing = new JSONObject().put("status", "Preparing thumbnails").put("ready", 7);
        assertEquals(-1f, LibraryCacheRow.summarize(List.of(preparing), false).fraction(), 0f);
        preparing.put("total", 10);
        LibraryCacheRow.Summary paused = LibraryCacheRow.summarize(List.of(preparing), true);
        assertEquals("Paused", paused.label());
        assertEquals(-1f, paused.fraction(), 0f);
        assertTrue(paused.blocked());
        assertFalse(paused.moving());
        JSONObject complete = new JSONObject().put("status", "Ready");
        JSONObject partial = new JSONObject().put("status", "Partial").put("items", 9);
        assertEquals("1 gallery ready · 1 incomplete", LibraryCacheRow.summarize(List.of(complete, partial), false).label());
    }

    @Test public void downloadTotalsRequireKnownLengthsAndNeverClaimPartialTransfersAreSaved() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            LibraryCollectionView grid = grid(host);
            grid.bind(List.of(), List.of(), List.of(), List.of(
                    download(8, 10, DownloadManager.STATUS_RUNNING, ""),
                    download(3, -1, DownloadManager.STATUS_RUNNING, "")), 0, 0);
            assertEquals("2 active", summary(grid, "downloads"));
            grid.bind(List.of(), List.of(), List.of(), List.of(
                    download(10, 10, DownloadManager.STATUS_RUNNING, ""),
                    download(5, 20, DownloadManager.STATUS_RUNNING, "")), 0, 0);
            assertEquals("2 active · 50%", summary(grid, "downloads"));
            grid.bind(List.of(), List.of(), List.of(), List.of(
                    download(8, 10, DownloadManager.STATUS_FAILED, "")), 0, 0);
            assertEquals("1 failed", summary(grid, "downloads"));
            grid.bind(List.of(), List.of(), List.of(), List.of(
                    download(0, -1, DownloadManager.STATUS_SUCCESSFUL, "")), 0, 0);
            assertEquals("1", summary(grid, "downloads"));
        }
    }

    private int loadedPreviews(LibraryCollectionView grid) {
        int count = 0;
        for (String tile : new String[]{"watch-later", "favorites", "history", "downloads"}) {
            ViewGroup cell = grid.findViewWithTag("library-collection-" + tile);
            ImageView art = ReflectionHelpers.getField(cell, "artwork");
            if (art.getDrawable() != null) count++;
        }
        return count;
    }

    private String summary(LibraryCollectionView grid, String tag) {
        return ((TextView) grid.findViewWithTag("library-summary-" + tag)).getText().toString();
    }

    private LibraryCollectionView grid(Activity host) {
        return new LibraryCollectionView(host, () -> {}, () -> {}, () -> {}, () -> {});
    }

    private FavoriteStore.Item saved(Activity host, int index) throws Exception {
        String url = "https://fixture.invalid/saved" + index;
        return new FavoriteStore.Item("Preview", url, 0, new NativeContentItem(
                NativeContentItem.KIND_MEDIA, "Preview", url, art(host,index), "", "", ""));
    }

    private String art(Activity host, int index) throws Exception {
        File file = new File(host.getCacheDir(), "library-art-" + index + ".png");
        try (FileOutputStream out = new FileOutputStream(file)) {
            assertTrue(ShowsPosterGalleryTest.artwork(index, true).compress(Bitmap.CompressFormat.PNG, 100, out));
        }
        return file.toURI().toString();
    }

    private VideoDownloadStore.Entry download(long current, long size, int status, String artwork) {
        return new VideoDownloadStore.Entry(123, "Clip", "https://fixture.invalid/video", artwork, "",
                "video/mp4", 1, status, current, size, "", 0);
    }
}
