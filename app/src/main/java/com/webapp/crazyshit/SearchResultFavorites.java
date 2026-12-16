package com.webapp.crazyshit;

import android.view.View;
import android.widget.TextView;

import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

/** Shared Spotlight row actions, including the direct favorite shortcut on creator results. */
final class SearchResultFavorites {
    private SearchResultFavorites() { }
    static TextView create(android.content.Context context) {
        TextView star = BrowseUi.action(context, "☆", "Favorite creator", v -> { });
        star.setTextSize(25f);
        star.setPadding(0, 0, 0, 0);
        star.setSingleLine();
        star.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        return star;
    }

    static void bind(TextView star, View row, NativeContentItem item, Runnable open) {
        bind(star, row, item, open, false);
    }

    static void bind(TextView star, View row, NativeContentItem item, Runnable open, boolean library) {
        star.setVisibility(item.isCreator() ? View.VISIBLE : View.GONE);
        star.setTag(item.isCreator() ? item : null);
        Runnable refresh = () -> {
            // A share sheet or undo action can outlive the result's original position.
            if (star.getTag() == item) update(star, item);
        };
        if (item.isCreator()) {
            refresh.run();
            star.setOnClickListener(v -> LibrarySaveActions.toggleCreator(v.getContext(), item, refresh));
        } else {
            star.setOnClickListener(null);
        }
        row.setOnLongClickListener(v -> {
            android.app.Activity activity = ShitTokShareSheet.activity(v);
            if (activity == null) return false;
            SpotlightActions.show(activity, item, open, item.isCreator() ? refresh : null, library);
            return true;
        });
        ViewCompat.replaceAccessibilityAction(row,
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                "Open result actions", (v, args) -> v.performLongClick());
    }

    private static void update(TextView star, NativeContentItem creator) {
        boolean saved = CreatorFavoriteStore.contains(star.getContext(), creator);
        star.setText(saved ? "★" : "☆");
        star.setTextColor(saved ? AppearanceTheme.accent(star.getContext()) : BrowseUi.MUTED);
        star.setContentDescription((saved ? "Unfavorite " : "Favorite ") + creator.title);
    }
}
