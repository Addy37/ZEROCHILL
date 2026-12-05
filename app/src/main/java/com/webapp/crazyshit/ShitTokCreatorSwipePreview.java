package com.webapp.crazyshit;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;

import com.google.android.material.tabs.TabLayout;

import java.util.ArrayList;

/**
 * Real creator-gallery components revealed under ShitTok during the interactive forward swipe.
 *
 * Using the shared profile header and gallery adapter keeps the drag surface visually aligned with
 * the destination activity, so the final handoff does not jump between two different layouts.
 */
final class ShitTokCreatorSwipePreview extends FrameLayout {
    private final Activity activity;
    private final LinearLayout shell;
    private final FrameLayout profileSlot;
    private final TabLayout tabs;
    private final RecyclerView gallery;
    private final CreatorGallerySkeleton gallerySkeleton;
    private final ZeroChillLoadingView galleryLoading;
    private final BunkrGalleryAdapter adapter;
    private final TextView heading;
    private final TextView more;
    private final FrameLayout albumSlot;
    private boolean albumMode;
    private String currentCreator = "";
    private String currentSessionId = "";
    private final View backOverlay;
    private ShitTokCreatorGalleryPreloader.Preview boundPreview;

    ShitTokCreatorSwipePreview(Activity activity) {
        super(activity);
        this.activity = activity;
        setBackgroundColor(Color.BLACK);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);

        shell = new LinearLayout(activity);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(Color.BLACK);
        addView(shell, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(6), dp(8), dp(6));
        top.setBackgroundColor(Color.BLACK);

        TextView back = text("‹", 34, Color.WHITE);
        back.setGravity(Gravity.CENTER);
        top.addView(back, new LinearLayout.LayoutParams(dp(48), dp(52)));

        TextView headingView = text("OnlyFap", 20, Color.WHITE);
        headingView.setTypeface(null, android.graphics.Typeface.BOLD);
        heading = headingView;
        top.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView moreView = text("⋮", 28, Color.rgb(220, 220, 226));
        moreView.setGravity(Gravity.CENTER);
        more = moreView;
        top.addView(more, new LinearLayout.LayoutParams(dp(48), dp(52)));
        shell.addView(top, new LinearLayout.LayoutParams(-1, dp(64)));
        top.setTag("album_toolbar");
        TextView galleryBack = text("‹", 34, Color.WHITE);
        galleryBack.setGravity(Gravity.CENTER);
        galleryBack.setBackground(BrowseUi.rounded(activity, Color.argb(190, 12, 14, 18), 24));
        FrameLayout.LayoutParams backParams = new FrameLayout.LayoutParams(dp(48), dp(48),
                Gravity.TOP | Gravity.START);
        backParams.topMargin = dp(4);
        backParams.setMarginStart(dp(8));
        addView(galleryBack, backParams);
        backOverlay = galleryBack;

        profileSlot = new FrameLayout(activity);
        shell.addView(profileSlot, new LinearLayout.LayoutParams(-1, dp(CreatorProfileHeader.HERO_HEIGHT_DP)));
        albumSlot = new FrameLayout(activity);
        albumSlot.setVisibility(View.GONE);
        shell.addView(albumSlot, new LinearLayout.LayoutParams(-1, -2));

        tabs = new TabLayout(activity);
        tabs.setBackgroundColor(Color.BLACK);
        tabs.setSelectedTabIndicatorColor(AppearanceTheme.accent(activity));
        tabs.setTabTextColors(Color.rgb(174, 174, 182), AppearanceTheme.accent(activity));
        tabs.setTabMode(TabLayout.MODE_FIXED);
        tabs.setTabGravity(TabLayout.GRAVITY_FILL);
        shell.addView(tabs, new LinearLayout.LayoutParams(-1, dp(48)));

        tabs.addTab(tabs.newTab().setText("All"));
        tabs.addTab(tabs.newTab().setText("Pictures"));
        tabs.addTab(tabs.newTab().setText("Videos"));

        adapter = new BunkrGalleryAdapter(
                activity,
                new BunkrGalleryAdapter.Listener() {
                    @Override
                    public void onOpen(
                            int position,
                            NativeContentItem item,
                            View transitionAnchor
                    ) {
                    }

                    @Override
                    public void onLongPress(NativeContentItem item, View anchor) {
                    }
                },
                true
        );

