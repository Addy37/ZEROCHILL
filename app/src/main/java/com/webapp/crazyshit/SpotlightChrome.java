package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;

/** Scope marks, search focus ring and compact, keyboard-friendly local picks. */
final class SpotlightChrome {
    private SpotlightChrome() {}

    static int icon(SearchPanel.Scope scope) {
        switch (scope) {
            case SHOWS: return R.drawable.ic_nav_series;
            case ONLYFAP: return R.drawable.ic_nav_onlyfap;
            case BUNKR_ALBUMS: return R.drawable.ic_source_bunkr;
            case EROME: return R.drawable.ic_gallery_strip;
            case XMEGADRIVE: return R.drawable.ic_player_play;
            case BADDIEHUB: return R.drawable.ic_smart_cache_bolt;
            case LIBRARY: return R.drawable.ic_nav_saved;
            default: return R.drawable.ic_nav_search;
        }
    }

    static void mark(TextView chip, int res) {
        Context context = chip.getContext();
        Drawable glyph = context.getDrawable(res).mutate();
        glyph.setTint(chip.getCurrentTextColor());
        int size = dp(context, 16);
        glyph.setBounds(0, 0, size, size);
        chip.setCompoundDrawablePadding(dp(context, 5));
        chip.setCompoundDrawablesRelative(glyph, null, chip.getCompoundDrawablesRelative()[2], null);
    }

    static int accent(Context context) {
        return ColorUtils.blendARGB(AppearanceTheme.accent(context), Color.WHITE, .24f);
    }

    static GradientDrawable resultSurface(Context context, boolean featured) {
        int surface = AppearanceTheme.surface(context);
        GradientDrawable fill = BrowseUi.rounded(context, surface, 14);
        if (featured) {
            int highlight = accent(context);
            fill.setOrientation(GradientDrawable.Orientation.TL_BR);
            fill.setColors(new int[]{ColorUtils.blendARGB(surface, highlight, .23f), surface});
            fill.setStroke(dp(context, 1), ColorUtils.setAlphaComponent(highlight, 92));
        }
        return fill;
    }

    static TextView matchLabel(Context context) {
        TextView label = new TextView(context);
        ZeroChillTypography.apply(label, ZeroChillTypography.Role.MICRO);
        label.setText("BEST MATCH");
        label.setMaxLines(2);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setTextColor(accent(context));
        label.setLetterSpacing(.11f);
        label.setPadding(0, 0, 0, dp(context, 5));
        return label;
    }

    static boolean best(String query, NativeContentItem item) {
        return query != null && !query.isEmpty() && item != null
                && SpotlightMatch.score(query, item.title) < Integer.MAX_VALUE;
    }

    // Keep the transparent RecyclerView host and its native ripple. Its one child owns the
    // same surface and inset as the matching card in All, including after a rank change.
    static void cardRow(MaterialCardView card, LinearLayout row) {
        Context context = card.getContext();
        card.setTag(R.id.zerochill_surface_styled, true);
        card.setCardBackgroundColor(Color.TRANSPARENT);
        card.setCardElevation(0f);
        card.setRadius(dp(context, 14));
        card.setStrokeWidth(0);
        card.setFocusable(true);
        card.setClickable(true);
        card.setRippleColor(android.content.res.ColorStateList.valueOf(
                ColorUtils.setAlphaComponent(AppearanceTheme.accent(context), 44)));
        ZeroChillMotion.installPressFeedback(card);
        RecyclerView.LayoutParams size = new RecyclerView.LayoutParams(-1, -2);
        size.setMargins(dp(context, 14), 0, dp(context, 14), dp(context, 8));
        card.setLayoutParams(size);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipToOutline(true);
    }

    static void bindRow(LinearLayout row, TextView label, TextView title, boolean featured) {
        Context context = row.getContext();
        if (row.getBackground() == null || (label.getVisibility() == View.VISIBLE) != featured) {
            row.setBackground(resultSurface(context, featured));
            int inset = dp(context, featured ? 10 : 6);
            row.setPadding(inset, inset, inset, inset);
            label.setVisibility(featured ? View.VISIBLE : View.GONE);
            title.setTextColor(AppearanceTheme.primaryText(context));
            title.setTextSize(featured ? 18f : 16f);
            title.setMaxLines(featured || context.getResources().getConfiguration().fontScale > 1.2f ? 3 : 2);
        }
    }

