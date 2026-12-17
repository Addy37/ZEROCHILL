package com.webapp.crazyshit;

import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import androidx.media3.common.util.UnstableApi;

/** Only the controls move. Neither the player nor its parent participates in drawer layout. */
@UnstableApi
final class ShowsLandscapeMotion {
    private final HorizontalScrollView rail;
    private final LinearLayout actions;
    private final ImageButton toggle;
    private final ShowsFullscreenControls controls;
    private boolean active, available, expanded, showing;

    ShowsLandscapeMotion(HorizontalScrollView rail, LinearLayout actions, ImageButton toggle,
            ShowsFullscreenControls controls) {
        this.rail = rail;
        this.actions = actions;
        this.toggle = toggle;
        this.controls = controls;
        hideSecondaryActions(actions);
        toggle.setOnClickListener(v -> open(!expanded));
        rail.setOnTouchListener((v, event) -> {
            observeTouch(event);
            return false;
        });
        rail.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            if (x != oldX && active && expanded) controls.show();
        });
        for (int i = 0; i < actions.getChildCount(); i++) {
            View action = actions.getChildAt(i);
            Object feedback = action.getTag(R.id.zerochill_motion_installed);
            action.setOnTouchListener((v, event) -> {
                if (feedback instanceof View.OnTouchListener press) press.onTouch(v, event);
                observeTouch(event);
                return false;
            });
        }
    }

    private void observeTouch(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) controls.holdInteraction(true);
        else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
            controls.holdInteraction(false);
    }

    static void hideSecondaryActions(LinearLayout actions) {
        for (int i = 0; i < actions.getChildCount(); i++) {
            View action = actions.getChildAt(i);
            CharSequence description = action.getContentDescription();
            if ("Open comments".contentEquals(description) || "Share video".contentEquals(description))
                action.setVisibility(View.GONE);
        }
    }

    void enter() {
        if (active) return;
        active = true;
        showing = true;
        refresh(false);
    }

    void setAvailable(boolean hasItems) {
        // A later album page can arrive during a swipe. Keep an open queue in place.
        available = hasItems;
        if (!available) expanded = false;
        refresh(false);
    }

    boolean canSwipe() { return active && available && !controls.isScrubbing(); }
    boolean isOpen() { return active && expanded; }

    void open(boolean show) {
        if (!active || !available || show == expanded) return;
        expanded = show;
        ZeroChillUi.tap(toggle);
        controls.show();
        refresh(true);
    }

    void visible(boolean shown) {
        if (!active || showing == shown) return;
        showing = shown;
        if (!shown) expanded = false;
        refresh(true);
    }

    private void refresh(boolean animate) {
        boolean drawer = active && showing && expanded && available;
        toggle.setVisibility(active && available ? View.VISIBLE : View.GONE);
        toggle.setContentDescription(drawer ? "Hide Up next" : "Show Up next");
        toggle.setColorFilter(drawer ? AppearanceTheme.accent(toggle.getContext()) : android.graphics.Color.WHITE);
        controls.setDrawerHeight(drawer ? rail.getLayoutParams().height : 0);
        present(actions, active && showing && !drawer, animate);
        present(rail, drawer, animate);
    }

    private void present(View child, boolean show, boolean animate) {
        child.animate().cancel();
        child.setEnabled(show);
        child.setImportantForAccessibility(show ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        int dy = child == rail ? BrowseUi.dp(child.getContext(), 24) : 0;
        long duration = animate && child.isAttachedToWindow() ? ZeroChillMotion.duration(child.getContext(), 160L) : 0;
        if (!show || duration == 0 || child.getVisibility() == View.VISIBLE) {
            // An invisible action must never steal a tap meant for the video.
            child.setVisibility(show ? View.VISIBLE : View.GONE);
            child.setAlpha(1f);
            child.setTranslationY(0f);
            return;
        }
        child.setAlpha(0f);
        child.setTranslationY(dy);
        child.setVisibility(View.VISIBLE);
        child.animate().alpha(1f).translationY(0).setDuration(duration).start();
    }

    void insets(int left, int right, int bottom) {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) rail.getLayoutParams();
        if (params.bottomMargin != bottom || params.leftMargin != left || params.rightMargin != right) {
            params.bottomMargin = bottom;
            params.leftMargin = left;
            params.rightMargin = right;
            rail.setLayoutParams(params);
        }
        FrameLayout.LayoutParams side = (FrameLayout.LayoutParams) actions.getLayoutParams();
        int inset = right + BrowseUi.dp(actions.getContext(), 16);
        if (side.rightMargin != inset) {
            side.rightMargin = inset;
            actions.setLayoutParams(side);
        }
    }

    void leave() {
        if (!active) return;
        active = showing = expanded = false;
        refresh(false);
    }

    void cancel() { refresh(false); }
}
