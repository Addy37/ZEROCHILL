package com.webapp.crazyshit;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.card.MaterialCardView;

/** Applies the 2.7 true-black OLED surface treatment across native screens. */
final class OledThemeController {
    private static final int OLED_BLACK = Color.BLACK;
    private static final int OLED_CARD = Color.rgb(9, 9, 11);
    private static final int OLED_STROKE = Color.rgb(29, 29, 33);
    private static final ColorStateList CARD_TINT = ColorStateList.valueOf(OLED_CARD);
    private static final ColorStateList STROKE_TINT = ColorStateList.valueOf(OLED_STROKE);

    private OledThemeController() {
    }

    static void applySoon(Activity activity) {
        if (activity == null || activity.isFinishing() || ownsSurface(activity)) return;
        UiFoundationCoordinator.postPasses(activity, R.id.oled_theme_passes,
                () -> apply(activity), 140L, 520L);
    }

    private static void apply(Activity activity) {
        if (activity == null || activity.isFinishing() || ownsSurface(activity)) return;
        boolean enabled = AppearanceTheme.isOled(activity);
        if (!enabled) {
            // Do not normalize light or dark themed screens back to true black.
            ZeroChillUi.applySystemBars(activity);
            return;
        }

        Window window = activity.getWindow();
        if (window != null) {
            if (window.getStatusBarColor() != OLED_BLACK) window.setStatusBarColor(OLED_BLACK);
            if (window.getNavigationBarColor() != OLED_BLACK) window.setNavigationBarColor(OLED_BLACK);
            if (Build.VERSION.SDK_INT >= 29) {
                if (window.isNavigationBarContrastEnforced()) window.setNavigationBarContrastEnforced(false);
                if (window.isStatusBarContrastEnforced()) window.setStatusBarContrastEnforced(false);
            }
        }

        View content = activity.findViewById(android.R.id.content);
        if (content != null) {
            Drawable background = content.getBackground();
            if (!(background instanceof ColorDrawable)
                    || ((ColorDrawable) background).getColor() != OLED_BLACK) {
                content.setBackgroundColor(OLED_BLACK);
            }
            android.os.Trace.beginSection("zc.resume.oled");
            try {
                normalize(content);
            } finally {
                android.os.Trace.endSection();
            }
        }
    }

    private static boolean ownsSurface(Activity activity) {
        // Transition hosts own their backdrops, and Settings applies its Compose palette on creation.
        return activity instanceof SettingsActivity
                || activity instanceof BunkrGalleryActivity
                || activity instanceof ShowsWatchActivity
                || CreatorGalleryTransition.ownsRevealWindow(activity);
    }

    private static void normalize(View view) {
        if (view == null) return;

        if (view instanceof MaterialCardView) {
            MaterialCardView card = (MaterialCardView) view;
            if (!NativeFeedAdapter.STYLE_TAG.equals(card.getTag()) && card.getTag(R.id.zerochill_surface_styled) == null) {
                if (!CARD_TINT.equals(card.getCardBackgroundColor())) {
                    card.setCardBackgroundColor(CARD_TINT);
                }
                if (card.getStrokeWidth() > 0 && !STROKE_TINT.equals(card.getStrokeColorStateList())) {
                    card.setStrokeColor(STROKE_TINT);
                }
            }
        } else if (!(view instanceof TextView) && !(view instanceof ImageView)) {
            Drawable background = view.getBackground();
            if (background instanceof ColorDrawable) {
                int color = ((ColorDrawable) background).getColor();
                if (color != OLED_BLACK && Color.alpha(color) >= 160 && isDarkNeutral(color)) {
                    view.setBackgroundColor(OLED_BLACK);
                }
            }
        }

        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            normalize(group.getChildAt(i));
        }
    }

    private static boolean isDarkNeutral(int color) {
        int r = Color.red(color);
        int g = Color.green(color);
        int b = Color.blue(color);
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        return max <= 36 && (max - min) <= 12;
    }
}
