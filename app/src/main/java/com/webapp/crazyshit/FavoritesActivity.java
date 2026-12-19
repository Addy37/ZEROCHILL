package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Dedicated Library section destination.
 *
 * The Library hub chooses Continue Watching, History, or Watch Later before launching this screen.
 * ViewPager2 remains as the compatibility container, but user paging is disabled so each launch
 * behaves as a standalone destination.
 */
public class FavoritesActivity extends Activity {
    public static final String EXTRA_SELECTED_URL = "selected_url";
    public static final String EXTRA_SELECTED_TITLE = "selected_title";
    public static final String EXTRA_SELECTED_TAB = "selected_tab";
    public static final String EXTRA_MEDIA_FAVORITES = "media_favorites";
    private boolean mediaFavorites;
    public static final String EXTRA_COLLECTION_ID = "collection_id";
    static final String EXTRA_PICK_COVER = "library_pick_collection_cover";

    static Intent collection(Activity host, String id) {
        return new Intent(host, FavoritesActivity.class)
                .putExtra(EXTRA_START_TAB, START_WATCH_LATER)
                .putExtra(EXTRA_MEDIA_FAVORITES, true)
                .putExtra(EXTRA_COLLECTION_ID, id);
    }

    private String collectionId = "", collectionName = "", mediaType = "All";
    private boolean choosingCover, canChooseCover, firstEntry;
    private int restoredScroll = -1;
    private int collectionColumns = 2;
    private boolean oldestFirst;
    private LibraryDestinationChrome.SearchController inlineSearch;
    private TextView sectionHeading;
    private android.view.ScaleGestureDetector collectionScale;
    private boolean collectionGesture;
    private float collectionScaleFactor = 1f;
    public static final String EXTRA_START_TAB = "start_tab";
    public static final int START_CONTINUE = 0;
    public static final int START_HISTORY = 1;
    public static final int START_WATCH_LATER = 2;

    private static final int TAB_CONTINUE = 0;
    private static final int TAB_HISTORY = 1;
    private static final int TAB_WATCH_LATER = 2;
    private static final int PAGE_COUNT = 3;
    private static final String SITE = "https://crazyshit.com/";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";

    private final LinearLayout[] listContainers = new LinearLayout[PAGE_COUNT];
    private final View[] pageViews = new View[PAGE_COUNT];
    private TextView clearAction;
    private EditText input;
    private TextView count;
    private ViewPager2 pager;
    private final ScrollView[] sectionScroll = new ScrollView[PAGE_COUNT];
    private final int[] savedScroll = new int[PAGE_COUNT];
    private int tab = TAB_CONTINUE;
    private String sourceFilter = "All";
    private HorizontalScrollView chipScroll;
    private LinearLayout sourceChips;

