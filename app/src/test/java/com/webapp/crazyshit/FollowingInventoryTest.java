package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class FollowingInventoryTest {
    @Test public void linkedBunkrAndFapelloShareTheFirstForegroundRefillWithoutAnIndex() {
        Context context = RuntimeEnvironment.getApplication();
        String album = "https://bunkr.cr/a/abc123";
        NativeContentItem primary = creator("LinkedProfile");
        favorite(context, primary.withCreatorIdentity(Collections.emptyList(),
                Arrays.asList(primary.url, album, album + "/")));
        List<String> requested = Collections.synchronizedList(new java.util.ArrayList<>());
        FollowingInventory inventory = new FollowingInventory(context, false, new FollowingInventory.PageLoader() {
            @Override public List<NativeContentItem> searchBunkr(String name) {
                throw new AssertionError("An explicitly linked album needs no search");
            }
            @Override public List<NativeContentItem> load(FavoriteCreatorUpdateScanner.Profile profile, int page) {
                requested.add(profile.item.url);
                if (page > 1) return Collections.emptyList();
                if (profile.source.equals("bunkr")) return List.of(bunkr("one"), bunkr("two"));
                return List.of(video("newest", 900, .6f), video("new", 800, .6f), video("recent", 700, .6f));
            }
        });
        FollowingInventory.Batch batch = inventory.next(() -> true);
        assertEquals(Arrays.asList(primary.url, album), requested);
        assertEquals(5, batch.items.size());
        assertEquals(List.of("fapello", "bunkr", "fapello", "bunkr", "fapello"),
                batch.items.stream().map(clip -> clip.source).collect(Collectors.toList()));
        assertTrue(batch.items.stream().allMatch(clip -> primary.title.equals(clip.creator.item.title)));
    }

    @Test public void smallProviderGetsARequestDespiteManyFapelloFavoritesAndPageCap() {
        Context context = RuntimeEnvironment.getApplication();
        for (int i = 0; i < 15; i++) favorite(context, "FapelloFavorite" + i);
        favorite(context, new NativeContentItem("creator", "LinkedBunkr", "https://bunkr.cr/a/abc678",
                "", "", "", "", "", "LinkedBunkr"));
        AtomicInteger requests = new AtomicInteger();
        FollowingInventory inventory = new FollowingInventory(context, true, (profile, page) -> {
            requests.incrementAndGet();
            if ("bunkr".equals(profile.source)) return List.of(bunkr("only"));
            return List.of(video(profile.name, 500, .6f));
        }, new Random(17));
        FollowingInventory.Batch batch = inventory.next(() -> true);
        assertTrue(requests.get() <= 6);
        assertTrue(batch.items.stream().anyMatch(clip -> clip.source.equals("bunkr")));
    }

    @Test public void aFavoriteWithoutBunkrLinksNeverTriggersAnAlbumSearch() {
        Context context = RuntimeEnvironment.getApplication();
        favorite(context, "SoloProfile");
        AtomicInteger lookups = new AtomicInteger();
        FollowingInventory inventory = new FollowingInventory(context, false, new FollowingInventory.PageLoader() {
            @Override public List<NativeContentItem> searchBunkr(String name) {
                lookups.incrementAndGet();
                return Collections.emptyList();
            }
            @Override public List<NativeContentItem> load(FavoriteCreatorUpdateScanner.Profile profile, int page) {
                return page == 1 ? List.of(video("solo", 0, .6f)) : Collections.emptyList();
            }
        });
        assertEquals(1, inventory.next(() -> true).items.size());
        assertTrue(inventory.next(() -> true).items.isEmpty());
        assertEquals(0, lookups.get());
    }

    @Test public void legacyBunkrRouteRequiresOneExactAlbumAndReusesItAcrossPages() {
        Context context = RuntimeEnvironment.getApplication();
        favorite(context, new NativeContentItem("creator", "Legacy Profile", "https://bunkr.cr/f/abc123",
                "", "", "", "", "", "Legacy Profile"));
        NativeContentItem exact = new NativeContentItem("category", "Legacy-Profile",
                "https://bunkr.cr/a/exact123", "", "", "", "");
        NativeContentItem ambiguous = new NativeContentItem("category", "Legacy Profile",
                "https://bunkr.cr/a/other123", "", "", "", "");
        NativeContentItem other = new NativeContentItem("category", "Legacy Profile and Others",
                "https://bunkr.cr/a/mixed123", "", "", "", "");
        AtomicInteger searches = new AtomicInteger();
        List<String> loaded = Collections.synchronizedList(new java.util.ArrayList<>());
        FollowingInventory.PageLoader loader = new FollowingInventory.PageLoader() {
            @Override public List<NativeContentItem> searchBunkr(String name) {
                return searches.incrementAndGet() == 1 ? List.of(other, exact, ambiguous) : List.of(other, exact);
            }
            @Override public List<NativeContentItem> load(FavoriteCreatorUpdateScanner.Profile profile, int page) {
                loaded.add(profile.item.url);
                return page == 1 ? List.of(bunkr("verified")) : Collections.emptyList();
            }
        };
        assertTrue(new FollowingInventory(context, true, loader).next(() -> true).items.isEmpty());
        assertTrue(loaded.isEmpty());
        FollowingInventory verified = new FollowingInventory(context, true, loader);
        assertEquals(1, verified.next(() -> true).items.size());
        assertTrue(verified.next(() -> true).items.isEmpty());
        assertEquals(2, searches.get());
        assertEquals(List.of(exact.url, exact.url), loaded);
    }

    @Test public void freshClipJustPastTheBatchLimitSurvivesWatchedNewerUploads() {
        Context context = RuntimeEnvironment.getApplication();
        favorite(context, "KeepFresh");
        List<NativeContentItem> videos = new java.util.ArrayList<>();
        for (int i = 0; i < FollowingInventory.BATCH_SIZE; i++) videos.add(video("watched" + i, i + 10, .6f));
        NativeContentItem unseen = video("unseen", 1, .6f);
        videos.add(unseen);
        FollowingInventory inventory = new FollowingInventory(context, true, (profile, page) -> videos);
        List<FollowingInventory.Candidate> delivered = new java.util.ArrayList<>();
        inventory.refill(() -> true, () -> false, item -> item != unseen, delivered::addAll);
        assertEquals(FollowingInventory.BATCH_SIZE, delivered.size());
        assertSame(unseen, delivered.get(0).item);
    }

    @Test public void precedingProviderBreaksTiesWithinACreatorWithoutPromotingAWatchedClip() {
        CreatorGallerySpec creator = CreatorGallerySpec.from(creator("Alternating"));
        FollowingInventory.Candidate recent = new FollowingInventory.Candidate(video("top", 900, .6f), creator);
        FollowingInventory.Candidate alternate = new FollowingInventory.Candidate(bunkr("other"), creator);
        List<FollowingInventory.Candidate> items = List.of(recent, alternate);
        assertEquals(List.of(alternate, recent), FollowingInventory.order(items,
                Collections.emptyList(), "fapello", item -> false));
        assertEquals(items, FollowingInventory.order(items,
                Collections.emptyList(), "fapello", item -> item == alternate.item));
    }

    private static NativeContentItem bunkr(String id) {
        return new NativeContentItem("media", id, "https://bunkr.cr/f/" + id,
                "", "", "Bunkr", "", "Bunkr", "", 1, .6f);
    }

    @Test public void noFavoritesNeedsNeitherAccountNorProvider() {
        FollowingInventory inventory = new FollowingInventory(RuntimeEnvironment.getApplication(), false,
                (profile, page) -> { throw new AssertionError("No favorites should start no requests"); });
        assertEquals(FollowingInventory.State.NO_FAVORITES, inventory.next(() -> true).state);
    }

    @Test public void pagesPastDuplicatesAndWorksWhenAnotherCreatorFails() {
        Context context = RuntimeEnvironment.getApplication();
        favorite(context, "AaaFollowingOffline");
        favorite(context, "ZzzFollowingOnline");
        NativeContentItem first = video("101", 30, .6f);
        NativeContentItem older = video("102", 10, 1.7f);
        NativeContentItem photo = new NativeContentItem("image", "photo", "https://fapello.com/photo/103/", "", "", "", "");
        AtomicInteger successfulRequests = new AtomicInteger();
        FollowingInventory inventory = new FollowingInventory(context, true, (profile, page) -> {
            if (profile.name.startsWith("Aaa")) throw new IOException("fixture provider failure");
            successfulRequests.incrementAndGet();
            if (page == 1) return Arrays.asList(first, first, photo);
            if (page == 2) return Arrays.asList(first, older);
            return Collections.emptyList();
        });
        List<NativeContentItem> result = new java.util.ArrayList<>();
        FollowingInventory.State state = FollowingInventory.State.MORE;
        for (int i = 0; i < 5 && state == FollowingInventory.State.MORE; i++) {
            FollowingInventory.Batch batch = inventory.next(() -> true);
            result.addAll(videos(batch));
            state = batch.state;
        }
        assertEquals(Arrays.asList(first, older), result);
        assertEquals(FollowingInventory.State.FAILED, state);
        assertEquals(3, successfulRequests.get());
        assertTrue(inventory.next(() -> true).items.isEmpty());
        assertEquals(3, successfulRequests.get());
    }

    @Test public void preparedCacheSuppliesVideosBeforeAProviderRequest() {
        Context context = RuntimeEnvironment.getApplication();
        NativeContentItem creator = favorite(context, "FollowingPrepared");
        CreatorGallerySpec spec = CreatorGallerySpec.from(creator);
        String id = BunkrGallerySessionStore.createCreator(creator.title, creator.url, spec.sessionKey);
        List<NativeContentItem> videos = Arrays.asList(video("701", 50, 1.7f), video("702", 30, 1f),
                video("703", 20, .6f), video("704", 10, .6f));
        BunkrGallerySessionStore.recordCreatorBatch(context, id, videos, false, new org.json.JSONObject());
        FollowingInventory inventory = new FollowingInventory(context, false,
                (profile, page) -> { throw new AssertionError("Cached initial runway should satisfy demand"); });
        assertEquals(videos, videos(inventory.next(() -> true)));
    }

    @Test public void singleFavoriteReusesIndexProgressAndCompletionBeforeRequestingItsProvider() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        JSONObject task = indexTask(context, favorite(context, "FollowingIndexProgress"));
        AtomicInteger requests = new AtomicInteger();
        FollowingInventory inventory = new FollowingInventory(context, false, (profile, page) -> {
            requests.incrementAndGet();
            return Collections.emptyList();
        });
        Map<String, Integer> claims = indexClaims();
        String token = task.optString("token");
        claims.put(token, 1);
        try {
            assertEquals(FollowingInventory.State.MORE, inventory.next(() -> true).state);
            NativeContentItem first = video("index-first", 50, .6f);
            addIndexed(context, task, first);
            assertEquals(Collections.singletonList(first), videos(inventory.next(() -> true)));

            NativeContentItem second = video("index-second", 40, 1.78f);
            addIndexed(context, task, second);
            saveIndex(context, task.put("status", "Ready").put("paginationFinished", true));
            assertEquals(Collections.singletonList(second), videos(inventory.next(() -> true)));
            assertEquals(0, requests.get());
        } finally {
            claims.remove(token);
        }
    }

    @Test public void healthyFavoriteContinuesAndAnExpiredIndexRecoversAfterFailure() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        JSONObject task = indexTask(context, favorite(context, "FollowingIndexFails"));
        favorite(context, "FollowingIndexHealthyPeer");
        List<NativeContentItem> peer = List.of(video("index-peer-one", 30, 1f), video("index-peer-two", 25, .6f),
                video("index-peer-three", 20, 1.78f));
        NativeContentItem recovered = video("index-recovered", 10, .65f);
        AtomicInteger peerRequests = new AtomicInteger();
        AtomicInteger deferredRequests = new AtomicInteger();
        FollowingInventory inventory = new FollowingInventory(context, false, (profile, page) -> {
            if (profile.name.endsWith("Peer")) {
                assertEquals(peerRequests.incrementAndGet(), page);
                return page == 1 ? peer : Collections.emptyList();
            }
            assertEquals(deferredRequests.incrementAndGet(), page);
            return page == 1 ? List.of(recovered) : Collections.emptyList();
        }, new Random(9));
        Map<String, Integer> claims = indexClaims();
        String token = task.optString("token");
        claims.put(token, 1);
        try {
            assertEquals(peer, videos(inventory.next(() -> true)));
            assertEquals(1, peerRequests.get());
            ShadowSystemClock.advanceBy(Duration.ofMillis(FollowingInventory.INDEX_WAIT_MS));
            FollowingInventory.Batch waiting = inventory.next(() -> true);
            assertEquals(FollowingInventory.State.INDEX_PENDING, waiting.state);
            assertTrue(waiting.items.isEmpty());
            assertEquals(2, peerRequests.get());
            assertEquals(0, deferredRequests.get());
            assertFalse(inventory.indexChanged(task.optString("key")));
            assertFalse(inventory.indexChanged("unrelated"));

            saveIndex(context, task.put("status", "Failed"));
            claims.remove(token);
            assertTrue(inventory.indexChanged(task.optString("key")));
            assertEquals(List.of(recovered), videos(inventory.next(() -> true)));
            assertEquals(FollowingInventory.State.EMPTY, inventory.next(() -> true).state);
            assertEquals(2, deferredRequests.get());
        } finally {
            claims.remove(token);
        }
    }

    @Test public void refreshPreservesItsCursorThroughAnIndexThatStartsAndEntersBackoff() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        NativeContentItem creator = favorite(context, "FollowingIndexLate");
        NativeContentItem first = video("index-late-first", 50, .6f);
        NativeContentItem second = video("index-late-second", 10, 1.7f);
        AtomicInteger requests = new AtomicInteger();
        FollowingInventory inventory = new FollowingInventory(context, true, (profile, page) -> {
            assertEquals(requests.incrementAndGet(), page);
            if (page == 1) return List.of(first);
            return page == 2 ? List.of(first, second) : Collections.emptyList();
        });
        assertEquals(List.of(first), videos(inventory.next(() -> true)));
        JSONObject task = indexTask(context, creator);
        String token = task.optString("token");
        Map<String, Integer> claims = indexClaims();
        claims.put(token, 1);
        try {
            assertTrue(inventory.next(() -> true).items.isEmpty());
            assertEquals(1, requests.get());
            FollowingInventory refreshed = new FollowingInventory(context, true, (profile, page) -> {
                throw new AssertionError("Manual refresh must not duplicate active index acquisition");
            });
            assertEquals(FollowingInventory.State.MORE, refreshed.next(() -> true).state);
            saveIndex(context, task.put("status", "Waiting").put("retryAt", System.currentTimeMillis() + 60_000L));
        } finally {
            claims.remove(token);
        }
        assertEquals(List.of(second), videos(inventory.next(() -> true)));
        assertEquals(2, requests.get());
        assertEquals(FollowingInventory.State.EMPTY, inventory.next(() -> true).state);
    }

    @Test public void thumbnailOnlyWorkAllowsRefreshAndOneProviderReservation() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        JSONObject task = indexTask(context, favorite(context, "FollowingIndexPreviews"));
        saveIndex(context, task.put("status", "Preparing thumbnails").put("paginationFinished", true));
        addIndexed(context, task, video("index-existing", 10, .6f));
        NativeContentItem newest = video("index-new-upload", 20, 1.7f);
        AtomicInteger requests = new AtomicInteger();
        FollowingInventory inventory = new FollowingInventory(context, true, (profile, page) -> {
            requests.incrementAndGet();
            return List.of(newest);
        });
        Map<String, Integer> claims = indexClaims();
        String token = task.optString("token");
        String key = task.optString("key");
        claims.put(token, 1);
        try {
            assertTrue(GalleryIndexWorker.tryFollowingPage(context, key));
            try {
                assertFalse(GalleryIndexWorker.tryFollowingPage(context, key));
            } finally {
                GalleryIndexWorker.releaseFollowingPage(context, key);
            }
            assertSame(newest, inventory.next(() -> true).items.get(0).item);
            assertEquals(1, requests.get());
        } finally {
            claims.remove(token);
        }
    }

    @Test public void onlyHavenAdvancesThroughFilteredPagesAndStopsAtTheProviderTerminalPage() {
        Context context = RuntimeEnvironment.getApplication();
        String name = "FollowingOnlyHavenPages";
        favorite(context, new NativeContentItem("creator", name, "https://cum.st/creators/onlyfans/123",
                "", "", "", "", "OnlyHaven", name));
        NativeContentItem last = video("onlyhaven-page-last", 30, 1f);
        AtomicInteger requests = new AtomicInteger();
        FollowingInventory inventory = new FollowingInventory(context, true, new FollowingInventory.PageLoader() {
            @Override public List<NativeContentItem> load(FavoriteCreatorUpdateScanner.Profile profile, int page) {
                throw new AssertionError("OnlyHaven should supply its own continuation state");
            }

            @Override public OnlyHavenRepository.MediaPage loadOnlyHaven(
                    FavoriteCreatorUpdateScanner.Profile profile, int page) {
                assertEquals(requests.incrementAndGet(), page);
                if (page <= 2) return new OnlyHavenRepository.MediaPage(Collections.emptyList(), true);
                return new OnlyHavenRepository.MediaPage(List.of(last), false);
            }
        });
        for (int filteredPage = 1; filteredPage <= 2; filteredPage++) {
            FollowingInventory.Batch filtered = inventory.next(() -> true);
            assertTrue(filtered.items.isEmpty());
            assertEquals(FollowingInventory.State.MORE, filtered.state);
            assertEquals(filteredPage, requests.get());
        }
        FollowingInventory.Batch terminal = inventory.next(() -> true);
        assertEquals(List.of(last), videos(terminal));
        assertEquals(FollowingInventory.State.EMPTY, terminal.state);
        assertTrue(inventory.next(() -> true).items.isEmpty());
        assertEquals(3, requests.get());
    }

    @Test public void ordersRecentVideosAndAlternatesSavedCreatorGroups() {
        CreatorGallerySpec a = CreatorGallerySpec.from(creator("FollowingAlpha"));
        CreatorGallerySpec b = CreatorGallerySpec.from(creator("FollowingBeta"));
        FollowingInventory.Candidate newest = new FollowingInventory.Candidate(video("201", 100, 1f), a);
        FollowingInventory.Candidate second = new FollowingInventory.Candidate(video("202", 50, 1f), a);
        FollowingInventory.Candidate differentCreator = new FollowingInventory.Candidate(video("203", 20, 1f), b);
        assertEquals(Arrays.asList(newest, differentCreator, second),
                FollowingInventory.order(Arrays.asList(second, newest, differentCreator), ""));
        assertEquals(Arrays.asList(differentCreator, newest, second),
                FollowingInventory.order(Arrays.asList(second, newest, differentCreator), a.sessionKey));
    }

    @Test public void healthyPagePublishesBeforeSlowPeerWithoutLosingItsCursor() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        favorite(context, "FollowingSlow");
        favorite(context, "FollowingFast");
        java.util.concurrent.CountDownLatch slowEntered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch fastDelivered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch releaseSlow = new java.util.concurrent.CountDownLatch(1);
        NativeContentItem fast = video("801", 20, 1.7f);
        FollowingInventory inventory = new FollowingInventory(context, true, (profile, page) -> {
            if (profile.name.equals("FollowingFast")) return Collections.singletonList(fast);
            slowEntered.countDown();
            try {
                if (!releaseSlow.await(3, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("fixture timed out");
            } catch (InterruptedException interrupted) { throw new IOException(interrupted); }
            return Collections.emptyList();
        }, new Random(6));
        java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            java.util.concurrent.Future<?> job = worker.submit(() -> inventory.refill(() -> true, () -> false,
                    clip -> false, batch -> {
                        if (batch.stream().anyMatch(item -> item.item == fast)) fastDelivered.countDown();
                    }));
            assertTrue(slowEntered.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(fastDelivered.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertFalse(job.isDone());
            releaseSlow.countDown();
            job.get(2, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(videos(inventory.next(() -> true)).isEmpty());
        } finally {
            releaseSlow.countDown();
            worker.shutdownNow();
        }
    }

    @Test public void creatorRotationSpansBatchesWithUnevenGalleries() {
        Context context = RuntimeEnvironment.getApplication();
        for (int i = 0; i < 12; i++) favorite(context, "FollowingCreator" + i);
        List<String> firstRequests = new java.util.ArrayList<>();
        FollowingInventory inventory = new FollowingInventory(context, true, (profile, page) -> {
            synchronized (firstRequests) { if (page == 1) firstRequests.add(profile.name); }
            if (page > 2) return Collections.emptyList();
            java.util.ArrayList<NativeContentItem> videos = new java.util.ArrayList<>();
            for (int i = 0; i < (profile.name.endsWith("0") ? 12 : 3); i++)
                videos.add(video(profile.name + "-" + page + "-" + i, 100 - i,
                        i % 3 == 0 ? .6f : i % 3 == 1 ? 1f : 1.78f));
            return videos;
        }, new Random(19));
        java.util.ArrayList<String> creators = new java.util.ArrayList<>();
        java.util.Set<String> urls = new java.util.HashSet<>();
        for (int wave = 0; wave < 4; wave++) for (FollowingInventory.Candidate item : inventory.next(() -> true).items) {
            creators.add(item.creator.item.title);
            assertTrue(urls.add(item.item.url));
        }
        assertEquals(12, new java.util.HashSet<>(firstRequests).size());
        assertTrue(new java.util.HashSet<>(creators.subList(0, 6)).size() >= 5);
        assertTrue(new java.util.HashSet<>(creators).size() >= 10);
        List<String> alphabetical = new java.util.ArrayList<>(firstRequests);
        Collections.sort(alphabetical);
        assertNotEquals(alphabetical, firstRequests);
    }

    @Test public void readyCreatorsAvoidThePreviousFiveAcrossAnAdmissionBoundary() {
        List<String> previous = new java.util.ArrayList<>();
        List<FollowingInventory.Candidate> candidates = new java.util.ArrayList<>();
        for (int i = 0; i < 7; i++) {
            CreatorGallerySpec spec = CreatorGallerySpec.from(creator("Rotation" + i));
            if (i < 5) previous.add(spec.sessionKey);
            candidates.add(new FollowingInventory.Candidate(video("a" + i, 100 - i, .6f), spec));
            candidates.add(new FollowingInventory.Candidate(video("b" + i, 10 - i, 1.8f), spec));
        }
        for (FollowingInventory.Candidate item : FollowingInventory.order(candidates, previous, clip -> false)) {
            assertFalse(previous.subList(Math.max(0, previous.size() - 5), previous.size())
                    .contains(item.creator.sessionKey));
            previous.add(item.creator.sessionKey);
        }
    }

    @Test public void fullSingleCreatorReserveStillMakesRoomForFreshPeers() {
        Context context = RuntimeEnvironment.getApplication();
        CreatorGallerySpec first = CreatorGallerySpec.from(favorite(context, "ReserveAlpha"));
        favorite(context, "ReserveBeta");
        FollowingInventory inventory = new FollowingInventory(context, false, (profile, page) ->
                profile.name.equals("ReserveBeta") && page == 1
                        ? List.of(video("late", 123, .6f)) : Collections.emptyList());
        List<FollowingInventory.Candidate> reserve = ReflectionHelpers.getField(inventory, "ready");
        for (int i = 0; i < 12; i++) reserve.add(
                new FollowingInventory.Candidate(video("early" + i, i, .6f), first));
        List<NativeContentItem> served = new java.util.ArrayList<>(videos(inventory.next(() -> true)));
        assertEquals("early11", served.get(0).title);
        assertEquals("early10", served.get(1).title); // Immediate fallback while the other page loads.
        assertEquals("late", served.get(2).title);
        for (int round = 0; round < 4 && served.size() < 13; round++)
            served.addAll(videos(inventory.next(() -> true)));
        assertEquals(13, served.stream().map(item -> item.url).distinct().count());
        assertEquals(13, served.size());
    }

    @Test public void scarceAlternativesSeparateTheDominantCreatorWithoutDroppingOldClips() {
        CreatorGallerySpec a = CreatorGallerySpec.from(creator("FollowingAlpha"));
        CreatorGallerySpec b = CreatorGallerySpec.from(creator("FollowingBeta"));
        CreatorGallerySpec c = CreatorGallerySpec.from(creator("FollowingCharlie"));
        FollowingInventory.Candidate watched = new FollowingInventory.Candidate(video("old", 999, .6f), a);
        FollowingInventory.Candidate fresh = new FollowingInventory.Candidate(video("fresh", 100, .6f), a);
        FollowingInventory.Candidate other = new FollowingInventory.Candidate(video("other", 50, .6f), b);
        FollowingInventory.Candidate last = new FollowingInventory.Candidate(video("last", 30, .6f), c);
        List<FollowingInventory.Candidate> input = List.of(watched, fresh, other, last);
        assertEquals(List.of(other, fresh, last, watched), FollowingInventory.order(
                input, List.of(a.sessionKey), item -> item == watched.item));
        assertEquals(List.of(fresh, watched), FollowingInventory.order(
                List.of(watched, fresh), List.of(a.sessionKey), item -> item == watched.item));
    }

    @Test public void nineReadyCreatorsMaintainEightInterveningClipsAcrossBatches() {
        List<String> history = new java.util.ArrayList<>();
        List<FollowingInventory.Candidate> candidates = new java.util.ArrayList<>();
        for (int i = 0; i < 9; i++) {
            CreatorGallerySpec spec = CreatorGallerySpec.from(creator("Spaced" + i));
            if (i < 8) history.add(spec.sessionKey);
            for (int j = 0; j < 2; j++) candidates.add(
                    new FollowingInventory.Candidate(video("clip" + i + "-" + j, i, .6f), spec));
        }
        List<FollowingInventory.Candidate> ordered = FollowingInventory.order(candidates, history, clip -> false);
        assertEquals(18, new java.util.HashSet<>(ordered).size());
        for (FollowingInventory.Candidate clip : ordered) {
            assertFalse(history.subList(history.size() - 8, history.size()).contains(clip.creator.sessionKey));
            history.add(clip.creator.sessionKey);
        }
    }

    @Test public void followingAdmitsPortraitSquareAndLandscapeUsingTheSharedGate() {
        List<NativeContentItem> videos = Arrays.asList(video("portrait", 30, .6f),
                video("square", 20, 1f), video("landscape", 10, 1.78f));
        ShitTokOrientationAdmission gate = new ShitTokOrientationAdmission((stream, allowed) ->
                videos.stream().filter(item -> item.url.equals(stream.pageUrl))
                        .findFirst().orElseThrow().aspectRatioHint, () -> 0L);
        try {
            gate.setLandscapeAllowed(ChaosFeedView.allowsLandscape(ContentPreference.FOLLOWING));
            ShitTokOrientationAdmission.Result result = gate.admit(videos,
                    item -> new CrazyShitRepository.StreamInfo(item.url + ".mp4", item.url, item.title),
                    () -> true, new Random(0), 3, true, null);
            assertEquals(3, result.items.size());
            assertEquals(3, result.streams.size());
            assertFalse(ChaosFeedView.allowsLandscape(ContentPreference.WOMEN));
        } finally { gate.close(); }
    }

    private static NativeContentItem favorite(Context context, String name) {
        return favorite(context, creator(name));
    }

    private static NativeContentItem favorite(Context context, NativeContentItem creator) {
        CreatorCatalog.remember(context, Collections.singletonList(creator));
        CreatorFavoriteStore.mergeNames(context, Collections.singleton(CreatorFavoriteStore.key(creator)));
        return creator;
    }

    private static Map<String, Integer> indexClaims() {
        return ReflectionHelpers.getStaticField(GalleryIndexWorker.class, "LIVE_TOKENS");
    }

    private static JSONObject indexTask(Context context, NativeContentItem creator) throws Exception {
        CreatorGallerySpec spec = CreatorGallerySpec.from(creator);
        String key = spec.sessionKey;
        String session = BunkrGallerySessionStore.createCreator(creator.title, creator.url, key);
        JSONObject task = new JSONObject().put("key", key).put("session", session).put("token", "token-" + key)
                .put("profile", creator.url).put("status", "Fetching");
        saveIndex(context, task);
        return task;
    }

    private static void saveIndex(Context context, JSONObject task) {
        GalleryIndexWorker.preferences(context).edit().putString(task.optString("key"), task.toString()).apply();
    }

    private static void addIndexed(Context context, JSONObject task, NativeContentItem item) {
        BunkrGallerySessionStore.recordCreatorBatch(context, task.optString("session"), List.of(item), false, new JSONObject());
    }

    private static NativeContentItem creator(String name) {
        return new NativeContentItem("creator", name, "https://fapello.com/" + name.toLowerCase(java.util.Locale.ROOT) + "/",
                "", "", "", "", "Fapello", name);
    }

    private static NativeContentItem video(String id, long time, float aspect) {
        return new NativeContentItem("media", id, "https://fapello.com/following/" + id + "/",
                "", "", "", "", "Fapello", "", time, aspect);
    }

    private static List<NativeContentItem> videos(FollowingInventory.Batch batch) {
        return batch.items.stream().map(candidate -> candidate.item).collect(Collectors.toList());
    }
}
