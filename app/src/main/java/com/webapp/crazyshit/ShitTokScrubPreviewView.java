package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Fixed center readout so a travelling thumb never covers the timestamp. Timestamp remains available without an image. */
final class ShitTokScrubPreviewView extends LinearLayout {
    private final ImageView image;
    private final FrameLayout thumbnail;
    private final TextView time;
    private boolean hadFrame;
    private long shownSecond = Long.MIN_VALUE, shownDurationSecond = Long.MIN_VALUE;

    ShitTokScrubPreviewView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setTag("shittok_scrub_preview");
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.argb(240, 10, 14, 18));
        background.setCornerRadius(dp(10));
        background.setStroke(dp(1), AppearanceTheme.accent(context));
        thumbnail = new FrameLayout(context);
        thumbnail.setTag("shittok_scrub_thumbnail");
        thumbnail.setPadding(dp(2), dp(2), dp(2), dp(2));
        thumbnail.setBackground(background);
        thumbnail.setClipToOutline(true);
        thumbnail.setVisibility(GONE);
        addView(thumbnail, new LinearLayout.LayoutParams(dp(94), dp(164)));
        image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbnail.addView(image, new FrameLayout.LayoutParams(-1, -1));
        time = new TextView(context);
        time.setTextColor(Color.WHITE);
        time.setTextSize(26);
        time.setFontFeatureSettings("tnum");
        time.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        time.setSingleLine(true);
        time.setMinHeight(dp(32));
        time.setGravity(Gravity.CENTER);
        time.setPadding(dp(14), dp(6), dp(14), dp(6));
        GradientDrawable plate = new GradientDrawable();
        plate.setColor(0xC5090A10);
        plate.setCornerRadius(dp(24));
        time.setBackground(plate);
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(-2, -2);
        timeParams.topMargin = dp(8);
        addView(time, timeParams);
        setVisibility(GONE);
    }

    void accent(int color) {
        ((GradientDrawable) thumbnail.getBackground()).setStroke(dp(1), color);
    }

    void frame(Bitmap bitmap) {
        if (bitmap != null) hadFrame = true;
        image.setImageBitmap(bitmap);
        // A cache miss must not repeatedly collapse/expand the card during a fast drag.
        image.setVisibility(bitmap != null ? VISIBLE : INVISIBLE);
        thumbnail.setVisibility(bitmap != null ? VISIBLE : (hadFrame ? INVISIBLE : GONE));
    }

    void show(FrameLayout root, SeekBar bar, long targetMs, long durationMs) {
        long second = Math.max(0L, targetMs) / 1000L;
        long durationSecond = Math.max(0L, durationMs) / 1000L;
        if (second != shownSecond || durationSecond != shownDurationSecond) {
            shownSecond = second;
            shownDurationSecond = durationSecond;
            String current = ChaosFeedView.formatPlaybackTime(targetMs);
            SpannableString label = new SpannableString(current + " / "
                    + ChaosFeedView.formatPlaybackTime(durationMs));
            label.setSpan(new ForegroundColorSpan(Color.rgb(170, 178, 188)), current.length(),
                    label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            label.setSpan(new RelativeSizeSpan(0.82f), current.length(), label.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            time.setText(label);
            float max = root.getWidth() - dp(56);
            float normal = 26 * getResources().getDisplayMetrics().scaledDensity;
            float width = time.getPaint().measureText(label.toString()) * normal / time.getTextSize();
            if (max > 0) time.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                    normal * Math.min(1f, max / Math.max(1f, width)));
        }
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        if (isLayoutRequested() || getMeasuredWidth() == 0) position(root, bar);
    }

    void position(FrameLayout root, SeekBar bar) {
        if (getVisibility() != VISIBLE || root.getWidth() <= 0) return;
        int width = Math.max(1, root.getWidth() - dp(16));
        int bottom = ((android.view.View) bar.getParent()).getTop() - dp(6);
        measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(1, bottom), MeasureSpec.AT_MOST));
        setTranslationX((root.getWidth() - width) * .5f);
        setTranslationY(Math.max(dp(8), bottom - getMeasuredHeight()));
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) getLayoutParams();
        if (params.width != width) { params.width = width; setLayoutParams(params); }
    }

    void hide() { setVisibility(GONE); hadFrame = false; frame(null); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
