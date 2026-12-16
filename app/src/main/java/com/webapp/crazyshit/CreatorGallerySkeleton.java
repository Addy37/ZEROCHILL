package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/** Static gallery-shaped placeholders, shown only until the first media arrives. */
final class CreatorGallerySkeleton extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int columns = 2;

    void setColumns(int count) {
        columns = Math.max(1, count);
        invalidate();
    }

    CreatorGallerySkeleton(Context context) {
        super(context);
        setBackgroundColor(Color.BLACK);
        setVisibility(GONE);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float gutter = Math.max(1f, Math.round(dp(1)));
        float width = (float) getWidth() / columns;
        float height = Math.max(1, width * 1.30f);
        paint.setColor(Color.rgb(20, 20, 23));
        for (float top = 0; top < getHeight(); top += height) {
            for (int column = 0; column < columns; column++) {
                float left = column * width;
                canvas.drawRect(left + gutter, top + gutter, left + width - gutter,
                        top + height - gutter, paint);
            }
        }
    }

    private float dp(int value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
