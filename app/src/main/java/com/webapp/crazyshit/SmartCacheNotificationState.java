package com.webapp.crazyshit;

/** Pure active-queue summary; unknown totals never masquerade as real percentages. */
final class SmartCacheNotificationState {
    int active, known, waiting, blocked, refreshing, items, ready, total, observedReady;
    String reason="";
    boolean mixedReasons;
    void add(String status,String detail,boolean refresh,int count,int previews,int expected){
        if(!GalleryIndexQueue.active(status))return;
        active++;items+=Math.max(0,count);observedReady+=Math.max(0,Math.min(previews,Math.max(0,expected)));
        if(refresh)refreshing++;
        if("Waiting".equals(status)){
            waiting++;
            if(detail.startsWith("Waiting for")||"Preparation paused".equals(detail)){
                blocked++;
                if(reason.isEmpty())reason=detail;
                else if(!reason.equals(detail))mixedReasons=true;
            }
        }
        if("Preparing thumbnails".equals(status)&&expected>0){
            known++;total+=expected;ready+=Math.max(0,Math.min(previews,expected));
        }
    }
    static boolean running(String status){return "Fetching".equals(status)||"Preparing thumbnails".equals(status);}
    static String completionHeading(String status,int items){
        if("Failed".equals(status))return "Gallery preparation failed";
        if("Ready".equals(status))return "Gallery ready to browse";
        return SmartCachePresentation.browsable(status,items)?"Gallery available to browse":"Gallery preparation finished";
    }
    boolean determinate(){return active>0&&known==active&&total>0;}
    boolean allBlocked(){return active>0&&blocked==active;}
    int percent(){return determinate()?SmartCachePresentation.percent(ready,total):-1;}
    String waitReason(){return mixedReasons?"Waiting to resume":reason;}
}
