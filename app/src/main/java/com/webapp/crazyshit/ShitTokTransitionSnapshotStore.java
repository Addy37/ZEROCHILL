package com.webapp.crazyshit;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Handler;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Keeps a short-lived rendered ShitTok frame for the reversible creator-gallery transition. */
final class ShitTokTransitionSnapshotStore {
    private static final int MAX_ENTRIES = 3;
    private static final LinkedHashMap<String, Entry> ENTRIES = new LinkedHashMap<>();

    private static final class Entry {
        Bitmap bitmap;
        Bitmap galleryPreview;
        ShitTokCreatorGalleryPreloader.Preview galleryArtwork;
    }

    private ShitTokTransitionSnapshotStore() {
    }

    static String beginCapture(Activity activity, View view, View videoSurface) {
        if (activity == null || view == null || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return "";
        }
        String token = UUID.randomUUID().toString();
        Entry entry = new Entry();
        synchronized (ENTRIES) {
            ENTRIES.put(token, entry);
            trimLocked();
        }

        int width = view.getWidth();
        int height = view.getHeight();
        Bitmap target;
        try {
            target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        } catch (Throwable error) {
            remove(token);
            return "";
        }

        captureFrame(token, view, videoSurface, target);
        return token;
    }

    static void captureGalleryPreview(String token, View preview) {
        if (token == null || token.isEmpty() || preview == null
                || preview.getWidth() <= 0 || preview.getHeight() <= 0) return;
        synchronized (ENTRIES) {
            if (!ENTRIES.containsKey(token)) return;
        }
        try {
            Bitmap bitmap = Bitmap.createBitmap(
                    preview.getWidth(), preview.getHeight(), Bitmap.Config.ARGB_8888);
            preview.draw(new Canvas(bitmap));
            synchronized (ENTRIES) {
                Entry entry = ENTRIES.get(token);
                if (entry != null) entry.galleryPreview = bitmap;
            }
        } catch (RuntimeException ignored) {
            // The real gallery still opens if a frame cannot be captured.
        }
    }

    static void keepGalleryArtwork(String token, ShitTokCreatorGalleryPreloader.Preview prepared) {
        synchronized (ENTRIES) {
            Entry entry = ENTRIES.get(token);
            if (entry != null) entry.galleryArtwork = prepared;
        }
    }

    static ShitTokCreatorGalleryPreloader.Preview galleryArtwork(String token, String session) {
        synchronized (ENTRIES) {
            Entry entry = ENTRIES.get(token);
            if (entry == null || entry.galleryArtwork == null || session == null || session.isEmpty()
                    || !session.equals(entry.galleryArtwork.sessionId)) return null;
            return entry.galleryArtwork;
        }
    }

    static Bitmap galleryPreview(String token) {
        if (token == null || token.isEmpty()) return null;
        synchronized (ENTRIES) {
            Entry entry = ENTRIES.get(token);
            return entry == null ? null : entry.galleryPreview;
        }
    }

    static Bitmap snapshot(String token) {
        if (token == null || token.trim().isEmpty()) return null;
        synchronized (ENTRIES) {
            Entry entry = ENTRIES.get(token.trim());
            return entry == null ? null : entry.bitmap;
        }
    }

    static void remove(String token) {
        if (token == null || token.trim().isEmpty()) return;
        synchronized (ENTRIES) {
            ENTRIES.remove(token.trim());
        }
    }

