package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.PathParser;

/** The Overdrive launch artwork. All geometry is in design units, including the lettering. */
public final class OverdriveSplash extends View {
    private static final int WHITE = 0xfff8fbff;
    private static final int INK = 0xff04050a;
    private static final String BRAND = "ZEROCHILL";

    // Original 108-unit launch insignia paths. The outline shares the face contour.
    private final Path horns = path("M23,41 C10,30 12,16 23,6 C24,21 31,28 40,33 Z M85,41 C98,30 96,16 85,6 C84,21 77,28 68,33 Z");
    private final Path hornLine = path("M23,8 Q21,22 34,32 M85,8 Q87,22 74,32");
    private final Path face = path("M54,26 C30,26 15,44 15,64 C15,86 32,102 54,102 C76,102 93,86 93,64 C93,44 78,26 54,26 Z");
    private final Path xEye = path("M32,49 L44,61 M44,49 L32,61");
    private final Path angryEye = path("M58,57 Q70,54 80,44 C80,57 76,64 67,65 Q61,64 58,57 Z");
    private final Path mouth = path("M26,73 Q50,88 82,70 Q78,86 64,92 Q50,96 37,87 Z");
    private final Path teeth = path("M26,73 Q49,87 81,71 L76,80 L70,78 L66,84 L61,82 L55,90 L48,84 L44,90 L36,83 L33,86 Z");
    private final Path tongue = path("M64,86 C62,82 64,79 69,79 C72,77 76,79 79,83 C84,89 84,96 79,99 C73,103 67,99 66,94 Q65,89 64,86 Z");
    private final Path crease = path("M70,81 Q74,84 76,90");
    private final Path glint = path("M0,-16 L1.5,-2 12,0 1.5,2 0,16 -1.5,2 -12,0 -1.5,-2 Z");
    private final Path tongueLight = path("M78,88 Q81,94 77,96");
    private final Path bevel = path("M13,27 H94 V37 L9,65 Z");
    private final Path slash = new Path();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path[] letters = new Path[BRAND.length()];
    private final Matrix sweep = new Matrix();
    private final LinearGradient hornInk, faceInk, tongueInk, letterInk;
    private final float typeScale;
    private final int accent;
    private final OverdriveBurst burst;
    private float elapsedMs;

    public OverdriveSplash(Context context, AttributeSet attrs) {
        super(context, attrs);
        accent = AppearanceTheme.accent(context);
        burst = new OverdriveBurst(accent);
        hornInk = new LinearGradient(30, 5, 30, 39,
                new int[]{tint(.44f), tint(-.02f), tint(-.45f), tint(-.7f)},
                new float[]{0, .58f, .60f, 1}, Shader.TileMode.CLAMP);
        faceInk = new LinearGradient(34, 17, 63, 95,
                new int[]{tint(-.62f), 0xff090715, 0xff020207},
                new float[]{0, .45f, 1}, Shader.TileMode.CLAMP);
        tongueInk = new LinearGradient(70, 83, 76, 100,
                new int[]{tint(.21f), tint(.07f), tint(-.14f), tint(-.23f)},
                new float[]{0, .69f, .71f, 1}, Shader.TileMode.CLAMP);
        letterInk = new LinearGradient(-63, -46, 77, -8,
                new int[]{accent, tint(.25f), Color.WHITE, Color.WHITE, accent},
                new float[]{0, .34f, .5f, .55f, 1}, Shader.TileMode.CLAMP);

        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setTypeface(Typeface.create("sans-serif-black", Typeface.ITALIC));
        paint.setTextSize(100);
        float x = 0;
        for (int i = 0; i < letters.length; i++) {
            letters[i] = new Path();
            paint.getTextPath(BRAND, i, i + 1, x, 0, letters[i]);
            x += paint.measureText(BRAND, i, i + 1);
        }
        typeScale = 138f / x;
    }

    int getAccent() { return accent; }
    float getElapsedMs() { return elapsedMs; }

