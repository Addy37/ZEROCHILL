package com.webapp.crazyshit;

final class SmartCacheAutomationPolicy {
    static final long DAY = 86400000L, WEEK = 7 * DAY, VISIT_GAP = 1800000L;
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
}
