package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.View;
import androidx.core.graphics.ColorUtils;

/** Lightweight theme-aware wavy progress. No animator or work when detached. */
final class SmartCacheProgressView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Rect visible = new Rect();
    private float fraction = -1;
    private boolean moving;
    SmartCacheProgressView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStyle(Paint.Style.STROKE);
    }
    void setProgress(float value, boolean animate) {
        if (fraction == value && moving == animate) return;
        fraction = value;
        moving = animate;
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float d = getResources().getDisplayMetrics().density;
        float left = d * 2, right = getWidth() - d * 2, y = getHeight() / 2f;
        if (right <= left) return;
        int accent = AppearanceTheme.accent(getContext());
        paint.setStrokeWidth(2.5f * d);
        paint.setColor(ColorUtils.setAlphaComponent(accent, 45));
        canvas.drawLine(left, y, right, y, paint);
        boolean animate = moving && ZeroChillMotion.animationsEnabled(getContext())
                && isShown() && getWindowVisibility() == VISIBLE && getLocalVisibleRect(visible);
        float phase = animate ? (SystemClock.uptimeMillis() % 1000L) / 1000f * (float)(Math.PI * 2) : 0;
        float start = left, end = right;
        if (fraction >= 0) end = left + (right - left) * fraction;
        else if (!moving) end = left;
        else {
            float segment = (right - left) * .35f;
            float travel = animate ? (float)(.5 + .5 * Math.sin(phase - Math.PI / 2)) : .5f;
            start = left + (right - left - segment) * travel;
            end = start + segment;
        }
        paint.setColor(accent);
        if (end > start) {
            path.reset();
            float amp = moving ? Math.min(d * 2f, getHeight() / 4f) : 0;
            for (float x = start; x < end; x += Math.max(1f, d * 2)) {
                float wave = y + amp * (float)Math.sin((x - start) / (d * 4) - phase);
                if (x == start) path.moveTo(x, wave); else path.lineTo(x, wave);
            }
            path.lineTo(end, y + amp * (float)Math.sin((end - start) / (d * 4) - phase));
            canvas.drawPath(path, paint);
        }
        if (animate) postInvalidateDelayed(33);
    }
    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visible) invalidate();
    }
}
