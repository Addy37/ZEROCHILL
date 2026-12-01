package com.webapp.crazyshit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.work.ForegroundInfo;
import org.json.JSONObject;
import java.util.List;

/** Silent private notifications. Keep the separate foreground worker IDs and existing channel. */
final class GalleryIndexNotifications {
    static final String EXTRA_OPEN_QUEUE="open_gallery_index_queue";
    static final String PAUSE="com.webapp.crazyshit.smart_cache.PAUSE";
    static final String RESUME="com.webapp.crazyshit.smart_cache.RESUME";
    private static final String CHANNEL="gallery_index_progress", GROUP="gallery_index_tasks";
    private static final int SUMMARY_ID=93400;
    // Avoid Android's per-app notification update throttling during multi-creator batches.
    private static final long MIN_UPDATE_MS=750;
    private static long lastSummary;
    private static String lastSummaryState="";
    private static final long[] lastChild=new long[GalleryIndexQueue.MAX_ACTIVE];
    private static final String[] lastChildState=new String[GalleryIndexQueue.MAX_ACTIVE];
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
    private static NotificationCompat.Builder builder(Context c){
        return new NotificationCompat.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_smart_cache_mono)
                .setColor(AppearanceTheme.accent(c)).setContentIntent(open(c)).setOnlyAlertOnce(true).setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setGroup(GROUP).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY);
    }
    private static void actions(Context c,NotificationCompat.Builder b,boolean paused){
        b.addAction(0,"View dashboard",open(c));
        Intent intent=new Intent(c,SmartCacheNotificationReceiver.class).setAction(paused?RESUME:PAUSE);
        PendingIntent action=PendingIntent.getBroadcast(c,paused?SUMMARY_ID+11:SUMMARY_ID+10,intent,
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        b.addAction(0,paused?"Resume":"Pause",action);
    }
    private static String number(int count){return java.text.NumberFormat.getIntegerInstance().format(count);}
    private static String galleries(int count){return number(count)+(count==1?" gallery":" galleries");}
    private static String previews(int ready,int total){
        return number(Math.max(0,Math.min(ready,total)))+" of "+number(total)+" previews · "+SmartCachePresentation.percent(ready,total)+"%";
    }
    static Notification progress(Context c,String title,String status,int items,int ready,int total){
        return progress(c,title,status,items,ready,total,"");
    }
    private static Notification progress(Context c,String title,String status,int items,int ready,int total,String feedback){
        boolean paused=SmartCachePolicy.enabled(c,SmartCachePolicy.PAUSED);
        boolean known="Preparing thumbnails".equals(status)&&total>0;
        String label=paused?"Preparation paused":known?previews(ready,total):number(Math.max(0,items))+" items found";
        String expanded = paused || feedback.isEmpty() ? label : label + " · " + feedback;
        NotificationCompat.Builder b=builder(c).setContentTitle(title).setContentText(expanded)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(expanded)).setOngoing(true);
        if(!paused)b.setProgress(known?total:0,known?Math.max(0,Math.min(ready,total)):0,!known);
        return b.build();
    }
    static ForegroundInfo foreground(Context c,int lane,String title,String status,int items,int ready,int total){
        manager(c);
        return new ForegroundInfo(SUMMARY_ID+1+lane,progress(c,title,status,items,ready,total),
                Build.VERSION.SDK_INT>=29?ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC:0);
    }
    static void update(Context c,JSONObject changed,List<JSONObject> records){
        try{
            NotificationManager manager=manager(c);if(manager==null)return;
            JSONObject[] running=new JSONObject[GalleryIndexQueue.MAX_ACTIVE];
            for(JSONObject task:records){
                int lane=task.optInt("lane",-1);
                if(lane<0||lane>=running.length)continue;
                String status=task.optString("status");
                if(SmartCacheNotificationState.running(status))running[lane]=task;
            }
            long now=android.os.SystemClock.elapsedRealtime();
            for(int lane=0;lane<running.length;lane++){
                if(changed!=null&&changed.optInt("lane",-1)!=lane)continue;
                JSONObject task=running[lane];
                int id=SUMMARY_ID+1+lane;
                if(task==null){manager.cancel(id);lastChildState[lane]=null;continue;}
                String childState=task.optString("token")+":"+task.optString("status")+":"+SmartCachePolicy.enabled(c,SmartCachePolicy.PAUSED);
                if(changed!=null&&childState.equals(lastChildState[lane])&&now-lastChild[lane]<MIN_UPDATE_MS)continue;
                manager.notify(id,progress(c,task.optString("title"),task.optString("status"),
                        task.optInt("items"),task.optInt("ready"),task.optInt("total"),
                        SmartCacheFeedback.label(task,SmartCachePolicy.enabled(c,SmartCachePolicy.PAUSED))));
                lastChild[lane]=now;lastChildState[lane]=childState;
            }
            SmartCacheNotificationState state=new SmartCacheNotificationState();
            for(JSONObject task:records)state.add(task.optString("status"),task.optString("detail"),
                    task.optBoolean("refreshPending"),task.optInt("items"),task.optInt("ready"),task.optInt("total"));
            if(state.active>0){
                boolean paused=SmartCachePolicy.enabled(c,SmartCachePolicy.PAUSED);
                boolean blocked=paused||state.allBlocked();
                String heading = paused ? "Preparation paused" : state.allBlocked() ? "Waiting to prepare galleries"
                        : state.refreshing == state.active ? "Checking for new content" : "Preparing galleries";
                String label;
                if(paused)label=galleries(state.active)+" · Paused";
                else if(state.allBlocked())label=state.waitReason();
                else if(state.determinate())label=previews(state.ready,state.total);
                else if(state.observedReady>0)label=number(state.observedReady)+" previews ready";
                else label=number(state.items)+" items found";
                String feedback = SmartCacheFeedback.summary(records, paused);
                String expanded = feedback.isEmpty() ? label : label + " · " + feedback;
                NotificationCompat.Builder b=builder(c).setGroupSummary(true).setContentTitle(heading)
                        .setContentText(expanded).setStyle(new NotificationCompat.BigTextStyle().bigText(expanded))
                        .setSubText(galleries(state.active)+" · "+(paused?"Paused":blocked?state.waitReason():SmartCacheAdaptive.status().detail)).setOngoing(true);
                if(!blocked)b.setProgress(state.determinate()?state.total:0,state.determinate()?state.ready:0,!state.determinate());
                String summaryState=state.active+":"+state.known+":"+blocked+":"+heading+":"+paused+":"+SmartCacheAdaptive.status().detail+":"+feedback;
                if(changed==null||!summaryState.equals(lastSummaryState)||now-lastSummary>=MIN_UPDATE_MS){
                    actions(c,b,paused);manager.notify(SUMMARY_ID,b.build());
                    lastSummary=now;lastSummaryState=summaryState;
                }
            }else{
                // Reconciliation must never resurrect a completion the user already dismissed.
                if(changed==null){
                    boolean stale=false;
                    for(android.service.notification.StatusBarNotification posted:manager.getActiveNotifications())
                        if(posted.getId()==SUMMARY_ID&&(posted.getNotification().flags&Notification.FLAG_ONGOING_EVENT)!=0)stale=true;
                    if(!stale)return;
                    for(JSONObject task:records)if(!GalleryIndexWorker.active(task)
                            &&(changed==null||task.optLong("lastUpdated",task.optLong("created"))>=changed.optLong("lastUpdated",changed.optLong("created"))))changed=task;
                }
                if(changed==null){manager.cancel(SUMMARY_ID);return;}
                int items=changed.optInt("items"),ready=changed.optInt("ready"),total=changed.optInt("total");
                String status=changed.optString("status");
                boolean loaded=SmartCachePresentation.browsable(status,items);
                boolean missing=total>0&&ready<total;
                String heading=SmartCacheNotificationState.completionHeading(status,items);
                String detail=loaded?SmartCachePresentation.loaded(items)+(missing?" · "+number(total-ready)+" previews missing":""):"Open Smart Cache to view your galleries";
                NotificationCompat.Builder b=builder(c).setGroupSummary(true)
                        .setContentTitle(heading).setContentText(detail)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(detail))
                        .setProgress(0,0,false).setAutoCancel(true).setOngoing(false)
                        .addAction(0,loaded?"Start browsing":"View Smart Cache",open(c));
                manager.notify(SUMMARY_ID,b.build());
                lastSummaryState="";lastSummary=now;
            }
        }catch(RuntimeException ignored){/* Notification permission or platform limitations. */}
    }
}
