package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.EnumMap;

/**
 * Three primary video-overlay tabs; Explore maps to the existing category feeds.
 * The scroll viewport clips before the fixed search/more actions.
 */
final class ShitTokCategoryStrip extends LinearLayout {
    enum Tab {
        CHAOS("chaos", "Chaos", ContentPreference.ALL),
        FOLLOWING("following", "Following", ContentPreference.FOLLOWING),
        LADIES("ladies", "Straight", ContentPreference.WOMEN),
        GUYS("guys", "Gay", ContentPreference.MEN),
        TRANS("trans", "Trans", ContentPreference.TRANS_WOMEN),
        GROUPS("groups", "Groups", ContentPreference.GROUPS);

        final String value, label;
        final ContentPreference preference;
        Tab(String value, String label, ContentPreference preference) {
            this.value = value;
            this.label = label;
            this.preference = preference;
        }
        boolean isExplore() { return this != CHAOS && this != FOLLOWING; }
        static Tab selected(Context context) {
            ContentPreference current = ShitTokContentPreference.get(context);
            if (current == ContentPreference.FOLLOWING) return FOLLOWING;
            if (current == ContentPreference.WOMEN) return LADIES;
            if (current == ContentPreference.MEN) return GUYS;
            if (current == ContentPreference.TRANS_MEN ||
                    current == ContentPreference.TRANS_WOMEN) return TRANS;
            if (current == ContentPreference.GROUPS) return GROUPS;
            return CHAOS;
        }
        static boolean select(Context context, Tab tab) {
            if (tab == null) return false;
            // The old selector is retired: clear its stored restriction without
            // changing the separate OnlyFap preference.
            ShitTokSourceMode.set(context, ShitTokSourceMode.ALL);
            if (tab.isExplore()) rememberExplore(context, tab);
            return ShitTokContentPreference.set(context, tab.preference);
        }
    }

    private static final String EXPLORE_KEY = "shittok_last_explore_category";
    private static final Tab[] EXPLORE_OPTIONS = {Tab.LADIES, Tab.GUYS, Tab.TRANS, Tab.GROUPS};
    private static final int FONT_SP = 17;
    private static final int CONTROL_WIDTH_DP = 40;
    private static final int ROW_HEIGHT_DP = 40;

    /** Keep the original feed identities; only presentation and navigation order change. */
    static Tab lastExplore(Context context) {
        Tab current = Tab.selected(context);
        if (current.isExplore()) return current;
        String saved = ContentPreference.prefs(context).getString(EXPLORE_KEY, Tab.LADIES.value);
        for (Tab tab : EXPLORE_OPTIONS) if (tab.value.equals(saved)) return tab;
        return Tab.LADIES;
    }

    private static void rememberExplore(Context context, Tab tab) {
        if (!tab.isExplore()) return;
        android.content.SharedPreferences prefs = ContentPreference.prefs(context);
        if (!tab.value.equals(prefs.getString(EXPLORE_KEY, "")))
            prefs.edit().putString(EXPLORE_KEY, tab.value).apply();
    }

    /** Left-to-right order for the future interactive category gesture. */
    static Tab[] primaryOrder(Context context) {
        return new Tab[]{lastExplore(context), Tab.FOLLOWING, Tab.CHAOS};
    }

    private final HorizontalScrollView scroller;
    private final LinearLayout tabs;
    // LADIES is the visual Explore slot, not a replacement for any content category.
    private final EnumMap<Tab, TextView> labels = new EnumMap<>(Tab.class);
    private final EnumMap<Tab, View> indicators = new EnumMap<>(Tab.class);
    private final EnumMap<Tab, View> cells = new EnumMap<>(Tab.class);
    private final ImageView followingRefresh, mixControl, exploreControl, search, more;
    private ZeroChillMenu exploreMenu;
    private Runnable selectionChanged;
    private Tab displayed;
    private int displayedAccent = Integer.MIN_VALUE;

