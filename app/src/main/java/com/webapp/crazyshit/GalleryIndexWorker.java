package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.*;

/** Explicitly requested metadata indexing, independent of Activity lifetime. */
public final class GalleryIndexWorker extends Worker {
    private static final String PREFS = "gallery_index_queue_v1";
    private static final Object LOCK = new Object();
    // Claim before starting work; a persisted Cancelling record without a live claim is safe to finalize.
    private static final LinkedHashMap<String, Integer> LIVE_TOKENS = new LinkedHashMap<>();
    private static volatile int runningWorkers;
    private static final long YIELD_MS = 3000;
    private static final int MAX_RECORDS = 256;
    private static final long SLICE_MS = 7 * 60 * 1000L;
    private static final String WAITING = "Waiting";
    private static final String RUNNING = "Fetching";
    private static final String STOPPING = "Cancelling";
    private static final String CANCELLED = "Cancelled";
    private static final String COMPLETE = "Ready";
    private static final String PREPARING = "Preparing thumbnails";
    private static final String PARTIAL = "Partial";
    private static final String FAILED = "Failed";
    private static final java.util.concurrent.Semaphore PAGE_SLOTS =
            new java.util.concurrent.Semaphore(GalleryIndexQueue.MAX_PAGE_REQUESTS,true);

    private static final ExecutorService PREVIEW_IO = Executors.newFixedThreadPool(GalleryIndexQueue.MAX_PREVIEW_REQUESTS, runnable ->
            new Thread(() -> {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                runnable.run();
            }, "smart-cache-preview"));

    private static int thermal(Context context) {
        android.os.PowerManager power = context.getSystemService(android.os.PowerManager.class);
        return power != null && android.os.Build.VERSION.SDK_INT >= 29
                ? power.getCurrentThermalStatus() : 0;
    }

    private static boolean playback(Context context) {
        android.media.AudioManager audio = context.getSystemService(android.media.AudioManager.class);
        return audio != null && audio.isMusicActive();
    }

    private static boolean interactive(Context context) {
        android.app.ActivityManager.RunningAppProcessInfo state = new android.app.ActivityManager.RunningAppProcessInfo();
        android.app.ActivityManager.getMyMemoryState(state);
        android.os.PowerManager power = context.getSystemService(android.os.PowerManager.class);
        // A foreground service alone must not count as visible UI.
        return (state.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
                || state.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE)
                && (power == null || power.isInteractive());
    }

    static int creatorLimit(Context context){
        int limit=SmartCacheAdaptive.limit(context,SmartCachePolicy.onExternalPower(context),playback(context),thermal(context));
        SmartCacheAutomation.observeCapacity(context,limit);
        return limit;
    }

    private static boolean hasCapacity(Context context,String token){
        int limit=creatorLimit(context);
        synchronized(LOCK){
            int rank=0;
            for(String live:LIVE_TOKENS.keySet()){if(live.equals(token))return GalleryIndexQueue.admitted(rank,limit);rank++;}
            return false;
        }
    }

    private static String blocked(Context context,String token){
        String reason = deviceBlocker(context);
        if(!reason.isEmpty())return reason;
        return hasCapacity(context,token)?"":"Waiting for preparation slot";
    }

    static String deviceBlocker(Context context) {
        return SmartCachePolicy.blocked(context, thermal(context));
    }

    static int runningCount() {
        return runningWorkers;
    }

    private static int previewSlots(Context context) {
        int desired=GalleryIndexQueue.previewSlots(interactive(context), playback(context), thermal(context));
        synchronized(LOCK){return GalleryIndexQueue.fairPreviewSlots(desired,LIVE_TOKENS.size());}
    }