        gallery = new RecyclerView(activity);
        gallery.setBackgroundColor(Color.BLACK);
        gallery.setClipToPadding(false);
        gallery.setPadding(0, dp(5), 0, dp(18));
        gallery.setItemAnimator(null);
        adapter.setSwipePreviewFiles(java.util.Collections.emptyMap());
        adapter.setWideLandscapeRows(true);
        adapter.setGridColumns(creatorColumns());
        gallery.setAdapter(adapter);
        gallery.setLayoutManager(new StaggeredGridLayoutManager(
                creatorColumns(),
                StaggeredGridLayoutManager.VERTICAL
        ));
        gallery.setNestedScrollingEnabled(false);
        FrameLayout galleryHost = new FrameLayout(activity);
        galleryHost.addView(gallery, new FrameLayout.LayoutParams(-1, -1));
        gallerySkeleton = new CreatorGallerySkeleton(activity);
        galleryHost.addView(gallerySkeleton, new FrameLayout.LayoutParams(-1, -1));
        galleryLoading = new ZeroChillLoadingView(activity, "Loading gallery...", true);
        FrameLayout.LayoutParams loadingParams = new FrameLayout.LayoutParams(dp(160), dp(132));
        loadingParams.gravity = Gravity.CENTER;
        galleryHost.addView(galleryLoading, loadingParams);
        galleryLoading.setVisibility(View.GONE);
        adapter.setSwipePreviewArtworkListener(() -> {
            if (!albumMode) galleryLoading.setVisibility(View.GONE);
        });
        shell.addView(galleryHost, new LinearLayout.LayoutParams(-1, 0, 1f));
    }

    void showCreator(CreatorGallerySpec spec, ShitTokCreatorGalleryPreloader.Preview prepared) {
        bindCreator(spec, prepared);
        setVisibility(View.VISIBLE);
    }

    void bindCreator(CreatorGallerySpec spec, ShitTokCreatorGalleryPreloader.Preview prepared) {
        boolean same = !albumMode && spec.sessionKey.equals(currentCreator);
        if (same && prepared == boundPreview) return;
        showCreatorChrome();
        if (!same) {
            currentCreator = spec.sessionKey;
            profileSlot.removeAllViews();
            CreatorProfileHeader profile = new CreatorProfileHeader(activity, spec.item.title,
                    spec.query, spec.profileHint, spec.cacheKey, spec.aliases, true);
            profile.bindShare();
            profileSlot.addView(profile, new FrameLayout.LayoutParams(-1, -1));
        }
        boundPreview = prepared;
        currentSessionId = prepared == null ? "" : prepared.sessionId;
        boolean empty = prepared == null || prepared.tiles.isEmpty();
        adapter.setHandoffArtwork(empty ? java.util.Collections.emptyMap() : prepared.artwork);
        if (profileSlot.getChildCount() > 0)
            ((CreatorProfileHeader) profileSlot.getChildAt(0)).seedSwipeBanner(prepared);
        adapter.setSwipePreviewFiles(empty ? java.util.Collections.emptyMap() : prepared.files);
        adapter.replace(empty ? java.util.Collections.emptyList() : prepared.tiles, false);
        setTab(0, "All", empty ? 0 : prepared.all);
        setTab(1, "Pictures", empty ? 0 : prepared.pictures);
        setTab(2, "Videos", empty ? 0 : prepared.videos);
        gallerySkeleton.setVisibility(empty ? View.VISIBLE : View.GONE);
        galleryLoading.setVisibility(empty || prepared.artwork.isEmpty() ? View.VISIBLE : View.GONE);
        if (!same) gallery.scrollToPosition(0);
    }

    ShitTokCreatorGalleryPreloader.Preview prepared() { return boundPreview; }

    String sessionId() { return currentSessionId; }
    boolean matches(CreatorGallerySpec spec) { return !albumMode && spec.sessionKey.equals(currentCreator); }

    void showEromeAlbum(String title, String uploader) {
        albumMode = true;
        boundPreview = null;
        currentSessionId = "";
        findViewWithTag("album_toolbar").setVisibility(View.VISIBLE);
        backOverlay.setVisibility(View.GONE);
        currentCreator = "";
        heading.setText("Album");
        more.setVisibility(View.GONE);
        profileSlot.setVisibility(View.GONE);
        tabs.setVisibility(View.GONE);
        albumSlot.setVisibility(View.VISIBLE);
        albumSlot.removeAllViews();
        albumSlot.addView(albumCard(clean(title), clean(uploader)));
        adapter.replace(new ArrayList<>(), false);
        gallerySkeleton.setVisibility(View.VISIBLE);
        galleryLoading.setVisibility(View.VISIBLE);
        setVisibility(View.VISIBLE);
    }

    private void showCreatorChrome() {
        albumMode = false;
        findViewWithTag("album_toolbar").setVisibility(View.GONE);
        backOverlay.setVisibility(View.VISIBLE);
        profileSlot.setVisibility(View.VISIBLE);
        tabs.setVisibility(View.VISIBLE);
        albumSlot.setVisibility(View.GONE);
    }

    private View albumCard(String title, String uploader) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(8), dp(16), dp(8));
        View cover = new View(activity);
        cover.setBackgroundColor(Color.rgb(25, 27, 31));
        row.addView(cover, new LinearLayout.LayoutParams(dp(88), dp(100)));
        LinearLayout copy = new LinearLayout(activity);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(12), 0, 0, 0);
        TextView kind = text("ALBUM", 11, AppearanceTheme.accent(activity));
        kind.setTypeface(null, android.graphics.Typeface.BOLD);
        copy.addView(kind);
        TextView name = text(title.isEmpty() ? "Erome album" : title, 17, Color.WHITE);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setMaxLines(3);
        copy.addView(name);
        if (!uploader.isEmpty()) {
            TextView by = text(uploader, 12, Color.rgb(180, 180, 190));
            by.setSingleLine(true);
            copy.addView(by);
        }
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        return row;
    }

    private void setTab(int index, String label, int count) {
        TabLayout.Tab tab = tabs.getTabAt(index);
        if (tab != null) tab.setText(count > 0 ? label + "  " + count : label);
    }

    private int creatorColumns() {
        Configuration config = getResources().getConfiguration();
        String size = config.screenWidthDp >= 600 ? "tablet" : "phone";
        String orientation = config.orientation == Configuration.ORIENTATION_LANDSCAPE
                ? "wide"
                : "tall";
        int fallback = config.orientation == Configuration.ORIENTATION_LANDSCAPE
                ? (config.screenWidthDp >= 900 ? 7 : 5)
                : (config.screenWidthDp >= 600 ? 4 : 2);
        int minimum = config.screenWidthDp >= 600 ? 3 : 2;
        int maximum = config.screenWidthDp >= 900 ? 8
                : config.screenWidthDp >= 600 ? 7
                : config.orientation == Configuration.ORIENTATION_LANDSCAPE ? 7 : 5;
        int saved = activity.getSharedPreferences("app_prefs", Activity.MODE_PRIVATE)
                .getInt("creator_gallery_columns_" + size + "_" + orientation, fallback);
        return Math.max(minimum, Math.min(maximum, saved));
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