    private final Map<String, List<ImageView>> thumbnailTargets = new HashMap<>();
    private final Map<String, String> resolvedThumbnails = new HashMap<>();
    private final Map<String, Boolean> portraitThumbnails = new HashMap<>();
    private LibraryMixedMediaGrid activeMixedGrid;
    private CollectionArtwork collectionArtwork;
    private CollectionOriginRecovery collectionOrigins;
    private Runnable refreshOriginMenu;
    private final Set<String> requestedThumbnails = new HashSet<>();
    private RenderedThumbnailResolver[] thumbnailResolvers;
    private int resolverCursor;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LibraryDestinationChrome.prepareWindow(this);
        LibraryPrivacy.protectDestination(this);
        tab = getIntent() == null
                ? TAB_CONTINUE
                : getIntent().getIntExtra(EXTRA_START_TAB, TAB_CONTINUE);
        mediaFavorites = getIntent() != null && getIntent().getBooleanExtra(EXTRA_MEDIA_FAVORITES, false);
        if (tab < TAB_CONTINUE || tab > TAB_WATCH_LATER) tab = TAB_CONTINUE;
        String requestedCollection = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_COLLECTION_ID);
        collectionId = requestedCollection == null ? "" : requestedCollection;
        if (state != null) {
            mediaType = state.getString("media_type", "All");
            restoredScroll = state.getInt("list_scroll", -1);
        }
        if (!collectionId.isEmpty()) {
            collectionOrigins = new CollectionOriginRecovery(this);
            MediaCollectionStore.Group group = MediaCollectionStore.find(this, collectionId);
            collectionName = group == null ? "Collection" : group.name;
            choosingCover = state != null ? state.getBoolean("choosing_cover")
                    : getIntent().getBooleanExtra(EXTRA_PICK_COVER, false);
            firstEntry = state == null;
            mediaFavorites = true;
            tab = TAB_WATCH_LATER;
        }
        {
            if (state != null) oldestFirst = state.getBoolean("oldest_first");
            if (state != null) collectionColumns = Math.max(2, Math.min(5, state.getInt("collection_columns", 2)));
            collectionScale = new android.view.ScaleGestureDetector(this,
                    new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override public boolean onScaleBegin(android.view.ScaleGestureDetector detector) {
                            collectionScaleFactor = 1f; return true;
                        }
                        @Override public boolean onScale(android.view.ScaleGestureDetector detector) {
                            collectionScaleFactor *= detector.getScaleFactor(); return true;
                        }
                        @Override public void onScaleEnd(android.view.ScaleGestureDetector detector) {
                            int next = Math.max(2, Math.min(5, collectionColumns
                                    + (collectionScaleFactor < .80f ? 1 : collectionScaleFactor > 1.25f ? -1 : 0)));
                            if (next != collectionColumns) {
                                collectionColumns = next;
                                renderAllPages();
                            }
                        }
                    });
            collectionScale.setQuickScaleEnabled(false);
        }
        thumbnailResolvers = new RenderedThumbnailResolver[] {
                new RenderedThumbnailResolver(this, this::onThumbnailResolved, false),
                new RenderedThumbnailResolver(this, this::onThumbnailResolved, false)
        };
        buildUi();
        if (state != null && input != null) {
            input.setText(state.getString("query", ""));
            input.setSelection(input.length());
            sourceFilter = state.getString("source_filter", "All");
            inlineSearch.restore(state);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        for (RenderedThumbnailResolver resolver : thumbnailResolvers) resolver.setActive(true);
        renderAllPages();
        if (firstEntry && ZeroChillMotion.animationsEnabled(this)) {
            View body = listContainers[tab];
            body.setTranslationY(dp(10));
            body.animate().translationY(0).setDuration(ZeroChillMotion.STANDARD_MS)
                    .setInterpolator(ZeroChillMotion.EASE_OUT).start();
        }
        firstEntry = false;
    }

    @Override protected void onPause() {
        clearCollectionArtwork();
        for (RenderedThumbnailResolver resolver : thumbnailResolvers) resolver.setActive(false);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (collectionOrigins != null) collectionOrigins.close();
        refreshOriginMenu = null;
        clearCollectionArtwork();
        if (activeMixedGrid != null) activeMixedGrid.dispose();
        for (RenderedThumbnailResolver resolver : thumbnailResolvers) resolver.close();
        for (List<ImageView> targets : thumbnailTargets.values())
            for (ImageView image : targets) Glide.with(image).clear(image);
        thumbnailTargets.clear();
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putString("query", searchQuery());
        state.putInt("collection_columns", collectionColumns);
        state.putBoolean("oldest_first", oldestFirst);
        inlineSearch.save(state);
        state.putString("source_filter", sourceFilter);
        state.putString("media_type", mediaType);
        state.putBoolean("choosing_cover", choosingCover);
        state.putInt("list_scroll", sectionScroll[tab].getScrollY());
        super.onSaveInstanceState(state);
    }

    private void buildUi() {
        LinearLayout root = BrowseUi.screen(this);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        TextView back = SecondaryScreenChrome.iconAction(this,
                R.drawable.ic_player_back, "Back", false, v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = BrowseUi.text(this, sectionTitle(), 20, Color.WHITE);
        sectionHeading = title;
        title.setContentDescription(sectionTitle() + " section");
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        clearAction = SecondaryScreenChrome.iconAction(this,
                R.drawable.ic_more_overflow, "Section options", false, this::showSectionMenu);
        header.addView(clearAction, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LibraryDestinationChrome.attachHeader(root, header, title);

        input = new ZeroChillEditText(this);
        input.setHint("Search " + sectionTitle());
        inlineSearch = LibraryDestinationChrome.attachInlineSearch(this, header, title, input);
        back.setOnClickListener(v -> onBackPressed());

        count = BrowseUi.text(this, "", 12, BrowseUi.MUTED);
        count.setPadding(dp(16), dp(4), dp(16), dp(8));
        int sectionIcon = tab == TAB_CONTINUE ? R.drawable.ic_player_play
                : tab == TAB_HISTORY ? R.drawable.ic_library_history
                : !collectionId.isEmpty() ? R.drawable.ic_more_library
                : mediaFavorites ? R.drawable.ic_action_heart_filled : R.drawable.ic_shittok_rail_bookmark_filled;
        LibraryDestinationChrome.attachSummary(root, count, sectionIcon, () -> {
            ZeroChillUi.tap(count);
            oldestFirst = !oldestFirst; renderAllPages();
            ZeroChillToast.makeText(this, oldestFirst ? "Oldest first" : "Recent first", ZeroChillToast.LENGTH_SHORT).show();
        }, () -> { collectionColumns = LibraryGridGesture.next(collectionColumns); renderAllPages(); });

        HorizontalScrollView chips = new HorizontalScrollView(this);
        chips.setHorizontalScrollBarEnabled(false);
        chips.setVisibility(View.GONE);
        sourceChips = new LinearLayout(this);
        sourceChips.setOrientation(LinearLayout.HORIZONTAL);
        sourceChips.setPadding(dp(12), 0, dp(12), dp(4));
        chips.addView(sourceChips, new HorizontalScrollView.LayoutParams(-2, -2));
        chipScroll = chips;
        root.addView(chips, new LinearLayout.LayoutParams(-1, -2));

        for (int i = 0; i < PAGE_COUNT; i++) pageViews[i] = buildPage(i);

        pager = new ViewPager2(this);
        pager.setOrientation(ViewPager2.ORIENTATION_HORIZONTAL);
        pager.setUserInputEnabled(false);
        pager.setOffscreenPageLimit(PAGE_COUNT - 1);
        pager.setAdapter(new LibraryPagerAdapter());
        pager.setCurrentItem(tab, false);
        root.addView(pager, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        input.addTextChangedListener(BrowseUi.onText(value -> renderAllPages()));
        getWindow().setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                        | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        );
    }

    private View buildPage(int index) {
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(Color.BLACK);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        sectionScroll[index] = scroll;
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(12), dp(2), dp(12), dp(24));
        listContainers[index] = list;
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        page.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        return page;
    }

    @Override public void onBackPressed() {
        if (inlineSearch != null && inlineSearch.close()) return;
        if (choosingCover && !getIntent().getBooleanExtra(EXTRA_PICK_COVER, false)) {
            pickCover(false);
            return;
        }
        super.onBackPressed();
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        if (collectionScale == null) return super.dispatchTouchEvent(event);
        int action = event.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_POINTER_DOWN && !collectionGesture) {
            collectionGesture = true;
            android.view.MotionEvent cancel = android.view.MotionEvent.obtain(event);
            cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
        }
        collectionScale.onTouchEvent(event);
        if (collectionGesture) {
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL)
                collectionGesture = false;
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    private String sectionTitle() {
        if (choosingCover) return "Choose cover";
        if (!collectionId.isEmpty()) return collectionName;
        if (tab == TAB_HISTORY) return "History";
        if (tab == TAB_WATCH_LATER) return mediaFavorites ? "Favorites" : "Watch Later";
        return "Continue Watching";
    }


    private void clearCollectionArtwork() {
        if (collectionArtwork != null) collectionArtwork.close();
        collectionArtwork = null;
    }

    private void renderAllPages() {
        clearCollectionArtwork();
        for (int i = 0; i < PAGE_COUNT; i++) {
            if (sectionScroll[i] != null) savedScroll[i] = sectionScroll[i].getScrollY();
        }
        if (activeMixedGrid != null) {
            activeMixedGrid.dispose();
            activeMixedGrid = null;
        }
        for (List<ImageView> targets : thumbnailTargets.values())
            for (ImageView image : targets) Glide.with(image).clear(image);
        thumbnailTargets.clear();
        for (LinearLayout list : listContainers) {
            if (list != null) list.removeAllViews();
        }
        if (tab == TAB_HISTORY) {
            renderHistory(listContainers[TAB_HISTORY], false);
        } else if (tab == TAB_WATCH_LATER) {
            renderWatchLater(listContainers[TAB_WATCH_LATER]);
        } else {
            renderHistory(listContainers[TAB_CONTINUE], true);
        }
        int restore = tab;
        int y = restoredScroll >= 0 ? restoredScroll : savedScroll[restore];
        restoredScroll = -1;
        if (y > 0 && sectionScroll[restore] != null) {
            sectionScroll[restore].post(() -> sectionScroll[restore].scrollTo(0, y));
        }
    }

    private void renderHistory(LinearLayout target, boolean continueOnly) {
        if (target == null) return;
        if (continueOnly) hideSourceChips();
        List<PlaybackHistoryStore.Item> allItems = continueOnly
                ? PlaybackHistoryStore.continueWatching(this)
                : PlaybackHistoryStore.load(this);
        if (continueOnly) allItems.removeIf(item -> !LibraryResume.visible(this, item));

        String query = searchQuery();
        List<PlaybackHistoryStore.Item> items = new ArrayList<>();
        LinkedHashSet<String> sources = new LinkedHashSet<>();
        for (PlaybackHistoryStore.Item item : allItems) {
            if (!LibrarySearch.matches(
                    query,
                    item.title,
                    item.content == null ? "" : OnlyFapVideoMetadata.displayTitle(item.content),
                    item.pageUrl,
                    item.fromShows ? "shows" : ""
            )) continue;
            items.add(item);
            sources.add(LibraryBrowseGroups.sourceLabel(item.pageUrl));
        }
        if (!continueOnly) {
            bindSourceChips(sources);
            if (!"All".equals(sourceFilter)) {
                items.removeIf(item -> !sourceFilter.equals(LibraryBrowseGroups.sourceLabel(item.pageUrl)));
            }
        }
        items.sort((a, b) -> oldestFirst ? Long.compare(a.lastWatched, b.lastWatched)
                : Long.compare(b.lastWatched, a.lastWatched));
        updateCount(items.size(), allItems.size(), continueOnly ? "In progress" : oldestFirst ? "Oldest first" : "Recent first");
        if (!continueOnly && count != null && !"All".equals(sourceFilter)
                && LibrarySearch.normalize(query).isEmpty()) {
            String noun = items.size() == 1 ? "item" : "items";
            count.setText(items.size() + " " + noun + " · " + sourceFilter);
        }

        if (allItems.isEmpty()) {
            showEmpty(
                    target,
                    continueOnly ? "Nothing to continue" : "No watch history yet",
                    continueOnly
                            ? "Videos watched for at least 30 seconds appear here until they're nearly finished."
                            : "Videos you watch in the native player will appear here."
            );
            return;
        }
        if (items.isEmpty()) {
            showEmpty(target, "No matching videos", "Try a different title, source, or keyword.");
            return;
        }

        if (continueOnly) {
            List<View> cards = new ArrayList<>();
            List<String> keys = new ArrayList<>();
            for (PlaybackHistoryStore.Item item : items) {
                rememberPoster(item);
                cards.add(makeHistoryCard(item, true));
                keys.add(item.pageUrl);
            }
            addMixedGallery(target, cards, keys);
            return;
        }

        long now = System.currentTimeMillis();
        LinkedHashMap<String, List<PlaybackHistoryStore.Item>> groups = new LinkedHashMap<>();
        for (String bucket : LibraryBrowseGroups.DATE_ORDER) groups.put(bucket, new ArrayList<>());
        for (PlaybackHistoryStore.Item item : items) {
            rememberPoster(item);
            groups.get(LibraryBrowseGroups.dateBucket(item.lastWatched, now)).add(item);
        }
        for (String bucket : dateOrder()) {
            List<View> cards = new ArrayList<>();
            for (PlaybackHistoryStore.Item item : groups.get(bucket)) cards.add(makeUniformHistoryCard(item));
            addUniformSection(target, bucket, cards);
        }
    }

    private void rememberPoster(PlaybackHistoryStore.Item item) {
        if (item.posterUrl != null && !item.posterUrl.isEmpty()
                && !resolvedThumbnails.containsKey(item.pageUrl))
            resolvedThumbnails.put(item.pageUrl, item.posterUrl);
    }

    private View makeHistoryCard(PlaybackHistoryStore.Item item, boolean continueOnly) {
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setClickable(true);
        wrapper.setFocusable(true);
        wrapper.setContentDescription((continueOnly ? "Continue watching " : "History item ") + item.title);
        wrapper.setOnClickListener(v -> LibraryPlayback.openSaved(this,
                item.content != null ? item.content
                        : OnlyFapVideoMetadata.basic(item.title, item.pageUrl, item.posterUrl),
                item.complete ? 0L : item.positionMs, true));
        ZeroChillMotion.installPressFeedback(wrapper);

        LibraryAspectMediaCard card = new LibraryAspectMediaCard(this);
        card.setCardBackgroundColor(UiPalette.SURFACE);
        card.setCardElevation(0f);
        LibraryDestinationChrome.styleMediaCard(this, card);
        card.setRadius(dp(10));
        card.setPreventCornerOverlap(false);
        card.setUseCompatPadding(false);

        FrameLayout media = new FrameLayout(this);
        card.addView(media, new MaterialCardView.LayoutParams(-1, -1));
        media.addView(makeThumbnail(item.pageUrl), new FrameLayout.LayoutParams(-1, -1));

        View shade = new View(this);
        shade.setBackground(bottomShade());
        media.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        TextView title = text(OnlyFapVideoMetadata.displayTitle(item.content == null
                ? OnlyFapVideoMetadata.basic(item.title, item.pageUrl, item.posterUrl) : item.content), 13, Color.WHITE);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams titleParams =
                new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        titleParams.setMargins(dp(10), 0, dp(34), dp(11));
        media.addView(title, titleParams);

        if (!item.complete && item.durationMs > 0L) {
            long remainingMs = Math.max(0L, item.durationMs - item.positionMs);
            TextView remaining = overlayPill(formatTime(remainingMs) + " left");
            FrameLayout.LayoutParams remainingParams =
                    new FrameLayout.LayoutParams(-2, dp(24), Gravity.TOP | Gravity.START);
            remainingParams.setMargins(dp(8), dp(8), 0, 0);
            media.addView(remaining, remainingParams);

            addWatchProgress(media, item.progressPercent());
        }

        TextView more = LibraryOverlayActionCard.overflow(this, "Options for " + item.title);
        more.setOnClickListener(v -> showHistoryMenu(v, item, continueOnly));

        wrapper.addView(card, new LinearLayout.LayoutParams(-1, -2));

        String meta;
        if (continueOnly) {
            meta = item.durationMs > 0L
                    ? item.progressPercent() + "% watched"
                    : formatTime(item.positionMs) + " watched";
        } else {
            meta = item.lastWatched > 0L
                    ? (item.complete ? "Watched " : "Resume · ") + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                    .format(new Date(item.lastWatched))
                    : "Watched";
        }
        TextView detail = text(meta, 12, item.complete ? AppearanceTheme.secondaryText(this)
                : androidx.core.graphics.ColorUtils.blendARGB(AppearanceTheme.accent(this), Color.WHITE, .38f));
        detail.setMaxLines(1);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
        detailParams.setMargins(dp(3), dp(6), dp(3), dp(2));
        wrapper.addView(detail, detailParams);
        return LibraryOverlayActionCard.wrap(this, wrapper, more);
    }

    private View makeUniformHistoryCard(PlaybackHistoryStore.Item item) {
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setClickable(true);
        wrapper.setFocusable(true);
        wrapper.setBackground(LibraryDestinationChrome.panel(this, 14, false));
        wrapper.setContentDescription("History item " + item.title);
        wrapper.setOnClickListener(v -> LibraryPlayback.openSaved(this,
                item.content != null ? item.content
                        : OnlyFapVideoMetadata.basic(item.title, item.pageUrl, item.posterUrl),
                item.complete ? 0L : item.positionMs, true));
        ZeroChillMotion.installPressFeedback(wrapper);

        MaterialCardView card = uniformMediaCard();
        FrameLayout media = new FrameLayout(this);
        card.addView(media, new MaterialCardView.LayoutParams(-1, -1));
        FrameLayout thumb = makeThumbnail(item.pageUrl);
        thumb.getChildAt(1).setVisibility(View.GONE);
        media.addView(thumb, new FrameLayout.LayoutParams(-1, -1));
        if (collectionColumns <= 3) addBadge(media, item.complete ? "Watched"
                : item.durationMs > item.positionMs && item.positionMs > 0
                ? formatTime(item.durationMs - item.positionMs) + " left" : "Play");
        if (!item.complete && item.durationMs > 0L) {
            addWatchProgress(media, item.progressPercent());
        }
        wrapper.addView(card, new LinearLayout.LayoutParams(-1, -2));

        TextView title = captionTitle(historyTitle(item));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.setMargins(dp(9), dp(8), dp(9), 0);
        wrapper.addView(title, titleParams);

        String meta = item.lastWatched > 0L
                ? (item.complete ? "Watched " : "Resume · ") + LibraryDestinationChrome.compactDate(item.lastWatched, System.currentTimeMillis())
                : "Watched";
        TextView detail = text(meta, 12, item.complete ? AppearanceTheme.secondaryText(this)
                : androidx.core.graphics.ColorUtils.blendARGB(AppearanceTheme.accent(this), Color.WHITE, .38f));
        detail.setMaxLines(1);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
        detailParams.setMargins(dp(9), dp(3), dp(9), dp(10));
        wrapper.addView(detail, detailParams);

        TextView more = LibraryOverlayActionCard.overflow(this, "Options for " + item.title);
        more.setOnClickListener(v -> showHistoryMenu(v, item, false));
        return LibraryOverlayActionCard.wrap(this, wrapper, more);
    }

    private void addBadge(FrameLayout media, String label) {
        TextView badge = overlayPill(label);
        badge.setSingleLine(true);
        badge.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        lp.setMargins(dp(8), 0, dp(6), dp(12));
        badge.setMinimumHeight(dp(24));
        media.addView(badge, lp);
    }

    private void addWatchProgress(FrameLayout media, int percent) {
        // Use the actual measured tile width at every grid density.
        View track = new View(this);
        track.setTag("library-watch-progress");
        android.graphics.drawable.ClipDrawable progress = new android.graphics.drawable.ClipDrawable(
                rounded(AppearanceTheme.accent(this), dp(2)), Gravity.START,
                android.graphics.drawable.ClipDrawable.HORIZONTAL);
        track.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                rounded(0x77ffffff, dp(2)), progress}));
        progress.setLevel(Math.max(0, Math.min(100, percent)) * 100);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1, dp(3), Gravity.BOTTOM);
        params.setMargins(dp(8), 0, dp(8), dp(6));
        media.addView(track, params);
    }

    private String historyTitle(PlaybackHistoryStore.Item item) {
        NativeContentItem content = item.content != null ? item.content
                : OnlyFapVideoMetadata.basic(item.title, item.pageUrl, item.posterUrl);
        return LibraryBrowseGroups.readableTitle(content, item.title);
    }

    private void showHistoryMenu(View anchor, PlaybackHistoryStore.Item item, boolean continueOnly) {
        NativeContentItem content = item.content == null
                ? OnlyFapVideoMetadata.basic(item.title, item.pageUrl, item.posterUrl) : item.content;
        ShitTokShareSheet.open(this, content, null, SharedContentReference.fromHistory(item),
                VideoActionSheet.section("LIBRARY", VideoActionSheet.action(android.R.drawable.ic_menu_delete,
                        continueOnly ? "Remove from Continue Watching" : "Delete from history", "", () -> {
                            ZeroChillUi.tap(anchor);
                            if (continueOnly) LibraryResume.hide(this, item);
                            else PlaybackHistoryStore.remove(this, item.pageUrl);
                            renderAllPages();
                        })));
    }

    private void renderWatchLater(LinearLayout target) {
        if (target == null) return;
        if (collectionOrigins != null && !collectionOrigins.isCurrentOwner()) {
            collectionOrigins.close();
            refreshOriginMenu = null;
            collectionOrigins = new CollectionOriginRecovery(this);
        }
        List<FavoriteStore.Item> allItems = !collectionId.isEmpty() ? MediaCollectionStore.items(this, collectionId, true)
                : mediaFavorites ? FavoriteStore.mediaFavorites(this) : FavoriteStore.watchLater(this);
        canChooseCover = !collectionId.isEmpty() && allItems.stream().anyMatch(MediaCollectionStore::canCover);
        if (choosingCover) allItems.removeIf(item -> !MediaCollectionStore.canCover(item));
        String query = searchQuery();
        List<FavoriteStore.Item> items = new ArrayList<>();
        LinkedHashSet<String> sources = new LinkedHashSet<>();
        for (FavoriteStore.Item item : allItems) {
            if (!LibrarySearch.matches(query, item.title, item.url,
                    item.content == null ? "" : OnlyFapVideoMetadata.displayTitle(item.content))) continue;
            items.add(item);
            sources.add(LibraryBrowseGroups.sourceLabel(item.url));
        }
        List<String> types = new ArrayList<>();
        types.add("All");
        if (allItems.stream().anyMatch(FavoritesActivity::isPhoto)) types.add("Photos");
        if (allItems.stream().anyMatch(item -> !isPhoto(item) && !isAlbum(item))) types.add("Videos");
        if (allItems.stream().anyMatch(FavoritesActivity::isAlbum)) types.add("Albums");
        if (types.size() <= 2 || !types.contains(mediaType)) mediaType = "All";
        bindSourceChips(sources, types);
        if (!"All".equals(sourceFilter))
            items.removeIf(item -> !sourceFilter.equals(LibraryBrowseGroups.sourceLabel(item.url)));
        if (!"All".equals(mediaType))
            items.removeIf(item -> !mediaType.equals(isAlbum(item) ? "Albums" : isPhoto(item) ? "Photos" : "Videos"));
        items.sort((a, b) -> oldestFirst ? Long.compare(a.savedAt, b.savedAt) : Long.compare(b.savedAt, a.savedAt));
        updateCount(items.size(), allItems.size(), choosingCover ? "Tap a cover"
                : oldestFirst ? "Oldest first" : "Recent first");
        if (count != null && (!"All".equals(sourceFilter) || !"All".equals(mediaType))
                && LibrarySearch.normalize(query).isEmpty()) {
            String noun = items.size() == 1 ? "item" : "items";
            count.setText(items.size() + " " + noun + " · " + ("All".equals(sourceFilter) ? mediaType : sourceFilter));
        }

        if (allItems.isEmpty()) {
            if (choosingCover) {
                showEmpty(target, "No covers available", "Add a favorite with artwork to this collection.");
                return;
            }
            showEmpty(target, "Nothing saved yet", !collectionId.isEmpty()
                    ? "Long-press a media favorite button and choose this collection."
                    : mediaFavorites ? "Long-press a gallery item and choose Favorite." : "Long-press a video card and choose Save to Watch Later.");
            return;
        }
        if (items.isEmpty()) {
            showEmpty(target, "No matching items", "Try another filter or search.");
            return;
        }

        if (!collectionId.isEmpty()) {
            collectionArtwork = new CollectionArtwork(this, sectionScroll[tab],
                    resolvedThumbnails, this::updateThumbnailOrientation, collectionOrigins);
            collectionOrigins.bind(allItems, () -> {
                if (collectionArtwork != null) collectionArtwork.refreshOrigins();
                if (refreshOriginMenu != null) refreshOriginMenu.run();
            });
            List<View> cards = new ArrayList<>();
            List<String> keys = new ArrayList<>();
            for (FavoriteStore.Item item : items) {
                if (!portraitThumbnails.containsKey(item.url))
                    portraitThumbnails.put(item.url, item.content == null || item.content.aspectRatioHint <= 1f);
                cards.add(makeWatchLaterCard(item));
                keys.add(item.url);
            }
            addMixedGallery(target, cards, keys);
            return;
        }

        long now = System.currentTimeMillis();
        LinkedHashMap<String, List<FavoriteStore.Item>> groups = new LinkedHashMap<>();
        for (String bucket : LibraryBrowseGroups.DATE_ORDER) groups.put(bucket, new ArrayList<>());
        for (FavoriteStore.Item item : items) {
            groups.get(LibraryBrowseGroups.dateBucket(item.savedAt, now)).add(item);
        }
        for (String bucket : dateOrder()) {
            List<View> cards = new ArrayList<>();
            for (FavoriteStore.Item item : groups.get(bucket)) cards.add(makeWatchLaterCard(item));
            addUniformSection(target, bucket, cards);
        }
    }

    private View makeWatchLaterCard(FavoriteStore.Item item) {
        boolean album = isAlbum(item);
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setClickable(true);
        wrapper.setFocusable(true);
        if (!collectionId.isEmpty()) wrapper.setPadding(dp(2), 0, dp(2), 0);
        else wrapper.setBackground(LibraryDestinationChrome.panel(this, 14, false));
        wrapper.setContentDescription((choosingCover ? "Use cover " : album ? AlbumBookmarks.label(item) + " "
                : mediaFavorites ? "Favorite " : "Watch Later ") + item.title);
        wrapper.setOnClickListener(v -> {
            if (choosingCover) {
                applyCover(item);
                return;
            }
            if (album) {
                LibraryPlayback.open(this, item.content, -1L);
                return;
            }
            if (item.content != null && (mediaFavorites || PawchiveRepository.isDirectMedia(item.url)
                    || LibraryPlayback.route(item.content) == LibraryPlayback.Route.GALLERY)) {
                LibraryPlayback.openSaved(this, item);
                return;
            }
            NativeContentItem content = item.content != null ? item.content
                    : OnlyFapVideoMetadata.basic(item.title, item.url, "");
            LibraryPlayback.openSaved(this, content, -1L, false);
        });
        ZeroChillMotion.installPressFeedback(wrapper);

        MaterialCardView card = uniformMediaCard();
        FrameLayout media = new FrameLayout(this);
        card.addView(media, new MaterialCardView.LayoutParams(-1, -1));
        boolean retired = WikiFeetRepository.isRetiredItem(item.content)
                || WikiFeetRepository.isRetiredPageUrl(item.url);
        FrameLayout thumbnail;
        android.widget.TextView providerBadge = collectionOrigins == null ? null
                : CollectionOriginActions.addBadge(media, CollectionOrigin.provider(item), collectionColumns);
        TextView originCaption = collectionOrigins == null || choosingCover || album || retired ? null
                : text("", collectionColumns >= 4 ? 11 : 12, AppearanceTheme.secondaryText(this));
        if (collectionArtwork != null && !retired) {
            thumbnail = makeThumbnail("");
            collectionArtwork.bind((ImageView) thumbnail.getChildAt(0), CollectionOrigin.content(item), item,
                    choosingCover ? null : origin ->
                            CollectionOriginActions.showCardOrigin(item, origin, providerBadge, originCaption));
        } else {
            if (!retired && item.content != null && !item.content.imageUrl.isEmpty())
                resolvedThumbnails.put(item.url, item.content.imageUrl);
            thumbnail = makeThumbnail(retired ? "" : item.url, WikiFeetRepository.imageReferer(item.content));
        }
        if ((album || item.content != null && item.content.isImage()) && thumbnail.getChildCount() > 1)
            thumbnail.getChildAt(1).setVisibility(View.GONE);
        media.addView(thumbnail, 0, new FrameLayout.LayoutParams(-1, -1));
        if (album && collectionOrigins == null) {
            addBadge(media, AlbumBookmarks.label(item));
        } else if (collectionId.isEmpty() && collectionColumns <= 3) {
            thumbnail.getChildAt(1).setVisibility(View.GONE);
            String source = LibraryMedia.source(item.content != null ? item.content
                    : OnlyFapVideoMetadata.basic(item.title, item.url, ""), false);
            addBadge(media, isPhoto(item) ? "Photo" : source.isEmpty() ? "Video" : source);
        }
        wrapper.addView(card, new LinearLayout.LayoutParams(-1, -2));

        String label = album ? item.title : LibraryBrowseGroups.readableTitle(item.content == null
                ? OnlyFapVideoMetadata.basic(item.title, item.url, "") : item.content, item.title);
        TextView title = captionTitle(label);
        LinearLayout caption = new LinearLayout(this);
        caption.setOrientation(LinearLayout.VERTICAL);
        int inset = collectionId.isEmpty() ? dp(9) : dp(2);
        caption.setPadding(inset, dp(8), inset, dp(10));
        caption.addView(title, new LinearLayout.LayoutParams(-1, -2));
        if (originCaption != null) {
            // Reserve one line so local recovery never moves the card or its touch targets.
            originCaption.setLines(1);
            originCaption.setEllipsize(TextUtils.TruncateAt.END);
            caption.addView(originCaption, new LinearLayout.LayoutParams(-1, -2));
        }
        wrapper.addView(caption, new LinearLayout.LayoutParams(-1, -2));
        if (collectionOrigins == null && !choosingCover && mediaFavorites && item.content != null && item.content.isImage()) {
            caption.setMinimumHeight(dp(48));
            caption.setFocusable(true);
            caption.setContentDescription("Open gallery for " + title.getText());
            caption.setOnClickListener(v -> SavedGalleryMedia.openCreator(this, item, v));
        }

        if (choosingCover) return wrapper;
        wrapper.setOnLongClickListener(v -> { showWatchLaterMenu(v, item); return true; });
        String date = item.savedAt > 0L
                ? "Saved " + LibraryDestinationChrome.compactDate(item.savedAt, System.currentTimeMillis())
                : "Saved";
        TextView saved = text(date, 12, AppearanceTheme.secondaryText(this));
        saved.setMaxLines(1);
        saved.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams savedParams = new LinearLayout.LayoutParams(-1, -2);
        savedParams.topMargin = dp(2);
        caption.addView(saved, savedParams);

        TextView more = LibraryOverlayActionCard.overflow(this, "Options for " + item.title);
        more.setOnClickListener(v -> showWatchLaterMenu(v, item));
        return LibraryOverlayActionCard.wrap(this, wrapper, more);
    }

    private void showWatchLaterMenu(View anchor, FavoriteStore.Item item) {
        NativeContentItem content = item.content == null
                ? OnlyFapVideoMetadata.basic(item.title, item.url, resolvedThumbnails.get(item.url)) : item.content;
        List<VideoActionSheet.Action> actions = new ArrayList<>();
        if (collectionOrigins == null && mediaFavorites && item.content != null && item.content.isImage()) {
            Intent gallery = SavedGalleryMedia.creatorGallery(this, item);
            if (gallery != null)
                actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_gallery, "Open gallery", "",
                        () -> CreatorGalleryTransition.start(this, gallery, anchor)));
        }
        if (!collectionId.isEmpty() && MediaCollectionStore.canCover(item))
            actions.add(VideoActionSheet.action(R.drawable.ic_more_library, "Use as collection cover", "",
                    () -> applyCover(item)));
        if (isAlbum(item))
            actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_add, "Save album to collections", "",
                    () -> AlbumBookmarks.show(this, content, this::renderAllPages)));
        else if (mediaFavorites || item.content != null)
            actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_add, "Save to collections", "",
                    () -> MediaCollectionPicker.show(this, content, item.galleryKey, this::renderAllPages)));
        actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_delete,
                !collectionId.isEmpty() ? "Remove from collection"
                        : mediaFavorites ? "Remove from favorites" : "Remove from Watch Later", "", () -> {
                    ZeroChillUi.tap(anchor);
                    if (!collectionId.isEmpty()) {
                        try { MediaCollectionStore.remove(this, collectionId, item.url); }
                        catch (Exception error) { MediaCollectionPicker.failure(this); }
                    } else if (mediaFavorites && item.content != null) {
                        LibrarySaveActions.changeMediaFavorite(this, item.content, false, "", null);
                    } else {
                        LibrarySaveActions.setWatchLater(this, content, false, null);
                    }
                    renderAllPages();
                }));
        if (isAlbum(item)) {
            if (collectionOrigins != null)
                actions.addAll(0, CollectionOriginActions.actions(this, anchor, item, collectionOrigins.current(item)));
            ZeroChillMenu menu = new ZeroChillMenu(this, anchor);
            for (VideoActionSheet.Action action : actions) {
                String label = action.subtitle.isEmpty() ? action.title : action.title + " · " + action.subtitle;
                menu.getMenu().add(label).setOnMenuItemClickListener(entry -> {
                    action.run.run();
                    return true;
                });
            }
            menu.show();
            return;
        }
        ShitTokShareSheet sheet = ShitTokShareSheet.open(this, content, null, SharedContentReference.fromItem(content),
                VideoActionSheet.section("LIBRARY", actions.toArray(new VideoActionSheet.Action[0])));
        if (sheet != null && collectionOrigins != null) {
            CollectionOriginRecovery recovery = collectionOrigins;
            CollectionOrigin.Result initial = recovery.current(item);
            boolean checking = !initial.creator().present() && !initial.album().present()
                    && !initial.standalone() && !initial.ambiguous();
            sheet.setOriginActions(checking ? java.util.Collections.emptyList()
                            : CollectionOriginActions.actions(this, anchor, item, initial),
                    CollectionOriginActions.status(item, initial, checking));
            Runnable refresh = () -> recovery.requested(item, result -> {
                if (!sheet.isShowing() || !recovery.isCurrentOwner()) return;
                if (collectionArtwork != null) collectionArtwork.showOrigin(item, result);
                boolean waiting = recovery.checkingGallery(item) && !result.album().present()
                        && !result.creator().present();
                sheet.setOriginActions(CollectionOriginActions.actions(this, anchor, item, result),
                        CollectionOriginActions.status(item, result, waiting));
            });
            refreshOriginMenu = refresh;
            sheet.setOnDismissListener(ignored -> {
                if (refreshOriginMenu == refresh) refreshOriginMenu = null;
            });
            refresh.run();
        }
    }

    private static boolean isAlbum(FavoriteStore.Item item) {
        return item.content != null && item.content.isSeries() &&
                (LibraryPlayback.isBunkrAlbum(item.content) || LibraryPlayback.isEromeAlbum(item.content));
    }

    private static boolean isPhoto(FavoriteStore.Item item) {
        return item.content != null && (item.content.isImage() || item.content.isMeme());
    }

    private void pickCover(boolean active) {
        choosingCover = active;
        sectionHeading.setText(sectionTitle());
        sectionHeading.setContentDescription(sectionTitle() + " section");
        input.setHint("Search " + sectionTitle());
        renderAllPages();
    }

    private void applyCover(FavoriteStore.Item item) {
        if (!MediaCollectionStore.setCover(this, collectionId, item)) {
            MediaCollectionPicker.failure(this);
            return;
        }
        ZeroChillToast.makeText(this, "Collection cover updated", ZeroChillToast.LENGTH_SHORT).show();
        if (choosingCover) onBackPressedAfterCover();
    }

    private void onBackPressedAfterCover() {
        if (getIntent().getBooleanExtra(EXTRA_PICK_COVER, false)) finish();
        else pickCover(false);
    }

    private void hideSourceChips() {
        if (chipScroll != null) chipScroll.setVisibility(View.GONE);
    }

    private void bindSourceChips(LinkedHashSet<String> sources) { bindSourceChips(sources, java.util.Collections.emptyList()); }

    private void bindSourceChips(LinkedHashSet<String> sources, List<String> types) {
        boolean mixed = types.size() > 2;
        if (chipScroll == null || sourceChips == null) return;
        if (sourceFilter == null || sourceFilter.isEmpty() || (!"All".equals(sourceFilter) && !sources.contains(sourceFilter))) {
            sourceFilter = "All";
        }
        if (sources.size() < 2 && !mixed) {
            sourceFilter = "All";
            sourceChips.removeAllViews();
            chipScroll.setVisibility(View.GONE);
            return;
        }
        chipScroll.setVisibility(View.VISIBLE);
        sourceChips.removeAllViews();
        if (mixed) {
            for (String type : types) {
                TextView choice = new TextView(this);
                choice.setText(type);
                choice.setTag("library-media-type");
                choice.setContentDescription(type + " media");
                choice.setSelected(type.equals(mediaType));
                ZeroChillUi.styleFilterChip(choice, choice.isSelected());
                choice.setOnClickListener(v -> {
                    if (type.equals(mediaType)) return;
                    ZeroChillUi.tap(v);
                    mediaType = type;
                    renderAllPages();
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                params.setMarginEnd(dp(6));
                sourceChips.addView(choice, params);
            }
            if (sources.size() < 2) return;
            View divider = new View(this);
            divider.setBackgroundColor(AppearanceTheme.outline(this));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(1), dp(20));
            params.gravity = Gravity.CENTER_VERTICAL;
            params.setMargins(dp(4), 0, dp(10), 0);
            sourceChips.addView(divider, params);
        }
        List<String> labels = new ArrayList<>();
        labels.add("All");
        labels.addAll(sources);
        for (String label : labels) {
            boolean selected = label.equals(sourceFilter);
            TextView chip = new TextView(this);
            chip.setText(mixed && "All".equals(label) ? "All sources" : label);
            chip.setSelected(selected);
            chip.setTag("library-source-chip");
            chip.setContentDescription(label + " source");
            ZeroChillUi.styleFilterChip(chip, selected);
            String chosen = label;
            chip.setOnClickListener(v -> {
                if (chosen.equals(sourceFilter)) return;
                ZeroChillUi.tap(v);
                sourceFilter = chosen;
                renderAllPages();
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMargins(0, 0, dp(6), 0);
            sourceChips.addView(chip, params);
        }
    }

    private String[] dateOrder() {
        String[] order = LibraryBrowseGroups.DATE_ORDER.clone();
        if (oldestFirst) java.util.Collections.reverse(java.util.Arrays.asList(order));
        return order;
    }

    private void addUniformSection(LinearLayout target, String heading, List<View> cards) {
        if (cards == null || cards.isEmpty()) return;
        TextView label = LibraryDestinationChrome.sectionHeading(this, heading);
        label.setTag("library-date-heading");
        target.addView(label);
        int columns = collectionColumns;
        for (int i = 0; i < cards.size(); i += columns) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = 0; j < columns; j++) {
                LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -2, 1f);
                cell.setMargins(j == 0 ? 0 : dp(4), 0, j == columns - 1 ? 0 : dp(4), 0);
                row.addView(i + j < cards.size() ? cards.get(i + j) : new View(this), cell);
            }
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.bottomMargin = dp(12);
            target.addView(row, rowParams);
        }
    }

    private LinearLayout.LayoutParams uniformCell(boolean start) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        params.setMargins(start ? 0 : dp(4), 0, start ? dp(4) : 0, 0);
        return params;
    }

    private MaterialCardView uniformMediaCard() {
        LibraryAspectMediaCard card = new LibraryAspectMediaCard(this);
        card.setUniform(true);
        LibraryDestinationChrome.styleMediaCard(this, card);
        card.setRadius(dp(10));
        card.setUseCompatPadding(false);
        card.setPreventCornerOverlap(false);
        card.setClipToOutline(true);
        return card;
    }

    private TextView captionTitle(String value) {
        TextView title = LibraryDestinationChrome.mediaCaption(this, value);
        title.setMinLines(collectionId.isEmpty() ? 2 : 1);
        title.setTextSize(collectionColumns >= 4 ? 12 : 14);
        title.setLineSpacing(0, 1.08f);
        return title;
    }

    private void addMixedGallery(LinearLayout target, List<View> cards, List<String> keys) {
        activeMixedGrid = new LibraryMixedMediaGrid(this);
        activeMixedGrid.setColumns(collectionColumns);
        activeMixedGrid.setItems(cards, keys, portraitThumbnails);
        target.addView(activeMixedGrid, new LinearLayout.LayoutParams(-1, -2));
    }

    private TextView overlayPill(String value) {
        TextView view = text(value, 11, Color.WHITE);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(8), 0, dp(8), 0);
        view.setBackground(rounded(Color.argb(180, 0, 0, 0), dp(12)));
        return view;
    }

    private GradientDrawable bottomShade() {
        GradientDrawable shade = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {
                        Color.TRANSPARENT,
                        Color.argb(32, 0, 0, 0),
                        Color.argb(225, 0, 0, 0)
                }
        );
        return shade;
    }

    private GradientDrawable rounded(int color, float radius) {
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.RECTANGLE);
        background.setColor(color);
        background.setCornerRadius(radius);
        return background;
    }

    private FrameLayout makeThumbnail(String pageUrl) {
        return makeThumbnail(pageUrl, "");
    }

    private FrameLayout makeThumbnail(String pageUrl, String referer) {
        FrameLayout media = new FrameLayout(this);
        media.setBackgroundColor(UiPalette.SURFACE);

        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackgroundColor(UiPalette.SURFACE);
        media.addView(image, new FrameLayout.LayoutParams(-1, -1));

        ImageView play = new ImageView(this);
        play.setImageResource(R.drawable.ic_player_play);
        play.setColorFilter(Color.WHITE);
        play.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        play.setBackground(BrowseUi.rounded(this, 0xAD090A10, 15));
        play.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams playParams = new FrameLayout.LayoutParams(dp(30), dp(30));
        playParams.gravity = Gravity.CENTER;
        media.addView(play, playParams);

        if (pageUrl.isEmpty() || WikiFeetRepository.isRetiredPageUrl(pageUrl)) return media;
        thumbnailTargets.computeIfAbsent(pageUrl, key -> new ArrayList<>()).add(image);
        String resolved = resolvedThumbnails.get(pageUrl);
        if (resolved != null && !resolved.isEmpty()) {
            loadThumbnail(image, resolved, pageUrl, referer);
        } else {
            requestThumbnail(pageUrl);
        }
        return media;
    }

    private void requestThumbnail(String pageUrl) {
        if (pageUrl == null || pageUrl.isEmpty() || thumbnailResolvers == null) return;
        if (!requestedThumbnails.add(pageUrl)) return;
        RenderedThumbnailResolver resolver = thumbnailResolvers[resolverCursor++ % thumbnailResolvers.length];
        resolver.request(pageUrl);
    }

    private void onThumbnailResolved(String pageUrl, String thumbnailUrl) {
        if (isFinishing() || isDestroyed() || pageUrl == null || pageUrl.isEmpty()
                || thumbnailUrl == null || thumbnailUrl.isEmpty()) return;
        resolvedThumbnails.put(pageUrl, thumbnailUrl);
        List<ImageView> targets = thumbnailTargets.get(pageUrl);
        if (targets == null) return;
        for (ImageView target : new ArrayList<>(targets)) {
            loadThumbnail(target, thumbnailUrl, pageUrl, "");
        }
    }

    private void loadThumbnail(ImageView image, String imageUrl, String pageUrl, String referer) {
        if (isFinishing() || image == null || imageUrl == null || imageUrl.isEmpty()) return;
        Object source = imageUrl.startsWith("file://") ? imageUrl
                : withSiteHeaders(imageUrl, referer.isEmpty() ? pageUrl : referer);
        try {
            Glide.with(image)
                    .load(source)
                    .dontTransform()
                    .downsample(com.bumptech.glide.load.resource.bitmap.DownsampleStrategy.AT_MOST)
                    .override(dp(512), dp(512))
                    .listener(new com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable>() {
                        @Override public boolean onLoadFailed(com.bumptech.glide.load.engine.GlideException error,
                                Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target,
                                boolean first) { return false; }

                        @Override public boolean onResourceReady(android.graphics.drawable.Drawable drawable,
                                Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target,
                                com.bumptech.glide.load.DataSource source, boolean first) {
                            if (drawable.getIntrinsicWidth() > 0 && drawable.getIntrinsicHeight() > 0) {
                                boolean portrait = drawable.getIntrinsicHeight() > drawable.getIntrinsicWidth();
                                image.post(() -> {
                                    if (!isFinishing() && !isDestroyed() && image.isAttachedToWindow())
                                        updateThumbnailOrientation(pageUrl, portrait);
                                });
                            }
                            return false;
                        }
                    })
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .dontAnimate()
                    .transition(SharedArtworkReveal.artwork("library-" + sectionTitle(), pageUrl, false))
                    .placeholder(new ColorDrawable(UiPalette.SURFACE))
                    .error(new ColorDrawable(UiPalette.SURFACE))
                    .into(image);
        } catch (Exception ignored) {
        }
    }

    private void updateThumbnailOrientation(String pageUrl, boolean portrait) {
        Boolean known = portraitThumbnails.put(pageUrl, portrait);
        if (known != null && known == portrait) return;
        if (activeMixedGrid != null) activeMixedGrid.updateOrientation(pageUrl, portrait);
    }

    private GlideUrl withSiteHeaders(String imageUrl, String pageUrl) {
        LazyHeaders.Builder headers = new LazyHeaders.Builder()
                .addHeader("User-Agent", USER_AGENT)
                .addHeader("Referer", pageUrl == null || pageUrl.isEmpty() ? SITE : pageUrl)
                .addHeader("Accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8");
        if (PawchiveRepository.isArtwork(imageUrl))
            return new GlideUrl(imageUrl, headers.setHeader("Referer", PawchiveRepository.ORIGIN).build());
        try {
            String cookies = CookieManager.getInstance().getCookie(imageUrl);
            if (cookies == null || cookies.trim().isEmpty()) {
                cookies = CookieManager.getInstance().getCookie(pageUrl == null ? SITE : pageUrl);
            }
            if (cookies == null || cookies.trim().isEmpty()) {
                cookies = CookieManager.getInstance().getCookie(SITE);
            }
            if (cookies != null && !cookies.trim().isEmpty()) headers.addHeader("Cookie", cookies);
        } catch (Exception ignored) {
        }
        return new GlideUrl(imageUrl, headers.build());
    }

    private MaterialButton compactAction(String label) {
        MaterialButton button = new MaterialButton(this);
        button.setText(label);
        button.setTextSize(11);
        button.setAllCaps(false);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setInsetTop(0);
        button.setInsetBottom(0);
        return button;
    }

    private void showEmpty(LinearLayout target, String titleValue, String bodyValue) {
        LinearLayout empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        int padding = ZeroChillUi.dimension(this, R.dimen.zc_space_xl);
        empty.setPadding(padding, padding * 2, padding, padding);
        TextView title = new TextView(this);
        title.setText(titleValue);
        ZeroChillTypography.apply(title, ZeroChillTypography.Role.SECTION);
        title.setGravity(Gravity.CENTER);
        TextView body = new TextView(this);
        body.setText(bodyValue);
        ZeroChillTypography.apply(body, ZeroChillTypography.Role.SUPPORT);
        body.setGravity(Gravity.CENTER);
        body.setPadding(0, dp(8), 0, 0);
        ImageView symbol = new ImageView(this);
        symbol.setImageResource(tab == TAB_HISTORY || tab == TAB_CONTINUE
                ? R.drawable.ic_library_history
                : mediaFavorites && collectionId.isEmpty() ? R.drawable.ic_action_heart_outline : R.drawable.ic_more_library);
        symbol.setColorFilter(AppearanceTheme.accent(this));
        symbol.setBackground(LibraryDestinationChrome.panel(this, 22, true));
        symbol.setPadding(dp(16), dp(16), dp(16), dp(16));
        empty.addView(symbol, new LinearLayout.LayoutParams(dp(68), dp(68)));
        title.setPadding(0, dp(12), 0, 0);
        empty.addView(title);
        empty.addView(body);
        target.addView(empty);
    }

    private void select(String url) {
        select(url, "");
    }

    private void select(String url, String title) {
        ZeroChillUi.tap(pager == null ? clearAction : pager);
        Intent data = new Intent();
        data.putExtra(EXTRA_SELECTED_URL, url);
        data.putExtra(EXTRA_SELECTED_TITLE, title);
        data.putExtra(EXTRA_SELECTED_TAB, tab);
        setResult(RESULT_OK, data);
        finish();
    }

    private String searchQuery() {
        return input == null ? "" : input.getText().toString();
    }

    private void updateCount(int visible, int total, String label) {
        if (count == null) return;
        String noun = total == 1 ? "item" : "items";
        if (LibrarySearch.normalize(searchQuery()).isEmpty()) {
            count.setText(total + " " + noun + " · " + label);
        } else {
            count.setText(visible + " of " + total + " " + noun + " · Search results");
        }
    }

    private void showSectionMenu(View anchor) {
        if (!collectionId.isEmpty()) {
            if (choosingCover) {
                ZeroChillMenu options = new ZeroChillMenu(this, anchor);
                options.getMenu().add("Cancel cover selection").setOnMenuItemClickListener(clicked -> {
                    onBackPressedAfterCover();
                    return true;
                });
                options.show();
                return;
            }
            MediaCollectionMenu.show(this, anchor, collectionId, collectionName, canChooseCover,
                    () -> pickCover(true), name -> {
                        collectionName = name;
                        sectionHeading.setText(name);
                        sectionHeading.setContentDescription(name + " section");
                        input.setHint("Search " + name);
                    }, this::finish);
            return;
        }
        ZeroChillMenu menu = new ZeroChillMenu(this, anchor);
        String label = tab == TAB_WATCH_LATER
                ? (mediaFavorites ? "Clear Favorites" : "Clear Watch Later")
                : "Clear watch history";
        menu.getMenu().add(label);
        menu.setOnMenuItemClickListener(item -> {
            ZeroChillUi.tap(anchor);
            confirmClear();
            return true;
        });
        menu.show();
    }

    private void confirmClear() {
        boolean watchLater = tab == TAB_WATCH_LATER;
        String clearSaved = MemberBookmarkSync.enabled(this)
                ? "Clear device-only Watch Later saves. Synced bookmarks will still be available."
                : "This removes every saved Watch Later item from this device.";
        new ZeroChillDialog.Builder(this).destructive()
                .setTitle(watchLater ? (mediaFavorites ? "Clear Favorites?" : "Clear Watch Later?") : "Clear watch history?")
                .setMessage(watchLater
                        ? (mediaFavorites ? "This removes every media favorite from this device." : clearSaved)
                        : "This clears History and Continue Watching from this device.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear", (dialog, which) -> {
                    if (watchLater && mediaFavorites) FavoriteStore.clearMediaFavorites(this);
                    else if (watchLater) FavoriteStore.clear(this);
                    else PlaybackHistoryStore.clear(this);
                    renderAllPages();
                })
                .show();
    }

    private MaterialCardView card() {
        MaterialCardView card = new MaterialCardView(this);
        card.setCardBackgroundColor(Color.rgb(24, 24, 28));
        card.setRadius(dp(20));
        card.setStrokeWidth(1);
        card.setStrokeColor(Color.rgb(45, 45, 52));
        card.setCardElevation(0f);
        return card;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(5), 0, dp(5));
        return params;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private String formatTime(long milliseconds) {
        long total = Math.max(0L, milliseconds) / 1000L;
        long hours = total / 3600L;
        long minutes = (total % 3600L) / 60L;
        long seconds = total % 60L;
        if (hours > 0L) return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class LibraryPagerAdapter extends RecyclerView.Adapter<PageHolder> {
        @Override
        public int getItemCount() {
            return PAGE_COUNT;
        }

        @NonNull
        @Override
        public PageHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout container = new FrameLayout(parent.getContext());
            container.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
            return new PageHolder(container);
        }

        @Override
        public void onBindViewHolder(@NonNull PageHolder holder, int position) {
            View page = pageViews[position];
            if (page.getParent() instanceof ViewGroup) {
                ((ViewGroup) page.getParent()).removeView(page);
            }
            holder.container.removeAllViews();
            holder.container.addView(page, new FrameLayout.LayoutParams(-1, -1));
        }
    }

    private static final class PageHolder extends RecyclerView.ViewHolder {
        final FrameLayout container;

        PageHolder(FrameLayout container) {
            super(container);
            this.container = container;
        }
    }
}
