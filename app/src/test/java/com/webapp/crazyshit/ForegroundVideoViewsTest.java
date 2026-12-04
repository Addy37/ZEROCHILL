package com.webapp.crazyshit;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ForegroundVideoViewsTest {
    @Test public void requiresFiveWallClockSecondsEvenAtDoubleSpeed() {
        ForegroundPlaybackTime time = new ForegroundPlaybackTime();
        for (int wall = 0; wall < 5_000; wall += 500) time.sample(wall, 2L * wall, 2f);
        assertFalse(time.qualified());
        time.sample(5_000, 10_000, 2f);
        assertTrue(time.qualified());
    }

    @Test public void waitingAndDiscontinuitiesDoNotCountAsPlayback() {
        ForegroundPlaybackTime time = new ForegroundPlaybackTime();
        for (int wall = 0; wall <= 2_000; wall += 500) time.sample(wall, wall, 1f);
        // A stalled media clock and an unannounced seek do not add playing time.
        time.sample(2_500, 2_000, 1f);
        time.sample(3_000, 30_000, 1f);
        time.interrupt();
        // Buffering, lifecycle pauses, and a foreground restore create fresh sample windows.
        for (int wall = 10_000; wall <= 12_500; wall += 500) time.sample(wall, 30_000 + wall - 10_000, 1f);
        assertFalse(time.qualified());
        time.sample(13_000, 33_000, 1f);
        assertTrue(time.qualified());
    }

    @Test public void accountAndDayChangeClearProgress() {
        ForegroundPlaybackTime time = new ForegroundPlaybackTime();
        for (int wall = 0; wall <= 4_500; wall += 500) time.sample(wall, wall, 1f);
        time.reset();
        time.sample(5_000, 5_000, 1f);
        time.sample(5_500, 5_500, 1f);
        assertFalse(time.qualified());
    }
}
