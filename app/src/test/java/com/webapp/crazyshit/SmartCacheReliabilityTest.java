package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SmartCacheReliabilityTest {
    @Test public void beta30RecordAndIndexSurviveSessionEvictionAndVerifyAdmission() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        String key = "beta30-cache";
        String session = BunkrGallerySessionStore.createCreator("Creator", "", key);
        NativeContentItem image = image("one", "original");
        BunkrGallerySessionStore.append(session, List.of(image), 1, true);
        assertTrue(BunkrGallerySessionStore.persistForIndex(app, session));
        File base = PreparedGalleryThumbnails.file(app, image);
        assertTrue(base.getParentFile().mkdirs());
        File detail = PreparedGalleryThumbnails.landscapeFile(base);
        byte[] sample;
        try (java.io.InputStream stream = getClass().getResourceAsStream("/social-media/orientation-6.jpg")) {
            assertNotNull(stream);
            sample = stream.readAllBytes();
        }
        Files.write(base.toPath(), sample);
        Files.write(detail.toPath(), sample);
        JSONObject old = task(key, session, "Ready").put("ready", 1).put("total", 1)
                .put("items", 1).put("pinned", true).put("thumbnailOffset", 1);
        assertTrue(GalleryIndexWorker.preferences(app).edit().putString(key, old.toString()).commit());

        for (int i = 0; i < 10; i++) BunkrGallerySessionStore.create("Evict", "");
        assertNull(BunkrGallerySessionStore.snapshot(session));
        assertEquals(session, GalleryIndexWorker.activeSession(app, key));
        assertTrue(GalleryIndexWorker.ready(app, key, session));
        assertEquals(image.url, GalleryIndexWorker.restoreQueuedSession(app, key, session).items.get(0).url);

        assertTrue(GalleryIndexWorker.rescan(app, old, SmartCacheBatch.Mode.VERIFY, "batch"));
        JSONObject verify = GalleryIndexWorker.record(app, key);
        assertFalse(verify.optBoolean("refreshPending"));
        assertTrue(verify.optBoolean("indexComplete"));
        assertEquals("batch", verify.optString("batchId"));
        assertTrue(verify.optBoolean("pinned"));
        assertFalse(GalleryIndexWorker.rescan(app, old, SmartCacheBatch.Mode.DEEP, "other-batch"));
        assertArrayEquals(sample, Files.readAllBytes(base.toPath()));
        assertArrayEquals(sample, Files.readAllBytes(detail.toPath()));
    }

    @Test public void reconciliationKeepsOriginalOrderAndArtworkFileIdentity() {
        Context app = RuntimeEnvironment.getApplication();
        String session = BunkrGallerySessionStore.createCreator("Creator", "", "key");
        NativeContentItem old = image("one", "original");
        NativeContentItem two = image("two", "second");
        NativeContentItem three = image("three", "third");
        BunkrGallerySessionStore.append(session, List.of(old, two), 1, true);
        NativeContentItem changed = image("one", "updated");
        BunkrGallerySessionStore.Reconciliation first = BunkrGallerySessionStore.reconcileItems(
                session, List.of(two, changed, three, three), 3);
        assertEquals(1, first.added);
        assertTrue(first.dirty);
        assertFalse(first.capped);
        assertEquals(List.of(changed.url, two.url, three.url), BunkrGallerySessionStore.committedSnapshot(session)
                .items.stream().map(item -> item.url).collect(java.util.stream.Collectors.toList()));
        NativeContentItem installed = BunkrGallerySessionStore.committedSnapshot(session).items.get(0);
        assertEquals(changed.imageUrl, installed.imageUrl);
        assertEquals(PreparedGalleryThumbnails.file(app, old), PreparedGalleryThumbnails.file(app, installed));
        BunkrGallerySessionStore.reconciliationSaved(session);
        assertFalse(BunkrGallerySessionStore.reconcileItems(session, List.of(three, changed), 3).dirty);
        assertTrue(BunkrGallerySessionStore.reconcileItems(session, List.of(image("four", "fourth")), 3).capped);
    }

    @Test public void largeLibraryStillAcceptsAnotherJobAndHonorsExplicitCancellation() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        SharedPreferences.Editor editor = GalleryIndexWorker.preferences(app).edit();
        for (int i = 0; i < 300; i++) {
            String key = "creator-" + i;
            editor.putString(key, task(key, "session-" + i, "Ready").toString());
        }
        assertTrue(editor.commit());
        String key = "creator-300";
        String session = BunkrGallerySessionStore.createCreator("Large library", "", key);
        assertTrue(GalleryIndexWorker.enqueue(app, key, session, "Large library", key, "", "",
                List.of(), List.of(), List.of(), List.of()));
        assertEquals(301, GalleryIndexWorker.records(app).size());
        GalleryIndexWorker.cancel(app, GalleryIndexWorker.record(app, key));
        assertTrue(SmartCacheAutomation.suppressed(app, key, System.currentTimeMillis()));
        assertFalse(GalleryIndexWorker.active(GalleryIndexWorker.record(app, key)));
    }

    @Test public void recoveryIsBoundedAndPawchiveEligibleWithoutInventingCreatorFeeds() throws Exception {
        long now = 50_000L;
        JSONObject partial = task("creator", "session", "Partial").put("retryAt", now + 1);
        assertFalse(SmartCacheAutomation.recoverable(partial, now));
        assertTrue(SmartCacheAutomation.recoverable(partial, now + 1));
        assertFalse(SmartCacheAutomation.recoverable(partial.put("retriesExhausted", true), now + 1));
        assertTrue(SmartCacheAutomation.recoverable(task("creator", "session", "Failed"), now));
        assertEquals(300_000L, SmartCacheAutomationPolicy.retryDelay(1, 0, 0));
        assertEquals(600_000L, SmartCacheAutomationPolicy.retryDelay(2, 0, 0));
        assertEquals(900_000L, SmartCacheAutomationPolicy.retryDelay(1, 0, 900_000));
        assertTrue(SmartCacheAutomation.eligible("https://pawchive.pw/patreon/user/123", List.of()));
        assertTrue(SmartCacheAutomation.eligible("", List.of("https://pawchive.pw/patreon/user/123")));
        assertFalse(SmartCacheAutomation.eligible("https://www.erome.com/a/abcdef", List.of()));
        assertFalse(SmartCacheAutomation.eligible("https://baddiehub.com/videos/example/", List.of()));
        assertFalse(GalleryIndexWorker.fullyPrepared(partial));
    }

    @Test public void stopAllKeepsSavedRecordsAndPausesAutomationWithoutPermanentExclusions() throws Exception {
        Context app=RuntimeEnvironment.getApplication();
        SharedPreferences.Editor editor=GalleryIndexWorker.preferences(app).edit();
        editor.putString("waiting",task("waiting","waiting-session","Waiting").put("items",5).toString());
        editor.putString("fetching",task("fetching","fetching-session","Fetching").put("items",11).toString());
        editor.putString("saved",task("saved","saved-session","Ready").put("items",21).toString());
        assertTrue(editor.commit());
        assertTrue(GalleryIndexWorker.stopAll(app));
        assertTrue(SmartCachePolicy.enabled(app,SmartCachePolicy.PAUSED));
        assertFalse(GalleryIndexWorker.active(GalleryIndexWorker.record(app,"waiting")));
        assertFalse(GalleryIndexWorker.active(GalleryIndexWorker.record(app,"fetching")));
        assertEquals(5,GalleryIndexWorker.record(app,"waiting").optInt("items"));
        assertEquals(11,GalleryIndexWorker.record(app,"fetching").optInt("items"));
        assertEquals("Ready",GalleryIndexWorker.record(app,"saved").optString("status"));
        assertFalse(SmartCacheAutomation.manuallyExcluded(app,"waiting"));
        assertFalse(SmartCacheAutomation.manuallyExcluded(app,"fetching"));
    }

    @Test public void manualPauseClosesAdmissionAndSurvivesRapidResumeWithAnActiveClaim() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        String key = "active";
        String token = "token-active";
        String session = BunkrGallerySessionStore.createCreator("Active", "", key);
        JSONObject active = task(key, session, "Preparing thumbnails").put("items", 9)
                .put("ready", 4).put("thumbnailOffset", 6).put("previewCheckpoint", true);
        save(app, active);
        java.util.Map<String, Integer> claims = org.robolectric.util.ReflectionHelpers.getStaticField(
                GalleryIndexWorker.class, "LIVE_TOKENS");
        java.util.Set<String> pausing = org.robolectric.util.ReflectionHelpers.getStaticField(
                GalleryIndexWorker.class, "PAUSING_TOKENS");
        int notificationId = GalleryIndexNotifications.foregroundId(java.util.UUID.randomUUID());
        claims.put(token, notificationId);
        try {
            assertTrue(GalleryIndexWorker.running(active));
            assertTrue(GalleryIndexWorker.claimed(active));
            assertTrue(GalleryIndexWorker.setPaused(app, true));
            assertTrue(GalleryIndexWorker.paused(app));
            assertTrue(pausing.contains(token));
            assertFalse(GalleryIndexWorker.enqueue(app, "new", session, "New", "new", "", "",
                    List.of(), List.of(), List.of(), List.of()));
            assertTrue(GalleryIndexWorker.reconcileQueue(app, java.util.Map.of(), "", 4, 1).isEmpty());
            assertTrue(GalleryIndexWorker.setPaused(app, false));
            // Resume does not undo the shutdown already requested from this execution.
            assertTrue(pausing.contains(token));
            assertEquals(6, GalleryIndexWorker.record(app, key).optInt("thumbnailOffset"));
            assertEquals(token, GalleryIndexWorker.record(app, key).optString("token"));
        } finally {
            claims.remove(token);
            pausing.remove(token);
        }
        assertFalse(GalleryIndexWorker.running(active));
        assertFalse(GalleryIndexWorker.claimed(active));
    }

    @Test public void pauseAndRetryDeadlinesDoNotConsumeSlotsOrDiscardQueuedCheckpoints() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        long now = System.currentTimeMillis();
        JSONObject retry = task("retry", "retry-session", "Waiting").put("retryCount", 2)
                .put("retryAt", now + 600_000).put("retryReason", "Waiting to retry preparation")
                .put("thumbnailOffset", 37).put("refreshCursor", "retained");
        save(app, retry);
        assertTrue(GalleryIndexWorker.setPaused(app, true));
        assertTrue(GalleryIndexWorker.reconcileQueue(app, java.util.Map.of(), "", 1, now).isEmpty());
        assertEquals("Preparation paused", GalleryIndexWorker.record(app, "retry").optString("detail"));
        assertTrue(GalleryIndexWorker.setPaused(app, false));
        assertTrue(GalleryIndexWorker.reconcileQueue(app, java.util.Map.of(), "", 1, now).isEmpty());
        assertEquals(600_000, GalleryIndexWorker.nextDispatchDelay(app, now));
        JSONObject resumed = GalleryIndexWorker.reconcileQueue(app, java.util.Map.of(), "", 1, now + 600_000).get(0);
        assertEquals("token-retry", resumed.optString("token"));
        assertEquals("retained", resumed.optString("refreshCursor"));
        assertEquals(37, resumed.optInt("thumbnailOffset"));
        assertEquals(2, resumed.optInt("retryCount"));
    }

    @Test public void repeatedCursorsRemainBoundedWhenTheQueueIsRestoredBetweenRuns() throws Exception {
        JSONObject task = new JSONObject();
        for (int i = 0; i < GalleryIndexQueue.MAX_EMPTY_BATCHES - 1; i++) {
            assertFalse(SmartCacheStall.recordPage(task, 12, 12, "same", "same", false));
            task = new JSONObject(task.toString()); // The next worker sees only the persisted record.
        }
        assertTrue(SmartCacheStall.recordPage(task, 12, 12, "same", "same", false));
        assertFalse(SmartCacheStall.recordPage(task, 12, 13, "same", "different", false));
        assertEquals(0, task.optInt("repeatedPages"));
        assertTrue(SmartCacheStall.canRetry(SmartCacheAutomationPolicy.MAX_ATTEMPTS - 1));
        assertFalse(SmartCacheStall.canRetry(SmartCacheAutomationPolicy.MAX_ATTEMPTS));
    }

    @Test public void noProgressSlicesStopAfterRestoringTheRecordAndPreviewRepairsSkipSourceChecks() throws Exception {
        JSONObject task = task("creator", "saved-session", "Partial")
                .put("indexComplete", true).put("thumbnailsComplete", false);
        assertNull(GalleryIndexWorker.automaticRefreshMode(task));
        assertEquals(SmartCacheBatch.Mode.CHECK,
                GalleryIndexWorker.automaticRefreshMode(new JSONObject(task.toString()).put("thumbnailsComplete", true)));
        for (int i = 1; i < SmartCacheStall.MAX_UNPRODUCTIVE_RUNS; i++) {
            assertFalse(SmartCacheStall.recordUnproductiveRun(task));
            task = new JSONObject(task.toString());
        }
        assertTrue(SmartCacheStall.recordUnproductiveRun(task));
    }

    @Test public void manualWorkGetsTheNextSlotWhileAutomaticWorkRemainsQueued() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        SmartCachePolicy.set(app, SmartCacheAutomation.FAVORITES, true);
        save(app, task("automatic", "auto-session", "Waiting").put("created", 1)
                .put("automation", SmartCacheAutomation.FAVORITES));
        save(app, task("manual", "manual-session", "Waiting").put("created", 2));
        List<JSONObject> admitted = GalleryIndexWorker.reconcileQueue(app, java.util.Map.of(), "", 1, 100);
        assertEquals(List.of("manual"), admitted.stream().map(v -> v.optString("key"))
                .collect(java.util.stream.Collectors.toList()));
        assertEquals("Waiting", GalleryIndexWorker.record(app, "automatic").optString("status"));
    }

    @Test public void queuedAndUnownedRecordsCannotKeepPreparationNotificationsActive() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        JSONObject waiting = task("waiting", "session", "Waiting").put("lane", 1);
        JSONObject orphan = task("orphan", "session", "Fetching").put("lane", 0);
        assertFalse(GalleryIndexWorker.running(waiting));
        assertFalse(GalleryIndexWorker.running(orphan));
        assertFalse(GalleryIndexNotifications.completion(waiting));
        assertFalse(GalleryIndexNotifications.completion(task("stopped", "session", "Cancelled")));
        assertTrue(GalleryIndexNotifications.completion(task("ready", "session", "Ready")));
        android.app.NotificationManager manager = app.getSystemService(android.app.NotificationManager.class);
        int abandoned = GalleryIndexNotifications.SUMMARY_ID + 1;
        int working = GalleryIndexNotifications.foregroundId(java.util.UUID.randomUUID());
        java.util.Map<String, Integer> claims = org.robolectric.util.ReflectionHelpers.getStaticField(
                GalleryIndexWorker.class, "LIVE_TOKENS");
        claims.put("working", working);
        try {
            manager.notify(abandoned, GalleryIndexNotifications.foreground(app, abandoned, "Orphan", "Fetching", 0, 0, 0).getNotification());
            manager.notify(working, GalleryIndexNotifications.foreground(app, working, "Worker", "Fetching", 0, 0, 0).getNotification());
            GalleryIndexNotifications.removeOrphans(app);
            java.util.concurrent.ExecutorService notifications = org.robolectric.util.ReflectionHelpers.getStaticField(
                    GalleryIndexNotifications.class, "IO");
            notifications.submit(() -> {}).get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertArrayEquals(new int[]{working}, java.util.Arrays.stream(manager.getActiveNotifications())
                    .mapToInt(android.service.notification.StatusBarNotification::getId).toArray());
        } finally {
            claims.remove("working");
        }
    }

    @Test public void unlimitedClearsApplicationCapWaitButKeepsDeviceReserveAndExistingArtwork() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        NativeContentItem item = image("saved", "cover");
        File artwork = PreparedGalleryThumbnails.file(app, item);
        assertTrue(artwork.getParentFile().mkdirs());
        byte[] jpeg;
        try (java.io.InputStream input = getClass().getResourceAsStream("/social-media/orientation-6.jpg")) {
            assertNotNull(input);
            jpeg = input.readAllBytes();
        }
        Files.write(artwork.toPath(), jpeg);
        assertTrue(PreparedGalleryThumbnails.present(app, item));
        assertTrue(SmartCacheStorage.stillBlocked(app, "Smart Cache storage limit reached",
                SmartCacheStorage.DEFAULT_LIMIT, 0, 0));
        SmartCacheStorage.setLimit(app, SmartCacheStorage.LIMITS.length - 1);
        assertFalse(SmartCacheStorage.stillBlocked(app, "Smart Cache storage limit reached",
                SmartCacheStorage.DEFAULT_LIMIT, 0, 0));
        assertTrue(SmartCacheStorage.stillBlocked(app, "Device storage reserve reached", 0, 0,
                app.getNoBackupFilesDir().getUsableSpace()));
        assertArrayEquals(jpeg, Files.readAllBytes(artwork.toPath()));
        assertFalse(PreparedGalleryThumbnails.present(app, image("missing", "cover")));
    }

    @Test public void playbackReducesParallelPreparationAndGivesForegroundPagingTheNextTurn() throws Exception {
        assertEquals(2, SmartCacheAdaptivePolicy.safetyLimit(12, true, true, 0, false, false));
        assertEquals(1, GalleryIndexQueue.previewSlots(true, true, 0));
        assertEquals(1500, GalleryIndexQueue.pagePause(true, true, 0));
        BunkrGallerySessionStore.PageAccess access = new BunkrGallerySessionStore.PageAccess();
        access.acquireForeground();
        try {
            assertFalse(access.tryAcquireBackground());
        } finally {
            access.release();
        }
        assertTrue(access.tryAcquireBackground());
        access.release();
    }

    private static void save(Context app, JSONObject record) {
        assertTrue(GalleryIndexWorker.preferences(app).edit().putString(record.optString("key"), record.toString()).commit());
    }

    private static JSONObject task(String key, String session, String status) throws Exception {
        return new JSONObject().put("key", key).put("session", session).put("status", status)
                .put("query", key).put("title", key).put("token", "token-" + key);
    }

    private static NativeContentItem image(String id, String artwork) {
        return new NativeContentItem(NativeContentItem.KIND_IMAGE, id, "https://media.example/" + id,
                "https://media.example/" + artwork + ".jpg", "", "", "");
    }
}
