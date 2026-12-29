package com.webapp.crazyshit;

import android.app.Application;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class ShitTokSeenStoreTest {
    @Test public void rapidWatchesAndDuplicateLikesKeepTheLatestDurableSnapshot() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        ShitTokSeenStore store = new ShitTokSeenStore(app);
        String liked = "https://kaotic.com/video/favorite";
        for (int i = 0; i < 160; i++) {
            store.watch("https://kaotic.com/video/" + i, "https://cdn.test/" + i + ".mp4?token=old");
            store.heart(liked, "https://cdn.test/liked.mp4?token=" + i);
            store.flush();
        }
        drainDisk();
        ShitTokSeenStore restored = new ShitTokSeenStore(app);
        assertTrue(restored.seen("https://other.test/alias", "https://cdn.test/159.mp4?token=new"));
        assertTrue(restored.seen("https://kaotic.com/video/0", null));
        assertTrue(restored.liked("https://other.test/alias", "https://cdn.test/liked.mp4?token=new"));
        assertEquals(3, restored.likedSize());
    }
    @Test public void stablePostIdentityMatchesSafeRoutesAndKeepsUnrelatedPostsSeparate() {
        assertEquals(ShitTokContentIdentity.page("https://crazyshit.com/cnt/medias/123/old-title?utm_source=x"),
                ShitTokContentIdentity.page("http://www.crazyshit.com/cnt/medias/123/new-title#watch"));
        assertEquals(ShitTokContentIdentity.page("https://fapello.com/video/model/123/"),
                ShitTokContentIdentity.page("https://fapello.com/model/123/"));
        assertNotEquals(ShitTokContentIdentity.page("https://fapello.com/model/124/"),
                ShitTokContentIdentity.page("https://fapello.com/model/123/"));
        assertNotEquals(ShitTokContentIdentity.page("https://fapello.com/other-model/123/"),
                ShitTokContentIdentity.page("https://fapello.com/model/123/"));
        assertNotEquals(ShitTokContentIdentity.page("https://fapello.com/video/123/"),
                ShitTokContentIdentity.page("https://fapello.com/model/123/"));
        assertNotEquals(ShitTokContentIdentity.media("https://one.test/file.mp4"),
                ShitTokContentIdentity.media("https://two.test/file.mp4"));
        assertNotEquals(ShitTokContentIdentity.media("https://one.test/download?token=first"),
                ShitTokContentIdentity.media("https://one.test/download?token=second"));
        assertNotEquals(ShitTokContentIdentity.page("https://other.test/watch?id=1"),
                ShitTokContentIdentity.page("https://other.test/watch?id=2"));
    }

    @Test public void directFilePageIgnoresRotatingSignaturesAndRetainsMeaningfulParameters() {
        ShitTokSeenStore store = new ShitTokSeenStore(RuntimeEnvironment.getApplication());
        store.watch("https://cdn.test/movie.mp4?id=1&token=old", null);
        assertTrue(store.inHistory("https://cdn.test/movie.mp4?token=next&id=1", null));
        assertFalse(store.inHistory("https://cdn.test/movie.mp4?token=next&id=2", null));
        assertFalse(store.inHistory("https://another.test/movie.mp4?token=next&id=1", null));
        store.heart("https://kaotic.com/video/liked", "https://cdn.test/liked.mp4?expires=1");
        assertTrue(store.inHistory("https://other.test/new-page", "https://cdn.test/liked.mp4?expires=2"));
        String imported = "https://kaotic.com/video/online";
        store.importLikes(Collections.singleton(ZeroChillSocialRepository.contentKey(imported)));
        assertTrue(store.inHistory(imported, null));
    }

    @Test public void upgradeRestoresEarlierSignedFilePageKeysForBothSeenAndLiked() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        android.content.SharedPreferences prefs = app.getSharedPreferences("shittok_discovery", 0);
        String serverLike = "https://kaotic.com/video/liked-online";
        prefs.edit().putBoolean(ShitTokRecommendationReset.FLAG, true)
                .putString("seen_v1", new org.json.JSONArray()
                        .put("url:cdn.test/clip.mp4?id=1&token=old")
                        .put("url:cdn.test/download?token=first")
                        .put("crazyshit:post:88")
                        .put("url:cdn.test/clip.mp4?expires=2&id=1").toString())
                .putString("liked_v1", new org.json.JSONArray()
                        .put("url:cdn.test/movie.M3U8?X-Amz-Signature=old&track=3")
                        .put("key:" + ZeroChillSocialRepository.contentKey(serverLike))
                        .put("fapello:post:fixture:42").toString())
                .commit();
        ShitTokSeenStore store = new ShitTokSeenStore(app);
        assertEquals(3, store.seenSize());
        assertEquals(3, store.likedSize());
        assertTrue(store.seen("https://cdn.test/clip.mp4?id=1&token=old", null));
        assertTrue(store.inHistory("https://cdn.test/clip.mp4?token=new&id=1", null));
        assertFalse(store.seen("https://cdn.test/clip.mp4?token=new&id=2", null));
        assertTrue(store.seen("https://cdn.test/download?token=first", null));
        assertFalse(store.seen("https://cdn.test/download?token=second", null));
        assertTrue(store.seen("https://crazyshit.com/cnt/medias/88/new-title", null));
        assertTrue(store.liked("https://cdn.test/movie.M3U8?track=3&X-Amz-Signature=new", null));
        assertFalse(store.liked("https://cdn.test/movie.M3U8?track=4", null));
        assertTrue(store.liked(serverLike, null));
        assertTrue(store.liked("https://fapello.com/fixture/42/", null));
        store.watch("https://kaotic.com/video/new", null);
        store.heart("https://kaotic.com/video/new", null);
        drainDisk();
        ShitTokSeenStore reloaded = new ShitTokSeenStore(app);
        assertTrue(reloaded.seen("https://cdn.test/clip.mp4?id=1", null));
        assertTrue(reloaded.liked("https://cdn.test/movie.M3U8?track=3", null));
        assertFalse(prefs.getString("seen_v1", "").contains("token=old"));
        assertFalse(prefs.getString("liked_v1", "").contains("Signature=old"));
    }

    @Test public void bunkrFileExpiryRotatesAcrossLegacyPageAndMediaKeysOnlyOnItsCdns() {
        Application app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("shittok_discovery", 0).edit()
                .putBoolean(ShitTokRecommendationReset.FLAG, true)
                .putString("seen_v1", new org.json.JSONArray()
                        .put("media:video.cdn.cr/clip.mp4?id=5&ex=2200000000").toString())
                .putString("liked_v1", new org.json.JSONArray()
                        .put("url:media.scdn.st/movie.mp4?token=old&ex=2200000000&track=1").toString())
                .commit();
        ShitTokSeenStore store = new ShitTokSeenStore(app);
        String renewed = "https://video.cdn.cr/clip.mp4?id=5&token=new&ex=2200000123";
        assertTrue(store.inHistory("https://bunkr.cr/f/example", renewed));
        assertTrue(store.seen(renewed, null));
        assertFalse(store.seen(renewed.replace("id=5", "id=6"), null));
        assertFalse(store.seen(renewed.replace("video.", "other."), null));
        String movie = "https://media.scdn.st/movie.mp4?track=1&token=new&ex=2200000123";
        assertTrue(store.liked(movie, null));
        assertFalse(store.liked(movie.replace("track=1", "track=2"), null));
        assertFalse(store.liked(movie.replace("2200000123", "unknown"), null));
    }

    @Test public void keepOtherExParametersDistinct() {
        for (String address : Arrays.asList("https://cdn.cr.example/clip.mp4?ex=1",
                "https://othercdn.cr/clip.mp4?ex=1", "https://video.cdn.cr/download?ex=1",
                "https://video.cdn.cr/clip.mp4?ex=part1", "https://video.cdn.cr/clip.mp4?index=1")) {
            String other = address.replace('1', '2');
            assertNotEquals(ShitTokContentIdentity.media(address), ShitTokContentIdentity.media(other));
            assertNotEquals(ShitTokContentIdentity.page(address), ShitTokContentIdentity.page(other));
            String key = "media:" + address.substring("https://".length());
            assertEquals(key, ShitTokContentIdentity.restoredKey(key));
        }
    }

    @Test public void restoreLeavesMalformedAndUnrelatedKeysUntouched() {
        assertNull(ShitTokContentIdentity.restoredKey(null));
        for (String key : Arrays.asList("", "url:", "key:bad", "media:cdn.test/clip.mp4?token=old",
                "url:/clip.mp4?token=old", "url:bad host/clip.mp4?token=old",
                "url:cdn.test/clip.mp4?token=%zz", "url:cdn.test/download?token=clip.mp4"))
            assertEquals(key, ShitTokContentIdentity.restoredKey(key));
    }

    @Test public void legacyUrlsResetAndNewStreamAliasesSurviveProcessReload() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("chaos_feed", 0).edit().putString("recent_urls",
                "[\"https://crazyshit.com/cnt/medias/5/old\"]").commit();
        ShitTokSeenStore store = new ShitTokSeenStore(app);
        assertFalse(store.seen("https://crazyshit.com/cnt/medias/5/new", null));
        store.watch("https://kaotic.com/video/post", "https://cdn.test/a.mp4?token=old&expires=1");
        store.flush(); drainDisk();
        ShitTokSeenStore restored = new ShitTokSeenStore(app);
        assertTrue(restored.seen("https://different.test/page", "https://cdn.test/a.mp4?token=new&expires=9"));
        assertTrue(restored.seen("https://cdn.test/a.mp4?token=new&expires=9", null));
        assertFalse(app.getSharedPreferences("chaos_feed", 0).contains("recent_urls"));
    }

    @Test public void heartedContentOutlivesOrdinaryHistoryAndMatchesMediaVariants() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        ShitTokSeenStore store = new ShitTokSeenStore(app);
        store.heart("https://kaotic.com/video/liked", "https://cdn.test/liked.mp4?token=a");
        store.watch("https://kaotic.com/video/old", null);
        for (int i = 0; i <= ShitTokSeenStore.SEEN_LIMIT; i++) store.watch("https://kaotic.com/video/" + i, null);
        assertEquals(ShitTokSeenStore.SEEN_LIMIT, store.seenSize());
        assertFalse(store.seen("https://kaotic.com/video/old", null));
        assertTrue(store.liked("https://kaotic.com/video/liked", null));
        assertTrue(store.liked("https://other.test/page", "https://cdn.test/liked.mp4?token=b"));
        store.flush(); drainDisk();
        ShitTokSeenStore restored = new ShitTokSeenStore(app);
        assertTrue(restored.liked("https://kaotic.com/video/liked", null));
        assertEquals(ShitTokSeenStore.SEEN_LIMIT, restored.seenSize());
    }

    @Test public void existingServerLikeKeyIsHardExcludedLocally() {
        ShitTokSeenStore store = new ShitTokSeenStore(RuntimeEnvironment.getApplication());
        String page = "https://kaotic.com/video/already-hearted";
        store.importLikes(java.util.Collections.singleton(ZeroChillSocialRepository.contentKey(page)));
        assertTrue(store.liked(page, null));
        assertFalse(store.liked("https://kaotic.com/video/other", null));
    }

    @Test public void fastSkipDemotesMatchingCreatorMoreThanItsSourcePeer() {
        Application app = RuntimeEnvironment.getApplication();
        ShitTokSmartRanker.resetForTest(app);
        ShitTokCommunityPopularity.setScoresForTest(Collections.emptyMap());
        NativeContentItem skipped = fapello("Alice", "https://fapello.com/alice/101/");
        NativeContentItem neutral = fapello("Bob", "https://fapello.com/bob/202/");
        ShitTokSmartRanker.register(skipped);
        ShitTokSmartRanker.register(neutral);

        long wallNow = System.currentTimeMillis();
        ShitTokSmartRanker.onViewedAt(skipped.url, 1_000L, wallNow);
        ShitTokSmartRanker.onViewedAt(neutral.url, 2_100L, wallNow + 1_100L);

        float skippedPenalty = ShitTokSmartRanker.penalty(skipped);
        float sourceOnlyPenalty = ShitTokSmartRanker.penalty(neutral);
        assertTrue(skippedPenalty > 0.5f);
        assertTrue(sourceOnlyPenalty > 0f);
        assertTrue(skippedPenalty > sourceOnlyPenalty);
        List<NativeContentItem> ordered = new ShitTokAspectPriority().order(
                Arrays.asList(skipped, neutral), new Random(7L));
        assertEquals(neutral.url, ordered.get(0).url);
        ShitTokCommunityPopularity.resetForTest();
        ShitTokSmartRanker.resetForTest(app);
    }

    @Test public void slowTransitionDoesNotCreateFastSkipPenalty() {
        Application app = RuntimeEnvironment.getApplication();
        ShitTokSmartRanker.resetForTest(app);
        NativeContentItem watched = fapello("Alice", "https://fapello.com/alice/303/");
        NativeContentItem next = fapello("Bob", "https://fapello.com/bob/404/");
        ShitTokSmartRanker.register(watched);
        ShitTokSmartRanker.register(next);

        ShitTokSmartRanker.onViewedAt(watched.url, 1_000L, 100_000L);
        ShitTokSmartRanker.onViewedAt(next.url,
                1_000L + ShitTokSmartRanker.FAST_SKIP_MS + 1L,
                100_000L + ShitTokSmartRanker.FAST_SKIP_MS + 1L);

        assertEquals(0f, ShitTokSmartRanker.penalty(watched), 0.001f);
        ShitTokSmartRanker.resetForTest(app);
    }

    @Test public void additiveRewardProfileSurvivesReloadWithoutTouchingHistoryOrLegacySkips() throws Exception {
        android.content.Context app = org.robolectric.RuntimeEnvironment.getApplication();
        ShitTokSmartRanker.resetForTest(app);
        app.getSharedPreferences("playback_history", 0).edit().putString("upgrade_sentinel", "keep").commit();
        NativeContentItem favorite = fapello("Alice", "https://fapello.com/alice/1/");
        ShitTokSmartRanker.action(favorite, ShitTokSmartRanker.Action.FAVORITE);
        float before = ShitTokSmartRanker.score(favorite);
        ShitTokSmartRanker.flush();
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
        while (!app.getSharedPreferences("shittok_smart_ranker_v1", 0).contains("creator_rewards_v2")
                && System.nanoTime() < deadline) Thread.sleep(1);
        assertTrue(app.getSharedPreferences("shittok_smart_ranker_v1", 0).contains("creator_rewards_v2"));
        org.robolectric.util.ReflectionHelpers.setStaticField(ShitTokSmartRanker.class, "app", null);
        ShitTokSmartRanker.initialize(app);
        assertEquals(before, ShitTokSmartRanker.score(favorite), .01f);
        assertEquals("keep", app.getSharedPreferences("playback_history", 0).getString("upgrade_sentinel", ""));
        ShitTokSmartRanker.resetForTest(app);
    }

    private static NativeContentItem fapello(String creator, String url) {
        return new NativeContentItem(
                NativeContentItem.KIND_MEDIA,
                creator + " clip",
                url,
                "",
                "",
                creator,
                "",
                "Fapello",
                "",
                0L,
                9f / 16f
        );
    }

    private static void drainDisk() throws Exception {
        ExecutorService disk = ReflectionHelpers.getStaticField(ShitTokSeenStore.class, "DISK");
        disk.submit(() -> {}).get(5, TimeUnit.SECONDS);
    }
}
