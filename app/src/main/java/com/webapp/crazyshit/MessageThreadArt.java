package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.PathParser;
import java.util.Random;

/** Local artwork for the conversation and username sheet. No bitmap, timer or scroll listener. */
final class MessageThreadArt {
    private MessageThreadArt() {}

    static GradientDrawable button(Context context, int radius) {
        int accent = AppearanceTheme.accent(context);
        GradientDrawable button = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{ColorUtils.blendARGB(accent, Color.WHITE, .38f), accent});
        button.setCornerRadius(BrowseUi.dp(context, radius));
        button.setStroke(BrowseUi.dp(context, 1), 0x47ffffff);
        return button;
    }

    static int[] outgoing(Context context) {
        int ink = AppearanceTheme.surface(context);
        int accent = AppearanceTheme.accent(context);
        // Preserve white copy even for high-luminance options such as mint and white.
        float amount = .66f;
        int bright = ColorUtils.blendARGB(ink, accent, amount);
        while (amount > .18f && ColorUtils.calculateContrast(AppearanceTheme.primaryText(context), bright) < 5.6) {
            amount -= .04f;
            bright = ColorUtils.blendARGB(ink, accent, amount);
        }
        return new int[]{bright, ColorUtils.blendARGB(ink, accent, amount * .54f)};
    }

    static final class Wallpaper extends Drawable {
        private final Paint lines = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path marks = new Path();
        private final Path frame = new Path();
        private final float density, radius;
        private final int accent;
        private final Path[] symbols = {
                PathParser.createPathFromPathData("M2,-10 L-7,1 H-1 L-3,10 L7,-2 H1 Z"),
                PathParser.createPathFromPathData("M0,-9 Q1,-1 8,0 Q1,1 0,9 Q-1,1 -8,0 Q-1,-1 0,-9 Z"),
                PathParser.createPathFromPathData("M-8,4 V-4 Q-8,-7 -5,-7 H5 Q8,-7 8,-4 V3 Q8,6 5,6 H-2 L-7,10 Z M-4,-2 H4 M-4,1 H1"),
                PathParser.createPathFromPathData("M-5,0 H5 M0,-5 V5"),
                PathParser.createPathFromPathData("M-8,-5 L-3,0 L-8,5 M0,-5 L5,0 L0,5"),
                PathParser.createPathFromPathData("M0,-4 C-5,-11 -13,-2 0,7 C13,-2 5,-11 0,-4 Z")
        };

        Wallpaper(Context context, int radiusDp) {
            density = context.getResources().getDisplayMetrics().density;
            accent = AppearanceTheme.accent(context);
            radius = density * radiusDp;
            lines.setStyle(Paint.Style.STROKE);
            lines.setStrokeJoin(Paint.Join.ROUND);
            lines.setStrokeCap(Paint.Cap.ROUND);
            lines.setStrokeWidth(density * 1.2f);
        }

        @Override protected void onBoundsChange(Rect bounds) {
            if (bounds.isEmpty()) return;
            frame.reset();
            frame.addRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, radius, radius, Path.Direction.CW);
            marks.reset();
            Random random = new Random(371L);
            Matrix place = new Matrix();
            float pitch = density * 62;
            for (int row = 0; row * pitch < bounds.height(); row++) {
                for (int col = 0; col * pitch < bounds.width(); col++) {
                    float x = bounds.left + (col + (row % 2 == 0 ? .35f : .8f) + random.nextFloat() * .17f) * pitch;
                    float y = bounds.top + (row + .24f + random.nextFloat() * .28f) * pitch;
                    float size = density * (.65f + random.nextFloat() * .6f);
                    place.setScale(size, size);
                    place.postRotate(random.nextInt(47) - 23);
                    place.postTranslate(x, y);
                    marks.addPath(symbols[random.nextInt(symbols.length)], place);
                    marks.addCircle(x - .37f * pitch, y + .34f * pitch, density, Path.Direction.CW);
                }
            }
            int transparent = ColorUtils.setAlphaComponent(accent, 0);
            int haze = ColorUtils.setAlphaComponent(accent, radius > 0 ? 34 : 21);
            glow.setShader(new LinearGradient(bounds.left, bounds.top, bounds.right, bounds.bottom,
                    new int[]{haze, transparent, transparent, haze}, new float[]{0, .4f, .75f, 1}, Shader.TileMode.CLAMP));
            int strength = accent == Color.WHITE ? 39 : 63;
            if (radius > 0) strength /= 2; // Text sits directly on the sheet, outside bubbles.
            lines.setShader(new LinearGradient(bounds.left, bounds.top, bounds.left, bounds.bottom,
                    new int[]{ColorUtils.setAlphaComponent(accent, strength),
                            ColorUtils.setAlphaComponent(accent, strength / 2),
                            ColorUtils.setAlphaComponent(accent, strength / 4)}, null, Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas canvas) {
            int checkpoint = canvas.save();
            if (radius > 0) canvas.clipPath(frame);
            canvas.drawRect(getBounds(), glow);
            canvas.drawPath(marks, lines);
            canvas.restoreToCount(checkpoint);
        }

        @Override public void setAlpha(int alpha) { lines.setAlpha(alpha); glow.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) {
            lines.setColorFilter(filter);
            glow.setColorFilter(filter);
            invalidateSelf();
        }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
