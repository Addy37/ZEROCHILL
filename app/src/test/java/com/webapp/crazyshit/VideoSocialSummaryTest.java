package com.webapp.crazyshit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** No network: validates the small 7.0 counter response contract and permanent-error rules. */
@RunWith(RobolectricTestRunner.class)
public class VideoSocialSummaryTest {
    @Test public void combinedSummaryParsesCountsAndCallerLike() throws Exception {
        ZeroChillSocialRepository.VideoSocialState own = ZeroChillSocialRepository
                .parseVideoSocialSummary("[{\"like_count\":42,\"comment_count\":3,\"liked_by_me\":true}]");
        assertEquals(42, own.likeCount);
        assertEquals(3, own.commentCount);
        assertTrue(own.liked);
        assertEquals(-1L, own.viewCount);

        ZeroChillSocialRepository.VideoSocialState signedOut = ZeroChillSocialRepository
                .parseVideoSocialSummary("[{\"like_count\":42,\"comment_count\":3,\"liked_by_me\":false}]");
        assertFalse(signedOut.liked);
    }

    @Test public void newSummaryPreservesLongCountsAndUnknown() throws Exception {
        String base = "[{\"like_count\":42,\"comment_count\":3,\"liked_by_me\":true,\"view_count\":";
        assertEquals(4_300_000_000L, ZeroChillSocialRepository.parseVideoSocialSummary(base + "4300000000}]").viewCount);
        assertEquals(0L, ZeroChillSocialRepository.parseVideoSocialSummary(base + "0}]").viewCount);
        assertEquals(-1L, ZeroChillSocialRepository.parseVideoSocialSummary(base + "null}]").viewCount);
    }

    @Test public void stableVideoIdentityPreservesSocialKeysAndSeparatesAlbumClips() {
        String video = "https://crazyshit.com/cnt/medias/example";
        assertEquals(ZeroChillSocialRepository.contentKey(video),
                ZeroChillSocialRepository.videoViewKey(video + "#comment"));
        assertEquals("", ZeroChillSocialRepository.videoViewKey("https://crazyshit.com/category/example"));
        String erome = "https://www.erome.com/a/album";
        assertEquals(ZeroChillSocialRepository.contentKey(erome + "#clip1"),
                ZeroChillSocialRepository.contentKey(erome + "#clip2"));
        assertNotEquals(ZeroChillSocialRepository.videoViewKey(erome + "#clip1"),
                ZeroChillSocialRepository.videoViewKey(erome + "#clip2"));
        assertEquals(ZeroChillSocialRepository.videoViewKey(erome + "#clip1"),
                ZeroChillSocialRepository.videoViewKey("https://erome.com/a/album/#clip1"));
        assertEquals("", ZeroChillSocialRepository.videoViewKey(erome));
        assertEquals("", ZeroChillSocialRepository.videoViewKey("content://downloads/42"));
    }

    @Test public void bunkrFileAliasesShareAKeyAndAlbumMetadataHidesProviderViews() {
        String file = "https://bunkr.cr/f/slug";
        assertEquals(ZeroChillSocialRepository.contentKey(file), ZeroChillSocialRepository.videoViewKey(file));
        assertEquals(ZeroChillSocialRepository.videoViewKey(file),
                ZeroChillSocialRepository.videoViewKey("https://bunkr.si/v/slug"));
        assertNotEquals(ZeroChillSocialRepository.videoViewKey(file),
                ZeroChillSocialRepository.videoViewKey("https://bunkr.cr/f/other"));
        assertEquals("", ZeroChillSocialRepository.videoViewKey("https://bunkr.cr/a/slug"));
        NativeContentItem album = new NativeContentItem(NativeContentItem.KIND_SERIES,
                "Album", "https://bunkr.cr/a/slug", "", "", "", "", "#8  •  1,234 views  •  16 files");
        assertEquals("#8  •  16 files", BunkrRepository.albumDisplayDescription(album));
    }

    @Test(expected = IllegalStateException.class)
    public void missingFieldsDoNotSilentlyMarkLikeAsFalse() throws Exception {
        ZeroChillSocialRepository.parseVideoSocialSummary("[{\"like_count\":42,\"comment_count\":3}]");
    }

    @Test(expected = IllegalStateException.class)
    public void missingSummaryRowFailsClosed() throws Exception {
        ZeroChillSocialRepository.parseVideoSocialSummary("[]");
    }

    @Test public void permanentHttpErrorsStopAutomaticRetryButServerErrorsCanBackOff() {
        assertTrue(ZeroChillSocialRepository.isPermanentHttpError(
                new ZeroChillSocialRepository.BackendHttpException(401, "Session expired")));
        assertTrue(ZeroChillSocialRepository.isPermanentHttpError(
                new ZeroChillSocialRepository.BackendHttpException(404, "Route missing")));
        assertFalse(ZeroChillSocialRepository.isPermanentHttpError(
                new ZeroChillSocialRepository.BackendHttpException(429, "Slow down")));
        assertFalse(ZeroChillSocialRepository.isPermanentHttpError(
                new ZeroChillSocialRepository.BackendHttpException(503, "Unavailable")));
        assertFalse(ZeroChillSocialRepository.isPermanentHttpError(
                new IllegalStateException("No connectivity")));
    }
    @Test public void committedLikeSurvivesFailedCountRefresh() {
        ZeroChillSocialRepository.VideoLikeState liked = ZeroChillSocialRepository.confirmedVideoLikeWrite(false, null);
        assertTrue(liked.liked); assertFalse(liked.countKnown);
        ZeroChillSocialRepository.VideoLikeState unliked = ZeroChillSocialRepository.confirmedVideoLikeWrite(true, null);
        assertFalse(unliked.liked); assertFalse(unliked.countKnown);
        ZeroChillSocialRepository.VideoLikeState fresh = new ZeroChillSocialRepository.VideoLikeState(42, true);
        assertTrue(ZeroChillSocialRepository.confirmedVideoLikeWrite(false, fresh).countKnown);
        assertEquals(42, ZeroChillSocialRepository.confirmedVideoLikeWrite(false, fresh).count);
    }

}
