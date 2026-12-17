package com.webapp.crazyshit;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/** Debounced live lookups with immediate local matches and stale-response rejection. */
final class CreatorSuggestionsController {
    private static final long LOCAL_DEBOUNCE_MS = 70L;

    private final Activity activity;
    private final EditText input;
    private final LinearLayout panel;
    private final TextView hint;
    private final CreatorListAdapter adapter;
    private final TextView searchAll;
    private Runnable searchAction;
    private boolean floating;
    private RecyclerView recycler;
    private java.util.function.Consumer<Boolean> visibilityChanged;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private Future<?> request;
    private Future<?> localRequest;
    private volatile int generation;
    private ContentPreference mode;
    private boolean closed;
    private boolean active = true;
    private Runnable debounce;
    private Runnable localDebounce;
    interface Lookup { List<NativeContentItem> find(android.content.Context context, String query) throws Exception; }
    interface LocalLookup { List<NativeContentItem> find(android.content.Context context, String query); }
    private final Lookup lookup;
    private final LocalLookup localLookup;

    CreatorSuggestionsController(Activity activity, EditText input, LinearLayout panel,
                                 Consumer<NativeContentItem> open) {
        this(activity, input, panel, open,
                (context, query) -> new FapzoneCreatorSearchRepository().search(context, query, 8),
                (context, query) -> CreatorCatalog.matching(context, query, false, 8));
    }

    CreatorSuggestionsController(Activity activity, EditText input, LinearLayout panel,
                                 Consumer<NativeContentItem> open, Lookup lookup) {
        this(activity, input, panel, open, lookup,
                (context, query) -> CreatorCatalog.matching(context, query, false, 8));
    }

    CreatorSuggestionsController(Activity activity, EditText input, LinearLayout panel,
                                 Consumer<NativeContentItem> open, Lookup lookup, LocalLookup localLookup) {
        this.activity = activity; this.input = input; this.panel = panel;
        this.lookup = lookup; this.localLookup = localLookup;
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(android.graphics.Color.BLACK);
        hint = BrowseUi.text(activity, "Type at least 2 characters to find creators", 13, BrowseUi.MUTED);
        hint.setPadding(dp(16), dp(8), dp(16), dp(8));
        panel.addView(hint);
        recycler = new RecyclerView(activity);
        recycler.setLayoutManager(new LinearLayoutManager(activity));
        recycler.setItemAnimator(null);
        adapter = new CreatorListAdapter(activity, open, this::refreshLocal);
        recycler.setAdapter(adapter);
        panel.addView(recycler, new LinearLayout.LayoutParams(-1, 0, 1));
        searchAll = BrowseUi.action(activity, "Search all results", "Search all results", v -> {
            if (searchAction != null) searchAction.run();
        });
        searchAll.setTextColor(android.graphics.Color.WHITE);
        searchAll.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(-1, dp(48));
        actionParams.setMargins(dp(12), dp(6), dp(12), dp(8));
        panel.addView(searchAll, actionParams);
        searchAll.setVisibility(View.GONE);
        input.addTextChangedListener(BrowseUi.onText(value -> show(value)));
        input.setOnFocusChangeListener((v, focused) -> { if (focused) show(input.getText().toString()); });
    }

