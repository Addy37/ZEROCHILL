package com.webapp.crazyshit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.RadialGradient;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.widget.TextViewCompat;

import java.util.Locale;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

/** Shelf lettering is drawn into the card's display list. Only the large headers use TextViews. */
final class ShowsTitleArt {
    private static final Pattern[] THEMES = {
            words("fight|fights|fighting|crash|accidents?|chaos|horror|danger|extreme|riots?|street|rage|brawls?"),
            words("funny|comedy|weird|memes?|fails?|pranks?|crazy|bloopers?|party"),
            words("story|stories|classics?|retro|vintage|history|romance|love|diary|tales"),
            words("tech|technology|digital|virtual|gaming|cams?|cctv|caught|live|machines?"),
            words("speed|race|racing|sport|sports|cars|bikes|action|stunts?|wild"),
            words("night|midnight|dark|dreams?|mystery|beauty|models?|style|fashion")
    };
    private static final String[] FAMILIES = {"sans-serif-condensed", "sans-serif-black",
            "serif", "monospace", "sans-serif-black", "sans-serif-medium"};
    private static final int[] INKS = {0xffff9052, 0xffffce56, 0xffffdda4, 0xff83f6cd, 0xfffe7a91, 0xffceb6ff};
    private static final LruCache<String, Integer> STYLES = new LruCache<>(192);
    private static final LruCache<String, Lettering> LAYOUTS = new LruCache<>(128);
    // UI thread only. No strong references to Glide bitmaps, views, contexts or URLs.
    private static final WeakHashMap<Bitmap, Sample> SAMPLES = new WeakHashMap<>();

    private ShowsTitleArt() {}

    private static Pattern words(String alternatives) {
        return Pattern.compile("\\b(?:" + alternatives + ")\\b");
    }

    static int style(String title) {
        if (title == null) return 0;
        Integer cached = STYLES.get(title);
        if (cached != null) return cached;
        String value = title.toLowerCase(Locale.ROOT);
        int style = Math.floorMod(value.hashCode(), FAMILIES.length);
        for (int i = 0; i < THEMES.length; i++) {
            if (THEMES[i].matcher(value).find()) { style = i; break; }
        }
        STYLES.put(title, style);
        return style;
    }

    static boolean custom(NativeContentItem item) {
        return item != null && (item.isCategory() || item.isSeries())
                && !SeriesArtwork.applies(item.url);
    }

    static boolean hidePosterCaption(NativeContentItem item, int width, int height) {
        return item != null && item.isSeries() && SeriesArtwork.applies(item.url)
                && !item.imageUrl.trim().isEmpty() && width > 0 && height > 0
                && (height > width * 1.10f || item.seriesArtwork != null
                && item.imageUrl.equals(item.seriesArtwork.poster));
    }

    private static Typeface face(int style) {
        return Typeface.create(FAMILIES[style], style == 0 || style == 4
                ? Typeface.BOLD_ITALIC : style == 5 ? Typeface.NORMAL : Typeface.BOLD);
    }

    static void header(TextView view, String title, boolean custom, float standardSp) {
        header(view, title, custom, standardSp, "", false);
    }

