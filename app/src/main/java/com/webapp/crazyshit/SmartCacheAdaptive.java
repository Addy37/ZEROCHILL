package com.webapp.crazyshit;

import android.app.ActivityManager;
import android.content.Context;
import android.os.SystemClock;

/** Reads system pressure at a bounded cadence. All observations remain local. */
final class SmartCacheAdaptive {
    private static final SmartCacheAdaptivePolicy policy=new SmartCacheAdaptivePolicy();
    private static long memoryAt=-1;
    private static int ceiling=3;
    private static boolean lowMemory,veryLowMemory;
    private SmartCacheAdaptive(){}
    static synchronized int limit(Context c,boolean charging,boolean playback,int thermal){
        long now=SystemClock.elapsedRealtime();
        if(memoryAt<0||now-memoryAt>=5000){
            ActivityManager am=c.getSystemService(ActivityManager.class);
            if(am!=null){
                ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
                am.getMemoryInfo(info);
                ceiling=SmartCacheAdaptivePolicy.deviceCeiling(Runtime.getRuntime().availableProcessors(),info.totalMem/(1024*1024),am.isLowRamDevice());
                veryLowMemory=info.lowMemory;
                lowMemory=info.lowMemory||info.availMem<Math.max(512L*1024*1024,info.threshold*2);
            }
            memoryAt=now;
        }
        int safe=SmartCacheAdaptivePolicy.safetyLimit(ceiling,charging,playback,thermal,lowMemory,veryLowMemory);
        return policy.update(now,ceiling,safe,charging&&!playback&&thermal==0&&!lowMemory);
    }
    static synchronized void sample(boolean success,long elapsedMs){policy.sample(success,elapsedMs);}
}
