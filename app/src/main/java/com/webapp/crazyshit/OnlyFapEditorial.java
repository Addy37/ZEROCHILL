package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

/** OnlyFap artwork treatments. No extra image loads or changes to the gallery's Glide targets. */
final class OnlyFapEditorial {
    private OnlyFapEditorial() {}

    static final int HERO_HEIGHT_DP = 560;
    static final int FAVORITE_PINK = 0xffff83c1;

    enum Format {
        DISCOVER(156, 1), NEW(124, 2), HOT(192, 1), POPULAR(150, 1), RECENT(124, 1);
        final int widthDp, rows;
        Format(int width, int rows) { this.widthDp = width; this.rows = rows; }
    }

    static int height(int width) { return Math.round(width * 216f / 148f); }

    static void name(TextView title) {
        title.setTypeface(Typeface.create("serif", Typeface.BOLD_ITALIC));
        title.setLetterSpacing(-.025f);
        title.setIncludeFontPadding(false);
        title.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    }

    // Sample a small grid synchronously while Glide still owns the displayed image. Hardware
    // images cannot be read without a GPU readback, so keep the theme color in that case.
    static int tone(Context context, Drawable artwork) {
        int base = ColorUtils.blendARGB(0xff872cda, AppearanceTheme.accent(context), .33f);
        if (!(artwork instanceof BitmapDrawable)) return base;
        Bitmap bitmap = ((BitmapDrawable) artwork).getBitmap();
        if (bitmap == null || bitmap.isRecycled() || bitmap.getConfig() == Bitmap.Config.HARDWARE) return base;
        int sample = base, best = 24;
        for (int y = 1; y < 6; y++) for (int x = 1; x < 6; x++) {
            int pixel = bitmap.getPixel(bitmap.getWidth() * x / 6, bitmap.getHeight() * y / 6);
            int r = Color.red(pixel), g = Color.green(pixel), b = Color.blue(pixel);
            int chroma = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
            if (Color.alpha(pixel) >= 192 && chroma > best) {
                best = chroma;
                sample = pixel;
            }
        }
        return ColorUtils.blendARGB(base, sample, .52f);
    }

