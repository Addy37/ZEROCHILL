package com.webapp.crazyshit;

final class SmartCacheAutomationPolicy {
    static final long DAY = 86400000L, WEEK = 7 * DAY, VISIT_GAP = 1800000L;
    static final int MAX_ATTEMPTS = 6;
    private static final long RETRY_BASE = 5 * 60 * 1000L;
    private SmartCacheAutomationPolicy() {}
    static int visits(int previous, long last, long now) {
        if (last <= 0 || now < last || now - last > WEEK) return 1;
        return now - last >= VISIT_GAP ? Math.min(10, previous + 1) : previous;
    }
    static boolean frequent(int visits, long last, long now) {
        return visits >= 2 && last > 0 && now >= last && now - last <= WEEK;
    }
    static boolean due(long last, long now) {
        return last > 0 && now >= last && now - last >= DAY;
    }

    static long retryDelay(int attempts, long jitter, long providerDelay) {
        long delay = Math.min(DAY / 2, RETRY_BASE << Math.max(0, Math.min(attempts - 1, 7)));
        return Math.max(delay + Math.floorMod(jitter, delay / 4), Math.min(WEEK, providerDelay));
    }
}
