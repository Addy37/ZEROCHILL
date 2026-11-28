package com.webapp.crazyshit;

/** Standalone checks: no Android runtime or external dependencies required. */
public final class GalleryIndexQueueChecks {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    public static void main(String[] args) {
        check(GalleryIndexQueue.MAX_ACTIVE == 2);
        check(GalleryIndexQueue.previewSlots(false, false, 0) == 4);
        check(GalleryIndexQueue.previewSlots(true, false, 0) == 1);
        check(GalleryIndexQueue.previewSlots(false, true, 0) == 1);
        check(GalleryIndexQueue.previewSlots(false, false, 2) == 2);
        check(GalleryIndexQueue.previewSlots(false, false, 3) == 1);
        check(GalleryIndexQueue.previewSlots(false, false, 4) == 0);
        check(GalleryIndexQueue.pagePause(false, false, 0) == 0);
        check(GalleryIndexQueue.pagePause(true, false, 0) > 0);
        check(GalleryIndexQueue.pagePause(false, true, 0) > 0);
        check(GalleryIndexQueue.blocked(false, true, true, true, false, false, true, false, 0).isEmpty());
        check(GalleryIndexQueue.blocked(true, true, true, true, false, false, true, false, 0).equals("Preparation paused"));
        check(GalleryIndexQueue.blocked(false, true, true, false, false, false, true, false, 0).equals("Waiting for Wi-Fi"));
        check(GalleryIndexQueue.blocked(false, true, false, false, true, false, true, false, 0).equals("Waiting for charging"));
        check(GalleryIndexQueue.blocked(false, true, false, false, false, false, true, true, 0).equals("Waiting for battery"));
        check(GalleryIndexQueue.blocked(false, true, false, false, false, true, true, true, 0).isEmpty());
        check(GalleryIndexQueue.blocked(false, true, false, false, false, true, false, false, 4).equals("Waiting for device to cool"));
        check(GalleryIndexQueue.retryMissing(false, false, 8, 10));
        check(!GalleryIndexQueue.retryMissing(true, false, 8, 10));
        check(!GalleryIndexQueue.retryMissing(false, true, 8, 10));
        check(!GalleryIndexQueue.retryMissing(false, false, 10, 10));
        check(GalleryIndexQueue.chooseLane(0, 0) == 0);
        check(GalleryIndexQueue.chooseLane(1, 0) == 1);
        check(GalleryIndexQueue.chooseLane(1, 1) == 0);
        check(GalleryIndexQueue.chooseLane(2, 1) == 1);
        check(GalleryIndexQueue.active("Waiting"));
        check(GalleryIndexQueue.active("Fetching"));
        check(GalleryIndexQueue.active("Preparing thumbnails"));
        check(!GalleryIndexQueue.active("Ready"));
        check(GalleryIndexQueue.active("Cancelling"));
        check(!GalleryIndexQueue.active("Cancelled"));
        check(!GalleryIndexQueue.active("Indexed"));
        check(!GalleryIndexQueue.active("Partial"));
        check(!GalleryIndexQueue.active("Failed"));
        check(GalleryIndexQueue.transition("Cancelling", "Indexed").equals("Cancelled"));
        check(GalleryIndexQueue.transition("Cancelled", "Fetching").equals("Cancelled"));
        check(GalleryIndexQueue.transition("Fetching", "Indexed").equals("Indexed"));
        check(!GalleryIndexQueue.stopIndexing(544, 5));
        check(GalleryIndexQueue.stopIndexing(544, 6));
        check(GalleryIndexQueue.stopIndexing(10000, 0));
        check(!GalleryIndexQueue.partial(544, false));
        check(GalleryIndexQueue.partial(544, true));
        check(GalleryIndexQueue.partial(10000, false));
        check(GalleryIndexQueue.stagnantBatches(5, 544, 544, "page1", "page2") == 0);
        check(GalleryIndexQueue.stagnantBatches(5, 544, 544, "page2", "page2") == 6);
        check(GalleryIndexQueue.stagnantBatches(5, 544, 600, "page2", "page2") == 0);
        check(SmartCachePresentation.label("Fetching", "", false, false, 5, 10).equals("Getting ready"));
        check(SmartCachePresentation.label("Preparing thumbnails", "", false, false, 9, 10).equals("Almost ready"));
        check(SmartCachePresentation.label("Waiting", "Waiting for Wi-Fi", false, false, 0, 0).equals("Waiting for Wi-Fi"));
        check(SmartCachePresentation.label("Fetching", "", true, false, 1, 2).equals("Paused"));
        check(SmartCachePresentation.label("Fetching", "", false, true, 0, 0).equals("Checking for new content"));
        check(SmartCachePresentation.label("Partial", "", false, false, 5, 10).equals("Couldn’t load · Retry"));
        check(SmartCachePresentation.fraction("Fetching", 5, 10) == -1f);
        check(SmartCachePresentation.fraction("Preparing thumbnails", 5, 10) == .5f);
        check(SmartCachePresentation.fraction("Preparing thumbnails", 20, 10) == 1f);
        check(!SmartCachePresentation.moving("Waiting", false));
        check(!SmartCachePresentation.moving("Fetching", true));
        long now=10*SmartCacheAutomationPolicy.DAY;
        check(SmartCacheAutomationPolicy.visits(1,now-1000,now)==1);
        check(SmartCacheAutomationPolicy.visits(1,now-SmartCacheAutomationPolicy.VISIT_GAP,now)==2);
        check(SmartCacheAutomationPolicy.visits(5,now-SmartCacheAutomationPolicy.WEEK-1,now)==1);
        check(SmartCacheAutomationPolicy.frequent(2,now-1000,now));
        check(!SmartCacheAutomationPolicy.frequent(1,now-1000,now));
        check(!SmartCacheAutomationPolicy.frequent(2,now-SmartCacheAutomationPolicy.WEEK-1,now));
        check(SmartCacheAutomationPolicy.due(now-SmartCacheAutomationPolicy.DAY,now));
        check(!SmartCacheAutomationPolicy.due(now-1000,now));
        check(SmartCachePresentation.browsable("Partial",107));
        check(SmartCachePresentation.browsable("Ready",107));
        check(!SmartCachePresentation.browsable("Fetching",107));
        check(!SmartCachePresentation.browsable("Failed",0));
        System.out.println("GalleryIndexQueue checks passed");
    }
}
