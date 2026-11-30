package com.webapp.crazyshit;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** Small profile symbols, drawn as vectors so they follow the selected accent. */
final class ProfileGlyph extends Drawable {
    enum Kind { CREATORS, LIKED, SAVED, COLLECTIONS, FOUNDER, EARLY, OG, BUG, CONTRIBUTOR }

    private final Kind kind;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    ProfileGlyph(Kind kind, int color) {
        this.kind = kind;
        paint.setColor(color);
        paint.setStrokeWidth(1.8f);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override public void draw(Canvas canvas) {
        canvas.save();
        canvas.translate(getBounds().left, getBounds().top);
        canvas.scale(getBounds().width() / 24f, getBounds().height() / 24f);
        paint.setStyle(Paint.Style.STROKE);
        path.reset();
        switch (kind) {
            case CREATORS:
                canvas.drawCircle(10, 7.5f, 3.5f, paint);
                path.moveTo(3, 21); path.lineTo(3, 18); path.quadTo(3, 13, 10, 13);
                path.quadTo(17, 13, 17, 18); path.lineTo(17, 21);
                path.moveTo(17, 13); path.quadTo(21, 14, 21, 19);
                path.moveTo(16.5f, 4.5f); path.quadTo(22, 7.5f, 16.5f, 11);
                break;
            case LIKED:
                path.moveTo(12, 21); path.cubicTo(8, 18, 3, 14, 3, 8);
                path.cubicTo(3, 3, 9, 2, 12, 7); path.cubicTo(15, 2, 21, 3, 21, 8);
                path.cubicTo(21, 14, 16, 18, 12, 21); path.close();
                break;
            case SAVED:
                path.moveTo(6, 3.5f); path.lineTo(18, 3.5f); path.lineTo(18, 20.5f);
                path.lineTo(12, 16); path.lineTo(6, 20.5f); path.close();
                break;
            case COLLECTIONS:
                canvas.drawRoundRect(3, 6, 21, 20, 3, 3, paint);
                path.moveTo(6, 3.5f); path.lineTo(18, 3.5f);
                path.moveTo(10, 10); path.lineTo(10, 16); path.lineTo(15, 13); path.close();
                break;
            case FOUNDER:
                paint.setStyle(Paint.Style.FILL);
                path.moveTo(2, 6); path.lineTo(7, 10); path.lineTo(12, 3);
                path.lineTo(17, 10); path.lineTo(22, 6); path.lineTo(19, 18); path.lineTo(5, 18); path.close();
                canvas.drawRoundRect(5, 19.5f, 19, 22, 1, 1, paint);
                break;
            case EARLY:
                path.moveTo(13, 2); path.lineTo(5, 14); path.lineTo(11, 14); path.lineTo(10, 22);
                path.lineTo(19, 10); path.lineTo(13, 10); path.close();
                break;
            case OG:
                path.moveTo(12, 2); path.lineTo(15, 8.5f); path.lineTo(22, 9);
                path.lineTo(17, 14); path.lineTo(18.5f, 21); path.lineTo(12, 17.5f);
                path.lineTo(5.5f, 21); path.lineTo(7, 14); path.lineTo(2, 9);
                path.lineTo(9, 8.5f); path.close();
                break;
            case BUG:
                canvas.drawOval(7, 5, 17, 20, paint);
                path.moveTo(4, 7); path.lineTo(7, 10); path.moveTo(20, 7); path.lineTo(17, 10);
                path.moveTo(4, 18); path.lineTo(7, 15); path.moveTo(20, 18); path.lineTo(17, 15);
                path.moveTo(12, 9); path.lineTo(12, 17);
                break;
            case CONTRIBUTOR:
                path.moveTo(12, 2); path.lineTo(22, 12); path.lineTo(12, 22); path.lineTo(2, 12); path.close();
                path.moveTo(8, 12); path.lineTo(11, 15); path.lineTo(16, 9);
                break;
        }
        canvas.drawPath(path, paint);
        canvas.restore();
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
