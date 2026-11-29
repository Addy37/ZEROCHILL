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
    static final class Status{
        final int limit, ceiling;
        final String title, detail;
        Status(int limit,int ceiling,String title,String detail){this.limit=limit;this.ceiling=ceiling;this.title=title;this.detail=detail;}
    }
    private static volatile Status status=new Status(0,0,"Adaptive preparation","Waiting for preparation");
    static Status status(){return status;}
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
        int target=policy.update(now,ceiling,safe,charging&&!playback&&thermal==0&&!lowMemory);
        String mode=charging?"Adaptive Turbo":"Battery mode";
        String detail=thermal>=4?"Waiting for device to cool":veryLowMemory||lowMemory?"Protecting available memory":
                thermal>=2?"Reducing workload due to heat":playback?"Protecting video playback":
                !charging?"Running on battery":thermal==1?"Charging · device warming":
                policy.backingOff()?"Charging · adjusting to source throughput":
                target>=ceiling?"Charging · maximum device capacity":"Charging · accelerating";
        status=new Status(target,ceiling,mode,detail);
        return target;
    }
    static synchronized void sample(boolean success,long elapsedMs){policy.sample(success,elapsedMs);}
}
