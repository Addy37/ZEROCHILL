package com.webapp.crazyshit;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.widget.TextViewCompat;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lightweight title treatments, derived from the existing collection name.
 * No generated images, network requests, persisted state or per-frame allocations. */
final class ShowsTitleArt {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final String[] FAMILIES = {
            "sans-serif-condensed", "sans-serif-black", "serif", "monospace",
            "sans-serif-condensed", "sans-serif-black"
    };

    private ShowsTitleArt() {}

    static int style(String title) {
        String value = title == null ? "" : title.toLowerCase(Locale.ROOT);
        if (value.matches(".*\\b(fight|fighting|crash|accident|chaos|horror|danger|extreme|riot|riots)\\b.*"))
            return 0;
        if (value.matches(".*\\b(funny|comedy|weird|meme|memes|fail|fails|prank|pranks)\\b.*"))
            return 1;
        if (value.matches(".*\\b(story|stories|classic|classics|retro|vintage)\\b.*"))
            return 2;
        if (value.matches(".*\\b(tech|technology|digital|virtual|gaming)\\b.*"))
            return 3;
        return Math.floorMod(value.hashCode(), FAMILIES.length);
    }

    static boolean custom(NativeContentItem item) {
        return item != null && (item.isCategory() || item.isSeries())
                && !SeriesArtwork.applies(item.url);
    }

    static boolean hidePosterCaption(NativeContentItem item, int width, int height) {
        return item != null && item.isSeries() && SeriesArtwork.applies(item.url)
                && !item.imageUrl.trim().isEmpty() && width > 0 && height > width * 1.10f;
    }

    static void header(TextView view, String title, boolean custom, float standardSp) {
        String value = title == null ? "" : title;
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (!custom) {
            TextViewCompat.setAutoSizeTextTypeWithDefaults(view, TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE);
            view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            view.setTextSize(standardSp);
            view.setTextColor(Color.WHITE);
            view.setLetterSpacing(0);
            view.setTextScaleX(1f);
            view.setIncludeFontPadding(true);
            view.setMaxLines(2);
            view.setEllipsize(TextUtils.TruncateAt.END);
            view.setText(value);
            if (params != null) {
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                view.setLayoutParams(params);
            }
            return;
        }

        int heightDp = value.length() <= 16 ? 52 : value.length() <= 36 ? 68 : 84;
        if (params != null) {
            params.height = dp(view, heightDp);
            view.setLayoutParams(params);
        }
        view.setGravity(Gravity.BOTTOM | Gravity.START);
        view.setIncludeFontPadding(false);
        view.setMaxLines(3);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setLineSpacing(0, 1f);
        apply(view, value, true);
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                view, 8, 34, 1, TypedValue.COMPLEX_UNIT_SP);
    }

    /** Compact caption: same style family as the hero, preserving the existing shelf geometry. */
    static void caption(TextView view, String title, boolean portrait) {
        String value = title == null ? "" : title;
        if (portrait && view.getLayoutParams() != null) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            params.height = dp(view, 60);
            view.setLayoutParams(params);
        }
        view.setMaxLines(3);
        view.setIncludeFontPadding(false);
        view.setLineSpacing(0, 1f);
        apply(view, value, false);
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                view, 8, portrait ? 15 : 13, 1, TypedValue.COMPLEX_UNIT_SP);
    }

    private static void apply(TextView view, String value, boolean header) {
        int style = style(value);
        int hash = value.toLowerCase(Locale.ROOT).hashCode();
        int weight = (style == 0 || style == 4 || (style == 1 && (hash & 1) == 0))
                ? Typeface.BOLD_ITALIC : Typeface.BOLD;
        view.setTypeface(Typeface.create(FAMILIES[style], weight));
        view.setTextScaleX(style == 0 || style == 4 ? 0.92f : 1f);
        view.setLetterSpacing(style == 3 ? 0.035f : style == 0 ? -0.025f : 0f);
        view.setTextColor(Color.WHITE);
        if (header) {
            view.setShadowLayer(dp(view, 4), 0, dp(view, 2), Color.BLACK);
        }
        // Preserve the original full title. Accent only an emphasized word.
        // Use the saved theme accent, lightened if necessary over a dark scrim.
        SpannableString styled = new SpannableString(value);
        Matcher matcher = WORD.matcher(value);
        int start = -1, end = -1, words = 0;
        while (matcher.find()) {
            words++;
            if (start < 0 || matcher.end() - matcher.start() >= end - start) {
                start = matcher.start();
                end = matcher.end();
            }
        }
        if (words > 1 && start >= 0) {
            int accent = AppearanceTheme.accent(view.getContext());
            accent = ColorUtils.setAlphaComponent(accent, 255);
            if (ColorUtils.calculateContrast(accent, Color.BLACK) < 4.5)
                accent = ColorUtils.blendARGB(accent, Color.WHITE, 0.55f);
            styled.setSpan(new ForegroundColorSpan(accent), start, end,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        view.setText(styled);
    }

    private static int dp(TextView view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }
}
