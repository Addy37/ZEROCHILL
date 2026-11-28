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
        Intent intent=new Intent(c,LibraryHubActivity.class).putExtra(EXTRA_OPEN_QUEUE,true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c,SUMMARY_ID,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    private static NotificationCompat.Builder builder(Context c){
        return new NotificationCompat.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_zerochill_devil_mono)
                .setColor(AppearanceTheme.accent(c)).setContentIntent(open(c)).setOnlyAlertOnce(true).setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setGroup(GROUP).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY);
    }
    private static void actions(Context c,NotificationCompat.Builder b,boolean paused){
        b.addAction(0,"View progress",open(c));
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
        boolean paused=SmartCachePolicy.enabled(c,SmartCachePolicy.PAUSED);
        boolean known="Preparing thumbnails".equals(status)&&total>0;
        String label=paused?"Preparation paused":known?previews(ready,total):number(Math.max(0,items))+" items found";
        NotificationCompat.Builder b=builder(c).setContentTitle(title).setContentText(label).setOngoing(true);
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
            if(changed!=null){
                String status=changed.optString("status");int id=SUMMARY_ID+1+changed.optInt("lane");
                if("Fetching".equals(status)||"Preparing thumbnails".equals(status))
                    manager.notify(id,progress(c,changed.optString("title"),status,changed.optInt("items"),changed.optInt("ready"),changed.optInt("total")));
                else if(!GalleryIndexQueue.active(status)){
                    boolean laneRunning=false;
                    for(JSONObject task:records)if(task.optInt("lane")==changed.optInt("lane")&&
                        ("Fetching".equals(task.optString("status"))||"Preparing thumbnails".equals(task.optString("status"))))laneRunning=true;
                    if(!laneRunning)manager.cancel(id);
                }
            }
            if(changed==null) for(JSONObject task:records){
                String status=task.optString("status");
                if("Fetching".equals(status)||"Preparing thumbnails".equals(status))
                    manager.notify(SUMMARY_ID+1+task.optInt("lane"),progress(c,task.optString("title"),status,
                            task.optInt("items"),task.optInt("ready"),task.optInt("total")));
            }
            SmartCacheNotificationState state=new SmartCacheNotificationState();
            for(JSONObject task:records)state.add(task.optString("status"),task.optString("detail"),
                    task.optBoolean("refreshPending"),task.optInt("items"),task.optInt("ready"),task.optInt("total"));
            if(state.active>0){
                boolean paused=SmartCachePolicy.enabled(c,SmartCachePolicy.PAUSED);
                boolean blocked=paused||state.allBlocked();
                String heading=blocked?"Preparation paused":state.refreshing==state.active?"Checking for new content":"Preparing galleries";
                String label;
                if(paused)label=galleries(state.active)+" · Paused";
                else if(state.allBlocked())label=state.waitReason();
                else if(state.determinate())label=previews(state.ready,state.total);
                else if(state.known>0)label=galleries(state.active)+" · "+number(state.ready)+" previews ready";
                else label=galleries(state.active)+" · "+number(state.items)+" items found";
                NotificationCompat.Builder b=builder(c).setGroupSummary(true).setContentTitle(heading)
                        .setContentText(label).setStyle(new NotificationCompat.BigTextStyle().bigText(label))
                        .setSubText(galleries(state.active)).setOngoing(true);
                if(!blocked)b.setProgress(state.determinate()?state.total:0,state.determinate()?state.ready:0,!state.determinate());
                actions(c,b,paused);manager.notify(SUMMARY_ID,b.build());
            }else if(changed!=null){
                int items=changed.optInt("items");String status=changed.optString("status");
                boolean loaded=SmartCachePresentation.browsable(status,items);
                NotificationCompat.Builder b=builder(c).setGroupSummary(true)
                        .setContentTitle(loaded?"Gallery ready to browse":"Gallery preparation finished")
                        .setContentText(loaded?SmartCachePresentation.loaded(items):"Open Smart Cache to view your galleries")
                        .setAutoCancel(true).setOngoing(false).addAction(0,loaded?"Start browsing":"View Smart Cache",open(c));
                manager.notify(SUMMARY_ID,b.build());
            }
        }catch(RuntimeException ignored){/* Notification permission or platform limitations. */}
    }
}
