package com.webapp.crazyshit;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import com.google.android.material.tabs.TabLayout;

import java.util.function.Consumer;

/** Fixed below the collapsing profile. The pager still owns selection and swipe progress. */
final class CreatorGalleryControls extends LinearLayout {
    private static final String[] LABELS = {"All", "Pictures", "Videos"};
    private static final String[] ORDERS = {"Default order", "Newest first", "Oldest first"};
    final TabLayout tabs;
    private final ImageView density, filter;

    CreatorGalleryControls(Context context, OnClickListener chooseLayout, OnClickListener chooseFilter) {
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

        filter = chooseFilter == null ? null : action(R.drawable.ic_spotlight_filter, chooseFilter, surface, edge);
        density = action(R.drawable.ic_more_view_style, chooseLayout, surface, edge);
    }

    private ImageView action(int icon, OnClickListener click, int surface, int edge) {
        ImageView view = new ImageView(getContext());
        view.setImageResource(icon);
        view.setColorFilter(Color.WHITE);
        view.setPadding(dp(14), dp(14), dp(14), dp(14));
        view.setBackground(plate(surface, edge, 24));
        view.setFocusable(true);
        view.setOnClickListener(click);
        ZeroChillMotion.installPressFeedback(view);
        LayoutParams button = new LayoutParams(dp(48), dp(48));
        button.setMarginStart(dp(7));
        addView(view, button);
        return view;
    }

    private GradientDrawable plate(int color, int edge, int radius) {
        GradientDrawable plate = BrowseUi.rounded(getContext(), color, radius);
        plate.setStroke(Math.max(1, dp(1)), edge);
        return plate;
    }

    void describeLayout(int columns, boolean masonry) {
        density.setContentDescription("Gallery layout, " + layoutName(columns, masonry));
    }

    void describeFilter(CreatorGalleryFilter state) {
        if (filter == null) return;
        filter.setSelected(state.active());
        filter.setColorFilter(state.active() ? AppearanceTheme.accent(getContext()) : Color.WHITE);
        filter.setContentDescription("Filter and sort posts" + (state.active()
                ? (state.query.isEmpty() ? ", " : ", filtered, ") + ORDERS[state.order] : ""));
    }

    void showFilter(CreatorGalleryFilter current, Consumer<CreatorGalleryFilter> apply, Runnable loadMore) {
        ZeroChillDialog.Builder dialog = new ZeroChillDialog.Builder(getContext()).bottom();
        Context context = dialog.getContext();
        ScrollView scroll = new ScrollView(context);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(VERTICAL);
        content.setPadding(dp(20), dp(14), dp(20), dp(4));
        scroll.addView(content);

        EditText field = new EditText(context);
        field.setSingleLine();
        field.setFilters(new android.text.InputFilter[]{
                new android.text.InputFilter.LengthFilter(CreatorGalleryFilter.MAX_QUERY)});
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
        field.setHint("Text, category or #tag");
        field.setContentDescription("Filter loaded posts");
        field.setTextColor(AppearanceTheme.primaryText(context));
        field.setHintTextColor(AppearanceTheme.secondaryText(context));
        field.setTextSize(16);
        field.setPadding(dp(16), 0, dp(16), 0);
        field.setBackground(BrowseUi.rounded(context, AppearanceTheme.surface(context), 24));
        field.setText(current.query);
        field.setSelection(field.length());
        field.setMinHeight(dp(48));
        content.addView(field, new LayoutParams(-1, -2));

        RadioGroup order = new RadioGroup(context);
        for (int i = 0; i < ORDERS.length; i++) {
            RadioButton option = new RadioButton(context);
            option.setId(View.generateViewId());
            option.setText(ORDERS[i]);
            option.setTextColor(AppearanceTheme.primaryText(context));
            option.setMinHeight(dp(48));
            order.addView(option, new RadioGroup.LayoutParams(-1, -2));
            if (current.order == i) order.check(option.getId());
        }
        content.addView(order);
        content.addView(BrowseUi.text(context, "Search titles, captions and tags in loaded posts. "
                + "Date sorting puts undated posts last.", 13, AppearanceTheme.secondaryText(context)));
        dialog.setTitle("Filter and sort posts");
        dialog.setView(scroll);
        dialog.setNegativeButton(android.R.string.cancel, null);
        if (current.active()) dialog.setNeutralButton("Reset", (d, which) -> apply.accept(CreatorGalleryFilter.DEFAULT));
        Runnable submit = () -> apply.accept(new CreatorGalleryFilter(field.getText().toString(),
                order.indexOfChild(order.findViewById(order.getCheckedRadioButtonId()))));
        dialog.setPositiveButton("Apply", (d, which) -> submit.run());
        AlertDialog shown = dialog.show();
        field.setOnEditorActionListener((v, action, event) -> action == EditorInfo.IME_ACTION_SEARCH
                && shown.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
        if (loadMore != null && !current.query.isEmpty()) {
            content.addView(BrowseUi.action(context, "Load more posts", "Apply filter and load more posts", v -> {
                shown.dismiss();
                submit.run();
                loadMore.run();
            }));
        }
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
