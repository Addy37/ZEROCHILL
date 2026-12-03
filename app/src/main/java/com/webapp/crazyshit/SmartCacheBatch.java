package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.UUID;

/** Durable selection and submission ledger for a user-requested Smart Cache batch. */
public final class SmartCacheBatch {
    enum Mode { CHECK, VERIFY, DEEP }
    private static final String PREFS = "smart_cache_batch_v1";
    private static final String CURRENT = "current";
    private static final String RECOVERY_WORK = "smart-cache-batch-recovery";
    private static final Object LOCK = new Object();
    private static final java.util.concurrent.ExecutorService RECOVERY =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final Object SUBMISSION_LOCK = new Object();
    private static final java.util.concurrent.atomic.AtomicBoolean SUBMITTING = new java.util.concurrent.atomic.AtomicBoolean();
    static void resumePending(Context c) {
        if (GalleryIndexWorker.paused(c)) return;
        Context app = c.getApplicationContext();
        RECOVERY.execute(() -> {
            JSONObject batch = read(app);
            if (batch == null) return;
            if (batch.optBoolean("stopped")) cancel(app);
            else submitPending(app);
        });
    }

    static final class Target {
        final String key, title, sourceId;
        final CreatorGallerySpec favorite;
        final JSONObject cached;
        Target(CreatorGallerySpec spec, String resolvedKey) { key=resolvedKey; sourceId=spec.sessionKey; title=spec.item.title; favorite=spec; cached=null; }
        Target(JSONObject task) { key=task.optString("key"); sourceId=key; title=task.optString("title", "Gallery"); favorite=null; cached=task; }
    }
    static final class Snapshot {
        final String id;
        final Mode mode;
        final int total, accepted, declined, missing, done, failed, cancelled, running, pending;
        final boolean stopped;
        Snapshot(String id, Mode mode, int total, int accepted, int declined, int missing,
                 int done, int failed, int cancelled, int running, int pending, boolean stopped) {
            this.id=id; this.mode=mode; this.total=total; this.accepted=accepted; this.declined=declined;
            this.missing=missing; this.done=done; this.failed=failed; this.cancelled=cancelled;
            this.running=running; this.pending=pending; this.stopped=stopped;
        }
    }
    private static SharedPreferences prefs(Context c) { return c.getApplicationContext().getSharedPreferences(PREFS, 0); }
    private static JSONObject read(Context c) {
        try { return new JSONObject(prefs(c).getString(CURRENT, "")); } catch (Exception ignored) { return null; }
    }
    private static boolean save(Context c, JSONObject value) { return prefs(c).edit().putString(CURRENT,value.toString()).commit(); }
    private static Mode mode(JSONObject value) {
        try { return Mode.valueOf(value.optString("mode")); } catch (Exception ignored) { return Mode.CHECK; }
    }
    static ArrayList<Target> dedup(ArrayList<Target> input) {
        LinkedHashMap<String,Target> unique=new LinkedHashMap<>();
        for(Target target:input) if(target!=null&&!target.key.isEmpty()) unique.putIfAbsent(target.key,target);
        return new ArrayList<>(unique.values());
    }
    static boolean start(Context c, Mode mode, ArrayList<Target> selected) {
        ArrayList<Target> targets=dedup(selected);
        if (targets.isEmpty() || GalleryIndexWorker.paused(c)) return false;
        boolean saved;
        synchronized(LOCK) {
            JSONObject previous=read(c);
            if(SUBMITTING.get()||(previous!=null&&unfinished(c,previous))) return false;
            try {
                JSONArray entries=new JSONArray();
                for(Target t:targets) entries.put(new JSONObject().put("key",t.key).put("title",t.title)
                        .put("source",t.favorite==null?"cached":"favorite").put("sourceId",t.sourceId).put("state","pending"));
                String id = UUID.randomUUID().toString();
                JSONObject batch = new JSONObject().put("id", id).put("mode",mode.name())
                        .put("created",System.currentTimeMillis()).put("entries",entries).put("stopped",false)
                        .put("owner", SmartCacheAutomation.owner(c));
                saved = prefs(c).edit().clear().putString(CURRENT, batch.toString()).putString("id", id).commit();
            } catch(Exception ignored) { return false; }
        }
        if(saved)scheduleRecovery(c);
        return saved;
    }
    private static void scheduleRecovery(Context c) {
        JSONObject batch=read(c);
        if (batch == null || batch.optBoolean("stopped") || GalleryIndexWorker.paused(c)) return;
        JSONArray entries=batch.optJSONArray("entries");
        boolean pending=false;
        if(entries!=null)for(int i=0;i<entries.length();i++) {
            JSONObject entry=entries.optJSONObject(i);
            if(entry!=null&&("pending".equals(entry.optString("state"))||"submitting".equals(entry.optString("state")))) {pending=true;break;}
        }
        if(!pending)return;
        try {
            WorkManager.getInstance(c.getApplicationContext()).enqueueUniqueWork(
                    RECOVERY_WORK,ExistingWorkPolicy.KEEP,
                    new OneTimeWorkRequest.Builder(RecoveryWorker.class).build());
        }catch(RuntimeException ignored){}
    }
    /** WorkManager restarts staged submissions even when no gallery queue record exists yet. */
    public static final class RecoveryWorker extends Worker {
        public RecoveryWorker(Context c, WorkerParameters parameters) { super(c,parameters); }
        @Override public Result doWork() {
            JSONObject batch = read(getApplicationContext());
            if (batch != null && batch.optBoolean("stopped")) cancel(getApplicationContext());
            else submitPending(getApplicationContext());
            Snapshot state=snapshot(getApplicationContext());
            return !GalleryIndexWorker.paused(getApplicationContext())
                    && state != null && !state.stopped && state.pending > 0 ? Result.retry() : Result.success();
        }
    }
    private static boolean unfinished(Context c,JSONObject batch) {
        JSONArray entries=batch.optJSONArray("entries");
        if(entries==null) return false;
        for(int i=0;i<entries.length();i++) {
            JSONObject e=entries.optJSONObject(i); if(e==null) continue;
            String state=e.optString("state");
            if(!batch.optBoolean("stopped") && ("pending".equals(state)||"submitting".equals(state))) return true;
            if("accepted".equals(state)) {
                JSONObject task=GalleryIndexWorker.record(c,e.optString("key"));
                if(task!=null&&batch.optString("id").equals(task.optString("batchId"))&&GalleryIndexWorker.active(task)) return true;
            }
        }
        return false;
    }
    /** Called on a background executor; safe to repeat after process recreation. */
    static void submitPending(Context c) {
        if (GalleryIndexWorker.paused(c)) return;
        synchronized (SUBMISSION_LOCK) {
            SUBMITTING.set(true);
            try { submitOwned(c); }
            finally { SUBMITTING.set(false); }
        }
    }
    private static void submitOwned(Context c) {
        Context app=c.getApplicationContext();
        LinkedHashMap<String,CreatorGallerySpec> favorites=new LinkedHashMap<>();
        for(CreatorCatalog.FavoriteGroup group:CreatorCatalog.favoriteGroups(app)) {
            CreatorGallerySpec spec=CreatorGallerySpec.from(group);
            favorites.putIfAbsent(spec.sessionKey,spec);
        }
        while(true) {
            String id,key,source,sourceId; Mode selectedMode;
            int entryIndex;
            long pauseGeneration = GalleryIndexWorker.pauseGeneration();
            synchronized(LOCK) {
                JSONObject batch=read(app);
                if (batch == null || batch.optBoolean("stopped") || GalleryIndexWorker.paused(app)) return;
                if (!batch.optString("owner", SmartCacheAutomation.owner(app)).equals(SmartCacheAutomation.owner(app))) {
                    try { batch.put("stopped", true); save(app, batch); } catch (org.json.JSONException ignored) { }
                    return;
                }
                JSONArray entries=batch.optJSONArray("entries");if(entries==null)return;
                JSONObject next=null;entryIndex=-1;
                for(int i=0;i<entries.length();i++) {
                    JSONObject e=entries.optJSONObject(i);
                    if(e!=null&&("pending".equals(e.optString("state"))||"submitting".equals(e.optString("state")))) {next=e;entryIndex=i;break;}
                }
                if(next==null)return;
                id=batch.optString("id");key=next.optString("key");source=next.optString("source");
                sourceId=next.optString("sourceId",key);selectedMode=mode(batch);
                if("favorite".equals(source)) {
                    CreatorGallerySpec spec=favorites.get(sourceId);
                    if(spec!=null) key=GalleryIndexWorker.resolvedKey(app,spec);
                }
                JSONObject current=GalleryIndexWorker.record(app,key);
                if(current!=null&&id.equals(current.optString("batchId"))) {
                    setState(app,batch,next,"accepted");continue;
                }
                if(!setState(app,batch,next,"submitting"))return;
            }
            JSONObject current=GalleryIndexWorker.record(app,key);
            boolean accepted=false,missing=false;
            try {
                if("favorite".equals(source)) {
                    CreatorGallerySpec spec=favorites.get(sourceId);
                    if(spec==null)missing=true;
                    else if(!OnlyFapCreatorResults.unresolved(spec.item))accepted=GalleryIndexWorker.rescan(app,spec,selectedMode,id);
                }else {
                    if(current==null)missing=true;
                    else accepted=GalleryIndexWorker.rescan(app,current,selectedMode,id);
                }
            } catch(RuntimeException ignored) { accepted=false; }
            boolean stopped;
            synchronized(LOCK) {
                JSONObject batch=read(app);
                if(batch==null||!id.equals(batch.optString("id")))return;
                stopped=batch.optBoolean("stopped");
                JSONArray entries=batch.optJSONArray("entries");
                if(entries!=null)for(int i=0;i<entries.length();i++) {
                    JSONObject e=entries.optJSONObject(i);
                    if(i==entryIndex&&e!=null) {
                        try{e.put("key",key);}catch(Exception ignored){}
                        boolean paused = GalleryIndexWorker.paused(app)
                                || pauseGeneration != GalleryIndexWorker.pauseGeneration();
                        String next = accepted ? "accepted" : paused ? "pending" : missing ? "missing" : "declined";
                        if (!setState(app, batch, e, next)) return;
                        break;
                    }
                }
            }
            if(stopped&&accepted) {
                JSONObject task=GalleryIndexWorker.record(app,key);
                if(task!=null&&id.equals(task.optString("batchId"))&&GalleryIndexWorker.active(task))GalleryIndexWorker.cancelBatch(app,task);
                return;
            }
        }
    }
    private static boolean setState(Context c,JSONObject batch,JSONObject entry,String state) {
        try { entry.put("state",state); return save(c,batch); } catch(Exception ignored) { return false; }
    }

