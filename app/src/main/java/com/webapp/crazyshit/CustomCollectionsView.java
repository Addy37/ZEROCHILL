package com.webapp.crazyshit;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local collection stacks. Artwork requests start when a row reaches the viewport. */
final class CustomCollectionsView extends LinearLayout {
    private final Activity activity;
    private final LinearLayout tiles;
    private final TextView heading, createButton;
    private final List<LibraryCollectionStack> stacks = new ArrayList<>();
    private final List<LibraryCollectionStack> pending = new ArrayList<>();
    private final Rect visible = new Rect();
    private final ViewTreeObserver.OnScrollChangedListener onScroll = this::loadVisible;
    private TextView hint;
    private String signature;

    CustomCollectionsView(Activity activity) {
        super(activity);
        this.activity = activity;
        setTag("library-custom-collections");
        setOrientation(VERTICAL);
        setPadding(0, 0, 0, dp(16));
        heading = new TextView(activity);
        heading.setText("My Collections");
        ZeroChillTypography.apply(heading, ZeroChillTypography.Role.SECTION);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(heading, new LayoutParams(0, -2, 1));
        createButton = new TextView(activity);
        createButton.setTag("library-new-collection");
        createButton.setText("+");
        createButton.setTextSize(27);
        createButton.setGravity(Gravity.CENTER);
        createButton.setContentDescription("Create new collection");
        createButton.setFocusable(true);
        createButton.setOnClickListener(v -> MediaCollectionPicker.name(activity, "New collection", "",
                value -> MediaCollectionStore.create(activity, value)));
        ZeroChillMotion.installPressFeedback(createButton);
        header.addView(createButton, new LayoutParams(dp(48), dp(48)));
        LayoutParams headingParams = new LayoutParams(-1, -2);
        headingParams.bottomMargin = dp(4);
        addView(header, headingParams);
        tiles = new LinearLayout(activity);
        tiles.setOrientation(VERTICAL);
        addView(tiles, new LayoutParams(-1, -2));
        bind(Collections.emptyList());
    }

    void bind(List<MediaCollectionStore.Preview> groups) {
        StringBuilder state = new StringBuilder();
        for (MediaCollectionStore.Preview p : groups)
            state.append(p.group.id).append('|').append(p.group.name).append('|')
                    .append(p.count).append('|').append(p.pinned).append('|')
                    .append(p.group.albums.keySet()).append('|').append(p.customCover).append('|').append(p.images).append('\n');
        if (state.toString().equals(signature)) return;
        signature = state.toString();
        clearImages();
        tiles.removeAllViews();
        hint = null;
        if (groups.isEmpty()) {
            hint = new TextView(activity);
            hint.setText("Tap + to create a collection");
            hint.setTextSize(14);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(dp(12), dp(16), dp(12), dp(16));
            hint.setCompoundDrawablePadding(dp(10));
            tiles.addView(hint, new LayoutParams(-1, -2));
        }
        LinearLayout row = null;
        for (int index = 0; index < groups.size(); index++) {
            if (index % 2 == 0) {
                row = new LinearLayout(activity);
                LayoutParams line = new LayoutParams(-1, -2);
                if (index > 0) line.topMargin = dp(12);
                tiles.addView(row, line);
            }
            MediaCollectionStore.Preview p = groups.get(index);
            LibraryCollectionStack tile = new LibraryCollectionStack(activity, p, groups.size() == 1);
            stacks.add(tile);
            if (!p.images.isEmpty()) pending.add(tile);
            tile.setContentDescription(tile.getContentDescription() + ". Long press for collection options.");
            tile.setOnClickListener(v -> open(tile, p, false));
            tile.setOnLongClickListener(v -> {
                MediaCollectionMenu.show(activity, tile, p.group.id, p.group.name, !p.images.isEmpty(),
                        () -> open(tile, p, true), name -> {}, () -> {});
                return true;
            });
            ZeroChillMotion.installPressFeedback(tile);
            LayoutParams cell = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
            if (index % 2 == 1) cell.setMarginStart(dp(10));
            row.addView(tile, cell);
        }
        if (row != null && row.getChildCount() == 1)
            row.addView(new View(activity), new LayoutParams(0, 1, groups.size() == 1 ? 0 : 1));
        applyTheme();
        requestLayout();
    }

    private void open(View tile, MediaCollectionStore.Preview preview, boolean chooseCover) {
        Intent intent = FavoritesActivity.collection(activity, preview.group.id)
                .putExtra(FavoritesActivity.EXTRA_PICK_COVER, chooseCover);
        if (ZeroChillMotion.animationsEnabled(activity) && tile.isAttachedToWindow() && tile.isLaidOut()) {
            activity.startActivityForResult(intent, NativeMainActivity.FAVORITES_REQUEST,
                    ActivityOptions.makeScaleUpAnimation(tile, 0, 0, tile.getWidth(), tile.getHeight()).toBundle());
        } else activity.startActivityForResult(intent, NativeMainActivity.FAVORITES_REQUEST);
    }

    void applyTheme() {
        int accent = AppearanceTheme.accent(activity);
        heading.setTextColor(AppearanceTheme.primaryText(activity));
        createButton.setTextColor(accent);
        for (LibraryCollectionStack tile : stacks) tile.applyTheme();
        if (hint != null) {
            hint.setTextColor(AppearanceTheme.secondaryText(activity));
            GradientDrawable panel = BrowseUi.rounded(activity,
                    ColorUtils.blendARGB(AppearanceTheme.surface(activity), accent, .05f), 16);
            panel.setStroke(dp(1), ColorUtils.setAlphaComponent(accent, 115), dp(5), dp(4));
            hint.setBackground(panel);
            hint.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_more_library, 0, 0, 0);
            hint.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(accent));
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnScrollChangedListener(onScroll);
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visible) post(this::loadVisible);
    }

    @Override protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnScrollChangedListener(onScroll);
        super.onDetachedFromWindow();
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        loadVisible();
    }

    private void loadVisible() {
        if (pending.isEmpty() || !isAttachedToWindow() || activity.isDestroyed() || activity.isFinishing()) return;
        for (int i = pending.size() - 1; i >= 0; i--) {
            LibraryCollectionStack tile = pending.get(i);
            if (tile.getLocalVisibleRect(visible)) {
                pending.remove(i);
                tile.loadArtwork();
            }
        }
    }

    void release() { clearImages(); }

    private void clearImages() {
        for (LibraryCollectionStack tile : stacks) tile.release();
        pending.clear();
        stacks.clear();
    }

    private int dp(int value) { return BrowseUi.dp(activity, value); }
}