    void setElapsedMs(float ms) {
        elapsedMs = ms;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float t = elapsedMs;
        if (t <= 0) return;
        float scale = Math.min(getWidth() / 198f, getHeight() / 240f);
        c.save();
        c.translate(getWidth() * .5f, getHeight() * .48f);
        c.scale(scale, scale);
        float flight = 1 - out(t, 86, 330);
        float hit = pulse(t, 175, 257, 464);
        float zoom = .82f + .18f * out(t, 101, 254) + .082f * hit - .014f * pulse(t, 387, 456, 561);
        float angle = -.085f + .335f * flight - .057f * hit;
        float degrees = (float) Math.toDegrees(angle);
        float cx = 2 * flight, cy = -17 - 5 * flight - 2 * hit;
        burst.draw(c, t, cx, cy, degrees);

        c.save();
        c.translate(cx, cy);
        c.rotate(degrees);
        c.scale(zoom, zoom);
        c.translate(-54, -54);
        drawFace(c, t, hit);
        c.restore();

        // Contract both slashes onto the moving centre of the X eye (38,55).
        float sin = (float) Math.sin(angle), cos = (float) Math.cos(angle);
        float cross = out(t, 96, 304);
        float x = (cx - (16 * cos + sin) * zoom) * cross;
        float y = cy + (cos - 16 * sin) * zoom * cross;
        drawCross(c, t, x, y, degrees, cross);
        float flash = pulse(t, 190, 273, 451);
        if (flash > 0) {
            c.save();
            c.translate(28, -29);
            c.rotate(15);
            c.scale(flash, flash);
            ink(c, glint, WHITE, 0, flash);
            c.restore();
        }
        drawBrand(c, t);
        c.restore();
    }

    private void drawFace(Canvas c, float t, float hit) {
        float alpha = out(t, 91, 237);
        if (alpha <= 0) return;
        c.save();
        c.translate(-2.8f - 4 * hit, 3.8f);
        contour(c, tint(.07f), 8.8f, .8f * alpha);
        c.restore();
        contour(c, tint(.88f), 8.7f, alpha);
        contour(c, INK, 7.2f, alpha);
        fill(c, horns, hornInk, alpha);
        ink(c, horns, tint(.1f), 2.2f, alpha);
        ink(c, hornLine, tint(.8f), 1.44f, alpha);
        fill(c, face, faceInk, alpha);
        ink(c, face, tint(.02f), 3.6f, alpha);
        c.save();
        c.clipPath(face);
        ink(c, bevel, tint(.2f), 0, .068f * alpha);
        c.restore();

        float eyeSize = .5f + .5f * out(t, 133, 251) + .18f * hit;
        c.save();
        c.scale(eyeSize, eyeSize, 69, 55);
        ink(c, angryEye, WHITE, 0, alpha * out(t, 133, 242));
        c.restore();
        ink(c, xEye, WHITE, 5.5f, ease(t, 241, 293));

        float grin = out(t, 160, 287);
        float size = .7f + .3f * grin + .073f * hit;
        c.save();
        c.scale(size, size, 54, 80);
        ink(c, mouth, tint(-.71f), 0, grin * alpha);
        ink(c, teeth, Color.WHITE, 0, grin * alpha);
        c.restore();

        float tongueAlpha = out(t, 209, 288) * alpha;
        if (tongueAlpha <= 0) return;
        float flex = pulse(t, 188, 313, 499);
        size = .63f + .37f * out(t, 194, 274) + .139f * flex;
        c.save();
        c.rotate(-8 * flex, 68, 80);
        c.scale(size, size, 68, 80);
        fill(c, tongue, tongueInk, tongueAlpha);
        ink(c, tongue, INK, 2.04f, tongueAlpha);
        ink(c, crease, INK, 1.72f, tongueAlpha);
        ink(c, tongueLight, tint(.59f), 1.74f, tongueAlpha);
        c.restore();
    }

    private void contour(Canvas c, int color, float width, float alpha) {
        ink(c, horns, color, width, alpha);
        ink(c, horns, color, 0, alpha);
        ink(c, face, color, width, alpha);
        ink(c, face, color, 0, alpha);
    }

