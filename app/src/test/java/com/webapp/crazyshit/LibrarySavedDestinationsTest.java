package com.webapp.crazyshit;

import android.app.Application;
import android.app.DownloadManager;
import android.content.Intent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LibrarySavedDestinationsTest {
    @Test public void savedHistoryAndContinueUseRealRoutesAndActions() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        PlaybackHistoryStore.resetForTests();
        String[] titles = {"The last stop", "Into the night", "Sunsets and stories from the road", "The coast", "Twilight", "Horizon"};
        for (int i=0; i<titles.length; i++) {
            String url = "https://crazyshit.com/cnt/medias/" + i;
            NativeContentItem item = new NativeContentItem("media", titles[i], url,
                    "file:///fixture/" + i + ".jpg", "", "", "");
            FavoriteStore.add(app, item);
            FavoriteStore.setMediaFavorite(app, item, true);
            PlaybackHistoryStore.record(app, titles[i], url, item.imageUrl, 60000 + i * 20000,
                    300000, i == 4, true);
        }
        PlaybackHistoryStore.awaitPendingWritesForTests();
        for (int index = 0; index < 4; index++) {
            int tab = Math.min(index, 2);
            Intent intent = new Intent(app, FavoritesActivity.class)
                    .putExtra(FavoritesActivity.EXTRA_START_TAB, tab)
                    .putExtra(FavoritesActivity.EXTRA_MEDIA_FAVORITES, index == 3);
            try (var controller = Robolectric.buildActivity(FavoritesActivity.class, intent).setup()) {
                FavoritesActivity screen = controller.get();
                Map<String, List<ImageView>> images = ReflectionHelpers.getField(screen, "thumbnailTargets");
                assertEquals(index == 0 ? 5 : 6, images.size());
                for (int i=0; i<titles.length; i++) {
                    List<ImageView> targets = images.get("https://crazyshit.com/cnt/medias/" + i);
                    if (targets == null) continue;
                    for (ImageView image : targets) {
                        com.bumptech.glide.Glide.with(image).clear(image);
                        image.setImageBitmap(ShowsPosterGalleryTest.artwork(i, false));
                    }
                }
                LinearLayout[] lists = ReflectionHelpers.getField(screen, "listContainers");
                lists[tab].animate().cancel();
                lists[tab].setTranslationY(0);
                View root = screen.findViewById(android.R.id.content);
                String label = new String[]{"continue","history","later","favorites"}[index];
                ZeroChillPublicProfileUiTest.capture(root, "library-saved25-" + label + ".png", 360, 800);
                assertNotNull(LibraryProfileTest.description(root, "Options for "));
                assertNotNull(LibraryProfileTest.description(root, "Change grid columns"));
                assertNotNull(LibraryProfileTest.description(root, "Change sort order"));
            }
        }
    }

    @Test public void activeAndCompletedDownloadsHaveActions() throws Exception {
        try (var controller = Robolectric.buildActivity(DownloadedActivity.class).setup()) {
            DownloadedActivity screen = controller.get();
            List<VideoDownloadStore.Entry> rows = new ArrayList<>();
            for (int i=0; i<3; ++i) {
                rows.add(new VideoDownloadStore.Entry(-20-i, "Midnight road " + i, "https://fixture.invalid/" + i,
                        "", "", "video/mp4", 1, new int[]{DownloadManager.STATUS_RUNNING,
                        DownloadManager.STATUS_SUCCESSFUL, DownloadManager.STATUS_FAILED}[i],
                        50, 100, "file:///fixture.mp4", 0));
            }
            ReflectionHelpers.callInstanceMethod(screen, "showDownloads", ReflectionHelpers.ClassParameter.from(List.class, rows));
            View root = screen.findViewById(android.R.id.content);
            ZeroChillPublicProfileUiTest.capture(root, "library-saved25-downloads.png", 360, 800);
            assertNotNull(LibraryProfileTest.description(root, "Download options for "));
            View track = root.findViewWithTag("library-download-progress");
            assertNotNull(track);
            android.graphics.drawable.LayerDrawable layer = (android.graphics.drawable.LayerDrawable) track.getBackground();
            assertEquals(5000, layer.getDrawable(1).getLevel());
            VideoDownloadStore.Entry unknown = new VideoDownloadStore.Entry(-24, "Unknown length",
                    "https://fixture.invalid/4", "", "", "video/mp4", 1, DownloadManager.STATUS_RUNNING,
                    50, -1, "file:///fixture.mp4", 0);
            View card = ReflectionHelpers.callInstanceMethod(screen, "downloadCard",
                    ReflectionHelpers.ClassParameter.from(VideoDownloadStore.Entry.class, unknown));
            assertNull(card.findViewWithTag("library-download-progress"));
        }
    }

    @Test @Config(shadows = LibraryHeaderArtworkTest.Session.class)
    public void likesKeepProviderGroupingSearchAndRefresh() throws Exception {
        try (var controller = Robolectric.buildActivity(LikedVideosActivity.class).setup()) {
            LikedVideosActivity screen = controller.get();
            java.util.concurrent.ExecutorService worker = ReflectionHelpers.getField(screen, "disk");
            worker.submit(() -> {}).get(5, java.util.concurrent.TimeUnit.SECONDS);
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            List<NativeContentItem> items = ReflectionHelpers.getField(screen, "items");
            for (int i=0; i<4; i++) {
                String url = "https://crazyshit.com/cnt/medias/" + i;
                items.add(new NativeContentItem("media", new String[]{"Moonrise", "After the show",
                        "Midnight run through the city", "Twilight"}[i], url, "", "", "", ""));
            }
            ReflectionHelpers.callInstanceMethod(screen, "publish");
            ReflectionHelpers.callInstanceMethod(screen, "showStatus",
                    ReflectionHelpers.ClassParameter.from(boolean.class, true));
            View root = screen.findViewById(android.R.id.content);
            ZeroChillPublicProfileUiTest.capture(root, "library-saved25-likes.png", 360, 800);
            assertNotNull(root.findViewWithTag("library-source-heading"));
            assertNotNull(LibraryProfileTest.description(root, "Refresh liked videos"));
            for (int i=0; i<items.size(); i++) {
                ImageView art = root.findViewWithTag(items.get(i).url);
                assertNotNull(art);
                art.setScaleType(ImageView.ScaleType.CENTER_CROP);
                art.setImageBitmap(ShowsPosterGalleryTest.artwork(i, false));
            }
            ZeroChillPublicProfileUiTest.capture(root, "library-saved25-likes.png", 360, 800);
            android.widget.EditText search = ReflectionHelpers.getField(screen, "input");
            search.setText("midnight");
            assertNotNull(LibraryProfileTest.text(root, "1 of 4 loaded likes"));
        }
    }

    @Test public void cacheOverviewHasRoomForBothStatistics() throws Exception {
        try (var controller = Robolectric.buildActivity(SmartCacheActivity.class).create().start().visible()) {
            View root = controller.get().findViewById(android.R.id.content);
            ZeroChillPublicProfileUiTest.capture(root, "library-saved25-cache.png", 360, 800);
            assertTrue(LibraryProfileTest.text(root, "Ready to browse").getHeight() > 0);
            assertTrue(LibraryProfileTest.text(root, "Getting ready").getHeight() > 0);
        }
    }
}
