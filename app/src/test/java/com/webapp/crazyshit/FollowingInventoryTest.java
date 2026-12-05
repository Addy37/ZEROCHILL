package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class FollowingInventoryTest {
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
        NativeContentItem creator = creator(name);
        CreatorCatalog.remember(context, Collections.singletonList(creator));
        CreatorFavoriteStore.mergeNames(context, Collections.singleton(CreatorFavoriteStore.key(creator)));
        return creator;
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
