package com.webapp.crazyshit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Explicit immutable notification actions; never exported. */
public final class SmartCacheNotificationReceiver extends BroadcastReceiver {
    private static final java.util.concurrent.Executor IO = java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override public void onReceive(Context context,Intent intent){
        if(intent==null)return;
        String action=intent.getAction();
        boolean pause = GalleryIndexNotifications.PAUSE.equals(action);
        if (!pause && !GalleryIndexNotifications.RESUME.equals(action)) return;
        PendingResult pending = goAsync();
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            try { GalleryIndexWorker.setPaused(app, pause); }
            finally { pending.finish(); }
        });
    }
}
