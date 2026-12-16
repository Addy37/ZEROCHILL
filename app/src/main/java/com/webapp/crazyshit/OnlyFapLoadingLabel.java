package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.TextView;

/** Short, draw-only shelf skeleton. One retry target replaces it on failure. */
final class OnlyFapLoadingLabel extends TextView {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private long started;
    private boolean motion;

    OnlyFapLoadingLabel(Context context) {
        super(context);
        setTextSize(13);
        setMinimumHeight(dp(48));
        setText("Loading creators…");
        setState(false, false);
    }

    void setState(boolean retry, boolean active) {
        setGravity(retry ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        setTextColor(retry ? AppearanceTheme.accent(getContext()) : AppearanceTheme.secondaryText(getContext()));
        setBackground(retry ? BrowseUi.rounded(getContext(), 0xff191325, 12) : null);
        setPadding(dp(8), dp(12), dp(8), dp(retry ? 12 : 140));
        started = SystemClock.uptimeMillis();
        motion = active && !retry && ZeroChillMotion.animationsEnabled(getContext());
        invalidate();
    }

    void stopMotion() { motion = false; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (isClickable()) return;
        long elapsed = SystemClock.uptimeMillis() - started;
        boolean pulse = motion && elapsed < 4000;
        int top = getHeight() - dp(128);
        for (int x = 0; x < getWidth(); x += dp(98)) {
            float wave = pulse ? (float) Math.sin(elapsed * .0047 - x / (float) dp(98)) : 0;
            paint.setColor(0xffb875ff);
            paint.setAlpha(31 + Math.round(wave * 12));
            canvas.drawRoundRect(x, top, x + dp(88), getHeight(), dp(8), dp(8), paint);
        }
        if (pulse) postInvalidateDelayed(40);
    }

    private int dp(int value) { return BrowseUi.dp(getContext(), value); }
}
