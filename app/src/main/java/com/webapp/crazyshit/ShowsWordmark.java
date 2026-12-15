package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import androidx.appcompat.widget.AppCompatTextView;
import java.util.EnumMap;
import java.util.Locale;

/** Art direction for recurring labels. Each mark is built once in a 300 x 100 design space. */
final class ShowsWordmark {
    private enum Design {
        FIGHTS, WTF, FUNNY, STORIES, TECHNOLOGY, ACCIDENTS, FAIL, MEMES, BIZARRE, PREPARED
    }
    private static final EnumMap<Design, ShowsWordmark> CACHE = new EnumMap<>(Design.class);

    static ShowsWordmark forTitle(String title) {
        if (title == null || title.length() > 20) return null;
        Design design;
        switch (title.trim().toLowerCase(Locale.ROOT)) {
            case "fights": design = Design.FIGHTS; break;
            case "wtf": design = Design.WTF; break;
            case "funny": design = Design.FUNNY; break;
            case "stories": design = Design.STORIES; break;
            case "technology": design = Design.TECHNOLOGY; break;
            case "accidents": design = Design.ACCIDENTS; break;
            case "fail": design = Design.FAIL; break;
            case "memes": design = Design.MEMES; break;
            case "bizarre": design = Design.BIZARRE; break;
            case "always be prepared": design = Design.PREPARED; break;
            default: return null;
        }
        ShowsWordmark mark = CACHE.get(design);
        if (mark == null) {
            mark = new ShowsWordmark(design);
            CACHE.put(design, mark);
        }
        return mark;
    }

    private final Design design;
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path letters = new Path();
    private final Path ornament = new Path();
    private final LinearGradient gradient;
    private final int shadow;
    private final float angle;
    private final boolean narrow;

    private ShowsWordmark(Design design) {
        this.design = design;
        String family = "sans-serif-black";
        String text = design.name();
        int top = Color.WHITE, bottom = 0xffdce6f2, depth = 0xff18203a;
        float tilt = 0, tracking = -.045f, height = 66, width = 260;
        boolean italic = false;
        switch (design) {
            case FIGHTS:
                italic = true; tilt = -5; height = 63;
                bottom = 0xffffbc90; depth = 0xffe53118;
                for (int i = 0; i < 3; i++) slash(36 + i * 17, 84, 11, 10);
                ornament.addRect(92, 84, 263, 88, Path.Direction.CW);
                break;
            case WTF:
                width = 204; height = 68; tracking = .025f; tilt = -3; depth = 0xffef206e;
                break;
            case FUNNY:
                text = "Funny"; tilt = -6; italic = true; width = 224; height = 69;
                top = 0xfffffca0; bottom = 0xffffbc32; depth = 0xffbc3169;
                break;
            case STORIES:
                text = "Stories"; family = "serif"; italic = true; width = 228; height = 63;
                top = 0xfffff7ea; bottom = 0xffffcf9c; depth = 0xffa05f41;
                ornament.addRect(71, 91, 142, 93, Path.Direction.CW);
                ornament.addRect(158, 91, 229, 93, Path.Direction.CW);
                ornament.moveTo(150, 86); ornament.lineTo(155, 92);
                ornament.lineTo(150, 98); ornament.lineTo(145, 92); ornament.close();
                break;
            case TECHNOLOGY:
                family = "monospace"; tracking = .045f; height = 40; width = 284;
                bottom = 0xff63fbff; depth = 0xff008ba0;
                for (int i = 0; i < 5; i++) ornament.addRect(9 + i * 9, 17, 14 + i * 9, 22, Path.Direction.CW);
                ornament.addRect(56, 19, 291, 21, Path.Direction.CW);
                ornament.addRect(252, 79, 291, 83, Path.Direction.CW);
                break;
            case ACCIDENTS:
                top = 0xffffe574; bottom = 0xffff9421; depth = 0xffc65016;
                height = 51; width = 275; family = "sans-serif-condensed";
                for (int i = 0; i < 17; i++) slash(20 + i * 16, 84, 9, 8);
                break;
            case FAIL:
                width = 167; height = 56; tilt = 5; top = 0xffffefde; bottom = 0xffffbfac;
                depth = 0xffff4939;
                ornament.setFillType(Path.FillType.EVEN_ODD);
                ornament.addRoundRect(42, 8, 258, 92, 6, 6, Path.Direction.CW);
                ornament.addRoundRect(48, 14, 252, 86, 2, 2, Path.Direction.CW);
                break;
            case MEMES:
                height = 64; tilt = -3; bottom = 0xffdef55a; depth = 0xff7752d8;
                break;
            case BIZARRE:
                family = "serif"; height = 62; top = 0xfff8dcff; bottom = 0xffc07bff;
                tracking = .015f; depth = 0xff7c30c7;
                break;
            case PREPARED:
                text = "ALWAYS BE PREPARED"; family = "sans-serif-condensed";
                height = 34; width = 292; top = 0xffffdb65; bottom = 0xffdf911a; depth = 0xff623106;
                break;
        }
        angle = tilt;
        shadow = depth;
        narrow = design == Design.PREPARED || design == Design.TECHNOLOGY;
        brush.setTypeface(Typeface.create(family, italic ? Typeface.BOLD_ITALIC : Typeface.BOLD));
        brush.setTextSize(96);
        brush.setLetterSpacing(tracking);
        brush.getTextPath(text, 0, text.length(), 0, 0, letters);
        RectF bounds = new RectF();
        letters.computeBounds(bounds, true);
        android.graphics.Matrix matrix = new android.graphics.Matrix();
        matrix.setRectToRect(bounds, new RectF(150 - width / 2, 50 - height / 2,
                150 + width / 2, 50 + height / 2), android.graphics.Matrix.ScaleToFit.FILL);
        letters.transform(matrix);
        gradient = new LinearGradient(0, 50 - height / 2, 0, 50 + height / 2, top, bottom, Shader.TileMode.CLAMP);
        brush.setStrokeJoin(Paint.Join.ROUND);
    }

