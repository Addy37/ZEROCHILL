package com.webapp.crazyshit;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.widget.SeekBar;

/** Native range semantics and fullscreen controls, with a quieter portrait track. */
final class ShitTokSeekBar extends SeekBar {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density = getResources().getDisplayMetrics().density;
    private boolean portrait = true;
    private boolean dragging;
    private float expansion;
    private ValueAnimator transition;

    ShitTokSeekBar(Context context) {
        super(context);
        ink.setStrokeCap(Paint.Cap.ROUND);
    }

    void style(boolean portrait, boolean dragging) {
        if (this.portrait == portrait && this.dragging == dragging) return;
        this.portrait = portrait;
        this.dragging = dragging;
        if (transition != null) transition.cancel();
        float target = dragging ? 1f : 0f;
        if (!portrait || !isShown() || !ZeroChillMotion.animationsEnabled(getContext())) {
            expansion = target;
            invalidate();
            return;
        }
        transition = ValueAnimator.ofFloat(expansion, target);
        transition.setDuration(ZeroChillMotion.QUICK_MS);
        transition.setInterpolator(ZeroChillMotion.EASE_OUT);
        transition.addUpdateListener(a -> {
            expansion = (float) a.getAnimatedValue();
            invalidate();
        });
        transition.start();
    }

    int trackInset() { return Math.round(6 * density); }
    int trackWidth() { return getWidth() - 2 * trackInset(); }

    @Override protected void onDraw(Canvas canvas) {
        if (!portrait) { super.onDraw(canvas); return; }
        float inset = trackInset();
        float y = getHeight() - 8 * density;
        float start = inset, end = getWidth() - inset;
        if (end <= start) return;
        if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) { start = end; end = inset; }
        float x = start + (end - start) * getProgress() / Math.max(1, getMax());
        ink.setStrokeWidth((2 + 4 * expansion) * density);
        ink.setColor(0x60FFFFFF);
        canvas.drawLine(start, y, end, y, ink);
        ink.setColor(getProgressTintList().getDefaultColor());
        if (x != start) canvas.drawLine(start, y, x, y, ink);
        float radius = Math.max(6 * expansion, getThumb().getAlpha() == 0 ? 0 : 3.5f);
        if (radius > 0) {
            canvas.drawCircle(x, y, radius * density, ink);
            ink.setColor(0xFFFFFFFF);
            canvas.drawCircle(x, y, 3 * expansion * density, ink);
        }
    }
}
