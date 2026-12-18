package com.webapp.crazyshit;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import com.google.android.material.bottomsheet.BottomSheetDialog;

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
            return forPreference(ShitTokContentPreference.get(context));
        }
        static Tab forPreference(ContentPreference current) {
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
    private static final int INACTIVE_TEXT = 0xFFB0B3BA;
    private static final int CONTROL_WIDTH_DP = 28;
    private static final Tab[] SLOTS = {Tab.LADIES, Tab.FOLLOWING, Tab.CHAOS};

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

    /** Left-to-right order shared by the header and category gestures. */
    static Tab[] primaryOrder(Context context) {
        return new Tab[]{lastExplore(context), Tab.FOLLOWING, Tab.CHAOS};
    }

    private final HorizontalScrollView scroller;
    private final LinearLayout tabs;
    // LADIES is the visual Explore slot, not a replacement for any content category.
    private final EnumMap<Tab, TextView> labels = new EnumMap<>(Tab.class);
    private final EnumMap<Tab, View> cells = new EnumMap<>(Tab.class);
    private final Paint underline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Tab dragFrom, dragTo;
    private boolean transitionDriven;
    private ImageView outgoingAction, incomingAction;
    private boolean actionProgressEnabled;

    void driveTransitions(Runnable selection) {
        transitionDriven = true;
        setOnSelectionChanged(selection);
    }
    private float dragProgress;
    private final ImageView followingRefresh, mixControl, exploreControl, search, more;
    private BottomSheetDialog exploreMenu, mixMenu;
    private ValueAnimator controlReveal;
    private Runnable selectionChanged;
    private Tab displayed;
    private int displayedAccent = Integer.MIN_VALUE;

    ShitTokCategoryStrip(Context context) {
        super(context);
        setTag("shittok_category_strip");
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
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
                new int[]{0xB8000000, 0x76000000, 0x00000000});
        setBackground(fade);

        scroller = new HorizontalScrollView(context);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setOverScrollMode(OVER_SCROLL_NEVER);
        scroller.setFillViewport(true);
        scroller.setClipChildren(true);
        scroller.setClipToPadding(true);
        tabs = new LinearLayout(context) {
            @Override protected void dispatchDraw(Canvas canvas) {
                super.dispatchDraw(canvas);
                if (displayed == null) return;
                canvas.save();
                float center = labelCenter(dragFrom == null ? displayed : dragFrom);
                if (dragTo != null) center += (labelCenter(dragTo) - center) * dragProgress;
                // Widen briefly between labels. No layout or preference reads during a drag.
                float stretch = dragTo == null ? 0 : 4 * dragProgress * (1 - dragProgress);
                float halfWidth = dp(12) + dp(6) * stretch;
                int bottom = Math.min(getHeight() - dp(3), labelBaseline(displayed) + dp(7));
                canvas.drawRoundRect(center - halfWidth - dp(3), bottom - dp(4.5f),
                        center + halfWidth + dp(3), bottom + dp(2), dp(4), dp(4), halo);
                canvas.drawRoundRect(center - halfWidth, bottom - dp(2.5f), center + halfWidth,
                        bottom, dp(2), dp(2), underline);
                canvas.restore();
            }
        };
        tabs.setGravity(Gravity.CENTER);
        tabs.setOrientation(HORIZONTAL);
        tabs.setClipChildren(true);
        tabs.setClipToPadding(true);
        scroller.addView(tabs, new HorizontalScrollView.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        // Weighted viewport ends before the fixed actions even on narrow screens.
        addView(scroller, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        exploreControl = action(context, R.drawable.ic_shittok_mix_chevron,
                "Choose OnlyFap category", "shittok_explore_options");
        exploreControl.setOnClickListener(v -> showExploreMenu());
        followingRefresh = action(context, R.drawable.ic_shittok_refresh,
                "Refresh Following", "shittok_following_refresh");
        mixControl = action(context, R.drawable.ic_shittok_mix_chevron,
                "Your Mix", "shittok_your_mix");
        mixControl.setOnClickListener(v -> showMixMenu());

        addTab(Tab.LADIES, "OnlyFap", "explore", exploreControl);
        addTab(Tab.FOLLOWING, "Following", "following", followingRefresh);
        addTab(Tab.CHAOS, "Chaos", "chaos", mixControl);

        search = action(context, R.drawable.ic_nav_search, "Search ShitTok", "shittok_overlay_search");
        more = action(context, R.drawable.ic_more_overflow, "More options", "shittok_overlay_more");
        search.setPadding(dp(10), dp(10), dp(10), dp(10));
        more.setPadding(dp(10), dp(10), dp(10), dp(10));
        addView(search, new LinearLayout.LayoutParams(dp(44), dp(48)));
        addView(more, new LinearLayout.LayoutParams(dp(44), dp(48)));
        refresh(false);
    }

    private void addTab(Tab slot, String label, String tag, ImageView control) {
        Context context = getContext();
        LinearLayout cell = new LinearLayout(context);
        cell.setOrientation(VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setMinimumWidth(dp(48));
        cell.setTag("shittok_category_cell_" + tag);
        cell.setClickable(true);
        cell.setFocusable(true);

        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new ShitTokOverlayTextView(context);
        title.setTag("shittok_category_" + tag);
        title.setText(label);
        title.setTextSize(FONT_SP);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        AppearanceFont.body(title);
        title.setShadowLayer(dp(1), 0f, dp(1), 0x80000000);
        title.setSingleLine(true);
        title.setGravity(Gravity.CENTER);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(title, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        // Explicit WRAP_CONTENT row avoids nested MATCH_PARENT measurement of the icon.
        row.addView(control, new LinearLayout.LayoutParams(dp(CONTROL_WIDTH_DP), LayoutParams.MATCH_PARENT));
        cell.addView(row, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        labels.put(slot, title);
        cells.put(slot, cell);
        ZeroChillMotion.installPressFeedback(cell);
        cell.setOnClickListener(v -> {
            if (slot == Tab.LADIES) {
                if (Tab.selected(context).isExplore()) showExploreMenu();
                else selectTab(lastExplore(context));
            } else selectTab(slot);
        });
        tabs.addView(cell, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
    }

    void selectExplore(Tab tab) {
        if (tab != null && tab.isExplore()) selectTab(tab);
    }

    void selectTab(Tab tab) {
        if (Tab.select(getContext(), tab)) {
            refresh(true);
            if (selectionChanged != null) selectionChanged.run();
        }
    }

    private void showExploreMenu() {
        if (!isAttachedToWindow() || !Tab.selected(getContext()).isExplore()) return;
        if (exploreMenu != null) exploreMenu.dismiss();
        BottomSheetDialog menu = ShitTokMixSheet.categorySheet(
                getContext(), EXPLORE_OPTIONS, lastExplore(getContext()), this::selectExplore);
        exploreMenu = menu;
        menu.setOnShowListener(dialog -> rotateChevron(exploreControl, true));
        menu.setOnDismissListener(dialog -> {
            if (exploreMenu == menu) {
                exploreMenu = null;
                rotateChevron(exploreControl, false);
            }
        });
        menu.show();
    }

    private void showMixMenu() {
        if (!isAttachedToWindow() || Tab.selected(getContext()) != Tab.CHAOS) return;
        if (mixMenu != null) mixMenu.dismiss();
        BottomSheetDialog menu = ShitTokMixSheet.mixSheet(getContext());
        mixMenu = menu;
        menu.setOnShowListener(dialog -> rotateChevron(mixControl, true));
        menu.setOnDismissListener(dialog -> {
            if (mixMenu == menu) {
                mixMenu = null;
                rotateChevron(mixControl, false);
            }
        });
        menu.show();
    }

    private void rotateChevron(ImageView icon, boolean opened) {
        icon.animate().cancel();
        float target = opened ? 180f : 0f;
        if (isAttachedToWindow() && ZeroChillMotion.animationsEnabled(getContext()))
            icon.animate().rotation(target).setDuration(150).start();
        else icon.setRotation(target);
    }

    @Override protected void onDetachedFromWindow() {
        if (exploreMenu != null) exploreMenu.dismiss();
        if (mixMenu != null) mixMenu.dismiss();
        exploreControl.animate().cancel();
        mixControl.animate().cancel();
        followingRefresh.animate().cancel();
        exploreControl.setRotation(0f);
        mixControl.setRotation(0f);
        followingRefresh.setRotation(0f);
        cancelControlReveal();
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
        followingRefresh.setOnClickListener(listener == null ? null : v -> {
            if (Tab.selected(getContext()) != Tab.FOLLOWING) return;
            followingRefresh.animate().cancel();
            followingRefresh.setRotation(0f);
            if (isAttachedToWindow() && ZeroChillMotion.animationsEnabled(getContext()))
                followingRefresh.animate().rotation(360f).setDuration(300).start();
            listener.onClick(v);
        });
        // setOnClickListener can re-enable clickability on an invisible view.
        followingRefresh.setClickable(listener != null && followingRefresh.getVisibility() == View.VISIBLE);
    }
    void setOnSelectionChanged(Runnable listener) { selectionChanged = listener; }

    private static Tab slot(Tab tab) { return tab.isExplore() ? Tab.LADIES : tab; }

    private float labelCenter(Tab tab) {
        TextView label = labels.get(slot(tab));
        View row = (View) label.getParent();
        return cells.get(slot(tab)).getLeft() + row.getLeft() + label.getLeft() + label.getWidth() * .5f;
    }

    private int labelBaseline(Tab tab) {
        TextView label = labels.get(slot(tab));
        View row = (View) label.getParent();
        return cells.get(slot(tab)).getTop() + row.getTop() + label.getTop() + label.getBaseline();
    }

    // Color-only interpolation: no layout or preference writes while the finger moves.
    private void updateLabelColors() {
        for (int i = 0; i < SLOTS.length; i++) {
            Tab option = SLOTS[i];
            float emphasis = option == slot(displayed) ? 1f : 0f;
            if (dragFrom != null && dragTo != null) {
                emphasis = option == slot(dragFrom) ? 1f - dragProgress
                        : option == slot(dragTo) ? dragProgress : 0f;
            }
            int color = androidx.core.graphics.ColorUtils.blendARGB(
                    INACTIVE_TEXT, Color.WHITE, Math.max(0f, Math.min(1f, emphasis)));
            TextView label = labels.get(option);
            if (label.getCurrentTextColor() != color) label.setTextColor(color);
        }
    }

    void setCategoryDrag(Tab from, Tab to, float progress) {
        setCategoryDrag(from, to, progress, false);
    }

    void setCategoryDrag(Tab from, Tab to, float progress, boolean revealAction) {
        if (dragFrom != from || dragTo != to || actionProgressEnabled != revealAction) {
            actionProgressEnabled = revealAction;
            if (outgoingAction != null || incomingAction != null) {
                cancelControlReveal();
                outgoingAction = incomingAction = null;
                if (displayed != null) {
                    updateControlVisibility(displayed, false);
                    android.content.res.ColorStateList muted = android.content.res.ColorStateList.valueOf(INACTIVE_TEXT);
                    if (displayed != Tab.CHAOS) mixControl.setImageTintList(muted);
                    if (!displayed.isExplore()) exploreControl.setImageTintList(muted);
                }
            }
            if (revealAction && from != null && to != null && slot(from) != slot(to)) {
                if (ZeroChillMotion.animationsEnabled(getContext())) {
                    outgoingAction = control(from);
                    incomingAction = control(to);
                    incomingAction.setImageTintList(android.content.res.ColorStateList.valueOf(displayedAccent));
                    outgoingAction.setImageTintList(android.content.res.ColorStateList.valueOf(displayedAccent));
                    ImageView selected = control(displayed);
                    // The arriving action participates in drawing only until selection commits.
                    ImageView inactive = selected == incomingAction ? outgoingAction : incomingAction;
                    inactive.setEnabled(false);
                    inactive.setClickable(false);
                    inactive.setFocusable(false);
                    inactive.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                }
            }
        }
        dragFrom = from;
        dragTo = to;
        dragProgress = progress;
        if (to != null && tabs.getWidth() > scroller.getWidth()) {
            int start = scrollTarget(from);
            scroller.scrollTo(Math.round(start + (scrollTarget(to) - start) * progress), 0);
        } else if (to == null) {
            revealSelected(false);
        }
        if (outgoingAction != null && incomingAction != null) {
            float controlProgress = Math.max(0f, (progress - .4f) / .6f);
            outgoingAction.setAlpha(1f - progress);
            outgoingAction.setVisibility(progress < 1f ? View.VISIBLE : View.INVISIBLE);
            incomingAction.setAlpha(controlProgress);
            incomingAction.setTranslationY(dp(3) * (1f - controlProgress));
            incomingAction.setVisibility(controlProgress > 0f ? View.VISIBLE : View.INVISIBLE);
        }
        updateLabelColors();
        tabs.invalidate();
    }

    private ImageView control(Tab tab) {
        return tab == Tab.CHAOS ? mixControl : tab == Tab.FOLLOWING ? followingRefresh : exploreControl;
    }

    private void cancelControlReveal() {
        if (controlReveal != null) {
            controlReveal.cancel();
            controlReveal = null;
        }
        for (ImageView control : new ImageView[]{exploreControl, followingRefresh, mixControl}) {
            control.setAlpha(1f);
            control.setTranslationY(0f);
        }
    }

    private void updateControlVisibility(Tab current, boolean reveal) {
        cancelControlReveal();
        ImageView active = current == Tab.CHAOS ? mixControl
                : current == Tab.FOLLOWING ? followingRefresh : exploreControl;
        for (ImageView control : new ImageView[]{exploreControl, followingRefresh, mixControl}) {
            boolean selected = control == active;
            // INVISIBLE retains the exact label/underline layout; no off-tab hit target.
            control.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
            control.setEnabled(selected);
            control.setClickable(selected && control.hasOnClickListeners());
            control.setFocusable(selected);
            control.setImportantForAccessibility(selected ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        updateControlAccessibility(Tab.LADIES, exploreControl, "Choose OnlyFap category", current.isExplore());
        updateControlAccessibility(Tab.FOLLOWING, followingRefresh, "Refresh Following", current == Tab.FOLLOWING);
        updateControlAccessibility(Tab.CHAOS, mixControl, "Your Mix", current == Tab.CHAOS);
        if (!reveal || !isAttachedToWindow() || !isShown()
                || !ZeroChillMotion.animationsEnabled(getContext())) return;
        // Independent alpha/translation animator: does not contend with press scale,
        // menu-chevron rotation or the refresh spin.
        active.setAlpha(0f);
        active.setTranslationY(dp(3));
        controlReveal = ValueAnimator.ofFloat(0f, 1f);
        controlReveal.setDuration(160);
        controlReveal.setInterpolator(new android.view.animation.DecelerateInterpolator());
        controlReveal.addUpdateListener(animation -> {
            float progress = (Float) animation.getAnimatedValue();
            active.setAlpha(progress);
            active.setTranslationY(dp(3) * (1f - progress));
        });
        controlReveal.start();
    }

    private void updateControlAccessibility(Tab tab, ImageView control, String description, boolean selected) {
        ViewCompat.replaceAccessibilityAction(cells.get(tab),
                androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                selected ? description : null,
                selected ? (view, args) -> control.performClick() : null);
    }

    void refresh(boolean animate) {
        Tab current = Tab.selected(getContext());
        int accent = AppearanceTheme.accent(getContext());
        if (displayed == current && displayedAccent == accent) return;
        boolean slotChanged = displayed != null && slot(displayed) != slot(current);
        boolean initial = displayed == null;
        displayed = current;
        displayedAccent = accent;
        underline.setColor(accent);
        halo.setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 42));
        tabs.invalidate();
        rememberExplore(getContext(), current);
        android.content.res.ColorStateList tint = android.content.res.ColorStateList.valueOf(accent);
        android.content.res.ColorStateList muted = android.content.res.ColorStateList.valueOf(INACTIVE_TEXT);
        mixControl.setImageTintList(current == Tab.CHAOS ? tint : muted);
        exploreControl.setImageTintList(current.isExplore() ? tint : muted);
        followingRefresh.setImageTintList(tint);
        if (initial || slotChanged) updateControlVisibility(current, slotChanged && !transitionDriven);
        for (Tab option : SLOTS) {
            boolean selected = option == slot(current);
            TextView title = labels.get(option);
            // Keep the same measured width across selections and gesture frames.
            title.getPaint().setFakeBoldText(selected);
            title.invalidate();
            title.setSelected(selected);
            View cell = cells.get(option);
            cell.setSelected(selected);
            String description = option == Tab.LADIES
                    ? "OnlyFap: " + lastExplore(getContext()).label : option.label;
            cell.setContentDescription("ShitTok feed: " + description + (selected ? ", selected" : ""));
        }
        updateLabelColors();
        post(() -> {
            if (displayed != current || dragTo != null || !isAttachedToWindow()) return;
            revealSelected(animate);
        });
    }

    private void revealSelected(boolean animate) {
        if (displayed == null || scroller.getWidth() <= 0) return;
        int target = scrollTarget(displayed);
        if (animate && ZeroChillMotion.animationsEnabled(getContext())) scroller.smoothScrollTo(target, 0);
        else scroller.scrollTo(target, 0);
    }

    private int scrollTarget(Tab tab) {
        View cell = cells.get(slot(tab));
        return Math.max(0, Math.min(tabs.getWidth() - scroller.getWidth(),
                cell.getLeft() + (cell.getWidth() - scroller.getWidth()) / 2));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        post(() -> revealSelected(false));
    }

    private int dp(int value) { return dp(getContext(), value); }
    private float dp(float value) { return value * getResources().getDisplayMetrics().density; }
    private static int dp(Context context, int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }
}
