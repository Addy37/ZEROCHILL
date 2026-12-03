package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.TextureView;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.Key;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool;
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation;
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy;

import java.security.MessageDigest;
import java.util.function.Supplier;

/** Backdrop behind the gallery's FIT-sized TextureView. */
final class GalleryVideoAmbient extends FrameLayout {
    private static final int POSTER_EDGE = 96;
    private static final PosterBlur POSTER_BLUR = new PosterBlur();
    private final ImageView poster;
    private final RequestManager posterRequests;
    private final ShitTokGpuAmbientView live;
    private String posterUrl = "";

    GalleryVideoAmbient(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setForeground(new ColorDrawable(0x99000000));
        setVisibility(GONE);
        poster = new ImageView(context);
        posterRequests = Glide.with(poster);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(poster, new LayoutParams(-1, -1));
        live = new ShitTokGpuAmbientView(context);
        live.setAlpha(1f);
        addView(live, new LayoutParams(-1, -1));
    }

    static boolean hasUnusedSpace(VideoSize size, int width, int height) {
        if (size.width <= 0 || size.height <= 0 || width <= 0 || height <= 0) return false;
        float videoAspect = size.width * size.pixelWidthHeightRatio / size.height;
        if (!Float.isFinite(videoAspect) || videoAspect <= 0f) return false;
        float viewportAspect = width / (float) height;
        // Match Media3's FIT tolerance so a near-match doesn't start a hidden render loop.
        return Math.abs(videoAspect / viewportAspect - 1f) > .01f;
    }

    void present(Player player, TextureView texture, boolean viewerActive, boolean fullscreen,
            boolean paging, String artworkUrl, Supplier<Object> artwork) {
        setVisibility(VISIBLE);
        if (!posterUrl.equals(artworkUrl)) {
            posterUrl = artworkUrl;
            if (posterUrl.isEmpty()) {
                posterRequests.clear(poster);
            } else {
                posterRequests.asBitmap().load(artwork.get())
                        .override(POSTER_EDGE, POSTER_EDGE)
                        .downsample(DownsampleStrategy.FIT_CENTER).disallowHardwareConfig()
                        .transform(POSTER_BLUR).diskCacheStrategy(DiskCacheStrategy.ALL)
                        .dontAnimate().into(poster);
            }
        }
        live.bind(texture);
        boolean available = texture != null && texture.isAvailable() && texture.isAttachedToWindow();
        boolean canSample = ShitTokAmbientSampling.shouldSample(
                !paging, true, viewerActive, true, true, fullscreen,
                !ZeroChillMotion.animationsEnabled(getContext()), available,
                ShitTokGpuAmbientView.supported(Build.VERSION.SDK_INT, isHardwareAccelerated(), available),
                live.hasFailed());
        live.setMotionEnabled(canSample && player.isPlaying(), canSample && !player.getPlayWhenReady());
    }

    void hide() {
        live.stop();
        setVisibility(GONE);
    }

    void clear() {
        hide();
        live.reset();
        if (!posterUrl.isEmpty()) {
            posterRequests.clear(poster);
            posterUrl = "";
        }
    }

    /** Glide runs this once per uncached still poster on its image worker. */
    private static final class PosterBlur extends BitmapTransformation {
        private static final byte[] CACHE_KEY = "ZeroChill.GalleryVideoAmbient.v1".getBytes(Key.CHARSET);

        @Override protected Bitmap transform(@NonNull BitmapPool pool, @NonNull Bitmap source,
                int width, int height) {
            float scale = Math.min(1f, POSTER_EDGE / (float) Math.max(source.getWidth(), source.getHeight()));
            int w = Math.max(1, Math.round(source.getWidth() * scale));
            int h = Math.max(1, Math.round(source.getHeight() * scale));
            Bitmap result = pool.get(w, h, Bitmap.Config.ARGB_8888);
            new Canvas(result).drawBitmap(source, null, new Rect(0, 0, w, h),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            GalleryPreviewBlur.soften(result, 5);
            return result;
        }

        @Override public void updateDiskCacheKey(@NonNull MessageDigest digest) { digest.update(CACHE_KEY); }
        @Override public boolean equals(Object other) { return other instanceof PosterBlur; }
        @Override public int hashCode() { return PosterBlur.class.getName().hashCode(); }
    }
}
