package com.webapp.crazyshit;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

import java.util.function.BooleanSupplier;

/** A deliberate one-finger pull from the media itself. Pinch, pan, horizontal paging and the dock win. */
final class GalleryDismissLayout extends FrameLayout {
    private final int slop;
    private float x, y;
    private View media, dock;
    private BooleanSupplier available;
    private Runnable close;
    private boolean tracking, dragging, motion;

    GalleryDismissLayout(Context context) {
        super(context);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    void enable(View media, View dock, BooleanSupplier available, Runnable close) {
        this.media = media;
        this.dock = dock;
        this.available = available;
        this.close = close;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (media == null) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                x = event.getX();
                y = event.getY();
                tracking = y > BrowseUi.dp(getContext(), 48)
                        && (dock.getVisibility() != VISIBLE || y < dock.getTop()) && available.getAsBoolean();
                dragging = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!tracking || event.getPointerCount() != 1) return false;
                float dx = Math.abs(event.getX() - x);
                float dy = event.getY() - y;
                if (dx > slop || Math.abs(dy) > slop) {
                    tracking = false;
                    if (dy <= slop || dy <= dx * 2f || !available.getAsBoolean()) return false;
                    dragging = true;
                    motion = ZeroChillMotion.animationsEnabled(getContext());
                    media.animate().cancel();
                    return true;
                }
                break;
            default:
                tracking = false;
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!dragging) return super.onTouchEvent(event);
        float distance = Math.max(0, event.getY() - y);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1) {
            if (motion) media.setTranslationY(distance * .42f);
            return true;
        }
        dragging = false;
        if (action == MotionEvent.ACTION_UP && distance >= Math.max(BrowseUi.dp(getContext(), 84),
                getHeight() * .15f) && available.getAsBoolean()) {
            media.setTranslationY(0f);
            close.run();
        } else if (motion) media.animate().translationY(0f).setDuration(135L).start();
        return true;
    }
}
