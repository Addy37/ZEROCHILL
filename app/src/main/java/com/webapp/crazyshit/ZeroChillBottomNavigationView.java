package com.webapp.crazyshit;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import com.google.android.material.bottomnavigation.BottomNavigationView;

/** Compatibility/navigation owner. Square's Compose stack owns all visible pixels. */
final class ZeroChillBottomNavigationView extends BottomNavigationView {
    interface OnNavigationDragListener {
        boolean onNavigationDragStart();
        void onNavigationDragBy(float deltaPageFraction);
        void onNavigationDragEnd(boolean canceled);
    }
    static final int[] PAGE_NAV_IDS = {2, 4, 3, 6};
    private float pagerPosition;
    private float collapseProgress;
    private boolean collapsedTarget;
    private ValueAnimator collapseAnimator;
    private OnNavigationDragListener navigationDragListener;
    private SquareNavigationBridge bridge;
    private ViewPageBackdrop pageBackdrop;
    private boolean libraryUnread;
    private boolean dragging;
    private boolean pagerInMotion;
    private ValueAnimator downloadAnimator;
    private int downloadHeight;
    private int downloadTarget;
    private int downloadFullHeight;
    private String downloadLabel;
    private DockItem currentItem;
    private boolean downloadComplete;
    private boolean cacheIndicator;

    void setCacheIndicator(boolean value) {
        if (cacheIndicator == value) return;
        cacheIndicator = value;
        updateBridge();
    }

