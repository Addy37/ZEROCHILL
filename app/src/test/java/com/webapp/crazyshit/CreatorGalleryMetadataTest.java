package com.webapp.crazyshit;

import android.app.Application;

import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.Instant;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class CreatorGalleryMetadataTest {
    private static final long PUBLISHED = Instant.parse("2025-09-03T02:03:04Z").toEpochMilli();
    private static final String PROFILE = "https://cum.st/creators/onlyfans/123";

    private NativeContentItem clip() {
        return new NativeContentItem(NativeContentItem.KIND_MEDIA, "Sample #painting",
                "https://fixture.invalid/page", "", "", PROFILE, "", "Fixture");
    }

    @Test public void publicationFieldsAreStrictAndNeverDerivedFromFilenamesOrRelativeDates() {
        for (String value : List.of("2025-09-03T02:03:04Z", "2025-09-03 02:03:04",
                "2025-09-03T04:03:04+02:00", Long.toString(PUBLISHED / 1000), Long.toString(PUBLISHED))) {
            assertEquals(value, PUBLISHED, GalleryPost.date(value));
        }
        for (String value : List.of("yesterday", "2025-02-30", "2025-01", "http://example.org/2025-09-01",
                "164", "", "2025-09-03T25:65:00Z")) assertEquals(0, GalleryPost.date(value));
        GalleryPost unknown = GalleryPost.fromCard(Jsoup.parse(
                "<time datetime='2024-01-02'></time><a>2024-01-03 Movie 1:02</a><span class='duration'>7:45</span>")
                .selectFirst("a"));
        assertSame(GalleryPost.EMPTY, unknown);
    }

    @Test public void verifiedClockPrefersProviderThenLegacyThenPlaybackAndRejectsInvalidValues() {
        NativeContentItem item = clip();
        assertEquals("", GalleryDuration.label(item));
        assertEquals("2:00:01", GalleryDuration.label(item, 7_201_400));
        assertEquals("", GalleryDuration.label(item, Long.MAX_VALUE));
        assertEquals("1:01", GalleryDuration.label(item.withGalleryPost(GalleryPost.of(0, 61_000, "")), 125_000));
        assertEquals("2:05", GalleryDuration.label(new NativeContentItem(NativeContentItem.KIND_MEDIA,
                "Clip", "page", "", "", "", "", "02:05"), 321_000));
        assertEquals("", GalleryDuration.label(new NativeContentItem(NativeContentItem.KIND_IMAGE,
                "Pic", "page", "", "", "", "", "02:05"), 321_000));
        assertEquals(61_500, GalleryDuration.parseMillis("61.5", false));
        assertEquals(61_500, GalleryDuration.parseMillis("61500", true));
        assertEquals(61_500, GalleryDuration.parseMillis("PT1M1.5S", false));
        for (String bad : List.of("00:00", "0", "NaN", "-4", "99:60", "three", "1:02 ago",
                "99:99:99", "PT123456789123456789H", "9999999999999")) {
            assertEquals(bad, 0, GalleryDuration.parseMillis(bad, false));
        }
    }

    @Test public void tagsCaptionsAndCategoryAreBoundedLocalAndRoundTripAcrossSessionStorage() throws Exception {
        GalleryPost post = GalleryPost.fromJson(new JSONObject("""
                {"datePublished":"2025-09-03T02:03:04Z","duration":"PT1M5S",
                 "tags":["Landscape", {"name":"City"}, "https://example.invalid/private", "<script>private</script>"],
                 "category":"Art","caption":"Late sunset","mediaUrl":"private"}
                """));
        NativeContentItem item = clip().withGalleryPost(post)
                .withSourceMedia("original", "page").withCreatorIdentity(List.of("Alias"), List.of(PROFILE));
        NativeContentItem restored = ContentItemCodec.decode(ContentItemCodec.encode(item));
        assertEquals(PUBLISHED, restored.publishedAtMillis);
        assertEquals("1:05", GalleryDuration.label(restored));
        assertEquals("original", restored.sourceMediaUrl);
        assertEquals("Alias", restored.creatorAliases.get(0));
        assertTrue(new CreatorGalleryFilter(" ART #city sunset #painting ", 0).matches(restored));
        assertFalse(new CreatorGalleryFilter("#paint", 0).matches(restored));
        assertFalse(new CreatorGalleryFilter("private", 0).matches(restored));
        assertFalse(new CreatorGalleryFilter("fixture.invalid", 0).matches(restored));
        assertTrue(GalleryPost.fromJson(new JSONObject().put("caption", "a".repeat(5000))).keywords.length() <= 320);
        assertSame(GalleryPost.EMPTY, ContentItemCodec.decode(new JSONObject().put("kind", "media")).galleryPost);
        assertEquals(CreatorGalleryFilter.SOURCE, new CreatorGalleryFilter("", 102).order);
    }

    @Test public void reconciliationEnrichesOldRecordsOnceWithoutChangingIdentityOrCursor() {
        String id = BunkrGallerySessionStore.createCreator("Fixture", PROFILE, "fixture");
        NativeContentItem old = clip();
        NativeContentItem updated = old.withGalleryPost(GalleryPost.of(PUBLISHED, 54_000, "Study"));
        BunkrGallerySessionStore.replace(id, List.of(old), 3, true);
        assertTrue(BunkrGallerySessionStore.reconcileItems(id, List.of(updated), 10).dirty);
        BunkrGallerySessionStore.Snapshot saved = BunkrGallerySessionStore.snapshot(id);
        assertEquals(1, saved.items.size());
        assertEquals(3, saved.currentPage);
        assertTrue(saved.endReached);
        assertEquals(old.url, saved.items.get(0).url);
        assertEquals("0:54", GalleryDuration.label(saved.items.get(0)));
        assertEquals(PUBLISHED, saved.items.get(0).publishedAtMillis);
        BunkrGallerySessionStore.reconciliationSaved(id);
        assertFalse(BunkrGallerySessionStore.reconcileItems(id, List.of(updated, old), 10).dirty);
    }

    @Test public void onlyHavenUsesPerFileDurationsAndNeverAssignsParentTimeToMultipleClips() throws Exception {
        RemoteSourceConfigManager.initialize(RuntimeEnvironment.getApplication());
        OnlyHavenRepository.Creator creator = new OnlyHavenRepository.Creator("onlyfans", "123", "Fixture", PROFILE, "");
        String body = """
                [{"title":"First","published":"2025-09-03T02:03:04Z","tags":["painting"],"duration":499,
                  "files":[{"url":"https://cdn.cum.st/media/clip/original.mp4","duration_ms":76000},
                           {"url":"https://cdn.cum.st/media/other/original.mp4"}]},
                 {"title":"Second","duration":18,"file":{"url":"https://cdn.cum.st/media/solo/original.mp4"}}]
                """;
        List<NativeContentItem> items = new OnlyHavenRepository().loadPosts(
                RemoteSourceConfigManager.snapshot().onlyHaven, creator, 0, 25, () -> body,
                () -> { throw new AssertionError("Unexpected fallback"); }).items;
        assertEquals(3, items.size());
        assertEquals("1:16", GalleryDuration.label(items.get(0)));
        assertEquals("", GalleryDuration.label(items.get(1)));
        assertEquals("0:18", GalleryDuration.label(items.get(2)));
        assertEquals(PUBLISHED, items.get(1).publishedAtMillis);
        assertTrue(new CreatorGalleryFilter("#painting", 0).matches(items.get(0)));
    }

    @Test public void pawchiveMixedPostKeepsDateTagsAndOnlyItsVideoDuration() throws Exception {
        PawchiveRepository repo = new PawchiveRepository(route -> {
            assertEquals("/patreon/user/1?o=50", route);
            return """
                    [{"service":"patreon","user":"1","id":"2","title":"Art","published":"2025-09-03T02:03:04Z",
                      "tags":["Study"],"attachments":[{"path":"/ab/cd/photo.jpg","server":"https://n4.pawchive.pw"},
                        {"path":"/ab/cd/clip.mp4","server":"https://n3.pawchive.pw","duration":91}]}]
                    """;
        });
        List<NativeContentItem> items = repo.galleryPage(PawchiveRepository.profile(
                "https://pawchive.pw/patreon/user/1", "Artist"), 50).items;
        assertEquals(2, items.size());
        assertEquals("", GalleryDuration.label(items.get(0)));
        assertEquals("1:31", GalleryDuration.label(items.get(1)));
        assertEquals(PUBLISHED, items.get(1).publishedAtMillis);
        assertTrue(new CreatorGalleryFilter("#study", 0).matches(items.get(0)));
    }
}
