package com.webapp.crazyshit;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;

/** Matrix-backed photo view with pinch zoom and drag panning. */
final class ZoomableImageView extends ImageView {
    private static final float MIN_SCALE = 1f;
    private static final float MAX_SCALE = 5f;
    private static final float DOUBLE_TAP_SCALE = 2.5f;

    private final Matrix zoomMatrix = new Matrix();
    private final RectF drawableBounds = new RectF();
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;

    private float zoom = MIN_SCALE;
    private float lastX;
    private float lastY;
    private boolean zoomEnabled = true;
    private ValueAnimator zoomAnimator;
    private boolean loadingBlur;
    private Bitmap blurredPreview;
    private final Paint previewPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect previewBounds = new Rect();

    ZoomableImageView(Context context) {
        super(context);
        super.setScaleType(ScaleType.MATRIX);
        setBackgroundColor(android.graphics.Color.BLACK);
        scaleDetector = new ScaleGestureDetector(
                context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScaleBegin(ScaleGestureDetector detector) {
                        cancelZoomAnimation();
                        disallowPager(true);
                        return zoomEnabled;
                    }

                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        if (!zoomEnabled || getDrawable() == null) return false;
                        float requested = detector.getScaleFactor();
                        float next = clamp(zoom * requested, MIN_SCALE, MAX_SCALE);
                        float applied = next / zoom;
                        zoom = next;
                        zoomMatrix.postScale(
                                applied,
                                applied,
                                detector.getFocusX(),
                                detector.getFocusY()
                        );
                        constrain();
                        setImageMatrix(zoomMatrix);
                        return true;
                    }

                    @Override
                    public void onScaleEnd(ScaleGestureDetector detector) {
                        if (zoom <= MIN_SCALE + 0.01f) resetZoom();
                    }
                }
        );
        gestureDetector = new GestureDetector(
                context,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(MotionEvent event) {
                        return true;
                    }

                    @Override
                    public boolean onSingleTapConfirmed(MotionEvent event) {
                        return performClick();
                    }

                    @Override
                    public boolean onDoubleTap(MotionEvent event) {
                        if (!zoomEnabled || getDrawable() == null) return false;
                        float target = zoom > MIN_SCALE + 0.05f
                                ? MIN_SCALE
                                : DOUBLE_TAP_SCALE;
                        animateZoom(target, event.getX(), event.getY());
                        return true;
                    }
                }
        );
    }

    void setZoomEnabled(boolean enabled) {
        zoomEnabled = enabled;
        if (!enabled) resetZoom();
    }

    boolean isZoomed() { return zoom > MIN_SCALE + .01f || scaleDetector.isInProgress(); }

    void resetZoom() {
        cancelZoomAnimation();
        zoom = MIN_SCALE;
        fitDrawable();
        disallowPager(false);
    }

    @Override
    public void setImageDrawable(Drawable drawable) {
        super.setImageDrawable(drawable);
        // Fit before the first draw, rather than showing new pixels with the old matrix.
        if (zoomMatrix != null) resetZoom();
    }

    /** Finish a loading crossfade without changing the user's current displayed bounds. */
    void setImageDrawablePreservingZoom(Drawable drawable) {
        Drawable previous = getDrawable();
        int oldWidth = previous == null ? 0 : previous.getIntrinsicWidth();
        int oldHeight = previous == null ? 0 : previous.getIntrinsicHeight();
        super.setImageDrawable(drawable);
        if (drawable != null && oldWidth > 0 && oldHeight > 0
                && drawable.getIntrinsicWidth() > 0 && drawable.getIntrinsicHeight() > 0) {
            zoomMatrix.preScale((float) oldWidth / drawable.getIntrinsicWidth(),
                    (float) oldHeight / drawable.getIntrinsicHeight());
        }
        setImageMatrix(zoomMatrix);
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (getDrawable() instanceof GalleryFitCrossFade) {
            ((GalleryFitCrossFade) getDrawable()).setViewport(
                    width - getPaddingLeft() - getPaddingRight(),
                    height - getPaddingTop() - getPaddingBottom());
        }
        resetZoom();
    }

    void setLoadingBlur(boolean enabled) {
        if (loadingBlur == enabled) return;
        loadingBlur = enabled;
        blurredPreview = null;
        GalleryPreviewBlur.applyHardware(this, enabled);
        invalidate();
    }

    boolean hasLoadingBlur() { return loadingBlur; }

    Drawable loadingPreviewSnapshot() {
        Bitmap snapshot = GalleryPreviewBlur.snapshot(this, this::drawUnblurredImage);
        return snapshot == null ? null : new android.graphics.drawable.BitmapDrawable(
                getResources(), snapshot);
    }

    Drawable ownedPreviewSnapshot() {
        Bitmap snapshot = GalleryPreviewBlur.snapshot(this, this::drawUnblurredImage, false);
        return snapshot == null ? null : new android.graphics.drawable.BitmapDrawable(
                getResources(), snapshot);
    }

    @Override public void setImageMatrix(Matrix matrix) {
        blurredPreview = null;
        super.setImageMatrix(matrix);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (loadingBlur && android.os.Build.VERSION.SDK_INT < 31) {
            if (blurredPreview == null) {
                blurredPreview = GalleryPreviewBlur.snapshot(this, this::drawUnblurredImage);
            }
            if (blurredPreview != null) {
                previewBounds.set(0, 0, getWidth(), getHeight());
                canvas.drawBitmap(blurredPreview, null, previewBounds, previewPaint);
                return;
            }
        }
        super.onDraw(canvas);
    }

    // Capture only ImageView pixels, bypassing this view's blur without calling draw recursively.
    @android.annotation.SuppressLint("WrongCall")
    private void drawUnblurredImage(Canvas canvas) { super.onDraw(canvas); }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!zoomEnabled) return super.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        scaleDetector.onTouchEvent(event);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX();
                lastY = event.getY();
                disallowPager(zoom > MIN_SCALE + 0.01f);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                disallowPager(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                float x = event.getX();
                float y = event.getY();
                if (zoom > MIN_SCALE + 0.01f && !scaleDetector.isInProgress()) {
                    disallowPager(true);
                    zoomMatrix.postTranslate(x - lastX, y - lastY);
                    constrain();
                    setImageMatrix(zoomMatrix);
                } else if (!scaleDetector.isInProgress()) {
                    disallowPager(false);
                }
                lastX = x;
                lastY = y;
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                lastX = event.getX();
                lastY = event.getY();
                return true;
            case MotionEvent.ACTION_UP:
                disallowPager(zoom > MIN_SCALE + 0.01f);
                return true;
            case MotionEvent.ACTION_CANCEL:
                disallowPager(false);
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private void fitDrawable() {
        Drawable drawable = getDrawable();
        int width = getWidth() - getPaddingLeft() - getPaddingRight();
        int height = getHeight() - getPaddingTop() - getPaddingBottom();
        if (drawable == null || width <= 0 || height <= 0 ||
                drawable.getIntrinsicWidth() <= 0 || drawable.getIntrinsicHeight() <= 0) {
            zoomMatrix.reset();
            setImageMatrix(zoomMatrix);
            return;
        }

        float drawableWidth = drawable.getIntrinsicWidth();
        float drawableHeight = drawable.getIntrinsicHeight();
        float base = Math.min(width / drawableWidth, height / drawableHeight);
        float left = getPaddingLeft() + (width - drawableWidth * base) / 2f;
        float top = getPaddingTop() + (height - drawableHeight * base) / 2f;
        zoomMatrix.reset();
        zoomMatrix.postScale(base, base);
        zoomMatrix.postTranslate(left, top);
        setImageMatrix(zoomMatrix);
    }

    private void constrain() {
        Drawable drawable = getDrawable();
        if (drawable == null || getWidth() <= 0 || getHeight() <= 0 ||
                drawable.getIntrinsicWidth() <= 0 || drawable.getIntrinsicHeight() <= 0) return;
        drawableBounds.set(0, 0, drawable.getIntrinsicWidth(), drawable.getIntrinsicHeight());
        zoomMatrix.mapRect(drawableBounds);

        float dx = 0f;
        float dy = 0f;
        if (drawableBounds.width() <= getWidth()) {
            dx = getWidth() / 2f - drawableBounds.centerX();
        } else if (drawableBounds.left > 0f) {
            dx = -drawableBounds.left;
        } else if (drawableBounds.right < getWidth()) {
            dx = getWidth() - drawableBounds.right;
        }
        if (drawableBounds.height() <= getHeight()) {
            dy = getHeight() / 2f - drawableBounds.centerY();
        } else if (drawableBounds.top > 0f) {
            dy = -drawableBounds.top;
        } else if (drawableBounds.bottom < getHeight()) {
            dy = getHeight() - drawableBounds.bottom;
        }
        zoomMatrix.postTranslate(dx, dy);
    }

    private void animateZoom(float requestedTarget, float focusX, float focusY) {
        cancelZoomAnimation();
        float start = zoom;
        float target = clamp(requestedTarget, MIN_SCALE, MAX_SCALE);
        if (Math.abs(start - target) < 0.01f) return;

        final float[] applied = {start};
        ValueAnimator animator = ValueAnimator.ofFloat(start, target);
        zoomAnimator = animator;
        animator.setDuration(220L);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(animation -> {
            float next = (float) animation.getAnimatedValue();
            float factor = next / applied[0];
            applied[0] = next;
            zoom = next;
            zoomMatrix.postScale(factor, factor, focusX, focusY);
            constrain();
            setImageMatrix(zoomMatrix);
            disallowPager(true);
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (zoomAnimator != animation) return;
                zoomAnimator = null;
                if (target <= MIN_SCALE + 0.01f) resetZoom();
                else disallowPager(true);
            }
        });
        animator.start();
    }

    private void cancelZoomAnimation() {
        ValueAnimator running = zoomAnimator;
        zoomAnimator = null;
        if (running != null) running.cancel();
    }

    private void disallowPager(boolean disallow) {
        ViewParent parent = getParent();
        if (parent != null) parent.requestDisallowInterceptTouchEvent(disallow);
    }

    private float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
