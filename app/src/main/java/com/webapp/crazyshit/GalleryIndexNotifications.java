package com.webapp.crazyshit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.SystemClock;
import androidx.core.app.NotificationCompat;
import androidx.work.ForegroundInfo;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** One live summary; stable private foreground children retain WorkManager ownership. */
final class GalleryIndexNotifications {
    static final String EXTRA_OPEN_QUEUE="open_gallery_index_queue";
    static final String EXTRA_STOP_BATCH="smart_cache_stop_batch";
    static final String PAUSE="com.webapp.crazyshit.smart_cache.PAUSE";
    static final String RESUME="com.webapp.crazyshit.smart_cache.RESUME";
    private static final String CHANNEL="gallery_index_progress",GROUP="gallery_index_tasks";
    static final int SUMMARY_ID = 93400;
    private static final int FOREGROUND_PREFIX = 0x53400000;
    private static final int FOREGROUND_MASK = 0x000fffff;
    private static final ScheduledExecutorService IO=Executors.newSingleThreadScheduledExecutor();
    private static final Object LOCK=new Object();
    private static List<JSONObject> latest=new ArrayList<>();
    private static JSONObject terminal;
    private static ScheduledFuture<?> scheduled;
    private static boolean lastActive, requestActive, requestKnown, urgent;
    private static long lastPost=-1;
    private static String lastBatch="",lastSignature="";
    private GalleryIndexNotifications(){}

