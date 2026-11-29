package com.webapp.crazyshit;

/** Fast, bounded process-local ramp. Shared provider request caps remain unchanged. */
final class SmartCacheAdaptivePolicy {
    private static final long WINDOW_MS=8_000L;
    private int target, ceiling, successes, failures, trialFrom;
    private long windowStart=-1, latencySum, baselineRate, baselineLatency;
    private boolean trial, backingOff;
    static int deviceCeiling(int cores,long ramMiB,boolean lowRam){
        if(lowRam||cores<4||ramMiB<3500)return 3;
        if(cores<6||ramMiB<5500)return 6;
        if(ramMiB<7500)return 8;
        return GalleryIndexQueue.MAX_ACTIVE;
    }
    static int safetyLimit(int ceiling,boolean charging,boolean playback,int thermal,boolean lowMemory,boolean veryLowMemory){
        if(thermal>=4)return 0;
        if(veryLowMemory||thermal>=3)return 1;
        if(playback)return thermal>=2||lowMemory?1:Math.min(2,ceiling);
        if(lowMemory)return Math.min(2,ceiling);
        if(thermal>=2)return Math.min(3,ceiling);
        if(!charging)return Math.min(4,ceiling);
        if(thermal==1)return Math.min(6,ceiling);
        return ceiling;
    }
    int update(long now,int deviceCap,int safe,boolean canRamp){
        if(safe<=0){reset(now,0,safe);return 0;}
        int start=Math.min(safe,deviceCap<=3?2:deviceCap<=6?4:6);
        if(!canRamp){reset(now,safe,safe);return safe;}
        if(windowStart<0||safe!=ceiling||target<=0){reset(now,start,safe);return target;}
        long elapsed=now-windowStart;
        if(elapsed<WINDOW_MS)return target;
        long rate=successes*WINDOW_MS/Math.max(1,elapsed);
        long latency=successes==0?0:latencySum/successes;
        boolean enough=successes>=4;
        boolean failing=failures>=3&&failures>successes/4;
        if(failing){
            target=Math.max(1,trial?trialFrom:target-2);trial=false;backingOff=true;
        }else if(trial&&enough&&baselineRate>=4&&
                (rate*100<baselineRate*85||latency>Math.max(1500,baselineLatency*2))){
            target=trialFrom;trial=false;backingOff=true;
        }else if(backingOff){
            // Hold for one healthy observation window before another bounded probe.
            backingOff=false;
        }else if(target<safe){
            // Sparse or slow results alone are not evidence of resource pressure.
            trialFrom=target;baselineRate=rate;baselineLatency=latency;
            target=Math.min(safe,target+2);trial=true;
        }else trial=false;
        windowStart=now;successes=failures=0;latencySum=0;
        return target;
    }
    boolean backingOff(){return backingOff;}
    void sample(boolean success,long millis){
        if(windowStart<0||target<=0)return;
        if(success){successes++;latencySum+=Math.max(0,millis);}else failures++;
    }
    private void reset(long now,int value,int cap){
        if(windowStart>=0&&target==value&&ceiling==cap&&!trial&&!backingOff)return;
        windowStart=now;target=value;ceiling=cap;successes=failures=0;latencySum=0;
        trial=false;backingOff=false;baselineRate=baselineLatency=0;trialFrom=0;
    }
}