    void dispatchDockAction(DockItem item, Runnable action) {
        if (currentItem == item && downloadTarget > 0 && action != null) action.run();
        else if (action != null) ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.DOCK, ZeroChillDiagnostics.Event.STALE_ACTION);
    }

    ZeroChillBottomNavigationView(Context context) {
        super(context);
        setMinimumHeight(0);
        setClipChildren(false);
        setClipToPadding(false);
        setPadding(0, 0, 0, 0);
    }

    @Override protected void onAttachedToWindow() {
        if (bridge == null) bridge = new SquareNavigationBridge(this);
        bridge.attach();
        super.onAttachedToWindow();
        updateBridge();
        updateDownloadBridge();
    }

    @Override protected void onMeasure(int width, int height) {
        // Retain Material's menu/check state API without rendering its legacy hierarchy.
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (!(child instanceof androidx.compose.ui.platform.ComposeView)) child.setVisibility(GONE);
        }
        setBackground(null);
        setElevation(0f);
        setPadding(0, 0, 0, 0);
        super.onMeasure(width, height);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        // Focus Mode hides the navigation shell with alpha so its layout footprint stays
        // stable. Reject the hidden sibling before child dispatch so the parent can
        // deliver the same touch to Focus Mode controls underneath it.
        if (getAlpha() <= 0.01f) {
            if (dragging) endSquareDrag(true);
            return false;
        }
        return super.dispatchTouchEvent(event);
    }

    @Override public WindowInsets dispatchApplyWindowInsets(WindowInsets insets) {
        // The outer shell alone owns real system clearance. No synthetic Material gutter.
        if (bridge != null) bridge.dispatchInsets();
        return insets;
    }

    void setPageBackdrop(ViewPageBackdrop backdrop) {
        pageBackdrop = backdrop;
        updateBridge();
    }
    void setLibraryUnread(boolean unread) { libraryUnread = unread; updateBridge(); }
    void setPagerPosition(float position) {
        pagerPosition = Math.max(0f, Math.min(3f, position));
        updateBridge();
    }
    void setPagerInMotion(boolean moving, int currentItem) {
        pagerInMotion = moving;
        if (!moving) setPagerPosition(currentItem);
        else updateBridge();
    }
    void refreshItemColors() { updateBridge(); }
    void setOnNavigationDragListener(OnNavigationDragListener listener) { navigationDragListener = listener; }
    boolean startSquareDrag() {
        dragging = navigationDragListener != null && navigationDragListener.onNavigationDragStart();
        return dragging;
    }
    void dragSquareBy(float fraction) {
        if (dragging && navigationDragListener != null) navigationDragListener.onNavigationDragBy(fraction);
    }
    void endSquareDrag(boolean canceled) {
        if (dragging && navigationDragListener != null) navigationDragListener.onNavigationDragEnd(canceled);
        dragging = false;
        updateBridge();
    }
    void selectSquareTab(int index) { setSelectedItemId(PAGE_NAV_IDS[index]); }

    void setCollapsed(boolean collapsed, boolean animated) {
        float target = collapsed ? 1f : 0f;
        if (collapsedTarget == collapsed && (collapseAnimator != null || Math.abs(collapseProgress - target) < .001f)) return;
        collapsedTarget = collapsed;
        if (collapseAnimator != null) collapseAnimator.cancel();
        if (!animated || !ZeroChillMotion.animationsEnabled(getContext())) {
            collapseAnimator = null;
            collapseProgress = target;
            reapplyCurrentGeometry();
            return;
        }
        collapseAnimator = ValueAnimator.ofFloat(collapseProgress, target);
        collapseAnimator.setDuration(210L);
        collapseAnimator.setInterpolator(new DecelerateInterpolator());
        collapseAnimator.addUpdateListener(animation -> {
            collapseProgress = (float) animation.getAnimatedValue();
            reapplyCurrentGeometry();
        });
        collapseAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) { collapseAnimator = null; }
        });
        collapseAnimator.start();
    }
    /** Grow into the page, not into its measured viewport. The dock's lower edge stays fixed. */
    void showDownload(String label, int percent, boolean complete, boolean cancellable,
                      boolean cancelEnabled, Runnable cancelAction, boolean animated) {
        showItem(label == null ? null : new DockItem(label, percent,
                cancellable ? "Cancel" : null, cancelEnabled ? cancelAction : null,
                null, null, null, null), complete, animated);
    }

    void showItem(DockItem item, boolean complete, boolean animated) {
        currentItem = item;
        downloadComplete = complete;
        String label = item == null ? null : item.title;
        downloadLabel = label;
        int target = label == null ? 0 : dp(Math.max(44f,
                36f * getResources().getConfiguration().fontScale + 12f));
        if (target > 0) downloadFullHeight = target;
        if (downloadTarget != target || (!animated && downloadHeight != target)) {
            downloadTarget = target;
            if (downloadAnimator != null) {
                ValueAnimator old = downloadAnimator;
                downloadAnimator = null;
                old.cancel();
            }
            if (!animated || !ZeroChillMotion.animationsEnabled(getContext()) || target == downloadHeight) {
                applyDownloadHeight(target);
            } else {
                ValueAnimator animator = ValueAnimator.ofInt(downloadHeight, target);
                downloadAnimator = animator;
                animator.setDuration(ZeroChillMotion.STANDARD_MS);
                animator.setInterpolator(ZeroChillMotion.EASE_OUT);
                animator.addUpdateListener(a -> applyDownloadHeight((Integer) a.getAnimatedValue()));
                animator.addListener(new android.animation.AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(android.animation.Animator a) {
                        if (downloadAnimator == a) {
                            downloadAnimator = null;
                            applyDownloadHeight(target);
                        }
                    }
                });
                animator.start();
            }
        }
        if (target == 0 && downloadHeight == 0) downloadLabel = null;
        updateDownloadBridge();
    }

    private void applyDownloadHeight(int height) {
        int delta = height - downloadHeight;
        downloadHeight = height;
        ViewGroup.LayoutParams raw = getLayoutParams();
        if (delta != 0 && raw instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) raw;
            // Preserve the exact previous base height and margins, including the
            // initial uncollapsed geometry, rather than rebuilding the shell.
            params.height += delta;
            params.topMargin -= delta;
            setLayoutParams(params);
        }
        if (height == 0 && downloadTarget == 0) downloadLabel = null;
        updateDownloadBridge();
    }

    private void updateDownloadBridge() {
        if (bridge != null) bridge.updateDownload(currentItem, downloadComplete,
                downloadHeight, Math.max(downloadHeight, downloadFullHeight));
    }

    int downloadExtensionHeight() { return downloadHeight; }
    String downloadLabelForTest() { return downloadLabel; }

    void reapplyCurrentGeometry() {
        ViewGroup.LayoutParams raw = getLayoutParams();
        if (raw instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) raw;
            int height = dp(61f + (50f - 61f) * collapseProgress) + downloadHeight;
            int side = dp(16f + (60f - 16f) * collapseProgress);
            if (params.height != height || params.leftMargin != side || params.rightMargin != side ||
                    params.topMargin != -height - dp(8) || params.bottomMargin != dp(8)) {
                params.height = height;
                params.setMargins(side, -height - dp(8), side, dp(8));
                setLayoutParams(params);
            }
        }
        setPadding(0, 0, 0, 0);
        updateBridge();
    }
    private void updateBridge() {
        if (bridge != null) bridge.update(pageBackdrop, pagerPosition, pagerInMotion, collapseProgress, libraryUnread, cacheIndicator);
    }
    boolean isCollapsedForTest() { return collapsedTarget; }
    float collapseProgressForTest() { return collapseProgress; }
    float pagerPositionForTest() { return pagerPosition; }
    void setCollapseProgressForTest(float progress) {
        if (collapseAnimator != null) collapseAnimator.cancel();
        collapseAnimator = null;
        collapseProgress = Math.max(0f, Math.min(1f, progress));
        collapsedTarget = collapseProgress == 1f;
        reapplyCurrentGeometry();
    }
    RectF selectedCapsuleBoundsForTest() {
        float width = (getWidth() - dp(8)) / 4f;
        return new RectF(dp(4) + pagerPosition * width, dp(4) + downloadHeight,
                dp(4) + (pagerPosition + 1) * width, getHeight() - dp(4));
    }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    @Override protected void onDetachedFromWindow() {
        showDownload(null, -1, false, false, false, null, false);
        if (collapseAnimator != null) collapseAnimator.cancel();
        collapseAnimator = null;
        endSquareDrag(true);
        if (bridge != null) bridge.detach();
        super.onDetachedFromWindow();
    }
}