    private void drawCross(Canvas c, float t, float x, float y, float angle, float cross) {
        if (t >= 300) return;
        c.save();
        c.translate(x, y);
        c.rotate(angle);
        float first = out(t, 0, 102), second = out(t, 50, 148);
        float length = 65 - 56.51f * cross;
        float width = 11 - 5.5f * cross;
        for (int i = 0; i < 2; i++) {
            float alpha = i == 0 ? 1 - cross : 1 - ease(t, 249, 300);
            int color = i == 0 ? tint(-.21f) : WHITE;
            float weight = i == 0 ? width * 1.75f : width;
            arm(c, 135, first, length, weight, cross, color, alpha);
            arm(c, 45, second, length, weight, cross, color, alpha);
        }
        c.restore();
    }

    private void arm(Canvas c, int angle, float progress, float length, float width,
                     float cross, int color, float alpha) {
        if (progress <= 0 || alpha <= 0) return;
        c.save();
        c.rotate(angle);
        float tip = length * (2 * progress - 1);
        float radius = (.1f + .4f * cross) * width;
        slash.rewind();
        slash.moveTo(-length, -.16f * width);
        slash.lineTo(tip, -radius);
        slash.lineTo(tip, radius);
        slash.lineTo(-length, .21f * width);
        slash.close();
        ink(c, slash, color, 0, progress * alpha);
        c.drawCircle(tip, 0, radius, paint);
        c.drawCircle(-length, 0, .39f * width * cross, paint);
        if (cross < .8f) {
            burst.stroke(c, -1.17f * length, (angle == 135 ? -.68f : .68f) * width,
                    2.3f * length * progress, 1.9f, -1.15f, tint(.19f),
                    (1 - cross / .8f) * progress * alpha);
        }
        c.restore();
    }

    private void drawBrand(Canvas c, float t) {
        if (t <= 254) return;
        float tag = out(t, 303, 599);
        burst.stroke(c, -65, 70, 137 * tag, 6.5f, -3.84f, tint(-.19f), tag);
        burst.stroke(c, -34, 73, 103 * out(t, 385, 673), 3.7f, -5.73f, tint(.08f), tag);
        burst.stroke(c, -65, 67, 84 * tag, 2, -3.84f, tint(.69f), tag);

        c.save();
        c.translate(-69, 61 + 69 * .067f + 2 * (1 - ease(t, 288, 456)));
        c.rotate(-3.84f);
        c.scale(typeScale, .272f);
        sweep.setTranslate(-61 + 642 * ease(t, 350, 580), 0);
        letterInk.setLocalMatrix(sweep);
        for (int i = 0; i < letters.length; i++) {
            float alpha = out(t, 254 + 12 * i, 420 + 9 * i);
            if (alpha <= 0) break;
            c.save();
            c.translate(-164 * (1 - alpha), 4 * (1 - alpha));
            ink(c, letters[i], INK, 10, alpha);
            ink(c, letters[i], tint(-.62f), 4, alpha);
            if (i < 4) ink(c, letters[i], WHITE, 0, alpha);
            else fill(c, letters[i], letterInk, alpha);
            c.restore();
        }
        c.restore();
    }

    private void ink(Canvas c, Path path, int color, float width, float alpha) {
        paint.setStyle(width > 0 ? Paint.Style.STROKE : Paint.Style.FILL);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        paint.setAlpha(Math.round(255 * alpha));
        c.drawPath(path, paint);
    }

    private void fill(Canvas c, Path path, Shader shader, float alpha) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(shader);
        paint.setAlpha(Math.round(255 * alpha));
        c.drawPath(path, paint);
        paint.setShader(null);
    }

    private static Path path(String data) { return PathParser.createPathFromPathData(data); }
    private int tint(float mix) { return tone(accent, mix); }

    static int tone(int accent, float mix) {
        return ColorUtils.blendARGB(accent, mix < 0 ? 0xff010108 : WHITE, Math.abs(mix));
    }

    private static float fraction(float t, float start, float end) {
        return Math.max(0f, Math.min(1f, (t - start) / (end - start)));
    }

    static float ease(float t, float start, float end) {
        float f = fraction(t, start, end);
        return f * f * (3 - 2 * f);
    }

    static float out(float t, float start, float end) {
        float f = 1 - fraction(t, start, end);
        return 1 - f * f * f;
    }

    static float pulse(float t, float start, float peak, float end) {
        return ease(t, start, peak) * (1 - ease(t, peak, end));
    }
}
