package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import org.json.JSONObject;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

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

    @Test public void rateLimitedPostsDoNotTryAnHtmlFallback() {
        HttpStatusException limit = new HttpStatusException("Rate limited", 429, PROFILE);
        assertSame(limit, assertThrows(HttpStatusException.class,
                () -> repository.loadPosts(config, creator, 0, 25, () -> { throw limit; },
                        () -> { throw new AssertionError("Unexpected HTML request after HTTP 429"); })));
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
        while ((GalleryIndexWorker.record(app, "fixture").optInt("items") != 3
                || ScreenSnapshotStore.read(cache, id).getJSONArray("items").length() != 3)
                && System.nanoTime() < deadline) Thread.sleep(10);
        assertEquals(3, ScreenSnapshotStore.read(cache, id).getJSONArray("items").length());
        assertEquals(3, GalleryIndexWorker.record(app, "fixture").optInt("items"));
        assertEquals(3, GalleryIndexWorker.record(app, "fixture").optInt("total"));
        assertEquals(2, GalleryIndexWorker.record(app, "fixture").optInt("ready"));
        assertNotNull(PreparedGalleryThumbnails.cached(cache, repaired.items.get(0)));
        assertNotNull(PreparedGalleryThumbnails.cached(cache, repaired.items.get(1)));
    }

    @Test public void preparedCountReconcilesWhenGalleryAdvancesDuringRecount() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        NativeContentItem first = media(IMAGE, false, IMAGE);
        NativeContentItem next = media(VIDEO, true, SHARED_ARTWORK);
        String key = "recount-concurrent";
        String id = BunkrGallerySessionStore.createCreator("Fixture", PROFILE, key);
        BunkrGallerySessionStore.replace(id, Collections.singletonList(first), 1, false);
        File preview = PreparedGalleryThumbnails.file(app, next);
        assertTrue(preview.getParentFile().isDirectory() || preview.getParentFile().mkdirs());
        java.nio.file.Files.write(preview.toPath(), new byte[]{1});
        SharedPreferences prefs = GalleryIndexWorker.preferences(app);
        JSONObject record = new JSONObject().put("session", id).put("items", 2)
                .put("total", 2).put("ready", 1).put("thumbnailOffset", 2).put("status", "Completed");
        assertTrue(prefs.edit().putString(key, record.toString()).commit());

        java.util.concurrent.atomic.AtomicBoolean appendOnce = new java.util.concurrent.atomic.AtomicBoolean(true);
        Context cache = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getNoBackupFilesDir() {
                if (appendOnce.getAndSet(false)) {
                    BunkrGallerySessionStore.append(id, Collections.singletonList(next), 2, true);
                    GalleryIndexWorker.sharedProgress(app, key, id, 2);
                }
                return super.getNoBackupFilesDir();
            }
        };
        GalleryIndexWorker.repairRestoredInventory(cache, key, id);
        JSONObject repaired = GalleryIndexWorker.record(app, key);
        assertFalse(appendOnce.get());
        assertEquals(2, repaired.optInt("items"));
        assertEquals(2, repaired.optInt("total"));
        assertEquals(1, repaired.optInt("ready"));
        assertEquals(0, repaired.optInt("thumbnailOffset"));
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

    @Test public void filteredFirstPageFindsAllDistinctAttachmentsAndQuietlyExtendsBetaNineBaseline()
            throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences state = app.getSharedPreferences("onlyhaven-later-watch", 0);
        FavoriteCreatorUpdateScanner.Profile profile = favoriteProfile();
        CreatorFavoriteStore.toggle(app, profile.item);
        state.edit().putBoolean("seen_initialized_" + profile.watchKey, true)
                .putString("seen_ids_" + profile.watchKey, CreatorUpdateIdentity.key("onlyhaven",
                        media("https://cdn.cum.st/media/known/original.jpg", false, SHARED_ARTWORK))).commit();
        ArrayList<Integer> requested = new ArrayList<>();
        FavoriteCreatorUpdateScanner.Scan scan = FavoriteCreatorUpdateScanner.scanOnlyHaven(page -> {
            requested.add(page);
            String body = page == 1 ? "{\"total\":2,\"posts\":[{\"file\":{\"url\":\"" + AVATAR + "\"}}]}"
                    : "{\"total\":2,\"posts\":[{\"attachments\":[{\"url\":\"" + IMAGE + "\"},"
                            + "{\"url\":\"" + VIDEO + "\"},{\"url\":\"" + VIDEO + "?sig=repeat\"}]}]}";
            return repository.loadPosts(config, creator, page - 1, 1, () -> body,
                    () -> { throw new AssertionError("Unexpected HTML request"); });
        });
        assertEquals(Arrays.asList(1, 2), requested);
        assertEquals(Arrays.asList(IMAGE, VIDEO), Arrays.asList(scan.items.get(0).url, scan.items.get(1).url));
        assertEquals(2, scan.items.size());
        List<NotificationCoordinator.SourceAlert> persisted = new ArrayList<>();
        assertNull(FavoriteCreatorUpdateScanner.recordUpdates(app, state, profile, scan, persisted));
        assertNull(FavoriteCreatorUpdateScanner.recordUpdates(app, state, profile, scan, persisted));
        assertTrue(persisted.isEmpty());

        NativeContentItem upload = media("https://cdn.cum.st/media/new/original.mp4", true, SHARED_ARTWORK);
        FavoriteCreatorUpdateScanner.Scan updated = new FavoriteCreatorUpdateScanner.Scan(
                Arrays.asList(upload, scan.items.get(0), scan.items.get(1)), 2, true);
        assertEquals(Collections.singletonList(upload),
                FavoriteCreatorUpdateScanner.recordUpdates(app, state, profile, updated, persisted).items);
        assertEquals(1, persisted.size());
        assertNull(FavoriteCreatorUpdateScanner.recordUpdates(app, state, profile, updated, persisted));
    }

    @Test public void terminalEmptyScanStopsImmediatelyButFilteredLookaheadStopsAtBudget() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences state = app.getSharedPreferences("onlyhaven-empty-pages", 0);
        FavoriteCreatorUpdateScanner.Profile profile = favoriteProfile();
        List<NotificationCoordinator.SourceAlert> persisted = new ArrayList<>();
        List<Integer> requested = new ArrayList<>();
        FavoriteCreatorUpdateScanner.Scan filtered = FavoriteCreatorUpdateScanner.scanOnlyHaven(page -> {
            requested.add(page);
            return new OnlyHavenRepository.MediaPage(Collections.emptyList(), true);
        });
        assertEquals(Arrays.asList(1, 2, 3), requested);
        assertFalse(filtered.confirmed);
        assertNull(FavoriteCreatorUpdateScanner.recordUpdates(app, state, profile, filtered, persisted));
        assertFalse(state.getBoolean("seen_initialized_" + profile.watchKey, false));

        FavoriteCreatorUpdateScanner.Scan terminal = FavoriteCreatorUpdateScanner.scanOnlyHaven(page -> {
            assertEquals(1, page);
            return repository.loadPosts(config, creator, 0, 1, () -> "[]",
                    () -> { throw new AssertionError("Unexpected HTML request"); });
        });
        assertTrue(terminal.confirmed);
        assertNull(FavoriteCreatorUpdateScanner.recordUpdates(app, state, profile, terminal, persisted));
        assertNotNull(FavoriteCreatorUpdateScanner.detect(state, profile,
                Collections.singletonList(media(VIDEO, true, SHARED_ARTWORK))));
    }

    @Test public void firstUploadBehindFilteredPageNotifiesAfterGenuineEmptyAndLegacyBlank() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        FavoriteCreatorUpdateScanner.Profile profile = favoriteProfile();
        CreatorFavoriteStore.toggle(app, profile.item);
        FavoriteCreatorUpdateScanner.Scan actualEmpty = FavoriteCreatorUpdateScanner.scanOnlyHaven(page ->
                repository.loadPosts(config, creator, 0, 1, () -> "[]",
                        () -> { throw new AssertionError("Unexpected HTML request"); }));
        FavoriteCreatorUpdateScanner.Scan filteredTerminal = FavoriteCreatorUpdateScanner.scanOnlyHaven(page ->
                repository.loadPosts(config, creator, 0, 1,
                        () -> "{\"hasNext\":false,\"posts\":[{\"content\":\"Text only\"}]}",
                        () -> { throw new AssertionError("Unexpected HTML request"); }));
        assertTrue(actualEmpty.emptyProfile);
        assertTrue(filteredTerminal.confirmed);
        assertFalse(filteredTerminal.emptyProfile);
        List<NativeContentItem> attachments = Arrays.asList(media(VIDEO, true, SHARED_ARTWORK), media(IMAGE, false, IMAGE));
        FavoriteCreatorUpdateScanner.Scan firstUpload = FavoriteCreatorUpdateScanner.scanOnlyHaven(page ->
                page == 1 ? new OnlyHavenRepository.MediaPage(Collections.emptyList(), true)
                        : new OnlyHavenRepository.MediaPage(attachments, false));

        List<NotificationCoordinator.SourceAlert> persisted = new ArrayList<>();
        SharedPreferences filtered = app.getSharedPreferences("filtered-terminal-baseline", 0);
        assertNull(FavoriteCreatorUpdateScanner.recordUpdates(app, filtered, profile, filteredTerminal, persisted));
        assertNull(FavoriteCreatorUpdateScanner.recordUpdates(app, filtered, profile, firstUpload, persisted));
        assertTrue(persisted.isEmpty());

        SharedPreferences legacy = app.getSharedPreferences("legacy-blank-baseline", 0);
        legacy.edit().putBoolean("seen_initialized_" + profile.watchKey, true).commit();
        assertEquals(Collections.singletonList(attachments.get(0)),
                FavoriteCreatorUpdateScanner.recordUpdates(app, legacy, profile, firstUpload, persisted).items);
        assertNull(FavoriteCreatorUpdateScanner.recordUpdates(app, legacy, profile, firstUpload, persisted));

        SharedPreferences empty = app.getSharedPreferences("genuine-empty-baseline", 0);
        assertNull(FavoriteCreatorUpdateScanner.recordUpdates(app, empty, profile, actualEmpty, persisted));
        assertEquals(attachments,
                FavoriteCreatorUpdateScanner.recordUpdates(app, empty, profile, firstUpload, persisted).items);
        assertNull(FavoriteCreatorUpdateScanner.recordUpdates(app, empty, profile, firstUpload, persisted));
        assertEquals(2, UpdateInboxStore.all(app).get(0).children.size());
    }

    @Test public void inboxWriteFailureKeepsWatermarkAndSuccessfulReplayPreservesReadState() {
        Application app = RuntimeEnvironment.getApplication();
        SharedPreferences state = app.getSharedPreferences("onlyhaven-retry-watch", 0);
        FavoriteCreatorUpdateScanner.Profile profile = favoriteProfile();
        CreatorFavoriteStore.toggle(app, profile.item);
        NativeContentItem known = media(IMAGE, false, IMAGE);
        NativeContentItem upload = media(VIDEO, true, SHARED_ARTWORK);
        assertNull(FavoriteCreatorUpdateScanner.detect(state, profile, Collections.singletonList(known)));
        String key = "seen_ids_" + profile.watchKey;
        String before = state.getString(key, "");
        FavoriteCreatorUpdateScanner.Scan scan = new FavoriteCreatorUpdateScanner.Scan(Arrays.asList(upload, known), 1, true);
        List<NotificationCoordinator.SourceAlert> persisted = new ArrayList<>();

        Context failOnce = new ContextWrapper(app) {
            private final SharedPreferences inbox = refuseFirstCommit(app.getSharedPreferences("zerochill_update_inbox_v1", 0));
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return "zerochill_update_inbox_v1".equals(name) ? inbox : super.getSharedPreferences(name, mode);
            }
        };
        assertThrows(UpdateInboxStore.PersistenceException.class,
                () -> FavoriteCreatorUpdateScanner.recordUpdates(failOnce, state, profile, scan, persisted));
        assertEquals(before, state.getString(key, ""));
        assertTrue(persisted.isEmpty());
        assertTrue(UpdateInboxStore.all(app).isEmpty());

        assertNotNull(FavoriteCreatorUpdateScanner.recordUpdates(app, state, profile, scan, persisted));
        assertEquals(1, persisted.size());
        UpdateInboxStore.Entry entry = UpdateInboxStore.all(app).get(0);
        UpdateInboxStore.markRead(app, entry.id);
        assertEquals(0, UpdateInboxStore.unreadCount(app));

        state.edit().putString(key, before).commit(); // Recreate an interruption after the inbox commit.
        assertNotNull(FavoriteCreatorUpdateScanner.recordUpdates(app, state, profile, scan, persisted));
        assertNull(FavoriteCreatorUpdateScanner.recordUpdates(app, state, profile, scan, persisted));
        assertEquals(1, persisted.size());
        assertEquals(1, UpdateInboxStore.all(app).get(0).children.size());
        assertEquals(0, UpdateInboxStore.unreadCount(app));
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

    private static FavoriteCreatorUpdateScanner.Profile favoriteProfile() {
        return new FavoriteCreatorUpdateScanner.Profile("onlyhaven", new NativeContentItem(
                NativeContentItem.KIND_CREATOR, "Fixture", PROFILE, AVATAR, "", "", "", "OnlyHaven"));
    }

    private static SharedPreferences refuseFirstCommit(SharedPreferences preferences) {
        AtomicBoolean failOnce = new AtomicBoolean(true);
        return (SharedPreferences) Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("edit")) return method.invoke(preferences, args);
                    SharedPreferences.Editor editor = preferences.edit();
                    return Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(),
                            new Class<?>[]{SharedPreferences.Editor.class}, (editProxy, editMethod, editArgs) -> {
                                Object result = editMethod.invoke(editor, editArgs);
                                if (editMethod.getName().equals("commit") && failOnce.getAndSet(false)) return false;
                                return result == editor ? editProxy : result;
                            });
                });
    }
}
