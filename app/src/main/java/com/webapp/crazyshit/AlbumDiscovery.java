package com.webapp.crazyshit;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import java.util.List;
import java.util.function.BiConsumer;

/** Album-only controls. Search is local and never starts a provider request while typing. */
final class AlbumDiscovery {
    private final Activity host;
    private final TextView heading;
    private final EditText field;
    private final ImageView toggle, save;
    private final Runnable changed;
    private final String albumUrl, suggested;
    final List<NativeContentItem> matches;
    private View summary, rail;
    private TextView status, suggestion;
    private String query;
    private boolean open;
    private Object backCallback;

    AlbumDiscovery(Activity activity, String url, LinearLayout toolbar, TextView title,
            Bundle state, Runnable bookmark, Runnable filterChanged) {
        host = activity;
        albumUrl = url;
        heading = title;
        changed = filterChanged;
        suggested = AlbumSearchHits.query(host.getIntent());
        matches = AlbumSearchHits.matches(host.getIntent(), url);
        open = state != null && state.getBoolean("album_search_open");
        query = open ? state.getString("album_search_text", "") : "";
        field = new EditText(host);
        field.setSingleLine();
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(256)});
        field.setHint("Search in album");
        field.setContentDescription("Search in album");
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setTextColor(AppearanceTheme.primaryText(host));
        field.setHintTextColor(0xffadb1bd);
        field.setTextSize(16);
        field.setPadding(dp(16), 0, dp(8), 0);
        field.setBackground(BrowseUi.rounded(host, AppearanceTheme.surface(host), 24));
        field.setText(query);
        toolbar.addView(field, new LinearLayout.LayoutParams(0, dp(48), 1));
        toggle = action(toolbar, R.drawable.ic_nav_search, "Search in album", () -> {
            if (open) closeSearch();
            else {
                open = true;
                renderMode();
                changed.run();
                field.requestFocus();
                field.post(() -> {
                    if (open && field.isAttachedToWindow())
                        host.getSystemService(InputMethodManager.class).showSoftInput(field, 0);
                });
            }
        });
        save = action(toolbar, R.drawable.ic_shittok_rail_bookmark, "Save album to collections", bookmark);
        save.setColorFilter(AppearanceTheme.accent(host));
        field.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            applyText();
            hideKeyboard();
            return true;
        });
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                field.removeCallbacks(debounce);
                if (open) field.postDelayed(debounce, 140);
            }
        });
    }

    private final Runnable debounce = this::applyText;

    private void applyText() {
        field.removeCallbacks(debounce);
        String value = field.getText().toString().trim();
        if (!open || query.equals(value)) return;
        query = value;
        changed.run();
    }

    String query() { return query; }
    boolean isOpen() { return open; }

    void setBookmarked(boolean saved) {
        save.setImageResource(saved ? R.drawable.ic_shittok_rail_bookmark_filled : R.drawable.ic_shittok_rail_bookmark);
        save.setContentDescription(saved ? "Manage saved album" : "Save album to collections");
    }

    void saveState(Bundle out) {
        out.putBoolean("album_search_open", open);
        if (open) out.putString("album_search_text", field.getText().toString());
    }

    private void hideKeyboard() {
        host.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
        field.clearFocus();
    }

    boolean closeSearch() {
        if (!open) return false;
        open = false;
        hideKeyboard();
        query = "";
        field.setText("");
        renderMode();
        changed.run();
        return true;
    }

    void dispose() {
        field.removeCallbacks(debounce);
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            host.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (android.window.OnBackInvokedCallback) backCallback);
            backCallback = null;
        }
    }

    private void renderMode() {
        heading.setVisibility(open ? View.GONE : View.VISIBLE);
        field.setVisibility(open ? View.VISIBLE : View.GONE);
        save.setVisibility(open ? View.GONE : View.VISIBLE);
        summary.setVisibility(open ? View.GONE : View.VISIBLE);
        if (rail != null) rail.setVisibility(open ? View.GONE : View.VISIBLE);
        status.setVisibility(open ? View.VISIBLE : View.GONE);
        toggle.setImageResource(open ? R.drawable.ic_more_close : R.drawable.ic_nav_search);
        toggle.setContentDescription(open ? "Close album search" : "Search in album");
        if (!open) dispose();
        else if (Build.VERSION.SDK_INT >= 33 && backCallback == null) {
            android.window.OnBackInvokedCallback callback = this::closeSearch;
            host.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            backCallback = callback;
        }
    }

    void populate(LinearLayout header, View album, BiConsumer<Integer, View> select) {
        summary = album;
        if (!matches.isEmpty()) {
            rail = matchRail(select);
            header.addView(rail, new LinearLayout.LayoutParams(-1, -2));
            trace(ZeroChillDiagnostics.Event.ALBUM_MATCHES, matches.size());
        }
        LinearLayout line = new LinearLayout(host);
        line.setGravity(Gravity.CENTER_VERTICAL);
        status = BrowseUi.text(host, "", 13, 0xffc3c6d1);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        line.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        suggestion = BrowseUi.action(host, "", "Use Spotlight search", v -> {
            field.setText(suggested);
            field.setSelection(field.length());
            applyText();
            hideKeyboard();
        });
        suggestion.setBackground(BrowseUi.rounded(host, AppearanceTheme.surface(host), 24));
        suggestion.setSingleLine();
        suggestion.setMaxWidth(dp(162));
        suggestion.setEllipsize(TextUtils.TruncateAt.END);
        suggestion.setText("Use “" + suggested + "”");
        suggestion.setContentDescription("Search album for " + suggested);
        line.addView(suggestion, new LinearLayout.LayoutParams(-2, dp(48)));
        header.addView(line, new LinearLayout.LayoutParams(-1, -2));
        renderMode();
        updateStatus(0, 0, false);
    }

    void updateStatus(int visible, int loaded, boolean complete) {
        if (status == null) return;
        suggestion.setVisibility(open && query.isEmpty() && !suggested.isEmpty() ? View.VISIBLE : View.GONE);
        if (!open) return;
        String count = visible == 0 ? "No matches" : visible + (visible == 1 ? " result" : " results");
        status.setText(loaded == 0 ? "Search by file name" : query.isEmpty()
                ? loaded + " loaded" : count + " · " + loaded + (complete ? " in album" : " loaded"));
    }

    void trace(ZeroChillDiagnostics.Event event, int count) {
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.LIBRARY, event,
                SmartCacheDiagnostics.provider(albumUrl), count);
    }

    private View matchRail(BiConsumer<Integer, View> select) {
        LinearLayout block = new LinearLayout(host);
        block.setOrientation(LinearLayout.VERTICAL);
        TextView label = BrowseUi.text(host, matches.size() == 1 ? "Matched result" :
                "Matched results  ·  " + matches.size(), 14, AppearanceTheme.accent(host));
        label.setTypeface(null, Typeface.BOLD);
        label.setPadding(dp(2), dp(10), 0, dp(6));
        block.addView(label);
        HorizontalScrollView scroll = new HorizontalScrollView(host);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(host);
        scroll.addView(row);
        block.addView(scroll);
        for (int i = 0; i < matches.size(); i++) {
            int index = i;
            NativeContentItem item = matches.get(i);
            FrameLayout tile = new FrameLayout(host);
            tile.setClipToOutline(true);
            GradientDrawable background = BrowseUi.rounded(host, AppearanceTheme.surface(host), 14);
            tile.setBackground(background);
            ImageView art = new ImageView(host);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(art, new FrameLayout.LayoutParams(-1, -1));
            if (!item.imageUrl.isEmpty()) Glide.with(host).load(
                    GlobalSearchAdapter.withSiteHeaders(item.imageUrl, GlobalSearchAdapter.imageReferer(item)))
                    .override(dp(168), dp(100)).centerCrop().into(art);
            TextView caption = BrowseUi.text(host, BunkrAlbumTitles.display(item), 12, Color.WHITE);
            caption.setGravity(Gravity.BOTTOM);
            caption.setSingleLine();
            caption.setEllipsize(TextUtils.TruncateAt.END);
            caption.setPadding(dp(9), 0, dp(9), dp(8));
            caption.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.TRANSPARENT, 0xeb000000}));
            tile.addView(caption, new FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM));
            TextView type = BrowseUi.text(host, item.isVideo() ? "Video" : "Photo", 11, Color.WHITE);
            type.setPadding(dp(7), dp(3), dp(7), dp(3));
            type.setBackground(BrowseUi.rounded(host, 0xb0000000, 12));
            FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(-2, -2);
            badge.setMargins(dp(6), dp(6), 0, 0);
            tile.addView(type, badge);
            tile.setContentDescription("Open matched " + type.getText() + " " + item.title);
            tile.setOnClickListener(v -> select.accept(index, art));
            ZeroChillMotion.installPressFeedback(tile);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(150), dp(88));
            params.rightMargin = dp(8);
            row.addView(tile, params);
        }
        return block;
    }

    private ImageView action(LinearLayout bar, int icon, String label, Runnable run) {
        ImageView button = new ImageView(host);
        button.setImageResource(icon);
        button.setContentDescription(label);
        button.setColorFilter(AppearanceTheme.primaryText(host));
        button.setPadding(dp(12), dp(12), dp(12), dp(12));
        button.setOnClickListener(v -> run.run());
        ZeroChillMotion.installPressFeedback(button);
        bar.addView(button, new LinearLayout.LayoutParams(dp(48), dp(48)));
        return button;
    }

    private int dp(int size) { return BrowseUi.dp(host, size); }
}
