package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;

import com.webapp.crazyshit.ZeroChillTypography.Role;

/** A foreground-only view of the same snapshots and actions as the navigation bar. */
final class DockControls {
    private final Activity host;
    private final LiveDock dock;
    private final AlertDialog dialog;
    private final int accent;
    private final LinearLayout body;
    private final Card notice, player, transfer, cache, appUpdate;
    private final View downloads, dashboard;
    private final TextView cacheStatus;

    DockControls(Activity host, LiveDock dock) {
        this.host = host;
        this.dock = dock;
        DockTheme theme = DockTheme.read(host);
        accent = theme.getAccent();
        ScrollView scroll = new ScrollView(host);
        body = column();
        body.setPadding(dp(14), dp(8), dp(14), dp(14));
        scroll.addView(body);
        LinearLayout top = line();
        TextView title = text("Live Dock", Role.TITLE);
        title.setText(ZeroChillUi.sectionTitle(host, "Live Dock", 5, 9));
        title.setPadding(dp(6), 0, 0, 0);
        ViewCompat.setAccessibilityHeading(title, true);
        top.addView(title, weight());
        ImageView close = icon(R.drawable.ic_more_close);
        ZeroChillUi.styleIconTarget(close);
        close.setContentDescription("Close Live Dock controls");
        close.setOnClickListener(v -> dismiss());
        top.addView(close, dp(48), dp(48));
        body.addView(top);
        notice = new Card();
        player = new Card();
        transfer = new Card();
        cache = new Card();
        appUpdate = new Card();
        downloads = shortcut("Downloads", R.drawable.ic_action_download, DownloadedActivity.class);
        cacheStatus = text("", Role.SUPPORT);
        dashboard = shortcut("Smart Cache", R.drawable.ic_smart_cache_bolt, SmartCacheActivity.class);
        shortcut("Appearance", R.drawable.ic_more_settings, AppearanceActivity.class);

        dialog = new ZeroChillDialog.Builder(host).setView(scroll).create();
        dialog.setOnDismissListener(d -> dock.closed(this));
        int base = theme.getStyle() == DockStyle.OLED ? Color.BLACK : AppearanceTheme.surface(host);
        float glow = theme.getGlow();
        GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{ColorUtils.blendARGB(base, accent, .28f * glow), base, base});
        surface.setCornerRadius(dp(10 + Math.round(14 * theme.getCorner())));
        surface.setStroke(dp(1), ColorUtils.setAlphaComponent(accent, 34 + Math.round(80 * glow)));
        dialog.getWindow().setBackgroundDrawable(surface);
    }

    void show() {
        ZeroChillDialog.anchorBottom(dialog, host);
        dialog.show();
        ZeroChillDialog.anchorBottom(dialog, host);
    }

    boolean isShowing() { return dialog.isShowing(); }
    void dismiss() { dialog.dismiss(); }

    void bind(DockItem alert, String label, DockItem media, DockItem download, DockItem manual, boolean indicator, DockItem update) {
        notice.bind(alert, label, "Message".equals(label) ? R.drawable.ic_action_message :
                "Update".equals(label) ? R.drawable.ic_more_update :
                "What’s new".equals(label) ? R.drawable.ic_release_spark : R.drawable.ic_save_sheet_check);
        appUpdate.bind(update, "App update", R.drawable.ic_more_update);
        player.bind(media, "Player", R.drawable.ic_nav_series);
        transfer.bind(download, "Downloads", R.drawable.ic_action_download);
        cache.bind(manual, "Smart Cache", R.drawable.ic_smart_cache_bolt);
        downloads.setVisibility(download == null ? View.VISIBLE : View.GONE);
        dashboard.setVisibility(manual == null ? View.VISIBLE : View.GONE);
        // Automatic work has a dot only. It has no individual controls or known total.
        cacheStatus.setVisibility(manual == null && indicator ? View.VISIBLE : View.GONE);
    }

    private View shortcut(String title, int image, Class<? extends Activity> destination) {
        LinearLayout row = line();
        ZeroChillUi.styleIconTarget(row);
        row.setMinimumHeight(dp(56));
        row.addView(icon(image), dp(44), dp(44));
        LinearLayout labels = column();
        labels.addView(text(title, Role.CONTENT));
        if (destination == SmartCacheActivity.class) {
            cacheStatus.setText("Active in background");
            labels.addView(cacheStatus);
        }
        row.addView(labels, weight());
        row.addView(icon(R.drawable.ic_more_chevron), dp(36), dp(44));
        row.setOnClickListener(v -> dock.dispatch(this, null,
                () -> host.startActivity(new Intent(host, destination))));
        body.addView(row);
        return row;
    }

    // Keep the same controls in the hierarchy when the player ticks or a download advances.
    private final class Card {
        private final LinearLayout root = column(), header = line(), actions = line();
        private final ImageView mark = icon(R.drawable.ic_nav_series), arrow = icon(R.drawable.ic_more_chevron);
        private final TextView name = text("", Role.META), title = text("", Role.CONTENT);
        private final ProgressBar progress = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
        private final Button first = new Button(host), second = new Button(host);
        private DockItem bound;

        Card() {
            root.setBackground(ZeroChillUi.rounded(host, AppearanceTheme.raised(host),
                    ColorUtils.setAlphaComponent(accent, 42), R.dimen.zc_radius_medium));
            root.setPadding(dp(8), dp(6), dp(8), dp(6));
            LinearLayout.LayoutParams spacing = new LinearLayout.LayoutParams(-1, -2);
            spacing.setMargins(0, dp(6), 0, dp(6));
            body.addView(root, spacing);

            header.setMinimumHeight(dp(52));
            header.addView(mark, dp(40), dp(40));
            LinearLayout labels = column();
            name.setTextColor(accent);
            labels.addView(name);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            labels.addView(title);
            header.addView(labels, weight());
            header.addView(arrow, dp(36), dp(40));
            root.addView(header);
            progress.setProgressTintList(ColorStateList.valueOf(accent));
            progress.setProgressBackgroundTintList(ColorStateList.valueOf(ColorUtils.setAlphaComponent(accent, 35)));
            progress.setMax(100);
            LinearLayout.LayoutParams track = new LinearLayout.LayoutParams(-1, dp(4));
            track.setMargins(dp(6), dp(4), dp(6), dp(4));
            root.addView(progress, track);
            for (Button button : new Button[]{first, second}) {
                ZeroChillUi.styleActionButton(button, false);
                button.setTextColor(button == first ? accent : AppearanceTheme.secondaryText(host));
                button.setPadding(dp(4), dp(4), dp(4), dp(4));
                button.setBackground(ZeroChillUi.ripple(host,
                        ZeroChillUi.rounded(host, AppearanceTheme.surface(host), Color.TRANSPARENT,
                                R.dimen.zc_radius_small), R.dimen.zc_radius_small));
                LinearLayout.LayoutParams target = weight();
                target.setMargins(dp(3), dp(4), dp(3), dp(2));
                actions.addView(button, target);
            }
            root.addView(actions);
            root.setVisibility(View.GONE);
        }

        void bind(DockItem item, String label, int image) {
            if (bound == item) return;
            bound = item;
            root.setVisibility(item == null ? View.GONE : View.VISIBLE);
            Runnable expand = item == null ? null : item.expand;
            if (item != null && this == transfer)
                expand = () -> host.startActivity(new Intent(host, DownloadedActivity.class));
            bindAction(header, item, expand);
            arrow.setVisibility(expand != null ? View.VISIBLE : View.GONE);
            bindAction(first, item, item == null ? null : item.click);
            bindAction(second, item, item == null ? null : item.secondary);
            if (item == null) {
                title.setText("");
                return;
            }
            mark.setImageResource(image);
            name.setText(label);
            String detail = item.title == null ? "" : item.title;
            if (this == cache && detail.startsWith(label + " · ")) detail = detail.substring(label.length() + 3);
            title.setText(detail);
            progress.setVisibility(item.percent >= 0 ? View.VISIBLE : View.GONE);
            if (item.percent >= 0) progress.setProgress(item.percent);
            first.setText(item.action);
            second.setText(item.second);
            first.setVisibility(item.action != null ? View.VISIBLE : View.GONE);
            second.setVisibility(item.second != null ? View.VISIBLE : View.GONE);
        }

        private void bindAction(View view, DockItem item, Runnable action) {
            // A new transfer may replace the previous one beneath a held Cancel button.
            view.cancelPendingInputEvents();
            view.setPressed(false);
            view.setOnClickListener(action == null ? null : v -> dock.dispatch(DockControls.this, item, action));
            view.setClickable(action != null);
            view.setFocusable(action != null);
            if (view instanceof Button) {
                view.setEnabled(action != null);
                view.setAlpha(action == null ? .55f : 1f);
            }
        }
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(host);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout line() {
        LinearLayout layout = new LinearLayout(host);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private TextView text(String value, Role role) {
        TextView text = new TextView(host);
        ZeroChillTypography.apply(text, role);
        text.setText(value);
        return text;
    }

    private ImageView icon(int image) {
        ImageView view = new ImageView(host);
        view.setImageResource(image);
        view.setColorFilter(accent);
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        return view;
    }

    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1f); }
    private int dp(int value) { return BrowseUi.dp(host, value); }
}
