package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** Static sky behind the animated welcome mascot. Coordinates use a 400-unit stage. */
final class WizardSky extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int accent;
    private final RadialGradient halo;
    private final RadialGradient light;

    WizardSky(Context context, int accent) {
        super(context);
        this.accent = accent & 0xffffff;
        halo = new RadialGradient(0, 0, 198, new int[]{this.accent | 0x96000000,
                this.accent | 0x4a000000, this.accent}, null, Shader.TileMode.CLAMP);
        light = new RadialGradient(0, 0, 95, this.accent | 0xca000000, this.accent, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas canvas) {
        float scale = Math.min(getWidth(), getHeight()) / 400f;
        canvas.save();
        canvas.translate(getWidth() * .5f, getHeight() * .5f);
        canvas.scale(scale, scale);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(halo);
        canvas.drawCircle(0, 0, 198, paint);
        paint.setShader(null);
        for (int i = 0; i < 87; i++) {
            float x = (i * 173 % 388) - 194;
            float y = (i * 73 % 353) - 185;
            paint.setColor((i % 3 == 0 ? accent : 0xffffff) | ((36 + i * 17 % 160) << 24));
            canvas.drawCircle(x, y, .55f + i % 4 * .23f, paint);
        }
        canvas.save();
        canvas.rotate(-23);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f);
        paint.setColor(accent | 0x92000000);
        canvas.drawOval(-194, -65, 194, 65, paint);
        paint.setColor(accent | 0x50000000);
        canvas.drawOval(-181, -78, 181, 78, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(accent | 0xff000000);
        canvas.drawCircle(181, 23, 5, paint);
        canvas.drawCircle(-153, -41, 3, paint);
        canvas.restore();
        star(canvas, 130, -125, 9);
        star(canvas, -140, -68, 7);
        star(canvas, 135, 73, 5);
        star(canvas, -85, -158, 4);
        canvas.translate(0, 124);
        canvas.scale(1f, .13f);
        paint.setShader(light);
        canvas.drawCircle(0, 0, 95, paint);
        paint.setShader(null);
        canvas.restore();
    }

    private void star(Canvas canvas, float x, float y, float size) {
        paint.setColor(Color.WHITE);
        canvas.drawOval(x - 1f, y - size, x + 1f, y + size, paint);
        canvas.drawOval(x - size * .7f, y - 1f, x + size * .7f, y + 1f, paint);
    }
}
