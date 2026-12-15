package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.TypedValue;
import android.widget.ImageView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.model.GlideUrl;

/** A permanently laid-out, decoder-free page for one of the three visible header slots. */
final class ShitTokCategoryPage extends ImageView {
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ShitTokCategoryStrip.Tab tab;
    private String title = "";
    private String url = "";
    private Bitmap frame;
    private int inset;
    private boolean requested;

    ShitTokCategoryPage(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setBackgroundColor(Color.BLACK);
        setVisibility(INVISIBLE);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17,
                getResources().getDisplayMetrics()));
        label.setFakeBoldText(true);
    }

    boolean hasPosterRequest(String identity, int bottom) {
        return matches(identity) && requested && inset == bottom;
    }

    boolean matches(String identity) { return url.equals(identity); }
    ShitTokCategoryStrip.Tab tab() { return tab; }
    Bitmap frame() { return frame; }

    void bind(ShitTokCategoryStrip.Tab tab, String identity, Bitmap retained,
              GlideUrl poster, boolean horizontal, int bottom) {
        this.tab = tab;
        title = tab.isExplore() ? "OnlyFap · " + tab.label : tab.label;
        label.setColor(AppearanceTheme.accent(getContext()));
        if (matches(identity) && frame == retained && inset == bottom && requested == (poster != null)) {
            invalidate();
            return;
        }
        if (requested) Glide.with(this).clear(this);
        requested = poster != null;
        url = identity;
        frame = retained;
        inset = bottom;
        setPadding(0, 0, 0, retained == null ? bottom : 0);
        setScaleType(retained != null ? ScaleType.FIT_XY
                : horizontal ? ScaleType.FIT_CENTER : ScaleType.CENTER_CROP);
        if (retained != null) setImageBitmap(retained);
        else setImageDrawable(null);
        if (requested) {
            // A recycled slot must never receive a previous request's late result.
            Glide.with(this).load(poster).onlyRetrieveFromCache(true).dontAnimate().into(this);
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (getDrawable() != null) super.onDraw(canvas);
        else canvas.drawText(title, getWidth() * .5f, getHeight() * .42f, label);
    }
}