    /** Keep batch results when a later automatic operation replaces the creator queue record. */
    static void recordTerminal(Context c, JSONObject task) {
        String id = task.optString("batchId");
        String key = task.optString("key");
        if (id.isEmpty() || key.isEmpty() || GalleryIndexWorker.active(task)) return;
        SharedPreferences store = prefs(c);
        if (!id.equals(store.getString("id", ""))) return;
        String outcome = id + ":" + key;
        String status = task.optString("status");
        if (!status.equals(store.getString(outcome, ""))) store.edit().putString(outcome, status).commit();
    }

    static boolean cancelled(Context c, JSONObject task) {
        return cancelledId(c,task.optString("batchId"));
    }
    static boolean cancelledId(Context c,String id){
        return id!=null&&!id.isEmpty()&&id.equals(prefs(c).getString("cancelled",""));
    }
    static Snapshot snapshot(Context c) {
        synchronized(LOCK) {
            JSONObject batch=read(c); if(batch==null)return null;
            JSONArray entries=batch.optJSONArray("entries"); if(entries==null)return null;
            int accepted=0,declined=0,missing=0,done=0,failed=0,cancelled=0,running=0,pending=0;
            String id=batch.optString("id");
            for(int i=0;i<entries.length();i++) {
                JSONObject e=entries.optJSONObject(i); if(e==null)continue;
                switch(e.optString("state")) {
                    case "missing": missing++;break;
                    case "declined": declined++;break;
                    case "accepted":
                        accepted++;
                        String terminal = prefs(c).getString(id + ":" + e.optString("key"), "");
                        if (!terminal.isEmpty()) {
                            if ("Ready".equals(terminal)) done++;
                            else if ("Cancelled".equals(terminal)) cancelled++;
                            else failed++;
                            break;
                        }
                        JSONObject task=GalleryIndexWorker.record(c,e.optString("key"));
                        if(task==null||!id.equals(task.optString("batchId"))) { missing++; break; }
                        String status=task.optString("status");
                        if(GalleryIndexWorker.active(task)) running++;
                        else if("Ready".equals(status))done++;
                        else if("Cancelled".equals(status))cancelled++;
                        else failed++;
                        break;
                    default: if (batch.optBoolean("stopped")) cancelled++; else pending++;
                }
            }
            return new Snapshot(id,mode(batch),entries.length(),accepted,declined,missing,done,failed,cancelled,running,pending,batch.optBoolean("stopped"));
        }
    }
    /** Stop this batch only. Existing unrelated gallery jobs continue. */
    static void cancel(Context c) { cancel(c,null); }
    static void cancel(Context c,String expectedId) {
        ArrayList<JSONObject> toCancel=new ArrayList<>();
        synchronized(LOCK) {
            JSONObject batch=read(c);if(batch==null||(expectedId!=null&&!expectedId.equals(batch.optString("id"))))return;
            if(!batch.optBoolean("stopped")&&!unfinished(c,batch))return;
            try {
                if (!batch.optBoolean("stopped") && !prefs(c).edit()
                        .putString(CURRENT, batch.put("stopped", true).toString())
                        .putString("cancelled", batch.optString("id")).commit()) return;
            }
            catch(Exception ignored) {return;}
            JSONArray entries=batch.optJSONArray("entries");if(entries==null)return;
            for(int i=0;i<entries.length();i++) {
                JSONObject e=entries.optJSONObject(i);if(e==null)continue;
                JSONObject task=GalleryIndexWorker.record(c,e.optString("key"));
                if(task!=null&&batch.optString("id").equals(task.optString("batchId"))&&GalleryIndexWorker.active(task))
                    toCancel.add(task);
            }
        }
        for(JSONObject task:toCancel) GalleryIndexWorker.cancelBatch(c,task);
    }
}