    /** Snapshot geometry on main, then copy only this texture, never the window or other UI. */
    static boolean copyCategoryFrame(View viewport, View media, View video, boolean ambient,
            java.util.concurrent.Executor executor, java.util.function.Consumer<Bitmap> done) {
        if (!(video instanceof TextureView) || viewport.getWidth() <= 0 || viewport.getHeight() <= 0
                || video.getWidth() <= 0 || video.getHeight() <= 0) return false;
        TextureView texture = (TextureView) video;
        android.graphics.SurfaceTexture source = texture.getSurfaceTexture();
        if (source == null || !texture.isAvailable() || !texture.getTransform(null).isIdentity()) return false;
        int width = viewport.getWidth(), height = viewport.getHeight();
        Rect bounds = relativeBounds(viewport, texture);
        Rect backdrop = ambient ? relativeBounds(viewport, media) : null;
        float scale = Math.min(1f, 384f / Math.max(width, height));
        Handler main = new Handler(android.os.Looper.getMainLooper());
        // Some Android releases perform the readback on the calling thread. The temporary
        // Surface is a reference to the producer, never attached to a player or released by one.
        executor.execute(() -> {
            if (source.isReleased()) {
                main.post(() -> done.accept(null));
                return;
            }
            Surface surface;
            try {
                surface = new Surface(source);
            } catch (RuntimeException detached) {
                main.post(() -> done.accept(null));
                return;
            }
            try {
                Bitmap pixels = Bitmap.createBitmap(Math.max(1, Math.round(bounds.width() * scale)),
                        Math.max(1, Math.round(bounds.height() * scale)), Bitmap.Config.ARGB_8888);
                PixelCopy.request(surface, pixels, status -> {
                    surface.release();
                    if (status != PixelCopy.SUCCESS) {
                        pixels.recycle();
                        done.accept(null);
                        return;
                    }
                    try {
                        executor.execute(() -> {
                            Bitmap result = fitCategoryFrame(pixels, width, height, bounds, backdrop);
                            main.post(() -> done.accept(result));
                        });
                    } catch (java.util.concurrent.RejectedExecutionException closed) {
                        pixels.recycle();
                        done.accept(null);
                    }
                }, main);
            } catch (RuntimeException unavailable) {
                surface.release();
                main.post(() -> done.accept(null));
            }
        });
        return true;
    }

