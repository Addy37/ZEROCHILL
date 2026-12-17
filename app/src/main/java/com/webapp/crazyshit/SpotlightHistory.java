package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.LinearLayout.LayoutParams;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import com.bumptech.glide.Glide;
import com.webapp.crazyshit.RecentSearchStore.Entry;
import com.webapp.crazyshit.SearchPanel.Scope;
import java.util.List;

/** The empty-query surface lives in the existing, IME-aware search glass. */
final class SpotlightHistory {
    interface Listener {
        void search(Scope scope, String query);
        void creator(NativeContentItem item);
        void changed();
    }

    static void remember(Context context, Scope scope, String query) {
        RecentSearchStore.remember(context, scope, query);
    }

    static void visited(Context context, NativeContentItem item) {
        RecentSearchStore.visit(context, item);
    }

    static void bind(LinearLayout parent, Scope current, boolean privateMode, Listener listener) {
        parent.removeAllViews();
        SpotlightHistory history = new SpotlightHistory(parent, current, listener);
        if (!privateMode) history.populate();
        if (parent.getChildCount() == 0) history.heading(privateMode ? "Private search" : "Recent searches", null, null);
        SearchTextContrast.apply(parent);
    }

    private final LinearLayout parent;
    private final Context context;
    private final Scope current;
    private final Listener listener;
    private final int accent;

    private SpotlightHistory(LinearLayout parent, Scope current, Listener listener) {
        this.parent = parent;
        context = parent.getContext();
        this.current = current;
        this.listener = listener;
        accent = AppearanceTheme.accent(context);
    }

    private void populate() {
        List<Entry> entries = RecentSearchStore.entries(context);
        if (entries.stream().anyMatch(e -> e.pinned)) {
            heading("Pinned", null, null);
            LinearLayout cards = rail();
            for (Entry e : entries) if (e.pinned) {
                LinearLayout card = queryRow(e);
                GradientDrawable fill = BrowseUi.rounded(context, ColorUtils.setAlphaComponent(accent, 32), 16);
                fill.setStroke(dp(1), ColorUtils.setAlphaComponent(accent, 88));
                card.setBackground(fill);
                LayoutParams params = new LayoutParams(dp(208), -2);
                params.setMarginEnd(dp(8));
                cards.addView(card, params);
            }
        }
        List<NativeContentItem> visits = RecentSearchStore.visits(context);
        if (!visits.isEmpty()) {
            heading("Recent creators", "Clear recent creators", () -> RecentSearchStore.clearVisits(context));
            LinearLayout creators = rail();
            for (NativeContentItem item : visits) creators.addView(creatorCard(item), new LayoutParams(dp(88), -2));
        }
        if (entries.stream().anyMatch(e -> !e.pinned)) {
            heading("Recent searches", "Clear all recent searches", () -> RecentSearchStore.clear(context));
            for (Entry e : entries) if (!e.pinned) parent.addView(queryRow(e), new LayoutParams(-1, -2));
        }
    }

