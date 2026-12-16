package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;

/** Shared visual treatment for local messaging and notification surfaces. */
final class LibrarySocialStyle {
    private LibrarySocialStyle() {}

    static void header(View bar, TextView title, TextView status) {
        Context context = bar.getContext();
        int ink = AppearanceTheme.background(context);
        int accent = AppearanceTheme.accent(context);
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {
                ColorUtils.blendARGB(ink, accent, .19f),
                ColorUtils.blendARGB(ink, accent, .055f), ink}));
        title.setLetterSpacing(-.035f);
        ViewCompat.setAccessibilityHeading(title, true);
        if (status != null) {
            status.setTextSize(12);
            status.setLetterSpacing(.015f);
            status.setTextColor(AppearanceTheme.secondaryText(context));
            status.setMaxLines(2);
            status.setEllipsize(android.text.TextUtils.TruncateAt.END);
            status.setPadding(0, BrowseUi.dp(context, 2), 0, 0);
        }
    }

    static GradientDrawable card(Context context, boolean active, int radius) {
        int base = AppearanceTheme.surface(context);
        int tint = AppearanceTheme.accent(context);
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{ColorUtils.blendARGB(base, tint, active ? .19f : .045f), base});
        shape.setCornerRadius(BrowseUi.dp(context, radius));
        shape.setStroke(BrowseUi.dp(context, 1), active
                ? ColorUtils.setAlphaComponent(tint, 105) : ColorUtils.setAlphaComponent(Color.WHITE, 20));
        return shape;
    }

    static void icon(TextView label, int icon, int size, boolean above) {
        Context context = label.getContext();
        Drawable artwork = context.getDrawable(icon).mutate();
        artwork.setTint(AppearanceTheme.accent(context));
        artwork.setBounds(0, 0, BrowseUi.dp(context, size), BrowseUi.dp(context, size));
        boolean rtl = context.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        label.setCompoundDrawables(above || rtl ? null : artwork, above ? artwork : null,
                !above && rtl ? artwork : null, null);
        label.setCompoundDrawablePadding(BrowseUi.dp(context, above ? 14 : 10));
    }

    static void empty(TextView label, int icon) {
        Context context = label.getContext();
        icon(label, icon, 36, true);
        label.setBackground(card(context, false, 22));
        label.setTextColor(AppearanceTheme.secondaryText(context));
        label.setLineSpacing(BrowseUi.dp(context, 2), 1f);
        int pad = BrowseUi.dp(context, 20);
        label.setPadding(pad, pad, pad, pad);
    }

    /** Reuse the public display name when a conversation has no supplied profile image. */
    static final class Initial extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String letter;
        private final int tint;

        Initial(Context context, String label) {
            String name = label.trim();
            if (name.startsWith("@")) name = name.substring(1);
            letter = name.isEmpty() ? "?" : new String(Character.toChars(Character.toUpperCase(name.codePointAt(0))));
            float[] hsv = new float[3];
            Color.colorToHSV(AppearanceTheme.accent(context), hsv);
            hsv[0] = (hsv[0] + Math.floorMod(name.hashCode(), 133) - 66 + 360) % 360;
            hsv[1] = Math.max(.42f, hsv[1] * .7f);
            hsv[2] = 1f;
            tint = Color.HSVToColor(hsv);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
        }

        private android.graphics.Shader fill;

        @Override protected void onBoundsChange(android.graphics.Rect bounds) {
            if (!bounds.isEmpty()) fill = new android.graphics.LinearGradient(bounds.left, bounds.top,
                    bounds.right, bounds.bottom, new int[]{
                    ColorUtils.blendARGB(tint, Color.WHITE, .1f),
                    ColorUtils.blendARGB(tint, Color.BLACK, .47f),
                    ColorUtils.blendARGB(tint, Color.BLACK, .85f)}, new float[]{0, .52f, 1f},
                    android.graphics.Shader.TileMode.CLAMP);
        }

        @Override public void draw(Canvas canvas) {
            float x = getBounds().exactCenterX(), y = getBounds().exactCenterY();
            float radius = Math.min(getBounds().width(), getBounds().height()) / 2f;
            paint.setShader(fill);
            canvas.drawCircle(x, y, radius, paint);
            paint.setShader(null);
            paint.setColor(Color.WHITE);
            paint.setTextSize(radius * .84f);
            canvas.drawText(letter, x, y - (paint.ascent() + paint.descent()) * .5f, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
