package com.webapp.crazyshit;

/** Bounded viewport-based presentation budget. Network preparation remains independently limited. */
final class GalleryWorkload {
    private GalleryWorkload() { }
    static int columns(int value) { return Math.max(1, Math.min(8, value)); }

    static int revealCapacity(int columns, int visible, boolean constrained) {
        int normal = Math.min(48, Math.max(columns(columns) * 4, visible));
        return constrained ? Math.max(4, (normal + 1) / 2) : normal;
    }

    static long staggerMs(int columns, boolean constrained) {
        if (constrained) return 50L;
        return Math.max(25L, 50L - (columns(columns) - 1) * 8L);
    }

    static int estimatedScreenTiles(int columns, int width, int height) {
        int cols = columns(columns);
        if (width <= 0 || height <= 0) return Math.min(40, cols * 4);
        // Square placeholders provide a conservative estimate before real tile ratios are known.
        return Math.min(40, Math.max(cols * 2,
                (int) Math.ceil((double) height * cols / width) * cols));
    }

    static int preparationWindow(int columns, int estimatedVisible) {
        return Math.min(48, Math.max(6, estimatedVisible + 2 * columns(columns)));
    }

    // Bound outstanding work rather than the number of prepared items.
    static int continuousPreparationSlots(int columns, int visible, int outstanding,
            boolean constrained) {
        int window = Math.min(24, preparationWindow(columns, visible));
        if (constrained) window = Math.min(window, 8);
        return Math.max(0, window - Math.max(0, outstanding));
    }

    static boolean shouldPrefetchNextPage(int readyCount, int lastVisible, int columns,
            boolean hasPending) {
        return !hasPending && readyCount > 0
                && readyCount - Math.max(0, lastVisible) - 1 <= Math.max(5, columns(columns) * 2);
    }

    static int preparationConcurrency(int columns, boolean constrained) {
        return constrained ? 3 : Math.min(6, Math.max(3, columns(columns) + 1));
    }

    // Keep discovery ahead of the validated tail, with a finite metadata runway.
    static boolean shouldPrefetchCreatorPage(int ready, int pending, int last,
            int columns, int screenTiles) {
        if (ready == 0 && pending == 0) return false;
        int ahead = Math.max(0, ready - last - 1);
        int lead = Math.max(columns(columns) * 2, Math.min(40, screenTiles));
        return ahead <= lead && (long) ahead + pending <= lead + Math.max(5, lead / 2);
    }

    static int lookAhead(int columns, int screenTiles, float screensPerSecond,
            long preparationMs, boolean constrained) {
        int row = columns(columns);
        int screen = Math.max(row * 2, Math.min(40, screenTiles));
        if (constrained) return Math.min(12, screen);
        if (preparationMs > 650L) return Math.min(24, screen);
        int target = Math.round(screen * (2f + Math.min(1f, Math.abs(screensPerSecond) / 2f)));
        return Math.min(96, target);
    }

    static int viewportPriority(int position, int first, int last, int direction,
            int ahead, int recent) {
        if (position >= first && position <= last) return position - first;
        int distance = position < first ? first - position : position - last;
        boolean approaching = direction < 0 ? position < first : position > last;
        if (approaching && distance <= ahead) return 100 + distance;
        if (distance <= recent) return 200 + distance;
        return 1_000;
    }

    static final class FramePressure {
        private long previousFrame;
        private long constrainedUntil;
        private int slowFrames;
        void sample(long nanos, long nowMs) { sample(nanos, nowMs, 32_000_000L); }

        void sample(long nanos, long nowMs, long slowThresholdNs) {
            if (previousFrame != 0L) {
                long delta = nanos - previousFrame;
                if (delta > slowThresholdNs) {
                    if (++slowFrames >= 3) { constrainedUntil = nowMs + 1500L; slowFrames = 0; }
                } else if (delta > 0L) slowFrames = 0;
            }
            previousFrame = nanos;
        }
        boolean constrained(long nowMs) { return nowMs < constrainedUntil; }
        void idle() { previousFrame = 0L; slowFrames = 0; }
    }
}
