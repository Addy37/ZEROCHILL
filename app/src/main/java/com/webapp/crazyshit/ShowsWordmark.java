package com.webapp.crazyshit;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import androidx.appcompat.widget.AppCompatTextView;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One lightweight handle per view. The two surfaces never compete for the cover's Glide target. */
final class ShowsWordmark implements View.OnAttachStateChangeListener {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Paint FILTER = new Paint(Paint.FILTER_BITMAP_FLAG);
    private static final LruCache<Integer, Bitmap> ART = new LruCache<Integer, Bitmap>(5 * 1024 * 1024) {
        @Override protected int sizeOf(Integer id, Bitmap image) {
            return image.getAllocationByteCount();
        }
    };
    // Serial, short-lived worker. A second request for the same key finds the first decode cached.
    private static final ThreadPoolExecutor WORK = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> new Thread(() -> {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                task.run();
            }, "Shows lettering"));

    private final View view;
    private Paint themedPaint;
    private Integer titleAccent;
    private final RectF bounds = new RectF();
    private boolean alignStart;
    private int resource;
    private Bitmap bitmap;
    private Runnable pending;

    ShowsWordmark(View view) {
        this.view = view;
        view.addOnAttachStateChangeListener(this);
    }

    void bind(int id) {
        if (resource == id && (bitmap != null || pending != null)) return;
        cancel();
        resource = id;
        bitmap = id == 0 ? null : ART.get(id);
        if (bitmap == null && id != 0 && view.isAttachedToWindow()) request(id);
        view.invalidate();
    }

    private void request(int id) {
        Resources resources = view.getResources();
        pending = new Runnable() {
            @Override public void run() {
                Bitmap loaded = decode(resources, id);
                MAIN.post(() -> {
                    if (pending != this) return;
                    pending = null;
                    bitmap = loaded;
                    view.invalidate();
                });
            }
        };
        WORK.execute(pending);
    }

    void themeTitle(Integer accent) {
        if (java.util.Objects.equals(titleAccent, accent)) return;
        titleAccent = accent;
        themedPaint = accent == null ? null : new Paint(FILTER);
        if (themedPaint != null) themedPaint.setColorFilter(titleFilter(accent));
        view.invalidate();
    }

    static Bitmap decode(Resources resources, int id) {
        Bitmap cached = ART.get(id);
        if (cached != null) return cached;
        Bitmap decoded = BitmapFactory.decodeResource(resources, id);
        if (decoded != null) ART.put(id, decoded);
        return decoded;
    }

    static int titleInk(int accent) {
        return androidx.core.graphics.ColorUtils.blendARGB(accent, android.graphics.Color.WHITE, .32f);
    }

    static float[] titleMatrix(int accent) {
        int ink = titleInk(accent);
        android.graphics.ColorMatrix matrix = new android.graphics.ColorMatrix();
        matrix.setSaturation(0f);
        android.graphics.ColorMatrix tint = new android.graphics.ColorMatrix();
        tint.setScale(android.graphics.Color.red(ink) / 255f, android.graphics.Color.green(ink) / 255f,
                android.graphics.Color.blue(ink) / 255f, 1f);
        matrix.postConcat(tint);
        return matrix.getArray();
    }

    static android.graphics.ColorMatrixColorFilter titleFilter(int accent) {
        return new android.graphics.ColorMatrixColorFilter(titleMatrix(accent));
    }

    static void trim() {
        ART.evictAll();
    }

    private void cancel() {
        if (pending != null) WORK.remove(pending);
        pending = null;
    }

    @Override public void onViewDetachedFromWindow(View v) {
        cancel();
        bitmap = null;
    }

    @Override public void onViewAttachedToWindow(View v) {
        bind(resource);
    }

    boolean ready() { return bitmap != null; }

    void draw(Canvas canvas, float w, float h, boolean shelf, boolean top) {
        float limit = shelf ? Math.min(h * .66f, w * .59f) : h;
        float scale = Math.min((shelf ? .96f : 1f) * w / bitmap.getWidth(), limit / bitmap.getHeight());
        // The compact masters are closely trimmed, including strokes and decorations.
        // Scale the fitted rectangle uniformly, including when height limits a stacked mark.
        if (shelf) scale *= h > w ? .88f : .77f;
        float width = scale * bitmap.getWidth(), height = scale * bitmap.getHeight();
        float x = (w - width) / 2;
        if (alignStart) x = view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? w - width : 0f;
        float inset = Math.min(h * .085f, w * .072f);
        float y = !shelf ? (h - height) / 2 : top ? inset : h - height - inset;
        bounds.set(x, y, x + width, y + height);
        canvas.drawBitmap(bitmap, null, bounds, themedPaint == null ? FILTER : themedPaint);
    }

    /** Preserve the unmodified, selectable-by-accessibility title as the failure path. */
    static final class Label extends AppCompatTextView {
        private final ShowsWordmark art = new ShowsWordmark(this);

        Label(Context context) { super(context); }

        void themeTitle(boolean themed) {
            art.themeTitle(themed ? AppearanceTheme.accent(getContext()) : null);
        }

        void design(int resource) { art.bind(resource); }

        void designHeading(int resource) {
            art.alignStart = true;
            art.bind(resource);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (art.ready()) art.draw(canvas, getWidth(), getHeight(), false, false);
            else super.onDraw(canvas);
        }
    }
}
