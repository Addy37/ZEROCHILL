package com.webapp.crazyshit;

/** Touch geometry for feed switching across the usable video surface. */
final class ShitTokHorizontalSwipe {
    enum Zone { EDGE, CATEGORY, GALLERY }
    enum Intent { UNDECIDED, VERTICAL, HORIZONTAL }

    static Zone zone(float x, float width, float leftEdge, float rightEdge) {
        if (x < leftEdge || x >= width - rightEdge) return Zone.EDGE;
        return Zone.CATEGORY;
    }

    // Only consulted after excluding system gesture insets and explicit action targets.
    static boolean creatorStart(float x, float width) {
        return width > 0 && x >= .75f * width && x < width;
    }

    static Intent intent(float dx, float dy, float slop) {
        float x = Math.abs(dx), y = Math.abs(dy);
        if (y >= x && y > slop) return Intent.VERTICAL;
        if (x > slop && x > y * 1.2f) return Intent.HORIZONTAL;
        return Intent.UNDECIDED;
    }

    static ShitTokCategoryStrip.Tab destination(ShitTokCategoryStrip.Tab[] order,
            ShitTokCategoryStrip.Tab current, float dx) {
        for (int i = 0; i < order.length; i++) {
            if (order[i] != current) continue;
            int target = i - (int) Math.signum(dx);
            if (target != i && target >= 0 && target < order.length) return order[target];
            break;
        }
        return null;
    }

    static float progress(float dx, int direction, float width) {
        return width > 0 ? Math.max(0f, Math.min(1f, direction * dx / width)) : 0f;
    }

    static boolean completes(float progress, float directedVelocity, float flingVelocity) {
        // Require a little travel for a fling and let a decisive reverse fling cancel.
        if (directedVelocity <= -flingVelocity) return false;
        return progress >= .28f || progress >= .08f && directedVelocity >= flingVelocity;
    }

    static long settleDuration(float remainingPx, float velocityTowardTarget, float density) {
        if (remainingPx <= 0f) return 0;
        float speed = Math.max(1_350f * density, velocityTowardTarget);
        return Math.max(48L, Math.min(200L, Math.round(1_000f * remainingPx / speed)));
    }

    // Hermite with zero final speed. A slope in [0, 3] is monotone even after a fast fling.
    static float settleFraction(float t, float initialSlope) {
        float slope = Math.max(0f, Math.min(3f, initialSlope));
        return t * t * (3f - 2f * t) + slope * t * (1f - t) * (1f - t);
    }

    private ShitTokHorizontalSwipe() {}
}
