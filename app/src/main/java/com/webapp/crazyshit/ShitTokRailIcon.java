package com.webapp.crazyshit;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.widget.TextView;

/** Shared heart and Watch Later appearance for the feed and its settings preview. */
enum ShitTokRailIcon {
    HEART(R.drawable.ic_shittok_rail_heart, R.drawable.ic_shittok_rail_heart_filled,
            R.drawable.ic_shittok_rail_heart_midnight),
    WATCH_LATER(R.drawable.ic_shittok_rail_bookmark, R.drawable.ic_shittok_rail_bookmark_filled,
            R.drawable.ic_shittok_rail_bookmark_midnight);

    private final int outline;
    private final int filled;
    private final int midnight;

    ShitTokRailIcon(int outline, int filled, int midnight) {
        this.outline = outline;
        this.filled = filled;
        this.midnight = midnight;
    }

    static boolean usesMidnightArtwork(int accent, boolean selected) {
        return selected && accent == Color.WHITE;
    }

    int artwork(int accent, boolean selected) {
        if (!selected) return outline;
        return usesMidnightArtwork(accent, true) ? midnight : filled;
    }

    int tint(int accent, boolean selected) {
        if (!selected) return Color.WHITE;
        return this == HEART ? AppearanceTheme.reaction(accent) : accent;
    }

    void bind(TextView button, int accent, boolean selected) {
        button.setCompoundDrawablesWithIntrinsicBounds(0, artwork(accent, selected), 0, 0);
        button.setCompoundDrawableTintList(usesMidnightArtwork(accent, selected)
                ? null : ColorStateList.valueOf(tint(accent, selected)));
        button.setSelected(selected);
    }
}