    static void header(TextView view, String title, boolean custom, float standardSp, String url, boolean hero) {
        String value = title == null ? "" : title;
        ViewGroup.LayoutParams params = view.getLayoutParams();
        int style = style(value);
        int resource = custom ? ShowsArtCatalog.lookup(url, value, true) : 0;
        if (!custom && "always-be-prepared_30".equals(SeriesArtwork.key(url))
                && "Always Be Prepared".equalsIgnoreCase(value)) resource = R.drawable.show_prepared_wide;
        if (view instanceof ShowsWordmark.Label) ((ShowsWordmark.Label) view).design(resource);
        if (resource != 0 || hero) {
            view.setGravity(Gravity.CENTER);
            view.setMaxLines(3);
            view.setIncludeFontPadding(false);
            view.setLetterSpacing(0);
            view.setTextColor(Color.WHITE);
            view.setTypeface(Typeface.DEFAULT_BOLD);
            view.setText(value);
            if (params != null) {
                params.height = Math.round((hero ? 84 : 80) * view.getResources().getDisplayMetrics().density);
                view.setLayoutParams(params);
            }
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                    view, 12, hero ? 38 : 30, 1, TypedValue.COMPLEX_UNIT_SP);
            return;
        }
        view.setGravity(Gravity.BOTTOM | Gravity.START);
        view.setIncludeFontPadding(!custom);
        view.setTextScaleX(1f);
        view.setMaxLines(custom ? 3 : 2);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setTextColor(Color.WHITE);
        view.setLetterSpacing(custom ? tracking(style) : 0f);
        view.setTypeface(custom ? face(style) : Typeface.DEFAULT_BOLD);
        if (params != null) {
            int height = value.length() <= 16 ? 42 : value.length() <= 36 ? 62 : 78;
            params.height = custom ? Math.round(height * view.getResources().getDisplayMetrics().density)
                    : ViewGroup.LayoutParams.WRAP_CONTENT;
            view.setLayoutParams(params);
        }
        if (!custom) {
            TextViewCompat.setAutoSizeTextTypeWithDefaults(view, TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE);
            view.setTextSize(standardSp);
            view.setText(value);
            return;
        }
        SpannableString styled = new SpannableString(value);
        styled.setSpan(new ForegroundColorSpan(INKS[style]), value.lastIndexOf(' ') + 1, value.length(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(styled);
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                view, 10, 34, 1, TypedValue.COMPLEX_UNIT_SP);
    }

    private static float tracking(int style) {
        return style == 5 ? .11f : style == 3 ? .035f : style == 2 ? 0f : -.035f;
    }

    /** Sparse edge contrast and chroma, sampled once per decoded generation, never during draw. */
    static final class Sample {
        final int generation;
        final int ink;
        final boolean top;
        Sample(Bitmap image) {
            generation = image.getGenerationId();
            int[] detail = new int[2];
            float[] hsv = new float[3];
            float best = 0, hue = 0;
            for (int row = 0; row < 6; row++) {
                int last = -1;
                for (int col = 0; col < 8; col++) {
                    int pixel = image.getPixel((2 * col + 1) * image.getWidth() / 16,
                            (2 * row + 1) * image.getHeight() / 12);
                    int r = Color.red(pixel), g = Color.green(pixel), b = Color.blue(pixel);
                    int light = (r * 3 + g * 6 + b) / 10;
                    if (last >= 0 && (row < 2 || row >= 4)) detail[row / 3] += Math.abs(light - last);
                    last = light;
                    float chroma = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
                    if (chroma > best) {
                        Color.colorToHSV(pixel, hsv);
                        hue = hsv[0];
                        best = chroma;
                    }
                }
            }
            top = detail[1] > detail[0] * 1.6f + 210;
            hsv[0] = hue;
            hsv[1] = .52f;
            hsv[2] = 1f;
            ink = best < 25 ? 0 : Color.HSVToColor(hsv);
        }
    }

