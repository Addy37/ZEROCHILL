package com.webapp.crazyshit;

import android.app.Application;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class ChaosStartupPreloaderTest {
    @Test public void verifiedPortraitHandoffIsFirstAndAdmissionReusesTheProbe() throws Exception {
        ShitTokStartupPreparationTest.Queue worker = new ShitTokStartupPreparationTest.Queue();
        NativeContentItem landscape = clip("early-landscape"), portrait = clip("early-portrait");
        java.util.concurrent.atomic.AtomicInteger resolves = new java.util.concurrent.atomic.AtomicInteger();
        ShitTokStartupPreparation preparation = new ShitTokStartupPreparation(worker,
                item -> { resolves.incrementAndGet(); return new CrazyShitRepository.StreamInfo(item.url + ".mp4", item.url, item.title); },
                (stream, allowed) -> stream.title.equals(portrait.title) ? .5f : 1.8f, () -> 0L);
        set("preparation", preparation);
        publish(landscape); publish(portrait);
        worker.next(); worker.next(); set("finished", true);
        List<NativeContentItem> candidates = ChaosStartupPreloader.collect(RuntimeEnvironment.getApplication(), null);
        assertEquals(portrait.url, candidates.get(0).url);
        ShitTokOrientationAdmission gate = new ShitTokOrientationAdmission((stream, allowed) -> {
            fail("The feed must not probe verified startup media again"); return 0f;
        }, () -> 0L);
        try {
            ShitTokOrientationAdmission.Result result = gate.admit(candidates,
                    item -> ChaosStartupPreloader.resolveForFeed(RuntimeEnvironment.getApplication(), item),
                    () -> true, new Random(0), 6, true, null);
            assertEquals(1, result.items.size()); assertEquals(portrait.url, result.items.get(0).url);
            assertEquals(2, resolves.get()); assertEquals(1, gate.orientationRejectedCount());
        } finally { gate.close(); }
    }

    @Test public void unknownStartupAspectIsRecheckedWithoutResolvingAgain() throws Exception {
        ShitTokStartupPreparationTest.Queue worker = new ShitTokStartupPreparationTest.Queue();
        NativeContentItem unknown = clip("unknown-probe");
        ShitTokStartupPreparation preparation = new ShitTokStartupPreparation(worker,
                item -> new CrazyShitRepository.StreamInfo(item.url + ".mp4", item.url, item.title),
                (stream, allowed) -> { throw new ShitTokOrientationAdmission.Deferred(); }, () -> 0L);
        set("preparation", preparation); publish(unknown); worker.next();
        ShitTokOrientationAdmission gate = new ShitTokOrientationAdmission((stream, allowed) -> .5f, () -> 0L);
        try {
            assertEquals(1, gate.admit(Collections.singletonList(unknown),
                    item -> ChaosStartupPreloader.resolveForFeed(RuntimeEnvironment.getApplication(), item),
                    () -> true, new Random(0), 1, true, null).items.size());
        } finally { gate.close(); }
    }

    @Test public void cachedFirstStreamHandoffRetiresItsLegacyResolver() {
        NativeContentItem item = clip("cached-first");
        CrazyShitRepository.StreamInfo stream = new CrazyShitRepository.StreamInfo(item.url + ".mp4", item.url, item.title);
        Map<String, CrazyShitRepository.StreamInfo> resolved = ReflectionHelpers.getStaticField(ChaosStartupPreloader.class, "RESOLVED");
        set("resolvingUrl", item.url); resolved.put(item.url, stream);
        assertSame(stream, ChaosStartupPreloader.takeResolved(item.url));
        assertTrue((boolean) ReflectionHelpers.getStaticField(ChaosStartupPreloader.class, "resolutionHandedOff"));
    }

    @Test public void fairEarlySlotChoosesFreshCandidateBeforeWaitingForOtherProviders() {
        ShitTokSeenStore store = ShitTokSeenStore.get(RuntimeEnvironment.getApplication());
        store.watch(clip("watched").url, null);
        store.heart(clip("hearted").url, null);
        publish(clip("watched"), clip("hearted"), clip("fresh"), clip("fallback"));
        List<NativeContentItem> ready = ReflectionHelpers.getStaticField(ChaosStartupPreloader.class, "READY");
        assertEquals(1, ready.size());
        assertEquals("fresh", ready.get(0).title);
    }
    @Test public void changingMixRejectsBothCachedAndLateStartupInventory() throws Exception {
        android.content.Context context = RuntimeEnvironment.getApplication();
        publish(clip("cached-crazyshit"));
        assertTrue(ChaosMix.set(context, ChaosMix.KAOTIC.bit));
        publish(clip("late-crazyshit"));
        NativeContentItem kaotic = sourceClip("kaotic", "Kaotic", "");
        publish(kaotic);
        set("finished", true);
        assertEquals(Collections.singletonList(kaotic), ChaosStartupPreloader.collect(context, null));
    }

    private Object lock;
    private NativeContentItem clip(String id) {
        return new NativeContentItem("media", id, "https://crazyshit.com/" + id, "", "", "", "");
    }
    private NativeContentItem sourceClip(String id, String uploader, String description) {
        return new NativeContentItem("media", id, "https://fixture.invalid/" + id, "", "", uploader, "", description);
    }
    private void set(String key, Object value) {
        ReflectionHelpers.setStaticField(ChaosStartupPreloader.class, key, value);
    }
    @Before public void reset() {
        lock = ReflectionHelpers.getStaticField(ChaosStartupPreloader.class, "LOCK");
        synchronized (lock) {
            for (String field : new String[]{"READY", "published"}) {
                Collection<?> items = ReflectionHelpers.getStaticField(ChaosStartupPreloader.class, field);
                items.clear();
            }
            Map<?, ?> resolved = ReflectionHelpers.getStaticField(ChaosStartupPreloader.class, "RESOLVED");
            resolved.clear();
            set("started", true); set("finished", false); set("claimed", false);
            set("preparation", null);
            set("deadline", System.nanoTime() + TimeUnit.SECONDS.toNanos(2));
            set("resolvingUrl", "unused");
            set("resolutionHandedOff", false);
            // Prevent real network work when the fixture publishes listing results.
            set("resolution", new FutureTask<CrazyShitRepository.StreamInfo>(() -> null));
        }
    }
    @After public void cleanup() {
        ShitTokStartupPreparation preparation = ReflectionHelpers.getStaticField(ChaosStartupPreloader.class, "preparation");
        if (preparation != null) preparation.close();
        synchronized (lock) {
            set("preparation", null);
            set("finished", true); set("started", false); set("claimed", false);
            set("resolution", null); set("resolvingUrl", null);
            lock.notifyAll();
        }
    }
    private void publish(NativeContentItem... items) {
        ReflectionHelpers.callStaticMethod(ChaosStartupPreloader.class, "publish",
                ReflectionHelpers.ClassParameter.from(android.content.Context.class, RuntimeEnvironment.getApplication()),
                ReflectionHelpers.ClassParameter.from(List.class, Arrays.asList(items)));
    }
    @Test public void splashLeavesAtItsNormalDeadlineWithUnfinishedPreload() {
        android.app.Application app = RuntimeEnvironment.getApplication();
        StartupWizardPolicy.markComplete(app);
        try (org.robolectric.android.controller.ActivityController<SplashActivity> host =
                org.robolectric.Robolectric.buildActivity(SplashActivity.class).setup()) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(java.time.Duration.ofMillis(960));
            assertTrue(host.get().isFinishing());
            assertEquals(NativeMainActivity.class.getName(),
                    org.robolectric.Shadows.shadowOf(host.get()).getNextStartedActivity().getComponent().getClassName());
            assertFalse((boolean) ReflectionHelpers.getStaticField(ChaosStartupPreloader.class, "finished"));
        }
    }
    @Test public void onlyDefaultAndShitTokLaunchesPreload() {
        assertTrue(SplashActivity.shouldPreload(false, null));
        assertTrue(SplashActivity.shouldPreload(false, AppShortcuts.ACTION_CHAOS));
        assertFalse(SplashActivity.shouldPreload(true, null));
        assertFalse(SplashActivity.shouldPreload(true, AppShortcuts.ACTION_CHAOS));
        for (String action : new String[]{AppShortcuts.ACTION_SEARCH, AppShortcuts.ACTION_CONTINUE,
                AppShortcuts.ACTION_WATCH_LATER}) assertFalse(SplashActivity.shouldPreload(false, action));
    }
    @Test public void feedConsumesInFlightSplashWorkWithoutAnotherRace() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        CountDownLatch early = new CountDownLatch(1);
        try {
            Future<List<NativeContentItem>> feed = worker.submit(() -> ChaosStartupPreloader.collect(
                    RuntimeEnvironment.getApplication(), batch -> early.countDown()));
            publish(clip("first"));
            assertTrue("first candidates must transfer before the race finishes", early.await(1, TimeUnit.SECONDS));
            assertFalse(feed.isDone());
            publish(clip("third"));
            synchronized (lock) { set("finished", true); lock.notifyAll(); }
            assertEquals(2, feed.get(1, TimeUnit.SECONDS).size());
            assertTrue(ChaosStartupPreloader.collect(RuntimeEnvironment.getApplication(), null).isEmpty());
        } finally { worker.shutdownNow(); }
    }
    @Test public void expiredRaceReturnsWithoutWaitingForItsNetworkWorker() throws Exception {
        set("deadline", System.nanoTime() - 1);
        assertTrue(ChaosStartupPreloader.collect(RuntimeEnvironment.getApplication(), null).isEmpty());
        assertFalse((boolean) ReflectionHelpers.getStaticField(ChaosStartupPreloader.class, "finished"));
    }
    @Test public void twoSlowProviderBatchesCannotOccupyAllAdmissionLanes() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch slowStarted = new CountDownLatch(2), release = new CountDownLatch(1), fast = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        BlockingQueue<NativeContentItem> queue = new ArrayBlockingQueue<>(48);
        ShitTokOrientationAdmission gate = new ShitTokOrientationAdmission((stream, allowed) -> .5f,
                () -> System.nanoTime() / 1_000_000L);
        try {
            Future<?> producer = workers.submit(() -> {
                try { ChaosStartupPreloader.collect(RuntimeEnvironment.getApplication(), queue::addAll); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                finally { done.set(true); }
            });
            Future<ShitTokOrientationAdmission.Result> consumer = workers.submit(() ->
                    gate.admitConcurrent(queue, done::get, item -> {
                        if (!item.title.equals("portrait")) { slowStarted.countDown(); release.await(2, TimeUnit.SECONDS); }
                        return new CrazyShitRepository.StreamInfo(item.url + ".mp4", item.url, item.title);
                    }, () -> true, 3, partial -> { if (partial.items.get(0).title.equals("portrait")) fast.countDown(); }, count -> {}));
            publish(sourceClip("general-a", "Kaotic", ""), sourceClip("general-a-2", "Kaotic", ""));
            publish(sourceClip("general-b", "eFukt", ""), sourceClip("general-b-2", "eFukt", ""));
            assertTrue(slowStarted.await(1, TimeUnit.SECONDS));
            publish(sourceClip("portrait", "Shit Show", ""));
            assertTrue("the fast portrait candidate must be admitted while both other providers remain blocked",
                    fast.await(1, TimeUnit.SECONDS));
            release.countDown();
            synchronized (lock) { set("finished", true); lock.notifyAll(); }
            producer.get(1, TimeUnit.SECONDS);
            assertEquals(3, consumer.get(1, TimeUnit.SECONDS).items.size());
        } finally { release.countDown(); gate.close(); workers.shutdownNow(); }
    }
    @Test public void failedOrEmptyRaceDoesNotBlockFeed() throws Exception {
        set("finished", true);
        assertTrue(ChaosStartupPreloader.collect(RuntimeEnvironment.getApplication(), null).isEmpty());
    }
    @Test public void feedJoinsExactlyTheResolverStartedBySplash() throws Exception {
        NativeContentItem item = clip("same");
        CrazyShitRepository.StreamInfo stream = new CrazyShitRepository.StreamInfo("https://fixture.invalid/a.mp4", item.url, "a");
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        FutureTask<CrazyShitRepository.StreamInfo> task = new FutureTask<>(() -> { calls.incrementAndGet(); return stream; });
        set("resolvingUrl", item.url); set("resolution", task);
        task.run();
        assertSame(stream, ChaosStartupPreloader.resolveForFeed(RuntimeEnvironment.getApplication(), item));
        assertTrue("The feed must retire the shared URL so playback retries can resolve fresh media",
                (boolean) ReflectionHelpers.getStaticField(ChaosStartupPreloader.class, "resolutionHandedOff"));
        assertEquals(1, calls.get());
    }
    @Test public void handoffReservesSpaceForOtherSourceFallbacks() throws Exception {
        publish(clip("a"), clip("b"), clip("c"));
        publish(clip("d"), clip("e"), clip("f"));
        publish(clip("g"), clip("h"), clip("i"));
        List<NativeContentItem> ready = ReflectionHelpers.getStaticField(ChaosStartupPreloader.class, "READY");
        assertEquals("one early item from each source", 3, ready.size());
        ReflectionHelpers.callStaticMethod(ChaosStartupPreloader.class, "publish",
                ReflectionHelpers.ClassParameter.from(android.content.Context.class, RuntimeEnvironment.getApplication()),
                ReflectionHelpers.ClassParameter.from(List.class, Arrays.asList(clip("b"), clip("c"), clip("e"))),
                ReflectionHelpers.ClassParameter.from(int.class, ChaosStartupPreloader.STARTER_ITEMS));
        set("finished", true);
        assertEquals(6, ChaosStartupPreloader.collect(RuntimeEnvironment.getApplication(), null).size());
    }
}
