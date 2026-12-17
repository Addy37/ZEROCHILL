package com.webapp.crazyshit;

import android.content.Context;
import android.view.View;

import com.google.android.material.card.MaterialCardView;

/** Still-image media tile with a size driven by its detected artwork orientation. */
final class LibraryAspectMediaCard extends MaterialCardView {
    private final android.graphics.Path corners = new android.graphics.Path();
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        corners.reset();
        corners.addRoundRect(0, 0, w, h, getRadius(), getRadius(), android.graphics.Path.Direction.CW);
    }

    @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
        if (canvas.isHardwareAccelerated()) { super.dispatchDraw(canvas); return; }
        int checkpoint = canvas.save();
        canvas.clipPath(corners);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(checkpoint);
    }

    private boolean portrait;
    private boolean uniform;

    LibraryAspectMediaCard(Context context) {
        super(context);
    }

    void setPortrait(boolean portrait) {
        if (this.portrait == portrait) return;
        this.portrait = portrait;
        requestLayout();
    }

    boolean isPortrait() { return portrait; }

    void setUniform(boolean value) {
        if (uniform == value) return;
        uniform = value;
        requestLayout();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = View.MeasureSpec.getSize(widthMeasureSpec);
        if (width > 0 && View.MeasureSpec.getMode(widthMeasureSpec) != View.MeasureSpec.UNSPECIFIED) {
            // Landscape 16:9, portrait 9:16. ImageView fills the tile with a proportional center crop.
            int height = Math.max(BrowseUi.dp(getContext(), 64),
                    Math.round(width * (uniform ? 3f / 4f : portrait ? 16f / 9f : 9f / 16f)));
            super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }
}
