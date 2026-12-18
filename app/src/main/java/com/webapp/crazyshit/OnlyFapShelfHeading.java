package com.webapp.crazyshit;

import android.content.Context;
import android.view.Gravity;
import android.widget.TextView;
import androidx.core.view.ViewCompat;

/** Keep the real shelf title available to accessibility and while the artwork decodes. */
final class OnlyFapShelfHeading {
    private OnlyFapShelfHeading() {}

    static TextView create(Context context, String title) {
        ShowsWordmark.Label label = new ShowsWordmark.Label(context);
        ZeroChillTypography.apply(label, ZeroChillTypography.Role.SECTION);
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setPadding(0, 0, 0, 0);
        label.setMinHeight(Math.round(label.getTextSize() * 34f / ZeroChillTypography.Role.SECTION.size));
        ViewCompat.setAccessibilityHeading(label, true);
        bind(label, title);
        return label;
    }

    static void bind(TextView label, String title) {
        bind(label, title, AppearanceTheme.interfaceStyle(label.getContext()));
    }

    static void bind(TextView label, String title, InterfaceStyle style) {
        boolean themed = AppearanceTheme.brandedTitles(label.getContext());
        if (themed) style = InterfaceStyle.ZEROCHILL;
        label.setText(title);
        // A mode change reuses the same view. Clear its old art even for unknown headings
        // and when the system text size calls for a wrapping native label.
        if (label instanceof ShowsWordmark.Label) {
            ((ShowsWordmark.Label) label).themeTitle(themed);
            boolean largeText = label.getResources().getConfiguration().fontScale > 1.3f;
            ((ShowsWordmark.Label) label).designHeading(
                    largeText || style != InterfaceStyle.ZEROCHILL ? 0 : artwork(title));
        }
        if (style == InterfaceStyle.MATERIAL_3) {
            label.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            AppearanceFont.heading(label);
            label.setTextSize(22f);
            label.setTextColor(0xffe6eaf3);
            label.setMinHeight(0);
        } else if (style == InterfaceStyle.CLASSIC) {
            ZeroChillTypography.apply(label, ZeroChillTypography.Role.SECTION);
            label.setTextColor(AppearanceTheme.primaryText(label.getContext()));
            label.setMinHeight(0);
        } else {
            ZeroChillTypography.apply(label, ZeroChillTypography.Role.SECTION);
            if (themed) label.setTextColor(ShowsWordmark.titleInk(AppearanceTheme.accent(label.getContext())));
            label.setMinHeight(Math.round(label.getTextSize() * 34f / ZeroChillTypography.Role.SECTION.size));
        }
    }

    static int artwork(String title) {
        switch (title) {
            case "Favorite Creators": return R.drawable.onlyfap_shelf_favorite_creators;
            case "Recently Viewed": return R.drawable.onlyfap_shelf_recently_viewed;
            case "Discover": return R.drawable.onlyfap_shelf_discover;
            case "New Creators": return R.drawable.onlyfap_shelf_new_creators;
            case "Hot": return R.drawable.onlyfap_shelf_hot;
            case "Popular": return R.drawable.onlyfap_shelf_popular;
            case "Patreon": return R.drawable.onlyfap_shelf_patreon;
            case "Fanbox": return R.drawable.onlyfap_shelf_fanbox;
            case "Explore": return R.drawable.onlyfap_shelf_explore;
            case "Featured Women": return R.drawable.onlyfap_shelf_featured_women;
            case "Featured Men": return R.drawable.onlyfap_shelf_featured_men;
            case "Featured Trans": return R.drawable.onlyfap_shelf_featured_trans;
            case "Featured Groups": return R.drawable.onlyfap_shelf_featured_groups;
            case "Explore Women": return R.drawable.onlyfap_shelf_explore_women;
            case "Explore Men": return R.drawable.onlyfap_shelf_explore_men;
            case "Explore Trans": return R.drawable.onlyfap_shelf_explore_trans;
            case "Explore Groups": return R.drawable.onlyfap_shelf_explore_groups;
            case "More Women": return R.drawable.onlyfap_shelf_more_women;
            case "More Men": return R.drawable.onlyfap_shelf_more_men;
            case "More Trans": return R.drawable.onlyfap_shelf_more_trans;
            case "More Groups": return R.drawable.onlyfap_shelf_more_groups;
            default: return 0;
        }
    }
}
