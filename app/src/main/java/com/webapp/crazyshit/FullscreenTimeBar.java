package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import androidx.core.graphics.ColorUtils;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.DefaultTimeBar;
import androidx.media3.ui.TimeBar;

/** Keep Media3's seek, key, fine-drag, buffer and accessibility behavior. */
@UnstableApi
public final class FullscreenTimeBar extends DefaultTimeBar {
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float unit;
    private boolean dragging, cinema;
    private long duration, position, target;
    private int accent;

    public FullscreenTimeBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        unit = getResources().getDisplayMetrics().density;
        halo.setStrokeCap(Paint.Cap.ROUND);
    }

    void enhance() {
        if (cinema) return;
        cinema = true;
        accent = AppearanceTheme.accent(getContext());
        setPlayedColor(accent);
        setScrubberColor(accent);
        setUnplayedColor(0x61ffffff);
        setBufferedColor(0xbaffffff);
        addListener(new TimeBar.OnScrubListener() {
            public void onScrubStart(TimeBar bar, long ms) {
                dragging = true;
                target = ms;
                invalidate();
            }
            public void onScrubMove(TimeBar bar, long ms) { target = ms; invalidate(); }
            public void onScrubStop(TimeBar bar, long ms, boolean canceled) {
                dragging = false;
                invalidate();
            }
        });
    }

    @Override public void setLayoutParams(ViewGroup.LayoutParams params) {
        if (params instanceof LinearLayout.LayoutParams)
            ((LinearLayout.LayoutParams) params).bottomMargin = 0;
        super.setLayoutParams(params);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        // The portrait player has a downward minimize gesture. Keep the entire seek drag here.
        boolean handled = super.onTouchEvent(event);
        if (handled && event.getActionMasked() == MotionEvent.ACTION_DOWN && getParent() != null)
            getParent().requestDisallowInterceptTouchEvent(true);
        return handled;
    }

    @Override public void setDuration(long value) { duration = value; super.setDuration(value); }
    @Override public void setPosition(long value) { position = value; super.setPosition(value); }

    @Override public void onDraw(Canvas canvas) {
        if (cinema && duration > 0) {
            float f = Math.max(0f, Math.min(1f, (dragging ? target : position) / (float) duration));
            float start = getPaddingLeft() + 7 * unit;
            float end = start + f * Math.max(0, getWidth() - start - getPaddingRight() - 7 * unit);
            float y = getHeight() / 2f;
            halo.setColor(ColorUtils.setAlphaComponent(accent, dragging ? 85 : 37));
            halo.setStrokeWidth(unit * (dragging ? 10 : 5));
            canvas.drawLine(start, y, end, y, halo);
            canvas.drawCircle(end, y, unit * (dragging ? 12 : 7), halo);
            if (dragging) {
                halo.setColor(accent);
                halo.setStrokeWidth(5 * unit);
                canvas.drawLine(start, y, end, y, halo);
            }
        }
        super.onDraw(canvas);
    }
}
