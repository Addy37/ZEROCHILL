package com.webapp.crazyshit;

import com.webapp.crazyshit.SmartCacheDiagnostics.Provider;
import com.webapp.crazyshit.SmartCacheDiagnostics.Stage;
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
    private static final java.util.Set<String> FOLLOWING_PAGES = new java.util.HashSet<>();
    private static final java.util.Set<String> PAUSING_TOKENS = new java.util.HashSet<>();
    private static volatile int runningWorkers;
    private static volatile long pauseGeneration;
    private static final long YIELD_MS = 3000;
    private static final long POLICY_RECHECK_MS = 30_000;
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
        if (ShitTokForegroundPlayback.isActive()) return true;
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
        if (ShitTokForegroundPlayback.shouldYield(SystemClock.elapsedRealtime())) return "Foreground video is preparing";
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

    static String diagnostics(Context context, JSONObject task) {
        String status = task.optString("status");
        boolean live = running(task);
        String phase = live ? (task.optBoolean("refreshPending") ? "Checking source pages" : status)
                : active(task) ? (paused(context) ? "Paused" : "Queued") : status;
        String source = task.optString("automation").isEmpty() ? "Manual preparation" : "Automatic preparation";
        StringBuilder result = new StringBuilder(source).append(" · ").append(phase);
        String detail = task.optString("detail");
        if (!detail.isEmpty()) result.append('\n').append(detail);
        long progress = task.optLong("lastProgressAt");
        if (progress > 0) result.append("\nLast progress ").append(formatTime(progress));
        int retries = task.optInt("retryCount");
        result.append("\nRetry count ").append(retries);
        long next = task.optLong("retryAt");
        long cooldown = sourceCooldown(context, task);
        if (cooldown > 0 && active(task)) next = Math.max(next, System.currentTimeMillis() + cooldown);
        if (task.optBoolean("retriesExhausted")) result.append(" · Try again to restart");
        else if (next > System.currentTimeMillis()) result.append("\nNext retry ").append(formatTime(next));
        return result.append(SmartCacheDiagnostics.summary(task)).toString();
    }

    private static String formatTime(long time) {
        return java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                .format(new java.util.Date(time));
    }

    private static JSONObject read(Context context, String key) {
        try {
            String value = prefs(context).getString(key, "");
            return value == null || value.isEmpty() ? null : new JSONObject(value);
        }
        catch (Exception ignored) { return null; }
    }

    static boolean active(JSONObject value) {
        if (value == null) return false;
        String status = value.optString("status");
        return GalleryIndexQueue.active(status);
    }

    static boolean fullyPrepared(JSONObject value) {
        if (value == null) return false;
        return value.optBoolean("indexComplete", COMPLETE.equals(value.optString("status")))
                && value.optBoolean("thumbnailsComplete", COMPLETE.equals(value.optString("status")));
    }

    static boolean owns(Context context, String key, String session) {
        JSONObject value = read(context, key);
        return active(value) && session != null && session.equals(value.optString("session"));
    }

    static String activeSession(Context context, String key) {
        JSONObject value = read(context, key);
        if (value == null || !(active(value) || value.optInt("items") > 0 || fullyPrepared(value))) return "";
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
        return enqueueInternal(context, key, session, title, query, profile, favoriteKey,
                names, urls, images, aliases, refresh ? SmartCacheBatch.Mode.CHECK : null, "", automation, account);
    }

    private static boolean enqueueInternal(Context context, String key, String session, String title,
            String query, String profile, String favoriteKey, List<String> names, List<String> urls,
            List<String> images, List<String> aliases, SmartCacheBatch.Mode mode, String batchId,
            String automation, String account) {
        if (key == null || key.isEmpty() || session == null || session.isEmpty()
                || query == null || query.isEmpty()) return false;
        Context app = context.getApplicationContext();
        synchronized (LOCK) {
            JSONObject previous = read(app, key);
            if (active(previous) || (previous != null && LIVE_TOKENS.containsKey(previous.optString("token")))
                    || !SmartCacheAutomation.allowed(app, automation, account)
                    || paused(app)
                    || SmartCacheBatch.cancelledId(app,batchId)) return false;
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
            try {
                boolean sameSession = previous != null && session.equals(previous.optString("session"));
                boolean indexed = sameSession && previous.optBoolean("indexComplete", fullyPrepared(previous)
                        || (previous.optBoolean("paginationFinished") && !previous.optBoolean("paginationIncomplete")));
                boolean prepared = sameSession && previous.optBoolean("thumbnailsComplete", fullyPrepared(previous));
                boolean resumeCheck = sameSession && previous.optBoolean("refreshPending") && mode == null;
                boolean verify = mode == SmartCacheBatch.Mode.VERIFY && sameSession;
                boolean refresh = !verify && (resumeCheck || (sameSession && mode != null));
                boolean sameSources = sameSession && sameSources(previous, title, query, profile, names, urls, aliases);
                boolean resumePreviews = sameSession && mode == null && !resumeCheck
                        && previous.optInt("thumbnailOffset") < previous.optInt("items")
                        && previous.optBoolean("previewCheckpoint")
                        && previous.optInt("ready") <= previous.optInt("thumbnailOffset");
                boolean continueIndex = resumePreviews && previous.optBoolean("paginationFinished")
                        && !previous.optBoolean("paginationIncomplete");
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
                        .put("lastProgressAt", sameSession ? previous.optLong("lastProgressAt") : 0)
                        .put("lastVerified", sameSession ? previous.optLong("lastVerified") : 0)
                        .put("lastUpdated", previous == null ? 0 : previous.optLong("lastUpdated"))
                        .put("lastSourceCheck", previous == null ? 0
                                : previous.optLong("lastSourceCheck", previous.optLong("lastUpdated")))
                        .put("landscapeOffset", sameSession ? previous.optInt("landscapeOffset") : 0)
                        .put("indexComplete", indexed).put("thumbnailsComplete", prepared)
                        .put("retryCount", sameSession && !automation.isEmpty() ? previous.optInt("retryCount") : 0)
                        .put("rescanMode", resumeCheck ? previous.optString("rescanMode", "CHECK") : mode == null ? "" : mode.name())
                        .put("batchId", batchId).put("refreshPending", refresh)
                        .put("refreshCursor", resumeCheck && sameSources ? previous.optString("refreshCursor") : "")
                        .put("incrementalCheck", refresh && (resumeCheck
                                ? sameSources && previous.optBoolean("incrementalCheck")
                                : mode == SmartCacheBatch.Mode.CHECK && indexed && sameSources))
                        .put("previewCheckpoint", resumePreviews)
                        .put("thumbnailOffset", resumePreviews ? previous.optInt("thumbnailOffset") : 0)
                        .put("paginationFinished", !refresh && (verify || indexed || continueIndex))
                        .put("paginationIncomplete", verify && !indexed)
                        .put("ready", resumePreviews || prepared ? previous.optInt("ready") : 0)
                        .put("total", sameSession ? previous.optInt("total") : 0)
                        .put("automation", automation).put("automationOwner", account)
                        .put("status", WAITING).put("items", current != null ? current.items.size()
                                : sameSession ? previous.optInt("items") : 0);
                if (sameSession && sameSources && previous.has(SmartCacheDiagnostics.FIELD))
                    value.put(SmartCacheDiagnostics.FIELD, previous.optJSONObject(SmartCacheDiagnostics.FIELD));
                if (previous != null) SmartCacheBatch.recordTerminal(app, previous);
                if (!prefs(app).edit().putString(key, value.toString()).commit()) return false;
                if (automation.isEmpty()) SmartCacheAutomation.allowAgain(app, key);
                notifyProgress(app, value);
                GalleryIndexScheduler.queueChanged(app);
                return true;
            } catch (Exception ignored) { return false; }
        }
    }

    private static boolean sameSources(JSONObject prior, String title, String query, String profile,
            List<String> names, List<String> urls, List<String> aliases) {
        return prior.optString("title").equals(title) && prior.optString("query").equals(query)
                && prior.optString("profile").equals(profile) && list(prior, "names").equals(names)
                && list(prior, "urls").equals(urls) && list(prior, "aliases").equals(aliases);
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
            if (paused(context)) blocker = "Preparation paused";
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
            // User-requested work takes the next available slot when automation is already queued.
            records.sort(Comparator.comparing(task -> !task.optString("automation").isEmpty()));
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
                } else if (!(detail = deferredReason(context, task, now)).isEmpty()) {
                    // Keep the task and its checkpoints dormant until the underlying condition changes.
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
                    SmartCacheDiagnostics.checkpoint(task, null);
                    edits.putString(task.optString("key"), task.toString());
                    changed = true;
                }
            }
            if (changed) {
                if (!edits.commit()) return Collections.emptyList();
                for (JSONObject task : records) SmartCacheBatch.recordTerminal(context, task);
                GalleryIndexNotifications.update(context, null, records);
            }
            return dispatch;
        }
    }

    static long nextDispatchDelay(Context context, long now) {
        long delay = Long.MAX_VALUE;
        for (JSONObject task : records(context)) {
            if (!active(task) || claimed(task)) continue;
            long deadline = Math.max(task.optLong("retryAt"), task.optLong("yieldUntil"));
            long timedDelay = Math.max(deadline - now, sourceCooldown(context, task));
            long candidate = timedDelay > 0 ? timedDelay
                    : deferredReason(context, task, now).isEmpty() ? 4_000 : POLICY_RECHECK_MS;
            delay = Math.min(delay, candidate);
        }
        return delay;
    }

    private static long sourceCooldown(Context context, JSONObject task) {
        return task.optBoolean("paginationFinished") && !task.optBoolean("refreshPending")
                ? 0 : SmartCacheAutomation.sourceCooldown(context, task.optString("profile"));
    }

    private static String deferredReason(Context context, JSONObject task, long now) {
        if (sourceCooldown(context, task) > 0) return "Waiting for provider cooldown";
        if (task.optLong("retryAt") > now) return task.optString("retryReason", "Waiting to retry preparation");
        String storage = task.optString("storageBlock");
        if (!storage.isEmpty() && SmartCacheStorage.stillBlocked(context, storage, task.optLong("limitAtBlock"),
                task.optLong("usedAtBlock"), task.optLong("freeAtBlock"))) return storage;
        if (task.optLong("yieldUntil") > now) return task.optString("detail");
        synchronized (LOCK) {
            if (needsSourcePages(task) && FOLLOWING_PAGES.contains(task.optString("key")))
                return "Gallery browsing in progress";
        }
        return "";
    }

    static void sharedProgress(Context context, String key, String session, int committedItems) {
        setSharedProgress(context, key, session, committedItems, false);
    }

    static void restoredProgress(Context context, String key, String session, int committedItems) {
        setSharedProgress(context, key, session, committedItems, true);
    }

    // Called by the snapshot IO worker after repairing a restored inventory.
    static void repairRestoredInventory(Context context, String key, String session) {
        for (int attempt = 0; attempt < 3; attempt++) {
            BunkrGallerySessionStore.Snapshot snapshot;
            String revision;
            synchronized (LOCK) {
                JSONObject task = read(context, key);
                if (task == null || !session.equals(task.optString("session"))) return;
                snapshot = BunkrGallerySessionStore.committedSnapshot(session);
                if (snapshot == null) return;
                revision = task.toString();
            }
            // A removed row might never have had a preview. Count surviving files,
            // not the number of removed records, without holding the queue lock.
            int total = 0, ready = 0;
            for (NativeContentItem item : snapshot.items) {
                if (!PreparedGalleryThumbnails.eligible(item)) continue;
                total++;
                if (PreparedGalleryThumbnails.cached(context, item) != null) ready++;
            }
            synchronized (LOCK) {
                JSONObject task = read(context, key);
                if (task == null || !session.equals(task.optString("session"))) return;
                if (!revision.equals(task.toString())) continue;
                synchronized (BunkrGallerySessionStore.class) {
                    BunkrGallerySessionStore.Snapshot latest = BunkrGallerySessionStore.committedSnapshot(session);
                    if (latest == null) return;
                    if (latest.currentPage != snapshot.currentPage || !latest.items.equals(snapshot.items)) continue;
                    try {
                        task.put("items", snapshot.items.size()).put("ready", ready).put("total", total)
                                .put("thumbnailOffset", 0);
                        if (task.optBoolean("thumbnailsComplete") && (total == 0 || ready != total))
                            task.put("thumbnailsComplete", false);
                        prefs(context).edit().putString(key, task.toString()).apply();
                    } catch (org.json.JSONException ignored) { }
                }
                if (active(task)) notifyProgress(context, task);
                return;
            }
        }
        // Foreground changes can exhaust the recount attempts. The previous
        // cursor still refers to the unrepaired order, so rescan previews from zero.
        synchronized (LOCK) {
            JSONObject task = read(context, key);
            if (task == null || !session.equals(task.optString("session"))) return;
            try {
                task.put("thumbnailOffset", 0).put("thumbnailsComplete", false);
                prefs(context).edit().putString(key, task.toString()).apply();
            } catch (org.json.JSONException ignored) { }
        }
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
                if (actual > previous) markProgress(task);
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
                    value.remove("yieldUntil");
                    value.remove("retryAt");
                    value.remove("storageBlock");
                }
                int committed = BunkrGallerySessionStore.committedItemCount(value.optString("session"));
                if (Math.max(committed, items) > value.optInt("items")) markProgress(value);
                value.put("status", status).put("items", Math.max(committed, items)).put("detail", detail);
                if (!SmartCacheNotificationState.running(status)) SmartCacheFeedback.resetEstimate(token);
                if (COMPLETE.equals(status)) {
                    long now = System.currentTimeMillis();
                    value.put("lastUpdated", now).put("lastVerified", now).put("retryCount", 0);
                    if (!"VERIFY".equals(value.optString("rescanMode"))) value.put("lastSourceCheck", now);
                    value.remove("retryAt");
                    value.remove("retriesExhausted");
                    value.remove("sourceUnavailable");
                } else if ((PARTIAL.equals(status) || FAILED.equals(status))
                        && !detail.equals("Automatic preparation disabled")) {
                    int attempts = value.optInt("retryCount") + (value.optBoolean("retriesExhausted") ? 0 : 1);
                    long providerDelay = value.optLong("providerRetryDelay");
                    value.put("retryCount", attempts)
                            .put("retriesExhausted", attempts >= SmartCacheAutomationPolicy.MAX_ATTEMPTS)
                            .put("retryAt", System.currentTimeMillis() + SmartCacheAutomationPolicy.retryDelay(
                                    attempts, java.util.concurrent.ThreadLocalRandom.current().nextLong(), providerDelay));
                    value.remove("providerRetryDelay");
                    if (value.optBoolean("retriesExhausted")) value.remove("retryAt");
                }
                SmartCacheDiagnostics.Failure diagnostic = SmartCacheFeedback.diagnostic(token);
                if ((PARTIAL.equals(status) || FAILED.equals(status)) && value.optInt("items") == 0
                        && !value.optBoolean("refreshPending") && value.optBoolean("paginationFinished")
                        && FapelloRepository.isModelUrl(value.optString("profile"))
                        && list(value, "urls").isEmpty()) {
                    BunkrGallerySessionStore.Snapshot snapshot =
                            BunkrGallerySessionStore.committedSnapshot(value.optString("session"));
                    String cursor = value.optString("refreshCursor");
                    if (cursor.isEmpty() && snapshot != null && snapshot.endReached) cursor = snapshot.cursor;
                    long missingAt = BunkrCreatorGalleryRepository.missingProfileTime(cursor);
                    if (missingAt > 0) {
                        diagnostic = new SmartCacheDiagnostics.Failure(Provider.FAPELLO, Stage.PAGE,
                                SmartCacheDiagnostics.Reason.NOT_FOUND, 404, missingAt);
                        if (BunkrCreatorGalleryRepository.onlyPermanentFailure(cursor)) {
                            value.put("retriesExhausted", true).remove("retryAt");
                            value.put("detail", "Creator profile returned HTTP 404. Try again manually.");
                        }
                    }
                }
                SmartCacheDiagnostics.checkpoint(value, diagnostic);
                if (PARTIAL.equals(status) || FAILED.equals(status))
                    GalleryDiagnostics.preparation(status,items,value.optInt("ready"),value.optInt("total"),
                            value.optBoolean("paginationIncomplete") || detail.contains("pagination"),
                            detail.contains("storage") || detail.contains("limit") || detail.contains("checkpoint"));
                if (!prefs(context).edit().putString(key, value.toString()).commit()) return false;
                if (!old.equals(status)) {
                    ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.CACHE, ZeroChillDiagnostics.Event.JOB_STATE, switch (status) { case WAITING -> 0; case RUNNING -> 1; case PREPARING -> 2; case COMPLETE -> 3; case PARTIAL -> 4; case FAILED -> 5; case STOPPING -> 6; case CANCELLED -> 7; default -> 8; });
                    ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.CACHE, ZeroChillDiagnostics.Event.JOB_ITEMS, items);
                }
                ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.CACHE, ZeroChillDiagnostics.Event.JOB_PREVIEWS, SmartCacheDiagnostics.Provider.UNKNOWN, value.optInt("ready"));
                ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.CACHE, ZeroChillDiagnostics.Event.JOB_TOTAL, SmartCacheDiagnostics.Provider.UNKNOWN, value.optInt("total"));
                if (SmartCacheDiagnostics.failed(value) && (!old.equals(status) || value.optBoolean("retriesExhausted")))
                    ZeroChillDiagnostics.cache(SmartCacheDiagnostics.persisted(value), value.optInt("retryCount"));
                SmartCacheBatch.recordTerminal(context, value);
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

    static boolean claimed(JSONObject task) {
        synchronized (LOCK) { return LIVE_TOKENS.containsKey(task.optString("token")); }
    }

    static boolean running(JSONObject task) {
        return SmartCacheNotificationState.running(task.optString("status")) && claimed(task);
    }

    private static boolean needsSourcePages(JSONObject task) {
        return task.optBoolean("refreshPending")
                || !task.optBoolean("paginationFinished", PREPARING.equals(task.optString("status")));
    }

    static boolean acquiringPages(JSONObject task) {
        return active(task) && needsSourcePages(task) && claimed(task);
    }

    static boolean tryFollowingPage(Context context, String key) {
        synchronized (LOCK) {
            return !acquiringPages(read(context, key)) && FOLLOWING_PAGES.add(key);
        }
    }

    static void releaseFollowingPage(Context context, String key) {
        boolean waiting;
        synchronized (LOCK) {
            FOLLOWING_PAGES.remove(key);
            JSONObject task = read(context, key);
            waiting = active(task) && needsSourcePages(task) && !claimed(task);
        }
        if (waiting) GalleryIndexScheduler.kick(context);
    }

    static void reconcileNotifications(Context context) {
        // Keep the snapshot and its enqueue ordered with terminal and cancellation writes.
        synchronized (LOCK) {
            GalleryIndexNotifications.update(context, null, records(context));
        }
    }

    static boolean paused(Context context) {
        return SmartCachePolicy.enabled(context, SmartCachePolicy.PAUSED);
    }

    static long pauseGeneration() { return pauseGeneration; }

    static boolean setPaused(Context context, boolean paused) {
        Context app = context.getApplicationContext();
        synchronized (LOCK) {
            SharedPreferences settings = app.getSharedPreferences("smart_cache_settings", 0);
            if (!settings.edit().putBoolean(SmartCachePolicy.PAUSED, paused).commit()) return false;
            if (paused) {
                pauseGeneration++;
                PAUSING_TOKENS.addAll(LIVE_TOKENS.keySet());
                SmartCacheFeedback.resetAllEstimates();
            }
        }
        reconcileNotifications(app);
        GalleryIndexScheduler.queueChanged(app);
        SmartCacheAutomation.schedule(app, false);
        if (!paused) {
            SmartCacheBatch.resumePending(app);
            SmartCacheAutomation.kick(app);
        }
        return true;
    }

    private static void markProgress(JSONObject task) throws org.json.JSONException {
        task.put("lastProgressAt", System.currentTimeMillis())
                .put("progressVersion", task.optLong("progressVersion") + 1);
        task.remove("unproductiveRuns");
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
                if (ready > value.optInt("ready") || count > value.optInt("items")
                        || offset > value.optInt("thumbnailOffset")) markProgress(value);
                value.put("status", status).put("items", count).put("ready", ready).put("total", total)
                        .put("detail", ready + " / " + total + " thumbnails").put("thumbnailOffset", offset)
                        .put("previewCheckpoint", true);
                SmartCacheDiagnostics.checkpoint(value, SmartCacheFeedback.diagnostic(token));
                if (!prefs(context).edit().putString(key, value.toString()).commit()) return false;
                notifyProgress(context, value);
                return !CANCELLED.equals(status);
            } catch (Exception ignored) { return false; }
        }
    }

    /** Global stop keeps the pause preference, without permanently excluding individual creators. */
    static boolean stopAll(Context context){
        Context app=context.getApplicationContext();
        // Commit the global pause before cancelling any jobs so process death
        // cannot restart automation with the old setting.
        if (!setPaused(app, true)) return false;
        // Batch owns its own lock; never acquire it while holding the gallery queue lock.
        SmartCacheBatch.cancel(app);
        synchronized(LOCK){
            for(JSONObject task:records(app))if(active(task))cancel(app,task,false);
        }
        GalleryIndexScheduler.queueChanged(app);
        reconcileNotifications(app);
        for(JSONObject task:records(app))if(active(task)&&!STOPPING.equals(task.optString("status")))return false;
        SmartCacheBatch.Snapshot batch=SmartCacheBatch.snapshot(app);
        return batch==null||batch.stopped||batch.pending+batch.running==0;
    }

    static void cancel(Context context, JSONObject task) {
        cancel(context, task, true);
    }

    static void cancelBatch(Context context, JSONObject task) {
        cancel(context, task, false);
    }

    private static void cancel(Context context, JSONObject task, boolean suppress) {
        synchronized (LOCK) {
            String key = task.optString("key");
            JSONObject value = read(context, key);
            if (!active(value) || !value.optString("token").equals(task.optString("token"))) return;
            try {
                if (suppress) SmartCacheAutomation.suppress(context, key, true);
                else value.put("batchCancelled", true)
                        .put("retryAt", System.currentTimeMillis() + SmartCacheAutomationPolicy.DAY);
                value.put("status", GalleryIndexQueue.cancelStatus(LIVE_TOKENS.containsKey(value.optString("token"))));
                if (!prefs(context).edit().putString(key, value.toString()).commit()) return;
                SmartCacheBatch.recordTerminal(context, value);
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
        return isStopped() || pauseRequested(context, token) || value == null || !token.equals(value.optString("token"))
                || STOPPING.equals(value.optString("status")) || CANCELLED.equals(value.optString("status"))
                || !automaticAllowed(context, value) || SmartCacheBatch.cancelled(context, value);
    }

    private static boolean pauseRequested(Context context, String token) {
        synchronized (LOCK) { return paused(context) || PAUSING_TOKENS.contains(token); }
    }

    // Other creators may hold all permits while their providers respond. A queued worker
    // must still notice pause, cancellation, foreground browsing and the end of its slice.
    static boolean awaitPageSlot(java.util.concurrent.Semaphore slots, long deadline,
            java.util.function.BooleanSupplier allowed) throws InterruptedException {
        while (allowed.getAsBoolean()) {
            long remaining = deadline - SystemClock.elapsedRealtime();
            if (remaining <= 0) break;
            if (slots.tryAcquire(Math.min(remaining, 1_000L), TimeUnit.MILLISECONDS)) return true;
        }
        return false;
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
            if (LIVE_TOKENS.containsKey(token)) return Result.success();
            if (SmartCacheBatch.cancelled(app, task)) {
                cancelBatch(app, task);
                return Result.success();
            }
            if(STOPPING.equals(task.optString("status"))){
                update(app,key,token,CANCELLED,task.optInt("items"),"Stopped");
                return Result.success();
            }
            String reason = deviceBlocker(app);
            if (reason.isEmpty() && SmartCacheStorage.belowDeviceReserve(app)) reason = "Waiting for free device storage";
            if (reason.isEmpty()) reason = deferredReason(app, task, System.currentTimeMillis());
            if (reason.isEmpty() && LIVE_TOKENS.size() >= creatorLimit(app)) reason = "Waiting for preparation slot";
            if(!reason.isEmpty()){
                if(!WAITING.equals(task.optString("status"))||!reason.equals(task.optString("detail")))
                    update(app,key,token,WAITING,task.optInt("items"),reason);
                GalleryIndexScheduler.kick(app);
                return Result.success();
            }
            lane = GalleryIndexNotifications.foregroundId(getId());
            while (LIVE_TOKENS.containsValue(lane)) lane = GalleryIndexNotifications.nextForegroundId(lane);
            LIVE_TOKENS.put(token, lane);
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.CACHE,
                    ZeroChillDiagnostics.Event.JOB_STARTED, getRunAttemptCount());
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
            if (snapshot == null) {
                synchronized (LOCK) {
                    task = read(app, key);
                    if (!active(task) || !token.equals(task.optString("token"))) return Result.success();
                    task.put("items", 0).put("ready", 0).put("total", 0).put("thumbnailOffset", 0)
                            .put("refreshPending", false).put("refreshCursor", "").put("paginationFinished", false)
                            .put("paginationIncomplete", false).put("indexComplete", false).put("thumbnailsComplete", false);
                    if (!prefs(app).edit().putString(key, task.toString()).commit()) return Result.success();
                    snapshot = BunkrGallerySessionStore.createMissingCreator(session, task.optString("title"),
                            BunkrRepository.searchUrl(task.optString("query")), key);
                }
            }
            Future<?> repair = BunkrGallerySessionStore.restoredInventoryRepair(session);
            if (repair != null) {
                // Repaired rows invalidate the saved offset. Join the IO recount
                // before the preview worker can copy that checkpoint into its batch.
                try {
                    repair.get(5, TimeUnit.SECONDS);
                } catch (java.util.concurrent.TimeoutException pending) {
                    return waitForPolicy(app, key, token, snapshot.items.size(), "Gallery inventory repair in progress");
                }
                task = read(app, key);
                if (!active(task) || !token.equals(task.optString("token"))) return Result.success();
                snapshot = BunkrGallerySessionStore.committedSnapshot(session);
            }
            if (!key.equals(snapshot.creatorQuery)) {
                update(app, key, token, FAILED, 0, "Gallery identity changed; reopen to retry");
                return Result.success();
            }
            count = BunkrGallerySessionStore.committedItemCount(session);
            long cooldown = sourceCooldown(app, task);
            if (cooldown > 0) return deferRetry(app, key, token, count, "Waiting for provider cooldown", cooldown, false);
            if (!pageAccess.tryAcquireBackground())
                return waitForPolicy(app, key, token, count, "Gallery browsing in progress");
            pageAccess.release();
            if (shouldStop(app, key, token)) return waitForPolicy(app, key, token, count, "Preparation interrupted");
            String phase=task.optBoolean("paginationFinished")&&!task.optBoolean("refreshPending")?PREPARING:RUNNING;
            String activity = task.optBoolean("refreshPending")
                    ? "DEEP".equals(task.optString("rescanMode")) ? "Deep rescan: checking source pages" : "Checking for new content"
                    : "VERIFY".equals(task.optString("rescanMode")) ? "Verifying and repairing local previews" : "";
            try {
                setForegroundAsync(GalleryIndexNotifications.foreground(app, lane)).get(10, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) { throw interrupted; }
            catch (Exception denied) {
                SmartCacheFeedback.diagnose(token, Provider.LOCAL, Stage.FOREGROUND, denied);
                return deferRetry(app, key, token, count, "Waiting for Android to allow background preparation", 0, true);
            }
            if (shouldStop(app, key, token)) return waitForPolicy(app, key, token, count, "Preparation interrupted");
            if (!update(app, key, token, phase, count, activity)) return Result.success();
            long progressBefore = task.optLong("progressVersion");
            BunkrCreatorGalleryRepository repository = new BunkrCreatorGalleryRepository();
            repository.observeFailures(token);
            long deadline = SystemClock.elapsedRealtime() + SLICE_MS;
            if (task.optBoolean("refreshPending")) {
                Result pending = reconcileSource(app, key, token, session, task, repository, pageAccess, deadline, progressBefore);
                if (pending != null) return pending;
                task = read(app, key);
                snapshot = BunkrGallerySessionStore.committedSnapshot(session);
            }
            boolean sourceIncomplete = !task.optBoolean("indexComplete")
                    && task.optString("rescanMode").isEmpty() && cursorIncomplete(snapshot);
            turbo = new TurboBatch(app, key, token, snapshot, task);
            if (task.optBoolean("paginationFinished")) {
                return prepareThumbnails(app, key, token, session, pageAccess, deadline, turbo,
                        task.optBoolean("paginationIncomplete") || sourceIncomplete, progressBefore);
            }
            if (!BunkrGallerySessionStore.persistForIndex(app, session)) {
                update(app, key, token, PARTIAL, count, "Index checkpoint could not be saved (size or storage limit)");
                return Result.success();
            }
            while (!shouldStop(app, key, token) && SystemClock.elapsedRealtime() < deadline) {
                blocked = blocked(app, token);
                if (!blocked.isEmpty()) return waitForPolicy(app, key, token, count, blocked);
                snapshot = BunkrGallerySessionStore.committedSnapshot(session);
                count = snapshot.items.size();
                if (!turbo.pump(snapshot, false)) return Result.success();
                if (count >= GalleryIndexQueue.MAX_ITEMS || snapshot.endReached) {
                    return prepareThumbnails(app, key, token, session, pageAccess, deadline, turbo,
                            GalleryIndexQueue.partial(count, sourceIncomplete || cursorIncomplete(snapshot)), progressBefore);
                }
                long pause = GalleryIndexQueue.pagePause(interactive(app), playback(app), thermal(app));
                if (pause > 0) Thread.sleep(pause);
                if (shouldStop(app, key, token)) break;
                blocked = blocked(app, token);
                if (!blocked.isEmpty()) return waitForPolicy(app, key, token, count, blocked);
                String priorCursor;
                BunkrCreatorGalleryRepository.Batch batch;
                try {
                    if (!awaitPageSlot(PAGE_SLOTS, deadline,
                            () -> !pageAccess.foregroundWaiting() && !shouldStop(app, key, token)))
                        return waitForPolicy(app, key, token, count, "Indexing will resume");
                    try {
                        if (shouldStop(app, key, token) || SystemClock.elapsedRealtime() >= deadline) break;
                        blocked = blocked(app, token);
                        if (!blocked.isEmpty()) return waitForPolicy(app, key, token, count, blocked);
                        if (!pageAccess.tryAcquireBackground())
                            return waitForPolicy(app, key, token, count, "Gallery browsing in progress");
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
                    if (SmartCacheFeedback.diagnostic(token) == null)
                        SmartCacheFeedback.diagnose(token, SmartCacheDiagnostics.provider(task.optString("profile")),
                                Stage.PAGE, sourceError);
                    SmartCacheAdaptive.sample(false,0);
                    // Preserve the known gallery and prepare its missing previews even if
                    // the next source page cannot be reached. Manual retry can resume it.
                    if (shouldStop(app, key, token)) {
                        return waitForPolicy(app,key,token,count,"Preparation interrupted");
                    }
                    long providerDelay = BunkrCreatorGalleryRepository.rateLimitDelay(sourceError);
                    if (providerDelay > 0) {
                        SmartCacheAutomation.deferSource(app, task.optString("profile"), providerDelay);
                        return sourceFailed(app, key, token, count, providerDelay);
                    }
                    return sourceFailed(app, key, token, count, 0);
                }
                snapshot = BunkrGallerySessionStore.committedSnapshot(session);
                if (snapshot == null || !BunkrGallerySessionStore.persistForIndex(app, session)) {
                    update(app, key, token, PARTIAL, count, "Index checkpoint could not be saved (size or storage limit)");
                    return Result.success();
                }
                int nextCount = snapshot.items.size();
                boolean stalled = recordPage(app, key, token, count, nextCount, priorCursor, snapshot.cursor, false);
                sourceIncomplete |= batch.indexIncomplete;
                count = nextCount;
                blocked = blocked(app, token);
                if (!blocked.isEmpty() || shouldStop(app, key, token))
                    return waitForPolicy(app, key, token, count, blocked.isEmpty() ? "Preparation interrupted" : blocked);
                if (!turbo.pump(snapshot, false)) return Result.success();
                // A failed supplementary provider must not halt remaining creator pages.
                // The repository records exhausted source failures separately from its end cursor.
                if (stalled || count >= GalleryIndexQueue.MAX_ITEMS) {
                    if (stalled) {
                        noteStall(app, key, token);
                    }
                    return prepareThumbnails(app, key, token, session, pageAccess, deadline, turbo, true, progressBefore);
                }

            }
            return yieldSlice(app, key, token, count, progressBefore, "Indexing will resume");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return waitForPolicy(app, key, token, count, "Waiting to resume preparation");
        } catch (Exception error) {
            SmartCacheFeedback.diagnose(token, Provider.UNKNOWN, Stage.PREPARATION, error);
            return deferRetry(app, key, token, count, "Preparation interrupted by an error", 0, true);
        } finally {
            if (turbo != null) turbo.close();
            BunkrGallerySessionStore.unpin(session);
            synchronized(LOCK){
                LIVE_TOKENS.remove(token);
                ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.CACHE,
                        ZeroChillDiagnostics.Event.JOB_RELEASED, LIVE_TOKENS.size());
                PAUSING_TOKENS.remove(token);
                SmartCacheFeedback.end(token);
                runningWorkers = LIVE_TOKENS.size();
                JSONObject current=read(app,key);
                if(current!=null&&token.equals(current.optString("token"))&&STOPPING.equals(current.optString("status")))
                    update(app,key,token,CANCELLED,current.optInt("items"),"Stopped");
                // Admission is released only after the pinned session and preview window are closed.
            }
            GalleryIndexScheduler.kick(app);
            reconcileNotifications(app);
            cleanupIfIdle(app);
            SmartCacheAutomation.kick(app);
        }
    }

    /** Resume a provider sweep without replacing the live gallery or its paging cursor. */
    private Result reconcileSource(Context app, String key, String token, String session, JSONObject task,
            BunkrCreatorGalleryRepository repository, BunkrGallerySessionStore.PageAccess access,
            long deadline, long progressBefore) throws Exception {
        String cursor = task.optString("refreshCursor");
        int count = BunkrGallerySessionStore.committedItemCount(session);
        boolean deep = "DEEP".equals(task.optString("rescanMode"));
        java.util.Set<String> knownMedia = new java.util.HashSet<>();
        if (task.optBoolean("incrementalCheck")) {
            for (NativeContentItem item : BunkrGallerySessionStore.committedSnapshot(session).items)
                knownMedia.add(item.url);
        }
        int pages = 0;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (pages == 12) {
                // A completed page window used to tear down foreground ownership even with
                // nobody waiting. Keep the same rest interval, without holding a page permit.
                JSONObject current = read(app, key);
                if (!canRestInPlace(app, current, progressBefore, deadline - SystemClock.elapsedRealtime()))
                    break;
                progressBefore = current.optLong("progressVersion");
                Thread.sleep(YIELD_MS);
                if (shouldStop(app, key, token) || SystemClock.elapsedRealtime() >= deadline) {
                    return waitForPolicy(app, key, token, count, "Source check will resume");
                }
                long cooldown = sourceCooldown(app, current);
                if (cooldown > 0) return deferRetry(app, key, token, count, "Waiting for provider cooldown", cooldown, false);
                if (SmartCacheStorage.belowDeviceReserve(app))
                    return waitForPolicy(app, key, token, count, "Waiting for free device storage");
                pages = 0;
            }
            if (shouldStop(app, key, token)) return waitForPolicy(app, key, token, count, "Source check interrupted");
            String blocker = blocked(app, token);
            if (!blocker.isEmpty()) return waitForPolicy(app, key, token, count, blocker);
            long pause = GalleryIndexQueue.pagePause(interactive(app), playback(app), thermal(app));
            if (pause > 0) Thread.sleep(pause);
            java.util.function.BooleanSupplier allowed = () -> !access.foregroundWaiting()
                    && !shouldStop(app, key, token) && blocked(app, token).isEmpty();
            BunkrCreatorGalleryRepository.ReconcileBatch batch;
            boolean capped;
            if (!awaitPageSlot(PAGE_SLOTS, deadline, allowed))
                return waitForPolicy(app, key, token, count, "Source check will resume");
            try {
                if (SystemClock.elapsedRealtime() >= deadline)
                    return waitForPolicy(app, key, token, count, "Source check will resume");
                if (!access.tryAcquireBackground())
                    return waitForPolicy(app, key, token, count, "Gallery browsing in progress");
                try {
                    if (!allowed.getAsBoolean()) return waitForPolicy(app, key, token, count, "Source check will resume");
                    try {
                        long started = SystemClock.elapsedRealtime();
                        batch = repository.fetchReconcilePage(app, task.optString("query"), task.optString("profile"),
                                task.optString("title"), list(task, "names"), list(task, "urls"), list(task, "images"),
                                list(task, "aliases"), cursor, deep, allowed, knownMedia);
                        SmartCacheAdaptive.sample(!batch.indexIncomplete, SystemClock.elapsedRealtime() - started);
                    } catch (java.io.IOException sourceError) {
                        if (!allowed.getAsBoolean()) return waitForPolicy(app, key, token, count, "Source check will resume");
                        SmartCacheFeedback.failure(token, sourceError);
                        if (SmartCacheFeedback.diagnostic(token) == null)
                            SmartCacheFeedback.diagnose(token, SmartCacheDiagnostics.provider(task.optString("profile")),
                                    Stage.PAGE, sourceError);
                        SmartCacheAdaptive.sample(false, 0);
                        return sourceFailed(app, key, token, count, 0);
                    }
                    if (!allowed.getAsBoolean() && !batch.endReached && cursor.equals(batch.cursor) && batch.items.isEmpty())
                        return waitForPolicy(app, key, token, count, "Source check will resume");
                    int previousCount = count;
                    BunkrGallerySessionStore.Reconciliation merge = BunkrGallerySessionStore.reconcileItems(
                            session, batch.items, GalleryIndexQueue.MAX_ITEMS);
                    capped = merge.capped;
                    count = BunkrGallerySessionStore.committedItemCount(session);
                    if (merge.dirty) {
                        if (!BunkrGallerySessionStore.persistForIndex(app, session)) {
                            update(app, key, token, PARTIAL, count, "Index checkpoint could not be saved (size or storage limit)");
                            return Result.success();
                        }
                        BunkrGallerySessionStore.reconciliationSaved(session);
                    }
                    if (batch.retryAfterMs > 0 && !batch.endReached && cursor.equals(batch.cursor)) {
                        SmartCacheAutomation.deferSource(app, task.optString("profile"), batch.retryAfterMs);
                        return sourceFailed(app, key, token, count, batch.retryAfterMs);
                    }
                    synchronized (LOCK) {
                        JSONObject current = read(app, key);
                        if (current == null || !token.equals(current.optString("token"))) return Result.success();
                        boolean stalled = batch.retryAfterMs <= 0 && !batch.endReached && SmartCacheStall.recordPage(
                                current, previousCount, count, cursor, batch.cursor, true);
                        if (merge.dirty || batch.endReached || (!stalled && !cursor.equals(batch.cursor)))
                            markProgress(current);
                        if (stalled) {
                            current.put("stalled", true).put("retriesExhausted", true);
                            prefs(app).edit().putString(key, current.toString()).apply();
                            update(app, key, token, count > 0 ? PARTIAL : FAILED, count,
                                    "Source pagination stopped progressing. Try again from Smart Cache.");
                            return Result.success();
                        }
                        current.put("refreshCursor", batch.cursor).put("items", count)
                                .put("newItems", current.optInt("newItems") + merge.added)
                                .put("refreshPending", !batch.endReached && !capped)
                                .put("paginationFinished", batch.endReached || capped)
                                .put("paginationIncomplete", capped || batch.indexIncomplete);
                        if (batch.endReached || capped) {
                            current.put("indexComplete", !capped && !batch.indexIncomplete);
                            if (!capped && !batch.indexIncomplete) current.put("lastSourceCheck", System.currentTimeMillis());
                        }
                        if (capped || batch.limitReached) current.put("coverageLimited", true);
                        if (merge.added > 0) current.put("thumbnailsComplete", false);
                        if (!prefs(app).edit().putString(key, current.toString()).commit()) return Result.success();
                        if (count != previousCount || batch.endReached || capped) notifyProgress(app, current);
                        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.CACHE,
                                ZeroChillDiagnostics.Event.JOB_RESCAN_PAGE, Provider.UNKNOWN, merge.added);
                    }
                } finally {
                    access.release();
                }
            } finally {
                PAGE_SLOTS.release();
            }
            if (batch.retryAfterMs > 0 && !batch.endReached && !capped) {
                SmartCacheAutomation.deferSource(app, task.optString("profile"), batch.retryAfterMs);
                return sourceFailed(app, key, token, count, batch.retryAfterMs);
            }
            if (!batch.sourceUnavailable) SmartCacheFeedback.success(token);
            if (batch.endReached || capped) return null;
            cursor = batch.cursor;
            pages++;
        }
        return yieldSlice(app, key, token, count, progressBefore, "Source check will resume");
    }

    static boolean canRestInPlace(Context app, JSONObject current, long previous, long remainingMs) {
        if (remainingMs <= YIELD_MS || current == null || !running(current) || current.optLong("progressVersion") == previous
                || paused(app) || sourceCooldown(app, current) > 0) return false;
        long now = System.currentTimeMillis();
        for (JSONObject other : records(app)) {
            if (active(other) && !claimed(other) && deferredReason(app, other, now).isEmpty()) return false;
        }
        return true;
    }

    private boolean recordPage(Context app, String key, String token, int oldCount, int count,
            String oldCursor, String cursor, boolean sweep) throws org.json.JSONException {
        synchronized (LOCK) {
            JSONObject current = read(app, key);
            if (current == null || !token.equals(current.optString("token"))) return true;
            boolean stalled = SmartCacheStall.recordPage(current, oldCount, count, oldCursor, cursor, sweep);
            if (count > oldCount || (!stalled && !java.util.Objects.equals(oldCursor, cursor)))
                markProgress(current);
            SmartCacheDiagnostics.checkpoint(current, SmartCacheFeedback.diagnostic(token));
            return !prefs(app).edit().putString(key, current.toString()).commit() || stalled;
        }
    }

    private void noteStall(Context app, String key, String token) throws org.json.JSONException {
        synchronized (LOCK) {
            JSONObject current = read(app, key);
            if (current == null || !token.equals(current.optString("token"))) return;
            current.put("stalled", true).put("retriesExhausted", true);
            prefs(app).edit().putString(key, current.toString()).apply();
        }
    }

    private Result yieldSlice(Context app, String key, String token, int count, long progressBefore, String reason)
            throws org.json.JSONException {
        if (shouldStop(app, key, token)) return waitForPolicy(app, key, token, count, "Preparation interrupted");
        String blocker = blocked(app, token);
        if (!blocker.isEmpty()) return waitForPolicy(app, key, token, count, blocker);
        synchronized (LOCK) {
            JSONObject current = read(app, key);
            if (current == null || !token.equals(current.optString("token"))) return Result.success();
            if (current.optLong("progressVersion") == progressBefore) {
                if (SmartCacheStall.recordUnproductiveRun(current)) {
                    current.put("stalled", true).put("retriesExhausted", true);
                    prefs(app).edit().putString(key, current.toString()).apply();
                    update(app, key, token, count > 0 ? PARTIAL : FAILED, count,
                            "Preparation stopped making progress. Try again from Smart Cache.");
                    return Result.success();
                }
                prefs(app).edit().putString(key, current.toString()).commit();
                return deferRetry(app, key, token, count, "Waiting to retry after no progress", 0, false);
            }
            return waitForPolicy(app, key, token, count, reason);
        }
    }

    private Result sourceFailed(Context app, String key, String token, int count, long retryAfter) {
        return deferRetry(app, key, token, count, retryAfter > 0
                ? "Waiting for provider cooldown" : "Source temporarily unavailable", retryAfter, true);
    }

    private Result deferRetry(Context app, String key, String token, int count, String reason,
            long providerDelay, boolean countFailure) {
        if (shouldStop(app, key, token)) return waitForPolicy(app, key, token, count, "Preparation interrupted");
        synchronized (LOCK) {
            JSONObject current = read(app, key);
            if (current == null || !token.equals(current.optString("token"))) return Result.success();
            try {
                int attempts = current.optInt("retryCount") + (countFailure ? 1 : 0);
                current.put("retryCount", attempts);
                if (!SmartCacheStall.canRetry(attempts)) {
                    current.put("retriesExhausted", true);
                    prefs(app).edit().putString(key, current.toString()).apply();
                    update(app, key, token, count > 0 ? PARTIAL : FAILED, count,
                            reason + ". Retry limit reached. Try again from Smart Cache.");
                } else {
                    long delay = SmartCacheAutomationPolicy.retryDelay(attempts, 0, providerDelay);
                    String waiting = reason.startsWith("Waiting") ? reason : reason + " · Waiting to retry";
                    current.put("retryAt", System.currentTimeMillis() + delay).put("retryReason", waiting);
                    prefs(app).edit().putString(key, current.toString()).apply();
                    update(app, key, token, WAITING, count, waiting);
                }
            } catch (org.json.JSONException ignored) { }
        }
        return Result.success();
    }

    private static final class TurboBatch {
        final Context app;
        final String key, token;
        final boolean incrementalCheck;
        // Completed requests may return out of order; keep the durable cursor contiguous.
        final java.util.LinkedHashMap<Integer,Future<Boolean>> pending=new java.util.LinkedHashMap<>();
        final java.util.HashMap<Integer, Boolean> finishedOffsets = new java.util.HashMap<>();
        int offset, next, ready, total, measured, candidates;
        boolean cacheFull, checkpointPhase;
        int firstUnprocessed = Integer.MAX_VALUE;
        long checkpointTime, previewCooldown;
        boolean previewRateLimited;
        String storageReason = "";

        TurboBatch(Context app, String key, String token, BunkrGallerySessionStore.Snapshot snapshot, JSONObject task) {
            this.app = app; this.key = key; this.token = token;
            String mode = task.optString("rescanMode");
            incrementalCheck = "CHECK".equals(mode) || (mode.isEmpty() && task.optBoolean("indexComplete"));
            offset = next = Math.max(0, Math.min(task.optInt("thumbnailOffset"), snapshot.items.size()));
            if (task.optBoolean("previewCheckpoint") && offset == task.optInt("thumbnailOffset")) {
                ready = Math.min(offset, task.optInt("ready"));
            } else {
                for (int i = 0; i < offset; i++)
                    if (PreparedGalleryThumbnails.cached(app, snapshot.items.get(i)) != null) ready++;
            }
        }

        boolean pump(BunkrGallerySessionStore.Snapshot snapshot, boolean finished) throws InterruptedException {
            return pump(snapshot, finished, true);
        }

        boolean pump(BunkrGallerySessionStore.Snapshot snapshot, boolean finished, boolean admit) throws InterruptedException {
            for (; measured < snapshot.items.size(); measured++) {
                NativeContentItem item = snapshot.items.get(measured);
                if (PreparedGalleryThumbnails.eligible(item)) {
                    total++;
                    if (PreparedGalleryThumbnails.canPrepare(item)) candidates++;
                }
            }
            java.util.Iterator<java.util.Map.Entry<Integer,Future<Boolean>>> iterator=pending.entrySet().iterator();
            while(iterator.hasNext()){
                java.util.Map.Entry<Integer,Future<Boolean>> entry=iterator.next();
                Future<Boolean> future=entry.getValue();
                if(!future.isDone())continue;
                boolean prepared = false;
                try { prepared = future.get(); }
                catch(ExecutionException error){
                    if(error.getCause() instanceof PreparedGalleryThumbnails.CacheFull){
                        SmartCacheFeedback.diagnose(token, Provider.LOCAL, Stage.STORAGE, error.getCause());
                        cacheFull = true;
                        storageReason = error.getCause().getMessage();
                        firstUnprocessed = Math.min(firstUnprocessed, entry.getKey());
                    }
                    if (error.getCause() instanceof PreparedGalleryThumbnails.ProviderCooldown) {
                        PreparedGalleryThumbnails.ProviderCooldown cooldown =
                                (PreparedGalleryThumbnails.ProviderCooldown) error.getCause();
                        previewCooldown = Math.max(previewCooldown, cooldown.delayMs);
                        previewRateLimited |= cooldown.requestFailed;
                        firstUnprocessed = Math.min(firstUnprocessed, entry.getKey());
                    }
                    if (error.getCause() instanceof InterruptedException) {
                        firstUnprocessed = Math.min(firstUnprocessed, entry.getKey());
                    }
                } catch(CancellationException ignored) {
                    firstUnprocessed = Math.min(firstUnprocessed, entry.getKey());
                }
                finishedOffsets.put(entry.getKey(), prepared);
                iterator.remove();
            }
            advance();
            int slots = !admit || firstUnprocessed != Integer.MAX_VALUE
                    || pauseRequested(app, token) || !blocked(app, token).isEmpty() ? 0 : previewSlots(app);
            int window=Math.max(4,slots*2);
            int inspected = 0;
            while(pending.size()<slots&&next<snapshot.items.size()&&next-offset<window&&inspected++<64){
                int index=next++;
                NativeContentItem item=snapshot.items.get(index);
                boolean eligible=PreparedGalleryThumbnails.eligible(item);
                boolean cached = eligible && (incrementalCheck ? PreparedGalleryThumbnails.present(app, item)
                        : PreparedGalleryThumbnails.verified(app, item) != null);
                if(!eligible||cached){
                    finishedOffsets.put(index, cached);
                    advance();
                }else pending.put(index,PREVIEW_IO.submit(()->{
                    if (pauseRequested(app, token) || !blocked(app, token).isEmpty())
                        throw new InterruptedException();
                    long started=SystemClock.elapsedRealtime();
                    boolean result = PreparedGalleryThumbnails.prepare(app, item, error -> {
                        SmartCacheFeedback.failure(token, error);
                        Provider provider = SmartCacheDiagnostics.provider(PreparedGalleryThumbnails.artwork(item));
                        if (provider == Provider.UNKNOWN) provider = SmartCacheDiagnostics.provider(item.url);
                        SmartCacheFeedback.diagnose(token, provider, Stage.THUMBNAIL, error);
                    });
                    // A missing or unsupported preview is not a device-wide capacity failure.
                    if(result){
                        SmartCacheAdaptive.sample(true,SystemClock.elapsedRealtime()-started);
                        SmartCacheFeedback.success(token);
                    }
                    return result;
                }));
            }
            long now = SystemClock.elapsedRealtime();
            if (admit && !cacheFull && finished == checkpointPhase && offset < snapshot.items.size()
                    && now - checkpointTime < 1200) return true;
            checkpointPhase = finished;
            checkpointTime = now;
            return thumbnails(app, key, token, snapshot.items.size(), ready, total, finished, offset);
        }

        private void advance() {
            for (Boolean prepared; offset < firstUnprocessed
                    && (prepared = finishedOffsets.remove(offset)) != null; offset++) {
                if (prepared) ready++;
            }
        }

        void close() {
            for(Future<Boolean> future:pending.values())future.cancel(true);
            pending.clear();finishedOffsets.clear();
        }
    }

    private Result waitForPolicy(Context app, String key, String token, int count, String reason) {
        JSONObject current = read(app, key);
        if (current == null || !token.equals(current.optString("token"))) return Result.success();
        if (SmartCacheBatch.cancelled(app, current)) {
            cancelBatch(app, current);
            update(app, key, token, CANCELLED, count, "Stopped");
            return Result.success();
        }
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
                if (paused(app)) reason = "Preparation paused";
                if (reason.startsWith("Waiting for") || "Preparation paused".equals(reason)) task.remove("yieldUntil");
                else task.put("yieldUntil", System.currentTimeMillis()
                        + ("Gallery browsing in progress".equals(reason) ? POLICY_RECHECK_MS : YIELD_MS));
                prefs(app).edit().putString(key, task.toString()).apply();
            } catch (org.json.JSONException ignored) { }
            update(app, key, token, WAITING, count, reason);
        }
        return Result.success();
    }

    private Result prepareThumbnails(Context app, String key, String token, String session,
            BunkrGallerySessionStore.PageAccess pageAccess, long deadline, TurboBatch turbo,
            boolean incomplete, long progressBefore) throws Exception {
        BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.committedSnapshot(session);
        int count = snapshot.items.size();
        if (!BunkrGallerySessionStore.persistForIndex(app, session)) {
            update(app, key, token, PARTIAL, count, "Index checkpoint could not be saved (size or storage limit)");
            return Result.success();
        }
        synchronized (LOCK) {
            JSONObject current = read(app, key);
            if (current == null || !token.equals(current.optString("token"))) return Result.success();
            try {
                incomplete |= GalleryIndexQueue.partial(count, !current.optBoolean("indexComplete")
                        && current.optString("rescanMode").isEmpty() && cursorIncomplete(snapshot));
                if (!incomplete && !"VERIFY".equals(current.optString("rescanMode"))
                        && (!current.optBoolean("paginationFinished") || current.optLong("lastSourceCheck") == 0))
                    current.put("lastSourceCheck", System.currentTimeMillis());
                current.put("paginationFinished", true).put("paginationIncomplete", incomplete)
                        .put("indexComplete", !incomplete);
                if (!prefs(app).edit().putString(key, current.toString()).commit()) return Result.success();
            } catch (Exception error) { return Result.success(); }
        }
        do {
            if (shouldStop(app, key, token) || SystemClock.elapsedRealtime() >= deadline) {
                turbo.pump(snapshot, true, false);
                return yieldSlice(app, key, token, count, progressBefore, "Thumbnail preparation will resume");
            }
            String blocked = blocked(app, token);
            if (!blocked.isEmpty()) {
                turbo.pump(snapshot, true, false);
                return waitForPolicy(app, key, token, count, blocked);
            }
            if (!turbo.pump(snapshot, true)) return Result.success();
            if (turbo.previewCooldown > 0)
                return deferRetry(app, key, token, count, "Waiting for preview provider cooldown",
                        turbo.previewCooldown, turbo.previewRateLimited);
            if (!turbo.cacheFull && turbo.firstUnprocessed != Integer.MAX_VALUE)
                return waitForPolicy(app, key, token, count, "Waiting to resume preparation");
            if (turbo.offset < count && !turbo.cacheFull && !turbo.pending.isEmpty()) Thread.sleep(200);
        } while (!turbo.cacheFull && turbo.offset < count);
        int total = turbo.total;
        int ready = turbo.ready;
        if (!thumbnails(app, key, token, count, ready, total, true, turbo.offset)) return Result.success();
        if (turbo.cacheFull) {
            synchronized (LOCK) {
                JSONObject current = read(app, key);
                if (current == null || !token.equals(current.optString("token"))) return Result.success();
                current.put("storageBlock", turbo.storageReason)
                        .put("limitAtBlock", SmartCacheStorage.limit(app))
                        .put("usedAtBlock", SmartCacheStorage.used(app))
                        .put("freeAtBlock", app.getNoBackupFilesDir().getUsableSpace());
                prefs(app).edit().putString(key, current.toString()).apply();
            }
            return waitForPolicy(app, key, token, count, turbo.storageReason);
        }
        JSONObject operation = read(app, key);
        if (ready > 0 && !turbo.cacheFull && operation != null
                && (!"CHECK".equals(operation.optString("rescanMode")) || operation.optInt("newItems") > 0))
            prepareLandscapeArtwork(app, key, token, pageAccess, snapshot.items, deadline);
        if (shouldStop(app, key, token)) return waitForPolicy(app, key, token, count, "Preparation interrupted");
        if (!pageAccess.tryAcquireBackground()) {
            return waitForPolicy(app, key, token, count, "Gallery browsing in progress");
        }
        try {
            BunkrGallerySessionStore.Snapshot latest = BunkrGallerySessionStore.committedSnapshot(session);
            if (latest.currentPage != snapshot.currentPage || latest.items.size() != count) {
                return waitForPolicy(app, key, token, latest.items.size(), "Preparing added gallery items");
            }
            boolean complete = !incomplete && ready == total && total > 0 && !turbo.cacheFull;
            synchronized (LOCK) {
                JSONObject current = read(app, key);
                if (current == null || !token.equals(current.optString("token"))) return Result.success();
                current.put("thumbnailsComplete", ready == total && total > 0 && !turbo.cacheFull);
                boolean unsupported = !incomplete && ready == 0 && total > 0 && turbo.candidates == 0;
                current.put("unsupported", unsupported);
                prefs(app).edit().putString(key, current.toString()).apply();
                update(app, key, token, complete ? COMPLETE : PARTIAL, count,
                    ready + " / " + total + " thumbnails"
                            + (ready < total ? " · " + (total - ready) + " previews missing" : "")
                            + (unsupported ? " · This source provides no supported preview artwork" : "")
                            + (current.optBoolean("stalled") ? " · Source pagination stalled. Try again."
                                    : incomplete ? " · Source pagination incomplete" : ""));
            }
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
                && fullyPrepared(value);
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
            SmartCacheBatch.recordTerminal(context, current);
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
            if (current == null || current.optBoolean("pinned")
                    || (manual ? !idle(context) : active(current) || !LIVE_TOKENS.isEmpty())
                    || BunkrGallerySessionStore.isPinned(current.optString("session"))) return false;
            if (!SmartCacheStorage.removeGallery(context, current.optString("session"))) return false;
            SmartCacheBatch.recordTerminal(context, current);
            boolean removed = prefs(context).edit().remove(key).commit();
            if (removed) SmartCacheAutomation.suppress(context,key,manual);
            return removed;
        }
    }

    static void cleanupIfIdle(Context context) {
        if (paused(context) || !context.getSharedPreferences("smart_cache_settings", 0)
                .getBoolean("automatic_cleanup", true)) return;
        synchronized (LOCK) {
            if (!LIVE_TOKENS.isEmpty() || !SmartCacheStorage.cleanupNeeded(context)) return;
            ArrayList<JSONObject> candidates = records(context);
            java.util.HashSet<String> favoriteKeys = new java.util.HashSet<>();
            for (CreatorCatalog.FavoriteGroup group : CreatorCatalog.favoriteGroups(context)) {
                CreatorGallerySpec spec = CreatorGallerySpec.from(group);
                favoriteKeys.add(resolvedKey(spec.sessionKey, spec.profileHint, spec.cacheKey, spec.seedUrls, candidates));
                favoriteKeys.addAll(spec.memberSessionKeys);
            }
            candidates.sort(Comparator.<JSONObject, Boolean>comparing(v -> favoriteKeys.contains(v.optString("key")))
                    .thenComparingLong(v -> v.optLong("lastAccess", v.optLong("created"))));
            for (JSONObject value : candidates) {
                if (!SmartCacheStorage.cleanupNeeded(context)) break;
                if (!value.optBoolean("pinned") && !SmartCacheStorage.recentlyUsed(value.optLong("lastAccess", value.optLong("created")), System.currentTimeMillis()))
                    remove(context, value.optString("key"), false);
            }
        }
    }

    static boolean refresh(Context context, JSONObject task) {
        return rescan(context, task, SmartCacheBatch.Mode.CHECK, "");
    }

    static boolean rescan(Context context, JSONObject task, SmartCacheBatch.Mode mode, String batchId) {
        return enqueueInternal(context, task.optString("key"), task.optString("session"),
                task.optString("title"), task.optString("query"), task.optString("profile"),
                task.optString("favorite"), list(task, "names"), list(task, "urls"),
                list(task, "images"), list(task, "aliases"), mode, batchId, "", "");
    }

    static boolean rescan(Context context, CreatorGallerySpec spec, SmartCacheBatch.Mode mode, String batchId) {
        String key = resolvedKey(context, spec);
        JSONObject prior = read(context, key);
        if (prior != null) return enqueueInternal(context, key, prior.optString("session"), spec.item.title,
                spec.query, spec.profileHint, spec.cacheKey, spec.seedNames, spec.seedUrls, spec.seedImages,
                spec.aliases, mode, batchId, "", "");
        if (OnlyFapCreatorResults.unresolved(spec.item)
                || !SmartCacheAutomation.eligible(spec.profileHint, spec.seedUrls)) return false;
        return prepareNew(context, key, spec.item.title, spec.query, spec.profileHint, spec.cacheKey,
                spec.seedNames, spec.seedUrls, spec.seedImages, spec.aliases, "", "", mode, batchId);
    }

    static String resolvedKey(Context context, CreatorGallerySpec spec) {
        return resolvedKey(context, spec.sessionKey, spec.profileHint, spec.cacheKey, spec.seedUrls);
    }

    static String resolvedKey(Context context, String key, String profile, String favorite, List<String> urls) {
        if (read(context, key) != null || SmartCacheIdentity.providerKey(profile).isEmpty()) return key;
        return resolvedKey(key, profile, favorite, urls, records(context));
    }

    static String resolvedKey(String key, String profile, String favorite, List<String> urls, List<JSONObject> records) {
        return SmartCacheIdentity.findKey(key, profile, favorite, urls, records);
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
                list(task,"urls"), list(task,"images"), list(task,"aliases"),
                automaticRefreshMode(task), "", SmartCacheAutomation.REFRESH, owner);
    }

    static SmartCacheBatch.Mode automaticRefreshMode(JSONObject task) {
        boolean previewRepair = task.optBoolean("indexComplete") && !task.optBoolean("thumbnailsComplete");
        return task.optBoolean("refreshPending") || previewRepair ? null : SmartCacheBatch.Mode.CHECK;
    }

    static boolean automationPaused(JSONObject task){
        return task!=null&&!active(task)&&"Automatic preparation disabled".equals(task.optString("detail"));
    }
    static boolean prepareAutomatically(Context c, CreatorGallerySpec spec, String owner) {
        String key = resolvedKey(c, spec);
        JSONObject prior = read(c, key);
        if (prior != null) {
            if (!SmartCacheAutomation.recoverable(prior, System.currentTimeMillis())) return false;
            boolean restartSweep = !prior.optBoolean("refreshPending") && prior.optBoolean("paginationIncomplete");
            return enqueueInternal(c,key,prior.optString("session"),spec.item.title,spec.query,spec.profileHint,
                    spec.cacheKey,spec.seedNames,spec.seedUrls,spec.seedImages,spec.aliases,
                    restartSweep ? SmartCacheBatch.Mode.CHECK : null, "", SmartCacheAutomation.FAVORITES,owner);
        }
        return prepareNew(c,key,spec.item.title,spec.query,spec.profileHint,spec.cacheKey,
                spec.seedNames,spec.seedUrls,spec.seedImages,spec.aliases,SmartCacheAutomation.FAVORITES,owner);
    }

    static boolean prepareAutomatically(Context c, JSONObject v, String owner) {
        JSONObject existing = read(c, v.optString("key"));
        if (existing != null) {
            if (!SmartCacheAutomation.recoverable(existing, System.currentTimeMillis())) return false;
            SmartCacheBatch.Mode mode = !existing.optBoolean("refreshPending") && existing.optBoolean("paginationIncomplete")
                    ? SmartCacheBatch.Mode.CHECK : null;
            return enqueueInternal(c, existing.optString("key"), existing.optString("session"), v.optString("title"),
                    v.optString("query"), v.optString("profile"), v.optString("favorite"), list(v,"names"),
                    list(v,"urls"), list(v,"images"), list(v,"aliases"), mode, "", SmartCacheAutomation.RECENT, owner);
        }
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
        return prepareNew(c,key,title,query,profile,favorite,names,urls,images,aliases,automation,owner,null,"");
    }

    private static boolean prepareNew(Context c,String key,String title,String query,String profile,String favorite,
            List<String> names,List<String> urls,List<String> images,List<String> aliases,String automation,String owner,
            SmartCacheBatch.Mode mode, String batchId) {
        Context app=c.getApplicationContext();
        if(key.isEmpty()||query.isEmpty()||paused(app)||read(app,key)!=null||!SmartCacheAutomation.allowed(app,automation,owner))return false;
        String session = BunkrGallerySessionStore.pinLiveCreator(key);
        boolean created = session == null;
        if (created) {
            session = BunkrGallerySessionStore.createCreator(title, BunkrRepository.searchUrl(query), key);
            BunkrGallerySessionStore.pin(session);
        }
        try {
            // A zero-item queue record can recreate its empty session after a crash.
            // Existing foreground pages still get a checked checkpoint before admission.
            if (!created && BunkrGallerySessionStore.committedItemCount(session) > 0
                    && !BunkrGallerySessionStore.persistForIndex(app, session)) return false;
            boolean queued = enqueueInternal(app, key, session, title, query, profile, favorite,
                    names, urls, images, aliases, mode, batchId, automation, owner);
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
                    list(current, "images"), list(current, "aliases"),
                    current.optInt("items") == 0 && current.optBoolean("paginationIncomplete")
                            ? SmartCacheBatch.Mode.CHECK : null, "", "", "");
        }
        if (queued) BunkrGallerySessionStore.enqueueIndexCheckpoint(context, session);
        return queued;
    }
}
