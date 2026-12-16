package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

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