    private void slash(float x, float y, float width, float height) {
        ornament.moveTo(x, y); ornament.rLineTo(width, 0); ornament.rLineTo(-7, height);
        ornament.rLineTo(-width, 0); ornament.close();
    }

    // Each recurring design owns at most one small transparent texture, shared between
    // all shelf sizes. Keep the full paths for wide headers. UI thread, no Glide pixels.
    private static final Paint FILTER = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private Bitmap shelf;

    void prepareShelf(int width) {
        int w = Math.max(1, Math.min(width, 480));
        if (shelf != null && shelf.getWidth() >= w) return;
        int h = (w + 2) / 3;
        shelf = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        shelf.setDensity(Bitmap.DENSITY_NONE);
        draw(new Canvas(shelf), 0, 0, w, h, true);
    }

    void drawShelf(Canvas canvas, float width, float box, float y) {
        float scale = Math.min(width * .91f / shelf.getWidth(),
                box / (narrow ? shelf.getHeight() * .68f : shelf.getHeight()));
        canvas.save();
        canvas.translate((width - shelf.getWidth() * scale) / 2, y + (box - shelf.getHeight() * scale) / 2);
        canvas.scale(scale, scale);
        canvas.drawBitmap(shelf, 0, 0, FILTER);
        canvas.restore();
    }

    void draw(Canvas c, float x, float y, float width, float height, boolean centered) {
        float scale = Math.min(width / 300f, height / (design == Design.PREPARED ? 50f : narrow ? 68f : 100f));
        c.save();
        c.translate(x + (centered ? width / 2 : 150 * scale), y + height / 2);
        c.scale(scale, scale);
        c.rotate(angle);
        c.translate(-150, -50);
        brush.setShader(null);
        brush.setStyle(Paint.Style.FILL_AND_STROKE);
        brush.setColor(0xff110e1c);
        brush.setStrokeWidth(9);
        c.drawPath(letters, brush);
        brush.setStyle(Paint.Style.FILL);
        brush.setColor(shadow);
        c.drawPath(ornament, brush);
        c.save();
        if (design == Design.WTF || design == Design.BIZARRE) {
            c.translate(design == Design.WTF ? -6 : -3, 0);
            brush.setColor(0xff15ebe3);
            c.drawPath(letters, brush);
            c.translate(design == Design.WTF ? 12 : 6, 0);
            brush.setColor(shadow);
        } else c.translate(2, design == Design.MEMES ? 8 : 5);
        c.drawPath(letters, brush);
        c.restore();
        brush.setShader(gradient);
        c.drawPath(letters, brush);
        c.restore();
    }

    /** Keep the full text in the accessibility node even when drawing the mark. */
    static final class Label extends AppCompatTextView {
        private ShowsWordmark mark;
        private boolean centered;

        Label(Context context) { super(context); }

        void design(String title, boolean alignCenter) {
            mark = forTitle(title);
            centered = alignCenter;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (mark == null) super.onDraw(canvas);
            else mark.draw(canvas, 0, 0, getWidth(), getHeight(), centered);
        }
    }
}
