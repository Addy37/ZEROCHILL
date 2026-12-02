package com.webapp.crazyshit;

/** One plain-language presentation policy for every Smart Cache surface. */
final class SmartCachePresentation {
    private SmartCachePresentation() {}
    static String label(String status, String detail, boolean paused, boolean refreshing, int ready, int total) {
        if (GalleryIndexQueue.active(status)) {
            if ("Cancelling".equals(status)) return "Stopping";
            if (paused) return "Paused";
            if ("Preparation paused".equals(detail)) return "Waiting to resume preparation";
            if ("Waiting".equals(status)) return detail.isEmpty() || "Waiting for preparation slot".equals(detail) || "Waiting for Android to start preparation".equals(detail) ? "Queued" : detail;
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
    /** Coverage is separate from whether a gallery is browsable. */
    static String coverage(android.content.Context context, CreatorGallerySpec spec, String key,
            org.json.JSONObject task, long now) {
        if (SmartCacheAutomation.manuallyExcluded(context, key)) return "Manually excluded";
        if (GalleryIndexWorker.active(task)) return "Preparing";
        if (task != null && "Ready".equals(task.optString("status")) && GalleryIndexWorker.fullyPrepared(task))
            return "Fully prepared";
        if (OnlyFapCreatorResults.unresolved(spec.item) || !SmartCacheAutomation.eligible(spec.profileHint, spec.seedUrls)
                || (task != null && task.optBoolean("unsupported"))) return "Unsupported";
        if (task == null) return "Awaiting preparation";
        if (task.optBoolean("sourceUnavailable")) return "Temporarily unavailable";
        return "Needs repair or retry";
    }

    static String coverageReason(android.content.Context context, CreatorGallerySpec spec, org.json.JSONObject task,
            String status, long now) {
        switch (status) {
            case "Manually excluded": return "Removed or stopped manually. Rescan this creator to include it again.";
            case "Unsupported":
                if (OnlyFapCreatorResults.unresolved(spec.item)) return "A confirmed creator profile is needed.";
                return task != null && task.optBoolean("unsupported") ? "The source supplies no supported preview artwork."
                        : "This source has no supported creator gallery.";
            case "Awaiting preparation":
                return SmartCacheAutomation.enabled(context, SmartCacheAutomation.FAVORITES)
                        ? "Waiting for an automatic preparation slot." : "Automatic favorite preparation is off.";
            case "Needs repair or retry":
            case "Temporarily unavailable":
                if (task.optBoolean("retriesExhausted")) return "Automatic retries ended. You can try again manually.";
                if (task.optBoolean("coverageLimited")) return "The source or gallery reached its indexing limit.";
                if (task.optLong("retryAt") > now) return "Waiting for the retry cooldown. Saved items remain available.";
                return task.optString("detail");
            default: return "";
        }
    }
    static int processed(int total,int pending,int running) {
        return Math.max(0,Math.min(total,total-Math.max(0,pending)-Math.max(0,running)));
    }
    static float visibleFraction(String status,String progressPhase,int ready,int total,boolean blocked) {
        return blocked||"Waiting".equals(status)?-1f:fraction(progressPhase,ready,total);
    }
    static String favoriteSummary(int prepared,int total) {
        if(total<=0)return "No favorite creators yet";
        return Math.max(0,Math.min(prepared,total))+" of "+total+" favorites fully prepared";
    }
    static String coverageLabel(String status) {
        switch(status) {
            case "Unsupported": return "Not supported by Smart Cache";
            case "Temporarily unavailable": return "Source needs another try";
            case "Needs repair or retry": return "Preparation incomplete";
            case "Manually excluded": return "Skipped by you";
            default: return status;
        }
    }
    static String batchSummary(boolean stopped,boolean paused,int remaining,int completed,int total) {
        if(stopped)return "Scan stopped · "+completed+" of "+total+" completed";
        if(remaining>0)return (paused?"Paused":"Scan in progress")+" · "+remaining+" remaining";
        return "Scan finished · "+completed+" of "+total+" completed";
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
