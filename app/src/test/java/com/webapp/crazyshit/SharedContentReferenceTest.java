package com.webapp.crazyshit;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SharedContentReferenceTest {
    static final String MEMBER = "01234567-89ab-cdef-8123-456789abcdef";
    static final String COLLECTION = "abcdef01-2345-6789-abcd-ef0123456789";

    @Test public void shittokKeepsTheExistingRichVideoContract() throws Exception {
        SocialVideoReference video = SocialVideoReference.fromItem(item("media",
                "https://crazyshit.com/cnt/medias/123/clip", "https://crazyshit.com/media/poster.jpg"));
        SharedContentReference reference = SharedContentReference.shittok(video);
        assertSame(video, reference.legacyVideo);
        assertEquals(4, video.toJson().length());
        assertEquals(1500, reference.noteLimit());
        assertEquals(video.pageUrl, reference.externalUrl());
    }

    @Test public void showsAndSpotlightKeepCanonicalPagesAndPublicMetadata() {
        SharedContentReference shows = roundTrip(item("media", "https://efukt.com/watch/episode/",
                "https://efukt.com/poster.jpg"), SharedContentReference.Kind.VIDEO);
        assertEquals("Creator · eFukt", shows.subtitle());

        SharedContentReference series = roundTrip(item("series", "https://efukt.com/series/title/",
                "https://efukt.com/series.jpg"), SharedContentReference.Kind.SHOW);
        assertEquals("efukt", series.source);

        SharedContentReference search = roundTrip(item("category", "https://kaotic.com/category/action/",
                "https://kaotic.com/poster.jpg"), SharedContentReference.Kind.SHOW);
        assertEquals("kaotic", search.source);
    }

    @Test public void onlyFapGalleriesAndAlbumsKeepKindInsteadOfLookingLikeVideos() {
        roundTrip(item("creator", "https://fapello.com/sample-creator/",
                "https://fapello.com/avatar.jpg"), SharedContentReference.Kind.CREATOR);
        roundTrip(item("creator", "https://cum.st/creators/sample/42",
                "https://img.cum.st/creator/42/avatar.webp"), SharedContentReference.Kind.CREATOR);
        roundTrip(item("series", "https://bunkr.cr/a/TestAlbum",
                "https://cdn.cr/album.jpg"), SharedContentReference.Kind.ALBUM);
        roundTrip(item("series", "https://www.erome.com/a/TestAlbum",
                "https://s1.erome.com/album.jpg"), SharedContentReference.Kind.ALBUM);
        roundTrip(item("image", "https://www.erome.com/a/TestAlbum#img-abc123",
                "https://s1.erome.com/abc123.jpg"), SharedContentReference.Kind.PHOTO);
        roundTrip(item("media", "https://www.erome.com/a/TestAlbum#abc123",
                "https://s1.erome.com/abc123.jpg"), SharedContentReference.Kind.VIDEO);
        roundTrip(item("image", "https://bunkr.cr/f/file-token.jpg",
                "https://cdn.cr/file.webp"), SharedContentReference.Kind.PHOTO);
        roundTrip(item("media", "https://bunkr.cr/f/file-token.mp4",
                "https://cdn.cr/file.webp"), SharedContentReference.Kind.VIDEO);
    }

    @Test public void onlyHavenKeepsStableMediaKeysAndRejectsUnrelatedOrSignedArtwork() {
        String profile = "https://cum.st/creators/fansly/42";
        String videoUrl = "https://cdn.cum.st/media/fixtureVideo/original.mp4";
        String thumbnail = "https://img.cum.st/thumbnail/fixtureVideo/preview.webp";
        NativeContentItem video = new NativeContentItem("media", "A title", videoUrl, thumbnail,
                "", profile, "", "", "Creator");
        SharedContentReference sharedVideo = roundTrip(video, SharedContentReference.Kind.VIDEO);
        assertEquals(videoUrl, sharedVideo.externalUrl());
        assertEquals(thumbnail, sharedVideo.thumbnail);
        assertEquals("Creator", sharedVideo.creator);
        String photo = "https://cdn.cum.st/media/fixturePhoto/original.jpg";
        assertEquals("", SharedContentReference.fromItem(item("media", videoUrl, photo)).thumbnail);
        assertNull(SharedContentReference.fromItem(item("media", videoUrl + "?token=private", thumbnail)));
        assertEquals(photo, roundTrip(item("image", photo, photo), SharedContentReference.Kind.PHOTO).externalUrl());
    }

    @Test public void likedHistoryAndWatchLaterUsePersistedMetadataAndLegacyFallback() {
        NativeContentItem saved = item("media", "https://efukt.com/watch/clip/",
                "https://efukt.com/clip.jpg");
        PlaybackHistoryStore.Item history = new PlaybackHistoryStore.Item("Legacy title", saved.url,
                "https://efukt.com/old.jpg", 25, 50, 0, false, true, saved);
        SharedContentReference liked = SharedContentReference.fromItem(saved);
        SharedContentReference restored = SharedContentReference.fromHistory(history);
        assertEquals(liked.body(""), restored.body(""));
        assertEquals("Creator", restored.creator);
        assertEquals(saved.imageUrl, restored.thumbnail);
        SharedContentReference watchLater = SharedContentReference.fromItem(
                OnlyFapVideoMetadata.basic("Saved video", saved.url, saved.imageUrl));
        assertEquals(saved.url, watchLater.url);
        assertEquals("Saved video", watchLater.title);
        assertEquals(saved.imageUrl, watchLater.thumbnail);
    }

    @Test public void pawchiveSharesExactPostAttachmentWithoutSendingItsDeliveryUrl() {
        String identity = "https://file.pawchive.pw/data/ab/cd/sample.jpg";
        String profile = "https://pawchive.pw/onlyfans/user/42";
        String post = profile + "/post/24";
        NativeContentItem photo = new NativeContentItem("image", "Photo", identity, "", "", profile, "",
                "", "Creator").withSourceMedia("https://s1.pawchive.pw/data/ab/cd/sample.jpg", post);
        SharedContentReference shared = roundTrip(photo, SharedContentReference.Kind.PHOTO);
        assertEquals(post, shared.externalUrl());
        assertTrue(shared.url.startsWith(post + "#media-"));
        assertFalse(shared.body("").contains("sample.jpg"));
        assertNull(SharedContentReference.fromItem(photo.withSourceMedia("", "")));
    }

    @Test public void profilesAndCollectionsCarryOnlyOpaqueIdsAndRejectUntrustedLinks() {
        SharedContentReference profile = SharedContentReference.member(MEMBER, "");
        SharedContentReference collection = SharedContentReference.member(MEMBER, COLLECTION);
        assertEquals(MEMBER, profile.memberId());
        assertEquals(MEMBER, collection.memberId());
        assertEquals(COLLECTION, collection.collectionId());
        assertEquals(SharedContentReference.Kind.COLLECTION, SharedContentReference.decode(collection.body("")).reference.kind);
        assertFalse(collection.body("").contains("Title:"));
        assertFalse(collection.body("").contains("Preview:"));
        assertNull(SharedContentReference.fromMemberLink(collection.url + "?access=override"));
        assertNull(SharedContentReference.fromMemberLink(collection.url.replace("://share", "://lookalike")));
        assertNull(SharedContentReference.decode(collection.body("") + "\nTitle: Leaked title"));
    }

    @Test public void invalidAndExpiringUrlsAreRejectedAndSpoofedPostersAreDiscarded() {
        for (String url : new String[]{
                "content://downloads/456", "file:///sdcard/video.mp4",
                "https://efukt.com/file.mp4?token=secret",
                "https://erome.com/a/TestAlbum#img-12345",
                "https://bunkr.cr.evil.example/f/clip",
                "https://efukt.com@evil.example/clip",
                "https://www.wikifeet.com/media/clip"
        }) {
            assertNull(url, SharedContentReference.fromItem(item("media", url, "")));
        }
        assertNull(SharedContentReference.decode("ZeroChill shared photo\nfile:///private/photo\nTitle: Private"));
        SharedContentReference reference = SharedContentReference.fromItem(item("media",
                "https://efukt.com/watch/episode/", "https://outside.example/private.jpg"));
        assertEquals("", reference.thumbnail);
        String note = "a".repeat(reference.noteLimit());
        assertTrue(reference.body(note).length() <= 2000);
        assertEquals(note, SharedContentReference.decode(reference.body(note)).note);
    }

    static NativeContentItem item(String kind, String page, String poster) {
        return new NativeContentItem(kind, "A title", page, poster, "", "Creator", "");
    }

    private static SharedContentReference roundTrip(NativeContentItem item, SharedContentReference.Kind kind) {
        SharedContentReference first = SharedContentReference.fromItem(item);
        assertNotNull(item.url, first);
        SharedContentReference.Message decoded = SharedContentReference.decode(first.body("A note\n\nsecond line"));
        assertNotNull(decoded);
        assertEquals("A note\n\nsecond line", decoded.note);
        assertEquals(kind, decoded.reference.kind);
        assertEquals(first.url, decoded.reference.url);
        assertEquals(item.title, decoded.reference.title);
        assertEquals(first.thumbnail, decoded.reference.thumbnail);
        assertEquals(first.creator, decoded.reference.creator);
        return decoded.reference;
    }
    @Test public void shitShowUsesTheRichVideoContractAndARestrictedCompatibilityFallback() throws Exception {
        String page = "https://www.crazyshit.com/shitshow/sample-story/";
        SharedContentReference story = SharedContentReference.fromItem(item("media", page, ""));
        assertNotNull(story);
        assertNotNull(story.legacyVideo);
        assertEquals("crazyshit", story.legacyVideo.source);
        assertEquals(page, story.legacyVideo.toJson().getString("page_url"));
        String rejected = "{\"code\":\"22023\",\"message\":\"Invalid video share\"}";
        assertTrue(ZeroChillSocialRepository.useShitShowCompatibilityShare(page, 400, rejected));
        assertFalse(ZeroChillSocialRepository.useShitShowCompatibilityShare(page, 403, rejected));
        assertFalse(ZeroChillSocialRepository.useShitShowCompatibilityShare(page, 400,
                "{\"code\":\"22023\",\"message\":\"Invalid recipient\"}"));
        for (String invalid : new String[]{
                "https://crazyshit.com/shitshow/", "https://crazyshit.com/shitshow/id/extra",
                "https://crazyshit.com/shitshow/id%2fextra", "https://crazyshit.com/shitshow/file.mp4",
                "https://crazyshit.com/shitshow/id?raw=1", "https://crazyshit.com/shitshow/id#part",
                "https://crazyshit.com:443/shitshow/id", "https://user@crazyshit.com/shitshow/id",
                "https://other.crazyshit.com/shitshow/id", "https://crazyshit.com.invalid/shitshow/id"}) {
            assertFalse(SocialVideoReference.isShitShowStory(invalid));
            assertNull(SharedContentReference.fromItem(item("media", invalid, "")));
            assertFalse(ZeroChillSocialRepository.useShitShowCompatibilityShare(invalid, 400, rejected));
        }
    }

    @Test public void memeSharesTheExactPageAndCanResolveNonPlaceholderPhotoMetadata() {
        String page = "https://crazyshit.com/memes/123-sample";
        SharedContentReference meme = SharedContentReference.fromItem(item(NativeContentItem.KIND_MEME, page, ""));
        assertNotNull(meme);
        assertEquals(SharedContentReference.Kind.PHOTO, meme.kind);
        assertEquals(page, meme.externalUrl());
        assertNull(SharedContentReference.fromItem(item(NativeContentItem.KIND_MEME,
                "https://crazyshit.com/memes/recent", "")));
        org.jsoup.nodes.Document fixture = org.jsoup.Jsoup.parse(
                "<meta property=og:image content=/logo.png><meta name=twitter:image content=/photo.jpg>", page);
        assertEquals("https://crazyshit.com/photo.jpg", new MemeRepository().sharedPhoto(fixture));
    }

}
