package com.webapp.crazyshit;

import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.ScrollView;

/** Profile-only scroll host: let one axis own each gesture started in the pager. */
final class ProfileScrollView extends ScrollView {
    enum Axis { UNDECIDED, HORIZONTAL, VERTICAL }

    private final int slop;
    private final int[] pagerLocation = new int[2];
    private MemberProfilePanel pager;
    private boolean pagingRegion;
    private float downX, downY;
    private Axis axis = Axis.UNDECIDED;

    ProfileScrollView(Context context) {
        super(context);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    void setPager(MemberProfilePanel value) { pager = value; }
    void clearPager(MemberProfilePanel value) {
        if (pager == value) pager = null;
    }

    static Axis classify(float dx, float dy, int slop) {
        float x = Math.abs(dx), y = Math.abs(dy);
        if (Math.max(x, y) <= slop) return Axis.UNDECIDED;
        if (x > y * 1.35f) return Axis.HORIZONTAL;
        // A diagonal drag defaults to scrolling, not changing the tab.
        if (y >= x || Math.max(x, y) >= 2f * slop) return Axis.VERTICAL;
        return Axis.UNDECIDED;
    }

    private boolean inPager(MotionEvent event) {
        if (pager == null || !pager.isShown() || pager.getWidth() == 0) return false;
        pager.getLocationOnScreen(pagerLocation);
        float x = event.getRawX() - pagerLocation[0], y = event.getRawY() - pagerLocation[1];
        return x >= 0 && x < pager.getWidth() && y >= 0 && y < pager.getHeight();
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pagingRegion = inPager(event);
            axis = Axis.UNDECIDED;
            downX = event.getRawX();
            downY = event.getRawY();
            // Preserve the native tap-to-stop-fling behavior. Otherwise the
            // parent must wait to determine the dominant axis before claiming.
            boolean intercepted = super.onInterceptTouchEvent(event);
            if (intercepted) axis = Axis.VERTICAL;
            return intercepted;
        }
        if (pagingRegion && action == MotionEvent.ACTION_MOVE) {
            if (axis == Axis.UNDECIDED)
                axis = classify(event.getRawX() - downX, event.getRawY() - downY, slop);
            if (axis != Axis.VERTICAL) return false;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            pagingRegion = false;
            axis = Axis.UNDECIDED;
        }
        return super.onInterceptTouchEvent(event);
    }

    @Override protected void onScrollChanged(int x, int y, int oldX, int oldY) {
        super.onScrollChanged(x, y, oldX, oldY);
        if (pager != null) pager.onProfileScroll();
    }
}
