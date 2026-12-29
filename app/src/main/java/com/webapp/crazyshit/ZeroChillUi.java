package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.Window;
import android.widget.ProgressBar;
import android.widget.Button;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.android.material.card.MaterialCardView;

/** Lightweight, resource-backed styling shared by the ZeroChill application shell. */
final class ZeroChillUi {
    private ZeroChillUi() {
    }

    static int color(Context context, int resource) {
        Integer overridden = AppearanceTheme.colorOverride(context, resource);
        return overridden != null ? overridden : ContextCompat.getColor(context, resource);
    }

    static int dimension(Context context, int resource) {
        return context.getResources().getDimensionPixelSize(resource);
    }

    static int background(Context context) {
        return AppearanceTheme.background(context);
    }

    static void applySystemBars(Activity activity) {
        Window window = activity.getWindow();
        int background = background(activity);
        window.setStatusBarColor(background);
        window.setNavigationBarColor(background);
        if (Build.VERSION.SDK_INT >= 29) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
        View decor = window.getDecorView();
        int flags = decor.getSystemUiVisibility()
                & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        if (AppearanceTheme.isLight(activity)) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(flags);
    }

    /** Native drawables follow the global theme. Original OLED paint stays unchanged. */
    private static boolean originalAppearance(Context context) {
        return AppearanceTheme.isOled(context)
                && AppearanceTheme.accent(context) == AppearanceTheme.Accent.CYAN.color
                && AppearanceTheme.menuTint(context) == 0.5f;
    }

