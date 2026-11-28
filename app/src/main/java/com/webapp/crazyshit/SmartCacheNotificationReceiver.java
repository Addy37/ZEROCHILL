package com.webapp.crazyshit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Explicit immutable notification actions; never exported. */
public final class SmartCacheNotificationReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){
        if(intent==null)return;
        String action=intent.getAction();
        if(GalleryIndexNotifications.PAUSE.equals(action))GalleryIndexWorker.setPaused(context,true);
        else if(GalleryIndexNotifications.RESUME.equals(action))GalleryIndexWorker.setPaused(context,false);
    }
}
