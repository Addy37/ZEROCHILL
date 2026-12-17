package com.webapp.crazyshit;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.Menu;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.view.menu.MenuBuilder;

/** Compact anchored glass actions, with MenuItem callbacks retained for existing callers. */
@SuppressLint("RestrictedApi") // MenuBuilder is the appcompat menu model; only this helper touches it.
final class ZeroChillMenu {
    interface OnMenuItemClickListener { boolean onMenuItemClick(MenuItem item); }

    private final Context context;
    private final View anchor;
    private final MenuBuilder menu;
    private OnMenuItemClickListener listener;
    private Runnable dismissListener;
    private PopupWindow activePopup;
    void dismiss(){if(activePopup!=null)activePopup.dismiss();}

    ZeroChillMenu(Context context, View anchor) {
        this.context = context;
        this.anchor = anchor;
        menu = new MenuBuilder(context);
        menu.setCallback(new MenuBuilder.Callback() {
            @Override public boolean onMenuItemSelected(MenuBuilder source, MenuItem item) {
                return listener != null && listener.onMenuItemClick(item);
            }
            @Override public void onMenuModeChange(MenuBuilder source) { }
        });
    }

    Menu getMenu() { return menu; }
    void dispatch(MenuItem item) { menu.performItemAction(item, 0); }
    void setOnMenuItemClickListener(OnMenuItemClickListener listener) { this.listener = listener; }

    void setOnDismissListener(Runnable listener) { dismissListener = listener; }
    private void dismissed() { activePopup=null;if (dismissListener != null) dismissListener.run(); }

    void show() {
        showInternal(true, false);
    }

    /** Explicit platform-rendered variant; show() uses the shared liquid-glass presentation. */
    void showNative() {
        showInternal(false, false);
    }

    /** Bottom-dock actions grow upward without relying on a premeasured Compose height. */
    void showAbove() { showInternal(true, true); }

    private void showInternal(boolean preferCompose, boolean above) {
        if (!AnchoredMenuPopup.canShow(context, anchor) || menu.size() == 0) { dismissed(); return; }
        boolean[] notified = {false};
        Runnable notifyDismissed = () -> {
            if (!notified[0]) { notified[0] = true; dismissed(); }
        };
        if (preferCompose && ZeroChillComposeMenu.show(context, anchor, menu, this::dispatch, notifyDismissed, above, popup -> activePopup=popup)) return;
        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        int inset = dp(6);
        rows.setPadding(inset, inset, inset, inset);
        // PopupWindow is a separate window, so use a theme-aware translucent
        // fallback here. Full backdrop refraction will be integrated separately.
        int baseColor = AppearanceTheme.surface(context);
        float tint = AppearanceTheme.menuTint(context);
        int tinted = Color.argb(Math.round(86 + tint * 120),
                Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor));
        GradientDrawable sheet = new GradientDrawable();
        sheet.setColor(tinted);
        sheet.setCornerRadius(dp(18));
        sheet.setStroke(dp(1), AppearanceTheme.outline(context));
        rows.setBackground(sheet);
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.addView(rows);
        int maxHeight = AnchoredMenuPopup.maxHeight(anchor,
                Math.min(dp(352), context.getResources().getDisplayMetrics().heightPixels - dp(96)), above);
        int width = Math.min(dp(264), context.getResources().getDisplayMetrics().widthPixels - dp(32));
        PopupWindow popup = new AnchoredMenuPopup.Window(scroll, width, -2, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        View.OnAttachStateChangeListener attachment = new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { }
            @Override public void onViewDetachedFromWindow(View view) { popup.dismiss(); }
        };
        anchor.addOnAttachStateChangeListener(attachment);
        Runnable cleanup = () -> {
            anchor.removeOnAttachStateChangeListener(attachment);
            notifyDismissed.run();
        };
        popup.setOnDismissListener(cleanup::run);
        popup.setElevation(dp(12));
        if (ZeroChillMotion.animationsEnabled(context)) popup.setAnimationStyle(R.style.Animation_ZeroChill_Menu);
        activePopup=popup;
        for (int index = 0; index < menu.size(); index++) {
            MenuItem item = menu.getItem(index);
            if (!item.isVisible()) continue;
            TextView row = new TextView(context);
            row.setText(item.getTitle());
            row.setTextSize(14);
            row.setTextColor(ZeroChillUi.color(context,
                    item.isEnabled() ? R.color.zc_text_primary : R.color.zc_text_muted));
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinHeight(dp(48));
            boolean checked = item.isCheckable() && item.isChecked();
            row.setSelected(checked);
            if (checked) {
                row.setBackground(ZeroChillUi.ripple(context, ZeroChillUi.rounded(context,
                        AppearanceTheme.selectionSurface(context), Color.TRANSPARENT, R.dimen.zc_radius_small),
                        R.dimen.zc_radius_small));
            } else {
                row.setBackground(ZeroChillUi.ripple(context, null, R.dimen.zc_radius_small));
            }
            row.setPadding(dp(14), 0, dp(14), 0);
            row.setContentDescription(item.getTitle());
            row.setEnabled(item.isEnabled());
            row.setClickable(item.isEnabled());
            row.setFocusable(true);
            ZeroChillMotion.installPressFeedback(row);
            row.setOnClickListener(v -> {
                popup.dismiss();
                dispatch(item);
            });
            rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        rows.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        popup.setHeight(Math.min(maxHeight, rows.getMeasuredHeight()));
        if (!AnchoredMenuPopup.show(popup, anchor, above)) {
            popup.dismiss();
            cleanup.run();
        } else ZeroChillMotion.staggerChildren(rows, 0);
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