    static void heading(TextView title, int res) {
        Context context = title.getContext();
        ZeroChillTypography.apply(title, ZeroChillTypography.Role.CONTENT);
        Drawable glyph = context.getDrawable(res).mutate();
        int iconSize = dp(context, 19);
        glyph.setBounds(0, 0, iconSize, iconSize);
        glyph.setTint(accent(context));
        title.setCompoundDrawablesRelative(glyph, null, null, null);
        title.setCompoundDrawablePadding(dp(context, 8));
    }

    static void status(TextView view, SearchPanel.Scope scope, String message, boolean compact) {
        Context context = view.getContext();
        int inset = dp(context, compact ? 12 : 20);
        view.setBackground(resultSurface(context, false));
        view.setPadding(inset, inset, inset, inset);
        Drawable glyph = compact ? null : context.getDrawable(icon(scope)).mutate();
        if (glyph != null) {
            glyph.setBounds(0, 0, dp(context, 30), dp(context, 30));
            glyph.setTint(accent(context));
        }
        view.setCompoundDrawables(null, glyph, null, null);
        view.setCompoundDrawablePadding(dp(context, 12));
        android.text.SpannableString text = new android.text.SpannableString(message);
        int line = message.indexOf('\n');
        int end = line < 0 ? message.length() : line;
        int flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, end, flags);
        text.setSpan(new android.text.style.RelativeSizeSpan(1.14f), 0, end, flags);
        text.setSpan(new android.text.style.ForegroundColorSpan(AppearanceTheme.primaryText(context)), 0, end, flags);
        view.setText(text);
    }

    static void footer(TextView view, boolean busy, boolean retry, boolean more) {
        Context context = view.getContext();
        boolean action = !busy && (retry || more);
        view.setTextColor(action ? accent(context) : AppearanceTheme.secondaryText(context));
        view.setBackground(action ? ZeroChillUi.ripple(context, resultSurface(context, true),
                R.dimen.zc_radius_small) : null);
        view.setPaddingRelative(dp(context, busy ? 0 : 12), dp(context, 6), dp(context, 12), dp(context, 6));
        Drawable glyph = busy ? null : context.getDrawable(more ? R.drawable.ic_more_chevron
                : R.drawable.ic_shittok_refresh).mutate();
        if (glyph != null) {
            glyph.setTint(view.getCurrentTextColor());
            glyph.setBounds(0, 0, dp(context, 18), dp(context, 18));
        }
        view.setCompoundDrawablesRelative(null, null, glyph, null);
        view.setCompoundDrawablePadding(dp(context, 6));
        view.setContentDescription(view.getText() + (action || busy ? "" : ", Refresh search"));
    }

    static void style(View header, ImageView search, ImageView privacy, boolean focused, boolean privateMode) {
        Context context = header.getContext();
        int accent = AppearanceTheme.accent(context);
        int surface = ZeroChillUi.background(context);
        GradientDrawable pill = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                ColorUtils.setAlphaComponent(ColorUtils.blendARGB(surface, accent, focused ? .20f : .09f), 212),
                ColorUtils.setAlphaComponent(surface, 186)});
        pill.setCornerRadius(dp(context, 28));
        pill.setStroke(dp(context, 1), ColorUtils.setAlphaComponent(accent, focused ? 172 : 60));
        header.setBackground(pill);
        search.setColorFilter(focused ? accent : AppearanceTheme.primaryText(context));
        privacy.setSelected(privateMode);
        privacy.setColorFilter(privateMode ? accent : AppearanceTheme.secondaryText(context));
        privacy.setBackground(privateMode ? BrowseUi.rounded(context,
                ColorUtils.setAlphaComponent(accent, 46), 24) : null);
        privacy.setTooltipText(privateMode ? "Private search on" : "Skip recent searches");
    }

    static void pick(LinearLayout parent, CharSequence title, int res, boolean primary, Runnable run) {
        Context context = parent.getContext();
        TextView row = BrowseUi.text(context, "", primary ? 16 : 15, AppearanceTheme.primaryText(context));
        row.setText(title);
        row.setMaxLines(2);
        row.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(dp(context, 52));
        row.setPadding(dp(context, 18), dp(context, 10), dp(context, 18), dp(context, 10));
        if (primary) {
            row.setTypeface(Typeface.DEFAULT_BOLD);
            row.setBackgroundColor(ColorUtils.setAlphaComponent(AppearanceTheme.accent(context), 28));
        }
        mark(row, res);
        row.getCompoundDrawablesRelative()[0].setTint(AppearanceTheme.accent(context));
        row.setCompoundDrawablePadding(dp(context, 12));
        if (run != null) {
            row.setOnClickListener(v -> run.run());
            ZeroChillMotion.installPressFeedback(row);
        }
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private static int dp(Context context, int n) {
        return Math.round(n * context.getResources().getDisplayMetrics().density);
    }
}