    /** Captures the video into the pager's coordinate space, including its fitted margins. */
    static Bitmap captureCategoryFrame(View viewport, View media, View surface, boolean ambient) {
        if (!(surface instanceof TextureView) || viewport.getWidth() <= 0 || viewport.getHeight() <= 0)
            return null;
        TextureView texture = (TextureView) surface;
        if (!texture.isAvailable() || texture.getWidth() <= 0 || texture.getHeight() <= 0) return null;
        float scale = Math.min(1f, 384f / Math.max(viewport.getWidth(), viewport.getHeight()));
        try {
            Bitmap frame = texture.getBitmap(Math.max(1, Math.round(texture.getWidth() * scale)),
                    Math.max(1, Math.round(texture.getHeight() * scale)));
            if (frame == null) return null;
            return fitCategoryFrame(frame, viewport.getWidth(), viewport.getHeight(),
                    relativeBounds(viewport, texture), ambient ? relativeBounds(viewport, media) : null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static Bitmap fitCategoryFrame(Bitmap frame, int width, int height, Rect video, Rect bounds) {
        float scale = Math.min(1f, 384f / Math.max(width, height));
        try {
            Bitmap result = Bitmap.createBitmap(Math.max(1, Math.round(width * scale)),
                    Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(result);
            canvas.drawColor(android.graphics.Color.BLACK);
            canvas.scale(scale, scale);
            android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
            if (bounds != null && !bounds.isEmpty()) {
                android.graphics.Rect crop = ambientCrop(frame.getWidth(), frame.getHeight(), bounds.width(), bounds.height());
                Bitmap low = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888);
                new Canvas(low).drawBitmap(frame, crop, new android.graphics.Rect(0, 0, 12, 12), paint);
                paint.setAlpha(133); // Matches the live mirror's dim overlay.
                canvas.drawBitmap(low, null, bounds, paint);
                paint.setAlpha(255);
                low.recycle();
            }
            canvas.drawBitmap(frame, null, video, paint);
            return result;
        } catch (RuntimeException ignored) {
            return null;
        } finally {
            frame.recycle();
        }
    }

    private static android.graphics.Rect ambientCrop(int width, int height, int targetWidth, int targetHeight) {
        float aspect = targetWidth / (float) Math.max(1, targetHeight);
        int cropWidth = Math.max(1, Math.min(width, Math.round(height * aspect)));
        int cropHeight = Math.max(1, Math.min(height, Math.round(width / Math.max(.001f, aspect))));
        int left = (width - cropWidth) / 2;
        int top = (height - cropHeight) / 2;
        return new android.graphics.Rect(left, top, left + cropWidth, top + cropHeight);
    }

    static android.graphics.Rect relativeBounds(View viewport, View child) {
        int[] position = new int[2];
        int[] origin = new int[2];
        child.getLocationInWindow(position);
        viewport.getLocationInWindow(origin);
        int x = position[0] - origin[0];
        int y = position[1] - origin[1];
        return new android.graphics.Rect(x, y, x + child.getWidth(), y + child.getHeight());
    }

    private static void captureFrame(String token, View view, View videoSurface, Bitmap target) {
        Canvas canvas = new Canvas(target);
        try {
            view.draw(canvas);
        } catch (RuntimeException ignored) {
            // Keep the frame and the transition token even if a child cannot draw.
        }
        // The gesture belongs to one visible PlayerView. Capturing every texture in the
        // preloaded ViewPager also draws offscreen pages over the selected video.
        if (videoSurface instanceof TextureView) {
            try {
                drawTexture(view, (TextureView) videoSurface, canvas);
            } catch (RuntimeException ignored) {
                // The drawn view/poster remains a usable return frame.
            }
        }
        setBitmap(token, target);
    }

    private static void drawTexture(View root, TextureView texture, Canvas canvas) {
        if (!texture.isAvailable() || !texture.isShown()
                || texture.getWidth() <= 0 || texture.getHeight() <= 0) return;
        int[] origin = new int[2];
        int[] position = new int[2];
        root.getLocationInWindow(origin);
        texture.getLocationInWindow(position);
        float x = position[0] - origin[0];
        float y = position[1] - origin[1];
        if (x >= root.getWidth() || x + texture.getWidth() <= 0
                || y >= root.getHeight() || y + texture.getHeight() <= 0) return;
        Bitmap frame = texture.getBitmap();
        if (frame == null) return;
        int save = canvas.save();
        canvas.clipRect(x, y, x + texture.getWidth(), y + texture.getHeight());
        canvas.drawBitmap(frame, null, new android.graphics.RectF(x, y, x + texture.getWidth(), y + texture.getHeight()), null);
        canvas.restoreToCount(save);
        frame.recycle();
        redrawViewsAbove(root, texture, canvas);
    }

    private static void redrawViewsAbove(View root, View texture, Canvas canvas) {
        int[] origin = new int[2];
        root.getLocationOnScreen(origin);
        View child = texture;
        while (child != root && child.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) child.getParent();
            int index = parent.indexOfChild(child);
            for (int i = index + 1; i < parent.getChildCount(); i++) {
                View sibling = parent.getChildAt(i);
                android.graphics.Rect visible = new android.graphics.Rect();
                if (!sibling.isShown() || !sibling.getGlobalVisibleRect(visible)) continue;
                int[] position = new int[2];
                sibling.getLocationOnScreen(position);
                int save = canvas.save();
                canvas.clipRect(visible.left - origin[0], visible.top - origin[1],
                        visible.right - origin[0], visible.bottom - origin[1]);
                canvas.translate(position[0] - origin[0], position[1] - origin[1]);
                sibling.draw(canvas);
                canvas.restoreToCount(save);
            }
            child = parent;
        }
    }

    private static void setBitmap(String token, Bitmap bitmap) {
        synchronized (ENTRIES) {
            Entry entry = ENTRIES.get(token);
            if (entry != null) entry.bitmap = bitmap;
        }
    }

    private static void trimLocked() {
        while (ENTRIES.size() > MAX_ENTRIES) {
            Map.Entry<String, Entry> oldest = ENTRIES.entrySet().iterator().next();
            ENTRIES.remove(oldest.getKey());
        }
    }
}
