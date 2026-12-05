package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class OnlyHavenContentIntegrityTest {
    private static final String PROFILE = "https://cum.st/creators/onlyfans/123";
    private static final String AVATAR = "https://img.cum.st/creator/onlyfans/123/avatar.webp";
    private static final String LOGO = "https://cum.st/assets/logo.png";
    private static final String IMAGE = "https://cdn.cum.st/media/photo/original.jpg";
    private static final String VIDEO = "https://cdn.cum.st/media/clip/original.mp4";
    private static final String SHARED_ARTWORK = "https://images.example/cover.jpg";

    private final OnlyHavenRepository repository = new OnlyHavenRepository();
    private SourceConfig.OnlyHaven config;
    private final OnlyHavenRepository.Creator creator =
            new OnlyHavenRepository.Creator("onlyfans", "123", "Fixture", PROFILE, AVATAR);

    @Before public void setUp() {
        RemoteSourceConfigManager.initialize(RuntimeEnvironment.getApplication());
        config = RemoteSourceConfigManager.snapshot().onlyHaven;
    }

    @Test public void successfulEmptyPostsNeverTouchTheHtmlFallback() throws Exception {
        for (String empty : Arrays.asList("[]", "{\"posts\":[],\"total\":0}", "{\"data\":[]}")) {
            OnlyHavenRepository.MediaPage page = repository.loadPosts(config, creator, 0, 25,
                    () -> empty, () -> { throw new AssertionError("Unexpected HTML request"); });
            assertTrue(page.items.isEmpty());
            assertFalse(page.hasNext);
        }
    }

    @Test public void failedApiFallsBackOnlyToLinkedCreatorPosts() throws Exception {
        String html = "<nav><img src='" + LOGO + "'></nav>"
                + "<header><img src='" + AVATAR + "'></header>"
                + "<script>let logo='" + LOGO + "';</script>"
                + "<article><a href='/creators/onlyfans/999/posts/2'>Other</a>"
                + "<a href='https://cdn.cum.st/media/other/original.jpg'>Other media</a></article>"
                + "<article><a href='/creators/onlyfans/123/posts/1'>Post</a>"
                + "<img src='https://cum.st/assets/decoration.png'>"
                + "<a href='" + AVATAR + "'>Profile</a>"
                + "<a href='" + IMAGE + "'><img src='" + IMAGE + "'></a>"
                + "<video><source src='" + VIDEO + "'></video>"
                + "<a href='" + IMAGE + "?signature=changed'>Same photo</a></article>"
                + "<a rel='next' href='?page=2'>Next</a>";
        OnlyHavenRepository.MediaPage page = repository.loadPosts(config, creator, 0, 25,
                () -> { throw new IOException("API unavailable"); },
                () -> Jsoup.parse(html, PROFILE));
        assertEquals(2, page.items.size());
        assertEquals(IMAGE, page.items.get(0).url);
        assertEquals(VIDEO, page.items.get(1).url);
        assertTrue(page.items.get(1).isVideo());
        assertTrue(page.hasNext);
    }

    @Test public void embeddedJsonRequiresTheSelectedCreator() throws Exception {
        String html = """
                <script type="application/json" data-creator-posts data-service="onlyfans"
                        data-creator-id="999">[{"file":{"url":"%s"}}]</script>
                <script type="application/json" data-creator-posts data-service="onlyfans"
                        data-creator-id="123">[{"id":"1","file":{"url":"%s"}}]</script>
                """.formatted(LOGO, IMAGE);
        OnlyHavenRepository.MediaPage page = repository.loadPosts(config, creator, 0, 25,
                () -> { throw new IOException("API unavailable"); }, () -> Jsoup.parse(html, PROFILE));
        assertEquals(1, page.items.size());
        assertEquals(IMAGE, page.items.get(0).url);
    }

    @Test public void failedApiAndUnscopedHtmlStayUnavailable() {
        assertThrows(IOException.class, () -> repository.loadPosts(config, creator, 0, 25,
                () -> "{\"error\":\"upstream\",\"posts\":[]}",
                () -> Jsoup.parse("<img src='" + AVATAR + "'><script>var url='" + IMAGE
                        + "';</script>", PROFILE)));
    }

    @Test public void paginationUsesPostRowsAndKeepsDistinctAttachments() throws Exception {
        String first = "{\"total\":3,\"posts\":["
                + "{\"id\":\"1\",\"user\":\"123\",\"attachments\":[{\"url\":\"" + IMAGE
                + "\"},{\"url\":\"https://cdn.cum.st/media/photo/small.webp?signature=1\"},"
                + "{\"url\":\"" + VIDEO + "\"},{\"url\":\"" + AVATAR + "\"}]},"
                + "{\"id\":\"2\",\"user\":\"123\",\"content\":\"Text only\"}]}";
        OnlyHavenRepository.MediaPage page = repository.loadPosts(config, creator, 0, 2,
                () -> first, () -> { throw new AssertionError("Unexpected fallback"); });
        assertEquals(2, page.items.size());
        assertTrue(page.hasNext);
        assertEquals("https://img.cum.st/thumbnail/clip/preview.webp", page.items.get(1).imageUrl);
        OnlyHavenRepository.MediaPage last = repository.loadPosts(config, creator, 2, 2,
                () -> "{\"total\":3,\"posts\":[{\"id\":\"3\",\"file\":{\"url\":"
                        + "\"https://external.example/galleries/logo.jpg\"}}]}",
                () -> { throw new AssertionError("Unexpected fallback"); });
        assertEquals(1, last.items.size());
        assertFalse(last.hasNext);
    }

    @Test public void restoresMixedPreparedGalleryAndRemovesOnlyKnownAssetsAndVariants() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        File storage = new File(app.getNoBackupFilesDir().getPath()) {
            @Override public long getUsableSpace() { return 10 * SmartCacheStorage.GB; }
        };
        Context cache = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getNoBackupFilesDir() { return storage; }
        };
        String id = ScreenSnapshotStore.newId();
        NativeContentItem other = new NativeContentItem(NativeContentItem.KIND_IMAGE, "Other provider",
                "https://other.example/assets/logo.jpg", "", "", "", "", "Bunkr");
        List<NativeContentItem> dirty = Arrays.asList(media(LOGO, false, LOGO), media(AVATAR, false, AVATAR),
                media(IMAGE, false, IMAGE), media(IMAGE + "?signature=2", false, IMAGE),
                media(VIDEO, true, SHARED_ARTWORK), other);
        assertTrue(ScreenSnapshotStore.saveChecked(cache, id, new JSONObject()
                .put("query", "fixture").put("page", 3).put("end", true)
                .put("cursor", new JSONObject().put("query", "fixture"))
                .put("items", ContentItemCodec.encodeList(dirty, 100))));
        // Two surviving previews and one removed preview are present.
        // The other removed rows never had a preview.
        for (NativeContentItem item : Arrays.asList(dirty.get(0), dirty.get(2), dirty.get(4))) {
            File preview = PreparedGalleryThumbnails.file(cache, item);
            assertTrue(preview.getParentFile().isDirectory() || preview.getParentFile().mkdirs());
            java.nio.file.Files.write(preview.toPath(), new byte[]{(byte) 0xff, (byte) 0xd8,
                    (byte) 0xff, (byte) 0xd9});
        }
        GalleryIndexWorker.preferences(app).edit().putString("fixture", new JSONObject()
                .put("session", id).put("items", 6).put("total", 6).put("ready", 3)
                .put("thumbnailOffset", 6).put("status", "Completed").toString()).commit();
        BunkrGallerySessionStore.Snapshot repaired = BunkrGallerySessionStore.restore(cache, id);
        assertEquals(3, repaired.items.size());
        assertEquals(3, repaired.currentPage);
        assertTrue(repaired.endReached);
        assertEquals(IMAGE, repaired.items.get(0).url);
        assertEquals(VIDEO, repaired.items.get(1).url);
        assertEquals(other.url, repaired.items.get(2).url);
        assertEquals(3, BunkrGallerySessionStore.committedItemCount(id));

        // The prepared file takes precedence over the transient copy at an equal page.
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while (GalleryIndexWorker.record(app, "fixture").optInt("items") != 3
                && System.nanoTime() < deadline) Thread.sleep(10);
        assertEquals(3, ScreenSnapshotStore.read(cache, id).getJSONArray("items").length());
        assertEquals(3, GalleryIndexWorker.record(app, "fixture").optInt("items"));
        assertEquals(3, GalleryIndexWorker.record(app, "fixture").optInt("total"));
        assertEquals(2, GalleryIndexWorker.record(app, "fixture").optInt("ready"));
        assertNotNull(PreparedGalleryThumbnails.cached(cache, repaired.items.get(0)));
        assertNotNull(PreparedGalleryThumbnails.cached(cache, repaired.items.get(1)));
    }

    @Test public void seenStateMigratesVariantsAndSignalsNewUploadsExactlyOnce() {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences state = app.getSharedPreferences("onlyhaven-watch-fixture", 0);
        FavoriteCreatorUpdateScanner.Profile profile = new FavoriteCreatorUpdateScanner.Profile("onlyhaven",
                new NativeContentItem(NativeContentItem.KIND_CREATOR, "Fixture", PROFILE, AVATAR,
                        "", "", "", "OnlyHaven"));
        state.edit().putBoolean("seen_initialized_" + profile.watchKey, true)
                .putString("seen_ids_" + profile.watchKey, "onlyhaven:url:" + AVATAR
                        + "\nonlyhaven:url:https://cdn.cum.st/media/clip/small.mp4?signature=old").commit();

        assertNull(FavoriteCreatorUpdateScanner.detect(state, profile, Collections.emptyList()));
        NativeContentItem known = media(VIDEO, true, SHARED_ARTWORK);
        assertNull(FavoriteCreatorUpdateScanner.detect(state, profile, Collections.singletonList(known)));
        NativeContentItem upload = media("https://cdn.cum.st/media/new/original.mp4", true, SHARED_ARTWORK);
        List<NativeContentItem> scan = Arrays.asList(known, upload);
        assertEquals(upload.url, FavoriteCreatorUpdateScanner.detect(state, profile, scan).items.get(0).url);
        FavoriteCreatorUpdateScanner.markSeen(state, profile, scan);
        assertNull(FavoriteCreatorUpdateScanner.detect(state, profile, scan));
        assertFalse(state.getString("seen_ids_" + profile.watchKey, "").contains(AVATAR));
    }

    @Test public void emptyInitialScanLetsTheFirstUploadNotify() {
        SharedPreferences state = RuntimeEnvironment.getApplication()
                .getSharedPreferences("onlyhaven-empty-watch-fixture", 0);
        FavoriteCreatorUpdateScanner.Profile profile = new FavoriteCreatorUpdateScanner.Profile("onlyhaven",
                new NativeContentItem(NativeContentItem.KIND_CREATOR, "Fixture", PROFILE, AVATAR,
                        "", "", "", "OnlyHaven"));
        assertNull(FavoriteCreatorUpdateScanner.detect(state, profile, Collections.emptyList()));
        assertNotNull(FavoriteCreatorUpdateScanner.detect(state, profile,
                Collections.singletonList(media(VIDEO, true, SHARED_ARTWORK))));
    }

    @Test public void inboxCollapsesVideoVariantsAndKeepsDifferentPostsSharingArtwork() throws Exception {
        UpdateInboxStore.Entry parent = new UpdateInboxStore.Entry();
        parent.id = "fixture";
        parent.category = UpdateInboxStore.CATEGORY_ONLYFAP;
        parent.creatorName = "Fixture";
        parent.children.add(new UpdateInboxStore.CreatorItem("onlyhaven", "Fixture",
                media(VIDEO, true, SHARED_ARTWORK), 1L, false));
        parent.children.add(new UpdateInboxStore.CreatorItem("onlyhaven", "Fixture",
                media("https://cdn.cum.st/media/clip/small.mp4", true, SHARED_ARTWORK), 1L, true));
        parent.children.add(new UpdateInboxStore.CreatorItem("onlyhaven", "Fixture",
                media("https://cdn.cum.st/media/another/original.mp4", true, SHARED_ARTWORK), 1L, false));
        UpdateInboxStore.Entry restored = UpdateInboxStore.Entry.decode(parent.encode());
        assertEquals(2, restored.children.size());
        assertEquals(1, restored.unreadItems());
        CreatorNotificationRows rows = new CreatorNotificationRows();
        rows.replace(Collections.singletonList(restored));
        List<UpdateInboxStore.Entry> expanded = rows.toggle(restored);
        assertEquals(3, expanded.size());
        assertEquals("https://img.cum.st/thumbnail/clip/preview.webp",
                CreatorNotificationRows.artwork(expanded.get(1).creatorItem));
        assertEquals("https://img.cum.st/thumbnail/another/preview.webp",
                CreatorNotificationRows.artwork(expanded.get(2).creatorItem));
    }

    private static NativeContentItem media(String url, boolean video, String artwork) {
        return new NativeContentItem(video ? NativeContentItem.KIND_MEDIA : NativeContentItem.KIND_IMAGE,
                "Fixture", url, artwork, "", PROFILE, "", "onlyfans · OnlyHaven");
    }
}
