package com.webapp.crazyshit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import androidx.core.graphics.PathParser;

import static com.webapp.crazyshit.OverdriveSplash.ease;
import static com.webapp.crazyshit.OverdriveSplash.out;
import static com.webapp.crazyshit.OverdriveSplash.pulse;
import static com.webapp.crazyshit.OverdriveSplash.tone;

/** Comic print behind the launch insignia, in the same local coordinates as the face. */
final class OverdriveBurst {
    // Origin, length, width and accent tint of the diagonal brush strokes.
    private static final float[][] STROKES = {
            {-80, 8, 158, 14.5f, -.6f}, {-75, 19, 155, 14.5f, -.28f},
            {-69, 30, 144, 14.5f, -.02f}, {-79, -6, 135, 14.5f, -.31f},
            {-58, 41, 130, 14.5f, -.4f}, {-85, 5, 101, 2.5f, .23f},
            {-66, -7, 65, 2.5f, .21f}, {30, -31, 49, 2.5f, .36f},
            {-75, 37, 59, 2.5f, .26f}, {26, 12, 43, 2.5f, .36f},
            {-62, 43, 33, 2.5f, -.05f}
    };
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path blade = PathParser.createPathFromPathData(
            "M0,0 L.22,-.44 .72,-.56 .61,-.31 1,-.15 .88,.08 .932,.11 .64,.26 .16,.43 .34,.12 Z");
    private final Path dots = new Path();
    private final int dotColor;
    private final int[] colors = new int[STROKES.length];
    private final RadialGradient halo;
    private final Fleck[] flecks = new Fleck[99];

    OverdriveBurst(int accent) {
        int rgb = accent & 0x00ffffff;
        halo = new RadialGradient(0, 0, 1, new int[]{accent, 0xd1000000 | rgb, 0x85000000 | rgb,
                0x38000000 | rgb, 0x11000000 | rgb, rgb}, new float[]{0, .1f, .24f, .45f, .68f, 1},
                Shader.TileMode.CLAMP);
        dotColor = tone(accent, -.34f);
        for (int i = 0; i < colors.length; i++) colors[i] = tone(accent, STROKES[i][4]);
        // Batch the entire halftone field into one immutable shape.
        for (int i = -20; i <= 20; i++) {
            for (int j = -19; j <= 19; j++) {
                float x = i * 3.24f, y = j * 3.24f;
                float d = (float) Math.hypot(x * .89, y * 1.045);
                float radius = 1.3f * Math.min(1, (62 - d) / 16);
                if (d >= 37 && radius > .087f) dots.addCircle(x, y, radius, Path.Direction.CW);
            }
        }
        // Preserve the approved artwork's deterministic particle layout (samples 10 through 108).
        Samples samples = new Samples();
        for (int i = 0; i < 50; i++) samples.next();
        for (int i = 0; i < flecks.length; i++) {
            flecks[i] = new Fleck(accent, samples.next(), samples.next(), samples.next(),
                    samples.next(), samples.next());
        }
    }

    private static final class Samples {
        private int seed = 499;

        float next() {
            seed = seed * 1664525 + 1013904223;
            return (seed >>> 8) / 16777216f;
        }
    }

    private static final class Fleck {
        final float angle, x, y, spread, shape, light, weight;
        final int ink, ray;

        Fleck(int accent, float direction, float spread, float shape, float light, float weight) {
            angle = direction * 360;
            x = (float) Math.cos(direction * 2 * Math.PI);
            y = (float) Math.sin(direction * 2 * Math.PI);
            this.spread = spread;
            this.shape = shape;
            this.light = light;
            this.weight = weight;
            ink = tone(accent, light * (shape < .72f ? .29f : .62f));
            ray = tone(accent, spread * .78f);
        }
    }

    void draw(Canvas canvas, float ms, float cx, float cy, float turnDegrees) {
        float alpha = ease(ms, 106, 201);
        if (alpha <= 0) return;
        float burst = out(ms, 142, 412);
        float hit = pulse(ms, 175, 257, 464);
        float drift = 16 * (1 - ease(ms, 292, 725));
        canvas.save();
        canvas.translate(0, -26);
        canvas.scale(109, 104);
        paint.setShader(halo);
        paint.setAlpha(Math.round(255 * (.2f * burst + .33f * hit)));
        canvas.drawRect(-1, -1, 1, 1, paint);
        paint.setShader(null);
        canvas.restore();

        canvas.save();
        canvas.translate(cx, cy);
        canvas.save();
        float zoom = .48f + .52f * burst + .08f * hit;
        canvas.rotate(turnDegrees);
        canvas.scale(zoom, zoom);
        canvas.save();
        canvas.rotate(13.178f);
        paint.setColor(dotColor);
        paint.setAlpha(Math.round((197 + 45 * hit) * alpha));
        canvas.drawPath(dots, paint);
        canvas.restore();
        for (int i = 0; i < STROKES.length; i++) {
            float[] s = STROKES[i];
            stroke(canvas, s[0], s[1], s[2] * burst, s[3], -22.345f, colors[i], alpha);
        }
        for (Fleck f : flecks) {
            float d = 35 + burst * (9 + f.spread * 27) + f.weight * drift;
            float power = Math.min(1, Math.min(d - 44, 82 - d) / 9);
            if (power <= 0) continue;
            if (f.shape < .72f) {
                float radius = (.2f + f.weight * f.weight * f.weight * 1.53f) * power;
                paint.setColor(f.ink);
                paint.setAlpha(Math.round(204 * power * alpha));
                canvas.drawCircle(f.x * d, f.y * d, radius, paint);
            } else {
                stroke(canvas, f.x * d, f.y * d, (2 + 10 * f.weight * hit + 3 * f.spread) * burst,
                        .9f + 1.8f * f.light, f.angle, f.ink, power * alpha * .98f);
            }
        }
        canvas.restore();

        // The long speed lines move outward independently of the rotating print.
        float flash = pulse(ms, 112, 237, 433);
        if (flash > 0) {
            float distance = 42 + out(ms, 200, 475) * 63;
            for (int i = 51; i < 95; i++) {
                Fleck f = flecks[i];
                float d = distance + f.shape * 32;
                stroke(canvas, f.x * d, f.y * d, ((12 + 32 * f.light) * hit + 3) * burst,
                        1.2f + f.weight * f.weight * 2.8f, f.angle, f.ray, flash);
            }
        }
        canvas.restore();
    }

    void stroke(Canvas canvas, float x, float y, float length, float width,
                        float degrees, int color, float alpha) {
        if (length <= 0) return;
        canvas.save();
        canvas.translate(x, y);
        canvas.rotate(degrees);
        canvas.scale(length, width);
        paint.setColor(color);
        paint.setAlpha(Math.round(255 * alpha));
        canvas.drawPath(blade, paint);
        canvas.restore();
    }
}
