package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.InsetDrawable;
import android.os.Bundle;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.AsyncListDiffer;
import androidx.recyclerview.widget.AsyncDifferConfig;
import androidx.recyclerview.widget.AdapterListUpdateCallback;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.ItemTouchHelper;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Notification history backed by the existing local update inbox. */
public final class UpdateInboxActivity extends Activity {
    static final String EXTRA_SOCIAL_PUSH_ENTRY_ID = "zerochill_social_push_entry_id";
    static final String EXTRA_FOLLOW_REQUESTS = "zerochill_open_follow_requests";
    private static final String FILTER_ALL = "";
    private static final String FILTER_SOCIAL = UpdateInboxStore.CATEGORY_SOCIAL;
    private static final String FILTER_CREATORS = UpdateInboxStore.CATEGORY_ONLYFAP;
    private static final String FILTER_APP = UpdateInboxStore.CATEGORY_APP;

    private RecyclerView recycler;
    private FollowRequestInbox followRequests;
    private UpdateAdapter adapter;
    private TextView count;
    private TextView empty;
    private TextView allFilter;
    private TextView socialFilter;
    private TextView creatorsFilter;
    private TextView appFilter;
    private TextView markAll;
    private TextView clearAll;
    private String activeFilter = FILTER_ALL;
    private final CreatorNotificationRows creatorRows = new CreatorNotificationRows();
    private SharedPreferences inboxPreferences;
    private boolean observing;
    private final ExecutorService artworkIo = Executors.newSingleThreadExecutor();
    private final ExecutorService historyIo = Executors.newSingleThreadExecutor();
    private List<UpdateInboxStore.Entry> history = java.util.Collections.emptyList();
    private String historyAccount = "";
    private int historyGeneration;
    private boolean historyReady;
    private boolean historyLoading;
    private boolean historyPending;
    private boolean refreshAvatarsPending;
    private String pendingSocialPushEntryId = "";
    private final Runnable loadHistory = this::loadHistory;
    private final Runnable refreshHistory = () -> {
        if (observing && !isFinishing() && !isDestroyed()) render();
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener inboxListener = (prefs, key) -> {
        if (recycler == null) return;
        recycler.removeCallbacks(refreshHistory);
        recycler.post(refreshHistory);
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        historyAccount = ZeroChillSessionStore.currentUserId(this);
        pendingSocialPushEntryId = socialPushEntryId(getIntent());
        if (state != null) {
            creatorRows.restore(state.getStringArrayList("expanded_creator_notifications"));
            activeFilter = state.getString("filter", FILTER_ALL);
            pendingSocialPushEntryId = state.getString("pending_social_push", pendingSocialPushEntryId);
        }
        buildUi();
        showLoading();
    }

    @Override
    protected void onResume() {
        super.onResume();
        inboxPreferences = getSharedPreferences("zerochill_update_inbox_v1", Context.MODE_PRIVATE);
        observing = true;
        followRequests.start();
        openFollowRequestsFromIntent();
        inboxPreferences.registerOnSharedPreferenceChangeListener(inboxListener);
        if (adapter != null) adapter.invalidateSocialLikeStates();
        String owner = ZeroChillSessionStore.currentUserId(this);
        if (!historyAccount.equals(owner)) {
            history = java.util.Collections.emptyList();
            historyReady = false;
            adapter.clearAccount();
            showLoading();
        }
        refreshAvatarsPending = true;
        render();
        if (recycler != null) recycler.post(this::openPendingSocialPush);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        pendingSocialPushEntryId = socialPushEntryId(intent);
        if (observing) {
            openFollowRequestsFromIntent();
            if (recycler != null) recycler.post(this::openPendingSocialPush);
        }
    }

    private void openFollowRequestsFromIntent() {
        Intent intent = getIntent();
        if (intent == null) return;
        String owner = intent.getStringExtra(EXTRA_FOLLOW_REQUESTS);
        intent.removeExtra(EXTRA_FOLLOW_REQUESTS);
        if (owner != null && owner.equals(ZeroChillSessionStore.currentUserId(this))) followRequests.open();
    }

    private void openPendingSocialPush() {
        String id = pendingSocialPushEntryId == null ? "" : pendingSocialPushEntryId.trim();
        if (!observing || id.isEmpty() || isFinishing() || isDestroyed()) return;
        pendingSocialPushEntryId = "";
        UpdateInboxStore.Entry entry = UpdateInboxStore.findVisibleById(
                this, id, ZeroChillSessionStore.currentUserId(this));
        if (entry != null && UpdateInboxStore.CATEGORY_SOCIAL.equals(entry.category)) {
            openSocial(entry, false);
        }
    }

    private static String socialPushEntryId(Intent intent) {
        return intent == null ? "" : String.valueOf(intent.getStringExtra(EXTRA_SOCIAL_PUSH_ENTRY_ID) == null
                ? "" : intent.getStringExtra(EXTRA_SOCIAL_PUSH_ENTRY_ID)).trim();
    }

    private void refreshStoredAvatars(String owner, List<UpdateInboxStore.Entry> entries) {
        if (owner.isEmpty()) return;
        java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
        for (UpdateInboxStore.Entry entry : entries) {
            if (UpdateInboxStore.CATEGORY_SOCIAL.equals(entry.category) && !entry.actorId.isEmpty()) ids.add(entry.actorId);
        }
        if (ids.isEmpty()) return;
        ZeroChillSocialRepository.loadAvatarProfiles(this, new ArrayList<>(ids), (profiles, error) -> runOnUiThread(() -> {
            if (error != null || profiles == null || isFinishing() || isDestroyed()
                    || !owner.equals(ZeroChillSessionStore.currentUserId(this))) return;
            historyIo.execute(() -> {
                if (!owner.equals(ZeroChillSessionStore.currentUserId(getApplicationContext()))) return;
                for (ZeroChillSocialRepository.PublicProfile profile : profiles.values())
                    UpdateInboxStore.refreshActorAvatar(getApplicationContext(), profile.userId, profile.avatarPath);
            });
        }));
    }

    @Override
    protected void onPause() {
        observing = false;
        followRequests.stop();
        historyGeneration++;
        if (inboxPreferences != null) {
            inboxPreferences.unregisterOnSharedPreferenceChangeListener(inboxListener);
        }
        if (recycler != null) {
            recycler.removeCallbacks(refreshHistory);
            recycler.removeCallbacks(loadHistory);
        }
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putStringArrayList("expanded_creator_notifications", creatorRows.expandedKeys());
        state.putString("filter", activeFilter);
        state.putString("pending_social_push", pendingSocialPushEntryId);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        historyGeneration++;
        historyIo.shutdownNow();
        artworkIo.shutdownNow();
        super.onDestroy();
    }

    private void buildUi() {
        LinearLayout root = BrowseUi.screen(this);

        TextView back = BrowseUi.action(this, "‹", "Back", v -> finish());
        SecondaryScreenChrome.back(back, false);
        TextView title = BrowseUi.text(this, "Notifications", 28, UiPalette.TEXT_PRIMARY);
        count = BrowseUi.text(this, "", 14, BrowseUi.MUTED);
        markAll = BrowseUi.action(this, "Read all", "Mark all notifications read", v -> {
            UpdateInboxStore.markAllRead(this);
            render();
        });
        ZeroChillMotion.installPressFeedback(markAll);
        clearAll = BrowseUi.action(this, "Clear All", "Clear all local notification history", v -> confirmClearAll());
        ZeroChillMotion.installPressFeedback(clearAll);
        SecondaryScreenChrome.icon(clearAll, R.drawable.ic_secondary_clear, "Clear all local notification history", false);
        SocialInboxHeader header = new SocialInboxHeader(this, false, back, title, count, markAll, clearAll);
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        filters.setGravity(Gravity.CENTER);
        filters.setPadding(dp(10), 0, dp(10), 0);

        allFilter = filter("All", FILTER_ALL);
        socialFilter = filter("Social", FILTER_SOCIAL);
        creatorsFilter = filter("Creators", FILTER_CREATORS);
        appFilter = filter("App", FILTER_APP);
        filters.addView(allFilter, filterParams(0));
        filters.addView(socialFilter, filterParams(1));
        filters.addView(creatorsFilter, filterParams(2));
        filters.addView(appFilter, filterParams(3));
        android.widget.HorizontalScrollView tabs = new android.widget.HorizontalScrollView(this);
        tabs.setFillViewport(true);
        tabs.setHorizontalScrollBarEnabled(false);
        tabs.addView(filters, new android.widget.FrameLayout.LayoutParams(-2, -2));
        root.addView(tabs, new LinearLayout.LayoutParams(-1, -2));
        followRequests = new FollowRequestInbox(this);
        LinearLayout.LayoutParams requestsParams = new LinearLayout.LayoutParams(-1, -2);
        requestsParams.setMargins(dp(16), dp(6), dp(16), dp(6));
        root.addView(followRequests.view(), requestsParams);
        followRequests.setVisible(activeFilter.isEmpty() || FILTER_SOCIAL.equals(activeFilter));

        empty = BrowseUi.text(this, "", 15, BrowseUi.MUTED);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(24), dp(48), dp(24), dp(24));
        LibrarySocialStyle.empty(empty, R.drawable.ic_secondary_read_all);
        LinearLayout.LayoutParams emptyParams = new LinearLayout.LayoutParams(-1, -2);
        emptyParams.setMargins(dp(16), dp(12), dp(16), 0);
        root.addView(empty, emptyParams);

        recycler = new RecyclerView(this);
        GridLayoutManager grid = new GridLayoutManager(this, creatorGridColumns(
                getResources().getConfiguration().screenWidthDp));
        grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int position) {
                return adapter != null && adapter.getItemViewType(position) == 1 ? 1 : grid.getSpanCount();
            }
        });
        recycler.setLayoutManager(grid);
        recycler.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int columns = creatorGridColumns(Math.round((right - left)
                    / getResources().getDisplayMetrics().density));
            if (columns != grid.getSpanCount()) {
                grid.setSpanCount(columns);
                recycler.invalidateItemDecorations();
            }
        });
        recycler.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override public void getItemOffsets(android.graphics.Rect out, View child,
                    RecyclerView parent, RecyclerView.State state) {
                int position = parent.getChildAdapterPosition(child);
                if (position < 0 || position >= adapter.getItemCount() || adapter.getItemViewType(position) != 1) return;
                int columns = grid.getSpanCount();
                int column = grid.getSpanSizeLookup().getSpanIndex(position, columns);
                int total = dp(32) + dp(8) * (columns - 1);
                out.left = dp(16) + (dp(8) - dp(32)) * column / columns;
                out.right = total / columns - out.left;
                out.bottom = dp(4);
            }
        });
        recycler.setPadding(0, dp(2), 0, dp(8));
        recycler.setClipToPadding(false);
        DefaultItemAnimator itemAnimator = new DefaultItemAnimator();
        if (ZeroChillMotion.animationsEnabled(this)) {
            itemAnimator.setAddDuration(ZeroChillMotion.STANDARD_MS);
            itemAnimator.setChangeDuration(ZeroChillMotion.QUICK_MS);
            itemAnimator.setRemoveDuration(ZeroChillMotion.QUICK_MS);
            itemAnimator.setMoveDuration(ZeroChillMotion.STANDARD_MS);
        } else {
            itemAnimator.setSupportsChangeAnimations(false);
            itemAnimator.setAddDuration(0);
            itemAnimator.setChangeDuration(0);
            itemAnimator.setRemoveDuration(0);
            itemAnimator.setMoveDuration(0);
        }
        recycler.setItemAnimator(itemAnimator);
        adapter = new UpdateAdapter();
        recycler.setAdapter(adapter);
        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override public boolean onMove(RecyclerView list, RecyclerView.ViewHolder source,
                    RecyclerView.ViewHolder target) { return false; }
            @Override public int getSwipeDirs(RecyclerView list, RecyclerView.ViewHolder holder) {
                int position = holder.getBindingAdapterPosition();
                return position >= 0 && position < adapter.items().size()
                        && adapter.items().get(position).creatorItem != null ? 0 : super.getSwipeDirs(list, holder);
            }
            @Override public void onSwiped(RecyclerView.ViewHolder holder, int direction) {
                int position = holder.getBindingAdapterPosition();
                if (position == RecyclerView.NO_POSITION || position >= adapter.items().size()) return;
                UpdateInboxStore.Entry entry = adapter.items().get(position);
                deleteNotification(entry);
            }
            @Override public void onChildDraw(Canvas canvas, RecyclerView list, RecyclerView.ViewHolder holder,
                    float dx, float dy, int actionState, boolean active) {
                if (dx < 0) {
                    View row = holder.itemView;
                    paint.setColor(Color.rgb(24, 27, 32));
                    canvas.drawRect(row.getRight() + dx, row.getTop(), row.getRight(), row.getBottom(), paint);
                    paint.setColor(AppearanceTheme.accent(UpdateInboxActivity.this));
                    paint.setTextSize(dp(14));
                    paint.setTextAlign(Paint.Align.RIGHT);
                    canvas.drawText("Delete", row.getRight() - dp(24),
                            row.getTop() + row.getHeight() / 2f - (paint.ascent() + paint.descent()) / 2f, paint);
                }
                super.onChildDraw(canvas, list, holder, dx, dy, actionState, active);
            }
        }).attachToRecyclerView(recycler);
        root.addView(recycler, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        ZeroChillUi.applySystemBars(this);
    }

    private TextView filter(String label, String filter) {
        TextView view = BrowseUi.action(this, label, label + " notifications", v -> {
            if (activeFilter.equals(filter)) return;
            activeFilter = filter;
            followRequests.setVisible(activeFilter.isEmpty() || FILTER_SOCIAL.equals(activeFilter));
            if (historyReady) publishHistory();
            else showLoading();
        });
        view.setTextSize(14);
        view.setMaxLines(1);
        view.setMinHeight(dp(48));
        view.setMinWidth(dp(48));
        view.setPadding(dp(9), dp(6), dp(9), dp(6));
        ZeroChillMotion.installPressFeedback(view);
        return view;
    }

    private LinearLayout.LayoutParams filterParams(int index) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2, 1f);
        params.setMargins(index == 0 ? 0 : dp(2), 0, index == 3 ? 0 : dp(2), 0);
        return params;
    }

    private void showLoading() {
        count.setText("Loading notifications…");
        markAll.setVisibility(View.INVISIBLE);
        clearAll.setVisibility(View.INVISIBLE);
        empty.setVisibility(View.GONE);
        styleFilters();
    }

    /** Let the destination draw before decoding/grouping the persistent inbox. */
    private void render() {
        if (!observing || isFinishing() || isDestroyed()) return;
        historyGeneration++;
        historyPending = true;
        recycler.removeCallbacks(loadHistory);
        recycler.postOnAnimation(loadHistory);
    }

    private void loadHistory() {
        if (!observing || historyLoading || !historyPending || isFinishing() || isDestroyed()) return;
        historyPending = false;
        historyLoading = true;
        int generation = historyGeneration;
        String owner = ZeroChillSessionStore.currentUserId(this);
        Context app = getApplicationContext();
        historyIo.execute(() -> {
            List<UpdateInboxStore.Entry> snapshot = UpdateInboxStore.allForAccount(app, owner);
            runOnUiThread(() -> {
                historyLoading = false;
                if (!observing || isFinishing() || isDestroyed()) return;
                if (generation != historyGeneration || !owner.equals(ZeroChillSessionStore.currentUserId(this))) {
                    historyPending = true;
                    recycler.postOnAnimation(loadHistory);
                    return;
                }
                history = snapshot;
                historyReady = true;
                historyAccount = owner;
                publishHistory();
                if (refreshAvatarsPending) {
                    refreshAvatarsPending = false;
                    refreshSocialActivity();
                    refreshStoredAvatars(owner, snapshot);
                }
            });
        });
    }

    private void publishHistory() {
        int unread = 0;
        List<UpdateInboxStore.Entry> items = new ArrayList<>();
        for (UpdateInboxStore.Entry entry : history) {
            if (!entry.read) unread++;
            if (activeFilter.isEmpty() || activeFilter.equals(entry.category)) items.add(entry);
        }
        adapter.replace(items);
        count.setTextColor(unread == 0 ? AppearanceTheme.secondaryText(this) : AppearanceTheme.accent(this));
        count.setText(unread == 0
                ? "You're caught up"
                : unread + (unread == 1 ? " unread notification" : " unread notifications"));
        markAll.setVisibility(unread == 0 ? View.INVISIBLE : View.VISIBLE);
        clearAll.setVisibility(history.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        empty.setText(history.isEmpty()
                ? "No notifications yet\n\nReplies, comment likes, creator activity, and app updates will appear here."
                : "No notifications in this section.");
        styleFilters();
    }

    private void styleFilters() {
        styleFilter(allFilter, FILTER_ALL.equals(activeFilter));
        styleFilter(socialFilter, FILTER_SOCIAL.equals(activeFilter));
        styleFilter(creatorsFilter, FILTER_CREATORS.equals(activeFilter));
        styleFilter(appFilter, FILTER_APP.equals(activeFilter));
    }

    private void deleteNotification(UpdateInboxStore.Entry entry) {
        String account = ZeroChillSessionStore.currentUserId(this);
        UpdateInboxStore.delete(this, entry.id, account);
        render();
    }

    private void confirmDeleteNotification(UpdateInboxStore.Entry entry) {
        String account = ZeroChillSessionStore.currentUserId(this);
        new ZeroChillDialog.Builder(this).destructive()
                .setTitle("Delete notification?")
                .setMessage("Remove this notification from your local history?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    UpdateInboxStore.delete(this, entry.id, account);
                    render();
                }).show();
    }

    private void confirmClearAll() {
        if (history.isEmpty()) return;
        String account = ZeroChillSessionStore.currentUserId(this);
        new ZeroChillDialog.Builder(this).destructive()
                .setTitle("Clear all notifications?")
                .setMessage("Clear your local notification history for this account, plus creator and app updates? New notifications will still appear.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear All", (dialog, which) -> {
                    UpdateInboxStore.clearAll(this, account);
                    render();
                }).show();
    }

    private void refreshSocialActivity() {
        SocialActivityCoordinator.requestRefresh(this);
    }

    private void styleFilter(TextView view, boolean selected) {
        int accent = AppearanceTheme.accent(this);
        view.setTextColor(selected ? AppearanceTheme.primaryText(this) : AppearanceTheme.secondaryText(this));
        view.setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        android.graphics.drawable.GradientDrawable line = new android.graphics.drawable.GradientDrawable();
        line.setColor(selected ? accent : AppearanceTheme.outline(this));
        line.setCornerRadius(dp(2));
        android.graphics.drawable.LayerDrawable track = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{line});
        int inset = selected ? dp(10) : 0;
        track.setLayerInset(0, inset, 0, inset, 0);
        track.setLayerGravity(0, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
        track.setLayerHeight(0, dp(selected ? 3 : 1));
        view.setBackground(track);
        view.setSelected(selected);
    }

    static int creatorGridColumns(int widthDp) {
        return widthDp < 320 ? 2 : Math.max(3, Math.min(6, (widthDp - 16) / 96));
    }

    private void openCreator(UpdateInboxStore.Entry entry) {
        startActivity(CreatorNotificationNavigator.gallery(this, entry, entry.creatorName, null));
    }

    private void openCreatorItem(UpdateInboxStore.Entry parent, UpdateInboxStore.CreatorItem item) {
        UpdateInboxStore.markCreatorItemRead(this, item.id);
        render();
        startActivity(CreatorNotificationNavigator.itemIntent(this, parent, item));
    }

    private void open(UpdateInboxStore.Entry entry) {
        if (entry.creatorItem != null) {
            openCreatorItem(entry.creatorParent, entry.creatorItem);
            return;
        }
        if (UpdateInboxStore.CATEGORY_ONLYFAP.equals(entry.category)) {
            openCreator(entry);
            return;
        }
        if (UpdateInboxStore.CATEGORY_SOCIAL.equals(entry.category)
                && (ZeroChillSocialRepository.SocialActivity.opensProfile(entry.socialType)
                || (entry.pageUrl != null && !entry.pageUrl.trim().isEmpty()))) {
            openSocial(entry, false);
            return;
        }

        UpdateInboxStore.markRead(this, entry.id);
        render();

        if (UpdateInboxStore.CATEGORY_APP.equals(entry.category)) {
            Intent intent = new Intent(this, SettingsActivity.class);
            intent.putExtra(SettingsActivity.EXTRA_CHECK_FOR_UPDATES, true);
            startActivity(intent);
            return;
        }

        NativeContentItem item = entry.firstItem();
        if (item != null && item.url != null && !item.url.trim().isEmpty()) {
            Intent intent = new Intent(this, WebFallbackActivity.class);
            intent.putExtra(WebFallbackActivity.EXTRA_URL, item.url);
            startActivity(intent);
        }
    }

    private void openSocial(UpdateInboxStore.Entry entry, boolean reply) {
        UpdateInboxStore.markRead(this, entry.id);
        render();
        SocialContentNavigator.open(this, entry, reply);
    }

    private String socialActor(UpdateInboxStore.Entry entry) {
        if (entry.actorName != null && !entry.actorName.trim().isEmpty()) {
            return cleanDisplayName(entry.actorName);
        }
        String title = entry.title == null ? "" : entry.title.trim();
        String[] suffixes = {" replied to your comment", " liked your comment"};
        for (String suffix : suffixes) {
            if (title.endsWith(suffix)) return cleanDisplayName(title.substring(0, title.length() - suffix.length()));
        }
        return cleanDisplayName(title);
    }

    private String cleanDisplayName(String raw) {
        String name = raw == null ? "" : raw.trim();
        while (name.startsWith("@")) name = name.substring(1).trim();
        return name.isEmpty() ? "Someone" : name;
    }

    static NativeContentItem localArtworkFromHistory(Context context, String pageUrl) {
        if (context == null || pageUrl == null || pageUrl.trim().isEmpty()) return null;
        String key = ZeroChillSocialRepository.contentKey(pageUrl);
        if (key.isEmpty()) return null;
        for (PlaybackHistoryStore.Item item : PlaybackHistoryStore.load(context)) {
            if (item == null || item.posterUrl == null || item.posterUrl.trim().isEmpty()) continue;
            if (!key.equals(ZeroChillSocialRepository.contentKey(item.pageUrl))) continue;
            return new NativeContentItem(
                    NativeContentItem.KIND_MEDIA,
                    item.title,
                    item.pageUrl,
                    item.posterUrl,
                    "",
                    "",
                    ""
            );
        }
        return null;
    }

    private int dp(int value) {
        return BrowseUi.dp(this, value);
    }

    private final class UpdateAdapter extends RecyclerView.Adapter<UpdateAdapter.Holder> {
        private final AsyncListDiffer<UpdateInboxStore.Entry> differ = new AsyncListDiffer<>(new AdapterListUpdateCallback(this),
                new AsyncDifferConfig.Builder<>(new DiffUtil.ItemCallback<UpdateInboxStore.Entry>() {
                    @Override public boolean areItemsTheSame(UpdateInboxStore.Entry old, UpdateInboxStore.Entry next) {
                        return old.id.equals(next.id);
                    }
                    @Override public boolean areContentsTheSame(UpdateInboxStore.Entry old, UpdateInboxStore.Entry next) {
                        try { return old.encode().toString().equals(next.encode().toString()); }
                        catch (Exception ignored) { return false; }
                    }
                }).setBackgroundThreadExecutor(historyIo).build());

        private List<UpdateInboxStore.Entry> items() { return differ.getCurrentList(); }

        void clearAccount() {
            differ.submitList(null);
            creatorRows.restore(java.util.Collections.emptyList());
            commentStates.clear();
            commentPagesLoading.clear();
            commentLikeRequests.clear();
        }
        private final Map<String, ZeroChillSocialRepository.Comment> commentStates = new HashMap<>();
        private final Set<String> commentPagesLoading = new HashSet<>();
        private final Set<String> commentLikeRequests = new HashSet<>();
        private final Set<String> artworkLookups = new HashSet<>();
        private final Set<String> artworkChecked = new HashSet<>();
        private String loadedAccount = "";

        void toggleCreator(UpdateInboxStore.Entry entry) {
            applyRows(creatorRows.toggle(entry));
        }

        void replace(List<UpdateInboxStore.Entry> next) {
            applyRows(creatorRows.replace(next));
        }

        private void applyRows(List<UpdateInboxStore.Entry> next) {
            String account = ZeroChillSessionStore.currentUserId(UpdateInboxActivity.this);
            if (!account.equals(loadedAccount)) {
                loadedAccount = account;
                commentStates.clear();
                commentPagesLoading.clear();
                commentLikeRequests.clear();
            }
            int previousSize = items().size();
            ArrayList<UpdateInboxStore.Entry> incoming = new ArrayList<>();
            if (next != null) incoming.addAll(next);
            differ.submitList(incoming, () -> {
                if (isFinishing() || isDestroyed()) return;
                if (previousSize != items().size() && !items().isEmpty())
                    notifyItemRangeChanged(0, items().size(), "section-heading");
            });
        }

        @Override public int getItemCount() { return items().size(); }
        @Override public int getItemViewType(int position) {
            return items().get(position).creatorItem == null ? 0 : 1;
        }

        void invalidateSocialLikeStates() {
            commentStates.clear();
            if (!items().isEmpty()) notifyItemRangeChanged(0, items().size(), "social-like");
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            if (viewType == 1) return createMediaTile();
            LinearLayout shell = new LinearLayout(UpdateInboxActivity.this);
            shell.setOrientation(LinearLayout.VERTICAL);
            RecyclerView.LayoutParams shellParams = new RecyclerView.LayoutParams(-1, -2);
            shell.setLayoutParams(shellParams);

            TextView section = BrowseUi.text(UpdateInboxActivity.this, "", 17, AppearanceTheme.primaryText(UpdateInboxActivity.this));
            section.setTypeface(null, android.graphics.Typeface.BOLD);
            section.setPadding(dp(16), dp(15), 0, dp(6));
            section.setLetterSpacing(-.018f);
            androidx.core.view.ViewCompat.setAccessibilityHeading(section, true);
            section.setVisibility(View.GONE);
            shell.addView(section, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout row = new LinearLayout(UpdateInboxActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.TOP);
            row.setPadding(dp(16), dp(14), dp(16), dp(12));
            row.setFocusable(true);
            row.setClickable(true);
            ZeroChillMotion.installPressFeedback(row);
            shell.addView(row, new LinearLayout.LayoutParams(-1, -2));

            View divider = new View(UpdateInboxActivity.this);
            divider.setBackgroundColor(0x22ffffff);
            LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
            line.setMarginStart(dp(84));
            line.setMarginEnd(dp(16));
            shell.addView(divider, line);

            NotificationAvatar avatar = new NotificationAvatar(UpdateInboxActivity.this);
            row.addView(avatar, new LinearLayout.LayoutParams(dp(56), dp(56)));

            LinearLayout labels = new LinearLayout(UpdateInboxActivity.this);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.setPaddingRelative(dp(12), 0, dp(7), 0);
            labels.setMinimumHeight(dp(52));
            row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView title = BrowseUi.text(UpdateInboxActivity.this, "", 15, AppearanceTheme.primaryText(UpdateInboxActivity.this));
            title.setLetterSpacing(-.01f);
            title.setLineSpacing(dp(1), 1f);
            title.setMaxLines(getResources().getConfiguration().fontScale > 1.2f ? 4 : 2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            labels.addView(title, new LinearLayout.LayoutParams(-1, -2));

            TextView subtitle = BrowseUi.text(UpdateInboxActivity.this, "", 14, AppearanceTheme.secondaryText(UpdateInboxActivity.this));
            subtitle.setLineSpacing(dp(1), 1f);
            subtitle.setMaxLines(2);
            subtitle.setEllipsize(TextUtils.TruncateAt.END);
            subtitle.setPadding(0, dp(4), 0, 0);
            labels.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout actions = new LinearLayout(UpdateInboxActivity.this);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            actions.setPadding(0, dp(3), 0, 0);
            labels.addView(actions, new LinearLayout.LayoutParams(-1, -2));

            TextView reply = actionPill("Reply");
            TextView like = actionPill("");
            like.setMinWidth(dp(48));
            like.setPadding(dp(12), 0, dp(12), 0);
            like.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_action_heart_outline, 0, 0, 0);
            like.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
            like.setCompoundDrawablePadding(dp(4));
            like.setContentDescription("Like reply");
            actions.addView(reply, actionPillParams());
            actions.addView(like, actionPillParams());

            android.widget.FrameLayout trailing = new android.widget.FrameLayout(UpdateInboxActivity.this);
            row.addView(trailing, new LinearLayout.LayoutParams(-2, -2));

            TextView time = BrowseUi.text(UpdateInboxActivity.this, "", 12, AppearanceTheme.secondaryText(UpdateInboxActivity.this));
            time.setMaxLines(1);
            time.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            time.setMinimumHeight(dp(20));
            // Reserve the unread marker even after it fades so the title does not reflow.
            time.setPaddingRelative(0, 0, dp(14), 0);
            trailing.addView(time, new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END));

            ImageView previewThree = previewThumb();
            ImageView previewTwo = previewThumb();
            trailing.addView(previewThree, previewParams(time, dp(10)));
            trailing.addView(previewTwo, previewParams(time, dp(5)));
            ImageView thumbnail = previewThumb();
            ZeroChillMotion.installPressFeedback(thumbnail);
            trailing.addView(thumbnail, previewParams(time, 0));

            View unread = new View(UpdateInboxActivity.this);
            unread.setBackground(circle(AppearanceTheme.accent(UpdateInboxActivity.this)));
            android.widget.FrameLayout.LayoutParams dotParams =
                    new android.widget.FrameLayout.LayoutParams(dp(8), dp(8), Gravity.TOP | Gravity.END);
            dotParams.topMargin = dp(6);
            unread.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            trailing.addView(unread, dotParams);

            return new Holder(shell, row, section, avatar, title, subtitle, time, actions, reply, like,
                    thumbnail, previewTwo, previewThree, unread);
        }

        private Holder createMediaTile() {
            android.widget.FrameLayout tile = new android.widget.FrameLayout(UpdateInboxActivity.this) {
                @Override protected void onMeasure(int widthSpec, int heightSpec) {
                    int width = View.MeasureSpec.getSize(widthSpec);
                    super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(
                            Math.round(width * 1.02f), View.MeasureSpec.EXACTLY));
                }
            };
            tile.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            tile.setBackground(BrowseUi.rounded(UpdateInboxActivity.this, UiPalette.SURFACE, 12));
            tile.setClipToOutline(true);
            tile.setFocusable(true);
            ZeroChillMotion.installPressFeedback(tile);
            ImageView image = new ImageView(UpdateInboxActivity.this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tile.addView(image, new android.widget.FrameLayout.LayoutParams(-1, -1));
            View unread = new View(UpdateInboxActivity.this);
            unread.setBackground(circle(AppearanceTheme.accent(UpdateInboxActivity.this)));
            unread.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            android.widget.FrameLayout.LayoutParams dot = new android.widget.FrameLayout.LayoutParams(
                    dp(8), dp(8), Gravity.TOP | Gravity.END);
            dot.setMargins(dp(8), dp(8), dp(8), dp(8));
            tile.addView(unread, dot);
            TextView video = BrowseUi.text(UpdateInboxActivity.this, "▶", 12, Color.WHITE);
            video.setGravity(Gravity.CENTER);
            video.setBackground(BrowseUi.rounded(UpdateInboxActivity.this, Color.argb(190, 0, 0, 0), 8));
            video.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            android.widget.FrameLayout.LayoutParams badge = new android.widget.FrameLayout.LayoutParams(
                    dp(26), dp(24), Gravity.BOTTOM | Gravity.START);
            badge.setMargins(dp(7), dp(7), dp(7), dp(7));
            tile.addView(video, badge);
            return new Holder(tile, image, unread, video);
        }

        private void bindMediaTile(Holder holder, UpdateInboxStore.Entry entry) {
            NativeContentItem item = entry.creatorItem.item;
            holder.boundId = entry.id;
            holder.unread.setVisibility(entry.read ? View.INVISIBLE : View.VISIBLE);
            holder.videoBadge.setVisibility(item.isVideo() ? View.VISIBLE : View.GONE);
            holder.itemView.setContentDescription((item.isVideo() ? "Video" : "Photo")
                    + " by " + entry.creatorItem.creatorName + ". " + item.title
                    + (entry.read ? ". Read." : ". Unread."));
            holder.itemView.setOnClickListener(v -> open(entry));
            Glide.with(holder.avatar).clear(holder.avatar);
            holder.avatar.setImageResource(R.drawable.ic_zerochill_devil);
            if (!CreatorNotificationNavigator.isRetired(entry.creatorItem)) {
                loadImage(holder.avatar, CreatorNotificationRows.artwork(entry.creatorItem),
                            mediaReferer(item), R.drawable.ic_zerochill_devil, false);
            }
        }

        private TextView actionPill(String label) {
            TextView view = BrowseUi.text(UpdateInboxActivity.this, label, 12, Color.rgb(220, 220, 226));
            view.setGravity(Gravity.CENTER);
            view.setTypeface(null, android.graphics.Typeface.BOLD);
            view.setMinWidth(dp(64));
            view.setPadding(dp(12), 0, dp(12), 0);
            view.setTextColor(AppearanceTheme.primaryText(UpdateInboxActivity.this));
            view.setBackground(new InsetDrawable(BrowseUi.rounded(UpdateInboxActivity.this,
                    0xff191c23, 18), 0, dp(7), 0, dp(7)));
            ZeroChillMotion.installPressFeedback(view);
            return view;
        }

        private LinearLayout.LayoutParams actionPillParams() {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(48));
            params.setMargins(0, 0, dp(4), 0);
            return params;
        }

        private android.graphics.drawable.GradientDrawable circle(int color) {
            android.graphics.drawable.GradientDrawable drawable = new android.graphics.drawable.GradientDrawable();
            drawable.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            drawable.setColor(color);
            return drawable;
        }

        @Override
        public void onBindViewHolder(Holder holder, int position) {
            UpdateInboxStore.Entry entry = items().get(position);
            if (entry.creatorItem != null) {
                bindMediaTile(holder, entry);
                return;
            }
            boolean creatorGroup = UpdateInboxStore.CATEGORY_ONLYFAP.equals(entry.category);
            holder.avatar.setOnClickListener(creatorGroup ? v -> openCreator(entry) : null);
            holder.avatar.setFocusable(creatorGroup);
            holder.avatar.setClickable(creatorGroup);
            holder.avatar.setContentDescription(creatorGroup ? "Open " + entry.title + " creator gallery" : null);
            holder.title.setOnClickListener(creatorGroup ? v -> openCreator(entry) : null);
            holder.title.setFocusable(creatorGroup);
            holder.title.setClickable(creatorGroup);
            holder.title.setMinHeight(0);
            holder.subtitle.setMaxLines(creatorGroup ? 1 : UpdateInboxStore.CATEGORY_APP.equals(entry.category) ? 3 : 2);
            holder.title.setContentDescription(creatorGroup ? "Open " + entry.title + " creator gallery" : null);
            boolean social = UpdateInboxStore.CATEGORY_SOCIAL.equals(entry.category);
            boolean replyNotification = social
                    && ZeroChillSocialRepository.SocialActivity.TYPE_REPLY.equals(entry.socialType);

            String section = sectionLabel(position);
            ((NotificationAvatar) holder.avatar).setEvent(NotificationAvatar.Event.of(entry));
            holder.time.setText(relativeTime(entry.timestamp));
            holder.time.setTextColor(entry.read ? AppearanceTheme.mutedText(UpdateInboxActivity.this)
                    : AppearanceTheme.secondaryText(UpdateInboxActivity.this));
            holder.row.setBackground(entry.read ? null : holder.highlight);
            holder.section.setText(section);
            holder.section.setVisibility(section.isEmpty() ? View.GONE : View.VISIBLE);

            holder.title.setText(styledTitle(entry));
            holder.subtitle.setText(detailText(entry));
            holder.subtitle.setVisibility(holder.subtitle.getText().length() == 0 ? View.GONE : View.VISIBLE);

            holder.actions.setVisibility(replyNotification ? View.VISIBLE : View.GONE);
            holder.reply.setVisibility(replyNotification ? View.VISIBLE : View.GONE);
            holder.like.setVisibility(replyNotification ? View.VISIBLE : View.GONE);
            holder.reply.setText("Reply");
            holder.reply.setContentDescription("Reply to comment");
            androidx.core.view.ViewCompat.setStateDescription(holder.reply, null);
            holder.reply.setOnClickListener(v -> openSocial(entry, true));
            bindSocialLike(holder, entry, replyNotification);
            if (UpdateInboxStore.CATEGORY_ONLYFAP.equals(entry.category)) {
                holder.actions.setVisibility(View.VISIBLE);
                holder.reply.setVisibility(View.VISIBLE);
                holder.like.setVisibility(View.GONE);
                boolean expanded = creatorRows.isExpanded(entry);
                holder.reply.setText(expanded ? "Collapse ▴" : "Expand ▾");
                holder.reply.setContentDescription((expanded ? "Collapse " : "Expand ") + entry.title + " items");
                holder.reply.setOnClickListener(v -> toggleCreator(entry));
                androidx.core.view.ViewCompat.setStateDescription(holder.reply, expanded ? "Expanded" : "Collapsed");
            }

            boolean becameRead = holder.itemView.isAttachedToWindow()
                    && entry.read && entry.id.equals(holder.boundId)
                    && holder.unread.getVisibility() == View.VISIBLE;
            holder.unread.animate().cancel();
            boolean fadeRead = becameRead && ZeroChillMotion.animationsEnabled(UpdateInboxActivity.this);
            holder.unread.setVisibility(entry.read && !fadeRead ? View.INVISIBLE : View.VISIBLE);
            if (fadeRead) {
                holder.unread.animate().alpha(0f).scaleX(0.4f).scaleY(0.4f)
                        .setDuration(ZeroChillMotion.QUICK_MS)
                        .withEndAction(() -> holder.unread.setVisibility(View.INVISIBLE)).start();
            } else {
                holder.unread.setAlpha(1f);
                holder.unread.setScaleX(1f);
                holder.unread.setScaleY(1f);
            }
            holder.boundId = entry.id;
            holder.row.setAlpha(1f);
            holder.row.setContentDescription(
                    holder.title.getText().toString() + ". " + holder.subtitle.getText() + ". " + holder.time.getText()
                            + (entry.read ? ". Read." : ". Unread notification.")
            );
            holder.row.setOnClickListener(creatorGroup ? null : v -> open(entry));
            holder.row.setClickable(!creatorGroup);
            holder.row.setFocusable(!creatorGroup);
            if (creatorGroup) holder.row.setContentDescription(null);
            holder.row.setOnLongClickListener(v -> {
                confirmDeleteNotification(entry.creatorParent == null ? entry : entry.creatorParent);
                return true;
            });

            if (entry.creatorItem != null) {
                NativeContentItem item = entry.creatorItem.item;
                Glide.with(holder.avatar).clear(holder.avatar);
                holder.avatar.setImageResource(R.drawable.ic_zerochill_devil);
                if (!CreatorNotificationNavigator.isRetired(entry.creatorItem)) {
                    loadImage(holder.avatar, CreatorNotificationRows.artwork(entry.creatorItem),
                            mediaReferer(item), R.drawable.ic_zerochill_devil, false);
                }
            } else bindAvatar(holder.avatar, entry);
            bindThumbnail(holder, entry);
        }

        private void bindSocialLike(
                Holder holder,
                UpdateInboxStore.Entry entry,
                boolean replyNotification
        ) {
            holder.like.animate().cancel();
            holder.like.setScaleX(1f);
            holder.like.setScaleY(1f);
            holder.like.setAlpha(1f);
            holder.like.setText("");
            holder.like.setCompoundDrawablesWithIntrinsicBounds(
                    R.drawable.ic_action_heart_outline, 0, 0, 0
            );
            holder.like.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
            holder.like.setTextColor(Color.WHITE);
            holder.like.setOnClickListener(null);

            if (!replyNotification) return;
            String commentId = entry.commentId == null ? "" : entry.commentId.trim();
            String page = entry.pageUrl == null ? "" : entry.pageUrl.trim();
            if (commentId.isEmpty() || page.isEmpty()) {
                holder.like.setVisibility(View.GONE);
                return;
            }

            ZeroChillSocialRepository.Comment state = commentStates.get(commentId);
            if (state == null) {
                holder.like.setEnabled(false);
                holder.like.setContentDescription("Loading reply like state");
                requestCommentStates(page);
                return;
            }
            if (state.deleted()) {
                holder.like.setVisibility(View.GONE);
                return;
            }

            holder.like.setEnabled(!commentLikeRequests.contains(commentId));
            holder.like.setCompoundDrawablesWithIntrinsicBounds(
                    state.likedByMe
                            ? R.drawable.ic_action_heart_filled
                            : R.drawable.ic_action_heart_outline,
                    0,
                    0,
                    0
            );
            holder.like.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(
                    state.likedByMe ? AppearanceTheme.accent(UpdateInboxActivity.this) : Color.WHITE
            ));
            holder.like.setText(state.likeCount > 0 ? String.valueOf(state.likeCount) : "");
            holder.like.setTextColor(state.likedByMe ? AppearanceTheme.accent(UpdateInboxActivity.this) : Color.WHITE);
            holder.like.setContentDescription(state.likedByMe ? "Unlike reply" : "Like reply");
            holder.like.setOnClickListener(v -> toggleNotificationCommentLike(holder, entry));
        }

        private void requestCommentStates(String pageUrl) {
            String pageKey = ZeroChillSocialRepository.contentKey(pageUrl);
            if (pageKey.isEmpty() || !commentPagesLoading.add(pageKey)) return;
            ZeroChillSocialRepository.loadComments(
                    UpdateInboxActivity.this,
                    pageUrl,
                    (loaded, error) -> runOnUiThread(() -> {
                        commentPagesLoading.remove(pageKey);
                        if (isFinishing() || isDestroyed()) return;
                        if (error != null || loaded == null) return;
                        for (ZeroChillSocialRepository.Comment comment : loaded) {
                            if (comment != null && comment.id != null && !comment.id.isEmpty()) {
                                commentStates.put(comment.id, comment);
                            }
                        }
                        if (!items().isEmpty()) notifyItemRangeChanged(0, items().size(), "social-like");
                    })
            );
        }

        private void toggleNotificationCommentLike(
                Holder holder,
                UpdateInboxStore.Entry entry
        ) {
            String commentId = entry.commentId == null ? "" : entry.commentId.trim();
            ZeroChillSocialRepository.Comment state = commentStates.get(commentId);
            if (state == null || state.deleted() || !commentLikeRequests.add(commentId)) return;

            holder.like.setEnabled(false);
            ZeroChillSocialRepository.toggleCommentLike(
                    UpdateInboxActivity.this,
                    commentId,
                    state.likedByMe,
                    (liked, error) -> runOnUiThread(() -> {
                        commentLikeRequests.remove(commentId);
                        if (isFinishing() || isDestroyed()) return;
                        if (error != null) {
                            ZeroChillToast.makeText(
                                    UpdateInboxActivity.this,
                                    error.getMessage() == null ? "Unable to update the like." : error.getMessage(),
                                    ZeroChillToast.LENGTH_SHORT
                            ).show();
                        } else {
                            ZeroChillSocialRepository.Comment current = commentStates.get(commentId);
                            if (current != null) commentStates.put(commentId, current.withLikeState(liked));
                        }
                        int index = indexOf(entry.id);
                        if (index >= 0) notifyItemChanged(index, "social-like");
                        if (error == null && liked && entry.id.equals(holder.boundId)) {
                            holder.like.post(() -> {
                                if (entry.id.equals(holder.boundId)) animateHeartPop(holder.like);
                            });
                        }
                    })
            );
        }

        private int indexOf(String id) {
            for (int i = 0; i < items().size(); i++) {
                if (items().get(i).id.equals(id)) return i;
            }
            return -1;
        }

        private void animateHeartPop(View heart) {
            if (heart == null || !ZeroChillMotion.animationsEnabled(UpdateInboxActivity.this)) return;
            heart.animate().cancel();
            heart.setScaleX(0.88f);
            heart.setScaleY(0.88f);
            heart.animate()
                    .scaleX(1.08f)
                    .scaleY(1.08f)
                    .setDuration(ZeroChillMotion.QUICK_MS)
                    .withEndAction(() -> heart.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(ZeroChillMotion.PRESS_IN_MS)
                            .start())
                    .start();
        }

        private String sectionLabel(int position) {
            if (items().size() < 4 || position < 0 || position >= items().size()) return "";
            UpdateInboxStore.Entry current = items().get(position);
            if (position == 0) return current.read ? "Earlier" : "New";
            UpdateInboxStore.Entry previous = items().get(position - 1);
            if (current.read && !previous.read) return "Earlier";
            return "";
        }

        private CharSequence styledTitle(UpdateInboxStore.Entry entry) {
            SpannableStringBuilder text = new SpannableStringBuilder();
            if (UpdateInboxStore.CATEGORY_SOCIAL.equals(entry.category)) {
                String actor = socialActor(entry);
                String action = ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW_APPROVED.equals(entry.socialType)
                        ? " approved your follow request"
                        : ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW_REQUEST.equals(entry.socialType)
                        ? " requested to follow you"
                        : ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW.equals(entry.socialType)
                        ? " followed you" : ZeroChillSocialRepository.SocialActivity.TYPE_REPLY.equals(entry.socialType)
                        ? " replied to your comment" : " liked your comment";
                int actorStart = text.length();
                text.append(actor);
                text.setSpan(
                        new StyleSpan(android.graphics.Typeface.BOLD),
                        actorStart,
                        text.length(),
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                );
                int actionStart = text.length();
                text.append(action);
                text.setSpan(new ForegroundColorSpan(0xffd4d9e3), actionStart, text.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                int start = text.length();
                text.append(entry.title);
                text.setSpan(
                        new StyleSpan(android.graphics.Typeface.BOLD),
                        start,
                        text.length(),
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                );
            }
            return text;
        }

        private String detailText(UpdateInboxStore.Entry entry) {
            return entry.subtitle == null ? "" : entry.subtitle.trim();
        }

        private void bindAvatar(ImageView avatar, UpdateInboxStore.Entry entry) {
            if (UpdateInboxStore.CATEGORY_SOCIAL.equals(entry.category)) {
                ((NotificationAvatar) avatar).member(entry.actorId, socialActor(entry), entry.avatarUrl);
                return;
            }
            AccountAvatarImages.track(avatar, "");
            Glide.with(avatar).clear(avatar);
            int fallback = UpdateInboxStore.CATEGORY_ONLYFAP.equals(entry.category)
                    ? R.drawable.ic_zerochill_devil
                    : R.drawable.ic_more_update;
            avatar.setImageResource(fallback);

            String imageUrl = entry.avatarUrl;
            String referer = entry.avatarReferer;
            if (WikiFeetRepository.isRetiredPageUrl(referer)) return;
            if ((imageUrl == null || imageUrl.trim().isEmpty()) && entry.firstItem() != null) {
                NativeContentItem first = entry.firstItem();
                if (WikiFeetRepository.isRetiredItem(first)) return;
                imageUrl = first.imageUrl;
                referer = mediaReferer(first);
            }
            loadImage(avatar, imageUrl, referer, fallback, true);
        }

        private ImageView previewThumb() {
            ImageView image = new ImageView(UpdateInboxActivity.this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setClipToOutline(true);
            image.setBackground(BrowseUi.rounded(UpdateInboxActivity.this, BrowseUi.SURFACE, 10));
            image.setVisibility(View.GONE);
            return image;
        }

        private android.widget.FrameLayout.LayoutParams previewParams(TextView time, int endMargin) {
            android.widget.FrameLayout.LayoutParams params =
                    new android.widget.FrameLayout.LayoutParams(dp(56), dp(56), Gravity.END | Gravity.TOP);
            params.topMargin = Math.max(dp(24), time.getLineHeight() + dp(8));
            params.setMarginEnd(endMargin);
            return params;
        }

        private void bindThumbnail(Holder holder, UpdateInboxStore.Entry entry) {
            NativeContentItem first = entry.firstItem();
            if (UpdateInboxStore.CATEGORY_SOCIAL.equals(entry.category)
                    && entry.pageUrl != null
                    && !entry.pageUrl.trim().isEmpty()
                    && (first == null || first.imageUrl == null || first.imageUrl.trim().isEmpty())) {
                NativeContentItem cached =
                        SocialContentContextStore.find(UpdateInboxActivity.this, entry.pageUrl);
                if (cached != null && cached.imageUrl != null && !cached.imageUrl.trim().isEmpty()) {
                    first = cached;
                }
            }
            String imageUrl = first == null || WikiFeetRepository.isRetiredItem(first) ? "" : first.imageUrl;
            String referer = first == null ? "" : mediaReferer(first);
            boolean show = entry.creatorItem == null && imageUrl != null && !imageUrl.trim().isEmpty();
            java.util.ArrayList<String> stack = new java.util.ArrayList<>();
            java.util.ArrayList<String> referers = new java.util.ArrayList<>();
            if (UpdateInboxStore.CATEGORY_ONLYFAP.equals(entry.category)) {
                java.util.HashSet<String> artwork = new java.util.HashSet<>();
                for (UpdateInboxStore.CreatorItem child : entry.children) {
                    if (child == null || child.item == null || WikiFeetRepository.isRetiredItem(child.item)) continue;
                    String childImage = CreatorNotificationRows.artwork(child).trim();
                    if (childImage.isEmpty() || !artwork.add(CreatorUpdateIdentity.canonical(childImage))) continue;
                    stack.add(childImage);
                    referers.add(mediaReferer(child.item));
                    if (stack.size() == 3) break;
                }
            }
            if (stack.isEmpty() && show) {
                stack.add(imageUrl.trim());
                referers.add(referer);
            }
            show = !stack.isEmpty();
            if (!show && UpdateInboxStore.CATEGORY_SOCIAL.equals(entry.category)) {
                requestLocalSocialArtwork(entry);
            }
            holder.thumbnail.setVisibility(show ? View.VISIBLE : View.GONE);
            holder.thumbnail.setClickable(show);
            holder.thumbnail.setFocusable(show);
            holder.thumbnail.setContentDescription(show ? UpdateInboxStore.CATEGORY_ONLYFAP.equals(entry.category)
                    ? "Open latest creator item" : "Open video and conversation" : null);
            holder.thumbnail.setOnClickListener(show ? v -> {
                if (UpdateInboxStore.CATEGORY_ONLYFAP.equals(entry.category) && !entry.children.isEmpty())
                    openCreatorItem(entry, entry.children.get(0));
                else open(entry);
            } : null);
            boolean layered = stack.size() > 1;
            bindPreview(holder.thumbnail, show ? stack.get(0) : "", show ? referers.get(0) : "", dp(layered ? 50 : 56));
            bindPreview(holder.previewTwo, stack.size() > 1 ? stack.get(1) : "",
                    stack.size() > 1 ? referers.get(1) : "", dp(50));
            bindPreview(holder.previewThree, stack.size() > 2 ? stack.get(2) : "",
                    stack.size() > 2 ? referers.get(2) : "", dp(50));
        }

        private void bindPreview(ImageView image, String imageUrl, String referer, int size) {
            if (image == null) return;
            android.view.ViewGroup.LayoutParams params = image.getLayoutParams();
            if (params != null) {
                params.width = size;
                params.height = size;
                image.setLayoutParams(params);
            }
            Glide.with(image).clear(image);
            boolean show = imageUrl != null && !imageUrl.trim().isEmpty();
            image.setVisibility(show ? View.VISIBLE : View.GONE);
            if (!show) return;
            image.setImageDrawable(null);
            String safeReferer = referer != null && (referer.startsWith("https://") || referer.startsWith("http://"))
                    ? referer : "";
            loadImage(image, imageUrl, safeReferer, 0, false);
        }

        private void requestLocalSocialArtwork(UpdateInboxStore.Entry entry) {
            if (entry == null || entry.pageUrl == null || entry.pageUrl.trim().isEmpty()) return;
            String pageUrl = entry.pageUrl.trim();
            String key = ZeroChillSocialRepository.contentKey(pageUrl);
            if (key.isEmpty() || artworkChecked.contains(key) || !artworkLookups.add(key)) return;

            Context appContext = getApplicationContext();
            artworkIo.execute(() -> {
                NativeContentItem recovered = localArtworkFromHistory(appContext, pageUrl);
                if (recovered != null) SocialContentContextStore.remember(appContext, recovered);
                runOnUiThread(() -> {
                    artworkLookups.remove(key);
                    artworkChecked.add(key);
                    if (isFinishing() || isDestroyed() || recovered == null) return;
                    for (int i = 0; i < items().size(); i++) {
                        UpdateInboxStore.Entry candidate = items().get(i);
                        if (candidate != null
                                && key.equals(ZeroChillSocialRepository.contentKey(candidate.pageUrl))) {
                            notifyItemChanged(i, "artwork");
                        }
                    }
                });
            });
        }

        private String mediaReferer(NativeContentItem item) {
            String wikiFeetReferer = WikiFeetRepository.imageReferer(item);
            if (!wikiFeetReferer.isEmpty()) return wikiFeetReferer;
            return item.uploader.startsWith("http") ? item.uploader : item.url;
        }

        private void loadImage(
                ImageView view,
                String imageUrl,
                String referer,
                int fallback,
                boolean circle
        ) {
            if (imageUrl == null || imageUrl.trim().isEmpty()) return;
            LazyHeaders.Builder headers = new LazyHeaders.Builder()
                    .addHeader(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 Chrome/139.0 Mobile Safari/537.36"
                    );
            if (referer != null && !referer.trim().isEmpty()) {
                headers.addHeader("Referer", referer.trim());
            }
            GlideUrl model = new GlideUrl(imageUrl.trim(), headers.build());
            com.bumptech.glide.RequestBuilder<android.graphics.drawable.Drawable> request =
                    Glide.with(view)
                            .load(model)
                            .transition(circle ? ThumbnailFades.avatar() : ThumbnailFades.thumbnail());
            if (fallback != 0) request = request.placeholder(fallback).error(fallback);
            if (circle) request = request.circleCrop();
            request.into(view);
        }

        @Override
        public void onViewRecycled(Holder holder) {
            Glide.with(holder.avatar).clear(holder.avatar);
            if (holder.thumbnail != null) Glide.with(holder.thumbnail).clear(holder.thumbnail);
            if (holder.previewTwo != null) Glide.with(holder.previewTwo).clear(holder.previewTwo);
            if (holder.previewThree != null) Glide.with(holder.previewThree).clear(holder.previewThree);
            super.onViewRecycled(holder);
        }

        private String relativeTime(long timestamp) {
            long delta = Math.max(0L, System.currentTimeMillis() - timestamp);
            long minutes = delta / 60_000L;
            if (minutes < 1) return "now";
            if (minutes < 60) return minutes + "m";
            long hours = minutes / 60L;
            if (hours < 24) return hours + "h";
            long days = hours / 24L;
            if (days < 7) return days + "d";
            return (days / 7L) + "w";
        }

        final class Holder extends RecyclerView.ViewHolder {
            final LinearLayout row;
            final TextView section;
            final ImageView avatar;
            final TextView title;
            final TextView subtitle, time;
            final android.graphics.drawable.GradientDrawable highlight;
            final LinearLayout actions;
            final TextView reply;
            final TextView like;
            final ImageView thumbnail;
            final ImageView previewTwo;
            final ImageView previewThree;
            final View unread;
            String boundId;
            TextView videoBadge;

            Holder(android.widget.FrameLayout tile, ImageView image, View unread, TextView video) {
                super(tile);
                this.avatar = image;
                this.unread = unread;
                this.videoBadge = video;
                row = null; section = null; title = null; subtitle = null; time = null; highlight = null; actions = null;
                reply = null; like = null; thumbnail = null;
                previewTwo = null; previewThree = null;
            }

            Holder(
                    LinearLayout shell,
                    LinearLayout row,
                    TextView section,
                    ImageView avatar,
                    TextView title,
                    TextView subtitle,
                    TextView time,
                    LinearLayout actions,
                    TextView reply,
                    TextView like,
                    ImageView thumbnail,
                    ImageView previewTwo,
                    ImageView previewThree,
                    View unread
            ) {
                super(shell);
                this.row = row;
                this.section = section;
                this.avatar = avatar;
                this.title = title;
                this.subtitle = subtitle;
                this.time = time;
                int accent = AppearanceTheme.accent(UpdateInboxActivity.this);
                boolean rtl = getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
                highlight = new android.graphics.drawable.GradientDrawable(rtl
                        ? android.graphics.drawable.GradientDrawable.Orientation.RIGHT_LEFT
                        : android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 32),
                                androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 12),
                                androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 0)});
                this.actions = actions;
                this.reply = reply;
                this.like = like;
                this.thumbnail = thumbnail;
                this.previewTwo = previewTwo;
                this.previewThree = previewThree;
                this.unread = unread;
            }
        }
    }
}
