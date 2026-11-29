package com.webapp.crazyshit;

/** Conservative, process-local ramp. Never raises shared provider request caps. */
final class SmartCacheAdaptivePolicy {
    private static final long WINDOW_MS=30_000L;
    private int target, ceiling, successes, failures;
    private long windowStart=-1, latencySum;
    private long baselineRate, baselineLatency;
    private boolean trial;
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
        if(!charging)return Math.min(3,ceiling);
        if(thermal==1)return Math.min(6,ceiling);
        return ceiling;
    }
    int update(long now,int deviceCap,int safe,boolean canRamp){
        if(safe<=0){reset(now,0,safe);return 0;}
        int start=Math.min(safe,deviceCap<=3?2:deviceCap<=6?3:6);
        if(!canRamp){reset(now,safe,safe);return safe;}
        if(windowStart<0||safe!=ceiling||target<=0){
            reset(now,start,safe);return target;
        }
        long elapsed=now-windowStart;
        if(elapsed<WINDOW_MS)return target;
        long rate=successes*WINDOW_MS/Math.max(1,elapsed);
        long latency=successes==0?0:latencySum/successes;
        boolean healthy=successes>=4&&failures<=Math.max(1,successes/4);
        if(failures>=3&&failures>successes/4){
            target=Math.max(1,target-2);trial=false;baselineRate=0;
        }else if(trial){
            // Revert if aggregate useful work fell materially or successful operations slowed sharply.
            if(!healthy||rate*100<baselineRate*85||latency>Math.max(1500,baselineLatency*2)){
                target=Math.max(1,target-2);trial=false;baselineRate=0;
                windowStart=now+WINDOW_MS;successes=failures=0;latencySum=0;return target;
            }
            trial=false;
        }else if(healthy&&target<safe){
            baselineRate=rate;baselineLatency=latency;target=Math.min(safe,target+2);trial=true;
        }
        windowStart=now;successes=failures=0;latencySum=0;
        return target;
    }
    void sample(boolean success,long millis){
        if(windowStart<0||target<=0)return;
        if(success){successes++;latencySum+=Math.max(0,millis);}else failures++;
    }
    private void reset(long now,int value,int cap){
        if(windowStart>=0&&target==value&&ceiling==cap&&!trial)return;
        windowStart=now;target=value;ceiling=cap;successes=failures=0;latencySum=0;trial=false;baselineRate=baselineLatency=0;
    }
}
