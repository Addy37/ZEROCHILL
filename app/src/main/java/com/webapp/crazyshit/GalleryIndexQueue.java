package com.webapp.crazyshit;

/** Pure scheduling and terminal-state policy used by the persisted WorkManager queue. */
final class GalleryIndexQueue {
    static final int MAX_ACTIVE = 6;
    static final int MAX_PREVIEW_REQUESTS = 8;
    static final int MAX_PAGE_REQUESTS = 3;
    static final int MAX_ITEMS = 10000;
    static final int MAX_EMPTY_BATCHES = 6;

    private GalleryIndexQueue() { }

    // Android thermal status: moderate=2, severe=3, critical=4.
    static int previewSlots(boolean interactive, boolean playback, int thermal) {
        if (thermal >= 4) return 0;
        if (playback || thermal >= 3) return 1;
        if (interactive) return 1;
        if (thermal >= 2) return 2;
        return 4;
    }

    // A full or charge-limited battery can still be powered by a connected charger.
    static boolean externalPower(int plugged, boolean managerCharging) {
        return plugged >= 0 ? plugged != 0 : managerCharging;
    }

    static boolean capacityIncreased(int previous, int current) {
        return previous >= 0 && current > previous;
    }

    static int creatorLimit(boolean screenOn, boolean playback, boolean charging, int thermal) {
        if(thermal>=4)return 0;
        if(thermal>=3)return 1;
        if(playback)return thermal>=2?1:2;
        if(thermal>=2)return 2;
        return charging?MAX_ACTIVE:3;
    }
    static int fairPreviewSlots(int desired,int running) {
        return Math.min(desired,Math.max(1,MAX_PREVIEW_REQUESTS/Math.max(1,running)));
    }
    static int chooseLane(int[] counts) {
        int best=0;for(int i=1;i<counts.length;i++)if(counts[i]<counts[best])best=i;return best;
    }
    static boolean admitted(int rank,int limit){return rank>=0&&rank<limit;}
    static long pagePause(boolean interactive, boolean playback, int thermal) {
        return thermal >= 3 || playback ? 1500L : interactive ? 750L : 0L;
    }

    static String blocked(boolean paused, boolean connected, boolean wifiOnly, boolean wifi,
            boolean chargingOnly, boolean charging, boolean protectBattery, boolean lowBattery, int thermal) {
        if (paused) return "Preparation paused";
        if (thermal >= 4) return "Waiting for device to cool";
        if (!connected) return "Waiting for connection";
        if (wifiOnly && !wifi) return "Waiting for Wi-Fi";
        if (chargingOnly && !charging) return "Waiting for charging";
        if (protectBattery && lowBattery && !charging) return "Waiting for battery";
        return "";
    }

    static boolean retryMissing(boolean alreadyRetried, boolean cacheFull, int ready, int total) {
        return !alreadyRetried && !cacheFull && ready < total;
    }

    static int chooseLane(int first, int second) {
        return first <= second ? 0 : 1;
    }

    static boolean active(String status) {
        return "Waiting".equals(status) || "Fetching".equals(status) || "Preparing thumbnails".equals(status)
                || "Cancelling".equals(status);
    }

    static String cancelStatus(boolean workerRunning){return workerRunning?"Cancelling":"Cancelled";}

    static String transition(String previous, String requested) {
        return "Cancelling".equals(previous) || "Cancelled".equals(previous)
                ? "Cancelled" : requested;
    }

    static int stagnantBatches(int previous, int oldCount, int newCount,
            String oldCursor, String newCursor) {
        return oldCount == newCount && java.util.Objects.equals(oldCursor, newCursor)
                ? previous + 1 : 0;
    }

    static boolean stopIndexing(int items, int stagnantBatches) {
        return items >= MAX_ITEMS || stagnantBatches >= MAX_EMPTY_BATCHES;
    }

    static boolean partial(int items, boolean sourceIncomplete) {
        return items >= MAX_ITEMS || sourceIncomplete;
    }
}