    ShitTokCategoryStrip(Context context) {
        super(context);
        setTag("shittok_category_strip");
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(4), 0, dp(4), 0);
        setClipChildren(true);
        setClipToPadding(true);
        setContentDescription("ShitTok content feeds");
        ShitTokSourceMode.set(context, ShitTokSourceMode.ALL);
        if (ShitTokContentPreference.get(context) == ContentPreference.TRANS_MEN)
            ShitTokContentPreference.set(context, ContentPreference.TRANS_WOMEN);
        GradientDrawable fade = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x99000000, 0x48000000, 0x00000000});
        setBackground(fade);

        scroller = new HorizontalScrollView(context);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setOverScrollMode(OVER_SCROLL_NEVER);
        scroller.setFillViewport(true);
        scroller.setClipChildren(true);
        scroller.setClipToPadding(true);
        tabs = new LinearLayout(context);
        tabs.setGravity(Gravity.CENTER);
        tabs.setOrientation(HORIZONTAL);
        tabs.setClipChildren(true);
        tabs.setClipToPadding(true);
        scroller.addView(tabs, new HorizontalScrollView.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        // Weighted viewport ends before the fixed actions even on narrow screens.
        addView(scroller, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        exploreControl = action(context, R.drawable.ic_shittok_mix_chevron,
                "Choose Explore category", "shittok_explore_options");
        exploreControl.setOnClickListener(v -> showExploreMenu(v));
        followingRefresh = action(context, R.drawable.ic_shittok_refresh,
                "Refresh Following", "shittok_following_refresh");
        mixControl = action(context, R.drawable.ic_shittok_mix_chevron,
                "Your Mix", "shittok_your_mix");
        mixControl.setOnClickListener(v -> ShitTokMixSheet.show(getContext()));

        addTab(Tab.LADIES, "Explore", "explore", exploreControl);
        addTab(Tab.FOLLOWING, "Following", "following", followingRefresh);
        addTab(Tab.CHAOS, "Chaos", "chaos", mixControl);

        search = action(context, R.drawable.ic_nav_search, "Search ShitTok", "shittok_overlay_search");
        more = action(context, R.drawable.ic_more_overflow, "More options", "shittok_overlay_more");
        search.setPadding(dp(8), dp(8), dp(8), dp(8));
        more.setPadding(dp(8), dp(8), dp(8), dp(8));
        addView(search, new LinearLayout.LayoutParams(dp(40), dp(48)));
        addView(more, new LinearLayout.LayoutParams(dp(40), dp(48)));
        refresh(false);
    }

    private void addTab(Tab slot, String label, String tag, ImageView control) {
        Context context = getContext();
        LinearLayout cell = new LinearLayout(context);
        cell.setOrientation(VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setMinimumWidth(dp(48));
        cell.setPadding(dp(3), 0, dp(3), 0);
        cell.setTag("shittok_category_cell_" + tag);
        cell.setClickable(true);
        cell.setFocusable(true);

        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(context);
        title.setTag("shittok_category_" + tag);
        title.setText(label);
        title.setTextSize(FONT_SP);
        title.setShadowLayer(dp(2), 0f, dp(1), 0xB9000000);
        title.setSingleLine(true);
        title.setGravity(Gravity.CENTER);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(title, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        // Explicit WRAP_CONTENT row avoids nested MATCH_PARENT measurement of the icon.
        row.addView(control, new LinearLayout.LayoutParams(dp(CONTROL_WIDTH_DP), LayoutParams.MATCH_PARENT));
        cell.addView(row, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(ROW_HEIGHT_DP)));

        View indicator = new View(context);
        LinearLayout.LayoutParams underline = new LinearLayout.LayoutParams(dp(28), dp(3));
        underline.topMargin = dp(1);
        cell.addView(indicator, underline);
        labels.put(slot, title);
        indicators.put(slot, indicator);
        cells.put(slot, cell);
        ZeroChillMotion.installPressFeedback(cell);
        cell.setOnClickListener(v -> {
            if (slot == Tab.LADIES) {
                if (Tab.selected(context).isExplore()) showExploreMenu(v);
                else selectTab(lastExplore(context));
            } else selectTab(slot);
        });
        tabs.addView(cell, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
    }

    void selectExplore(Tab tab) {
        if (tab != null && tab.isExplore()) selectTab(tab);
    }

    private void selectTab(Tab tab) {
        if (Tab.select(getContext(), tab)) {
            refresh(true);
            if (selectionChanged != null) selectionChanged.run();
        }
    }

    private void showExploreMenu(View anchor) {
        if (exploreMenu != null) exploreMenu.dismiss();
        ZeroChillMenu menu = new ZeroChillMenu(getContext(), anchor);
        exploreMenu = menu;
        Tab selected = lastExplore(getContext());
        for (int i = 0; i < EXPLORE_OPTIONS.length; i++) {
            Tab tab = EXPLORE_OPTIONS[i];
            menu.getMenu().add(0, i + 1, i, tab.label + (tab == selected ? "  ✓" : ""));
        }
        menu.setOnMenuItemClickListener(item -> {
            int index = item.getItemId() - 1;
            if (index < 0 || index >= EXPLORE_OPTIONS.length) return false;
            selectExplore(EXPLORE_OPTIONS[index]);
            return true;
        });
        menu.setOnDismissListener(() -> { if (exploreMenu == menu) exploreMenu = null; });
        menu.show();
    }

    @Override protected void onDetachedFromWindow() {
        if (exploreMenu != null) exploreMenu.dismiss();
        super.onDetachedFromWindow();
    }

    private static ImageView action(Context context, int icon, String description, String tag) {
        ImageView view = new ImageView(context);
        view.setImageResource(icon);
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        view.setPadding(dp(context, 6), dp(context, 6), dp(context, 6), dp(context, 6));
        view.setImageTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        view.setContentDescription(description);
        view.setTag(tag);
        view.setClickable(true);
        view.setFocusable(true);
        ZeroChillMotion.installPressFeedback(view);
        return view;
    }

    void setOnSearchClickListener(View.OnClickListener listener) { search.setOnClickListener(listener); }
    void setOnMoreClickListener(View.OnClickListener listener) { more.setOnClickListener(listener); }
    void setOnFollowingRefreshClickListener(View.OnClickListener listener) {
        followingRefresh.setOnClickListener(listener);
    }
    void setOnSelectionChanged(Runnable listener) { selectionChanged = listener; }

    private static Tab slot(Tab tab) { return tab.isExplore() ? Tab.LADIES : tab; }

    void refresh(boolean animate) {
        Tab current = Tab.selected(getContext());
        int accent = AppearanceTheme.accent(getContext());
        if (displayed == current && displayedAccent == accent) return;
        displayed = current;
        displayedAccent = accent;
        rememberExplore(getContext(), current);
        android.content.res.ColorStateList tint = android.content.res.ColorStateList.valueOf(accent);
        mixControl.setImageTintList(tint);
        exploreControl.setImageTintList(tint);
        followingRefresh.setImageTintList(tint);
        followingRefresh.setVisibility(current == Tab.FOLLOWING ? View.VISIBLE : View.GONE);
        for (Tab option : new Tab[]{Tab.LADIES, Tab.FOLLOWING, Tab.CHAOS}) {
            boolean selected = option == slot(current);
            TextView title = labels.get(option);
            title.setTextColor(selected ? Color.WHITE : 0xFFD5D8DE);
            title.setTypeface(null, selected ? android.graphics.Typeface.BOLD
                    : android.graphics.Typeface.NORMAL);
            title.setSelected(selected);
            View indicator = indicators.get(option);
            if (selected) {
                GradientDrawable line = new GradientDrawable();
                line.setColor(accent);
                line.setCornerRadius(dp(2));
                indicator.setBackground(line);
            }
            indicator.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
            View cell = cells.get(option);
            cell.setSelected(selected);
            String description = option == Tab.LADIES
                    ? "Explore: " + lastExplore(getContext()).label : option.label;
            cell.setContentDescription("ShitTok feed: " + description + (selected ? ", selected" : ""));
        }
        post(() -> {
            if (displayed != current || !isAttachedToWindow()) return;
            revealSelected(animate);
        });
    }

    private void revealSelected(boolean animate) {
        if (displayed == null || scroller.getWidth() <= 0) return;
        View cell = cells.get(slot(displayed));
        int target = Math.max(0, cell.getLeft() - (scroller.getWidth() - cell.getWidth()) / 2);
        if (animate && ZeroChillMotion.animationsEnabled(getContext())) scroller.smoothScrollTo(target, 0);
        else scroller.scrollTo(target, 0);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        post(() -> revealSelected(false));
    }

    private int dp(int value) { return dp(getContext(), value); }
    private static int dp(Context context, int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }
}
