package com.webapp.crazyshit;

/** Measures elapsed foreground playing time from media progress, independent of playback speed. */
final class ForegroundPlaybackTime {
    private static final long REQUIRED_MS = 5_000L;
    private static final long MAX_SAMPLE_GAP_MS = 1_500L;
    private long lastTime = -1L;
    private long lastPosition;
    private float lastSpeed;
    private double playedTime;

    void sample(long time, long position, float speed) {
        if (lastTime >= 0 && speed > 0f && speed == lastSpeed) {
            long elapsed = time - lastTime;
            double progress = (position - lastPosition) / (double) speed;
            if (elapsed > 0 && elapsed <= MAX_SAMPLE_GAP_MS
                    && progress > 0 && progress <= elapsed + 250L) {
                playedTime += Math.min(elapsed, progress);
            }
        }
        lastTime = time;
        lastPosition = position;
        lastSpeed = speed;
    }

    void interrupt() { lastTime = -1L; }
    void reset() { interrupt(); playedTime = 0; }
    boolean qualified() { return playedTime >= REQUIRED_MS; }
}
