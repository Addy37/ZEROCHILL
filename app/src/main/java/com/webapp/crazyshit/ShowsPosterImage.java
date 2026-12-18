package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import androidx.appcompat.widget.AppCompatImageView;

/** A fixed-size surface for both loading and final artwork. Glide owns the bitmap. */
final class ShowsPosterImage extends AppCompatImageView {
    private final ShowsWordmark art = new ShowsWordmark(this);
    private NativeContentItem item;
    private ShowsTitleArt.Lettering lettering;
    private ShowsTitleArt.Sample sample;
    private Paint edges;
    private Integer titleInk;
    private boolean official;
    private boolean branded = true;

    ShowsPosterImage(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    static boolean usesTitleArtwork(InterfaceStyle style, boolean override, float fontScale) {
        return style == InterfaceStyle.ZEROCHILL || (override && fontScale <= 1.3f);
    }

    void bind(NativeContentItem next, int width, int height) {
        bind(next, width, height, true, null);
    }

    void bind(NativeContentItem next, int width, int height, boolean titleArtwork, Integer titleAccent) {
        boolean styleChanged = branded != titleArtwork;
        branded = titleArtwork;
        item = next;
        art.themeTitle(titleAccent);
        titleInk = titleAccent == null ? null : ShowsWordmark.titleInk(titleAccent);
        art.bind(branded ? ShowsArtCatalog.lookup(next.url, next.title, false) : 0);
        official = next.isSeries() && SeriesArtwork.applies(next.url);
        setScaleType(official ? ScaleType.FIT_CENTER : ScaleType.CENTER_CROP);
        lettering = branded ? ShowsTitleArt.lettering(next.title, width, height,
                getResources().getConfiguration().fontScale) : null;
        sample = null;
        edges = null;
        if (styleChanged && branded) updateTreatment();
        invalidate();
    }

    void reset() {
        item = null;
        art.bind(0);
        art.themeTitle(null);
        titleInk = null;
        lettering = null;
        sample = null;
        edges = null;
    }

    @Override public void setImageDrawable(Drawable drawable) {
        super.setImageDrawable(drawable);
        updateTreatment();
    }

    @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        super.onSizeChanged(w, h, oldWidth, oldHeight);
        updateTreatment();
    }

    private void updateTreatment() {
        edges = null;
        sample = null;
        if (!branded || item == null) return;
        Drawable drawable = getDrawable();
        Bitmap bitmap = drawable instanceof BitmapDrawable ? ((BitmapDrawable) drawable).getBitmap() : null;
        int w = getWidth(), h = getHeight();
        if (official && bitmap != null && item.imageUrl.isEmpty()
                && item.seriesArtwork != null && !item.seriesArtwork.logo.isEmpty()) {
            lettering = null;
            setScaleType(ScaleType.FIT_CENTER);
        } else if (official && bitmap != null && ShowsTitleArt.hidePosterCaption(item, bitmap.getWidth(), bitmap.getHeight())) {
            lettering = null;
            // Extend just the outermost pixels across any aspect mismatch, keeping every
            // pixel of a supplied wordmark visible without repeating or stretching it.
            setScaleType(ScaleType.FIT_CENTER);
            if (w > 0 && h > 0 && w * bitmap.getHeight() != h * bitmap.getWidth()) {
                float scale = Math.min(w / (float) bitmap.getWidth(), h / (float) bitmap.getHeight());
                Matrix matrix = new Matrix();
                matrix.setScale(scale, scale);
                matrix.postTranslate((w - bitmap.getWidth() * scale) / 2f, (h - bitmap.getHeight() * scale) / 2f);
                BitmapShader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                shader.setLocalMatrix(matrix);
                edges = new Paint(Paint.FILTER_BITMAP_FLAG);
                edges.setShader(shader);
            }
        } else {
            if (official && bitmap != null) setScaleType(ScaleType.CENTER_CROP);
            if (w > 0 && h > 0 && (lettering == null || lettering.width != w || lettering.height != h))
                lettering = ShowsTitleArt.lettering(item.title, w, h, getResources().getConfiguration().fontScale);
            sample = ShowsTitleArt.sample(bitmap);
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        if (edges != null) canvas.drawRect(0, 0, getWidth(), getHeight(), edges);
        else if (lettering != null && (getDrawable() == null || getDrawable().getIntrinsicWidth() <= 1))
            lettering.drawFallback(canvas);
        else super.onDraw(canvas);
        if (lettering != null) lettering.draw(canvas, sample, art, titleInk);
    }
}
