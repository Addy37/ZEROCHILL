package com.webapp.crazyshit;

import android.content.Context;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.WorkQuery;
import org.json.JSONObject;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Dispatches independent WorkManager requests from the durable gallery queue. */
final class GalleryIndexScheduler {
    static final String MANAGED = "managed_gallery";
    static final String RECOVERY = "recover_gallery_queue";
    private static final String WORK_TAG = "gallery-index-request-v2";
    private static final String TOKEN_TAG = "gallery-index-token-";
    private static final String RECOVERY_WORK = "gallery-index-recovery";
    private static final String LEGACY_TAG = "gallery-index";
    private static final String LEGACY_RETIRED = "legacy_gallery_lanes_retired";
    private static final Constraints CONNECTED =
            new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
    private static final ScheduledExecutorService IO = Executors.newSingleThreadScheduledExecutor();
    private static ScheduledFuture<?> pending;
    private static boolean recoveryScheduled;

    private GalleryIndexScheduler() {}

    static synchronized void kick(Context context) {
        schedule(context.getApplicationContext(), 0);
    }

    private static synchronized void schedule(Context app, long delayMs) {
        if (pending != null && !pending.isDone()) {
            if (pending.getDelay(TimeUnit.MILLISECONDS) <= delayMs) return;
            pending.cancel(false);
        }
        pending = IO.schedule(() -> {
            synchronized (GalleryIndexScheduler.class) { pending = null; }
            dispatchAndReschedule(app);
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    static boolean recover(Context app) throws InterruptedException {
        // Periodic WorkManager recovery survives process death. Wait for the dispatch transaction.
        try {
            IO.submit(() -> {
                recoveryScheduled = true;
                dispatchAndReschedule(app);
            }).get(45, TimeUnit.SECONDS);
            return true;
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) {
            return false;
        }
    }

    private static void dispatchAndReschedule(Context app) {
        long checkAgainMs = 2000;
        boolean hasWork = GalleryIndexWorker.hasQueuedRecords(app);
        try {
            if (!hasWork && !recoveryScheduled) return;
            WorkManager manager = WorkManager.getInstance(app);
            if (!hasWork) {
                manager.cancelUniqueWork(RECOVERY_WORK);
                recoveryScheduled = false;
                return;
            }
            if (!recoveryScheduled) {
                manager.enqueueUniquePeriodicWork(RECOVERY_WORK, ExistingPeriodicWorkPolicy.KEEP,
                        new PeriodicWorkRequest.Builder(GalleryIndexWorker.class, 15, TimeUnit.MINUTES)
                                .setInitialDelay(15, TimeUnit.MINUTES)
                                .setConstraints(CONNECTED)
                                .setInputData(new Data.Builder().putBoolean(RECOVERY, true).build())
                                .build()).getResult().get(10, TimeUnit.SECONDS);
                recoveryScheduled = true;
            }
            android.content.SharedPreferences settings = app.getSharedPreferences("smart_cache_settings", 0);
            if (!settings.getBoolean(LEGACY_RETIRED, false)) {
                manager.cancelAllWorkByTag(LEGACY_TAG).getResult().get(10, TimeUnit.SECONDS);
                settings.edit().putBoolean(LEGACY_RETIRED, true).apply();
            }
            String blocker = GalleryIndexWorker.deviceBlocker(app);
            if (blocker.isEmpty() && SmartCacheStorage.belowDeviceReserve(app)) {
                GalleryIndexWorker.cleanupIfIdle(app);
                if (SmartCacheStorage.belowDeviceReserve(app)) blocker = "Waiting for free device storage";
            }
            int limit = GalleryIndexWorker.creatorLimit(app);
            if (!blocker.isEmpty()) {
                checkAgainMs = SmartCachePolicy.enabled(app, SmartCachePolicy.PAUSED) ? -1 : 12000;
            } else if (GalleryIndexWorker.runningCount() >= limit) {
                checkAgainMs = 4000;
            }
            dispatch(app, manager, blocker, limit, System.currentTimeMillis());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception failure) {
            // Queue records are durable. A later pass will retry the scheduling operation.
            checkAgainMs = 10000;
        } finally {
            if (hasWork && checkAgainMs >= 0) schedule(app, checkAgainMs);
        }
    }

    static void dispatch(Context app, WorkManager manager, String blocker, int limit, long now) throws Exception {
        Map<String, Boolean> requests = new HashMap<>();
        if (blocker.isEmpty()) {
            WorkQuery query = WorkQuery.Builder.fromTags(Collections.singletonList(WORK_TAG))
                    .addStates(Arrays.asList(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING)).build();
            for (WorkInfo info : manager.getWorkInfos(query).get(10, TimeUnit.SECONDS)) {
                boolean delayed = isBackingOff(info, now);
                for (String tag : info.getTags()) {
                    if (tag.startsWith(TOKEN_TAG)) {
                        requests.merge(tag.substring(TOKEN_TAG.length()), delayed, (a, b) -> a && b);
                    }
                }
            }
        }
        for (JSONObject task : GalleryIndexWorker.reconcileQueue(app, requests, blocker, limit, now)) {
            String token = task.optString("token");
            manager.enqueueUniqueWork(TOKEN_TAG + token, ExistingWorkPolicy.KEEP, request(task))
                    .getResult().get(10, TimeUnit.SECONDS);
        }
    }

    private static boolean isBackingOff(WorkInfo info, long now) {
        return info.getState() == WorkInfo.State.ENQUEUED
                && info.getRunAttemptCount() > 0 && info.getNextScheduleTimeMillis() > now;
    }

    static OneTimeWorkRequest request(JSONObject task) {
        String token = task.optString("token");
        return new OneTimeWorkRequest.Builder(GalleryIndexWorker.class)
                .setConstraints(CONNECTED)
                .setInputData(new Data.Builder().putBoolean(MANAGED, true)
                        .putString("key", task.optString("key")).putString("token", token).build())
                .addTag(WORK_TAG).addTag(TOKEN_TAG + token).build();
    }
}