    private static NotificationManager manager(Context c){
        NotificationManager manager=c.getSystemService(NotificationManager.class);
        if(manager!=null&&Build.VERSION.SDK_INT>=26){
            NotificationChannel channel=new NotificationChannel(CHANNEL,"Gallery preparation",NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Background gallery and thumbnail preparation");channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
        }
        return manager;
    }
    private static PendingIntent open(Context c){
        Intent intent=new Intent(c,SmartCacheActivity.class).putExtra(EXTRA_OPEN_QUEUE,true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c,SUMMARY_ID,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    private static PendingIntent stop(Context c,String batch){
        Intent intent=new Intent(c,SmartCacheActivity.class).putExtra(EXTRA_STOP_BATCH,batch)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c,SUMMARY_ID+20,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    private static NotificationCompat.Builder builder(Context c){
        return new NotificationCompat.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_smart_cache_mono)
                .setColor(AppearanceTheme.accent(c)).setContentIntent(open(c)).setOnlyAlertOnce(true).setSilent(true)
                .setShowWhen(false).setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setGroup(GROUP).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY);
    }
    private static void actions(Context c,NotificationCompat.Builder b,boolean paused,String batch){
        Intent intent=new Intent(c,SmartCacheNotificationReceiver.class).setAction(paused?RESUME:PAUSE);
        PendingIntent action=PendingIntent.getBroadcast(c,paused?SUMMARY_ID+31:SUMMARY_ID+30,intent,
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        b.addAction(0,paused?"Resume":"Pause",action);
        b.addAction(0,"Dashboard",open(c));
        if(!batch.isEmpty())b.addAction(0,"Stop",stop(c,batch));
    }
    private static String number(int count){return java.text.NumberFormat.getIntegerInstance().format(Math.max(0,count));}
    private static String previews(int ready,int total){
        return number(Math.max(0,Math.min(ready,total)))+" of "+number(total)+" previews";
    }
    private static Notification progress(Context c,String title,String status,int items,int ready,int total){
        String detail = "Preparing thumbnails".equals(status) && total > 0
                ? previews(ready, total) : number(items) + " items found";
        return builder(c).setContentTitle(title).setContentText(status + " · " + detail)
                .setOngoing(true).build();
    }

    static int foregroundId(java.util.UUID workId) {
        return FOREGROUND_PREFIX | (workId.hashCode() & FOREGROUND_MASK);
    }

    static int nextForegroundId(int id) {
        return FOREGROUND_PREFIX | ((id + 1) & FOREGROUND_MASK);
    }

    static ForegroundInfo foreground(Context c,int id,String title,String status,int items,int ready,int total){
        manager(c);
        return new ForegroundInfo(id,progress(c,title,status,items,ready,total),
                Build.VERSION.SDK_INT>=29?ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC:0);
    }

    /** Run once at process startup. WorkManager owns foreground notifications during normal operation. */
    static void removeOrphans(Context c) {
        Context app = c.getApplicationContext();
        IO.execute(() -> {
            try {
                NotificationManager manager = app.getSystemService(NotificationManager.class);
                if (manager == null) return;
                for (android.service.notification.StatusBarNotification posted : manager.getActiveNotifications()) {
                    int id = posted.getId();
                    // These retired IDs are never used by a new WorkManager request.
                    boolean legacyChild = id > SUMMARY_ID && id <= SUMMARY_ID + GalleryIndexQueue.MAX_ACTIVE;
                    boolean oldSummary = id == SUMMARY_ID && !lastActive
                            && (posted.getNotification().flags & Notification.FLAG_ONGOING_EVENT) != 0;
                    if (oldSummary || legacyChild) manager.cancel(id);
                }
            } catch (RuntimeException ignored) { }
        });
    }

    /** Called while the queue may hold its lock. Publish the snapshot off the worker thread. */
    static void update(Context c,JSONObject changed,List<JSONObject> records){
        Context app = c.getApplicationContext();
        List<JSONObject> live = new ArrayList<>();
        for (JSONObject task : records) if (GalleryIndexWorker.running(task)) live.add(task);
        boolean active = !live.isEmpty();
        boolean completed = completion(changed) && GalleryIndexWorker.claimed(changed);
        synchronized (LOCK) {
            latest = live;
            if (completed) terminal = changed;
            boolean major = !requestKnown || requestActive != active || (completed && !active);
            requestKnown = true;
            requestActive = active;
            urgent |= major;
            if (scheduled != null && !scheduled.isDone()) {
                if (!major) return;
                scheduled.cancel(false);
            }
            long delay = SmartCacheNotificationCadence.delay(SystemClock.elapsedRealtime(), lastPost, major);
            scheduled = IO.schedule(() -> publish(app), delay, TimeUnit.MILLISECONDS);
        }
    }

    private static void publish(Context c) {
        List<JSONObject> live;
        JSONObject ended;
        synchronized (LOCK) {
            long now = SystemClock.elapsedRealtime();
            long delay = SmartCacheNotificationCadence.delay(now, lastPost, urgent);
            if (delay > 0) {
                scheduled = IO.schedule(() -> publish(c), delay, TimeUnit.MILLISECONDS);
                return;
            }
            lastPost = now;
            urgent = false;
            scheduled = null;
            live = latest;
            ended = terminal;
            terminal = null;
        }
        try {
            NotificationManager manager = manager(c);
            if (manager == null) return;
            boolean paused = GalleryIndexWorker.paused(c);
            SmartCacheBatch.Snapshot batch = SmartCacheBatch.snapshot(c);
            String batchId = "";
            SmartCacheNotificationState state = new SmartCacheNotificationState();
            ArrayList<JSONObject> running = new ArrayList<>();
            for (JSONObject task : live) {
                if (!GalleryIndexWorker.running(task)) continue;
                state.add(task.optString("status"), task.optString("detail"), task.optBoolean("refreshPending"),
                        task.optInt("items"), task.optInt("ready"), task.optInt("total"));
                running.add(task);
                if (batch != null && !batch.stopped && batch.id.equals(task.optString("batchId"))) batchId = batch.id;
            }
            if (state.active > 0) {
                String heading = paused ? "Pausing Smart Cache" : state.refreshing == state.active
                        ? "Checking for new content" : "Preparing galleries";
                String label = state.determinate() ? previews(state.ready, state.total)
                        : state.observedReady > 0 ? number(state.observedReady) + " previews ready" : number(state.items) + " items found";
                String count = number(state.active) + " preparing";
                NotificationCompat.InboxStyle expanded = new NotificationCompat.InboxStyle().setBigContentTitle(heading)
                        .addLine(label).addLine(count);
                running.sort(java.util.Comparator.comparing(task -> task.optString("key")));
                StringBuilder signature = new StringBuilder(heading).append('|').append(label).append('|').append(count);
                for (int i = 0; i < Math.min(3, running.size()); i++) {
                    JSONObject task = running.get(i);
                    String line = task.optString("title", "Gallery") + " · "
                            + ("Preparing thumbnails".equals(task.optString("status")) && task.optInt("total") > 0
                                ? previews(task.optInt("ready"), task.optInt("total")) : number(task.optInt("items")) + " items found");
                    expanded.addLine(line);
                    signature.append('|').append(line);
                }
                if (running.size() > 3) expanded.setSummaryText("+" + (running.size() - 3) + " more preparing");
                signature.append('|').append(batchId);
                if (!signature.toString().equals(lastSignature) || !lastActive) {
                    NotificationCompat.Builder b = builder(c).setGroupSummary(true).setContentTitle(heading)
                            .setContentText(label + " · " + count).setStyle(expanded).setOngoing(true);
                    if (!paused) b.setProgress(state.total, state.ready, !state.determinate());
                    actions(c, b, paused, batchId);
                    manager.notify(SUMMARY_ID, b.build());
                    lastSignature = signature.toString();
                }
                lastActive = true;
                lastBatch = batchId;
            } else {
                if (!paused && completion(ended) && !GalleryIndexWorker.hasQueuedRecords(c)) {
                    boolean batchDone = batch != null && batch.id.equals(lastBatch)
                            && batch.pending + batch.running == 0 && !batch.stopped;
                    String heading = batchDone ? "Smart Cache scan finished"
                            : SmartCacheNotificationState.completionHeading(ended.optString("status"), ended.optInt("items"));
                    String detail = batchDone ? number(batch.done) + " of " + number(batch.total) + " completed"
                            : ended.optString("detail", "Open Smart Cache to view your galleries");
                    manager.notify(SUMMARY_ID, builder(c).setGroupSummary(true).setContentTitle(heading).setContentText(detail)
                            .setStyle(new NotificationCompat.BigTextStyle().bigText(detail)).setAutoCancel(true).setOngoing(false)
                            .addAction(0,"Dashboard",open(c)).build());
                } else if (lastActive) manager.cancel(SUMMARY_ID);
                lastActive = false;
                lastBatch = "";
                lastSignature = "";
            }
        } catch (RuntimeException ignored) { /* Notification permission or platform limitations. */ }
    }

    static boolean completion(JSONObject record) {
        if (record == null) return false;
        String status = record.optString("status");
        return "Ready".equals(status) || "Partial".equals(status) || "Failed".equals(status);
    }
}
