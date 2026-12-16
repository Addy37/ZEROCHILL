package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

import androidx.core.graphics.ColorUtils;

/** Local, theme-tinted profile covers. All geometry and shaders are prepared outside the draw path. */
final class LibraryCoverArtwork extends View {
    enum Style {
        RIDGE("moonrise", "Moonrise"), ORBIT("orbit", "Orbit"), WAVES("waves", "Sound waves");
        final String token, label;
        Style(String token, String label) { this.token = token; this.label = label; }
    }

    static final String PREF = "library_cover_art";
    private static final int INK = 0xff090c13;
    private static final float[][] RIDGES = {
            {0,.42f, .09f,.31f, .14f,.35f, .22f,.20f, .32f,.37f, .37f,.28f, .47f,.44f,
                    .55f,.39f, .62f,.47f, .74f,.34f, .83f,.42f, .93f,.30f, 1,.36f},
            {0,.38f, .11f,.49f, .19f,.40f, .23f,.43f, .29f,.35f, .39f,.51f, .46f,.45f,
                    .58f,.57f, .68f,.43f, .73f,.48f, .83f,.32f, .90f,.43f, 1,.28f},
            {0,.52f, .14f,.42f, .29f,.61f, .37f,.52f, .51f,.68f, .64f,.57f, .72f,.54f,
                    .82f,.45f, .89f,.51f, 1,.35f}
    };

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path(), ridges[] = {new Path(), new Path(), new Path()};
    private final Path waves = new Path();
    private final float[] stars = new float[126];
    String bannerRequest = "";
    com.bumptech.glide.request.target.CustomViewTarget<LibraryCoverArtwork, android.graphics.Bitmap> bannerTarget;
    private android.graphics.Bitmap photo;
    private final android.graphics.RectF crop = new android.graphics.RectF();
    private final Paint photoPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    void setPhoto(android.graphics.Bitmap image) {
        photo = image;
        invalidate();
    }

    int profileAccent;
    private boolean fullWidth;
    private int accent;
    private Style style;
    private float radius, cx, cy, unit;
    private Shader sky, shade, halo, moon, rays;
    private final int[] ridgeColors = new int[3];

    LibraryCoverArtwork(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        refresh();
    }

    Style style() { return style; }

    void refresh() { setBanner("", false); }

    void setBanner(String token, boolean full) {
        int color = profileAccent != 0 ? profileAccent : AppearanceTheme.accent(getContext());
        int selected = AppearanceTheme.prefs(getContext()).getInt(PREF, 0);
        Style next = selected < 0 || selected >= Style.values().length ? Style.RIDGE : Style.values()[selected];
        if (!token.isEmpty() || full) {
            next = Style.RIDGE;
            for (Style item : Style.values()) if (item.token.equals(token)) next = item;
        }
        if (accent == color && next == style && fullWidth == full) return;
        fullWidth = full;
        style = next;
        accent = color;
        prepare(getWidth(), getHeight());
        invalidate();
    }

