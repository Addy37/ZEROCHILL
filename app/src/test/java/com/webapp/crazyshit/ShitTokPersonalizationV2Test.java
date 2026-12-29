package com.webapp.crazyshit;

import org.junit.*;
import static org.junit.Assert.*;
import java.util.*;

public class ShitTokPersonalizationV2Test {
    static final long WALL = 1_800_000_000_000L;
    private NativeContentItem alice, bob;
    @Before public void setup() {
        ShitTokSmartRanker.resetForTest(null);
        ShitTokCommunityPopularity.setScoresForTest(Collections.emptyMap());
        alice = clip("alice", 1); bob = clip("bob", 1);
        ShitTokSmartRanker.register(alice); ShitTokSmartRanker.register(bob);
    }
    @After public void cleanup() { ShitTokSmartRanker.resetForTest(null); ShitTokCommunityPopularity.resetForTest(); }
    private NativeContentItem clip(String creator, int id) {
        return new NativeContentItem("media", "clip", "https://fapello.com/" + creator + "/" + id + "/",
                "", "", creator, "", "OnlyFap", "", 0, .5f);
    }
    private void selectAndPlay() {
        ShitTokSmartRanker.selectAt(alice.url, 1_000, WALL);
        ShitTokSmartRanker.playbackAt(alice.url, true, 1_000);
    }
    @Test public void shortLoopAndFastSwipeDoNotReinforceAPopularCreator() {
        selectAndPlay();
        ShitTokSmartRanker.completionAt(alice.url, 1_000, 2_000, WALL);
        ShitTokSmartRanker.completionAt(alice.url, 1_000, 3_000, WALL);
        ShitTokSmartRanker.leaveAt(3_200, System.currentTimeMillis());
        NativeContentItem another = clip("alice", 2);
        ShitTokCommunityPopularity.setScoresForTest(Collections.singletonMap(
                ZeroChillSocialRepository.contentKey(another.url), 5f));
        assertTrue(ShitTokSmartRanker.score(another) < ShitTokSmartRanker.score(bob));
    }
    @Test public void confirmedLikeWinsEvenIfALateResponseFollowsTheSwipe() {
        for (boolean late : new boolean[]{false, true}) {
            setup();
            selectAndPlay();
            if (late) ShitTokSmartRanker.leaveAt(1_600, WALL);
            ShitTokSmartRanker.actionAt(alice, ShitTokSmartRanker.Action.LIKE, WALL);
            if (!late) ShitTokSmartRanker.leaveAt(1_600, WALL);
            NativeContentItem related = ShitTokFilteredInventoryTest.clip("Alice", 6, 7);
            assertTrue(ShitTokSmartRanker.localScoreAt(related, WALL)
                    > ShitTokSmartRanker.localScoreAt(bob, WALL));
            assertTrue(ShitTokSmartRanker.localScoreAt(clip("alice", 2), WALL) > 0);
        }
    }
    @Test public void reloadingALikeIsNotAnotherTapAndHidingDoesNotAlsoRewardWatchTime() {
        selectAndPlay();
        ShitTokSmartRanker.alreadyLiked(alice.url);
        ShitTokSmartRanker.leaveAt(1_600, WALL);
        assertEquals(0f, ShitTokSmartRanker.localScoreAt(alice, WALL), .001f);
        selectAndPlay();
        ShitTokSmartRanker.actionAt(alice, ShitTokSmartRanker.Action.NOT_INTERESTED, WALL);
        ShitTokSmartRanker.leaveAt(20_000, WALL);
        float afterHide = ShitTokSmartRanker.localScoreAt(alice, WALL);
        assertTrue(afterHide < -.5f);
        ShitTokSmartRanker.actionAt(alice, ShitTokSmartRanker.Action.NOT_INTERESTED, WALL);
        assertEquals(afterHide, ShitTokSmartRanker.localScoreAt(alice, WALL), .001f);
    }
    @Test public void notInterestedOutweighsCompletionAndReplayWhileTheShareSheetIsOpen() {
        selectAndPlay();
        ShitTokSmartRanker.completionAt(alice.url, 4_000, 5_000, WALL);
        ShitTokSmartRanker.completionAt(alice.url, 4_000, 9_000, WALL);
        assertTrue(ShitTokSmartRanker.localScoreAt(alice, WALL) > 0f);
        ShitTokSmartRanker.actionAt(alice, ShitTokSmartRanker.Action.NOT_INTERESTED, WALL);
        ShitTokSmartRanker.leaveAt(10_000, WALL);
        float after = ShitTokSmartRanker.localScoreAt(clip("alice", 3), WALL);
        assertTrue(after < -.5f);
        assertTrue(after < ShitTokSmartRanker.localScoreAt(bob, WALL));
    }
    @Test public void interestsAreBoundedCaseInsensitiveAndRecomputedForAlreadyKnownClips() {
        ShitTokMixPreferences mix = new ShitTokMixPreferences(ShitTokMixPreferences.Order.RECOMMENDED,
                " Alice, ALICE, Evening walk, a3,a4,a5,a6,a7,a8,a9 ");
        assertTrue(mix.matches("An evening walk in the park", ""));
        assertFalse(mix.matches("a9", ""));
        assertEquals(8, mix.interests.split(",").length);
        ShitTokSmartRanker.setMix(mix);
        assertTrue(ShitTokSmartRanker.score(alice) > ShitTokSmartRanker.score(bob));
        ShitTokSmartRanker.setMix(ShitTokMixPreferences.DEFAULT);
        assertEquals(ShitTokSmartRanker.score(bob), ShitTokSmartRanker.score(alice), .001f);
    }
    @Test public void popularityPrioritiesUseRealCountsAndIgnoreUnrelatedMetadata() {
        assertEquals(1_250L, ShitTokMixPreferences.views("1.25K views"));
        assertEquals(5_400_000L, ShitTokMixPreferences.views("Views: 5.4M"));
        assertEquals(1_200L, ShitTokMixPreferences.views("1,200"));
        for (String label : new String[]{"", "02:04", "23 photos", "1.5", "1.2 MB", "-4", "unknown"})
            assertEquals(label, -1L, ShitTokMixPreferences.views(label));
        NativeContentItem large = new NativeContentItem("media", "first", "https://kaotic.com/video/a",
                "", "1.25K", "Kaotic", "");
        NativeContentItem small = new NativeContentItem("media", "second", "https://kaotic.com/video/b",
                "", "100", "Kaotic", "");
        ShitTokSmartRanker.setMix(new ShitTokMixPreferences(ShitTokMixPreferences.Order.VIEWS, ""));
        assertTrue(ShitTokSmartRanker.score(large) > ShitTokSmartRanker.score(small));
        assertTrue(ShitTokSmartRanker.score(small) > ShitTokSmartRanker.score(alice));
        Map<String, Integer> counts = new HashMap<>();
        counts.put(ZeroChillSocialRepository.contentKey(small.url), 37);
        counts.put(ZeroChillSocialRepository.contentKey(large.url), 4);
        ShitTokCommunityPopularity.setLikesForTest(counts);
        ShitTokSmartRanker.setMix(new ShitTokMixPreferences(ShitTokMixPreferences.Order.LIKES, ""));
        assertTrue(ShitTokSmartRanker.score(small) > ShitTokSmartRanker.score(large));
        assertTrue(ShitTokSmartRanker.score(large) > ShitTokSmartRanker.score(alice));
    }
    @Test public void completionAndMeaningfulWatchingRaiseRelatedCreatorAbovePeer() {
        selectAndPlay(); ShitTokSmartRanker.completionAt(alice.url, 10_000, 11_000, WALL);
        assertTrue(ShitTokSmartRanker.localScoreAt(clip("alice", 2), WALL) > ShitTokSmartRanker.localScoreAt(bob, WALL));
        ShitTokSmartRanker.leaveAt(11_000, WALL);
        assertTrue(ShitTokSmartRanker.localScoreAt(alice, WALL) > 1f);
    }
    @Test public void meaningfulWatchWithoutCompletionIsPositive() {
        selectAndPlay(); ShitTokSmartRanker.leaveAt(16_000, WALL);
        assertTrue(ShitTokSmartRanker.localScoreAt(alice, WALL) > 1f);
    }
    @Test public void fastSkipIsNegativeButBufferingFailureAndPauseAreNotDisinterest() {
        selectAndPlay(); ShitTokSmartRanker.leaveAt(2_000, WALL);
        assertTrue(ShitTokSmartRanker.localScoreAt(alice, WALL) < -.5f);
        setup(); ShitTokSmartRanker.selectAt(alice.url, 1_000, WALL);
        ShitTokSmartRanker.leaveAt(60_000, WALL); assertEquals(0f, ShitTokSmartRanker.localScoreAt(alice, WALL), .001f);
        selectAndPlay(); ShitTokSmartRanker.failed(alice.url); ShitTokSmartRanker.leaveAt(2_000, WALL);
        assertEquals(0f, ShitTokSmartRanker.localScoreAt(alice, WALL), .001f);
    }
    @Test public void pausedTimeDoesNotEarnWatchReward() {
        selectAndPlay(); ShitTokSmartRanker.playbackAt(alice.url, false, 2_000);
        ShitTokSmartRanker.leaveAt(900_000, WALL);
        assertEquals(0f, ShitTokSmartRanker.localScoreAt(alice, WALL), .001f);
    }
    @Test public void favoriteStrongPositiveIsBoundedAndRecentSignalOutweighsStale() {
        ShitTokSmartRanker.actionAt(alice, ShitTokSmartRanker.Action.FAVORITE, WALL);
        float favorite = ShitTokSmartRanker.localScoreAt(alice, WALL);
        assertTrue(favorite > 1.5f);
        for (int i = 0; i < 100; i++) ShitTokSmartRanker.actionAt(alice, ShitTokSmartRanker.Action.FAVORITE, WALL);
        assertEquals(favorite, ShitTokSmartRanker.localScoreAt(alice, WALL), .001f);
        assertTrue(ShitTokSmartRanker.localScoreAt(alice, WALL + 28L * 86_400_000) < favorite / 10);
    }
    @Test public void completionCannotBeEarnedBySeekingOrRepeatedCallbacks() {
        selectAndPlay(); ShitTokSmartRanker.completionAt(alice.url, 60_000, 1_100, WALL);
        assertEquals(0f, ShitTokSmartRanker.localScoreAt(alice, WALL), .001f);
        ShitTokSmartRanker.completionAt(alice.url, 60_000, 61_000, WALL);
        float once = ShitTokSmartRanker.localScoreAt(alice, WALL);
        for (int i = 0; i < 50; i++) ShitTokSmartRanker.completionAt(alice.url, 60_000, 61_000, WALL);
        assertEquals(once, ShitTokSmartRanker.localScoreAt(alice, WALL), .001f);
    }
    @Test public void seededExplorationStillContainsLowScoringCreatorsAndIsDeterministic() {
        ShitTokSmartRanker.actionAt(alice, ShitTokSmartRanker.Action.FAVORITE, System.currentTimeMillis());
        List<NativeContentItem> pool = new ArrayList<>();
        for (int i = 0; i < 12; i++) pool.add(clip("alice", i));
        for (int i = 0; i < 12; i++) pool.add(clip("bob", i));
        ShitTokAspectPriority priority = new ShitTokAspectPriority();
        List<NativeContentItem> first = priority.order(pool, new Random(37));
        assertEquals(first, priority.order(pool, new Random(37)));
        assertTrue(first.subList(0, 12).stream().anyMatch(i -> i.uploader.equals("bob")));
    }
}
