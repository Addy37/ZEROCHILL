package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.function.Consumer;
import com.webapp.crazyshit.SpotlightSearch.Page;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Scoped live search and explicit, grouped Spotlight searches share a single glass overlay. */
final class SearchPanel {
    static final List<String> SCOPE_LABELS = Arrays.asList(
            "All", "Shows", "OnlyFap", "Bunkr", "Erome", "XMegaDrive", "BaddieHub", "Library");
    private static final long ONLYFAP_DEBOUNCE_MS = 240L;
    private static final long XMEGA_DEBOUNCE_MS = 420L;
    private static final long REMOTE_DEBOUNCE_MS = 350L;
    private static final long LIBRARY_DEBOUNCE_MS = 100L;

    enum Scope {
        SHOWS, ONLYFAP, BUNKR_ALBUMS, EROME, XMEGADRIVE, BADDIEHUB, LIBRARY, ALL
    }

    /** Browser work is allowed only for a real XMegaDrive query. */
    static boolean runsXMegaDrive(Scope scope, String query) {
        return scope == Scope.XMEGADRIVE && query != null && query.trim().length() >= 2;
    }

    interface Provider {
        List<NativeContentItem> search(String source, String query) throws Exception;
    }

    private Provider provider;
    void setProviderForTests(Provider provider) { this.provider = provider; }

    private SpotlightResults grouped;
    private SpotlightSearch universal;
    private volatile boolean privateMode;
    private ImageView privacy;
    private boolean picking;
    private String sessionQuery = "";
    private final EnumMap<Scope, Tab> tabs = new EnumMap<>(Scope.class);

    private final Activity activity;
    private final Intent intent;
    private final Runnable dismiss;
    final boolean overlay;
    View view;
    EditText field() { return input; }

    private FrameLayout content;
    private FrameLayout resultLayer;
    private LinearLayout headerControls;
    private View clear;
    private ImageView searchIcon;
    private boolean closing;
    private android.animation.ValueAnimator morphAnimator;
    private GlassHeaderView header;
    private SearchGlassLayout shell;
    private LinearLayout resultsControls;
    private GlassHeaderView resultSurface, favoriteSurface, scopeSurface;
    private android.animation.ValueAnimator resultsAnimator;
    private float morphProgress;
    private boolean resultShown;
    private ViewPageBackdrop emptyBackdrop;

    void setEmptyBackdrop(ViewPageBackdrop backdrop) {
        emptyBackdrop = backdrop;
        shell.setUnderlay(backdrop);
    }

    SearchPanel(Activity activity, Intent intent, boolean overlay, Runnable dismiss) {
        this.activity = activity; this.intent = intent; this.overlay = overlay; this.dismiss = dismiss;
    }

    public static final String EXTRA_QUERY = "query";
    private static final String EXTRA_SCOPE = "scope";

    private final CrazyShitRepository repository = new CrazyShitRepository();
    private final EfuktRepository efuktRepository = new EfuktRepository();
    private final WebVideoSourceRepository webVideoRepository = new WebVideoSourceRepository();
    private final XMegaDriveRepository xMegaDriveRepository = new XMegaDriveRepository();
    private final BunkrRepository bunkrRepository = new BunkrRepository();
    private final EromeRepository eromeRepository = new EromeRepository();
    private final BaddieHubRepository baddieHubRepository = new BaddieHubRepository();
    private final SearchResultCache resultCache = new SearchResultCache();
    private final ExecutorService io = Executors.newFixedThreadPool(4);
    private final ExecutorService bunkrIo = Executors.newFixedThreadPool(2);
    private final ExecutorService eromeIo = Executors.newSingleThreadExecutor();

    private EditText input;
    private ZeroChillProgressBar progress;
    private TextView status;
    private android.widget.ScrollView statusPane;
    private RecyclerView recycler;
    private GlobalSearchAdapter adapter;
    private OnlyFapCreatorSearchAdapter onlyFapAdapter;
    private final List<TextView> scopeViews = new ArrayList<>();
    private HorizontalScrollView scopeScroll;

    private List<NativeContentItem> crazyVideos = new ArrayList<>();
    private List<NativeContentItem> efuktVideos = new ArrayList<>();
    private List<NativeContentItem> kaoticVideos = new ArrayList<>();
    private ShowsSearchQuery showsQuery;
    private List<NativeContentItem> rankedShows = new ArrayList<>();
    private List<NativeContentItem> xmegaResults = new ArrayList<>();
    private List<NativeContentItem> bunkrResults = new ArrayList<>();
    private AlbumSearchHits albumHits = new AlbumSearchHits();
    private List<NativeContentItem> eromeResults = new ArrayList<>();
    private int eromePage = 1;
    private boolean eromeHasNext;
    private boolean eromeNeedsVerification;
    private int bunkrPage = 1;
    private boolean bunkrHasNext;
    private List<NativeContentItem> baddieResults = new ArrayList<>();
    private List<NativeContentItem> library = new ArrayList<>();
    private List<MediaCollectionStore.Preview> libraryCollections = new ArrayList<>();
    private String libraryOwner = "";
    private Scope scope = Scope.SHOWS;
    private LibraryPrivacy libraryCover;
    private String activeQuery = "";
    private int generation;
    private final android.os.Handler searchHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable liveSearch;
    private boolean restoring;
    private boolean previewMode;
    private LinearLayout recentPanel;
    private View recentLayer;
    private View searchFooter;
    private OnlyFapResultSnapshot creatorSnapshot = OnlyFapResultSnapshot.EMPTY;
    private OnlyFapSearchSource onlyFapSource = OnlyFapSearchSource.ALL;
    private boolean creatorSearchFailed;
    private TextView searchState;
    private HorizontalScrollView controlsRow;
    private LinearLayout controls;
    private HorizontalScrollView categoryRow;
    private LinearLayout categoryControls;
    private ContentPreference onlyFapCategory = ContentPreference.ALL;
    private final List<Future<?>> requests = new ArrayList<>();
    private final Map<Integer, String> errors = new LinkedHashMap<>();
    private final Map<String, Long> searchSourceTimings = new LinkedHashMap<>();
    private final Set<String> searchCacheHits = new LinkedHashSet<>();
    private int pendingSources;
    private boolean destroyed;
    private String snapshotId = ScreenSnapshotStore.newId();
    private Parcelable restoredScroll;
    private Tab pendingAnchor;
    private long searchStarted;
    private boolean firstResultsRecorded;
    private long searchFirstResultMs = -1L;
    private long searchCompletedMs = -1L;

    private final CreatorProfileAvailability.Watch availabilityWatch =
            new CreatorProfileAvailability.Watch(this::refreshAvailability);

    private void refreshAvailability() {
        if (destroyed || scope != Scope.ONLYFAP || creatorSnapshot == OnlyFapResultSnapshot.EMPTY) return;
        OnlyFapResultSnapshot updated = creatorSnapshot.refresh(CreatorProfileAvailability.snapshot(activity));
        if (updated != creatorSnapshot) {
            publishCreators(updated);
            showCreatorSearchStatus();
        }
    }

    void create(Bundle state) {
        availabilityWatch.start(activity);
        scope = initialScope(state);
        privateMode = state != null && state.getBoolean("private");
        onlyFapSource = SearchProviderControls.savedSource(activity);
        onlyFapCategory = SearchProviderControls.savedCategory(activity);
        if (state != null) {
            onlyFapSource = OnlyFapSearchSource.fromId(state.getString("onlyFapSource", onlyFapSource.name()));
            onlyFapCategory = SearchProviderControls.categoryFor(onlyFapSource,
                    state.getString("onlyFapCategory", onlyFapCategory.name()));
        }
        buildUi();
        restoring = true;
        if (state != null) {
            snapshotId = state.getString("snapshot", snapshotId);
            refreshScopeStyles();
            if (adapter != null) adapter.restoreOrder(state);
            input.setText(state.getString("typed", ""));
            input.setSelection(input.length());
            restoredScroll = state.getParcelable("scroll");
            activeQuery = state.getString("active", "");
            sessionQuery = input.getText().toString().trim();
            if (SpotlightLinks.looksLikeLink(activeQuery)) activeQuery = "";
            highlight(sessionQuery);
            previewMode = state.getBoolean("preview", false);
            if (!previewMode) input.clearFocus();
            if (!activeQuery.isEmpty()) {
                final String savedQuery = activeQuery;
                if (scope == Scope.ALL) {
                    startAll(savedQuery);
                    grouped.restoreScroll(state.getParcelable("groupScroll"));
                }
                else if (scope == Scope.ONLYFAP) startOnlyFapSearch(savedQuery);
                else {
                    final int token = ++generation;
                    final Scope savedScope = scope;
                    io.execute(() -> {
                        JSONObject snapshot = ScreenSnapshotStore.read(activity, snapshotId);
                        activity.runOnUiThread(() -> {
                            if (destroyed || token != generation || savedScope != scope) return;
                            if (!restoreSnapshot(snapshot)) startScopedSearch(savedQuery);
                        });
                    });
                }
            }
        } else {
            String supplied = intent == null ? null : intent.getStringExtra(EXTRA_QUERY);
            if (supplied != null && !supplied.trim().isEmpty()) {
                input.setText(supplied.trim());
                input.setSelection(input.length());
                if (scope != Scope.ALL && !SpotlightLinks.looksLikeLink(supplied)) runSearch();
            } else input.requestFocus();
        }
        restoring = false;
        if (showingRecent()) showRecentSearches();
        else if (scope != Scope.ALL) showLayers(false, false);
        if (activeQuery.isEmpty()) queryChanged(input.getText().toString());
        updateContentVisibility();
    }

    private Scope initialScope(Bundle state) {
        if (state != null && state.getString("scope") != null) {
            Scope saved = parseScope(state.getString("scope"));
            if (saved != null) return saved;
        }
        if (state != null) {
            String legacy = state.getString("filter", "");
            if ("BUNKR".equals(legacy)) return Scope.ONLYFAP;
            if ("LIBRARY".equals(legacy)) return Scope.LIBRARY;
        }
        return scopeFromIntent(intent);
    }

    private static Scope scopeFromIntent(Intent intent) {
        String extra = intent == null ? "" : intent.getStringExtra(EXTRA_SCOPE);
        Scope parsed = parseScope(extra);
        return parsed == null ? Scope.SHOWS : parsed;
    }

    private static Scope parseScope(String value) {
        if (value == null) return null;
        switch (value.trim().toLowerCase(Locale.US)) {
            case "all": return Scope.ALL;
            case "shows": return Scope.SHOWS;
            case "onlyfap":
            case "bunkr": return Scope.ONLYFAP;
            case "erome": return Scope.EROME;
            case "xmegadrive": return Scope.XMEGADRIVE;
            case "baddiehub": return Scope.BADDIEHUB;
            case "library": return Scope.LIBRARY;
            default:
                try { return Scope.valueOf(value.trim()); }
                catch (Exception ignored) { return null; }
        }
    }