    private static Drawable themedSurface(Context context, int resource, int radiusDp, boolean sheet) {
        if (originalAppearance(context)) return ContextCompat.getDrawable(context, resource);
        int fill = sheet ? AppearanceTheme.floating(context) : AppearanceTheme.surface(context);
        int opacity = sheet ? Math.round(155 + AppearanceTheme.menuTint(context) * 85) : 245;
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.argb(opacity, Color.red(fill), Color.green(fill), Color.blue(fill)));
        shape.setCornerRadius(context.getResources().getDisplayMetrics().density * radiusDp);
        shape.setStroke(Math.max(1, Math.round(context.getResources().getDisplayMetrics().density)),
                AppearanceTheme.outline(context));
        return shape;
    }

    static Drawable glass(Context context) {
        return themedSurface(context, R.drawable.zc_glass_surface, 17, false);
    }

    static Drawable navigationGlass(Context context) {
        return themedSurface(context, R.drawable.zc_glass_navigation, 28, true);
    }

    static Drawable sourceRailGlass(Context context) {
        return themedSurface(context, R.drawable.zc_glass_source_rail, 16, true);
    }

    static Drawable sheetGlass(Context context) {
        return themedSurface(context, R.drawable.zc_glass_sheet, 19, true);
    }

    static Drawable panelGlass(Context context) {
        return themedSurface(context, R.drawable.zc_glass_panel, 22, false);
    }

    static GradientDrawable rounded(Context context, int fillColor, int strokeColor, int radiusResource) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fillColor);
        drawable.setCornerRadius(context.getResources().getDimension(radiusResource));
        if (strokeColor != Color.TRANSPARENT) {
            drawable.setStroke(dimension(context, R.dimen.zc_stroke), strokeColor);
        }
        return drawable;
    }

    static void styleTopBar(View bar) {
        if (bar == null) return;
        Context context = bar.getContext();
        bar.setBackgroundColor(background(context));
        bar.setElevation(0f);
    }

    static void styleTitle(TextView view) {
        if (view == null) return;
        ZeroChillTypography.apply(view, ZeroChillTypography.Role.TITLE);
    }

    static SpannableString sectionTitle(Context context, String title, int accentStart, int accentEnd) {
        SpannableString styled = new SpannableString(title == null ? "" : title);
        int length = styled.length();
        if (length == 0) return styled;
        styled.setSpan(new ForegroundColorSpan(color(context, R.color.zc_text_primary)),
                0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        // The accent is decorative. A shortened or replaced label can have a different
        // UTF-16 length from the original wordmark, even during a tab switch.
        int start = Math.max(0, accentStart);
        int end = Math.min(length, accentEnd);
        if (start != accentStart || end != accentEnd || start >= end) {
            ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.NAVIGATION,
                    ZeroChillDiagnostics.Event.STALE_ACTION);
        }
        if (start < end && Character.isLowSurrogate(styled.charAt(start))) start++;
        if (start < end && Character.isHighSurrogate(styled.charAt(end - 1))) end--;
        if (start < end) {
            styled.setSpan(new ForegroundColorSpan(color(context, R.color.zc_cyan)),
                    start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return styled;
    }

    static void styleSecondary(TextView view) {
        if (view == null) return;
        view.setTextColor(color(view.getContext(), R.color.zc_text_secondary));
    }

    static void styleEmpty(TextView view) {
        if (view == null) return;
        Context context = view.getContext();
        styleSecondary(view);
        view.setTextSize(15f);
        view.setLineSpacing(0f, 1.12f);
        view.setGravity(android.view.Gravity.CENTER);
        int padding = dimension(context, R.dimen.zc_space_xl);
        view.setPadding(padding, padding, padding, padding);
    }

    static void styleProgress(ProgressBar progress) {
        if (progress == null) return;
        Context context = progress.getContext();
        ColorStateList accent = ColorStateList.valueOf(AppearanceTheme.accent(context));
        progress.setIndeterminateTintList(accent);
        progress.setProgressTintList(accent);
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(AppearanceTheme.raised(context)));
    }

    static void styleActionButton(Button button, boolean primary) {
        if (button == null) return;
        button.setAllCaps(false);
        button.setBackgroundTintList(null);
        styleAction(button, primary);
    }

    static Drawable actionSurface(Context context, boolean primary) {
        Drawable fill = rounded(context, primary ? AppearanceTheme.accent(context) : AppearanceTheme.raised(context),
                Color.TRANSPARENT, R.dimen.zc_radius_small);
        return ripple(context, fill, R.dimen.zc_radius_small);
    }

    static Drawable ripple(Context context, Drawable fill, int radius) {
        Drawable mask = rounded(context, Color.WHITE, Color.TRANSPARENT, radius);
        return new RippleDrawable(ColorStateList.valueOf(color(context, R.color.zc_ripple)), fill, mask);
    }

    static void styleQuietAction(TextView action) {
        Context context = action.getContext();
        ZeroChillTypography.apply(action, ZeroChillTypography.Role.BODY);
        action.setTextColor(new ColorStateList(new int[][] {{-android.R.attr.state_enabled}, {}},
                new int[] {AppearanceTheme.mutedText(context), AppearanceTheme.accent(context)}));
        action.setGravity(android.view.Gravity.CENTER);
        int padding = dimension(context, R.dimen.zc_space_sm);
        action.setPadding(padding, padding, padding, padding);
        styleIconTarget(action);
    }

    static void styleIconTarget(View view) {
        Context context = view.getContext();
        int target = dimension(context, R.dimen.zc_touch_target);
        view.setMinimumWidth(target);
        view.setMinimumHeight(target);
        view.setBackground(ripple(context, null, R.dimen.zc_radius_small));
        view.setFocusable(true);
        ZeroChillMotion.installPressFeedback(view);
    }

    static void tap(View view) {
        if (view != null && AppearanceComposeScreen.INSTANCE.hapticsEnabled(view.getContext())) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }
    }

    static void styleFilterChip(TextView chip, boolean selected) {
        Context context = chip.getContext();
        ZeroChillTypography.apply(chip, ZeroChillTypography.Role.SUPPORT);
        chip.setTextColor(selected ? AppearanceTheme.onAccent(context) : AppearanceTheme.secondaryText(context));
        int fill = selected ? AppearanceTheme.accent(context) : AppearanceTheme.surface(context);
        chip.setBackground(ripple(context, rounded(context, fill, Color.TRANSPARENT, R.dimen.zc_radius_pill),
                R.dimen.zc_radius_pill));
        int padding = dimension(context, R.dimen.zc_space_md);
        chip.setPadding(padding, 0, padding, 0);
        chip.setGravity(android.view.Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setMinHeight(dimension(context, R.dimen.zc_touch_target));
        chip.setMinWidth(dimension(context, R.dimen.zc_touch_target));
        chip.setSelected(selected);
        chip.setFocusable(true);
        ZeroChillMotion.installPressFeedback(chip);
    }

    static void styleAction(TextView action, boolean primary) {
        ZeroChillTypography.apply(action, ZeroChillTypography.Role.BODY);
        action.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        AppearanceFont.body(action);
        action.setTextColor(new ColorStateList(new int[][] { new int[] {-android.R.attr.state_enabled}, new int[] {} },
                new int[] { color(action.getContext(), R.color.zc_disabled), primary ? AppearanceTheme.onAccent(action.getContext()) : AppearanceTheme.primaryText(action.getContext()) }));
        Context context = action.getContext();
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] {-android.R.attr.state_enabled},
                rounded(context, AppearanceTheme.surface(context), AppearanceTheme.outline(context), R.dimen.zc_radius_small));
        background.addState(new int[] {}, actionSurface(context, primary));
        action.setBackground(background);
        action.setMinHeight(dimension(action.getContext(), R.dimen.zc_touch_target));
        action.setMinWidth(dimension(action.getContext(), R.dimen.zc_touch_target));
        action.setGravity(android.view.Gravity.CENTER);
        ZeroChillMotion.installPressFeedback(action);
    }

    static void styleChip(TextView chip, boolean selected) {
        if (chip == null) return;
        Context context = chip.getContext();
        int fill = selected
                ? color(context, R.color.zc_cyan_container)
                : color(context, R.color.zc_surface);
        int stroke = Color.TRANSPARENT;
        chip.setTextColor(selected
                ? color(context, R.color.zc_cyan)
                : color(context, R.color.zc_text_secondary));
        chip.setBackground(rounded(context, fill, stroke, R.dimen.zc_radius_pill));
        chip.setSelected(selected);
        ZeroChillMotion.installPressFeedback(chip);
    }

    static void styleSourceRailChip(TextView chip, boolean selected) {
        if (chip == null) return;
        Context context = chip.getContext();
        chip.setTextColor(color(context, selected ? R.color.zc_cyan : R.color.zc_text_secondary));
        chip.setBackground(selected
                ? rounded(context, color(context, R.color.zc_cyan_container),
                        Color.TRANSPARENT, R.dimen.zc_radius_pill)
                : rounded(
                        context,
                        Color.TRANSPARENT,
                        Color.TRANSPARENT,
                        R.dimen.zc_radius_pill
                ));
        chip.setSelected(selected);
        ZeroChillMotion.installPressFeedback(chip);
    }

    static void styleCard(View card) {
        if (card == null) return;
        card.setBackground(glass(card.getContext()));
        card.setElevation(0f);
        card.setTag(R.id.zerochill_surface_styled, Boolean.TRUE);
        ZeroChillMotion.installPressFeedback(card);
    }

    static void styleMaterialCard(MaterialCardView card, int radiusResource) {
        if (card == null) return;
        Context context = card.getContext();
        card.setCardBackgroundColor(color(context, R.color.zc_surface_glass));
        card.setRadius(dimension(context, radiusResource));
        card.setCardElevation(0f);
        card.setTag(R.id.zerochill_surface_styled, Boolean.TRUE);
        card.setStrokeWidth(0);
        card.setStrokeColor(color(context, R.color.zc_edge));
        card.setRippleColor(ColorStateList.valueOf(color(context, R.color.zc_ripple)));
    }

    static void styleMediaCard(MaterialCardView card, int radiusResource) {
        if (card == null) return;
        styleMaterialCard(card, radiusResource);
        card.setStrokeWidth(0);
    }
}
