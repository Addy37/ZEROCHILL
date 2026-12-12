package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Keeps a media card's overflow menu outside its click-to-open surface.
 *
 * A separate topmost sibling accepts the whole 48dp options touch target, so
 * pressing it cannot accidentally invoke the card's parent click and exit
 * the Library destination.
 */
final class LibraryOverlayActionCard {
    private LibraryOverlayActionCard() { }

    static TextView overflow(Context context, String description) {
        TextView options = new TextView(context);
        SecondaryScreenChrome.setGlyph(options, R.drawable.ic_more_overflow, description, Color.WHITE);
        int inset = dp(context, 2);
        options.setPadding(inset, 0, inset, 0);
        options.setBackground(ZeroChillUi.rounded(context, 0x99000000, Color.TRANSPARENT, R.dimen.zc_radius_pill));
        return options;
    }

    static FrameLayout wrap(Context context, LinearLayout clickableContent, TextView options) {
        FrameLayout root = new FrameLayout(context);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.addView(clickableContent, new FrameLayout.LayoutParams(-1, -2));

        FrameLayout optionsTarget = new FrameLayout(context);
        optionsTarget.setTag("library-card-options");
        optionsTarget.setClickable(true);
        optionsTarget.setFocusable(true);
        optionsTarget.setContentDescription(options.getContentDescription());
        ZeroChillUi.styleIconTarget(optionsTarget);
        optionsTarget.setOnClickListener(v -> {
            ZeroChillUi.tap(v);
            options.performClick();
        });
        FrameLayout.LayoutParams hitArea = new FrameLayout.LayoutParams(
                dp(context, 48), dp(context, 48), Gravity.TOP | Gravity.END);
        hitArea.setMargins(0, dp(context, 2), dp(context, 2), 0);
        root.addView(optionsTarget, hitArea);

        options.setGravity(Gravity.CENTER);
        // Route touches and accessibility through the full 48dp target.
        options.setClickable(false);
        options.setFocusable(false);
        options.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        optionsTarget.addView(options, new FrameLayout.LayoutParams(
                dp(context, 28), dp(context, 28), Gravity.CENTER));
        return root;
    }

    private static int dp(Context context, int n) { return BrowseUi.dp(context, n); }
}