    public GalleryIndexWorker(Context context, WorkerParameters parameters) {
        super(context, parameters);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static SharedPreferences preferences(Context context) { return prefs(context); }

    static JSONObject record(Context context, String key) { return read(context, key); }

    static String displayStatus(Context context, JSONObject task) {
        if (task == null) return "Prepare gallery";
        if (SmartCachePresentation.browsable(task.optString("status"), task.optInt("items")))
            return SmartCachePresentation.loaded(task.optInt("items"));
        return SmartCachePresentation.label(task.optString("status"), task.optString("detail"),
                SmartCachePolicy.enabled(context, SmartCachePolicy.PAUSED), task.optBoolean("refreshPending"),
                task.optInt("ready"), task.optInt("total"));
    }

    private static JSONObject read(Context context, String key) {
        try { return new JSONObject(prefs(context).getString(key, "")); }
        catch (Exception ignored) { return null; }
    }

    static boolean active(JSONObject value) {
        if (value == null) return false;
        String status = value.optString("status");
        return GalleryIndexQueue.active(status);
    }

    static boolean owns(Context context, String key, String session) {
        JSONObject value = read(context, key);
        return active(value) && session != null && session.equals(value.optString("session"));
    }

    static String activeSession(Context context, String key) {
        JSONObject value = read(context, key);
        if (value == null || !(active(value) || COMPLETE.equals(value.optString("status")) || PARTIAL.equals(value.optString("status")))) return "";
        touch(context, key);
        return value.optString("session");
    }

    static BunkrGallerySessionStore.Snapshot restoreQueuedSession(Context context, String key, String session) {
        BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.restore(context, session);
        if (snapshot != null) return snapshot;
        synchronized (LOCK) {
            JSONObject task = read(context, key);
            if (!active(task) || STOPPING.equals(task.optString("status"))
                    || !session.equals(task.optString("session"))
                    || task.optInt("items") > 0 || task.optInt("thumbnailOffset") > 0
                    || task.optBoolean("paginationFinished") || task.optBoolean("refreshPending")) return null;
            // A queue record can survive a crash before its empty starting snapshot was saved.
            return BunkrGallerySessionStore.createMissingCreator(session, task.optString("title"),
                    BunkrRepository.searchUrl(task.optString("query")), key);
        }
    }

    static ArrayList<JSONObject> records(Context context) {
        ArrayList<JSONObject> records = new ArrayList<>();
        for (String key : prefs(context).getAll().keySet()) {
            JSONObject value = read(context, key);
            if (value != null) records.add(value);
        }
        Collections.sort(records, Comparator.comparingLong(v -> v.optLong("created")));
        return records;
    }

    static boolean enqueue(Context context, String key, String session, String title,
            String query, String profile, String favoriteKey, List<String> names,
            List<String> urls, List<String> images, List<String> aliases) {
        boolean queued = enqueueInternal(context, key, session, title, query, profile, favoriteKey,
                names, urls, images, aliases, false, "", "");
        if (queued) BunkrGallerySessionStore.enqueueIndexCheckpoint(context, session);
        return queued;
    }

    private static boolean enqueueInternal(Context context, String key, String session, String title,
            String query, String profile, String favoriteKey, List<String> names,
            List<String> urls, List<String> images, List<String> aliases, boolean refresh, String automation, String account) {
        if (key == null || key.isEmpty() || session == null || session.isEmpty()
                || query == null || query.isEmpty()) return false;
        Context app = context.getApplicationContext();
        synchronized (LOCK) {
            JSONObject previous = read(app, key);
            if (active(previous) || (previous != null && LIVE_TOKENS.containsKey(previous.optString("token")))
                    || !SmartCacheAutomation.allowed(app, automation, account)) return false;
            // Recheck under the queue lock: automation may have selected a job just
            // before the user dismissed it.
            if (!automation.isEmpty() && SmartCacheAutomation.suppressed(app, key, System.currentTimeMillis())) return false;
            if(!automation.isEmpty()){
                int queued=0;
                for(JSONObject record:records(app))if(active(record)){
                    if(record.optString("automation").isEmpty())return false;
                    queued++;
                }
                if(queued>=creatorLimit(app))return false;
            }
            if (refresh && (previous == null || !COMPLETE.equals(previous.optString("status")))) return false;
            try {
                ArrayList<JSONObject> records = records(app);
                if (records.size() >= MAX_RECORDS && previous == null) return false;
                String token = UUID.randomUUID().toString();
                BunkrGallerySessionStore.Snapshot current = BunkrGallerySessionStore.snapshot(session);
                JSONObject value = new JSONObject().put("key", key).put("session", session)
                        .put("title", title).put("query", query).put("profile", profile)
                        .put("favorite", favoriteKey).put("names", array(names))
                        .put("urls", array(urls)).put("images", array(images))
                        .put("aliases", array(aliases)).put("token", token)
                        .put("created", System.currentTimeMillis())
                        .put("lastAccess", System.currentTimeMillis())
                        .put("pinned", previous != null && previous.optBoolean("pinned"))
                        .put("lastUpdated", previous == null ? 0 : previous.optLong("lastUpdated"))
                        .put("landscapeOffset", previous == null || !session.equals(previous.optString("session"))
                                ? 0 : previous.optInt("landscapeOffset"))
                        .put("refreshPending", refresh)
                        .put("automation", automation).put("automationOwner", account)
                        .put("status", WAITING).put("items", current == null ? 0 : current.items.size());
                if (!prefs(app).edit().putString(key, value.toString()).commit()) return false;
                if (automation.isEmpty()) SmartCacheAutomation.allowAgain(app, key);
                notifyProgress(app, value);
                GalleryIndexScheduler.kick(app);
                return true;
            } catch (Exception ignored) { return false; }
        }
    }

    static boolean hasQueuedRecords(Context context) {
        for (JSONObject task : records(context)) {
            if (active(task)) return true;
        }
        return false;
    }

    /** Reuses persisted tokens and checkpoint fields, including records left by the old lanes. */
    static List<JSONObject> reconcileQueue(Context context, Map<String, Boolean> requests,
            String blocker, int limit, long now) throws org.json.JSONException {
        synchronized (LOCK) {
            List<JSONObject> records = records(context);
            int occupied = LIVE_TOKENS.size();
            for (JSONObject task : records) {
                String token = task.optString("token");
                if (active(task) && !STOPPING.equals(task.optString("status")) && automaticAllowed(context, task)
                        && !LIVE_TOKENS.containsKey(token) && Boolean.FALSE.equals(requests.get(token))) {
                    occupied++;
                }
            }
            List<JSONObject> dispatch = new ArrayList<>();
            SharedPreferences.Editor edits = prefs(context).edit();
            boolean changed = false;
            for (JSONObject task : records) {
                String token = task.optString("token");
                if (!active(task) || LIVE_TOKENS.containsKey(token)) continue;
                String status = WAITING;
                String detail;
                if (STOPPING.equals(task.optString("status"))) {
                    status = CANCELLED;
                    detail = "Stopped";
                } else if (token.isEmpty()) {
                    // A corrupt or migrated record without a worker token can never be dispatched.
                    status = task.optInt("items") > 0 ? PARTIAL : FAILED;
                    detail = "Preparation record incomplete; retry or dismiss";
                } else if (!automaticAllowed(context, task)) {
                    status = task.optInt("items") > 0 ? PARTIAL : CANCELLED;
                    detail = "Automatic preparation disabled";
                } else if (!blocker.isEmpty()) {
                    detail = blocker;
                } else if (requests.containsKey(token)) {
                    detail = Boolean.TRUE.equals(requests.get(token))
                            ? "Waiting for Android to retry preparation" : "Waiting for Android to start preparation";
                } else if (task.optLong("yieldUntil") > now && task.optLong("yieldUntil") - now <= YIELD_MS) {
                    detail = task.optString("detail");
                } else if (occupied < limit && !token.isEmpty()) {
                    occupied++;
                    dispatch.add(task);
                    detail = "Waiting for Android to start preparation";
                } else {
                    detail = "Waiting for preparation slot";
                }
                if (!status.equals(task.optString("status")) || !detail.equals(task.optString("detail"))) {
                    task.put("status", status).put("detail", detail);
                    edits.putString(task.optString("key"), task.toString());
                    changed = true;
                }
            }
            if (changed) {
                if (!edits.commit()) return Collections.emptyList();
                GalleryIndexNotifications.update(context, null, records);
            }
            return dispatch;
        }
    }

    static void sharedProgress(Context context, String key, String session, int committedItems) {
        setSharedProgress(context, key, session, committedItems, false);
    }

    static void restoredProgress(Context context, String key, String session, int committedItems) {
        setSharedProgress(context, key, session, committedItems, true);
    }

    private static void setSharedProgress(Context context, String key, String session,
            int committedItems, boolean restored) {
        synchronized (LOCK) {
            JSONObject task = read(context, key);
            if (task == null || !session.equals(task.optString("session"))) return;
            int actual = Math.max(committedItems, BunkrGallerySessionStore.committedItemCount(session));
            int previous = task.optInt("items");
            if (actual == previous || (!restored && actual < previous)) return;
            try {
                task.put("items", actual);
                prefs(context).edit().putString(key, task.toString()).apply();
                if (active(task)) notifyProgress(context, task);
            } catch (org.json.JSONException ignored) { }
        }
    }

    private static JSONArray array(List<String> values) {
        return values == null ? new JSONArray() : new JSONArray(values);
    }

    private static ArrayList<String> list(JSONObject value, String name) {
        ArrayList<String> result = new ArrayList<>();
        JSONArray array = value.optJSONArray(name);
        if (array != null) for (int i = 0; i < array.length(); i++) result.add(array.optString(i));
        return result;
    }

    private static boolean update(Context context, String key, String token, String status,
            int items, String detail) {
        synchronized (LOCK) {
            JSONObject value = read(context, key);
            if (value == null || !token.equals(value.optString("token"))) return false;
            String old = value.optString("status");
            status = GalleryIndexQueue.transition(old, status);
            try {
                Integer lane = LIVE_TOKENS.get(token);
                if (lane != null && SmartCacheNotificationState.running(status)) {
                    value.put("lane", lane);
                    value.remove("yieldUntil");
                }
                int committed = BunkrGallerySessionStore.committedItemCount(value.optString("session"));
                value.put("status", status).put("items", Math.max(committed, items)).put("detail", detail);
                if (!SmartCacheNotificationState.running(status)) SmartCacheFeedback.resetEstimate(token);
                if (COMPLETE.equals(status) || PARTIAL.equals(status)) value.put("lastUpdated", System.currentTimeMillis());
                if (PARTIAL.equals(status) || FAILED.equals(status))
                    GalleryDiagnostics.preparation(status,items,value.optInt("ready"),value.optInt("total"),
                            value.optBoolean("paginationIncomplete") || detail.contains("pagination"),
                            detail.contains("storage") || detail.contains("limit") || detail.contains("checkpoint"));
                if (!prefs(context).edit().putString(key, value.toString()).commit()) return false;
                notifyProgress(context, value);
                if(!GalleryIndexQueue.active(status))SmartCacheAutomation.kick(context);
                return !CANCELLED.equals(status);
            } catch (Exception ignored) { return false; }
        }
    }

    private static void notifyProgress(Context context, JSONObject value) {
        SmartCacheFeedback.changed(value, SmartCachePolicy.enabled(context, SmartCachePolicy.PAUSED));
        GalleryIndexNotifications.update(context,value,records(context));
    }

    private static final ScheduledExecutorService NOTIFICATION_IO=Executors.newSingleThreadScheduledExecutor();
    static void reconcileNotifications(Context context){
        synchronized(LOCK){GalleryIndexNotifications.update(context,null,records(context));}
    }
    private static void reconcileAfterWorker(Context context){
        Context app=context.getApplicationContext();
        // WorkManager can still own a foreground child notification while doWork is returning.
        NOTIFICATION_IO.schedule(()->reconcileNotifications(app),400,TimeUnit.MILLISECONDS);
        NOTIFICATION_IO.schedule(()->reconcileNotifications(app),1800,TimeUnit.MILLISECONDS);
    }
    static void setPaused(Context context,boolean paused){
        SmartCachePolicy.set(context,SmartCachePolicy.PAUSED,paused);
        if (paused) SmartCacheFeedback.resetAllEstimates();
        Context app=context.getApplicationContext();
        NOTIFICATION_IO.execute(()->reconcileNotifications(app));
        GalleryIndexScheduler.kick(app);
        if(!paused)SmartCacheAutomation.kick(app);
    }

    private static boolean thumbnails(Context context, String key, String token, int count, int ready, int total, boolean finished, int offset) {
        synchronized (LOCK) {
            JSONObject value = read(context, key);
            if (value == null || !token.equals(value.optString("token"))) return false;
            try {
                String status = GalleryIndexQueue.transition(value.optString("status"), finished ? PREPARING : RUNNING);
                count = Math.max(count, BunkrGallerySessionStore.committedItemCount(value.optString("session")));
                SmartCacheFeedback.progress(token, PREPARING.equals(status) && finished
                        && value.optBoolean("paginationFinished") && !value.optBoolean("refreshPending"),
                        count, offset);
                if (status.equals(value.optString("status")) && value.optInt("items") == count
                        && value.optInt("ready") == ready && value.optInt("total") == total
                        && value.optInt("thumbnailOffset") == offset) {
                    if (SmartCacheFeedback.changed(value, SmartCachePolicy.enabled(context, SmartCachePolicy.PAUSED)))
                        notifyProgress(context, value);
                    return !CANCELLED.equals(status);
                }
                value.put("status", status).put("items", count).put("ready", ready).put("total", total)
                        .put("detail", ready + " / " + total + " thumbnails").put("thumbnailOffset", offset);
                if (!prefs(context).edit().putString(key, value.toString()).commit()) return false;
                notifyProgress(context, value);
                return !CANCELLED.equals(status);
            } catch (Exception ignored) { return false; }
        }
    }

    static void cancel(Context context, JSONObject task) {
        synchronized (LOCK) {
            String key = task.optString("key");
            JSONObject value = read(context, key);
            if (!active(value)) return;
            try {
                value.put("status", GalleryIndexQueue.cancelStatus(LIVE_TOKENS.containsKey(value.optString("token"))));
                prefs(context).edit().putString(key, value.toString()).commit();
                notifyProgress(context, value);
                GalleryIndexScheduler.kick(context);
            } catch (Exception ignored) { }
        }
    }

    private static boolean automaticAllowed(Context context, JSONObject value) {
        return value != null && SmartCacheAutomation.allowed(context, value.optString("automation"), value.optString("automationOwner"));
    }

    private boolean shouldStop(Context context, String key, String token) {
        JSONObject value = read(context, key);
        return isStopped() || value == null || !token.equals(value.optString("token"))
                || STOPPING.equals(value.optString("status")) || CANCELLED.equals(value.optString("status"))
                || !automaticAllowed(context, value);
    }

    @Override public Result doWork() {
        Context app = getApplicationContext();
        if (getInputData().getBoolean(GalleryIndexScheduler.RECOVERY, false)) {
            try {
                return GalleryIndexScheduler.recover(app) ? Result.success() : Result.retry();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return Result.retry();
            }
        }
        // Beta 20 WorkManager chains are superseded by the persisted queue.
        if (!getInputData().getBoolean(GalleryIndexScheduler.MANAGED, false)) {
            GalleryIndexScheduler.kick(app);
            return Result.success();
        }
        String key = getInputData().getString("key");
        String token = getInputData().getString("token");
        if (key == null || token == null) return Result.success();
        JSONObject task;
        int lane;
        synchronized(LOCK){
            task=read(app,key);
            if(!active(task)||!token.equals(task.optString("token")))return Result.success();
            if(STOPPING.equals(task.optString("status"))){
                update(app,key,token,CANCELLED,task.optInt("items"),"Stopped");
                return Result.success();
            }
            String reason=SmartCachePolicy.blocked(app,thermal(app));
            if(reason.isEmpty()&&LIVE_TOKENS.size()>=creatorLimit(app))reason="Waiting for preparation slot";
            if(!reason.isEmpty()){
                if(!WAITING.equals(task.optString("status"))||!reason.equals(task.optString("detail")))
                    update(app,key,token,WAITING,task.optInt("items"),reason);
                GalleryIndexScheduler.kick(app);
                return Result.success();
            }
            if (LIVE_TOKENS.containsKey(token)) return Result.success();
            lane = 0;
            while (LIVE_TOKENS.containsValue(lane)) lane++;
            LIVE_TOKENS.put(token, lane);
            SmartCacheFeedback.begin(token);
            runningWorkers = LIVE_TOKENS.size();
        }
        String session = task.optString("session");
        int count = task.optInt("items");
        BunkrGallerySessionStore.PageAccess pageAccess = BunkrGallerySessionStore.pageAccess(session);
        TurboBatch turbo = null;
        try {
            if (!automaticAllowed(app, task)) return waitForPolicy(app, key, token, count, "Automatic preparation disabled");
            if (shouldStop(app, key, token)) {
                return waitForPolicy(app,key,token,count,"Preparation interrupted");
            }
            String blocked = blocked(app, token);
            if (!blocked.isEmpty()) return waitForPolicy(app, key, token, count, blocked);
            BunkrGallerySessionStore.Snapshot snapshot = restoreQueuedSession(app, key, session);
            if (snapshot == null || !key.equals(snapshot.creatorQuery)) {
                update(app, key, token, FAILED, 0, "Cached gallery expired; reopen to retry");
                return Result.success();
            }
            count = BunkrGallerySessionStore.committedItemCount(session);
            String phase=task.optBoolean("paginationFinished")&&!task.optBoolean("refreshPending")?PREPARING:RUNNING;
            if (!update(app, key, token, phase, count, "")) return Result.success();
            try {
                setForegroundAsync(GalleryIndexNotifications.foreground(app, lane,
                        task.optString("title"), phase, count, task.optInt("ready"), task.optInt("total"))).get(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) { throw interrupted; }
            catch (Exception ignored) { /* Android may deny a foreground start; WorkManager can retry. */ }
            BunkrCreatorGalleryRepository repository = new BunkrCreatorGalleryRepository();
            long deadline = SystemClock.elapsedRealtime() + SLICE_MS;
            int stagnant = 0;
            if (task.optBoolean("refreshPending")) {
                try {
                    BunkrCreatorGalleryRepository.Batch recent;
                    ArrayList<NativeContentItem> added = new ArrayList<>();
                    boolean capped = false;
                    PAGE_SLOTS.acquire();
                    try {
                        if (!pageAccess.tryAcquireBackground()) {
                            return waitForPolicy(app, key, token, count, "Gallery browsing in progress");
                        }
                        try {
                            blocked = blocked(app, token);
                            if (!blocked.isEmpty()) return waitForPolicy(app, key, token, count, blocked);
                            recent = repository.fetchRefreshBatch(app,
                                    task.optString("query"), task.optString("profile"), task.optString("title"),
                                    list(task, "names"), list(task, "urls"), list(task, "images"), list(task, "aliases"),
                                    () -> !pageAccess.foregroundWaiting()
                                            && !shouldStop(app, key, token) && blocked(app, token).isEmpty(),
                                    () -> GalleryIndexQueue.pagePause(interactive(app), playback(app), thermal(app)));
                            if (shouldStop(app, key, token)) {
                                return waitForPolicy(app, key, token, count, "Refresh interrupted");
                            }
                            blocked = blocked(app, token);
                            if (!blocked.isEmpty()) return waitForPolicy(app, key, token, count, blocked);
                            if (pageAccess.foregroundWaiting()) {
                                return waitForPolicy(app, key, token, count, "Gallery browsing in progress");
                            }
                            snapshot = BunkrGallerySessionStore.committedSnapshot(session);
                            java.util.HashSet<String> seen = new java.util.HashSet<>();
                            for (NativeContentItem item : snapshot.items) seen.add(item.url);
                            for (NativeContentItem item : recent.items) {
                                if (item == null || !seen.add(item.url)) continue;
                                if (snapshot.items.size() + added.size() >= GalleryIndexQueue.MAX_ITEMS) {
                                    capped = true;
                                    break;
                                }
                                added.add(item);
                            }
                            BunkrGallerySessionStore.append(session, added, snapshot.currentPage, snapshot.endReached);
                            snapshot = BunkrGallerySessionStore.committedSnapshot(session);
                        } finally {
                            pageAccess.release();
                        }
                    } finally {
                        PAGE_SLOTS.release();
                    }
                    if (!BunkrGallerySessionStore.persistForIndex(app, session)) {
                        update(app, key, token, PARTIAL, count, "Refresh checkpoint could not be saved");
                        return Result.success();
                    }
                    count = snapshot.items.size();
                    synchronized (LOCK) {
                        JSONObject current = read(app, key);
                        if (current == null || !token.equals(current.optString("token"))) return Result.success();
                        current.put("refreshPending", false).put("paginationFinished", true)
                                .put("paginationIncomplete", capped || recent.indexIncomplete)
                                .put("newItems", added.size());
                        if (!prefs(app).edit().putString(key, current.toString()).commit()) return Result.success();
                        task = current;
                    }
                } catch (java.io.IOException failure) {
                    update(app, key, token, PARTIAL, count, "Recent content check failed; existing cache retained");
                    return Result.success();
                }
            }
            boolean sourceIncomplete = cursorIncomplete(snapshot);
            turbo = new TurboBatch(app, key, token, snapshot, task.optInt("thumbnailOffset"));
            if (task.optBoolean("paginationFinished")) {
                return prepareThumbnails(app, key, token, session, pageAccess, deadline, turbo,
                        task.optBoolean("paginationIncomplete") || sourceIncomplete);
            }
            if (!BunkrGallerySessionStore.persistForIndex(app, session)) {
                update(app, key, token, PARTIAL, count, "Index checkpoint could not be saved (size or storage limit)");
                return Result.success();
            }
            boolean yieldedPage = false;
            while (!shouldStop(app, key, token) && SystemClock.elapsedRealtime() < deadline) {
                if (yieldedPage) Thread.sleep(150);
                yieldedPage = false;
                blocked = blocked(app, token);
                if (!blocked.isEmpty()) return waitForPolicy(app, key, token, count, blocked);
                snapshot = BunkrGallerySessionStore.committedSnapshot(session);
                count = snapshot.items.size();
                if (!turbo.pump(snapshot, false)) return Result.success();
                if (count >= GalleryIndexQueue.MAX_ITEMS || snapshot.endReached) {
                    return prepareThumbnails(app, key, token, session, pageAccess, deadline, turbo,
                            GalleryIndexQueue.partial(count, sourceIncomplete || cursorIncomplete(snapshot)));
                }
                long pause = GalleryIndexQueue.pagePause(interactive(app), playback(app), thermal(app));
                if (pause > 0) Thread.sleep(pause);
                if (shouldStop(app, key, token)) break;
                blocked = blocked(app, token);
                if (!blocked.isEmpty()) return waitForPolicy(app, key, token, count, blocked);
                String priorCursor;
                BunkrCreatorGalleryRepository.Batch batch;
                try {
                    PAGE_SLOTS.acquire();
                    try {
                        if (shouldStop(app, key, token)) break;
                        blocked = blocked(app, token);
                        if (!blocked.isEmpty()) return waitForPolicy(app, key, token, count, blocked);
                        if (!pageAccess.tryAcquireBackground()) {
                            yieldedPage = true;
                            continue;
                        }
                        try {
                            snapshot = BunkrGallerySessionStore.committedSnapshot(session);
                            count = snapshot.items.size();
                            if (count >= GalleryIndexQueue.MAX_ITEMS || snapshot.endReached) continue;
                            priorCursor = snapshot.cursor;
                            long started = SystemClock.elapsedRealtime();
                            batch = repository.fetchNextPage(app, session,
                                    task.optString("query"), task.optString("profile"), task.optString("title"),
                                    list(task, "names"), list(task, "urls"), list(task, "images"),
                                    list(task, "aliases"), null);
                            SmartCacheAdaptive.sample(!batch.indexIncomplete, SystemClock.elapsedRealtime() - started);
                            if (!batch.indexIncomplete) SmartCacheFeedback.success(token);
                        } finally {
                            pageAccess.release();
                        }
                    } finally {
                        PAGE_SLOTS.release();
                    }
                } catch (java.io.IOException sourceError) {
                    SmartCacheFeedback.failure(token, sourceError);
                    SmartCacheAdaptive.sample(false,0);
                    // Preserve the known gallery and prepare its missing previews even if
                    // the next source page cannot be reached. Manual retry can resume it.
                    if (shouldStop(app, key, token)) {
                        return waitForPolicy(app,key,token,count,"Preparation interrupted");
                    }
                    return prepareThumbnails(app, key, token, session, pageAccess, deadline, turbo, true);
                }
                snapshot = BunkrGallerySessionStore.committedSnapshot(session);
                if (snapshot == null || !BunkrGallerySessionStore.persistForIndex(app, session)) {
                    update(app, key, token, PARTIAL, count, "Index checkpoint could not be saved (size or storage limit)");
                    return Result.success();
                }
                int nextCount = snapshot.items.size();
                stagnant = GalleryIndexQueue.stagnantBatches(stagnant, count, nextCount, priorCursor, snapshot.cursor);
                sourceIncomplete |= batch.indexIncomplete;
                count = nextCount;
                if (!turbo.pump(snapshot, false)) return Result.success();
                // A failed supplementary provider must not halt remaining creator pages.
                // The repository records exhausted source failures separately from its end cursor.
                if (GalleryIndexQueue.stopIndexing(count, stagnant)) {
                    return prepareThumbnails(app, key, token, session, pageAccess, deadline, turbo, true);
                }

            }
            return waitForPolicy(app, key, token, count, "Will resume when permitted");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return waitForPolicy(app, key, token, count, "Waiting to resume preparation");
        } catch (Exception error) {
            update(app, key, token, FAILED, count, "Source unavailable; retry");
            return Result.success();
        } finally {
            if (turbo != null) turbo.close();
            BunkrGallerySessionStore.unpin(session);
            synchronized(LOCK){
                LIVE_TOKENS.remove(token);
                SmartCacheFeedback.end(token);
                runningWorkers = LIVE_TOKENS.size();
                JSONObject current=read(app,key);
                if(current!=null&&token.equals(current.optString("token"))&&STOPPING.equals(current.optString("status")))
                    update(app,key,token,CANCELLED,current.optInt("items"),"Stopped");
                // Admission is released only after the pinned session and preview window are closed.
            }
            GalleryIndexScheduler.kick(app);
            reconcileAfterWorker(app);
            cleanupIfIdle(app);
            SmartCacheAutomation.kick(app);
        }
    }

    /** One rolling window per creator; only completed contiguous offsets are checkpointed.
     * All work shares the eight-thread pool, including workers winding down after cancellation. */
    private static final class TurboBatch {
        final Context app;
        final String key, token;
        // Completed requests may return out of order; keep the durable cursor contiguous.
        final java.util.LinkedHashMap<Integer,Future<Boolean>> pending=new java.util.LinkedHashMap<>();
        final java.util.HashSet<Integer> finishedOffsets=new java.util.HashSet<>();
        int offset, next, ready, total, measured;
        boolean cacheFull;
        String storageReason = "";

        TurboBatch(Context app, String key, String token, BunkrGallerySessionStore.Snapshot snapshot, int saved) {
            this.app = app; this.key = key; this.token = token;
            offset = next = Math.max(0, Math.min(saved, snapshot.items.size()));
            for (int i = 0; i < offset; i++)
                if (PreparedGalleryThumbnails.cached(app, snapshot.items.get(i)) != null) ready++;
        }

        boolean pump(BunkrGallerySessionStore.Snapshot snapshot, boolean finished) throws InterruptedException {
            for (; measured < snapshot.items.size(); measured++)
                if (PreparedGalleryThumbnails.eligible(snapshot.items.get(measured))) total++;
            java.util.Iterator<java.util.Map.Entry<Integer,Future<Boolean>>> iterator=pending.entrySet().iterator();
            while(iterator.hasNext()){
                java.util.Map.Entry<Integer,Future<Boolean>> entry=iterator.next();
                Future<Boolean> future=entry.getValue();
                if(!future.isDone())continue;
                try { if(future.get())ready++; }
                catch(ExecutionException error){
                    if(error.getCause() instanceof PreparedGalleryThumbnails.CacheFull){
                        cacheFull=true;storageReason=error.getCause().getMessage();
                    }
                } catch(CancellationException ignored){}
                finishedOffsets.add(entry.getKey());iterator.remove();
            }
            while(finishedOffsets.remove(offset))offset++;
            int slots = cacheFull || !blocked(app, token).isEmpty() ? 0 : previewSlots(app);
            int window=Math.max(4,slots*2);
            while(pending.size()<slots&&next<snapshot.items.size()&&next-offset<window){
                int index=next++;
                NativeContentItem item=snapshot.items.get(index);
                boolean eligible=PreparedGalleryThumbnails.eligible(item);
                boolean cached=eligible&&PreparedGalleryThumbnails.cached(app,item)!=null;
                if(!eligible||cached){
                    if(cached)ready++;
                    finishedOffsets.add(index);
                    while(finishedOffsets.remove(offset))offset++;
                }else pending.put(index,PREVIEW_IO.submit(()->{
                    long started=SystemClock.elapsedRealtime();
                    boolean result=PreparedGalleryThumbnails.prepare(app,item,error -> SmartCacheFeedback.failure(token,error));
                    // A missing or unsupported preview is not a device-wide capacity failure.
                    if(result){
                        SmartCacheAdaptive.sample(true,SystemClock.elapsedRealtime()-started);
                        SmartCacheFeedback.success(token);
                    }
                    return result;
                }));
            }
            return thumbnails(app, key, token, snapshot.items.size(), ready, total, finished, offset);
        }

        void close() {
            for(Future<Boolean> future:pending.values())future.cancel(true);
            pending.clear();finishedOffsets.clear();
        }
    }

    private Result waitForPolicy(Context app, String key, String token, int count, String reason) {
        JSONObject current = read(app, key);
        if (current == null || !token.equals(current.optString("token"))) return Result.success();
        if(STOPPING.equals(current.optString("status"))||CANCELLED.equals(current.optString("status"))){
            update(app,key,token,CANCELLED,count,"Stopped");return Result.success();
        }
        if (!automaticAllowed(app, current)) {
            update(app, key, token, count > 0 ? PARTIAL : CANCELLED, count, "Automatic preparation disabled");
            return Result.success();
        }
        synchronized (LOCK) {
            JSONObject task = read(app, key);
            if (task == null || !active(task) || !token.equals(task.optString("token"))) return Result.success();
            try {
                if (reason.startsWith("Waiting for") || "Preparation paused".equals(reason)) {
                    task.remove("yieldUntil");
                } else {
                    task.put("yieldUntil", System.currentTimeMillis() + YIELD_MS);
                }
                prefs(app).edit().putString(key, task.toString()).apply();
            } catch (org.json.JSONException ignored) { }
            update(app, key, token, WAITING, count, reason);
        }
        return Result.success();
    }

    private Result prepareThumbnails(Context app, String key, String token, String session,
            BunkrGallerySessionStore.PageAccess pageAccess, long deadline, TurboBatch turbo,
            boolean incomplete) throws Exception {
        BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.committedSnapshot(session);
        int count = snapshot.items.size();
        if (!BunkrGallerySessionStore.persistForIndex(app, session)) {
            update(app, key, token, PARTIAL, count, "Index checkpoint could not be saved (size or storage limit)");
            return Result.success();
        }
        incomplete |= GalleryIndexQueue.partial(count, cursorIncomplete(snapshot));
        synchronized (LOCK) {
            JSONObject current = read(app, key);
            if (current == null || !token.equals(current.optString("token"))) return Result.success();
            try {
                current.put("paginationFinished", true).put("paginationIncomplete", incomplete);
                if (!prefs(app).edit().putString(key, current.toString()).commit()) return Result.success();
            } catch (Exception error) { return Result.success(); }
        }
        while (!turbo.cacheFull && turbo.offset < count) {
            if (shouldStop(app, key, token) || SystemClock.elapsedRealtime() >= deadline) {
                return waitForPolicy(app, key, token, count, "Thumbnail preparation will resume");
            }
            String blocked = blocked(app, token);
            if (!blocked.isEmpty()) return waitForPolicy(app, key, token, count, blocked);
            if (!turbo.pump(snapshot, true)) return Result.success();
            if (turbo.offset < count && !turbo.cacheFull) Thread.sleep(200);
        }
        int total = PreparedGalleryThumbnails.count(app, snapshot.items);
        int ready = PreparedGalleryThumbnails.ready(app, snapshot.items);
        if (!thumbnails(app, key, token, count, ready, total, true, turbo.offset)) return Result.success();
        // One persisted recovery pass reuses successful files and retries missing previews only.
        synchronized (LOCK) {
            JSONObject current = read(app, key);
            if (current == null || !token.equals(current.optString("token"))) return Result.success();
            if (GalleryIndexQueue.retryMissing(current.optBoolean("previewRetryPass"), turbo.cacheFull, ready, total)) {
                try {
                    current.put("previewRetryPass", true).put("thumbnailOffset", 0);
                    if (!prefs(app).edit().putString(key, current.toString()).commit()) return Result.success();
                } catch (Exception error) { return Result.success(); }
                return waitForPolicy(app, key, token, count, "Retrying missing previews");
            }
        }
        if (ready > 0 && !turbo.cacheFull)
            prepareLandscapeArtwork(app, key, token, pageAccess, snapshot.items, deadline);
        if (!pageAccess.tryAcquireBackground()) {
            return waitForPolicy(app, key, token, count, "Gallery browsing in progress");
        }
        try {
            BunkrGallerySessionStore.Snapshot latest = BunkrGallerySessionStore.committedSnapshot(session);
            if (latest.currentPage != snapshot.currentPage || latest.items.size() != count) {
                return waitForPolicy(app, key, token, latest.items.size(), "Preparing added gallery items");
            }
            boolean complete = !incomplete && ready == total && total > 0 && !turbo.cacheFull;
            update(app, key, token, complete ? COMPLETE : PARTIAL, count,
                    ready + " / " + total + " thumbnails"
                            + (ready < total ? " · " + (total - ready) + " previews missing" : "")
                            + (turbo.cacheFull ? " · " + turbo.storageReason : "")
                            + (incomplete ? " · Source pagination incomplete" : ""));
            return Result.success();
        } finally {
            pageAccess.release();
        }
    }

    private void prepareLandscapeArtwork(Context app, String key, String token,
            BunkrGallerySessionStore.PageAccess pageAccess, List<NativeContentItem> items,
            long deadline) throws InterruptedException {
        int count = items.size();
        if (count == 0) return;
        java.util.function.BooleanSupplier allowed = () -> SystemClock.elapsedRealtime() < deadline
                && !Thread.currentThread().isInterrupted() && !pageAccess.foregroundWaiting()
                && !interactive(app) && !playback(app) && !shouldStop(app, key, token)
                && deviceBlocker(app).isEmpty();
        if (!allowed.getAsBoolean()) return;
        JSONObject task = read(app, key);
        if (task == null || !token.equals(task.optString("token"))) return;
        int offset = Math.max(0, task.optInt("landscapeOffset")) % count;
        int examined = 0;
        try {
            // Advance a small portion of an existing gallery during a normal preparation run.
            // Base readiness and retry accounting remain independent of optional detail.
            for (int attempts = 0; examined < Math.min(count, 64) && attempts < 4
                    && allowed.getAsBoolean(); examined++) {
                if (GalleryLandscapeArtwork.prepare(app, items.get(offset), allowed)) attempts++;
                if (!allowed.getAsBoolean()) break;
                offset = (offset + 1) % count;
            }
        } catch (PreparedGalleryThumbnails.CacheFull full) {
            // Retain the current position for a later run with room in the cache.
        }
        if (offset == task.optInt("landscapeOffset")) return;
        synchronized (LOCK) {
            JSONObject current = read(app, key);
            if (current == null || !token.equals(current.optString("token"))) return;
            try {
                current.put("landscapeOffset", offset);
                prefs(app).edit().putString(key, current.toString()).commit();
            } catch (org.json.JSONException ignored) { }
        }
    }

    private static boolean cursorIncomplete(BunkrGallerySessionStore.Snapshot snapshot) {
        try { return new JSONObject(snapshot.cursor).optBoolean("indexIncomplete"); }
        catch (Exception ignored) { return false; }
    }

    static boolean ready(Context context, String key, String session) {
        JSONObject value = read(context, key);
        return value != null && session != null && session.equals(value.optString("session"))
                && COMPLETE.equals(value.optString("status"));
    }

    static boolean hasRecord(Context context, String key, String session) {
        JSONObject value = read(context, key);
        return value != null && session != null && session.equals(value.optString("session"));
    }

    static String label(Context context, String key, String session) {
        JSONObject value = read(context, key);
        if (value == null || session == null || !session.equals(value.optString("session")))
            return "Prepare gallery";
        return displayStatus(context, value) + "  ›";
    }

    static void showQueue(Activity activity) {
        if (!(activity instanceof SmartCacheActivity))
            activity.startActivity(new Intent(activity, SmartCacheActivity.class));
    }

    static void touch(Context context, String key) {
        synchronized (LOCK) {
            JSONObject current = read(context, key);
            if (current == null || SmartCacheStorage.recentlyUsed(current.optLong("lastAccess"), System.currentTimeMillis())) return;
            try { current.put("lastAccess", System.currentTimeMillis()); prefs(context).edit().putString(key, current.toString()).apply(); }
            catch (Exception ignored) { }
        }
    }

    static boolean setPinned(Context context, String key, boolean pinned) {
        synchronized (LOCK) {
            JSONObject current = read(context, key);
            if (current == null) return false;
            try { current.put("pinned", pinned); return prefs(context).edit().putString(key, current.toString()).commit(); }
            catch (Exception ignored) { return false; }
        }
    }

    private static boolean idle(Context context) {
        for (JSONObject record : records(context)) if (active(record) || LIVE_TOKENS.containsKey(record.optString("token"))) return false;
        return true;
    }

    /** Empty terminal jobs are disposable records, not prepared gallery files. */
    static boolean failedEntry(JSONObject task) {
        if (task == null || task.optInt("items") > 0 || task.optInt("ready") > 0) return false;
        String status = task.optString("status");
        return FAILED.equals(status) || CANCELLED.equals(status) || PARTIAL.equals(status);
    }

    static boolean dismissFailed(Context context, String key) {
        synchronized (LOCK) {
            JSONObject current = read(context, key);
            if (!failedEntry(current) || LIVE_TOKENS.containsKey(current.optString("token"))) return false;
            // Do not remove gallery snapshots or shared previews. Other creators
            // can continue preparing while this failed record is dismissed.
            if (!prefs(context).edit().remove(key).commit()) return false;
            SmartCacheAutomation.suppress(context, key, true);
            GalleryIndexNotifications.update(context, null, records(context));
            return true;
        }
    }

    static int manageFailed(Context context, boolean retryJobs) {
        int changed = 0;
        for (JSONObject task : records(context)) {
            if (!failedEntry(task)) continue;
            if (retryJobs ? retry(context, task) : dismissFailed(context, task.optString("key"))) changed++;
        }
        return changed;
    }

    static boolean remove(Context context, String key) { return remove(context,key,true); }

    private static boolean remove(Context context, String key, boolean manual) {
        synchronized (LOCK) {
            JSONObject current = read(context, key);
            if (current == null || current.optBoolean("pinned") || !idle(context)) return false;
            if (!SmartCacheStorage.removeGallery(context, current.optString("session"))) return false;
            boolean removed = prefs(context).edit().remove(key).commit();
            if (removed) SmartCacheAutomation.suppress(context,key,manual);
            return removed;
        }
    }

    static void cleanupIfIdle(Context context) {
        if (!context.getSharedPreferences("smart_cache_settings", 0).getBoolean("automatic_cleanup", true)) return;
        synchronized (LOCK) {
            if (!idle(context) || !SmartCacheStorage.cleanupNeeded(context)) return;
            ArrayList<JSONObject> candidates = records(context);
            candidates.sort(Comparator.comparingLong(v -> v.optLong("lastAccess", v.optLong("created"))));
            for (JSONObject value : candidates) {
                if (!SmartCacheStorage.cleanupNeeded(context)) break;
                if (!value.optBoolean("pinned") && !SmartCacheStorage.recentlyUsed(value.optLong("lastAccess", value.optLong("created")), System.currentTimeMillis()))
                    remove(context, value.optString("key"), false);
            }
        }
    }

    static boolean refresh(Context context, JSONObject task) {
        return enqueueInternal(context, task.optString("key"), task.optString("session"),
                task.optString("title"), task.optString("query"), task.optString("profile"),
                task.optString("favorite"), list(task, "names"), list(task, "urls"),
                list(task, "images"), list(task, "aliases"), true, "", "");
    }

    static void openGallery(Activity activity, JSONObject task) {
        touch(activity, task.optString("key"));
        Intent intent = NativeFeedBrowserActivity.createCreatorGallery(activity,
                task.optString("title"), task.optString("query"), task.optString("profile"),
                task.optString("session"), task.optString("favorite"), list(task, "names"),
                list(task, "urls"), list(task, "images"));
        intent.putStringArrayListExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_ALIASES, list(task, "aliases"));
        activity.startActivity(intent);
    }

    static boolean refreshAutomatically(Context c, JSONObject task, String owner) {
        return enqueueInternal(c, task.optString("key"), task.optString("session"), task.optString("title"),
                task.optString("query"), task.optString("profile"), task.optString("favorite"), list(task,"names"),
                list(task,"urls"), list(task,"images"), list(task,"aliases"), true, SmartCacheAutomation.REFRESH, owner);
    }

    static boolean automationPaused(JSONObject task){
        return task!=null&&!active(task)&&"Automatic preparation disabled".equals(task.optString("detail"));
    }
    static boolean prepareAutomatically(Context c, CreatorGallerySpec spec, String owner) {
        JSONObject prior=read(c,spec.sessionKey);
        if(automationPaused(prior)&&owner.equals(prior.optString("automationOwner"))){
            return enqueueInternal(c,spec.sessionKey,prior.optString("session"),spec.item.title,spec.query,spec.profileHint,
                    spec.cacheKey,spec.seedNames,spec.seedUrls,spec.seedImages,spec.aliases,false,SmartCacheAutomation.FAVORITES,owner);
        }
        return prepareNew(c,spec.sessionKey,spec.item.title,spec.query,spec.profileHint,spec.cacheKey,
                spec.seedNames,spec.seedUrls,spec.seedImages,spec.aliases,SmartCacheAutomation.FAVORITES,owner);
    }

    static boolean prepareAutomatically(Context c, JSONObject v, String owner) {
        return prepareNew(c,v.optString("key"),v.optString("title"),v.optString("query"),v.optString("profile"),
                v.optString("favorite"),list(v,"names"),list(v,"urls"),list(v,"images"),list(v,"aliases"),SmartCacheAutomation.RECENT,owner);
    }

    /** Explicit batch preparation of a confirmed favorite. */
    static boolean prepareFavorite(Context context, CreatorGallerySpec spec) {
        if (spec == null || spec.query.isEmpty() || OnlyFapCreatorResults.unresolved(spec.item)) return false;
        JSONObject prior=read(context,spec.sessionKey);
        if(automationPaused(prior)&&SmartCacheAutomation.owner(context).equals(prior.optString("automationOwner")))
            return retry(context,prior);
        return prepareNew(context,spec.sessionKey,spec.item.title,spec.query,spec.profileHint,spec.cacheKey,
                spec.seedNames,spec.seedUrls,spec.seedImages,spec.aliases,"","");
    }

    private static boolean prepareNew(Context c,String key,String title,String query,String profile,String favorite,
            List<String> names,List<String> urls,List<String> images,List<String> aliases,String automation,String owner) {
        Context app=c.getApplicationContext();
        if(key.isEmpty()||query.isEmpty()||read(app,key)!=null||!SmartCacheAutomation.allowed(app,automation,owner))return false;
        String session = BunkrGallerySessionStore.pinLiveCreator(key);
        boolean created = session == null;
        if (created) {
            session = BunkrGallerySessionStore.createCreator(title, BunkrRepository.searchUrl(query), key);
            BunkrGallerySessionStore.pin(session);
        }
        try {
            if (!BunkrGallerySessionStore.persistForIndex(app, session)) return false;
            boolean queued = enqueueInternal(app, key, session, title, query, profile, favorite,
                    names, urls, images, aliases, false, automation, owner);
            if (!queued && created) SmartCacheStorage.removeGallery(app, session);
            return queued;
        } catch (Exception ignored) {
            return false;
        } finally {
            BunkrGallerySessionStore.unpin(session);
        }
    }

    static boolean retry(Context context, JSONObject task) {
        String session;
        boolean queued;
        synchronized (LOCK) {
            JSONObject current = read(context, task.optString("key"));
            if (current == null || !current.optString("token").equals(task.optString("token"))
                    || active(current) || LIVE_TOKENS.containsKey(current.optString("token"))) return false;
            session = current.optString("session");
            queued = enqueueInternal(context, current.optString("key"), session,
                    current.optString("title"), current.optString("query"), current.optString("profile"),
                    current.optString("favorite"), list(current, "names"), list(current, "urls"),
                    list(current, "images"), list(current, "aliases"), false, "", "");
        }
        if (queued) BunkrGallerySessionStore.enqueueIndexCheckpoint(context, session);
        return queued;
    }
}
