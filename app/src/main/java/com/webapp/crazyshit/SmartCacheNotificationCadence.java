package com.webapp.crazyshit;

/** Summary refreshes are independent of per-worker foreground notification ownership. */
final class SmartCacheNotificationCadence {
    static final long INTERVAL_MS=4000L;
    private SmartCacheNotificationCadence(){}
    static long delay(long now,long last,boolean major) {
        if(major||last<0)return 0;
        return Math.max(0,INTERVAL_MS-Math.max(0,now-last));
    }
}
