package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.widget.ImageView;

/** Use the watch history's measured runtime and progress. Unplayed items have neither. */
final class WatchArtwork extends ImageView {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float unit;
    private float progress;
    private final int accent;
    private String badge;

    WatchArtwork(Context c, PlaybackHistoryStore.Item state) {
        super(c);
        unit = getResources().getDisplayMetrics().density;
        accent = AppearanceTheme.accent(c);
        bindHistory(state);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(11 * unit * Math.min(1.4f, getResources().getConfiguration().fontScale));
    }

    void bindHistory(PlaybackHistoryStore.Item state) {
        progress = state == null ? 0 : state.complete ? 1f : state.progressPercent() * .01f;
        String time = state != null && state.durationMs > 0 ? FullscreenPlayerStyle.time(state.durationMs) : "";
        badge = state != null && state.complete ? time.isEmpty() ? "Watched" : "Watched  ·  " + time : time;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (progress > 0) {
            paint.setColor(0x99000000);
            canvas.drawRect(0,h-3*unit,w,h,paint);
            paint.setColor(accent);
            canvas.drawRect(0,h-3*unit,w*progress,h,paint);
        }
        if (badge.isEmpty()) return;
        // On compact shelves leave room for the source logo on the left.
        String label = paint.measureText(badge) > w - 56 * unit && badge.startsWith("Watched")
                ? "Watched" : badge;
        float width = paint.measureText(label);
        float end = w - 8*unit;
        float baseline = 12*unit - paint.ascent();
        float radius = 6*unit;
        paint.setColor(0xd903060a);
        canvas.drawRoundRect(Math.max(0, end-width-12*unit), 8*unit, end,
                baseline+paint.descent()+4*unit, radius, radius, paint);
        paint.setColor(Color.WHITE);
        canvas.drawText(label, Math.max(0, end-width-6*unit), baseline, paint);
    }
}
