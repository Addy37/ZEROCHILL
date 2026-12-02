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
    private static final int SUMMARY_ID=93400;
    private static final ScheduledExecutorService IO=Executors.newSingleThreadScheduledExecutor();
    private static final Object LOCK=new Object();
    private static List<JSONObject> latest=new ArrayList<>();
    private static JSONObject terminal;
    private static ScheduledFuture<?> scheduled;
    private static boolean lastActive,lastPaused,cleanup,requestPaused,requestActive,requestKnown;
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
        return number(Math.max(0,Math.min(ready,total)))+" of "+number(total)+" previews · "+SmartCachePresentation.percent(ready,total)+"%";
    }
    // Keep the public helper and unique lane IDs for existing foreground-service callers.
    static Notification progress(Context c,String title,String status,int items,int ready,int total){
        return builder(c).setContentTitle("Smart Cache").setContentText("Background preparation")
                .setOngoing(true).build();
    }
    static ForegroundInfo foreground(Context c,int lane,String title,String status,int items,int ready,int total){
        manager(c);
        return new ForegroundInfo(SUMMARY_ID+1+lane,progress(c,title,status,items,ready,total),
                Build.VERSION.SDK_INT>=29?ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC:0);
    }
    /** Called while the queue may hold its lock. Never inspect the batch or publish from that lock. */
    static void update(Context c,JSONObject changed,List<JSONObject> records){
        Context app=c.getApplicationContext();
        boolean paused=SmartCachePolicy.enabled(app,SmartCachePolicy.PAUSED);
        boolean active=false;
        for(JSONObject task:records)if(GalleryIndexWorker.active(task)){active=true;break;}
        synchronized(LOCK){
            latest=new ArrayList<>(records);
            if(changed!=null&&!GalleryIndexWorker.active(changed))terminal=changed;
            if(changed==null)cleanup=true;
            boolean major=!requestKnown||active!=requestActive||paused!=requestPaused;
            requestKnown=true;requestActive=active;requestPaused=paused;
            if(scheduled!=null&&!scheduled.isDone()){
                if(!major)return;
                scheduled.cancel(false);
            }
            long delay=SmartCacheNotificationCadence.delay(SystemClock.elapsedRealtime(),lastPost,major);
            scheduled=IO.schedule(()->publish(app),delay,TimeUnit.MILLISECONDS);
        }
    }
    private static void publish(Context c){
        List<JSONObject> records;JSONObject changed;boolean reconcile;
        synchronized(LOCK){
            scheduled=null;records=latest;changed=terminal;terminal=null;reconcile=cleanup;cleanup=false;
        }
        try{
            NotificationManager manager=manager(c);if(manager==null)return;
            boolean paused=SmartCachePolicy.enabled(c,SmartCachePolicy.PAUSED);
            SmartCacheBatch.Snapshot batch=SmartCacheBatch.snapshot(c);
            boolean batchActive=batch!=null&&!batch.stopped&&batch.pending+batch.running>0;
            SmartCacheNotificationState state=new SmartCacheNotificationState();
            boolean[] occupied=new boolean[GalleryIndexQueue.MAX_ACTIVE];
            ArrayList<JSONObject> running=new ArrayList<>();
            for(JSONObject task:records){
                String status=task.optString("status");
                state.add(status,task.optString("detail"),task.optBoolean("refreshPending"),task.optInt("items"),task.optInt("ready"),task.optInt("total"));
                int lane=task.optInt("lane",-1);
                if(lane>=0&&lane<occupied.length&&GalleryIndexWorker.active(task))occupied[lane]=true;
                if(SmartCacheNotificationState.running(status)&&(!batchActive||batch.id.equals(task.optString("batchId"))))running.add(task);
            }
            if(reconcile)for(android.service.notification.StatusBarNotification posted:manager.getActiveNotifications()){
                int lane=posted.getId()-SUMMARY_ID-1;
                if(lane>=0&&lane<occupied.length&&!occupied[lane])manager.cancel(posted.getId());
            }
            boolean active=state.active>0||batchActive;
            if(active){
                String heading=paused?"Smart Cache paused":batchActive?
                        (batch.mode==SmartCacheBatch.Mode.VERIFY?"Verifying your creators":batch.mode==SmartCacheBatch.Mode.DEEP?"Deep rescan":"Checking for new content"):
                        state.allBlocked()?"Waiting to prepare galleries":state.refreshing==state.active?"Checking for new content":"Preparing galleries";
                int max=0,progress=0;boolean indeterminate=true;
                String label;
                if(batchActive){
                    max=batch.total;progress=SmartCachePresentation.processed(max,batch.pending,batch.running);indeterminate=max<=0;
                    label=number(progress)+" of "+number(max)+" processed";
                }else if(state.determinate()){
                    max=state.total;progress=state.ready;indeterminate=false;label=previews(progress,max);
                }else label=state.observedReady>0?number(state.observedReady)+" previews ready":number(state.items)+" items found";
                String counts=number(running.size())+" active · "+number(batchActive?Math.max(0,batch.pending+batch.running-running.size()):state.waiting)+" waiting";
                NotificationCompat.InboxStyle expanded=new NotificationCompat.InboxStyle().setBigContentTitle(heading)
                        .addLine(label).addLine(counts);
                if(batchActive)expanded.addLine(number(batch.done)+" completed · "+number(batch.declined+batch.missing)+" skipped · "+number(batch.failed)+" need retry");
                else if(state.allBlocked()&&!state.waitReason().isEmpty())expanded.addLine(state.waitReason());
                running.sort(java.util.Comparator.comparing(task->task.optString("key")));
                StringBuilder signature=new StringBuilder(heading).append('|').append(label).append('|').append(counts);
                if(batchActive)signature.append('|').append(batch.done).append('|').append(batch.failed).append('|').append(batch.declined+batch.missing);
                for(int x=0;x<Math.min(3,running.size());x++){
                    JSONObject task=running.get(x);String status=task.optString("status");
                    String line=task.optString("title","Gallery")+" · "+(paused?"Paused":"Preparing thumbnails".equals(status)&&task.optInt("total")>0?
                            SmartCachePresentation.percent(task.optInt("ready"),task.optInt("total"))+"%":number(task.optInt("items"))+" items found");
                    expanded.addLine(line);signature.append('|').append(line);
                }
                if(running.size()>3)expanded.setSummaryText("+"+(running.size()-3)+" more preparing");
                String batchId=batchActive?batch.id:"";
                signature.append('|').append(batchId);
                if(!signature.toString().equals(lastSignature)||!lastActive||paused!=lastPaused){
                    NotificationCompat.Builder b=builder(c).setGroupSummary(true).setContentTitle(heading)
                            .setContentText(label+" · "+counts).setStyle(expanded).setOngoing(true);
                    if(!paused)b.setProgress(max,progress,indeterminate);
                    actions(c,b,paused,batchId);manager.notify(SUMMARY_ID,b.build());
                    lastSignature=signature.toString();markPosted();
                }
                lastBatch=batchId;lastActive=true;lastPaused=paused;
            }else{
                boolean wasOngoing=lastActive;
                if(!wasOngoing&&reconcile)for(android.service.notification.StatusBarNotification posted:manager.getActiveNotifications())
                    if(posted.getId()==SUMMARY_ID&&(posted.getNotification().flags&Notification.FLAG_ONGOING_EVENT)!=0)wasOngoing=true;
                if(!wasOngoing)return; // Never resurrect a dismissed completion.
                String heading="Smart Cache finished",detail="Open Smart Cache to view your galleries";
                if(batch!=null&&(batch.id.equals(lastBatch)||!lastActive)){
                    heading=batch.stopped?"Smart Cache scan stopped":"Smart Cache scan finished";
                    detail=number(batch.done)+" of "+number(batch.total)+" completed · "+number(batch.failed)+" need retry";
                }else if(changed!=null){
                    heading=SmartCacheNotificationState.completionHeading(changed.optString("status"),changed.optInt("items"));
                    if(SmartCachePresentation.browsable(changed.optString("status"),changed.optInt("items")))
                        detail=SmartCachePresentation.loaded(changed.optInt("items"));
                }
                manager.notify(SUMMARY_ID,builder(c).setGroupSummary(true).setContentTitle(heading).setContentText(detail)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(detail)).setAutoCancel(true).setOngoing(false)
                        .addAction(0,"Dashboard",open(c)).build());
                lastActive=false;lastBatch="";lastSignature="";markPosted();
            }
        }catch(RuntimeException ignored){/* Notification permission or platform limitations. */}
    }
    private static void markPosted(){synchronized(LOCK){lastPost=SystemClock.elapsedRealtime();}}
}