    // The identity content determines the hero height. Fill its final bounds on the second pass.
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), resolveSize(0, heightSpec));
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        prepare(w, h);
    }

    private void prepare(int w, int h) {
        if (w < 1 || h < 1) return;
        unit = getResources().getDisplayMetrics().density;
        clip.reset();
        float corner = fullWidth ? 0 : unit * 20;
        clip.addRoundRect(0, 0, w, h, corner, corner, Path.Direction.CW);
        cx = w * .674f;
        cy = h * .29f;
        radius = Math.min(h, w * .46f) * (style == Style.ORBIT ? .245f : .155f);
        int highlight = ColorUtils.blendARGB(accent, Color.WHITE, .61f);
        int twilight = ColorUtils.blendARGB(INK, accent, style == Style.RIDGE ? .66f : .28f);
        sky = new LinearGradient(0, 0, 0, h * .69f,
                new int[]{ColorUtils.blendARGB(INK, accent, .10f), twilight, INK},
                new float[]{0, .65f, 1}, Shader.TileMode.CLAMP);
        halo = new RadialGradient(cx, cy, radius * 3.8f, new int[]{
                ColorUtils.setAlphaComponent(highlight, 174), ColorUtils.setAlphaComponent(accent, 124),
                ColorUtils.setAlphaComponent(accent, 0)}, new float[]{0, .39f, 1}, Shader.TileMode.CLAMP);
        moon = new RadialGradient(cx - radius * .43f, cy - radius * .74f, radius * 1.84f,
                new int[]{Color.WHITE, highlight, style == Style.ORBIT ? INK : accent},
                new float[]{0, style == Style.ORBIT ? .14f : .57f, 1}, Shader.TileMode.CLAMP);
        shade = new LinearGradient(0, 0, 0, h,
                new int[]{0x00000000, 0x2805070b, 0xbc080b11, fullWidth ? AppearanceTheme.background(getContext()) : 0xff0c0e14},
                new float[]{0, .36f, .68f, 1}, Shader.TileMode.CLAMP);
        rays = new LinearGradient(0, 0, w, 0,
                new int[]{0x42ffffff, accent, highlight, 0x85ffffff}, null, Shader.TileMode.CLAMP);
        for (int i = 0; i < ridges.length; i++) {
            float[] points = RIDGES[i];
            Path path = ridges[i];
            path.rewind();
            path.moveTo(0, h);
            for (int j = 0; j < points.length; j += 2) path.lineTo(points[j] * w, points[j + 1] * h);
            path.lineTo(w, h);
            path.close();
            ridgeColors[i] = ColorUtils.blendARGB(INK, accent, .37f - .157f * i);
        }
        java.util.Random random = new java.util.Random(37);
        for (int i = 0; i < stars.length; i += 2) {
            stars[i] = random.nextFloat() * w;
            stars[i + 1] = random.nextFloat() * h * .6f;
        }
        waves.rewind();
        for (int i = 0; i < 27; i++) {
            float f = i / 26f;
            waves.moveTo(0, h * (.55f - .46f * f));
            waves.cubicTo(w * .32f, h * (-.22f + f * .32f), w * .31f, h * (1f - f * .27f),
                    w * .58f, h * (.30f + f * .12f));
            waves.cubicTo(w * .81f, h * (-.12f + .24f * f), w * .79f, h * (.32f + .28f * f),
                    w, h * (.39f + .26f * f));
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        if (sky == null) return;
        int save = canvas.save();
        canvas.clipPath(clip);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        if (photo != null) {
            LibraryBanner.draw(canvas, photo, getWidth(), getHeight(), .5f, .5f, 1, crop, photoPaint);
        } else drawPreset(canvas);
        paint.setColor(Color.WHITE);
        paint.setShader(shade);
        canvas.drawPaint(paint);
        canvas.restoreToCount(save);
    }

    private void drawPreset(Canvas canvas) {
        paint.setShader(sky);
        canvas.drawPaint(paint);
        paint.setShader(halo);
        canvas.drawPaint(paint);
        if (style == Style.WAVES) {
            paint.setShader(rays);
            paint.setStrokeWidth(unit * .7f);
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawPath(waves, paint);
            paint.setStyle(Paint.Style.FILL);
        } else {
            paint.setShader(null);
            paint.setColor(0x90ffffff);
            paint.setStrokeWidth(unit);
            canvas.drawPoints(stars, paint);
            paint.setColor(Color.WHITE);
            paint.setShader(moon);
            canvas.drawCircle(cx, cy, radius, paint);
            paint.setShader(null);
            if (style == Style.ORBIT) {
                canvas.save();
                canvas.rotate(-21, cx, cy);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(unit * 2.2f);
                paint.setColor(0x80ffffff);
                canvas.drawArc(cx - radius * 1.84f, cy - radius * .30f, cx + radius * 1.84f,
                        cy + radius * .30f, -56, 292, false, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.restore();
            } else {
                for (int i = 0; i < ridges.length; i++) {
                    paint.setColor(ridgeColors[i]);
                    canvas.drawPath(ridges[i], paint);
                }
            }
        }
    }
}
