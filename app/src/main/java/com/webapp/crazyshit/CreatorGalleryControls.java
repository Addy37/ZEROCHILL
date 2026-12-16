package com.webapp.crazyshit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import com.google.android.material.tabs.TabLayout;

/** Fixed below the collapsing profile. The pager still owns selection and swipe progress. */
final class CreatorGalleryControls extends LinearLayout {
    private static final String[] LABELS = {"All", "Pictures", "Videos"};
    final TabLayout tabs;
    private final ImageView density;

    CreatorGalleryControls(Context context, OnClickListener chooseLayout) {
        super(context);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(10), dp(3), dp(10), dp(7));
        int accent = AppearanceTheme.accent(context);
        int surface = ColorUtils.blendARGB(0xff101015, accent, .045f);
        int edge = ColorUtils.setAlphaComponent(Color.WHITE, Math.round(40 * AppearanceTheme.glassEdge(context)));
        int height = Math.max(dp(48), Math.round(32 * getResources().getDisplayMetrics().scaledDensity) + dp(8));

        tabs = new TabLayout(context);
        tabs.setTabMode(TabLayout.MODE_FIXED);
        tabs.setTabGravity(TabLayout.GRAVITY_FILL);
        tabs.setTabRippleColor(ColorStateList.valueOf(ColorUtils.setAlphaComponent(accent, 40)));
        tabs.setBackground(plate(surface, edge, 24));
        tabs.setClipToOutline(true);
        GradientDrawable selected = plate(ColorUtils.blendARGB(surface, accent, .30f),
                ColorUtils.setAlphaComponent(accent, 154), 22);
        tabs.setSelectedTabIndicatorColor(Color.TRANSPARENT);
        tabs.setSelectedTabIndicator(new InsetDrawable(selected, dp(3)));
        tabs.setSelectedTabIndicatorGravity(TabLayout.INDICATOR_GRAVITY_STRETCH);
        tabs.setTabIndicatorFullWidth(true);
        addView(tabs, new LayoutParams(0, height, 1f));

        density = new ImageView(context);
        density.setImageResource(R.drawable.ic_more_view_style);
        density.setColorFilter(Color.WHITE);
        density.setPadding(dp(14), dp(14), dp(14), dp(14));
        density.setBackground(plate(surface, edge, 24));
        density.setFocusable(true);
        density.setOnClickListener(chooseLayout);
        ZeroChillMotion.installPressFeedback(density);
        LayoutParams button = new LayoutParams(dp(48), dp(48));
        button.setMarginStart(dp(7));
        addView(density, button);
    }

    private GradientDrawable plate(int color, int edge, int radius) {
        GradientDrawable plate = BrowseUi.rounded(getContext(), color, radius);
        plate.setStroke(Math.max(1, dp(1)), edge);
        return plate;
    }

    void describeLayout(int columns, boolean masonry) {
        density.setContentDescription("Gallery layout, " + layoutName(columns, masonry));
    }

    static String layoutName(int columns, boolean masonry) {
        if (columns == 2) return masonry ? "Masonry · 2 columns" : "Immersive · 2 columns";
        return "Grid · " + columns + " columns";
    }

    void bind(TabLayout.Tab tab, int position, int count) {
        String label = LABELS[position];
        TextView number = (TextView) tab.getTag();
        if (number == null) {
            LinearLayout stack = new LinearLayout(getContext());
            stack.setOrientation(VERTICAL);
            stack.setGravity(Gravity.CENTER);
            stack.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            TextView title = line(13, Color.WHITE, 0xffcac7d2);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            title.setText(label);
            stack.addView(title, new LayoutParams(-1, -2));
            number = line(11, ColorUtils.blendARGB(AppearanceTheme.accent(getContext()), Color.WHITE, .65f),
                    0xffaaa6b4);
            number.setFontFeatureSettings("tnum");
            stack.addView(number, new LayoutParams(-1, -2));
            tab.view.setPadding(0, 0, 0, 0);
            tab.setCustomView(stack);
            tab.setTag(number);
        }
        // Negative while loading. Zero is meaningful once we have a batch.
        String total = count < 0 ? "" : Integer.toString(count);
        if (!total.contentEquals(number.getText())) number.setText(total);
        number.setVisibility(count < 0 ? GONE : VISIBLE);
        tab.setContentDescription(count < 0 ? label : label + ", " + total + " loaded");
    }

    private TextView line(int sp, int selected, int idle) {
        TextView text = new TextView(getContext());
        text.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_selected}, {}},
                new int[]{selected, idle}));
        text.setGravity(Gravity.CENTER);
        text.setIncludeFontPadding(false);
        text.setMaxLines(1);
        text.setTextSize(sp);
        text.setAutoSizeTextTypeUniformWithConfiguration(10, sp, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        return text;
    }

    private int dp(int value) { return BrowseUi.dp(getContext(), value); }
}
