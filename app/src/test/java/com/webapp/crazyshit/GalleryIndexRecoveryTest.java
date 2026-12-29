package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import androidx.work.Configuration;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class GalleryIndexRecoveryTest {
    private static final long NOW = 40_000;

    @Test public void waitingForBusySourcesRespectsPauseAndDoesNotConsumeExpiredSlots() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean active = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.concurrent.Semaphore busy = new java.util.concurrent.Semaphore(0) {
            @Override public boolean tryAcquire(long wait, TimeUnit unit) {
                assertTrue(wait > 0 && unit.toMillis(wait) <= 1_000);
                assertTrue(active.getAndSet(false));
                return false;
            }
        };
        long now = android.os.SystemClock.elapsedRealtime();
        assertFalse(GalleryIndexWorker.awaitPageSlot(busy, now + 8_000, active::get));
        assertFalse(active.get());
        java.util.concurrent.Semaphore open = new java.util.concurrent.Semaphore(1);
        assertFalse(GalleryIndexWorker.awaitPageSlot(open, now, () -> true));
        assertFalse(GalleryIndexWorker.awaitPageSlot(open, now + 8_000, () -> false));
        assertEquals(1, open.availablePermits());
        assertTrue(GalleryIndexWorker.awaitPageSlot(open, now + 8_000, () -> true));
        assertEquals(0, open.availablePermits());
    }

    @Test public void recoversFiftyTwoOldRecordsAndFillsBatteryAndChargingCapacity() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        seedLegacyQueue(app);
        Map<String, Boolean> requests = new HashMap<>();
        requests.put("token-0", true); // A delayed Android retry consumes no current slot.
        requests.put("token-1", false);
        int battery = SmartCacheAdaptivePolicy.safetyLimit(12, false, false, 0, false, false);

        List<JSONObject> claimed = GalleryIndexWorker.reconcileQueue(app, requests, "", battery, NOW);
        assertEquals(3, claimed.size());
        assertEquals("token-2", claimed.get(0).optString("token"));
        assertEquals("Waiting for Android to retry preparation", record(app, 0).optString("detail"));
        assertEquals("Waiting for preparation slot", record(app, 51).optString("detail"));
        for (JSONObject task : claimed) requests.put(task.optString("token"), false);
        assertTrue(GalleryIndexWorker.reconcileQueue(app, requests, "", battery, NOW).isEmpty());

        SmartCacheAdaptivePolicy turbo = new SmartCacheAdaptivePolicy();
        int charging = turbo.update(0, 12, 12, true);
        assertEquals(6, charging);
        claimed = GalleryIndexWorker.reconcileQueue(app, requests, "", charging, NOW);
        assertEquals(2, claimed.size());
        for (JSONObject task : claimed) requests.put(task.optString("token"), false);

        charging = turbo.update(8000, 12, 12, true);
        assertEquals(8, charging);
        assertEquals(2, GalleryIndexWorker.reconcileQueue(app, requests, "", charging, NOW).size());
        assertTrue(GalleryIndexWorker.reconcileQueue(app, requests, "", battery, NOW).isEmpty());
        assertCheckpoint(record(app, 2));
    }

    @Test public void pauseThenRecreationAndResumeUseSavedSessionAndCheckpoint() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        seedLegacyQueue(app);
        SmartCachePolicy.set(app, SmartCachePolicy.PAUSED, true);
        String pause = GalleryIndexQueue.blocked(true, true, false, true, false, false, true, false, 0);
        assertTrue(GalleryIndexWorker.reconcileQueue(app, Map.of(), pause, 4, NOW).isEmpty());
        assertEquals("Paused", GalleryIndexWorker.displayStatus(app, record(app, 2)));

        SmartCachePolicy.set(app, SmartCachePolicy.PAUSED, false);
        assertEquals("Waiting to resume preparation", GalleryIndexWorker.displayStatus(app, record(app, 2)));
        String chargingOnly = GalleryIndexQueue.blocked(false, true, false, true, true, false, true, false, 0);
        assertTrue(GalleryIndexWorker.reconcileQueue(app, Map.of(), chargingOnly, 4, NOW).isEmpty());
        assertEquals("Waiting for charging", GalleryIndexWorker.displayStatus(app, record(app, 2)));

        // Persistent records survive. A recreated scheduler has no live claims or WorkInfos.
        List<JSONObject> resumed = GalleryIndexWorker.reconcileQueue(app, Map.of(), "", 6, NOW);
        assertEquals(6, resumed.size());
        assertEquals("token-2", resumed.get(2).optString("token"));
        assertCheckpoint(record(app, 2));
        assertEquals("Cancelled", record(app, 52).optString("status"));
        assertEquals("Waiting", record(app, 51).optString("status"));
    }

    @Test public void realWorkManagerRequestsDoNotInheritBlockedLegacyLane() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        seedLegacyQueue(app);
        WorkManager.initialize(app, new Configuration.Builder().setExecutor(command -> {}).build());
        WorkManager manager = WorkManager.getInstance(app);
        String lane = "gallery-index-lane-0";
        OneTimeWorkRequest legacyHead = new OneTimeWorkRequest.Builder(GalleryIndexWorker.class)
                .setInitialDelay(1, TimeUnit.DAYS).addTag("gallery-index").build();
        OneTimeWorkRequest legacyChild = new OneTimeWorkRequest.Builder(GalleryIndexWorker.class)
                .setInputData(new Data.Builder().putString("token", "token-1").build())
                .addTag("gallery-index").build();
        manager.enqueueUniqueWork(lane, ExistingWorkPolicy.APPEND_OR_REPLACE, legacyHead)
                .getResult().get(10, TimeUnit.SECONDS);
        manager.enqueueUniqueWork(lane, ExistingWorkPolicy.APPEND_OR_REPLACE, legacyChild)
                .getResult().get(10, TimeUnit.SECONDS);
        assertEquals(WorkInfo.State.BLOCKED, manager.getWorkInfoById(legacyChild.getId())
                .get(10, TimeUnit.SECONDS).getState());

        GalleryIndexScheduler.dispatch(app, manager, "", 4, System.currentTimeMillis());
        GalleryIndexScheduler.dispatch(app, manager, "", 4, System.currentTimeMillis());
        for (int i = 0; i < 4; i++) {
            List<WorkInfo> jobs = manager.getWorkInfosForUniqueWork("gallery-index-token-token-" + i)
                    .get(10, TimeUnit.SECONDS);
            assertEquals(1, jobs.size());
            assertTrue(jobs.get(0).getState() == WorkInfo.State.ENQUEUED
                    || jobs.get(0).getState() == WorkInfo.State.RUNNING);
        }
        assertTrue(manager.getWorkInfosForUniqueWork("gallery-index-token-token-4")
                .get(10, TimeUnit.SECONDS).isEmpty());

        // A terminal WorkInfo with a still-active record must get a new independent request.
        manager.cancelUniqueWork("gallery-index-token-token-2").getResult().get(10, TimeUnit.SECONDS);
        GalleryIndexScheduler.dispatch(app, manager, "", 4, System.currentTimeMillis());
        List<WorkInfo> recovered = manager.getWorkInfosForUniqueWork("gallery-index-token-token-2")
                .get(10, TimeUnit.SECONDS);
        assertEquals(1, recovered.stream().filter(job -> !job.getState().isFinished()).count());
        assertCheckpoint(record(app, 2));
    }

    @Test public void dashboardCountUsesOnlyCommittedProgressFromTheSameSession() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        seedLegacyQueue(app);
        GalleryIndexWorker.sharedProgress(app, "creator-2", "different-session", 400);
        assertEquals(12, record(app, 2).optInt("items"));
        GalleryIndexWorker.sharedProgress(app, "creator-2", "session-2", 400);
        GalleryIndexWorker.sharedProgress(app, "creator-2", "session-2", 16);
        assertEquals(400, record(app, 2).optInt("items"));
        assertEquals(8, record(app, 2).optInt("ready"));
        assertCheckpoint(record(app, 2));

        // Disk recovery is authoritative if interruption preceded the latest snapshot write.
        GalleryIndexWorker.restoredProgress(app, "creator-2", "session-2", 390);
        assertEquals(390, record(app, 2).optInt("items"));
        assertCheckpoint(record(app, 2));
    }

    @Test public void recreatesOnlyAnEmptyMissingQueueSessionUsingItsOriginalId() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        seedLegacyQueue(app);
        BunkrGallerySessionStore.Snapshot empty = GalleryIndexWorker.restoreQueuedSession(
                app, "creator-0", "session-0");
        assertNotNull(empty);
        assertEquals("creator-0", empty.creatorQuery);
        assertEquals(0, empty.currentPage);
        assertNotNull(BunkrGallerySessionStore.snapshot("session-0"));
        assertNull(GalleryIndexWorker.restoreQueuedSession(app, "creator-2", "session-2"));
        assertCheckpoint(record(app, 2));
    }

    @Test public void malformedQueueTokenBecomesDismissibleWithoutStoppingOtherCreators() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        seedLegacyQueue(app);
        JSONObject orphan = record(app, 0).put("token", "").put("pinned", true);
        assertTrue(GalleryIndexWorker.preferences(app).edit().putString("creator-0", orphan.toString()).commit());
        GalleryIndexWorker.reconcileQueue(app, Map.of(), "Preparation paused", 4, NOW);
        assertEquals("Failed", record(app, 0).optString("status"));
        assertTrue(GalleryIndexWorker.failedEntry(record(app, 0)));
        assertTrue(GalleryIndexWorker.dismissFailed(app, "creator-0"));
        assertNull(record(app, 0));
        assertTrue(SmartCacheAutomation.suppressed(app, "creator-0", System.currentTimeMillis()));
        assertTrue(GalleryIndexWorker.active(record(app, 1)));
        assertFalse(GalleryIndexWorker.dismissFailed(app, "creator-1"));
        assertFalse(GalleryIndexWorker.dismissFailed(app, "creator-2"));
        assertCheckpoint(record(app, 2));
    }

    @Test public void clearingFailedRecordsPreservesReadyAndPartialGalleries() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        seedLegacyQueue(app);
        SharedPreferences.Editor edit = GalleryIndexWorker.preferences(app).edit();
        edit.putString("creator-0", record(app, 0).put("status", "Failed").toString());
        edit.putString("creator-1", record(app, 1).put("status", "Ready").put("items", 5).toString());
        edit.putString("creator-2", record(app, 2).put("status", "Partial").toString());
        edit.putString("creator-3", record(app, 3).put("status", "Cancelled").toString());
        assertTrue(edit.commit());
        assertEquals(2, GalleryIndexWorker.manageFailed(app, false));
        assertNull(record(app, 0));
        assertNull(record(app, 3));
        assertEquals(5, record(app, 1).optInt("items"));
        assertCheckpoint(record(app, 2));
        assertTrue(GalleryIndexWorker.active(record(app, 4)));
    }

    private static JSONObject record(Context app, int index) {
        return GalleryIndexWorker.record(app, "creator-" + index);
    }

    private static void assertCheckpoint(JSONObject task) {
        assertEquals("session-2", task.optString("session"));
        assertEquals("token-2", task.optString("token"));
        assertEquals(10, task.optInt("thumbnailOffset"));
        assertTrue(task.optBoolean("paginationFinished"));
        assertTrue(task.optBoolean("previewRetryPass"));
        assertTrue(task.optBoolean("pinned"));
    }

    private static void seedLegacyQueue(Context app) throws Exception {
        SharedPreferences.Editor queue = GalleryIndexWorker.preferences(app).edit().clear();
        for (int i = 0; i <= 52; i++) {
            String key = "creator-" + i;
            String status = i == 52 ? "Cancelling" : i == 2 ? "Preparing thumbnails" : "Waiting";
            JSONObject record = new JSONObject().put("key", key).put("query", key)
                    .put("status", status).put("detail", "Preparation paused")
                    .put("session", "session-" + i).put("token", "token-" + i)
                    .put("lane", i % 12).put("created", i);
            if (i == 2) record.put("items", 12).put("ready", 8).put("total", 12)
                    .put("thumbnailOffset", 10).put("paginationFinished", true)
                    .put("previewRetryPass", true).put("pinned", true);
            queue.putString(key, record.toString());
        }
        assertTrue(queue.commit());
    }
}