    private void buildUi() {
        shell = new SearchGlassLayout(activity);
        shell.setClickable(true);
        shell.setOnClickListener(v -> dismiss.run());
        shell.installInsets();
        headerControls = new LinearLayout(activity);
        headerControls.setOrientation(LinearLayout.VERTICAL);
        headerControls.addView(buildSearchRow(), new LinearLayout.LayoutParams(-1, dp(56)));
        header = new GlassHeaderView(activity, headerControls, 28f, false, true);
        scopeSurface = new GlassHeaderView(activity, buildScopeBar(), 20f, false, true);
        if (overlay) scopeSurface.setAlpha(0f);
        View favorites = searchAction("★", "Favorite creators", v ->
                activity.startActivity(new Intent(activity, CreatorsActivity.class)));
        favoriteSurface = new GlassHeaderView(activity, favorites, 24f, false, true);
        resultSurface = new GlassHeaderView(activity, new FrameLayout(activity), 24f, true);
        resultsControls = new LinearLayout(activity);
        resultsControls.setOrientation(LinearLayout.VERTICAL);
        resultsControls.setClipChildren(true);
        resultsControls.setPadding(0, 0, 0, dp(14));
        resultsControls.setClipToPadding(false);
        resultsControls.setOnClickListener(v -> {});
        shell.install(header, favoriteSurface, resultSurface, resultsControls, scopeSurface);

        resultsControls.addView(buildControls(), new LinearLayout.LayoutParams(-1, -2));
        content = new FrameLayout(activity);
        content.setClipChildren(true);
        content.setClipToPadding(false);
        content.setClickable(true);
        resultsControls.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        resultLayer = new FrameLayout(activity);
        resultLayer.setClipChildren(true);
        resultLayer.setClipToPadding(false);
        content.addView(resultLayer, new FrameLayout.LayoutParams(-1, -1));
        recycler = new RecyclerView(activity);
        recycler.setLayoutManager(new LinearLayoutManager(activity));
        recycler.setBackgroundColor(Color.TRANSPARENT);
        recycler.setClipToPadding(false);
        recycler.setPadding(0, dp(68), 0, dp(4));
        recycler.setItemAnimator(null);
        recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@androidx.annotation.NonNull RecyclerView view, int dx, int dy) {
                if (dy > 0) loadMore();
            }
        });
        onlyFapAdapter = new OnlyFapCreatorSearchAdapter(this::openCreator);
        adapter = new GlobalSearchAdapter(this::openResult);
        RecyclerView.AdapterDataObserver sizeObserver = new RecyclerView.AdapterDataObserver() {
            @Override public void onChanged() { updateResultSize(); }
            @Override public void onItemRangeInserted(int start, int count) { updateResultSize(); }
            @Override public void onItemRangeRemoved(int start, int count) { updateResultSize(); }
        };
        adapter.registerAdapterDataObserver(sizeObserver);
        onlyFapAdapter.registerAdapterDataObserver(sizeObserver);
        applyScopeAdapter();
        FrameLayout.LayoutParams listParams = new FrameLayout.LayoutParams(-1, -1);
        listParams.topMargin = -dp(68);
        resultLayer.addView(recycler, listParams);
        statusPane = new android.widget.ScrollView(activity);
        statusPane.setPadding(dp(14), dp(12), dp(14), dp(8));
        statusPane.setVisibility(View.GONE);
        status = BrowseUi.text(activity, "", 14, AppearanceTheme.secondaryText(activity));
        status.setGravity(Gravity.CENTER);
        status.setLineSpacing(dp(3), 1f);
        statusPane.addView(status, new FrameLayout.LayoutParams(-1, -2));
        resultLayer.addView(statusPane, new FrameLayout.LayoutParams(-1, -1));
        recentPanel = new LinearLayout(activity);
        recentPanel.setOrientation(LinearLayout.VERTICAL);
        android.widget.ScrollView recentScroll = new android.widget.ScrollView(activity);
        recentScroll.setFillViewport(false);
        recentScroll.addView(recentPanel);
        recentLayer = recentScroll;
        content.addView(recentScroll, new FrameLayout.LayoutParams(-1, -1));
        grouped = new SpotlightResults(activity, new SpotlightResults.Listener() {
            public void open(Scope source, NativeContentItem item) {
                if (canUseAll()) openResult(source, item);
            }
            public void more(Scope source) {
                if (canUseAll()) selectScope(source, chipFor(source));
            }
            public void retry(String name) {
                if (canUseAll()) universal.retry(name);
            }
            public void collection(MediaCollectionStore.Preview preview) {
                if (canUseAll() && !LibraryPrivacy.enabled(activity)
                        && MediaCollectionStore.find(activity, preview.group.id) != null)
                    activity.startActivity(FavoritesActivity.collection(activity, preview.group.id));
            }
            public void actions(Scope source, NativeContentItem item) {
                if (canUseAll()) SpotlightActions.show(activity, item, () -> open(source, item), grouped::refresh, source == Scope.LIBRARY);
            }
        });
        grouped.view().setVisibility(View.GONE);
        content.addView(grouped.view(), new FrameLayout.LayoutParams(-1, -1));
        libraryCover = LibraryPrivacy.install(activity, content, false);
        libraryCover.scope(scope == Scope.LIBRARY);
        searchState = BrowseUi.text(activity, "", 13, AppearanceTheme.secondaryText(activity));
        searchState.setMinHeight(dp(48));
        searchState.setGravity(Gravity.CENTER_VERTICAL);
        searchState.setVisibility(View.GONE);
        searchState.setOnClickListener(v -> {
            if (activeQuery.isEmpty() || destroyed) return;
            if (scope == Scope.EROME && eromeHasNext && pendingSources == 0) {
                fetchEromePage(generation, activeQuery, eromePage + 1, true);
                return;
            }
            if (scope == Scope.BUNKR_ALBUMS && bunkrHasNext && pendingSources == 0 && errors.isEmpty()) {
                fetchBunkrPage(generation, activeQuery, bunkrPage + 1, true);
                return;
            }
            startScopedSearch(activeQuery);
        });
        searchState.setOnLongClickListener(v -> {
            if (!SearchPerformanceDiagnostics.enabled() || activeQuery.isEmpty()) return false;
            SearchPerformanceDiagnostics.show(activity, searchDiagnosticsReport());
            return true;
        });
        LinearLayout footer = new LinearLayout(activity);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(12), dp(4), dp(12), 0);
        progress = new ZeroChillProgressBar(activity);
        progress.setVisibility(View.GONE);
        footer.addView(progress, new LinearLayout.LayoutParams(dp(40), dp(28)));
        footer.addView(searchState, new LinearLayout.LayoutParams(0, -2, 1f));
        searchFooter = footer;
        resultsControls.addView(footer);
        showRecentSearches();
        updateHints();
        SearchTextContrast.apply(shell);
        view = shell;
        updateContentVisibility();
    }

    private void showStatus(String message, View.OnClickListener listener) {
        status.setOnClickListener(listener);
        status.setClickable(listener != null);
        status.setFocusable(listener != null);
        statusPane.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        status.setVisibility(statusPane.getVisibility());
        if (message.isEmpty()) return;
        SpotlightChrome.status(status, scope, message, input.getText().toString().trim().length() < 2);
        statusPane.scrollTo(0, 0);
    }

    private String searching() {
        return "Searching " + scopeLabel(scope) + "…";
    }

    private boolean showingRecent() { return input.getText().toString().trim().isEmpty(); }

    private void showLayers(boolean local, boolean all) {
        picking = local && !showingRecent();
        shadeResults(!local);
        recentLayer.setVisibility(local ? View.VISIBLE : View.GONE);
        grouped.view().setVisibility(all ? View.VISIBLE : View.GONE);
        resultLayer.setVisibility(local || all ? View.INVISIBLE : View.VISIBLE);
        searchFooter.setVisibility(local || all ? View.GONE : View.VISIBLE);
    }

    private void showRecentSearches() {
        if (recentPanel == null || !showingRecent()) return;
        SpotlightHistory.bind(recentPanel, scope, privateMode, new SpotlightHistory.Listener() {
            public void search(Scope source, String query) { choose(source, query); }
            public void creator(NativeContentItem item) { openCreator(item); }
            public void changed() { showRecentSearches(); updateContentVisibility(); }
        });
        showLayers(true, false);
    }

    private void choose(Scope source, String query) {
        if (source != scope) switchTo(source);
        input.setText(query);
        input.setSelection(input.length());
        runSearch();
    }

    private void showPicks(String query) {
        showLayers(true, false);
        recentPanel.removeAllViews();
        recentLayer.scrollTo(0, 0);
        if (SpotlightLinks.looksLikeLink(query)) {
            boolean supported = SpotlightLinks.supports(query);
            SpotlightChrome.pick(recentPanel, supported ? "Open link in ZEROCHILL" : "Unsupported link",
                    R.drawable.ic_action_link, true, supported ? () -> {
                        BrowseUi.hideKeyboard(activity, input);
                        SpotlightLinks.open(activity, query);
                    } : null);
        } else if (query.length() < 2) {
            SpotlightChrome.pick(recentPanel, "Type at least 2 characters", R.drawable.ic_nav_search, false, null);
        } else {
            SpotlightChrome.pick(recentPanel, "Search all sources", R.drawable.ic_nav_search, true, this::runSearch);
            if (!privateMode && !LibraryPrivacy.enabled(activity)) {
                long account = ZeroChillSessionStore.accountEpoch();
                int token = generation;
                liveSearch = () -> requests.add(io.submit(() -> {
                    List<String> options = SpotlightMatch.suggestions(activity, query, false, Scope.ALL);
                    activity.runOnUiThread(() -> {
                        if (destroyed || token != generation || !picking || LibraryPrivacy.enabled(activity)
                                || account != ZeroChillSessionStore.accountEpoch()) return;
                        for (String option : options)
                            SpotlightChrome.pick(recentPanel, SpotlightMatch.highlight(activity, option, query),
                                    R.drawable.ic_library_history, false, () -> choose(Scope.ALL, option));
                        updateContentVisibility();
                    });
                }));
                searchHandler.postDelayed(liveSearch, 100);
            }
        }
        updateContentVisibility();
    }

    private void highlight(String query) {
        adapter.setQuery(query);
        onlyFapAdapter.setQuery(query);
    }

    private void queryChanged(String value) {
        if (restoring || destroyed) return;
        cancelSearchWork();
        String query = value.trim();
        if (!sessionQuery.equals(query)) {
            sessionQuery = query;
            if (universal != null) grouped.clear();
            universal = null;
            tabs.clear();
            progress.setVisibility(View.GONE);
            activeQuery = "";
            pendingSources = 0;
            errors.clear();
            clearResults();
            highlight(query);
        }
        if (query.isEmpty()) {
            showRecentSearches();
            updateContentVisibility();
            return;
        }
        if (scope == Scope.ALL || SpotlightLinks.looksLikeLink(query)) {
            activeQuery = "";
            showPicks(query);
            return;
        }
        showLayers(false, false);
        previewMode = false;
        showStatus(query.length() < 2 ? "Type at least 2 characters" : searching(), null);
        searchState.setVisibility(query.length() < 2 ? View.GONE : View.VISIBLE);
        searchState.setText(query.length() < 2 ? "" : "Waiting for results…");
        SpotlightChrome.footer(searchState, true, false, false);
        searchFooter.setVisibility(query.length() < 2 ? View.GONE : View.VISIBLE);
        progress.setVisibility(query.length() < 2 ? View.GONE : View.VISIBLE);
        if (query.length() >= 2) {
            liveSearch = () -> startScopedSearch(query);
            searchHandler.postDelayed(liveSearch, debounceFor(scope));
        }
        updateContentVisibility();
    }

    private long debounceFor(Scope value) {
        if (value == Scope.XMEGADRIVE) return XMEGA_DEBOUNCE_MS;
        if (value == Scope.ONLYFAP) return ONLYFAP_DEBOUNCE_MS;
        if (value == Scope.LIBRARY) return LIBRARY_DEBOUNCE_MS;
        return REMOTE_DEBOUNCE_MS;
    }

    private void beginSearchTrace() {
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SEARCH, ZeroChillDiagnostics.Event.SEARCH_STARTED, scope.ordinal());
        searchSourceTimings.clear();
        searchCacheHits.clear();
        searchStarted = android.os.SystemClock.elapsedRealtime();
        firstResultsRecorded = false;
        searchFirstResultMs = -1L;
        searchCompletedMs = -1L;
    }

    private String searchDiagnosticsReport() {
        int count = scope == Scope.ONLYFAP
                ? visibleCreators().size()
                : adapter == null ? 0 : adapter.getItemCount();
        return SearchPerformanceDiagnostics.report(
                scopeLabel(scope),
                activeQuery == null ? 0 : activeQuery.length(),
                debounceFor(scope),
                searchFirstResultMs,
                searchCompletedMs,
                count,
                searchSourceTimings,
                searchCacheHits
        );
    }

    private void cancelSearchWork() {
        SpotlightActions.cancelPending(activity);
        if (universal != null) universal.pause();
        if (liveSearch != null) searchHandler.removeCallbacks(liveSearch);
        generation++;
        for (Future<?> request : requests) request.cancel(true);
        requests.clear();
        if (io instanceof java.util.concurrent.ThreadPoolExecutor)
            ((java.util.concurrent.ThreadPoolExecutor) io).purge();
        if (bunkrIo instanceof java.util.concurrent.ThreadPoolExecutor)
            ((java.util.concurrent.ThreadPoolExecutor) bunkrIo).purge();
        if (eromeIo instanceof java.util.concurrent.ThreadPoolExecutor)
            ((java.util.concurrent.ThreadPoolExecutor) eromeIo).purge();
    }

    private void clearResults() {
        if (adapter != null) { adapter.resetEntrance(); adapter.replace(new ArrayList<>()); }
        if (onlyFapAdapter != null) { onlyFapAdapter.resetEntrance(); onlyFapAdapter.replace(new ArrayList<>()); }
        crazyVideos = new ArrayList<>();
        efuktVideos = new ArrayList<>();
        kaoticVideos = new ArrayList<>();
        showsQuery = null;
        rankedShows = new ArrayList<>();
        xmegaResults = new ArrayList<>();
        bunkrResults = new ArrayList<>();
        albumHits = new AlbumSearchHits();
        eromeResults = new ArrayList<>();
        eromePage = 1;
        eromeHasNext = false;
        eromeNeedsVerification = false;
        bunkrPage = 1;
        bunkrHasNext = false;
        baddieResults = new ArrayList<>();
        library = new ArrayList<>();
        libraryCollections = new ArrayList<>();
        creatorSnapshot = OnlyFapResultSnapshot.EMPTY;
        restoredScroll = null;
        pendingAnchor = null;
        if (recycler != null) recycler.scrollToPosition(0);
    }

    private void refreshPublishedResults(boolean firstBatch) {
        if (recycler == null || recycler.getAdapter() == null
                || recycler.getAdapter().getItemCount() == 0) return;
        // A first batch may arrive while the empty panel is being measured.
        // Rebind once on that boundary; subsequent diffs preserve the visible list.
        if (firstBatch) recycler.getAdapter().notifyDataSetChanged();
        if (!showingRecent()) {
            resultLayer.setVisibility(View.VISIBLE);
            updateContentVisibility();
        }
        updateResultSize();
        recycler.requestLayout();
        // Run after the adapter's diff and the current glass/IME layout traversal.
        final int token = generation;
        final RecyclerView.Adapter<?> shown = recycler.getAdapter();
        recycler.postOnAnimation(() -> {
            if (destroyed || closing || token != generation || recycler.getAdapter() != shown
                    || shown.getItemCount() == 0) return;
            updateResultSize();
            recycler.requestLayout();
            recycler.invalidate();
        });
    }

    private void updateResultSize() {
        if (shell == null || recycler == null || recycler.getAdapter() == null) return;
        boolean recent = showingRecent() || picking;
        resultSurface.setRecentSurface(recent);
        boolean submitted = input.getText().toString().trim().length() >= 2;
        if (controlsRow != null) controlsRow.setVisibility(!recent && submitted
                && !SearchProviderControls.supported(scope).isEmpty() ? View.VISIBLE : View.GONE);
        if (categoryRow != null) categoryRow.setVisibility(!recent && submitted
                && scope == Scope.ONLYFAP && SearchProviderControls.supportsCategories(onlyFapSource)
                ? View.VISIBLE : View.GONE);
        if (recent) {
            shell.setBrowsing(false);
            shell.setRecentContent(recentPanel);
        } else {
            shell.setBrowsing(submitted);
            int count = recycler.getAdapter().getItemCount();
            boolean shortQuery = !submitted;
            int rowHeight = scope == Scope.ONLYFAP ? 104
                    : scope == Scope.EROME ? GlobalSearchAdapter.ALBUM_ROW_HEIGHT_DP : 104;
            shell.setResultCount(shortQuery ? 0 : Math.max(1, count), rowHeight);
        }
    }

    private void updateContentVisibility() {
        if (content == null || input == null || resultsControls == null || closing) return;
        boolean show = !showingRecent() || recentPanel.getChildCount() > 1;
        updateResultSize();
        if (show) content.setVisibility(View.VISIBLE);
        if (show == resultShown) {
            if (!show) {
                content.setVisibility(View.INVISIBLE);
                resultSurface.setVisibility(View.INVISIBLE);
                resultsControls.setVisibility(View.INVISIBLE);
                resultSurface.setAlpha(0f);
                resultsControls.setAlpha(0f);
            }
            return;
        }
        resultShown = show;
        if (resultsAnimator != null) resultsAnimator.cancel();
        resultSurface.setVisibility(View.VISIBLE);
        resultsControls.setVisibility(View.VISIBLE);
        resultsAnimator = android.animation.ValueAnimator.ofFloat(resultSurface.getAlpha(), show ? 1f : 0f);
        resultsAnimator.setDuration(ZeroChillMotion.animationsEnabled(activity) ? 180L : 0L);
        resultsAnimator.addUpdateListener(a -> {
            float amount = (float) a.getAnimatedValue();
            resultSurface.setAlpha(amount);
            resultsControls.setAlpha(amount);
            float rise = dp(8) * (1f - amount);
            resultSurface.setTranslationY(rise);
            resultsControls.setTranslationY(rise);
        });
        resultsAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (!resultShown) {
                    content.setVisibility(View.INVISIBLE);
                    resultSurface.setVisibility(View.INVISIBLE);
                    resultsControls.setVisibility(View.INVISIBLE);
                }
            }
        });
        resultsAnimator.start();
    }

    private View buildSearchRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(4), dp(4), dp(4));
        searchIcon = new ImageView(activity);
        searchIcon.setImageResource(R.drawable.ic_nav_search);
        searchIcon.setColorFilter(Color.WHITE);
        searchIcon.setPadding(dp(10), dp(10), dp(10), dp(10));
        searchIcon.setContentDescription("Close search");
        searchIcon.setClickable(true);
        searchIcon.setFocusable(true);
        searchIcon.setOnClickListener(v -> dismiss.run());
        row.addView(searchIcon, new LinearLayout.LayoutParams(dp(44), dp(48)));

        input = new ZeroChillEditText(activity);
        input.setHintTextColor(ZeroChillUi.color(activity, R.color.zc_text_muted));
        input.setTextColor(ZeroChillUi.color(activity, R.color.zc_text_primary));
        input.setTextSize(16f);
        input.setSingleLine(true);
        input.setMinWidth(0);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setPadding(dp(4), 0, dp(4), 0);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || (event != null
                    && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER
                    && event.getAction() == android.view.KeyEvent.ACTION_DOWN)) {
                runSearch();
                return true;
            }
            return false;
        });
        row.addView(input, new LinearLayout.LayoutParams(0, -1, 1f));
        clear = searchAction("×", "Clear search", v -> {
            input.setText("");
            focus();
        });
        clear.setVisibility(View.GONE);
        row.addView(clear, new LinearLayout.LayoutParams(dp(44), dp(48)));
        privacy = new ImageView(activity);
        privacy.setImageResource(R.drawable.ic_action_hide);
        privacy.setContentDescription("Private search");
        privacy.setPadding(dp(11), dp(13), dp(11), dp(13));
        privacy.setOnClickListener(v -> {
            haptic(v);
            privateMode = !privateMode;
            // Never promote an in-progress private query to a normal search.
            tabs.clear();
            input.setText("");
            styleInput();
            ZeroChillToast.makeText(activity, privateMode
                    ? "Search history off. Providers still receive searches." : "Search history on",
                    ZeroChillToast.LENGTH_SHORT).show();
            focus();
        });
        row.addView(privacy, new LinearLayout.LayoutParams(dp(44), dp(48)));
        input.setOnFocusChangeListener((v, focused) -> styleInput());
        input.addTextChangedListener(BrowseUi.onText(value -> {
            clear.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
            if (recentPanel != null) queryChanged(value);
            updateContentVisibility();
        }));
        return row;
    }

    private void styleInput() {
        SpotlightChrome.style(headerControls, searchIcon, privacy, input.hasFocus(), privateMode);
    }

    private View buildScopeBar() {
        scopeScroll = new HorizontalScrollView(activity);
        scopeScroll.setHorizontalScrollBarEnabled(false);
        scopeScroll.setFillViewport(true);
        scopeScroll.setBackgroundColor(Color.TRANSPARENT);
        scopeScroll.setContentDescription("Search source");
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(Color.TRANSPARENT);
        row.setPadding(dp(6), 0, dp(6), 0);
        scopeScroll.addView(row, new HorizontalScrollView.LayoutParams(-2, -1));
        addScope(row, "All", Scope.ALL);
        addScope(row, "Shows", Scope.SHOWS);
        addScope(row, "OnlyFap", Scope.ONLYFAP);
        addScope(row, "Bunkr", Scope.BUNKR_ALBUMS);
        addScope(row, "Erome", Scope.EROME);
        addScope(row, "XMegaDrive", Scope.XMEGADRIVE);
        addScope(row, "BaddieHub", Scope.BADDIEHUB);
        addScope(row, "Library", Scope.LIBRARY);
        refreshScopeStyles();
        // Restored and directly opened scopes can be outside the first viewport.
        scopeScroll.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL) revealSelection(scopeScroll, row);
        });
        return scopeScroll;
    }

    private void addScope(LinearLayout row, String label, Scope value) {
        TextView chip = new TextView(activity);
        chip.setText(label);
        chip.setTag(value);
        chip.setTextSize(13.5f);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setPadding(dp(12), 0, dp(12), 0);
        chip.setMinHeight(dp(32));
        chip.setContentDescription(label + " search");
        if (value == Scope.EROME) addFilterIndicator(chip);
        chip.setOnClickListener(v -> selectScope((Scope) v.getTag(), chip));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(32));
        params.setMargins(dp(3), 0, dp(3), 0);
        row.addView(chip, params);
        scopeViews.add(chip);
    }

    private View chipFor(Scope next) {
        for (TextView chip : scopeViews) if (chip.getTag() == next) return chip;
        return null;
    }

    private void switchTo(Scope next) {
        if (!activeQuery.isEmpty() && scope != Scope.ALL && !picking) tabs.put(scope, new Tab());
        cancelSearchWork();
        scope = next;
        activeQuery = "";
        libraryCover.scope(scope == Scope.LIBRARY);
        clearResults();
        errors.clear();
        pendingSources = 0;
        progress.setVisibility(View.GONE);
        applyScopeAdapter();
        refreshScopeStyles();
        updateHints();
        revealSelection(scopeScroll, (LinearLayout) scopeScroll.getChildAt(0));
    }

    private void revealSelection(HorizontalScrollView strip, LinearLayout row) {
        if (strip.getWidth() == 0) return;
        for (int i = 0; i < row.getChildCount(); i++) {
            View chip = row.getChildAt(i);
            if (!chip.isSelected() || chip.getWidth() == 0) continue;
            int left = strip.getScrollX();
            int right = left + strip.getWidth();
            if (chip.getLeft() < left || chip.getRight() > right) {
                int offset = chip.getLeft() < left ? chip.getLeft() - dp(10)
                        : chip.getRight() - strip.getWidth() + dp(10);
                strip.scrollTo(offset, 0);
            }
            return;
        }
    }

    private void selectScope(Scope next, View chip) {
        if (next == null || destroyed || next == scope) return;
        if (chip != null) haptic(chip);
        switchTo(next);
        String query = input.getText().toString().trim();
        if (query.length() < 2 || SpotlightLinks.looksLikeLink(query)
                || (next == Scope.ALL && (universal == null || !universal.current()))) {
            queryChanged(query);
            return;
        }
        showLayers(false, next == Scope.ALL);
        Tab saved = tabs.remove(next);
        if (saved == null || !saved.restore(query)) {
            startScopedSearch(query);
            if (saved != null) pendingAnchor = saved;
        }
        updateContentVisibility();
    }

    // A single query per overlay. Tabs retain immutable result batches, never Views or disk state.
    private final class Tab {
        final String query = activeQuery;
        final int first = ((LinearLayoutManager) recycler.getLayoutManager()).findFirstVisibleItemPosition();
        final int offset;
        final Bundle order = new Bundle();
        final boolean complete = pendingSources == 0;
        final Map<Integer, String> failed = new LinkedHashMap<>(errors);
        final List<NativeContentItem> crazy = crazyVideos, efukt = efuktVideos, kaotic = kaoticVideos;
        final List<NativeContentItem> bunkr = bunkrResults, erome = eromeResults;
        final AlbumSearchHits hits = albumHits;
        final List<NativeContentItem> baddie = baddieResults, xmega = xmegaResults;
        final int bunkrIndex = bunkrPage, eromeIndex = eromePage;
        final boolean moreBunkr = bunkrHasNext, moreErome = eromeHasNext, verify = eromeNeedsVerification;
        final String filter = EromePreference.get(activity).slug;
        final OnlyFapResultSnapshot creators = creatorSnapshot;
        final boolean partial = creatorSearchFailed;

        Tab() {
            adapter.saveOrder(order);
            View anchor = recycler.getLayoutManager().findViewByPosition(first);
            offset = anchor == null ? 0 : anchor.getTop() - recycler.getPaddingTop();
        }

        boolean restore(String input) {
            // Library is mutable and account scoped. Always resolve it against the current owner.
            if (!complete || !query.equals(input) || scope == Scope.LIBRARY
                    || (scope == Scope.EROME && !filter.equals(EromePreference.get(activity).slug))) return false;
            activeQuery = input;
            errors.putAll(failed);
            crazyVideos = crazy;
            efuktVideos = efukt;
            kaoticVideos = kaotic;
            bunkrResults = bunkr;
            albumHits = hits;
            eromeResults = erome;
            baddieResults = baddie;
            xmegaResults = xmega;
            bunkrPage = bunkrIndex;
            eromePage = eromeIndex;
            bunkrHasNext = moreBunkr;
            eromeHasNext = moreErome;
            eromeNeedsVerification = verify;
            adapter.restoreOrder(order);
            if (scope == Scope.ONLYFAP) showCreators(creators, partial);
            else renderResults();
            restoreAnchor();
            return true;
        }

        void restoreAnchor() {
            if (first >= 0) ((LinearLayoutManager) recycler.getLayoutManager()).scrollToPositionWithOffset(first, offset);
        }
    }

    private void showCreators(OnlyFapResultSnapshot creators, boolean partial) {
        creatorSearchFailed = partial;
        publishCreators(creators);
        searchState.setVisibility(View.VISIBLE);
        showCreatorSearchStatus();
        restoreScroll();
    }

    private void addFilterIndicator(TextView chip) {
        android.graphics.drawable.Drawable icon = androidx.core.content.ContextCompat.getDrawable(
                activity, R.drawable.ic_spotlight_filter);
        if (icon == null) return;
        icon = icon.mutate();
        icon.setTint(AppearanceTheme.accent(activity));
        icon.setBounds(0, 0, dp(12), dp(12));
        chip.setCompoundDrawablePadding(dp(4));
        chip.setCompoundDrawablesRelative(null, null, icon, null);
        chip.setTooltipText("Content filters available");
    }

    private void refreshScopeStyles() {
        for (TextView chip : scopeViews) {
            boolean selected = chip.getTag() == scope;
            ZeroChillUi.styleSourceRailChip(chip, selected);
            SpotlightChrome.mark(chip, SpotlightChrome.icon((Scope) chip.getTag()));
            chip.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private void applyScopeAdapter() {
        if (recycler == null) return;
        adapter.setScope(scope);
        RecyclerView.Adapter<?> next = scope == Scope.ONLYFAP ? onlyFapAdapter : adapter;
        if (recycler.getAdapter() != next) recycler.setAdapter(next);
        applyLayout();
    }

    private void applyLayout() {
        if (recycler == null) return;
        // Spotlight uses one stable list regardless of legacy saved layout preferences.
        if (adapter != null) adapter.setStyle(SearchCardStyle.LIST);
        if (onlyFapAdapter != null) onlyFapAdapter.setPortraitGrid(false);
        if (!(recycler.getLayoutManager() instanceof LinearLayoutManager)) {
            recycler.setLayoutManager(new LinearLayoutManager(activity));
        }
        refreshControls();
    }

    private View buildControls() {
        controlsRow = new HorizontalScrollView(activity);
        controlsRow.setHorizontalScrollBarEnabled(false);
        controlsRow.setContentDescription("Search controls");
        controlsRow.setVisibility(View.GONE);
        controls = new LinearLayout(activity);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(dp(8), dp(6), dp(8), dp(6));
        controls.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> revealSelection(controlsRow, controls));
        controlsRow.addView(controls, new HorizontalScrollView.LayoutParams(-2, -2));
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.addView(controlsRow, new LinearLayout.LayoutParams(-1, -2));
        categoryRow = new HorizontalScrollView(activity);
        categoryRow.setHorizontalScrollBarEnabled(false);
        categoryRow.setContentDescription("OnlyHaven content preferences");
        categoryRow.setVisibility(View.GONE);
        categoryControls = new LinearLayout(activity);
        categoryControls.setOrientation(LinearLayout.HORIZONTAL);
        categoryControls.setGravity(Gravity.CENTER_VERTICAL);
        categoryControls.setPadding(dp(8), 0, dp(8), dp(8));
        categoryControls.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                revealSelection(categoryRow, categoryControls));
        categoryRow.addView(categoryControls, new HorizontalScrollView.LayoutParams(-2, -2));
        rows.addView(categoryRow, new LinearLayout.LayoutParams(-1, -2));
        return rows;
    }

    private void refreshControls() {
        if (controls == null) return;
        controls.removeAllViews();
        EromePreference.Choice selected = EromePreference.get(activity);
        for (SearchProviderControls.Option option : SearchProviderControls.supported(scope)) {
            TextView chip = new TextView(activity);
            chip.setText(option.label);
            chip.setTextSize(13f);
            chip.setGravity(Gravity.CENTER);
            chip.setMinHeight(dp(38));
            chip.setPadding(dp(12), dp(4), dp(12), dp(4));
            EromePreference.Choice choice = EromePreference.Choice.fromSlug(option.id);
            boolean eromeChoice = scope == Scope.EROME && choice != null;
            boolean onlyFapChoice = scope == Scope.ONLYFAP;
            OnlyFapSearchSource creatorSource = OnlyFapSearchSource.fromId(option.id);
            chip.setContentDescription(eromeChoice ? "Erome preference " + choice.label :
                    onlyFapChoice ? "OnlyFap source " + creatorSource.label : option.label);
            if (onlyFapChoice) chip.setTag(creatorSource);
            if (onlyFapChoice && creatorSource == OnlyFapSearchSource.ONLYHAVEN)
                addFilterIndicator(chip);
            chip.setOnClickListener(eromeChoice ? v -> chooseEromePreference(choice, v)
                    : onlyFapChoice ? v -> chooseOnlyFapSource(creatorSource, v) : null);
            ZeroChillUi.styleSourceRailChip(chip, eromeChoice && choice == selected
                    || onlyFapChoice && creatorSource == onlyFapSource);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMargins(dp(3), 0, dp(3), 0);
            controls.addView(chip, params);
        }
        refreshCategoryChips();
    }

    private void refreshCategoryChips() {
        if (categoryControls == null) return;
        if (scope != Scope.ONLYFAP || !SearchProviderControls.supportsCategories(onlyFapSource)) {
            categoryControls.removeAllViews();
            categoryRow.setVisibility(View.GONE);
            return;
        }
        if (categoryControls.getChildCount() == 0) {
            for (ContentPreference choice : SearchProviderControls.onlyHavenCategories()) {
                TextView chip = new TextView(activity);
                String label = SearchProviderControls.categoryLabel(choice);
                chip.setText(label);
                chip.setTextSize(13f);
                chip.setGravity(Gravity.CENTER);
                chip.setMinHeight(dp(38));
                chip.setPadding(dp(12), dp(4), dp(12), dp(4));
                chip.setTag(choice);
                chip.setContentDescription("OnlyHaven preference " + label);
                chip.setOnClickListener(v -> chooseOnlyHavenCategory(choice, v));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                params.setMargins(dp(3), 0, dp(3), 0);
                categoryControls.addView(chip, params);
            }
        }
        for (int i = 0; i < categoryControls.getChildCount(); i++) {
            TextView chip = (TextView) categoryControls.getChildAt(i);
            ZeroChillUi.styleSourceRailChip(chip, chip.getTag() == onlyFapCategory);
        }
        if (input != null && input.getText().toString().trim().length() >= 2)
            categoryRow.setVisibility(View.VISIBLE);
    }

    private void chooseOnlyHavenCategory(ContentPreference choice, View source) {
        if (destroyed || scope != Scope.ONLYFAP || onlyFapSource != OnlyFapSearchSource.ONLYHAVEN
                || choice == onlyFapCategory) return;
        haptic(source);
        onlyFapCategory = choice;
        SearchProviderControls.saveOnlyFap(activity, onlyFapSource, choice);
        refreshCategoryChips();
        String query = input.getText().toString().trim();
        if (query.length() >= 2 && !SpotlightLinks.looksLikeLink(query)) startOnlyFapSearch(query);
        else updateContentVisibility();
    }

    private void chooseOnlyFapSource(OnlyFapSearchSource selected, View source) {
        if (destroyed || scope != Scope.ONLYFAP || selected == onlyFapSource) return;
        haptic(source);
        ContentPreference previousCategory = onlyFapCategory;
        onlyFapSource = selected;
        onlyFapCategory = selected == OnlyFapSearchSource.ONLYHAVEN
                ? SearchProviderControls.rememberedOnlyHavenCategory(activity) : ContentPreference.ALL;
        SearchProviderControls.saveOnlyFap(activity, selected, onlyFapCategory);
        // Preserve the existing provider chip views and snapshot switching fast path.
        if (controls != null) for (int i = 0; i < controls.getChildCount(); i++) {
            View child = controls.getChildAt(i);
            boolean active = child.getTag() == selected;
            if (child instanceof TextView && child.isSelected() != active)
                ZeroChillUi.styleSourceRailChip((TextView) child, active);
        }
        refreshCategoryChips();
        String query = input.getText().toString().trim();
        if (previousCategory != onlyFapCategory && query.length() >= 2) {
            startOnlyFapSearch(query);
            return;
        }
        if (onlyFapAdapter != null) onlyFapAdapter.switchSource(visibleCreators());
        if (query.length() >= 2) showCreatorSearchStatus();
        restoredScroll = null;
        pendingAnchor = null;
        if (recycler != null) recycler.scrollToPosition(0);
        updateContentVisibility();
    }

    private List<NativeContentItem> visibleCreators() {
        return creatorSnapshot.results(onlyFapSource);
    }

    private void showCreatorSearchStatus() {
        int count = visibleCreators().size();
        String prefix = onlyFapSource == OnlyFapSearchSource.ALL ? "" : onlyFapSource.label + " · ";
        if (onlyFapCategory != ContentPreference.ALL)
            prefix += SearchProviderControls.categoryLabel(onlyFapCategory) + " · ";
        String countText = count + (count == 1 ? " creator" : " creators");
        searchState.setText(prefix + (pendingSources > 0 ? countText + " · Checking sources…"
                : creatorSearchFailed ? countText + " · Search incomplete · Tap to retry" : countText));
        SpotlightChrome.footer(searchState, pendingSources > 0, creatorSearchFailed, false);
        String empty = creatorSearchFailed ? "Some creator sources couldn't be checked.\nTap below to retry."
                : "No matching creators" + (onlyFapSource == OnlyFapSearchSource.ALL ? "" : " on " + onlyFapSource.label);
        showStatus(count > 0 ? "" : pendingSources > 0 ? searching() : empty, null);
    }

    private void chooseEromePreference(EromePreference.Choice choice, View source) {
        if (destroyed || choice == null || scope != Scope.EROME) return;
        if (EromePreference.get(activity) == choice) return;
        haptic(source);
        EromePreference.set(activity, choice);
        cancelSearchWork();
        eromeResults = new ArrayList<>();
        eromePage = 1;
        eromeHasNext = false;
        errors.clear();
        refreshControls();
        String query = input.getText().toString().trim();
        if (query.length() >= 2) startEromeSearch(query);
        else updateContentVisibility();
    }

    private void loadMore() {
        if (destroyed || pendingSources != 0 || activeQuery.length() < 2 || recycler == null) return;
        if (!(recycler.getLayoutManager() instanceof LinearLayoutManager)) return;
        int last = ((LinearLayoutManager) recycler.getLayoutManager()).findLastVisibleItemPosition();
        int count = recycler.getAdapter() == null ? 0 : recycler.getAdapter().getItemCount();
        if (count == 0 || last < count - 4) return;
        if (scope == Scope.EROME && eromeHasNext && errors.isEmpty()) {
            fetchEromePage(generation, activeQuery, eromePage + 1, true);
        } else if (scope == Scope.BUNKR_ALBUMS && bunkrHasNext && bunkrPage < 4 && errors.isEmpty()) {
            fetchBunkrPage(generation, activeQuery, bunkrPage + 1, true);
        }
    }

    private void shadeResults(boolean browsing) {
        // Keep the recent-search glass. Give results and their filters the contrast of All.
        resultsControls.setBackgroundColor(browsing || scope == Scope.SHOWS || scope == Scope.ALL
                ? androidx.core.graphics.ColorUtils.setAlphaComponent(ZeroChillUi.background(activity), 211)
                : Color.TRANSPARENT);
    }

    private void updateHints() {
        if (input == null) return;
        // The live overlay can sit directly above a rotating, high-contrast wordmark.
        // Keep the glass rim, but shield native text from the artwork under each pane.
        styleInput();
        int surface = ZeroChillUi.background(activity);
        scopeScroll.setBackgroundColor(androidx.core.graphics.ColorUtils.setAlphaComponent(surface, 164));
        shadeResults(!showingRecent() && !picking);
        String hint;
        String description;
        switch (scope) {
            case ALL:
                hint = "Search all";
                description = "Search all sources";
                break;
            case ONLYFAP:
                hint = "Search creators";
                description = "Search OnlyFap creators";
                break;
            case BUNKR_ALBUMS:
                hint = "Search Bunkr albums";
                description = "Search Bunkr albums";
                break;
            case EROME:
                hint = "Search Erome albums";
                description = "Search Erome albums";
                break;
            case XMEGADRIVE:
                hint = "Search XMegaDrive";
                description = "Search XMegaDrive";
                break;
            case BADDIEHUB:
                hint = "Search BaddieHub";
                description = "Search BaddieHub";
                break;
            case LIBRARY:
                hint = "Search Library";
                description = "Search Library";
                break;
            case SHOWS:
            default:
                hint = "Search Shows";
                description = "Search Shows";
                break;
        }
        input.setHint(hint);
        input.setContentDescription(description);
        if (status != null && showingRecent()) status.setText(description);
    }

    private TextView searchAction(String label, String description, View.OnClickListener listener) {
        TextView action = BrowseUi.action(activity, label, description, listener);
        action.setBackgroundColor(Color.TRANSPARENT);
        action.setTextSize(22f);
        action.setPadding(0, 0, 0, 0);
        return action;
    }

    private void runSearch() {
        String query = input.getText().toString().trim();
        if (SpotlightLinks.looksLikeLink(query)) {
            showPicks(query);
            return;
        }
        if (query.length() < 2) {
            input.setError("Type at least 2 characters");
            return;
        }
        BrowseUi.hideKeyboard(activity, input);
        input.clearFocus();
        previewMode = false;
        rememberQuery();
        sessionQuery = query;
        highlight(query);
        showLayers(false, scope == Scope.ALL);
        if (!query.equals(activeQuery) || (pendingSources == 0 && !errors.isEmpty()))
            startScopedSearch(query);
        updateContentVisibility();
    }

    private void rememberQuery() {
        String value = input.getText().toString().trim();
        if (!privateMode && value.length() >= 2 && !SpotlightLinks.looksLikeLink(value)
                && (scope != Scope.LIBRARY || !LibraryPrivacy.enabled(activity)))
            SpotlightHistory.remember(activity, scope, value);
    }

    private void startScopedSearch(String query) {
        if (query == null || query.trim().length() < 2 || destroyed || SpotlightLinks.looksLikeLink(query)) return;
        if (!privateMode) AnalyticsTracker.event(activity,"search");
        if (scope != Scope.ALL && reuseAll(query)) return;
        switch (scope) {
            case ALL: startAll(query); break;
            case ONLYFAP: startOnlyFapSearch(query); break;
            case BUNKR_ALBUMS: startBunkrSearch(query); break;
            case EROME: startEromeSearch(query); break;
            case XMEGADRIVE: startXMegaDriveSearch(query); break;
            case BADDIEHUB: startBaddieHubSearch(query); break;
            case LIBRARY: startLibrarySearch(query); break;
            case SHOWS:
            default: startShowsSearch(query); break;
        }
    }

    private void openCreator(NativeContentItem item) {
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SEARCH, ZeroChillDiagnostics.Event.CREATOR_SELECTED, SmartCacheDiagnostics.provider(item.url), item.creatorAliases.size());
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SEARCH, ZeroChillDiagnostics.Event.IDENTITY_SEEDS, SmartCacheDiagnostics.provider(item.url), item.creatorProfileUrls.size());
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SEARCH, ZeroChillDiagnostics.Event.QUERY_MATCHES_TITLE, SmartCacheDiagnostics.Provider.UNKNOWN, CreatorGalleryMatch.exactName(activeQuery, item.title) ? 1 : 0);
        rememberQuery();
        if (!privateMode && !LibraryPrivacy.enabled(activity)) SpotlightHistory.visited(activity, item);
        BrowseUi.hideKeyboard(activity, input);
        activity.startActivity(NativeFeedBrowserActivity.createCreatorGallery(activity, item));
    }

    private void publishCreators(OnlyFapResultSnapshot snapshot) {
        creatorSnapshot = snapshot.refresh(CreatorProfileAvailability.snapshot(activity));
        List<NativeContentItem> visible = visibleCreators();
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SEARCH, ZeroChillDiagnostics.Event.VISIBLE_RESULTS, visible.size());
        if (!visible.isEmpty() && !firstResultsRecorded && searchStarted > 0L) {
            firstResultsRecorded = true;
            searchFirstResultMs = android.os.SystemClock.elapsedRealtime() - searchStarted;
            AppPerformance.record("Search first results", searchFirstResultMs);
        }
        if (scope == Scope.ONLYFAP && onlyFapAdapter != null) {
            boolean firstBatch = onlyFapAdapter.getItemCount() == 0 && !visible.isEmpty();
            onlyFapAdapter.replace(visible, creatorSnapshot.availabilityLabels());
            refreshPublishedResults(firstBatch);
        }
        updateResultSize();
    }

    private void startOnlyFapSearch(String query) {
        if (SpotlightLinks.looksLikeLink(query)) return;
        cancelSearchWork();
        applyScopeAdapter();
        creatorSnapshot = OnlyFapResultSnapshot.EMPTY;
        if (onlyFapAdapter != null) onlyFapAdapter.replace(visibleCreators());
        activeQuery = query.trim();
        beginSearchTrace();
        final String requestedQuery = activeQuery;
        final int token = generation;
        final Scope requestedScope = Scope.ONLYFAP;
        final ContentPreference requestedCategory = onlyFapCategory;
        creatorSearchFailed = false;
        pendingSources = 1;
        errors.clear();
        progress.setVisibility(View.VISIBLE);
        showStatus(searching(), null);
        searchState.setVisibility(View.VISIBLE);
        searchState.setText("Finding saved creators · Checking sources…");
        SpotlightChrome.footer(searchState, true, false, false);
        requests.add(io.submit(() -> {
            BundledCreatorIndex index = BundledCreatorIndex.get(activity.getApplicationContext());
            List<NativeContentItem> local = OnlyFapCreatorResults.merge(
                    index.matching(requestedQuery, 60),
                    CreatorCatalog.matching(activity.getApplicationContext(), requestedQuery, false, 60), 60);
            if (requestedCategory != ContentPreference.ALL)
                local = CreatorCategoryIndex.filter(activity.getApplicationContext(), requestedCategory, local);
            local.sort(java.util.Comparator.comparingInt((NativeContentItem item) -> index.rank(item, requestedQuery))
                    .thenComparing(item -> CreatorNameMatcher.normalized(item.title)));
            final java.util.Map<String, CreatorProfileAvailability.Status> availability =
                    CreatorProfileAvailability.snapshot(activity.getApplicationContext());
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SEARCH, ZeroChillDiagnostics.Event.LOCAL_RESULTS, local.size());
            final OnlyFapResultSnapshot initial = OnlyFapResultSnapshot.EMPTY.append(local)
                    .annotate(availability, java.util.Collections.emptySet());
            final OnlyFapResultSnapshot[] accumulated = {initial};
            long localElapsed = android.os.SystemClock.elapsedRealtime() - searchStarted;
            activity.runOnUiThread(() -> {
                if (!delivers(token, requestedScope, requestedQuery)) return;
                searchSourceTimings.put("Local creator index", localElapsed);
                publishCreators(initial);
                showCreatorSearchStatus();
            });
            List<NativeContentItem> result = null;
            FapzoneCreatorSearchRepository creatorSearch = new FapzoneCreatorSearchRepository();
            try {
                FapzoneCreatorSearchRepository.ResultListener listener = (partial, complete) -> {
                    if (complete || partial == null || partial.isEmpty()) return;
                    OnlyFapResultSnapshot next = accumulated[0].append(partial)
                            .annotate(CreatorProfileAvailability.snapshot(activity.getApplicationContext()),
                                    creatorSearch.currentProfiles());
                    accumulated[0] = next;
                    activity.runOnUiThread(() -> {
                        if (!delivers(token, requestedScope, requestedQuery)) return;
                        publishCreators(next);
                        showCreatorSearchStatus();
                    });
                };
                result = requestedCategory == ContentPreference.ALL
                        ? creatorSearch.searchAllCreators(activity, requestedQuery, 80, listener)
                        : creatorSearch.searchForCategory(activity, requestedQuery, 80, requestedCategory, listener);
            } catch (Exception ignored) { }
            List<NativeContentItem> creators = result;
            OnlyFapResultSnapshot finished = accumulated[0].append(creators)
                    .annotate(CreatorProfileAvailability.snapshot(activity.getApplicationContext()),
                            creatorSearch.currentProfiles());
            boolean sourcesComplete = creatorSearch.wasComplete();
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SEARCH, ZeroChillDiagnostics.Event.LIVE_RESULTS, creators == null ? 0 : creators.size());
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SEARCH, ZeroChillDiagnostics.Event.SOURCES_COMPLETE, sourcesComplete ? 1 : 0);
            // Catalog decoding and serialization can be costly on large saved catalogs.
            if (!privateMode && creators != null && !Thread.currentThread().isInterrupted())
                CreatorCatalog.remember(activity.getApplicationContext(), creators);
            long sourceElapsed = android.os.SystemClock.elapsedRealtime() - searchStarted;
            activity.runOnUiThread(() -> {
                if (!delivers(token, requestedScope, requestedQuery)) return;
                searchSourceTimings.put("Creator sources", sourceElapsed);
                pendingSources = 0;
                creatorSearchFailed = creators == null || !sourcesComplete;
                publishCreators(finished);
                searchCompletedMs = android.os.SystemClock.elapsedRealtime() - searchStarted;
                AppPerformance.record("Search complete", searchCompletedMs);
                progress.setVisibility(View.GONE);
                showCreatorSearchStatus();
                if (!visibleCreators().isEmpty()) restoreScroll();
            });
        }));
    }

    private boolean delivers(int token, Scope requested, String query) {
        return !destroyed && !activity.isFinishing() && !activity.isDestroyed()
                && token == generation && requested == scope && query.equals(activeQuery);
    }

    private boolean canUseAll() {
        return !destroyed && scope == Scope.ALL && universal != null && universal.current()
                && universal.query.equals(activeQuery);
    }

    private void startAll(String query) {
        cancelSearchWork();
        activeQuery = query;
        beginSearchTrace();
        showLayers(false, true);
        if (universal == null || !universal.query.equals(query) || !universal.current()) {
            grouped.clear();
            universal = new SpotlightSearch(activity, io, query, this::allPage, grouped);
        }
        universal.show();
    }

    // A completed preview is also the first page of its source tab. Never infer pagination
    // from the size of a preview, or treat a failed page as a successful empty response.
    private boolean reuseAll(String query) {
        if (universal == null || !universal.query.equals(query) || !universal.current()) return false;
        if (scope == Scope.SHOWS) {
            Page crazy = universal.completed("CrazyShit");
            Page efukt = universal.completed("EFukt");
            Page kaotic = universal.completed("Kaotic");
            if (crazy == null || efukt == null || kaotic == null) return false;
            crazyVideos = crazy.items;
            efuktVideos = efukt.items;
            kaoticVideos = kaotic.items;
        } else {
            Page page = universal.completed(scope == Scope.ONLYFAP ? "Creators" : scopeLabel(scope));
            if (page == null || scope == Scope.LIBRARY) return false;
            if (scope == Scope.ONLYFAP) {
                if (onlyFapCategory != ContentPreference.ALL || page.creators == null) return false;
                activeQuery = query;
                showCreators(page.creators, false);
                return true;
            }
            accept(scope, 0, page.items);
            if (scope == Scope.BUNKR_ALBUMS) {
                bunkrHasNext = page.hasNext;
                albumHits = page.albumHits;
            }
            if (scope == Scope.EROME) eromeHasNext = page.hasNext;
        }
        activeQuery = query;
        renderResults();
        return true;
    }

    private Page allPage(String name, String query, Consumer<Page> publish) throws Exception {
        if (provider != null) {
            Page page = new Page(provider.search(name, query));
            if (name.equals("Creators")) page.creators = OnlyFapResultSnapshot.EMPTY.append(page.items);
            return page;
        }
        switch (name) {
            case "Library": {
                if (LibraryPrivacy.enabled(activity)) return null;
                Page page = new Page(searchLibrary(query));
                for (MediaCollectionStore.Preview preview : MediaCollectionStore.previews(activity))
                    if (LibrarySearch.matches(query, preview.group.name)) page.collections.add(preview);
                return page;
            }
            case "Creators": {
                List<NativeContentItem> local = BundledCreatorIndex.get(activity.getApplicationContext())
                        .matching(query, 60);
                FapzoneCreatorSearchRepository search = new FapzoneCreatorSearchRepository();
                OnlyFapResultSnapshot initial = OnlyFapResultSnapshot.EMPTY.append(local);
                if (!local.isEmpty()) publish.accept(creatorPage(initial, search));
                OnlyFapResultSnapshot[] accumulated = {initial};
                List<NativeContentItem> live = search.searchAllCreators(activity, query, 80, (items, complete) -> {
                    if (complete || items == null || items.isEmpty()) return;
                    accumulated[0] = accumulated[0].append(items);
                    publish.accept(creatorPage(accumulated[0], search));
                });
                Page page = creatorPage(accumulated[0].append(live), search);
                page.incomplete = !search.wasComplete() || live == null;
                return page;
            }
            case "Bunkr": {
                BunkrRepository.AlbumSearch result = bunkrRepository.searchAlbumPage(activity, query, 1);
                Page page = new Page(result.albums);
                page.albumHits = result.hits;
                page.hasNext = result.hasNext && !page.items.isEmpty();
                return page;
            }
            case "Erome": {
                EromeRepository.SearchPage result = eromeRepository.search(activity, query, 1);
                Page page = new Page(result.items);
                page.hasNext = result.hasNext && !page.items.isEmpty();
                return page;
            }
            default: break;
        }
        String key;
        Callable<List<NativeContentItem>> fetch;
        switch (name) {
            case "CrazyShit":
                key = "SHOWS:0:CrazyShit";
                fetch = () -> ShowsSearch.find(new ShowsSearchQuery(query), repository::searchUrl,
                        (url, page, budget) -> repository.searchPage(activity, url, page, budget),
                        null, items -> publish.accept(new Page(items)));
                break;
            case "EFukt":
                key = "SHOWS:1:EFukt";
                fetch = () -> ShowsSearch.find(new ShowsSearchQuery(query), EfuktRepository::searchUrl,
                        (url, page, budget) -> efuktRepository.searchPage(activity, url, page, budget),
                        null, items -> publish.accept(new Page(items)));
                break;
            case "Kaotic":
                key = "SHOWS:2:Kaotic";
                fetch = () -> webVideoRepository.search(activity, new ShowsSearchQuery(query),
                        items -> publish.accept(new Page(items)));
                break;
            case "BaddieHub":
                key = "BADDIEHUB:0:BaddieHub";
                fetch = () -> baddieHubRepository.search(activity, query);
                break;
            case "XMegaDrive":
                key = "XMEGADRIVE:0:XMegaDrive";
                fetch = () -> xMegaDriveRepository.search(activity, query,
                        items -> publish.accept(new Page(items)));
                break;
            default: throw new IllegalArgumentException("Unknown Spotlight provider");
        }
        List<NativeContentItem> items = resultCache.get(key, query);
        if (items == null) {
            items = fetch.call();
            if (!Thread.currentThread().isInterrupted()) resultCache.put(key, query, items);
        }
        if (name.equals("BaddieHub") && items.stream().anyMatch(BaddieHubRepository::isRandomFallbackMarker))
            return new Page(java.util.Collections.emptyList());
        return new Page(items);
    }

    private Page creatorPage(OnlyFapResultSnapshot snapshot, FapzoneCreatorSearchRepository search) {
        OnlyFapResultSnapshot ranked = snapshot.annotate(CreatorProfileAvailability.snapshot(activity),
                search.currentProfiles());
        Page page = new Page(ranked.results(OnlyFapSearchSource.ALL));
        page.creators = ranked;
        return page;
    }

    private void startShowsSearch(String query) {
        cancelSearchWork();
        applyScopeAdapter();
        clearResults();
        activeQuery = query.trim();
        beginSearchTrace();
        final String requested = activeQuery;
        final int token = generation;
        final Scope requestedScope = Scope.SHOWS;
        errors.clear();
        pendingSources = 3;
        ShowsSearchQuery ranking = new ShowsSearchQuery(requested);
        showsQuery = ranking;
        renderResults();
        source(token, requestedScope, requested, 0, "CrazyShit", () ->
                ShowsSearch.find(ranking, repository::searchUrl,
                        (url, page, budget) -> repository.searchPage(activity, url, page, budget),
                        null, items -> publishPartial(token, requestedScope, requested, 0, items)));
        source(token, requestedScope, requested, 1, "EFukt", () ->
                ShowsSearch.find(ranking, EfuktRepository::searchUrl,
                        (url, page, budget) -> efuktRepository.searchPage(activity, url, page, budget),
                        null, items -> publishPartial(token, requestedScope, requested, 1, items)));
        source(token, requestedScope, requested, 2, "Kaotic", () ->
                webVideoRepository.search(activity, ranking,
                        items -> publishPartial(token, requestedScope, requested, 2, items)));
    }

    private void startXMegaDriveSearch(String query) {
        if (!runsXMegaDrive(scope, query)) return;
        cancelSearchWork();
        applyScopeAdapter();
        clearResults();
        activeQuery = query.trim();
        beginSearchTrace();
        final String requested = activeQuery;
        final int token = generation;
        final Scope requestedScope = Scope.XMEGADRIVE;
        if (!runsXMegaDrive(requestedScope, requested)) return;
        errors.clear();
        pendingSources = 1;
        renderResults();
        source(token, requestedScope, requested, 0, "XMegaDrive", () ->
                xMegaDriveRepository.search(activity, requested,
                        partial -> publishPartial(token, requestedScope, requested, 0, partial)));
    }

    private void startBunkrSearch(String query) {
        cancelSearchWork();
        applyScopeAdapter();
        clearResults();
        activeQuery = query.trim();
        beginSearchTrace();
        final String requested = activeQuery;
        final int token = generation;
        errors.clear();
        pendingSources = 1;
        renderResults();
        fetchBunkrPage(token, requested, 1, false);
    }

    private void fetchBunkrPage(int token, String requested, int page, boolean append) {
        if (page < 1 || destroyed || !requested.equals(activeQuery) || scope != Scope.BUNKR_ALBUMS) return;
        pendingSources = 1;
        if (append) renderResults();
        long started = android.os.SystemClock.elapsedRealtime();
        requests.add(bunkrIo.submit(() -> {
            BunkrRepository.AlbumSearch result = null;
            Exception failure = null;
            try {
                if (!Thread.currentThread().isInterrupted()) {
                    result = bunkrRepository.searchAlbumPage(activity, requested, page);
                }
            } catch (Exception error) {
                failure = error;
            }
            BunkrRepository.AlbumSearch pageResult = result;
            Exception error = failure;
            long elapsed = android.os.SystemClock.elapsedRealtime() - started;
            activity.runOnUiThread(() -> {
                if (!delivers(token, Scope.BUNKR_ALBUMS, requested)) return;
                searchSourceTimings.put("Bunkr", elapsed);
                pendingSources = 0;
                if (error != null || pageResult == null) {
                    if (!append) bunkrResults = new ArrayList<>();
                    bunkrHasNext = false;
                    errors.put(0, "Bunkr");
                } else {
                    errors.remove(0);
                    LinkedHashMap<String, NativeContentItem> merged = new LinkedHashMap<>();
                    if (append) {
                        for (NativeContentItem existing : bunkrResults) {
                            if (existing != null && existing.url != null && !existing.url.isEmpty()) {
                                merged.put(existing.url, existing);
                            }
                        }
                    }
                    albumHits = append ? albumHits.append(pageResult.hits) : pageResult.hits;
                    for (NativeContentItem item : pageResult.albums) {
                        if (item != null && item.url != null && !item.url.isEmpty()) merged.putIfAbsent(item.url, item);
                    }
                    bunkrResults = new ArrayList<>(merged.values());
                    bunkrPage = page;
                    // Pages of file hits may add matches without adding an album.
                    bunkrHasNext = pageResult.hasNext && !pageResult.albums.isEmpty()
                            && bunkrResults.size() < 120 && page < 4;
                    if (page == 1 && !bunkrResults.isEmpty()) {
                        resultCache.put("BUNKR_ALBUMS:0:Bunkr", requested, bunkrResults);
                    }
                }
                renderResults();
                if (pendingSources == 0) saveSnapshot();
            });
        }));
    }

    private void startEromeSearch(String query) {
        if (SpotlightLinks.looksLikeLink(query)) return;
        cancelSearchWork();
        applyScopeAdapter();
        clearResults();
        activeQuery = query.trim();
        beginSearchTrace();
        final String requested = activeQuery;
        final int token = generation;
        errors.clear();
        pendingSources = 1;
        renderResults();
        fetchEromePage(token, requested, 1, false);
    }

    private void fetchEromePage(int token, String requested, int page, boolean append) {
        if (page < 1 || destroyed || !requested.equals(activeQuery) || scope != Scope.EROME) return;
        if (!append) {
            SearchResultCache.Page cached = resultCache.getPage(eromeCacheKey(), requested);
            if (cached != null) {
                eromeResults = cached.items();
                eromePage = 1;
                eromeHasNext = cached.hasNext();
                eromeNeedsVerification = false;
                pendingSources = 0;
                searchSourceTimings.put("Erome", 0L);
                searchCacheHits.add("Erome");
                renderResults();
                saveSnapshot();
                return;
            }
        }
        pendingSources = 1;
        if (append) renderResults();
        long started = android.os.SystemClock.elapsedRealtime();
        final String preference = EromePreference.get(activity).slug;
        requests.add(eromeIo.submit(() -> {
            EromeRepository.SearchPage result = null;
            Exception failure = null;
            try {
                if (!Thread.currentThread().isInterrupted()) {
                    result = eromeRepository.search(activity, requested, page);
                }
            } catch (Exception error) {
                failure = error;
            }
            EromeRepository.SearchPage pageResult = result;
            Exception error = failure;
            long elapsed = android.os.SystemClock.elapsedRealtime() - started;
            activity.runOnUiThread(() -> {
                if (!delivers(token, Scope.EROME, requested)) return;
                if (!preference.equals(EromePreference.get(activity).slug)) return;
                searchSourceTimings.put("Erome", elapsed);
                pendingSources = 0;
                if (error != null || pageResult == null) {
                    eromeNeedsVerification = EromePages.AccessException.find(error) != null;
                    if (!append) eromeResults = new ArrayList<>();
                    // Allow an explicit retry of the interrupted page. The scroll listener
                    // still checks errors so it cannot repeatedly retry an unavailable source.
                    eromeHasNext = append && !eromeResults.isEmpty();
                    errors.put(0, "Erome");
                } else {
                    eromeNeedsVerification = false;
                    errors.remove(0);
                    LinkedHashMap<String, NativeContentItem> merged = new LinkedHashMap<>();
                    if (append) {
                        for (NativeContentItem existing : eromeResults) {
                            if (existing != null && existing.url != null && !existing.url.isEmpty()) {
                                merged.put(existing.url, existing);
                            }
                        }
                    }
                    int before = merged.size();
                    for (NativeContentItem item : pageResult.items) {
                        if (item != null && EromeRepository.isAlbumUrl(item.url)) merged.putIfAbsent(item.url, item);
                    }
                    eromeResults = new ArrayList<>(merged.values());
                    eromePage = page;
                    eromeHasNext = pageResult.hasNext && merged.size() > before
                            && eromeResults.size() < 180 && page < 5;
                    if (page == 1 && !eromeResults.isEmpty()) {
                        resultCache.put(eromeCacheKey(), requested, eromeResults, eromeHasNext);
                    }
                }
                renderResults();
                if (pendingSources == 0) saveSnapshot();
            });
        }));
    }

    private void startBaddieHubSearch(String query) {
        cancelSearchWork();
        applyScopeAdapter();
        clearResults();
        activeQuery = query.trim();
        beginSearchTrace();
        final String requested = activeQuery;
        final int token = generation;
        final Scope requestedScope = Scope.BADDIEHUB;
        errors.clear();
        pendingSources = 1;
        renderResults();
        source(token, requestedScope, requested, 0, "BaddieHub", () ->
                baddieHubRepository.search(activity, requested,
                        partial -> publishPartial(token, requestedScope, requested, 0, partial)));
    }

    private void startLibrarySearch(String query) {
        cancelSearchWork();
        applyScopeAdapter();
        clearResults();
        activeQuery = query.trim();
        beginSearchTrace();
        final String requested = activeQuery;
        final int token = generation;
        final Scope requestedScope = Scope.LIBRARY;
        libraryOwner = ZeroChillSessionStore.currentUserId(activity);
        errors.clear();
        pendingSources = 1;
        renderResults();
        source(token, requestedScope, requested, 0, "Library", () -> searchLibrary(requested));
    }

    private void publishPartial(int token, Scope requested, String query, int id,
                                List<NativeContentItem> items) {
        if (items == null || items.isEmpty()) return;
        List<NativeContentItem> copy = new ArrayList<>(items);
        activity.runOnUiThread(() -> {
            if (!delivers(token, requested, query)) return;
            accept(requested, id, copy);
            renderResults();
        });
    }

    private void source(int token, Scope requested, String query, int id, String title,
                        Callable<List<NativeContentItem>> fetch) {
        source(io, token, requested, query, id, title, fetch);
    }

    private void source(ExecutorService executor, int token, Scope requested, String query, int id,
                        String title, Callable<List<NativeContentItem>> fetch) {
        String cacheKey = requested.name() + ":" + id + ":" + title;
        if (requested != Scope.LIBRARY) {
            List<NativeContentItem> cached = resultCache.get(cacheKey, query);
            if (cached != null) {
                pendingSources = Math.max(0, pendingSources - 1);
                searchSourceTimings.put(title, 0L);
                searchCacheHits.add(title);
                ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SEARCH, ZeroChillDiagnostics.Event.SEARCH_CACHE_HIT, SmartCacheDiagnostics.Provider.UNKNOWN, cached.size());
                accept(requested, id, cached);
                renderResults();
                if (pendingSources == 0) saveSnapshot();
                return;
            }
        }
        long started = android.os.SystemClock.elapsedRealtime();
        requests.add(executor.submit(() -> {
            List<NativeContentItem> items = null;
            List<MediaCollectionStore.Preview> collections = new ArrayList<>();
            try {
                if (Thread.currentThread().isInterrupted()) return;
                items = provider == null ? fetch.call() : provider.search(title, query);
                if (requested == Scope.LIBRARY && !Thread.currentThread().isInterrupted()) {
                    for (MediaCollectionStore.Preview preview : MediaCollectionStore.previews(activity))
                        if (LibrarySearch.matches(query, preview.group.name)) collections.add(preview);
                }
            } catch (Exception ignored) { }
            List<NativeContentItem> result = items;
            long elapsed = android.os.SystemClock.elapsedRealtime() - started;
            activity.runOnUiThread(() -> {
                if (!delivers(token, requested, query)) return;
                if (requested == Scope.LIBRARY) {
                    if (!libraryOwner.equals(ZeroChillSessionStore.currentUserId(activity))) {
                        startLibrarySearch(query);
                        return;
                    }
                    libraryCollections = collections;
                }
                searchSourceTimings.put(title, elapsed);
                pendingSources = Math.max(0, pendingSources - 1);
                if (result == null) {
                    ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SEARCH, ZeroChillDiagnostics.Event.SEARCH_FAILURE, id);
                    errors.put(id, title);
                } else {
                    ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SEARCH, ZeroChillDiagnostics.Event.LIVE_RESULTS, SmartCacheDiagnostics.Provider.UNKNOWN, result.size());
                    ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SEARCH, ZeroChillDiagnostics.Event.SOURCE_ELAPSED, SmartCacheDiagnostics.Provider.UNKNOWN, (int) Math.min(Integer.MAX_VALUE, elapsed));
                    accept(requested, id, result);
                    if (requested != Scope.LIBRARY) resultCache.put(cacheKey, query, result);
                }
                renderResults();
                if (pendingSources == 0 && requested != Scope.LIBRARY) saveSnapshot();
            });
        }));
    }

    private void accept(Scope requested, int id, List<NativeContentItem> result) {
        if (requested == Scope.SHOWS) {
            if (id == 0) crazyVideos = result;
            else if (id == 1) efuktVideos = result;
            else if (id == 2) kaoticVideos = result;
        } else if (requested == Scope.XMEGADRIVE) xmegaResults = result;
        else if (requested == Scope.BUNKR_ALBUMS) bunkrResults = result;
        else if (requested == Scope.EROME) eromeResults = result;
        else if (requested == Scope.BADDIEHUB) baddieResults = result;
        else if (requested == Scope.LIBRARY) library = result;
    }

    private void saveSnapshot() {
        if (privateMode || scope == Scope.ALL || scope == Scope.LIBRARY || picking || !errors.isEmpty()) return;
        try {
            JSONObject data = new JSONObject().put("query", activeQuery);
            data.put("scope", scope.name());
            data.put("complete", pendingSources == 0);
            data.put("crazyVideos", ContentItemCodec.encodeList(crazyVideos, 80));
            data.put("efuktVideos", ContentItemCodec.encodeList(efuktVideos, 80));
            data.put("kaoticVideos", ContentItemCodec.encodeList(kaoticVideos, 80));
            data.put("xmega", ContentItemCodec.encodeList(xmegaResults, 40));
            data.put("bunkrAlbums", ContentItemCodec.encodeList(bunkrResults, 120));
            data.put("eromeAlbums", ContentItemCodec.encodeList(eromeResults, 180));
            data.put("eromePreference", EromePreference.get(activity).slug);
            data.put("eromePage", eromePage);
            data.put("eromeHasNext", eromeHasNext);
            data.put("bunkrPage", bunkrPage);
            data.put("bunkrHasNext", bunkrHasNext);
            data.put("baddie", ContentItemCodec.encodeList(baddieResults, 48));
            data.put("library", ContentItemCodec.encodeList(library, 80));
            ScreenSnapshotStore.save(activity, snapshotId, data);
        } catch (Exception ignored) { }
    }

    private boolean restoreSnapshot(JSONObject data) {
        if (data == null || !activeQuery.equals(data.optString("query"))) return false;
        if (!scope.name().equals(data.optString("scope"))) return false;
        if (scope == Scope.EROME
                && !EromePreference.get(activity).slug.equals(data.optString("eromePreference", "all"))) return false;
        crazyVideos = ContentItemCodec.decodeList(data.optJSONArray("crazyVideos"), 80);
        efuktVideos = ContentItemCodec.decodeList(data.optJSONArray("efuktVideos"), 80);
        kaoticVideos = ContentItemCodec.decodeList(data.optJSONArray("kaoticVideos"), 80);
        xmegaResults = ContentItemCodec.decodeList(data.optJSONArray("xmega"), 40);
        bunkrResults = ContentItemCodec.decodeList(data.optJSONArray("bunkrAlbums"), 120);
        eromeResults = ContentItemCodec.decodeList(data.optJSONArray("eromeAlbums"), 180);
        eromeHasNext = data.optBoolean("eromeHasNext", false);
        eromePage = Math.max(1, data.optInt("eromePage", 1));
        bunkrPage = Math.max(1, data.optInt("bunkrPage", 1));
        bunkrHasNext = data.optBoolean("bunkrHasNext", false);
        baddieResults = ContentItemCodec.decodeList(data.optJSONArray("baddie"), 48);
        library = ContentItemCodec.decodeList(data.optJSONArray("library"), 80);
        pendingSources = data.optBoolean("complete", false) ? 0 : pendingSources;
        renderResults();
        return data.optBoolean("complete", false);
    }

    private List<NativeContentItem> searchLibrary(String query) {
        LinkedHashMap<String, NativeContentItem> result = new LinkedHashMap<>();
        try {
            for (FavoriteStore.Item saved : FavoriteStore.load(activity)) {
                NativeContentItem content = saved.content;
                if (!LibrarySearch.matches(query, saved.title, saved.url,
                        content == null ? "" : content.title,
                        content == null ? "" : content.uploader,
                        content == null ? "" : content.description,
                        content == null ? "" : content.searchQuery)) continue;
                NativeContentItem item = content == null
                        ? new NativeContentItem(NativeContentItem.KIND_MEDIA, saved.title, saved.url, "", "", "Library", "")
                        : content;
                putLibrary(result, item);
            }
        } catch (Exception ignored) { }
        try {
            for (PlaybackHistoryStore.Item history : PlaybackHistoryStore.load(activity)) {
                NativeContentItem content = history.content;
                if (!LibrarySearch.matches(query, history.title, history.pageUrl,
                        content == null ? "" : content.title,
                        content == null ? "" : content.uploader,
                        history.progressPercent() > 0 ? history.progressPercent() + "% watched" : "")) continue;
                NativeContentItem item = content != null ? content : new NativeContentItem(
                        NativeContentItem.KIND_MEDIA, history.title, history.pageUrl, history.posterUrl,
                        "", "Library", "",
                        history.progressPercent() > 0 ? history.progressPercent() + "% watched" : "");
                putLibrary(result, item);
            }
        } catch (Exception ignored) { }
        try {
            for (VideoDownloadStore.Entry download : VideoDownloadStore.entries(activity)) {
                if (!LibrarySearch.matches(query, download.title, download.pageUrl, download.mediaUrl,
                        download.content == null ? "" : download.content.title)) continue;
                NativeContentItem item = download.content != null ? download.content : new NativeContentItem(
                        NativeContentItem.KIND_MEDIA,
                        download.title.isEmpty() ? "Download" : download.title,
                        download.pageUrl.isEmpty() ? download.mediaUrl : download.pageUrl,
                        download.imageUrl, "", "Library", "", "Download");
                if (item.url == null || item.url.isEmpty()) continue;
                putLibrary(result, item);
            }
        } catch (Exception ignored) { }
        try {
            String owner = ZeroChillSessionStore.currentUserId(activity);
            for (NativeContentItem liked : SocialContentContextStore.likedVideos(activity, owner)) {
                if (liked == null) continue;
                if (!LibrarySearch.matches(query, liked.title, liked.url, liked.uploader,
                        liked.description, liked.searchQuery)) continue;
                putLibrary(result, liked);
            }
        } catch (Exception ignored) { }
        try {
            for (CreatorCatalog.FavoriteGroup group : CreatorCatalog.favoriteGroups(activity)) {
                if (group == null || group.item == null) continue;
                NativeContentItem creator = group.item;
                if (!LibrarySearch.matches(query, creator.title, creator.url, creator.searchQuery, creator.uploader)) continue;
                putLibrary(result, creator);
            }
        } catch (Exception ignored) { }
        ArrayList<NativeContentItem> items = new ArrayList<>(result.values());
        return items.size() > 80 ? new ArrayList<>(items.subList(0, 80)) : items;
    }

    private void putLibrary(LinkedHashMap<String, NativeContentItem> result, NativeContentItem item) {
        if (item == null || item.url == null || item.url.isEmpty() || result.containsKey(item.url)) return;
        result.put(item.url, item);
    }

    private void renderResults() {
        if (activeQuery.isEmpty() || adapter == null || scope == Scope.ONLYFAP) return;
        ArrayList<GlobalSearchAdapter.Entry> output = new ArrayList<>();
        if (scope == Scope.SHOWS) {
            if (showsQuery == null) showsQuery = new ShowsSearchQuery(activeQuery);
            rankedShows = showsQuery.rank(3 * ShowsSearch.SOURCE_LIMIT, crazyVideos, efuktVideos, kaoticVideos);
            appendSection(output, "Shows", rankedShows, GlobalSearchAdapter.SOURCE_REMOTE, rankedShows.size());
        } else if (scope == Scope.XMEGADRIVE) {
            appendKind(output, "Videos", SearchRelevance.prefer(activeQuery, xmegaResults), false);
            appendKind(output, "Categories", xmegaResults, true);
        } else if (scope == Scope.BUNKR_ALBUMS) {
            appendSection(output, "Albums", SearchRelevance.prefer(activeQuery, bunkrResults),
                    GlobalSearchAdapter.SOURCE_REMOTE, 120);
        } else if (scope == Scope.EROME) {
            appendSection(output, "Albums", SearchRelevance.prefer(activeQuery, eromeResults),
                    GlobalSearchAdapter.SOURCE_ALBUM, 180);
        } else if (scope == Scope.BADDIEHUB) {
            appendBaddieResults(output);
        } else if (scope == Scope.LIBRARY) {
            if (!libraryCollections.isEmpty()) {
                output.add(GlobalSearchAdapter.Entry.section("My Collections  •  " + libraryCollections.size()));
                for (MediaCollectionStore.Preview preview : libraryCollections) {
                    output.add(GlobalSearchAdapter.Entry.collection(preview, v -> {
                        if (destroyed || scope != Scope.LIBRARY || !libraryCollections.contains(preview)) return;
                        if (!libraryOwner.equals(ZeroChillSessionStore.currentUserId(activity))
                                || MediaCollectionStore.find(activity, preview.group.id) == null) {
                            startLibrarySearch(activeQuery);
                            return;
                        }
                        haptic(v);
                        activity.startActivity(FavoritesActivity.collection(activity, preview.group.id));
                    }));
                }
            }
            appendSection(output, "Library", SearchRelevance.prefer(activeQuery, library),
                    GlobalSearchAdapter.SOURCE_LIBRARY, 80);
        }
        if (!output.isEmpty() && !firstResultsRecorded && searchStarted > 0) {
            firstResultsRecorded = true;
            searchFirstResultMs = android.os.SystemClock.elapsedRealtime() - searchStarted;
            AppPerformance.record("Search first results", searchFirstResultMs);
        }
        if (pendingSources == 0 && searchStarted > 0L && searchCompletedMs < 0L) {
            searchCompletedMs = android.os.SystemClock.elapsedRealtime() - searchStarted;
            AppPerformance.record("Search complete", searchCompletedMs);
        }
        boolean firstBatch = adapter.getItemCount() == 0 && !output.isEmpty();
        adapter.replace(output, scope == Scope.SHOWS);
        refreshPublishedResults(firstBatch);
        progress.setVisibility(pendingSources > 0 ? View.VISIBLE : View.GONE);
        String unavailable = unavailableNow();
        searchState.setVisibility(View.VISIBLE);
        searchState.setText(pendingSources > 0
                ? ((scope == Scope.EROME && eromePage > 1) || (scope == Scope.BUNKR_ALBUMS && bunkrPage > 1)
                    ? "Loading more…"
                    : "Searching " + scopeLabel(scope) + " · " + pendingSources + " remaining")
                : unavailable.isEmpty() ? scopeLabel(scope) + " search complete"
                : "Unavailable: " + unavailable + " · Tap to retry");
        boolean more = pendingSources == 0 && unavailable.isEmpty()
                && (scope == Scope.EROME && eromeHasNext || scope == Scope.BUNKR_ALBUMS && bunkrHasNext);
        if (more) {
            int count = scope == Scope.EROME ? eromeResults.size() : bunkrResults.size();
            searchState.setText(count + (count == 1 ? " album" : " albums") + " · Load more");
        }
        SpotlightChrome.footer(searchState, pendingSources > 0, !unavailable.isEmpty(), more);
        if (output.isEmpty()) {
            if (pendingSources > 0) {
                showStatus(searching(), null);
            } else if (scope == Scope.BUNKR_ALBUMS && !unavailable.isEmpty()) {
                showStatus("Bunkr search is unavailable.\nTap here to open this search in your browser. "
                                + "Browser verification may be required and does not guarantee native access.",
                        v -> BunkrPlaybackDiagnostics.openPage(activity, BunkrRepository.searchUrl(activeQuery)));
            } else if (scope == Scope.EROME && !unavailable.isEmpty()) {
                showStatus(eromeNeedsVerification
                        ? "Erome asked for verification.\nTap here to open this search in your browser. Native results stay empty until you finish that yourself."
                        : "Erome search is unavailable.\nTap here to open this search in your browser.",
                        v -> EromeRepository.openForVerification(
                                activity, EromeRepository.searchUrl(activeQuery, Math.max(1, eromePage))));
            } else {
                showStatus(!unavailable.isEmpty()
                        ? "Some sources could not be reached.\nTap the message below to retry."
                        : "No matches for “" + activeQuery + "”\nTry a shorter or more general search.", null);
            }
        } else {
            showStatus("", null);
            restoreScroll();
        }
    }

    private void appendBaddieResults(List<GlobalSearchAdapter.Entry> output) {
        boolean randomFallback = false;
        ArrayList<NativeContentItem> items = new ArrayList<>();
        if (baddieResults != null) {
            for (NativeContentItem item : baddieResults) {
                if (BaddieHubRepository.isRandomFallbackMarker(item)) {
                    randomFallback = true;
                    continue;
                }
                if (item != null) items.add(item);
            }
        }
        if (!randomFallback) {
            appendKind(output, "Videos", SearchRelevance.prefer(activeQuery, baddieResults), false);
            appendKind(output, "Categories", baddieResults, true);
            return;
        }
        output.add(GlobalSearchAdapter.Entry.NO_MATCH);
        appendKind(output, "Random videos", items, false);
        appendKind(output, "Categories", items, true);
    }

    private void appendKind(List<GlobalSearchAdapter.Entry> out, String title,
                            List<NativeContentItem> items, boolean categories) {
        if (items == null || items.isEmpty()) return;
        ArrayList<NativeContentItem> matched = new ArrayList<>();
        for (NativeContentItem item : items) {
            if (item == null) continue;
            if (categories == item.isCategory()) matched.add(item);
        }
        appendSection(out, title, matched, GlobalSearchAdapter.SOURCE_REMOTE, 40);
    }

    private String unavailableNow() {
        ArrayList<String> unavailable = new ArrayList<>();
        for (String error : errors.values()) if (error != null && !error.isEmpty()) unavailable.add(error);
        return String.join(", ", unavailable);
    }

    private String eromeCacheKey() {
        return "EROME:" + EromePreference.get(activity).slug + ":0:Erome";
    }

    static String scopeLabel(Scope value) {
        switch (value) {
            case ALL: return "All";
            case ONLYFAP: return "OnlyFap";
            case BUNKR_ALBUMS: return "Bunkr";
            case EROME: return "Erome";
            case XMEGADRIVE: return "XMegaDrive";
            case BADDIEHUB: return "BaddieHub";
            case LIBRARY: return "Library";
            case SHOWS:
            default: return "Shows";
        }
    }

    private void appendSection(List<GlobalSearchAdapter.Entry> out, String title,
                               List<NativeContentItem> items, int source, int limit) {
        if (items == null || items.isEmpty()) return;
        out.add(GlobalSearchAdapter.Entry.section(title + "  •  " + items.size()));
        int count = Math.min(limit, items.size());
        for (int i = 0; i < count; i++) {
            NativeContentItem item = items.get(i);
            out.add(GlobalSearchAdapter.Entry.item(item, source, resultProvider(item)));
        }
    }

    private String resultProvider(NativeContentItem item) {
        if (scope != Scope.SHOWS) return scopeLabel(scope);
        if (containsResult(crazyVideos, item)) return "CrazyShit";
        if (containsResult(efuktVideos, item)) return "EFukt";
        if (containsResult(kaoticVideos, item)) return "Kaotic";
        return "Shows";
    }

    private static boolean containsResult(List<NativeContentItem> items, NativeContentItem target) {
        if (target == null || items == null) return false;
        for (NativeContentItem item : items) {
            if (item != null && target.url.equals(item.url)) return true;
        }
        return false;
    }

    private void restoreScroll() {
        if (pendingAnchor != null && (pendingSources == 0 || recycler.getAdapter().getItemCount() > pendingAnchor.first)) {
            pendingAnchor.restoreAnchor();
            pendingAnchor = null;
        }
        if (restoredScroll != null && recycler.getLayoutManager() != null) {
            recycler.getLayoutManager().onRestoreInstanceState(restoredScroll);
            restoredScroll = null;
        }
    }

    private void openResult(NativeContentItem item) { openResult(scope, item); }

    private void openResult(Scope source, NativeContentItem item) {
        if (item == null || item.url == null || item.url.isEmpty()) return;
        if (!item.isCreator()) rememberQuery();
        haptic(recycler);
        if (item.isCreator()) {
            openCreator(item);
            return;
        }
        if (item.isSeries() || item.isCategory()) {
            boolean nativeAlbum = BunkrRepository.isAlbumUrl(item.url) || EromeRepository.isAlbumUrl(item.url);
            Intent details = source == Scope.SHOWS || nativeAlbum
                    ? NativeFeedBrowserActivity.createShowDetails(activity, item, feedSource(item))
                    : NativeFeedBrowserActivity.create(activity, item.title, item.url, false, feedSource(item));
            if (nativeAlbum && (source == Scope.BUNKR_ALBUMS || source == Scope.EROME)) {
                Page all = canUseAll() ? universal.completed(scopeLabel(source)) : null;
                AlbumSearchHits hits = all != null ? all.albumHits : albumHits;
                hits.attach(details, item, activeQuery);
            }
            activity.startActivity(details);
            return;
        }

        if (item.isImage() || PawchiveRepository.isDirectMedia(item.url)) {
            SavedGalleryMedia.open(activity, item);
            return;
        }
        if (source == Scope.LIBRARY) {
            LibraryPlayback.Route libraryRoute = LibraryPlayback.route(item);
            if (libraryRoute == LibraryPlayback.Route.EROME_ALBUM) {
                LibraryPlayback.openAlbum(activity, item);
                return;
            }
            if (libraryRoute == LibraryPlayback.Route.EROME_MEDIA || libraryRoute == LibraryPlayback.Route.GALLERY) {
                progress.setVisibility(View.VISIBLE);
                final int requestGeneration = generation;
                io.execute(() -> {
                    NativeContentItem full = LibraryPlayback.recover(activity, item);
                    long resume = LibraryPlayback.resumePosition(activity, full.url);
                    activity.runOnUiThread(() -> {
                        if (destroyed || activity.isFinishing() || requestGeneration != generation) return;
                        progress.setVisibility(View.GONE);
                        if (LibraryPlayback.route(full) == LibraryPlayback.Route.GALLERY || full.isImage()) {
                            SavedGalleryMedia.open(activity, full);
                        } else LibraryPlayback.openMedia(activity, full, resume);
                    });
                });
                return;
            }
        }
        progress.setVisibility(View.VISIBLE);
        final int requestGeneration = generation;
        final Scope requestedScope = source;
        final Scope origin = scope;
        final List<NativeContentItem> watchItems = new ArrayList<>();
        if (requestedScope == Scope.SHOWS) {
            watchItems.addAll(origin == Scope.ALL ? universal.items(source) : rankedShows);
        } else if (requestedScope == Scope.LIBRARY) {
            for (NativeContentItem candidate : origin == Scope.ALL ? universal.items(source) : library) {
                if (LibraryPlayback.route(candidate) == LibraryPlayback.Route.SHOWS) watchItems.add(candidate);
            }
        }
        io.execute(() -> {
            CrazyShitRepository.StreamInfo stream = null;
            Throwable resolveError = null;
            long libraryResume = requestedScope == Scope.LIBRARY
                    ? LibraryPlayback.resumePosition(activity, item.url) : -1L;
            try { stream = PlayableSourceRouter.resolve(activity, item.url); }
            catch (Exception error) { resolveError = error; }
            CrazyShitRepository.StreamInfo resolved = stream;
            Throwable failure = resolveError;
            activity.runOnUiThread(() -> {
                if (destroyed || activity.isFinishing() || requestGeneration != generation
                        || origin != scope) return;
                progress.setVisibility(View.GONE);
                if (resolved == null || resolved.mediaUrl == null || resolved.mediaUrl.isEmpty()) {
                    if (BunkrMaintenanceUi.showIfConfirmed(activity, item.url, failure,
                            () -> openResult(source, item))) return;
                    ZeroChillToast.makeText(activity, "Couldn't resolve this video natively right now.",
                            ZeroChillToast.LENGTH_SHORT).show();
                    return;
                }
                Intent playback = new Intent(activity, VideoDetailActivity.class);
                playback.putExtra(PlayerActivity.EXTRA_MEDIA_URL, resolved.mediaUrl);
                playback.putExtra(PlayerActivity.EXTRA_PAGE_URL,
                        requestedScope == Scope.SHOWS || requestedScope == Scope.LIBRARY
                                ? item.url : resolved.pageUrl);
                playback.putExtra(PlayerActivity.EXTRA_TITLE,
                        item.title == null || item.title.trim().isEmpty() ? resolved.title : item.title);
                playback.putExtra(VideoDetailActivity.EXTRA_VIEWS, item.views);
                playback.putExtra(VideoDetailActivity.EXTRA_UPLOADER, item.uploader);
                playback.putExtra(VideoDetailActivity.EXTRA_COMMENTS, item.comments);
                playback.putExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER, resolved.requestReferer);
                putPlaybackSource(playback, item);
                boolean libraryShows = requestedScope == Scope.LIBRARY && LibraryPlayback.route(item) == LibraryPlayback.Route.SHOWS;
                if (requestedScope == Scope.SHOWS || libraryShows) {
                    ShowsWatchSession.attach(playback, watchItems, false, "Shows");
                } else if (requestedScope == Scope.LIBRARY) {
                    String album = LibraryPlayback.bunkrAlbum(LibraryPlayback.recover(activity, item));
                    if (!album.isEmpty()) {
                        playback.putExtra(VideoDetailActivity.EXTRA_RELATED_FEED_URL, album);
                        playback.putExtra(VideoDetailActivity.EXTRA_SOURCE, NativeFeedBrowserActivity.SOURCE_BUNKR);
                        playback.putExtra(VideoDetailActivity.EXTRA_LIBRARY_CONTEXT, true);
                    } else if (!OnlyFapVideoMetadata.applies(item) || BunkrRepository.isBunkrUrl(item.url)) {
                        playback.putExtra(VideoDetailActivity.EXTRA_SUPPRESS_RELATED, true);
                    }
                }
                if (libraryResume > 0L) {
                    playback.putExtra(PlayerActivity.EXTRA_START_POSITION, libraryResume);
                }
                try {
                    String agent = WebSettings.getDefaultUserAgent(activity);
                    if (XMegaDriveRepository.isXMegaDriveUrl(item.url)
                            || (resolved.pageUrl != null && XMegaDriveRepository.isXMegaDriveUrl(resolved.pageUrl))) {
                        String session = XMegaDriveBrowserFetch.sessionUserAgent();
                        if (session != null && !session.trim().isEmpty()) agent = session.trim();
                    }
                    playback.putExtra(PlayerActivity.EXTRA_USER_AGENT, agent);
                } catch (Exception ignored) { }
                try {
                    String cookies = CookieManager.getInstance().getCookie(resolved.mediaUrl);
                    if ((cookies == null || cookies.isEmpty()) && resolved.pageUrl != null) {
                        cookies = CookieManager.getInstance().getCookie(resolved.pageUrl);
                    }
                    if (cookies != null) playback.putExtra(PlayerActivity.EXTRA_COOKIES, cookies);
                } catch (Exception ignored) { }
                activity.startActivity(playback);
            });
        });
    }

    private String feedSource(NativeContentItem item) {
        String url = item == null || item.url == null ? "" : item.url;
        if (XMegaDriveRepository.isCategoryUrl(url) || XMegaDriveRepository.isXMegaDriveUrl(url))
            return NativeFeedBrowserActivity.SOURCE_XMEGADRIVE;
        if (BaddieHubRepository.isBaddieHubUrl(url)) return NativeFeedBrowserActivity.SOURCE_BADDIEHUB;
        if (WebVideoSourceRepository.isKaoticUrl(url)) return NativeFeedBrowserActivity.SOURCE_KAOTIC;
        if (BunkrRepository.isAlbumUrl(url)) return NativeFeedBrowserActivity.SOURCE_BUNKR;
        if (EromeRepository.isAlbumUrl(url)) return NativeFeedBrowserActivity.SOURCE_EROME;
        if (EfuktRepository.isEfuktUrl(url)) return NativeFeedBrowserActivity.SOURCE_EFUKT;
        return NativeFeedBrowserActivity.SOURCE_CRAZYSHIT;
    }

    private void putPlaybackSource(Intent playback, NativeContentItem item) {
        String url = item.url == null ? "" : item.url;
        if (XMegaDriveRepository.isXMegaDriveUrl(url)) {
            playback.putExtra(VideoDetailActivity.EXTRA_SOURCE, NativeFeedBrowserActivity.SOURCE_XMEGADRIVE);
        } else if (BaddieHubRepository.isBaddieHubUrl(url)) {
            playback.putExtra(VideoDetailActivity.EXTRA_SOURCE, NativeFeedBrowserActivity.SOURCE_BADDIEHUB);
        } else if (WebVideoSourceRepository.isKaoticUrl(url)) {
            playback.putExtra(VideoDetailActivity.EXTRA_SOURCE, NativeFeedBrowserActivity.SOURCE_KAOTIC);
        } else if (BunkrRepository.isBunkrUrl(url)) {
            playback.putExtra(VideoDetailActivity.EXTRA_SOURCE, NativeFeedBrowserActivity.SOURCE_BUNKR);
        } else if (EfuktRepository.isEfuktUrl(url)) {
            playback.putExtra(VideoDetailActivity.EXTRA_RELATED_FEED_URL, EfuktRepository.SERIES);
            playback.putExtra(VideoDetailActivity.EXTRA_SOURCE, NativeFeedBrowserActivity.SOURCE_EFUKT);
        }
    }

    void focus() {
        input.requestFocus();
        input.post(() -> {
            if (!destroyed && input.isAttachedToWindow()) {
                ((android.view.inputmethod.InputMethodManager) activity.getSystemService(
                        Activity.INPUT_METHOD_SERVICE)).showSoftInput(input,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    boolean back() {
        androidx.core.view.WindowInsetsCompat insets =
                androidx.core.view.ViewCompat.getRootWindowInsets(view);
        if (insets != null && insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())) {
            BrowseUi.hideKeyboard(activity, input);
            input.clearFocus();
        } else dismiss.run();
        return true;
    }

    private void afterLayout(Runnable action) {
        if (view.getWidth() > 0 && view.getHeight() > 0) { action.run(); return; }
        view.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                view.getViewTreeObserver().removeOnPreDrawListener(this);
                action.run();
                return true;
            }
        });
    }

    void morph(View source, boolean expanding, Runnable finished) {
        if (closing && expanding) return;
        closing = !expanding;
        if (morphAnimator != null) { morphAnimator.removeAllListeners(); morphAnimator.cancel(); }
        if (!expanding) {
            BrowseUi.hideKeyboard(activity, input);
            if (resultsAnimator != null) { resultsAnimator.removeAllListeners(); resultsAnimator.cancel(); }
            // Return to the retained page in this Back dispatch, even if the
            // opening morph has not laid out yet. close() cancels pending work.
            finished.run();
            return;
        }
        if (expanding && morphProgress == 0f) {
            header.setAlpha(0f);
            favoriteSurface.setAlpha(0f);
            scopeSurface.setAlpha(0f);
        }
        if (expanding) {
            androidx.core.view.WindowInsetsCompat insets =
                    androidx.core.view.ViewCompat.getRootWindowInsets(source);
            if (insets != null) androidx.core.view.ViewCompat.dispatchApplyWindowInsets(view, insets);
        }
        afterLayout(() -> {
            if (destroyed) return;
            header.setAlpha(1f);
            int[] start = new int[2], root = new int[2];
            source.getLocationInWindow(start); view.getLocationInWindow(root);
            float targetX = shell.getPaddingLeft() + dp(14);
            float targetY = shell.getPaddingTop() + dp(8);
            float targetWidth = shell.getWidth() - shell.getPaddingLeft() - shell.getPaddingRight() - dp(88);
            float originX = start[0] - root[0], originY = start[1] - root[1];
            float originWidth = Math.max(dp(44), source.getWidth());
            float originHeight = Math.max(dp(48), source.getHeight());
            morphAnimator = android.animation.ValueAnimator.ofFloat(morphProgress, expanding ? 1f : 0f);
            morphAnimator.setDuration(ZeroChillMotion.animationsEnabled(activity)
                    ? Math.round(260L * Math.abs((expanding ? 1f : 0f) - morphProgress)) : 0L);
            morphAnimator.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
            morphAnimator.addUpdateListener(a -> {
                float amount = (float) a.getAnimatedValue(); morphProgress = amount;
                float width = originWidth + (targetWidth - originWidth) * amount;
                float height = originHeight + (dp(56) - originHeight) * amount;
                float left = originX + (targetX - originX) * amount;
                float top = originY + (targetY - originY) * amount;
                shell.setPillBounds(new android.graphics.RectF(left, top, left + width, top + height));
                searchIcon.setTranslationX(-dp(4) * (1f - amount));
                searchIcon.setTranslationY(-dp(4) * (1f - amount));
                input.setAlpha(amount); clear.setAlpha(amount);
                favoriteSurface.setAlpha(amount);
                scopeSurface.setAlpha(amount);
                if (!expanding) { resultsControls.setAlpha(amount); resultSurface.setAlpha(amount); }
            });
            morphAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    if (expanding && !closing) { shell.setPillBounds(null); focus(); }
                    finished.run();
                }
            });
            morphAnimator.start();
        });
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private void haptic(View target) {
        if (!activity.getSharedPreferences("app_prefs", Activity.MODE_PRIVATE).getBoolean("haptics_enabled", true)) return;
        target.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    void resume() {
        if (showingRecent()) { showRecentSearches(); updateContentVisibility(); }
        else if (scope == Scope.ALL && universal != null) {
            if (universal.current()) grouped.refresh();
            else {
                cancelSearchWork();
                grouped.clear();
                universal = null;
                activeQuery = "";
                showPicks(input.getText().toString().trim());
            }
        }
        else if (scope == Scope.LIBRARY && !activeQuery.isEmpty()
                && !libraryOwner.equals(ZeroChillSessionStore.currentUserId(activity))) startLibrarySearch(activeQuery);
        else if (scope == Scope.ONLYFAP && onlyFapAdapter != null) onlyFapAdapter.notifyDataSetChanged();
        else if (adapter != null) adapter.notifyDataSetChanged();
    }

    void save(Bundle state) {
        state.putBoolean("private", privateMode);
        state.putString("scope", scope.name());
        if (privateMode || SpotlightLinks.looksLikeLink(input.getText().toString())
                || (scope == Scope.LIBRARY && LibraryPrivacy.enabled(activity))) return;
        state.putString("typed", input.getText().toString());
        state.putString("active", activeQuery);
        state.putString("onlyFapSource", onlyFapSource.name());
        state.putString("onlyFapCategory", onlyFapCategory.name());
        state.putString("snapshot", snapshotId);
        state.putBoolean("preview", previewMode);
        if (scope == Scope.ALL) {
            if (canUseAll()) state.putParcelable("groupScroll", grouped.saveScroll());
            return;
        }
        if (adapter != null) adapter.saveOrder(state);
        try { state.putString("creators", ContentItemCodec.encodeList(creatorSnapshot.results(OnlyFapSearchSource.ALL), 80).toString()); }
        catch (Exception ignored) { }
        state.putParcelable("scroll", recycler.getLayoutManager().onSaveInstanceState());
        if (scope != Scope.ONLYFAP && scope != Scope.LIBRARY) saveSnapshot();
    }

    void close() {
        SpotlightActions.cancelPending(activity);
        destroyed = true;
        if (universal != null) universal.pause();
        availabilityWatch.stop();
        if (morphAnimator != null) { morphAnimator.removeAllListeners(); morphAnimator.cancel(); }
        if (resultsAnimator != null) { resultsAnimator.removeAllListeners(); resultsAnimator.cancel(); }
        generation++;
        searchHandler.removeCallbacksAndMessages(null);
        for (Future<?> request : requests) request.cancel(true);
        requests.clear();
        if (adapter != null) adapter.close();
        io.shutdownNow();
        bunkrIo.shutdownNow();
        eromeIo.shutdownNow();
    }
}