    static GradientDrawable shade(Context context, Drawable artwork) {
        int tone = tone(context, artwork);
        int ink = ColorUtils.blendARGB(Color.BLACK, tone, .34f);
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {
                0x9704000e, 0x2804000e, 0x0004000e, 0x0004000e, 0x1c04000e,
                ColorUtils.setAlphaComponent(ink, 106), ColorUtils.setAlphaComponent(ink, 188),
                0xf006040b, Color.BLACK
        });
    }

    static GradientDrawable ring(Context context) {
        GradientDrawable ring = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {0xffff74c2, 0xffffc3df, 0xffd368ff, AppearanceTheme.accent(context), 0xffff74c2});
        ring.setGradientType(GradientDrawable.SWEEP_GRADIENT);
        ring.setShape(GradientDrawable.OVAL);
        return ring;
    }

    static ImageView favoriteMark(Context context) {
        ImageView mark = new ImageView(context);
        mark.setImageResource(R.drawable.ic_action_heart_filled);
        mark.setColorFilter(FAVORITE_PINK);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int inset = BrowseUi.dp(context, 5);
        mark.setPadding(inset, inset, inset, inset);
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xdc40172e, 0xd80b0712});
        glass.setShape(GradientDrawable.OVAL);
        glass.setStroke(BrowseUi.dp(context, 1), 0x75ffb4d9);
        mark.setBackground(glass);
        mark.setVisibility(View.GONE);
        return mark;
    }

    static void glass(TextView selector) {
        Context context = selector.getContext();
        GradientDrawable glass = ContentPreferenceUi.heroButtonBackground(context);
        int alpha = Math.round(104 * AppearanceTheme.glassTransparency(context)
                * AppearanceTheme.glassIntensity(context));
        glass.setColors(new int[] {Color.argb(alpha, 227, 201, 255), 0x009168c9});
        glass.setStroke(BrowseUi.dp(context, 1),
                Color.argb(Math.round(145 * AppearanceTheme.glassEdge(context)), 255, 255, 255));
        selector.setForeground(glass);
    }

    /** Show position within the visible Popular selection, including after moves and exclusions. */
    static final class Positions extends RecyclerView.ItemDecoration {
        private final TextView heading;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float unit;
        private final Shader gold;
        Positions(TextView heading) {
            this.heading = heading;
            unit = heading.getResources().getDisplayMetrics().density;
            paint.setTypeface(Typeface.create("sans-serif-black", Typeface.ITALIC));
            paint.setTextSize(41f * unit);
            gold = new LinearGradient(0, 10 * unit, 0, 43 * unit,
                    new int[]{0xfffff8db, 0xffffde82, 0xffef9f41}, null, Shader.TileMode.CLAMP);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void onDrawOver(Canvas canvas, RecyclerView rail, RecyclerView.State state) {
            if (!"Popular".contentEquals(heading.getText())) return;
            for (int i = 0; i < rail.getChildCount(); i++) {
                View card = rail.getChildAt(i);
                int position = rail.getChildAdapterPosition(card);
                if (position < 0) continue;
                String number = Integer.toString(position + 1);
                int checkpoint = canvas.save();
                canvas.translate(card.getX(), card.getY());
                float x = 8 * unit, y = 41 * unit;
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL_AND_STROKE);
                paint.setStrokeWidth(3.5f * unit);
                paint.setColor(0xd31b0a19);
                canvas.drawText(number, x, y + 2 * unit, paint);
                paint.setColor(0xff49232a);
                canvas.drawText(number, x, y, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(gold);
                canvas.drawText(number, x, y, paint);
                canvas.restoreToCount(checkpoint);
            }
        }
    }

    /** The same rail can become Fanbox or a filtered collection after a preference change. */
    static final class EmberEdge extends RecyclerView.ItemDecoration {
        private final TextView heading;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float radius;

        EmberEdge(TextView heading, int cardWidth) {
            this.heading = heading;
            float unit = heading.getResources().getDisplayMetrics().density;
            radius = 8f * unit;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.25f * unit);
            paint.setShader(new LinearGradient(0, height(cardWidth) * .65f, 0, height(cardWidth),
                    new int[]{0x00ff7044, 0x55ff573c, 0xcaffad55}, null, Shader.TileMode.CLAMP));
        }

        @Override public void onDrawOver(Canvas canvas, RecyclerView rail, RecyclerView.State state) {
            if (!"Hot".contentEquals(heading.getText())) return;
            for (int i = 0; i < rail.getChildCount(); i++) {
                View card = rail.getChildAt(i);
                int checkpoint = canvas.save();
                canvas.translate(card.getX(), card.getY());
                float inset = paint.getStrokeWidth() / 2f;
                canvas.drawRoundRect(inset, inset, card.getWidth() - inset, card.getHeight() - inset,
                        radius, radius, paint);
                canvas.restoreToCount(checkpoint);
            }
        }
    }

    /** Reuse the already displayed crop. Never hand a pooled Glide drawable to a dialog. */
    static boolean preview(ImageView image, NativeContentItem creator, VideoActionSheet.Section... actions) {
        Activity activity = ShitTokShareSheet.activity(image);
        if (activity == null || creator == null) return false;
        ShitTokShareSheet menu = ShitTokShareSheet.open(activity, creator, null,
                SharedContentReference.fromItem(creator), actions);
        if (menu == null) return false;
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int inset = BrowseUi.dp(activity, 12);
        row.setPadding(inset, inset, inset, inset);
        row.setBackground(BrowseUi.rounded(activity, 0xff17121f, 14));
        if (image.getDrawable() != null && image.getWidth() > 0 && image.getHeight() > 0) {
            int height = Math.min(image.getHeight(), 432);
            int width = Math.max(1, Math.round(height * image.getWidth() / (float) image.getHeight()));
            Bitmap copy = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(copy);
            canvas.scale(width / (float) image.getWidth(), height / (float) image.getHeight());
            try {
                image.draw(canvas);
                ImageView portrait = new ImageView(activity);
                portrait.setImageBitmap(copy);
                portrait.setBackground(BrowseUi.rounded(activity, Color.BLACK, 9));
                portrait.setClipToOutline(true);
                int h = BrowseUi.dp(activity, 124);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        Math.min(h, Math.round(h * width / (float) height)), h);
                params.setMarginEnd(inset);
                row.addView(portrait, params);
            } catch (IllegalArgumentException | IllegalStateException hardwareOnly) {
                // A hardware-only image cannot be drawn into a software canvas. Keep all actions.
            }
        }
        TextView title = BrowseUi.text(activity, creator.title, 21, Color.WHITE);
        title.setTypeface(Typeface.create("serif", Typeface.BOLD_ITALIC));
        title.setMaxLines(3);
        title.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        menu.prependPreview(row);
        return true;
    }
}
