package com.webapp.crazyshit;

import android.view.View;
import android.widget.ImageView;

import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;

/** Shared Spotlight row actions, including the direct favorite shortcut on creator results. */
final class SearchResultFavorites {
    private SearchResultFavorites() { }
    static ImageView create(android.content.Context context) {
        ImageView star = new ImageView(context);
        ZeroChillUi.styleIconTarget(star);
        // Keep a 48 dp button even at large text sizes. Never put it on top of a face.
        int padding = BrowseUi.dp(context, 12);
        star.setPadding(padding, padding, padding, padding);
        star.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return star;
    }

    static void bind(ImageView star, View row, NativeContentItem item, Runnable open) {
        bind(star, row, item, open, false);
    }

    static void bind(ImageView star, View row, NativeContentItem item, Runnable open, boolean library) {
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

    static void update(ImageView star, NativeContentItem creator) {
        boolean saved = CreatorFavoriteStore.contains(star.getContext(), creator);
        star.setSelected(saved);
        star.setImageResource(saved ? R.drawable.ic_feedback_star_filled : R.drawable.ic_feedback_star_outline);
        star.setColorFilter(saved ? AppearanceTheme.accent(star.getContext())
                : AppearanceTheme.secondaryText(star.getContext()));
        star.setContentDescription((saved ? "Unfavorite " : "Favorite ") + creator.title);
    }
}
