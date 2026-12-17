package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.core.graphics.ColorUtils;

/** Offline highlight art. The dock and resume examples never show personal media. */
final class WhatsNewPreview extends View {
    private final WhatsNewDialog.Highlight page;
    private final WizardMascotArt mascot;
    private final LibraryCoverArtwork[] covers;
    private final Path clip = new Path();
    private final int accent, soft;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable[] glyphs;
    private final RadialGradient light;

    WhatsNewPreview(Context context, WhatsNewDialog.Highlight page) {
        super(context);
        this.page = page;
        accent = AppearanceTheme.accent(context);
        soft = ColorUtils.setAlphaComponent(accent, 74);
        mascot = page == WhatsNewDialog.Highlight.TOUR ? new WizardMascotArt(context, accent) : null;
        light = new RadialGradient(160, 83, 82, soft, Color.TRANSPARENT, Shader.TileMode.CLAMP);
        int[] resources = {R.drawable.ic_nav_series, R.drawable.ic_nav_chaos,
                R.drawable.ic_nav_onlyfap, R.drawable.ic_more_library, R.drawable.ic_player_pause,
                R.drawable.ic_more_close, R.drawable.ic_player_play};
        glyphs = new Drawable[resources.length];
        for (int i = 0; i < resources.length; i++) {
            glyphs[i] = context.getDrawable(resources[i]).mutate();
            glyphs[i].setTint(i == 4 ? AppearanceTheme.onAccent(context) : Color.WHITE);
        }
        if (page == WhatsNewDialog.Highlight.DOCK) glyphs[0].setTint(accent);
        covers = page == WhatsNewDialog.Highlight.LIBRARY
                ? new LibraryCoverArtwork[]{cover("waves"), cover("orbit"), cover("moonrise")} : null;
        clip.addRoundRect(0, 0, 164, 96, 11, 11, Path.Direction.CW);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private LibraryCoverArtwork cover(String preset) {
        LibraryCoverArtwork artwork = new LibraryCoverArtwork(getContext());
        artwork.setBanner(preset, true);
        artwork.layout(0, 0, 164, 96);
        return artwork;
    }

    @Override protected void onDraw(Canvas canvas) {
        float scale = Math.min(getWidth() / 320f, getHeight() / 166f);
        canvas.save();
        canvas.translate((getWidth() - 320 * scale) / 2, (getHeight() - 166 * scale) / 2);
        canvas.scale(scale, scale);
        paint.setColor(Color.WHITE);
        paint.setShader(light);
        canvas.save();
        canvas.scale(1.8f, 1, 160, 83);
        canvas.drawRect(0, 0, 320, 166, paint);
        canvas.restore();
        paint.setShader(null);
        paint.setColor(soft);
        for (int i = 0; i < 44; i++) {
            canvas.drawCircle(12 + (i * 71) % 296, 8 + (i * 29) % 149, i % 7 == 0 ? 1.5f : .8f, paint);
        }
        switch (page) {
            case TOUR:
                canvas.save();
                canvas.rotate(-14, 160, 87);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1);
                canvas.drawOval(20, 44, 300, 130, paint);
                canvas.drawOval(36, 51, 284, 123, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.restore();
                tile(canvas, 0, 55, 63, -15);
                tile(canvas, 1, 270, 103, 15);
                mascot.draw(canvas, 80, 3, 160, WizardMascotArt.SKATE, .8f);
                break;
            case DOCK:
                box(canvas, 28, 24, 292, 142, 30, soft);
                box(canvas, 29, 25, 291, 141, 29, 0xf4090c15);
                tile(canvas, 0, 65, 57, 0);
                box(canvas, 97, 44, 100, 52, 2, accent);
                box(canvas, 103, 40, 106, 54, 2, accent);
                box(canvas, 109, 43, 112, 52, 2, accent);
                box(canvas, 119, 45, 157, 50, 3, accent);
                box(canvas, 97, 59, 187, 67, 4, 0xffdfe6ef);
                paint.setColor(accent);
                canvas.drawCircle(223, 57, 16, paint);
                icon(canvas, 4, 223, 57, 19);
                icon(canvas, 5, 263, 57, 21);
                box(canvas, 44, 85, 276, 88, 2, 0x55ffffff);
                box(canvas, 44, 85, 186, 88, 2, accent);
                for (int i = 0; i < 4; i++) icon(canvas, i, 71 + 59 * i, 113, 22);
                break;
            case LIBRARY:
                poster(canvas, covers[0], 104, 78, -13, .8f);
                poster(canvas, covers[1], 216, 78, 13, .8f);
                poster(canvas, covers[2], 160, 95, 0, 1.1f);
                break;
        }
        canvas.restore();
    }

    private void poster(Canvas canvas, LibraryCoverArtwork cover, int x, int y, int angle, float scale) {
        canvas.save();
        canvas.translate(x, y);
        canvas.rotate(angle);
        canvas.scale(scale, scale);
        box(canvas, -84, -50, 84, 50, 13, 0xff354053);
        canvas.translate(-82, -48);
        canvas.clipPath(clip);
        cover.draw(canvas);
        box(canvas, 64, 30, 100, 66, 18, 0xaa060912);
        icon(canvas, 6, 82, 48, 24);
        box(canvas, 12, 83, 152, 86, 2, 0x66ffffff);
        box(canvas, 12, 83, 97, 86, 2, accent);
        canvas.restore();
    }

    private void tile(Canvas canvas, int index, int x, int y, int angle) {
        canvas.save();
        canvas.rotate(angle, x, y);
        box(canvas, x - 20, y - 20, x + 20, y + 20, 12, soft);
        box(canvas, x - 19, y - 19, x + 19, y + 19, 11, 0xad111625);
        icon(canvas, index, x, y, 25);
        canvas.restore();
    }

    private void icon(Canvas canvas, int index, int x, int y, int side) {
        int left = x - side / 2, top = y - side / 2;
        glyphs[index].setBounds(left, top, left + side, top + side);
        glyphs[index].draw(canvas);
    }

    private void box(Canvas canvas, int l, int t, int r, int b, int radius, int color) {
        paint.setColor(color);
        canvas.drawRoundRect(l, t, r, b, radius, radius, paint);
    }
}
