package com.webapp.crazyshit;

/** One plain-language presentation policy for every Smart Cache surface. */
final class SmartCachePresentation {
    private SmartCachePresentation() {}
    static String label(String status, String detail, boolean paused, boolean refreshing, int ready, int total) {
        if (GalleryIndexQueue.active(status)) {
            if ("Cancelling".equals(status)) return "Stopping";
            if (paused) return "Paused";
            if ("Preparation paused".equals(detail)) return "Waiting to resume preparation";
            if ("Waiting".equals(status)) return detail.isEmpty() ? "Getting ready" : detail;
            if (detail.startsWith("Waiting for")) return detail;
            if (refreshing) return "Checking for new content";
            if ("Preparing thumbnails".equals(status))
                return total > 0 && ready >= total * .9 ? "Almost ready" : "Loading previews";
            return "Getting ready";
        }
        if ("Ready".equals(status)) return "Ready";
        if ("Partial".equals(status)) return "Couldn’t load · Retry";
        if ("Cancelled".equals(status)) return "Stopped";
        if ("Failed".equals(status)) return "Couldn't get ready";
        return "Prepare gallery";
    }
    static boolean browsable(String status, int items) {
        return !GalleryIndexQueue.active(status) && items > 0;
    }
    static String loaded(int items) {
        return java.text.NumberFormat.getIntegerInstance().format(Math.max(0,items)) + (items == 1 ? " item loaded" : " items loaded");
    }
    /** -1 means unknown; don't display a made-up percentage during discovery. */
    static float fraction(String status, int ready, int total) {
        if ("Ready".equals(status)) return 1f;
        if (!"Preparing thumbnails".equals(status) || total <= 0) return -1f;
        return Math.max(0f, Math.min(1f, ready / (float) total));
    }
    static String found(int items){return java.text.NumberFormat.getIntegerInstance().format(Math.max(0,items))+(items==1?" item found":" items found");}
    static String foundPreviews(int ready){return java.text.NumberFormat.getIntegerInstance().format(Math.max(0,ready))+" previews ready";}
    static String previewCount(int ready,int total){
        java.text.NumberFormat format=java.text.NumberFormat.getIntegerInstance();
        return format.format(Math.max(0,Math.min(ready,total)))+" / "+format.format(Math.max(0,total))+" previews";
    }
    static int percent(int ready,int total) {
        if(total<=0)return -1;
        return (int)Math.min(100L,Math.max(0L,(100L*ready+total/2L)/total));
    }
    static boolean moving(String status, boolean paused) {
        return !paused && ("Fetching".equals(status) || "Preparing thumbnails".equals(status));
    }
}
