package com.webapp.crazyshit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.IOException;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class PawchiveRepositoryTest {
    @Test public void constructionDoesNotFetchAndSearchUsesEncodedFiftyItemOffsets() throws Exception {
        java.util.List<String> requests = new java.util.ArrayList<>();
        PawchiveRepository repository = new PawchiveRepository(route -> {
            requests.add(route);
            return "[]";
        });
        assertTrue(requests.isEmpty());
        repository.recentPosts("a & b", 50);
        repository.creatorPosts("fanbox", "123", null, 100);
        assertEquals(java.util.Arrays.asList("/posts?o=50&q=a+%26+b",
                "/fanbox/user/123?o=100"), requests);
    }

    @Test public void creatorIdentityIncludesServiceAndId() throws Exception {
        List<PawchiveRepository.Creator> creators = PawchiveRepository.parseCreators(
                "[{\"service\":\"fanbox\",\"id\":\"1\",\"name\":\"Artist\",\"favorited\":4},"
                + "{\"service\":\"patreon\",\"id\":\"1\",\"name\":\"Artist\",\"favorited\":9},"
                + "{\"service\":\"fanbox\",\"id\":\"1\",\"name\":\"Renamed\"}]");
        assertEquals(2, creators.size());
        List<PawchiveRepository.Creator> ranked =
                PawchiveRepository.creatorShelf(creators, "artist", 0, 16);
        assertEquals("patreon/1", ranked.get(0).key());
        assertEquals("fanbox/1", ranked.get(1).key());
        assertEquals("https://pawchive.pw/fanbox/user/1", ranked.get(1).profileUrl());
        assertEquals(1, PawchiveRepository.creatorShelf(creators, "artist", 1, 16).size());
    }

    @Test public void discoveryShelvesRankAndSeparateServicesWithoutRepeatingCreators() throws Exception {
        java.util.ArrayList<PawchiveRepository.Creator> source = new java.util.ArrayList<>();
        for (int i = 0; i < 100; i++) {
            String service = i % 3 == 0 ? "patreon" : i % 3 == 1 ? "fanbox" : "fantia";
            source.add(new PawchiveRepository.Creator(service, Integer.toString(i), "Creator " + i, 1000 - i));
        }
        java.util.Collections.reverse(source);
        List<List<NativeContentItem>> rows = PawchiveRepository.discoveryShelves(source, new java.util.Random(7));
        assertEquals(4, rows.size());
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (List<NativeContentItem> row : rows) {
            assertEquals(16, row.size());
            for (NativeContentItem item : row) assertTrue(seen.add(item.url));
        }
        assertEquals("Creator 0", rows.get(0).get(0).title);
        assertEquals("Creator 15", rows.get(0).get(15).title);
        for (NativeContentItem item : rows.get(1)) assertTrue(item.url.contains("/patreon/user/"));
        for (NativeContentItem item : rows.get(2)) assertTrue(item.url.contains("/fanbox/user/"));
        assertFalse(rows.get(3).get(0).url.equals(PawchiveRepository.discoveryShelves(source,
                new java.util.Random(8)).get(3).get(0).url));
        List<List<NativeContentItem>> sparse = PawchiveRepository.discoveryShelves(
                java.util.Collections.singletonList(source.get(0)), new java.util.Random(1));
        assertEquals(1, sparse.get(0).size());
        assertTrue(sparse.get(1).isEmpty());
        assertTrue(sparse.get(2).isEmpty());
        assertTrue(sparse.get(3).isEmpty());
    }

    @Test public void creatorPostsCannotMixAnotherCreatorOrService() throws Exception {
        PawchiveRepository.PostPage result = PawchiveRepository.parsePosts(
                "[{\"service\":\"fanbox\",\"user\":\"1\",\"id\":\"2\",\"title\":\"Drawing\"},"
                + "{\"service\":\"fanbox\",\"user\":\"2\",\"id\":\"2\"},"
                + "{\"service\":\"patreon\",\"user\":\"1\",\"id\":\"2\"},"
                + "{\"service\":\"fanbox\",\"user\":\"1\",\"id\":\"2\"}]",
                "fanbox", "1");
        assertEquals(1, result.posts.size());
        assertFalse(result.hasMore);
        assertEquals("https://pawchive.pw/fanbox/user/1/post/2", result.posts.get(0).postUrl());
    }

    @Test public void paginationUsesRawPageSizeEvenWithDuplicateRecords() throws Exception {
        String row = "{\"service\":\"fanbox\",\"user\":\"1\",\"id\":\"2\"}";
        String body = "[" + String.join(",", java.util.Collections.nCopies(50, row)) + "]";
        PawchiveRepository.PostPage page = PawchiveRepository.parsePosts(body, "fanbox", "1");
        assertEquals(1, page.posts.size());
        assertTrue(page.hasMore);
    }

    @Test public void mediaAllowsOnlyProviderRelativeImagesAndVideos() throws Exception {
        org.json.JSONObject json = new org.json.JSONObject(
                "{\"file\":{\"name\":\"photo.jpg\",\"path\":\"/ab/cd/photo.jpg\"},"
                + "\"attachments\":[{\"name\":\"clip.mp4\",\"path\":\"/ab/cd/clip.mp4\",\"server\":\"https://n3.pawchive.pw\"},"
                + "{\"name\":\"duplicate.jpg\",\"path\":\"/ab/cd/photo.jpg\"},"
                + "{\"name\":\"unsafe.jpg\",\"path\":\"https://example.com/unsafe.jpg\"},"
                + "{\"name\":\"traversal.jpg\",\"path\":\"/../private.jpg\"},"
                + "{\"name\":\"archive.zip\",\"path\":\"/ab/cd/archive.zip\"}]}");
        List<PawchiveRepository.Media> media = PawchiveRepository.parseMedia(json);
        assertEquals(2, media.size());
        assertEquals("https://file.pawchive.pw/data/ab/cd/photo.jpg", media.get(0).url);
        assertFalse(media.get(0).video);
        assertTrue(media.get(1).video);
    }

    private static final String GALLERY_IMAGE =
            "{\"path\":\"/ab/cd/photo.jpg\",\"server\":\"https://n4.pawchive.pw\"}";
    private static final String GALLERY_GIF =
            "{\"path\":\"/ab/cd/animation.GIF\",\"server\":\"https://n3.pawchive.pw\"}";
    private static final String GALLERY_VIDEO =
            "{\"path\":\"/ab/cd/clip.mp4\",\"server\":\"https://n3.pawchive.pw\"}";

    private static PawchiveRepository.GalleryPage galleryWithAttachments(String attachments)
            throws Exception {
        PawchiveRepository repository = new PawchiveRepository(route -> {
            assertEquals("/patreon/user/1?o=50", route);
            return "[{\"service\":\"patreon\",\"user\":\"1\",\"id\":\"2\",\"title\":\"Artwork\","
                    + "\"file\":{},\"attachments\":[" + attachments + "]}]";
        });
        return repository.galleryPage(PawchiveRepository.profile(
                "https://pawchive.pw/patreon/user/1", "Artist"), 50);
    }

    @Test public void galleryImageOnlyPostRetainsPhotosAndGifs() throws Exception {
        PawchiveRepository.GalleryPage page = galleryWithAttachments(GALLERY_IMAGE + "," + GALLERY_GIF);
        assertEquals(2, page.items.size());
        NativeContentItem photo = page.items.get(0);
        NativeContentItem gif = page.items.get(1);
        assertTrue(photo.isImage());
        assertFalse(photo.isGif());
        assertTrue(gif.isImage());
        assertTrue(gif.isGif());
        assertEquals("https://img.pawchive.pw/thumbnail/data/ab/cd/photo.jpg", photo.imageUrl);
        assertEquals("https://n4.pawchive.pw/data/ab/cd/photo.jpg", PawchiveRepository.original(photo));
        assertEquals("https://n3.pawchive.pw/data/ab/cd/animation.GIF", PawchiveRepository.original(gif));
        assertFalse(page.hasMore);
    }

    @Test public void galleryVideoOnlyPostKeepsStandaloneVideoPolicy() throws Exception {
        PawchiveRepository.GalleryPage page = galleryWithAttachments(GALLERY_VIDEO);
        assertTrue(page.items.isEmpty());
        assertFalse(page.unresolvedDetails);
    }

    @Test public void galleryMixedPostRetainsVideoAttachmentsAndPlaybackIdentity() throws Exception {
        String secondVideo = GALLERY_VIDEO.replace("clip.mp4", "second.mp4").replace("n3.", "n1.");
        PawchiveRepository.GalleryPage page =
                galleryWithAttachments(GALLERY_VIDEO + "," + secondVideo + "," + GALLERY_IMAGE);
        assertEquals(3, page.items.size());
        assertTrue(page.items.get(2).isImage());

        NativeContentItem clip = page.items.get(0);
        assertTrue(PawchiveRepository.isNativeVideo(clip));
        assertEquals("https://file.pawchive.pw/data/ab/cd/clip.mp4", clip.url);
        assertEquals("", clip.imageUrl);
        assertEquals("https://n3.pawchive.pw/data/ab/cd/clip.mp4", PawchiveRepository.original(clip));
        assertEquals("https://pawchive.pw/patreon/user/1/post/2", PawchiveRepository.pageUrl(clip));

        NativeContentItem second = page.items.get(1);
        assertTrue(PawchiveRepository.isNativeVideo(second));
        assertEquals("https://n1.pawchive.pw/data/ab/cd/second.mp4", PawchiveRepository.original(second));
    }

    @Test public void galleryMixedPostAppearsInCreatorGridTabs() throws Exception {
        List<NativeContentItem> items = galleryWithAttachments(GALLERY_IMAGE + "," + GALLERY_VIDEO).items;
        NativeFeedBrowserActivity browser =
                org.robolectric.Robolectric.buildActivity(NativeFeedBrowserActivity.class).get();
        org.robolectric.util.ReflectionHelpers.setField(browser, "fapelloProfileUrl",
                "https://pawchive.pw/patreon/user/1");
        assertEquals(items, creatorTabItems(browser, items, "CREATOR_TAB_ALL"));
        assertEquals(java.util.Collections.singletonList(items.get(0)),
                creatorTabItems(browser, items, "CREATOR_TAB_PICTURES"));
        assertEquals(java.util.Collections.singletonList(items.get(1)),
                creatorTabItems(browser, items, "CREATOR_TAB_VIDEOS"));
    }

    private static List<NativeContentItem> creatorTabItems(NativeFeedBrowserActivity browser,
            List<NativeContentItem> items, String tab) {
        int index = org.robolectric.util.ReflectionHelpers.getStaticField(NativeFeedBrowserActivity.class, tab);
        return org.robolectric.util.ReflectionHelpers.callInstanceMethod(browser, "filterCreatorItems",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(List.class, items),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class, index));
    }

    @Test public void directMediaRejectsForeignHostsAndUnsupportedPaths() {
        assertTrue(PawchiveRepository.isDirectMedia("https://file.pawchive.pw/data/ab/cd/photo.jpg"));
        assertFalse(PawchiveRepository.isDirectMedia("https://file.pawchive.pw.evil.test/data/ab/cd/photo.jpg"));
        assertFalse(PawchiveRepository.isDirectMedia("https://file.pawchive.pw/data/../photo.jpg"));
        assertFalse(PawchiveRepository.isDirectMedia("https://file.pawchive.pw/data/ab/cd/archive.zip"));
    }

    @Test public void videoPostersUseTheIdentifiedClientAndRetireCopiedPhotoArt() {
        String clip = "https://file.pawchive.pw/data/ab/cd/clip.mp4";
        String photo = "https://img.pawchive.pw/thumbnail/data/ab/cd/photo.jpg";
        assertEquals("", PawchiveRepository.savedArtwork(NativeContentItem.KIND_MEDIA, clip, photo));
        assertEquals(photo, PawchiveRepository.savedArtwork(NativeContentItem.KIND_IMAGE,
                "https://file.pawchive.pw/data/ab/cd/photo.jpg", photo));
        assertEquals(PawchiveMediaRequests.USER_AGENT, BunkrMediaPreview.pawchiveHeaders().get("User-Agent"));
        assertEquals(PawchiveRepository.ORIGIN, BunkrMediaPreview.pawchiveHeaders().get("Referer"));
        assertTrue(PawchiveMediaRequests.shouldStopRetrying(403));
        assertTrue(PawchiveMediaRequests.shouldStopRetrying(429));
        assertFalse(PawchiveMediaRequests.shouldStopRetrying(503));
    }

    @Test public void savedVideoKeepsItsIdentityAndRoutesToItsDeclaredServer() throws Exception {
        String identity = "https://file.pawchive.pw/data/ab/cd/clip.mp4";
        String post = "https://pawchive.pw/fanbox/user/1/post/2";
        NativeContentItem clip = new NativeContentItem(NativeContentItem.KIND_MEDIA, "Clip", identity,
                "", "", "https://pawchive.pw/fanbox/user/1", "", "OnlyFap · Pawchive", "Artist")
                .withSourceMedia("https://n3.pawchive.pw/data/ab/cd/clip.mp4", post);
        NativeContentItem saved = OnlyFapVideoMetadata.decode(ContentItemCodec.encode(clip), identity);
        assertNotNull(saved);
        CrazyShitRepository.StreamInfo stream = PlayableSourceRouter.resolve(null, saved);
        assertEquals(identity, saved.url);
        assertEquals("https://n3.pawchive.pw/data/ab/cd/clip.mp4", stream.mediaUrl);
        assertEquals(post, stream.pageUrl);
        assertEquals("https://pawchive.pw/", stream.requestReferer);
        assertFalse(PawchiveRepository.isDeliveryFor(identity, "https://n3.pawchive.pw.other.test/data/ab/cd/clip.mp4"));
        assertFalse(PawchiveRepository.isDeliveryFor(identity, "https://n3.pawchive.pw/data/ab/cd/another.mp4"));
    }

    @Test public void legacyPartialCanExistBeforeProgressWasRecorded() throws IOException {
        android.content.Context app = org.robolectric.RuntimeEnvironment.getApplication();
        long legacyId = -4312L;
        java.io.File parts = new java.io.File(app.getFilesDir(), "download-parts/4312");
        assertFalse(AcceleratedDownloadService.hasPartialDownload(app, legacyId));
        assertTrue(parts.mkdirs());
        java.nio.file.Files.write(new java.io.File(parts, "resource.json").toPath(), new byte[]{1});
        assertFalse(AcceleratedDownloadService.hasPartialDownload(app, legacyId));
        java.nio.file.Files.write(new java.io.File(parts, "part-0").toPath(), new byte[]{1});
        assertTrue(AcceleratedDownloadService.hasPartialDownload(app, legacyId));
    }

    @Test public void downloadRetryUsesVerifiedDeliveryFromSavedItemOrLegacyRow() throws Exception {
        String identity = "https://file.pawchive.pw/data/ab/cd/clip.mp4";
        String delivery = "https://n3.pawchive.pw/data/ab/cd/clip.mp4";
        String post = "https://pawchive.pw/fanbox/user/1/post/2";
        NativeContentItem clip = new NativeContentItem(NativeContentItem.KIND_MEDIA, "Clip", identity,
                "", "", "https://pawchive.pw/fanbox/user/1", "", "OnlyFap · Pawchive")
                .withSourceMedia(delivery, post);
        VideoDownloadStore.Entry modern = new VideoDownloadStore.Entry(1L, "Clip", identity, "",
                "", "video/mp4", 0L, android.app.DownloadManager.STATUS_FAILED, 0L, -1L, "", 0, clip);
        CrazyShitRepository.StreamInfo stream = VideoDownloadStore.resolveRetry(null, modern);
        assertEquals(delivery, stream.mediaUrl);
        assertEquals(post, stream.pageUrl);
        assertEquals(PawchiveRepository.ORIGIN, stream.requestReferer);

        VideoDownloadStore.Entry legacy = new VideoDownloadStore.Entry(2L, "Clip", identity, "",
                delivery, "video/mp4", 0L, android.app.DownloadManager.STATUS_FAILED, 0L, -1L, "", 0);
        assertEquals(delivery, VideoDownloadStore.resolveRetry(null, legacy).mediaUrl);

        VideoDownloadStore.Entry wrong = new VideoDownloadStore.Entry(3L, "Clip", identity, "",
                "https://n3.pawchive.pw/data/ab/cd/other.mp4", "video/mp4", 0L,
                android.app.DownloadManager.STATUS_FAILED, 0L, -1L, "", 0);
        assertNull(VideoDownloadStore.resolveRetry(null, wrong));
    }

    @Test public void oldPhotoGetsAPreviewAndResolvesOnlyThroughItsExactCreator() throws Exception {
        String identity = "https://file.pawchive.pw/data/ab/cd/photo.jpg";
        NativeContentItem photo = new NativeContentItem(NativeContentItem.KIND_IMAGE, "Photo",
                identity, identity, "", "https://pawchive.pw/patreon/user/123", "");
        NativeContentItem saved = ContentItemCodec.decode(ContentItemCodec.encode(photo));
        assertEquals("https://img.pawchive.pw/thumbnail/data/ab/cd/photo.jpg", saved.imageUrl);
        java.util.List<String> requests = new java.util.ArrayList<>();
        PawchiveRepository repo = new PawchiveRepository(route -> {
            requests.add(route);
            return "[{\"service\":\"patreon\",\"user\":\"123\",\"id\":\"4\","
                    + "\"file\":{\"path\":\"/ab/cd/photo.jpg\",\"server\":\"https://n4.pawchive.pw\"}}]";
        });
        assertEquals("https://n4.pawchive.pw/data/ab/cd/photo.jpg", repo.resolve(saved).mediaUrl);
        assertEquals(java.util.Collections.singletonList("/patreon/user/123?o=0"), requests);
    }

    @Test public void fillsPendingDetailsWithABoundedRequestAndKeepsGalleryIdentity() throws Exception {
        java.util.List<String> requests = new java.util.ArrayList<>();
        PawchiveRepository repo = new PawchiveRepository(route -> {
            requests.add(route);
            if (route.contains("?o=0")) {
                return "[{\"service\":\"patreon\",\"user\":\"123\",\"id\":\"4\","
                        + "\"preview_state\":\"pending\",\"has_full\":true,\"file\":{},\"attachments\":[]}]";
            }
            return "{\"service\":\"patreon\",\"user\":\"123\",\"id\":\"4\","
                    + "\"file\":{\"path\":\"/ab/cd/photo.jpg\",\"server\":\"https://n4.pawchive.pw\"}}";
        });
        PawchiveRepository.Creator creator = PawchiveRepository.profile("https://pawchive.pw/patreon/user/123", "Artist");
        PawchiveRepository.GalleryPage page = repo.galleryPage(creator, 0);
        assertEquals(1, page.items.size());
        assertFalse(page.hasMore);
        assertEquals(java.util.Arrays.asList("/patreon/user/123?o=0", "/patreon/user/123/post/4"), requests);
    }

    @Test(expected = IOException.class)
    public void postDetailRejectsDifferentIdentity() throws Exception {
        PawchiveRepository repo = new PawchiveRepository(route ->
                "{\"service\":\"fanbox\",\"user\":\"other\",\"id\":\"2\"}");
        repo.postMedia(new PawchiveRepository.Post("fanbox", "1", "2", "Test"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsUnalignedOffset() {
        PawchiveRepository.pageRoute("/posts", "artist", 16);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsPathInjection() {
        PawchiveRepository.creatorRoute("fanbox", "../other");
    }

    @Test(expected = IOException.class)
    public void invalidJsonIsNotAnEmptySuccess() throws Exception {
        PawchiveRepository.parseCreators("<html>Unavailable</html>");
    }

    @Test(expected = IOException.class)
    public void entirelyMismatchedPageFailsClosed() throws Exception {
        PawchiveRepository.parsePosts("[{\"service\":\"fanbox\",\"user\":\"2\",\"id\":\"1\"}]",
                "fanbox", "1");
    }
}
