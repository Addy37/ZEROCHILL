package com.webapp.crazyshit;

import java.util.IdentityHashMap;
import java.util.Map;

/** Process-local signal consumed at existing Smart Cache work boundaries. */
final class ShitTokForegroundPlayback {
    enum State { INACTIVE, PAUSED, ACTIVE, WAITING }
    private static final long MAX_HOLD_MS = 5_000;
    private static final long HEALTHY_MS = 1_500;
    private static final Map<ShitTokForegroundPlayback, Long> ACTIVE = new IdentityHashMap<>();
    private static volatile long holdUntil;
    private static volatile boolean active;

    private long waitingSince = -1;
    private long healthySince = -1;
    private long publishedDeadline = -1;

    void update(State state, long now) {
        if (state == State.INACTIVE || state == State.PAUSED) {
            waitingSince = healthySince = -1;
            publish(-1);
            return;
        }
        if (state == State.WAITING) {
            if (waitingSince < 0 || healthySince >= 0 && now - healthySince >= HEALTHY_MS)
                waitingSince = now;
            healthySince = -1;
        } else {
            if (healthySince < 0) healthySince = now;
            if (now - healthySince >= HEALTHY_MS) waitingSince = -1;
        }
        long deadline = waitingSince < 0 ? 0 : waitingSince + MAX_HOLD_MS;
        if (healthySince >= 0) deadline = Math.min(deadline, healthySince + HEALTHY_MS);
        publish(deadline);
    }

    private void publish(long deadline) {
        if (publishedDeadline == deadline) return;
        publishedDeadline = deadline;
        synchronized (ACTIVE) {
            if (deadline < 0) ACTIVE.remove(this);
            else ACTIVE.put(this, deadline);
            long latest = 0;
            for (long value : ACTIVE.values()) latest = Math.max(value, latest);
            holdUntil = latest;
            active = !ACTIVE.isEmpty();
        }
    }

    static boolean isActive() { return active; }
    static boolean shouldYield(long now) { return now < holdUntil; }
}
