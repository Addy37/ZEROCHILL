package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/** A soft descending matte over an already-decoded thumbnail. No layout or bitmap allocations per frame. */
final class GalleryRevealImageView extends ImageView {
    static final int MATTE = Color.rgb(30, 34, 40);
    static final long DURATION_MS = 400L;
    static final long STAGGER_MS = 50L;
    static final long SETTLE_MS = 110L;
    private final Paint paint = new Paint();
    private final Matrix matrix = new Matrix();
    private final LinearGradient gradient = new LinearGradient(0f, 0f, 0f, 1f,
            new int[]{MATTE & 0x00ffffff, (MATTE & 0x00ffffff) | 0x28000000,
                    (MATTE & 0x00ffffff) | 0xd7000000, MATTE},
            new float[]{0f, .24f, .76f, 1f}, Shader.TileMode.CLAMP);
    private float progress = 1f;

    GalleryRevealImageView(Context context) { super(context); }

    void setRevealProgress(float value) {
        float next = Math.max(0f, Math.min(1f, value));
        if (next == progress) return;
        progress = next;
        invalidate();
    }

    boolean replaceThumbnail(Bitmap bitmap, Drawable preview) {
        int width = preview.getIntrinsicWidth();
        int height = preview.getIntrinsicHeight();
        if (width <= 0 || height <= 0) return false;
        float aspectChange = (float) bitmap.getWidth() * height / ((float) bitmap.getHeight() * width);
        if (aspectChange < .94f || aspectChange > 1.06f) return false;
        // Keep ImageView's existing bounds, scale and reveal progress when sharpening the tile.
        setImageDrawable(new BitmapDrawable(getResources(), bitmap) {
            @Override public int getIntrinsicWidth() { return width; }
            @Override public int getIntrinsicHeight() { return height; }
        });
        return true;
    }

    static float front(float progress, float height, float band) {
        return progress * (height + band) - band;
    }

    static boolean canStart(int scrollState, long sinceFastScroll) {
        return scrollState != androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_SETTLING
                && sinceFastScroll >= SETTLE_MS;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (progress >= 1f) { super.onDraw(canvas); return; }
        paint.setShader(null);
        paint.setColor(MATTE);
        if (progress <= 0f) {
            canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
            return;
        }
        super.onDraw(canvas);
        float height = getHeight();
        float band = Math.max(1f, height * .65f);
        float edge = front(progress, height, band);
        matrix.setScale(1f, band);
        matrix.postTranslate(0f, edge);
        gradient.setLocalMatrix(matrix);
        paint.setShader(gradient);
        canvas.drawRect(0f, 0f, getWidth(), height, paint);
        paint.setShader(null);
    }
}
