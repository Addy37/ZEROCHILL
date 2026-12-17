package com.webapp.crazyshit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool;
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation;
import com.bumptech.glide.load.resource.bitmap.TransformationUtils;
import java.security.MessageDigest;

/** Validate the decoded source aspect before framing portraits for the shorter home hero. */
final class OnlyFapHeroCrop extends BitmapTransformation {
    static final class RejectedDimensions extends IllegalArgumentException {
        RejectedDimensions() { super("Hero original does not meet portrait/resolution requirements"); }
    }
    private static final byte[] ID = "ZeroChill.QualifiedHeroPortraitCrop.4".getBytes(CHARSET);
    // Glide's normal decoder may upscale a thumbnail before transform(). Keep the
    // decoded source at/below native resolution so quality validation sees real pixels.
    static final com.bumptech.glide.load.resource.bitmap.DownsampleStrategy NO_UPSCALE =
            new com.bumptech.glide.load.resource.bitmap.DownsampleStrategy() {
        @Override public float getScaleFactor(int sourceW, int sourceH, int targetW, int targetH) {
            return Math.min(1f, Math.max((float) targetW / sourceW, (float) targetH / sourceH));
        }
        @Override public SampleSizeRounding getSampleSizeRounding(int w, int h, int targetW, int targetH) {
            return SampleSizeRounding.QUALITY;
        }
    };
    @Override protected Bitmap transform(BitmapPool pool, Bitmap source, int width, int height) {
        if (!OnlyFapHeroPolicy.isGoodPortraitDimensions(source.getWidth(), source.getHeight())
                || source.getWidth() < Math.min(width, 720)
                || source.getHeight() < Math.min(height, 1080))
            throw new RejectedDimensions();
        // Keep horizontal framing centered. With extra height, reserve more of the upper
        // portrait for the subject and let the title scrim cover the lower third.
        float scale = (float) width / source.getWidth();
        float overflow = source.getHeight() * scale - height;
        if (overflow <= 0f) return TransformationUtils.centerCrop(pool, source, width, height);
        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        matrix.postTranslate(0f, -Math.round(overflow * .28f));
        Bitmap output = pool.get(width, height, source.getConfig() == null
                ? Bitmap.Config.ARGB_8888 : source.getConfig());
        TransformationUtils.setAlpha(source, output);
        java.util.concurrent.locks.Lock lock = TransformationUtils.getBitmapDrawableLock();
        lock.lock();
        try {
            Canvas canvas = new Canvas(output);
            canvas.drawBitmap(source, matrix, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG));
            canvas.setBitmap(null);
        } finally {
            lock.unlock();
        }
        return output;
    }
    @Override public boolean equals(Object other) { return other instanceof OnlyFapHeroCrop; }
    @Override public int hashCode() { return 0x5a434801; }
    @Override public void updateDiskCacheKey(MessageDigest digest) { digest.update(ID); }
}