    private void heading(String text, String description, Runnable clear) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        TextView title = label(text, ZeroChillTypography.Role.CONTENT);
        ViewCompat.setAccessibilityHeading(title, true);
        title.setMaxLines(2);
        title.setPaddingRelative(dp(14), 0, 0, 0);
        row.addView(title, new LayoutParams(0, -2, 1f));
        if (clear != null) {
            TextView action = BrowseUi.action(context, "Clear all", description, v -> {
                clear.run();
                listener.changed();
            });
            action.setTextSize(13);
            action.setTextColor(ColorUtils.blendARGB(accent, Color.WHITE, .34f));
            action.setBackground(ZeroChillUi.ripple(context, null, R.dimen.zc_radius_small));
            row.addView(action, new LayoutParams(-2, -2));
        }
        parent.addView(row, new LayoutParams(-1, -2));
    }

    private LinearLayout rail() {
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setPaddingRelative(dp(10), 0, dp(6), dp(4));
        LinearLayout cards = new LinearLayout(context);
        scroll.addView(cards);
        parent.addView(scroll, new LayoutParams(-1, -2));
        return cards;
    }

    private LinearLayout queryRow(Entry entry) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        LinearLayout target = new LinearLayout(context);
        target.setGravity(Gravity.CENTER_VERTICAL);
        target.setContentDescription("Search again for " + entry.query);
        target.setOnClickListener(v -> listener.search(entry.scope == null ? current : entry.scope, entry.query));
        ZeroChillUi.styleIconTarget(target);
        target.setPaddingRelative(dp(12), dp(4), 0, dp(4));
        ImageView icon = new ImageView(context);
        icon.setImageResource(entry.scope == null ? R.drawable.ic_library_history : SpotlightChrome.icon(entry.scope));
        icon.setBackground(BrowseUi.rounded(context, ColorUtils.setAlphaComponent(accent, 38), 12));
        icon.setPadding(dp(7), dp(7), dp(7), dp(7));
        icon.setColorFilter(ColorUtils.blendARGB(accent, Color.WHITE, .28f));
        target.addView(icon, new LayoutParams(dp(34), dp(34)));
        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPaddingRelative(dp(10), 0, 0, 0);
        labels.addView(label(entry.query, ZeroChillTypography.Role.CONTENT));
        if (entry.scope != null) {
            String source = SearchPanel.scopeLabel(entry.scope);
            ViewCompat.setStateDescription(target, source);
            labels.addView(label(source, ZeroChillTypography.Role.SUPPORT));
        }
        target.addView(labels, new LayoutParams(0, -2, 1f));
        row.addView(target, new LayoutParams(0, -2, 1f));
        row.addView(action(R.drawable.ic_library_pin, (entry.pinned ? "Unpin" : "Pin") + " search " + entry.query,
                entry.pinned ? accent : AppearanceTheme.secondaryText(context), v -> {
                    if (!RecentSearchStore.togglePin(context, entry, current)) {
                        Toast.makeText(context, "Unpin a search to make room", Toast.LENGTH_SHORT).show();
                    } else listener.changed();
                }));
        if (!entry.pinned) row.addView(action(R.drawable.ic_more_close, "Remove recent search " + entry.query,
                AppearanceTheme.secondaryText(context), v -> {
                    RecentSearchStore.remove(context, entry);
                    listener.changed();
                }));
        return row;
    }

    private View creatorCard(NativeContentItem item) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setContentDescription("Open creator " + item.title);
        card.setOnClickListener(v -> listener.creator(item));
        ZeroChillUi.styleIconTarget(card);
        FrameLayout ring = new FrameLayout(context);
        GradientDrawable border = BrowseUi.rounded(context, ColorUtils.setAlphaComponent(accent, 26), 27);
        border.setStroke(dp(1), ColorUtils.setAlphaComponent(accent, 130));
        ring.setBackground(border);
        String initial = item.title.isEmpty() ? "?" : item.title.substring(0, item.title.offsetByCodePoints(0, 1));
        TextView monogram = label(initial, ZeroChillTypography.Role.SECTION);
        monogram.setGravity(Gravity.CENTER);
        ring.addView(monogram, new FrameLayout.LayoutParams(-1, -1));
        if (!item.imageUrl.isEmpty()) {
            ImageView avatar = new ImageView(context);
            ring.addView(avatar, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));
            // A history surface must never contact providers simply because Spotlight opened.
            Glide.with(avatar).asBitmap().load(CreatorAvatarFallback.model(item.imageUrl, item.url))
                    .onlyRetrieveFromCache(true).override(dp(96)).circleCrop().dontAnimate().into(avatar);
        }
        card.addView(ring, new LayoutParams(dp(54), dp(54)));
        TextView name = label(item.title, ZeroChillTypography.Role.SUPPORT);
        name.setTextColor(AppearanceTheme.primaryText(context));
        name.setGravity(Gravity.CENTER);
        name.setPadding(dp(3), dp(5), dp(3), dp(4));
        card.addView(name, new LayoutParams(-1, -2));
        return card;
    }

    private TextView label(String text, ZeroChillTypography.Role role) {
        TextView label = new TextView(context);
        ZeroChillTypography.apply(label, role);
        label.setText(text);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        return label;
    }

    private View action(int icon, String description, int color, View.OnClickListener click) {
        ImageView action = new ImageView(context);
        ZeroChillUi.styleIconTarget(action);
        action.setLayoutParams(new LayoutParams(dp(48), dp(48)));
        action.setImageResource(icon);
        action.setColorFilter(color);
        action.setPadding(dp(14), dp(14), dp(14), dp(14));
        action.setContentDescription(description);
        action.setOnClickListener(click);
        return action;
    }

    private int dp(int value) { return BrowseUi.dp(context, value); }
}