    void setFloatingPresentation(Runnable changed) {
        floating = true;
        panel.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        adapter.setFloating(true);
        panel.removeView(hint);
        panel.addView(hint, 1);
        hint.setTextSize(11f);
        hint.setPadding(dp(12), dp(4), dp(12), dp(4));
        searchAll.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        searchAll.setTextSize(13f);
        LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(-1, dp(48));
        action.setMargins(dp(8), 0, dp(8), 0);
        searchAll.setLayoutParams(action);
        recycler.setClipToPadding(false);
        recycler.setPadding(0, dp(68), 0, 0);
        // A weighted LinearLayout discards a negative top margin when measuring
        // its first child. Put the scroll gutter in a FrameLayout instead, so
        // rows can pass under the pill without colliding with the footer.
        panel.removeView(recycler);
        android.widget.FrameLayout slot = new android.widget.FrameLayout(activity);
        slot.setClipChildren(true);
        slot.setClipToPadding(false);
        panel.addView(slot, 0, new LinearLayout.LayoutParams(-1, 0, 1f));
        android.widget.FrameLayout.LayoutParams list = new android.widget.FrameLayout.LayoutParams(-1, -1);
        list.topMargin = -dp(68);
        slot.addView(recycler, list);
        adapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override public void onChanged() { changed.run(); }
            @Override public void onItemRangeInserted(int start, int count) { changed.run(); }
            @Override public void onItemRangeRemoved(int start, int count) { changed.run(); }
        });
    }

    int resultCount() { return adapter.getItemCount(); }

    void show(String value) {
        if (closed) return;
        active = true;
        if (visibilityChanged != null) visibilityChanged.accept(true);
        panel.setVisibility(View.VISIBLE);
        cancel();
        mode = ContentPreference.onlyFapMode(ContentPreference.get(activity));
        final ContentPreference requestedMode = mode;
        adapter.clearNow();
        String query = value.trim();
        searchAll.setVisibility(query.length() >= 2 ? View.VISIBLE : View.GONE);
        searchAll.setText(floating ? "Search all results  ›" : "Search all results for " + query + "  ›");
        searchAll.setMaxLines(1);
        searchAll.setEllipsize(android.text.TextUtils.TruncateAt.END);
        int token = generation;
        if (query.length() < 2) {
            adapter.replace(new ArrayList<>());
            hint.setText("Type at least 2 characters to find creators");
            return;
        }
        scheduleLocal(query, token, LOCAL_DEBOUNCE_MS, null);
        hint.setText("Creators · Checking for matches…");
        debounce = () -> request = io.submit(() -> {
            String error = null;
            try {
                List<NativeContentItem> results = lookup.find(activity.getApplicationContext(), query);
                if (!Thread.currentThread().isInterrupted() && token == generation
                        && requestedMode == ContentPreference.onlyFapMode(ContentPreference.get(activity))) {
                    CreatorCatalog.remember(activity, results);
                }
            } catch (Exception failure) { error = "Live suggestions unavailable"; }
            String finalError = error;
            main.post(() -> {
                if (closed || !active || token != generation || requestedMode != ContentPreference.onlyFapMode(ContentPreference.get(activity)) || activity.isFinishing()
                        || activity.isDestroyed() || !query.equals(input.getText().toString().trim())) return;
                scheduleLocal(query, token, 0L, count -> hint.setText(finalError != null
                        ? finalError + (count > 0 ? " · Saved matches shown" : " · You can still tap Search")
                        : count > 0 ? "Creators · Tap to open a gallery"
                        : "No creator suggestions · Tap Search to search by name"));
            });
        });
        main.postDelayed(debounce, 280L);
    }

    void refreshLocal() {
        if (closed || !active) return;
        if (mode != ContentPreference.onlyFapMode(ContentPreference.get(activity))) {
            show(input.getText().toString());
            return;
        }
        scheduleLocal(input.getText().toString().trim(), generation, 0L, null);
    }

    private void scheduleLocal(String query, int token, long delayMs,
                               java.util.function.Consumer<Integer> afterApplied) {
        if (closed || !active || token != generation) return;
        String requestedQuery = query == null ? "" : query.trim();
        final ContentPreference requestedMode = mode;
        if (localDebounce != null) main.removeCallbacks(localDebounce);
        if (localRequest != null) localRequest.cancel(true);
        if (requestedQuery.length() < 2) {
            adapter.replace(new ArrayList<>(), () -> {
                if (afterApplied != null && token == generation) afterApplied.accept(0);
            });
            return;
        }
        localDebounce = () -> localRequest = io.submit(() -> {
            List<NativeContentItem> local = localLookup.find(
                    activity.getApplicationContext(), requestedQuery);
            if (Thread.currentThread().isInterrupted()) return;
            List<NativeContentItem> visible = OnlyFapCreatorResults.merge(
                    CreatorCategoryIndex.filter(activity, requestedMode, local), null, 8);
            main.post(() -> {
                if (closed || !active || token != generation || requestedMode != ContentPreference.onlyFapMode(ContentPreference.get(activity)) || activity.isFinishing()
                        || activity.isDestroyed()
                        || !requestedQuery.equals(input.getText().toString().trim())) return;
                java.util.Map<String, CreatorProfileAvailability.Status> observed =
                        CreatorProfileAvailability.snapshot(activity);
                visible.removeIf(item -> CreatorProfileAvailability.hidden(observed, item));
                adapter.replace(visible, () -> {
                    if (closed || !active || token != generation
                            || !requestedQuery.equals(input.getText().toString().trim())) return;
                    if (afterApplied != null) afterApplied.accept(adapter.getItemCount());
                });
            });
        });
        if (delayMs <= 0L) main.post(localDebounce);
        else main.postDelayed(localDebounce, delayMs);
    }

    void setSearchAction(Runnable action) { searchAction = action; }

    void setVisibilityListener(java.util.function.Consumer<Boolean> listener) {
        visibilityChanged = listener;
        listener.accept(active);
    }

    void hide() { active = false; if (visibilityChanged != null) visibilityChanged.accept(false); cancel(); panel.setVisibility(View.GONE); }
    boolean isShowing() { return active; }

    private void cancel() {
        generation++;
        if (debounce != null) main.removeCallbacks(debounce);
        if (localDebounce != null) main.removeCallbacks(localDebounce);
        if (request != null) request.cancel(true);
        if (localRequest != null) localRequest.cancel(true);
    }

    void close() { closed = true; cancel(); main.removeCallbacksAndMessages(null); io.shutdownNow(); }
    private int dp(int value) { return BrowseUi.dp(activity, value); }
}
