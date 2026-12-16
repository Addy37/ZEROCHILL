package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import androidx.core.view.ViewCompat;

/** Fixed shelf identities only. Episode headlines and collection titles stay data-driven. */
enum ShowsShelfHeading {
    CONTINUE("Continue Watching", R.drawable.shelf_continue),
    WEEK("This Week", R.drawable.show_weekly_wide),
    CRAZY_SHOWS("CrazyShit Shows", R.drawable.shelf_crazyshit_shows),
    EFUKT("EFukt Series", R.drawable.shelf_efukt),
    CRAZY_CATEGORIES("CrazyShit Categories", R.drawable.shelf_crazyshit_categories),
    KAOTIC("Kaotic Categories", R.drawable.shelf_kaotic),
    BADDIEHUB("BaddieHub Categories", R.drawable.shelf_baddiehub),
    XMEGA("XMegaDrive", R.drawable.shelf_xmegadrive);

    final String title;
    final int artwork;

    ShowsShelfHeading(String title, int artwork) {
        this.title = title;
        this.artwork = artwork;
    }

    ShowsWordmark.Label create(Context context) {
        ShowsWordmark.Label label = new ShowsWordmark.Label(context);
        label.setText(title);
        label.setTextColor(AppearanceTheme.primaryText(context));
        label.setTypeface(null, Typeface.BOLD);
        label.setTextSize(19f);
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setPadding(0, 0, 0, 0);
        ViewCompat.setAccessibilityHeading(label, true);
        // Reserve the same space before and after decoding. At large accessibility
        // sizes use the system-scaled, wrapping text instead of shrinking the ink.
        label.setMinHeight(Math.round(label.getTextSize() * 34f / 19f));
        if (context.getResources().getConfiguration().fontScale <= 1.3f) {
            label.designHeading(artwork);
        }
        return label;
    }
}
