package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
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
                0x8804000e, 0x1204000e, 0x00000000, 0x00000000, 0x24000000,
                ColorUtils.setAlphaComponent(ink, 137), 0xe607040e, Color.BLACK
        });
    }

    static GradientDrawable ring(Context context) {
        GradientDrawable ring = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {0xffff4ba9, 0xffffb2e8, 0xff994bff, AppearanceTheme.accent(context)});
        ring.setShape(GradientDrawable.OVAL);
        return ring;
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
        Positions(TextView heading) {
            this.heading = heading;
            unit = heading.getResources().getDisplayMetrics().density;
            paint.setTypeface(Typeface.create("sans-serif-black", Typeface.ITALIC));
            paint.setTextSize(43f * unit);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void onDrawOver(Canvas canvas, RecyclerView rail, RecyclerView.State state) {
            if (!"Popular".contentEquals(heading.getText())) return;
            for (int i = 0; i < rail.getChildCount(); i++) {
                View card = rail.getChildAt(i);
                int position = rail.getChildAdapterPosition(card);
                if (position < 0) continue;
                String number = Integer.toString(position + 1);
                float x = card.getX() + 8 * unit, y = card.getY() + 42 * unit;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(4 * unit);
                paint.setColor(0xdb160c1f);
                canvas.drawText(number, x, y, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xffffdf93);
                canvas.drawText(number, x, y, paint);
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