    static Sample sample(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled() || bitmap.getConfig() == Bitmap.Config.HARDWARE) return null;
        Sample sample = SAMPLES.get(bitmap);
        if (sample == null || sample.generation != bitmap.getGenerationId()) {
            sample = new Sample(bitmap);
            SAMPLES.put(bitmap, sample);
        }
        return sample;
    }

    static Lettering lettering(String title, int w, int h, float fontScale) {
        String key = w + "/" + h + "/" + fontScale + "/" + title;
        Lettering cached = LAYOUTS.get(key);
        if (cached != null) return cached;
        Lettering layout = new Lettering(title, w, h, fontScale);
        LAYOUTS.put(key, layout);
        return layout;
    }

    static final class Lettering {
        final int style, width, height;
        private final int seed;
        private Paint backdrop;
        private Path motif;
        final float unit, blockHeight;
        final Paint shade = new Paint();
        final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        final StaticLayout paragraph;
        final String lead, main;
        final float leadSize, mainSize;
        final boolean centered;
        final Shader bottomShade, topShade;
        final float leadX, mainX;

        Lettering(String title, int w, int h, float scale) {
            width = w;
            height = h;
            style = style(title);
            seed = title.hashCode() & Integer.MAX_VALUE;
            boolean tall = h > w;
            unit = Math.min(w / 150f, h / 100f);
            float maxWidth = w - (tall ? 26 : 34) * unit;
            float cap = (tall ? 28 : 23) * unit * Math.min(1.18f, scale);
            centered = style == 1 || style == 2 || style == 5;
            paint.setTypeface(face(style));
            paint.setLetterSpacing(tracking(style));
            paint.setTextScaleX(style == 0 ? .86f : 1f);
            String value = title.trim().replaceAll("\\s+", " ");
            String display = style == 2 || style == 1 ? value : value.toUpperCase(Locale.ROOT);
            int split = display.lastIndexOf(' ');
            String first = split < 0 ? "" : display.substring(0, split);
            String second = display.substring(split + 1);
            float firstFit = fit(first, maxWidth, cap * (style == 0 || style == 1 ? .93f : .63f));
            float secondFit = fit(second, maxWidth, cap);
            if (Math.min(firstFit, secondFit) < 13 * unit || value.length() > 27
                    || java.text.Bidi.requiresBidi(value.toCharArray(), 0, value.length())) {
                lead = main = "";
                leadSize = mainSize = 0;
                paint.setLetterSpacing(0);
                paint.setTextScaleX(.94f);
                // Keep more artwork visible for long copy. Extra lines remain available when needed.
                paragraph = fitParagraph(value, (int) maxWidth, h * (tall ? .46f : .54f),
                        (tall ? 17 : 16) * unit * Math.min(1.18f, scale));
                blockHeight = paragraph.getHeight();
            } else {
                paragraph = null;
                lead = first;
                main = second;
                leadSize = lead.isEmpty() ? 0 : firstFit;
                mainSize = secondFit;
                blockHeight = (leadSize + mainSize) * .95f;
            }
            paint.setShadowLayer(unit * 1.7f, 0, unit, 0xff000000);
            if (paragraph == null) {
                leadX = origin(lead, leadSize);
                mainX = origin(main, mainSize);
            } else leadX = mainX = 0;
            float extent = Math.min(h, blockHeight + 36 * unit);
            boolean compactLeft = !centered && paragraph == null && !tall
                    && Math.max(lineWidth(lead, leadSize), lineWidth(main, mainSize)) < w * .58f;
            bottomShade = compactLeft ? corner(h) : gradient(h - extent, h);
            topShade = compactLeft ? corner(0) : gradient(extent, 0);
        }

        private float lineWidth(String text, float size) {
            paint.setTextSize(size);
            return paint.measureText(text);
        }

        private float origin(String text, float size) {
            return centered ? (width - lineWidth(text, size)) / 2f : (height > width ? 13 : 17) * unit;
        }

        private RadialGradient corner(float y) {
            return new RadialGradient(0, y, width * .86f,
                    new int[]{0xd9000000, 0x79000000, 0}, new float[]{0, .55f, 1}, Shader.TileMode.CLAMP);
        }

        private LinearGradient gradient(float start, float end) {
            return new LinearGradient(0, start, 0, end, new int[]{0, 0x87000000, 0xd9000000},
                    new float[]{0, .48f, 1}, Shader.TileMode.CLAMP);
        }

        private float fit(String text, float maxWidth, float cap) {
            paint.setTextSize(cap);
            return Math.min(cap, cap * maxWidth / Math.max(1, paint.measureText(text)));
        }

        // LineBreaker names the same inline constant as Layout.BREAK_STRATEGY_BALANCED (API 23).
        @android.annotation.SuppressLint("InlinedApi")
        private StaticLayout fitParagraph(String text, int width, float height, float cap) {
            int lo = 1, hi = Math.round(cap);
            StaticLayout best = null;
            while (lo <= hi) {
                int size = (lo + hi) / 2;
                paint.setTextSize(size);
                StaticLayout candidate = StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
                        .setAlignment(centered ? Layout.Alignment.ALIGN_CENTER : Layout.Alignment.ALIGN_NORMAL)
                        .setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED)
                        .setIncludePad(false).build();
                if (candidate.getHeight() <= height || size == 1) {
                    best = candidate;
                    lo = size + 1;
                } else hi = size - 1;
            }
            paint.setTextSize(hi);
            return best;
        }

        // Missing art still has an identity, without downloading a substitute or retaining a bitmap.
        void drawFallback(Canvas canvas) {
            if (backdrop == null) {
                int color = Color.HSVToColor(new float[]{seed % 360, .78f, .76f});
                backdrop = new Paint(Paint.ANTI_ALIAS_FLAG);
                backdrop.setShader(new RadialGradient(width * .72f, height * .12f,
                        Math.max(width, height) * .83f, color, 0xff101020, Shader.TileMode.CLAMP));
                motif = new Path();
                float x = width * ((seed & 1) == 0 ? .32f : .72f);
                float y = height * .26f;
                if (seed % 3 == 0) {
                    motif.setFillType(Path.FillType.EVEN_ODD);
                    for (int n = 1; n <= 10; n++)
                        motif.addCircle(x, y, (n * 9 + 5) * unit, Path.Direction.CW);
                } else if (seed % 3 == 1) {
                    for (int i = -6; i < 8; i++) {
                        float left = x + i * 26 * unit;
                        motif.moveTo(left, 0);
                        motif.rLineTo(17 * unit, 0);
                        motif.lineTo(left - height * .65f, height);
                        motif.close();
                    }
                } else {
                    float r = unit * 36;
                    motif.addCircle(x, y, r, Path.Direction.CW);
                    for (int i = 0; i < 7; i++) {
                        float line = y + r + (3 + i * 6) * unit;
                        motif.addRect(x - r - i * unit * 3, line, x + r + i * unit * 3,
                                line + (4 - .46f * i) * unit, Path.Direction.CW);
                    }
                }
            }
            canvas.save();
            canvas.clipRect(0, 0, width, height);
            canvas.drawRect(0, 0, width, height, backdrop);
            shade.setShader(null);
            shade.setColor(0x30ffffff);
            canvas.drawPath(motif, shade);
            shade.setColor(Color.BLACK);
            canvas.restore();
        }

        void draw(Canvas canvas, Sample sample) { draw(canvas, sample, null, null); }

        void draw(Canvas canvas, Sample sample, ShowsWordmark art, Integer titleInk) {
            boolean top = sample != null && sample.top;
            int ink = titleInk != null ? titleInk : sample == null || sample.ink == 0 ? INKS[style] : sample.ink;
            shade.setShader(top ? topShade : bottomShade);
            canvas.drawRect(0, 0, width, height, shade);
            canvas.save();
            // Give both packaged and fallback lettering more room on portrait posters.
            // Keep the cover and its contrast gradient full bleed.
            if (height > width) canvas.scale(.94f, .94f, width * .5f, top ? 0 : height);
            if (art != null && art.ready()) {
                art.draw(canvas, width, height, true, top);
                canvas.restore();
                return;
            }
            canvas.translate(0, top ? unit * 13 : height - blockHeight - unit * 12);
            if (paragraph != null) {
                canvas.translate((width - paragraph.getWidth()) / 2f, 0);
                paint.setColor(titleInk == null ? Color.WHITE : ink);
                paragraph.draw(canvas);
                paint.setColor(ink);
                float start = centered ? paragraph.getWidth() / 2f - 12 * unit : 0;
                canvas.drawRect(start, -5 * unit, start + 24 * unit, -3 * unit, paint);
            } else {
                if (style == 1) canvas.rotate(-4, width * .5f, blockHeight * .5f);
                if (!lead.isEmpty()) line(canvas, lead, leadX, leadSize, leadSize * .8f,
                        style == 2 || style == 5 ? ink : Color.WHITE);
                float baseline = leadSize * .95f + mainSize * .79f;
                if (style == 0 || style == 4) {
                    line(canvas, main, mainX, mainSize, baseline + 2 * unit,
                            titleInk == null ? 0xff3d1018 : 0xff151515);
                }
                line(canvas, main, mainX, mainSize, baseline,
                        titleInk == null && (style == 2 || style == 5) ? Color.WHITE : ink);
                paint.setColor(ink);
                if (style == 3) {
                    canvas.drawRect(unit * 10, -unit * 5, unit * 29, -unit * 2, paint);
                    canvas.drawRect(unit * 32, -unit * 5, unit * 35, -unit * 2, paint);
                } else if (style == 5) {
                    canvas.drawRect(width * .36f, blockHeight + unit, width * .64f, blockHeight + 2 * unit, paint);
                }
            }
            canvas.restore();
        }

        private void line(Canvas canvas, String text, float x, float size, float baseline, int color) {
            paint.setTextSize(size);
            paint.setColor(color);
            canvas.drawText(text, x, baseline, paint);
        }
    }
}
