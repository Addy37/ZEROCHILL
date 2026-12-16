package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** All starred creators, including favorites saved before the creator catalog existed. */
public final class CreatorsActivity extends Activity {
    private static final int REQUEST_PICK_AVATAR = 4106;
    private static final String RECENT_PREFS = "creator_recent_v1";
    private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ#";

    private static final java.util.concurrent.ExecutorService ARTWORK_IO = java.util.concurrent.Executors.newSingleThreadExecutor();
    private java.util.concurrent.Future<?> artworkTask;
    private static final ThreadPoolExecutor GALLERY_ARTWORK_IO = CreatorAvatarFallback.COVER_IO;

    private final Set<String> changedCacheSessions = new LinkedHashSet<>();
    private boolean cacheArtworkRefreshPosted;
    private boolean allCacheSessionsChanged;
    private final Runnable cacheArtworkRefresh = this::refreshCacheArtwork;
    private final SharedPreferences.OnSharedPreferenceChangeListener cacheArtworkListener = (prefs, key) -> {
        if (key != null) changedCacheSessions.add(key);
        else allCacheSessionsChanged = true;
        if (!cacheArtworkRefreshPosted) {
            cacheArtworkRefreshPosted = true;
            this.recycler.postDelayed(cacheArtworkRefresh, 250);
        }
    };

    private void refreshCacheArtwork() {
        cacheArtworkRefreshPosted = false;
        if (!stopped && adapter != null) {
            adapter.refreshCacheArtwork(changedCacheSessions, allCacheSessionsChanged);
        }
        allCacheSessionsChanged = false;
        changedCacheSessions.clear();
    }

    private LinearLayout artworkPanel,mergeBar;
    private TextView artworkStatus,artworkPercent,mergeCount,mergeAction;
    private SmartCacheProgressView artworkProgress;
    private TextView screenTitle;
    private ZeroChillMenu activeMenu;
    private final java.util.LinkedHashSet<String> selectedGroups=new java.util.LinkedHashSet<>();
    private int artworkRestored;
    private boolean artworkRefreshPosted;
    private final Runnable artworkRefresh=()->{
        artworkRefreshPosted=false;
        if(!this.stopped&&this.adapter!=null)this.adapter.refreshArtwork();
    };
    private java.util.concurrent.atomic.AtomicBoolean artworkCancelled = new java.util.concurrent.atomic.AtomicBoolean();
    private int artworkRun;
    private EditText input;
    private LibraryDestinationChrome.SearchController inlineSearch;
    private TextView empty, count, recentLabel, allFilter, updatesFilter;
    private boolean updatesOnly, mergeMode;
    private RecyclerView recycler;
    private HorizontalScrollView recentScroll;
    private LinearLayout recentRow;
    private TextView stickyLetter;
    private LinearLayout letterIndex;
    private TextView letterBubble;
    private String activeIndexLetter;
    private boolean indexDragging;
    private int indexPointer = -1;
    private final boolean[] availableIndexLetters = new boolean[LETTERS.length()];
    private final Paint letterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RecyclerView.ItemDecoration letterDecoration = new RecyclerView.ItemDecoration() {
        @Override public void getItemOffsets(Rect outRect, View view, RecyclerView parent, RecyclerView.State state) {
            int position = parent.getChildAdapterPosition(view);
            if (rowStartsLetter(position)) outRect.top = dp(20);
        }

        @Override public void onDraw(Canvas canvas, RecyclerView parent, RecyclerView.State state) {
            if (adapter == null) return;
            letterPaint.setColor(0xFF9AA7B2);
            letterPaint.setTextSize(dp(11));
            letterPaint.setTypeface(Typeface.DEFAULT_BOLD);
            int span = spanCount();
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                int position = parent.getChildAdapterPosition(child);
                if (position < 0 || position % span != 0 || !rowStartsLetter(position)) continue;
                canvas.drawText(rowLetter(position), child.getLeft(), child.getTop() - dp(6), letterPaint);
            }
        }
    };
    private CreatorGridAdapter adapter;
    private Parcelable pendingScroll;
    private ArrayList<String> pendingAvatarKeys;
    private boolean badgesDirty;
    private boolean stopped;
    private int scrollDirection = 1;
    private boolean prefetchPosted;
    private final Runnable avatarPrefetch = () -> {
        prefetchPosted = false;
        if (!stopped && adapter != null) adapter.prefetchAvatars(scrollDirection);
    };
    private final Runnable badgeRefresh = () -> {
        if (!badgesDirty || stopped || indexDragging
                || recycler.getScrollState() != RecyclerView.SCROLL_STATE_IDLE) return;
        if (recycler.isComputingLayout()) {
            recycler.postOnAnimation(this.badgeRefresh);
            return;
        }
        badgesDirty = false;
        if (updatesOnly) render(); else adapter.refreshBadges();
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener inboxListener = (prefs, key) -> {
        badgesDirty = true;
        recycler.removeCallbacks(badgeRefresh);
        recycler.post(badgeRefresh);
    };

    private void scheduleAvatarPrefetch() {
        if (stopped || prefetchPosted || indexDragging) return;
        prefetchPosted = true;
        recycler.postOnAnimation(avatarPrefetch);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LibraryDestinationChrome.prepareWindow(this);
        LibraryPrivacy.protectDestination(this);
        LinearLayout root = BrowseUi.screen(this);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(8), dp(12), dp(8));
        header.addView(BrowseUi.action(this, "‹", "Back", v -> finish()), new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = BrowseUi.text(this, "Favorite creators", 20, Color.WHITE);
        screenTitle=title;
        title.setPadding(dp(12), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(BrowseUi.action(this, "+", "Find creators", v -> startActivity(SearchActivity.createBunkrSearch(this))),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(BrowseUi.action(this, "⋮", "Favorite creators menu", v -> {
            ZeroChillMenu menu = new ZeroChillMenu(this, v);
            menu.getMenu().add("Fetch missing artwork").setOnMenuItemClickListener(item -> {
                fetchMissingArtwork(); return true;
            });
            menu.getMenu().add(mergeMode ? "Exit selection" : "Merge creators").setOnMenuItemClickListener(item -> {
                setMergeMode(!mergeMode);return true;
            });
            showTrackedMenu(menu);
        }), new LinearLayout.LayoutParams(dp(48), dp(48)));
        LibraryDestinationChrome.attachHeader(root, header, title);
        input = new ZeroChillEditText(this);
        input.setHint("Search your favorite creators");
        input.setHintTextColor(BrowseUi.MUTED);
        input.setTextColor(Color.WHITE);
        input.setTextSize(16);
        input.setSingleLine(true);
        input.setPadding(dp(14), 0, dp(14), 0);
        LibraryDestinationChrome.styleSearch(this, input);
        inlineSearch = LibraryDestinationChrome.attachInlineSearch(this, header, title, input);
        header.getChildAt(0).setOnClickListener(v -> onBackPressed());
        count = BrowseUi.text(this, "", 12, BrowseUi.MUTED);
        count.setPadding(dp(16), dp(4), dp(16), dp(8));
        LibraryDestinationChrome.attachSummary(root, count, R.drawable.ic_more_account, null, null);
        LinearLayout filters = new LinearLayout(this);
        filters.setPadding(dp(12), 0, dp(12), dp(8));
        filters.setGravity(Gravity.CENTER_VERTICAL);
        allFilter = creatorFilter("All creators", false);
        updatesFilter = creatorFilter("New updates", true);
        filters.addView(allFilter);
        filters.addView(updatesFilter);
        root.addView(filters, new LinearLayout.LayoutParams(-1, -2));
        createArtworkPanel(root);
        empty = BrowseUi.text(this, "", 15, BrowseUi.MUTED);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(24), dp(32), dp(24), dp(24));
        LibraryDestinationChrome.styleEmpty(this, empty);
        LibraryDestinationChrome.decorateEmpty(empty, R.drawable.ic_more_account);
        LinearLayout.LayoutParams emptyParams = new LinearLayout.LayoutParams(-1, -2);
        emptyParams.setMargins(dp(12), dp(6), dp(12), dp(12));
        root.addView(empty, emptyParams);
        recycler = new RecyclerView(this);
        GridLayoutManager grid = new GridLayoutManager(this, 3);
        grid.setInitialPrefetchItemCount(6);
        recycler.setLayoutManager(grid);
        // The grid fills a weighted, fixed viewport; item count does not size the RecyclerView.
        recycler.setHasFixedSize(true);
        recycler.setItemViewCacheSize(6);
        recycler.getRecycledViewPool().setMaxRecycledViews(0, 12);
        recycler.setItemAnimator(null);
        recycler.setClipToPadding(false);
        recycler.setPadding(dp(8), dp(2), dp(30), dp(20));
        recycler.addItemDecoration(letterDecoration);
        adapter = new CreatorGridAdapter();
        recycler.setAdapter(adapter);
        recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView view, int dx, int dy) {
                if(dx!=0||dy!=0)dismissMenu();
                if (dy != 0) scrollDirection = dy > 0 ? 1 : -1;
                scheduleAvatarPrefetch();
                updateStickyLetter();
            }
            @Override public void onScrollStateChanged(RecyclerView view, int state) {
                if(state!=RecyclerView.SCROLL_STATE_IDLE)dismissMenu();
                scheduleAvatarPrefetch();
                if (state == RecyclerView.SCROLL_STATE_IDLE) view.post(badgeRefresh);
            }
        });


        recentLabel = BrowseUi.text(this, "Recently visited", 12, AppearanceTheme.secondaryText(this));
        recentLabel.setPadding(dp(16), dp(2), dp(16), dp(6));
        recentLabel.setVisibility(View.GONE);
        root.addView(recentLabel);
        recentScroll = new HorizontalScrollView(this);
        recentScroll.setHorizontalScrollBarEnabled(false);
        recentScroll.setVisibility(View.GONE);
        recentRow = new LinearLayout(this);
        recentRow.setOrientation(LinearLayout.HORIZONTAL);
        recentRow.setPadding(dp(12), 0, dp(12), dp(8));
        recentScroll.addView(recentRow, new HorizontalScrollView.LayoutParams(-2, -2));
        root.addView(recentScroll, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout stage = new FrameLayout(this);
        stage.addView(recycler, new FrameLayout.LayoutParams(-1, -1));
        stickyLetter = BrowseUi.text(this, "", 12, Color.WHITE);
        stickyLetter.setTypeface(null, Typeface.BOLD);
        stickyLetter.setPadding(dp(14), dp(4), dp(14), dp(4));
        stickyLetter.setBackgroundColor(Color.argb(230, 8, 10, 12));
        stickyLetter.setVisibility(View.GONE);
        FrameLayout.LayoutParams stickyParams = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        stickyParams.rightMargin = dp(22);
        stage.addView(stickyLetter, stickyParams);
        letterBubble = BrowseUi.text(this, "", 28, AppearanceTheme.onAccent(this));
        letterBubble.setGravity(Gravity.CENTER);
        letterBubble.setTypeface(null, Typeface.BOLD);
        letterBubble.setBackground(BrowseUi.rounded(this, AppearanceTheme.accent(this), 18));
        letterBubble.setElevation(dp(4));
        letterBubble.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        letterBubble.setVisibility(View.GONE);
        FrameLayout.LayoutParams bubbleParams = new FrameLayout.LayoutParams(dp(58), dp(58),
                Gravity.TOP | Gravity.END);
        bubbleParams.setMarginEnd(dp(42));
        stage.addView(letterBubble, bubbleParams);

        // Keep the visible letters in their original 22dp column, with a wider
        // invisible touch target to its left. Capture the entire gesture here.
        letterIndex = new LinearLayout(this) {
            @Override public boolean onInterceptTouchEvent(android.view.MotionEvent event) {
                return true;
            }
            @Override public boolean onTouchEvent(android.view.MotionEvent event) {
                return handleIndexTouch(event);
            }
        };
        letterIndex.setOrientation(LinearLayout.VERTICAL);
        letterIndex.setGravity(Gravity.CENTER_HORIZONTAL);
        letterIndex.setPaddingRelative(dp(12), 0, 0, 0);
        stage.addView(letterIndex, new FrameLayout.LayoutParams(dp(34), -1, Gravity.END));
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        createMergeBar(root);
        setContentView(root);
        input.addTextChangedListener(BrowseUi.onText(value -> render()));
        if (state != null) {
            updatesOnly = state.getBoolean("updates_only", false);
            mergeMode = state.getBoolean("merge_mode", false);
            ArrayList<String> restored=state.getStringArrayList("merge_selection");
            if(mergeMode&&restored!=null)selectedGroups.addAll(restored);
            input.setText(state.getString("query", ""));
            inlineSearch.restore(state);
            pendingScroll = state.getParcelable("scroll");
            pendingAvatarKeys = state.getStringArrayList("pending_avatar_keys");
        }
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    private void dismissMenu(){
        ZeroChillMenu menu=activeMenu;activeMenu=null;if(menu!=null)menu.dismiss();
    }
    private void showTrackedMenu(ZeroChillMenu menu){
        dismissMenu();activeMenu=menu;
        menu.setOnDismissListener(()->{if(activeMenu==menu)activeMenu=null;});
        menu.show();
    }
    private TextView panelAction(String label,Runnable action){
        TextView view=BrowseUi.text(this,label,14,AppearanceTheme.accent(this));
        view.setGravity(Gravity.CENTER);view.setMinHeight(dp(44));view.setPadding(dp(12),0,dp(12),0);
        view.setOnClickListener(v->action.run());ZeroChillMotion.installPressFeedback(view);return view;
    }
    private void createArtworkPanel(LinearLayout root){
        artworkPanel=new LinearLayout(this);artworkPanel.setOrientation(LinearLayout.VERTICAL);
        artworkPanel.setPadding(dp(14),dp(8),dp(12),dp(12));
        artworkPanel.setBackground(BrowseUi.rounded(this,AppearanceTheme.surface(this),18));
        LinearLayout.LayoutParams outer=new LinearLayout.LayoutParams(-1,-2);outer.setMargins(dp(12),0,dp(12),dp(8));root.addView(artworkPanel,outer);
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout copy=new LinearLayout(this);copy.setOrientation(LinearLayout.VERTICAL);
        TextView title=BrowseUi.text(this,"Restoring artwork",14,AppearanceTheme.primaryText(this));
        title.setTypeface(null,Typeface.BOLD);copy.addView(title);
        artworkStatus=BrowseUi.text(this,"Checking favorite creators…",12,AppearanceTheme.secondaryText(this));copy.addView(artworkStatus);
        row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        artworkPercent=BrowseUi.text(this,"",18,AppearanceTheme.accent(this));row.addView(artworkPercent);
        TextView cancel=panelAction("×",this::cancelArtwork);cancel.setContentDescription("Cancel artwork restoration");row.addView(cancel,new LinearLayout.LayoutParams(dp(44),dp(44)));
        artworkPanel.addView(row);
        artworkProgress=new SmartCacheProgressView(this);
        artworkPanel.addView(artworkProgress,new LinearLayout.LayoutParams(-1,dp(6)));
        artworkPanel.setVisibility(View.GONE);
    }
    private void fetchMissingArtwork() {
        if(artworkTask!=null&&!artworkTask.isDone())return;
        artworkCancelled=new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.concurrent.atomic.AtomicBoolean cancelled=artworkCancelled;
        final int run=++artworkRun;
        artworkRestored=0;
        artworkStatus.setText("Checking favorite creators…");artworkPercent.setText("");
        artworkProgress.setProgress(-1,true);artworkPanel.setVisibility(View.VISIBLE);
        artworkTask=ARTWORK_IO.submit(()->{
            FavoriteCreatorArtworkHydrator.Result result=new FavoriteCreatorArtworkHydrator()
                    .fetchMissing(this,cancelled::get,progress->runOnUiThread(()->{
                if(stopped||cancelled.get()||run!=artworkRun)return;
                artworkStatus.setText(progress.completed+" of "+progress.total+" creators checked");
                float fraction=progress.total==0?1f:(float)progress.completed/progress.total;
                artworkPercent.setText(Math.round(fraction*100)+"%");artworkProgress.setProgress(fraction,true);
                if(progress.restored>artworkRestored){
                    artworkRestored=progress.restored;
                    if(!artworkRefreshPosted){artworkRefreshPosted=true;artworkPanel.postDelayed(artworkRefresh,400);}
                }
            }));
            runOnUiThread(()->{
                if(stopped||cancelled.get()||run!=artworkRun)return;
                artworkPanel.removeCallbacks(artworkRefresh);artworkRefreshPosted=false;adapter.refreshArtwork();
                artworkPanel.setVisibility(View.GONE);
                String summary=result.total==0?"All favorite creators already have artwork."
                        :"Artwork restored for "+result.restored+" creators. "+result.unresolved+" could not be matched."
                        +(result.errors==0?"":" "+result.errors+" lookups failed.");
                ZeroChillToast.makeText(this,summary,ZeroChillToast.LENGTH_LONG).show();
            });
        });
    }
    private void cancelArtwork(){
        artworkRun++;artworkCancelled.set(true);
        if(artworkTask!=null)artworkTask.cancel(true);
        if(artworkPanel!=null){
            artworkPanel.removeCallbacks(artworkRefresh);artworkRefreshPosted=false;
            if(artworkPanel.getVisibility()==View.VISIBLE&&!stopped&&adapter!=null)adapter.refreshArtwork();
            artworkPanel.setVisibility(View.GONE);
        }
    }
    private static String selectionKey(CreatorCatalog.FavoriteGroup group){
        java.util.ArrayList<String> keys=new java.util.ArrayList<>(group.relationshipKeys);
        java.util.Collections.sort(keys);
        return new org.json.JSONArray(keys).toString();
    }
    private void createMergeBar(LinearLayout root){
        mergeBar=new LinearLayout(this);mergeBar.setGravity(Gravity.CENTER_VERTICAL);
        mergeBar.setPadding(dp(14),dp(8),dp(12),dp(8));
        mergeBar.setBackground(BrowseUi.rounded(this,AppearanceTheme.surface(this),18));
        mergeCount=BrowseUi.text(this,"0 selected",14,AppearanceTheme.primaryText(this));
        mergeCount.setTypeface(null,Typeface.BOLD);
        mergeBar.addView(mergeCount,new LinearLayout.LayoutParams(0,-2,1));
        TextView cancel=panelAction("Cancel",()->setMergeMode(false));mergeBar.addView(cancel);
        mergeAction=panelAction("Merge creators",this::confirmSelected);
        mergeAction.setBackground(BrowseUi.rounded(this,AppearanceTheme.accent(this),14));
        mergeAction.setTextColor(AppearanceTheme.onAccent(this));
        mergeBar.addView(mergeAction);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);params.setMargins(dp(12),dp(6),dp(12),dp(8));root.addView(mergeBar,params);
        mergeBar.setVisibility(View.GONE);
    }
    private void updateMergeBar(){
        screenTitle.setText(mergeMode?"Select creators":"Favorite creators");
        mergeBar.setVisibility(mergeMode?View.VISIBLE:View.GONE);
        mergeCount.setText(selectedGroups.size()+" selected");
        mergeAction.setEnabled(selectedGroups.size()>=2);mergeAction.setAlpha(selectedGroups.size()>=2?1f:.45f);
    }
    private void setMergeMode(boolean enabled){
        dismissMenu();mergeMode=enabled;selectedGroups.clear();
        if(recycler!=null&&recycler.getLayoutManager()!=null)pendingScroll=recycler.getLayoutManager().onSaveInstanceState();
        if(enabled)updatesOnly=false;
        render();
    }
    private void toggleSelection(CreatorCatalog.FavoriteGroup group){
        if(!mergeMode)return;
        String key=selectionKey(group);
        if(!selectedGroups.remove(key))selectedGroups.add(key);
        updateMergeBar();adapter.refreshSelection(key);
    }
    private void confirmSelected(){
        if(!mergeMode||selectedGroups.size()<2)return;
        java.util.LinkedHashMap<String,CreatorCatalog.FavoriteGroup> current=new java.util.LinkedHashMap<>();
        for(CreatorCatalog.FavoriteGroup group:CreatorCatalog.favoriteGroups(this))current.put(selectionKey(group),group);
        if(!current.keySet().containsAll(selectedGroups)){
            selectedGroups.retainAll(current.keySet());render();
            ZeroChillToast.makeText(this,"Favorites changed. Check your selection.",ZeroChillToast.LENGTH_SHORT).show();return;
        }
        java.util.Iterator<String> iterator=selectedGroups.iterator();
        CreatorCatalog.FavoriteGroup first=current.get(iterator.next());
        java.util.LinkedHashMap<String,NativeContentItem> members=new java.util.LinkedHashMap<>(first.members);
        java.util.LinkedHashSet<String> source=new java.util.LinkedHashSet<>(first.relationshipKeys),target=new java.util.LinkedHashSet<>();
        while(iterator.hasNext()){
            CreatorCatalog.FavoriteGroup group=current.get(iterator.next());
            if(!java.util.Collections.disjoint(source,group.relationshipKeys)||!java.util.Collections.disjoint(target,group.relationshipKeys))return;
            members.putAll(group.members);target.addAll(group.relationshipKeys);
        }
        String name=first.members.keySet().iterator().next();
        for(Map.Entry<String,NativeContentItem> entry:first.members.entrySet())
            if(entry.getValue().title.equals(first.item.title)){name=entry.getKey();break;}
        BrowseUi.hideKeyboard(this,input);
        CreatorMergeSheet.show(this,"Merge creators",members,name,name,"Merge",(chosenName,chosenAvatar)->{
            if(ManualCreatorMergeStore.merge(this,source,target,chosenName,chosenAvatar)){
                setMergeMode(false);SmartCacheAutomation.kick(getApplicationContext());
            }else ZeroChillToast.makeText(this,"Could not merge these creators.",ZeroChillToast.LENGTH_SHORT).show();
        });
    }

    private TextView creatorFilter(String title, boolean updates) {
        TextView chip = BrowseUi.text(this, title, 13, AppearanceTheme.primaryText(this));
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(44));
        params.setMarginEnd(dp(6));
        chip.setLayoutParams(params);
        chip.setOnClickListener(v -> {
            if (updatesOnly == updates) return;
            updatesOnly = updates;
            if(updates){mergeMode=false;selectedGroups.clear();}
            render();
            recycler.scrollToPosition(0);
        });
        ZeroChillMotion.installPressFeedback(chip);
        return chip;
    }

    static String creatorLetter(String title) {
        String normalized = CreatorNameMatcher.normalized(title == null ? "" : title);
        return LibraryBrowseGroups.letter(normalized);
    }

    private void render() {
        List<CreatorCatalog.FavoriteGroup> creators = CreatorCatalog.favoriteGroups(this);
        String query = input.getText().toString();
        creators.removeIf(group -> CreatorNameMatcher.rank(group.item.title, query) == Integer.MAX_VALUE
                && group.members.values().stream().noneMatch(member ->
                CreatorNameMatcher.rank(member.title, query) != Integer.MAX_VALUE));
        // Keep each letter contiguous; symbols belong at the end of the index.
        creators.sort(java.util.Comparator.comparingInt((CreatorCatalog.FavoriteGroup group) ->
                LETTERS.indexOf(creatorLetter(group.item.title)))
                .thenComparing(group -> CreatorNameMatcher.normalized(group.item.title)));
        bindRecent(creators);
        updateMergeBar();
        if (updatesOnly) {
            Map<String, Integer> counts = UpdateInboxStore.unreadCreatorContentCounts(this);
            creators.removeIf(group -> UpdateInboxStore.unreadCreatorContentCount(counts, creatorAliases(group)) == 0);
        }
        ZeroChillUi.styleSourceRailChip(allFilter, !updatesOnly);
        ZeroChillUi.styleSourceRailChip(updatesFilter, updatesOnly);
        allFilter.setSelected(!updatesOnly);
        updatesFilter.setSelected(updatesOnly);
        adapter.replace(creators);
        bindLetterIndex();
        updateStickyLetter();
        count.setText(creators.size() + (creators.size() == 1 ? " creator" : " creators")
                + (mergeMode ? " · Tap profiles to select" : updatesOnly ? " · New updates" : " · A–Z"));
        empty.setVisibility(creators.isEmpty() ? View.VISIBLE : View.GONE);
        empty.setText(updatesOnly ? "No creators with new updates." : input.length() == 0 ? "No favorite creators yet\n\nTap + to find creators, then tap ☆ to save them here."
                : "No favorite creators match your search.");
        if (pendingScroll != null) {
            recycler.getLayoutManager().onRestoreInstanceState(pendingScroll);
            pendingScroll = null;
        }
    }

    @Override public void onBackPressed() {
        if(activeMenu!=null){dismissMenu();return;}
        if (inlineSearch != null && inlineSearch.close()) return;
        if (mergeMode) { setMergeMode(false); return; }
        super.onBackPressed();
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
            CreatorGalleryTransition.clearTap(this);
        }
        CreatorGalleryTransition.recordTap(this, event);
        return super.dispatchTouchEvent(event);
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        CreatorGalleryTransition.clearTap(this);
        return super.dispatchKeyEvent(event);
    }

    private int spanCount() {
        if (recycler != null && recycler.getLayoutManager() instanceof GridLayoutManager) {
            return Math.max(1, ((GridLayoutManager) recycler.getLayoutManager()).getSpanCount());
        }
        return 3;
    }

    private boolean rowStartsLetter(int position) {
        if (adapter == null || position < 0) return false;
        int span = spanCount();
        int start = (position / span) * span;
        for (int i = start; i < start + span && i < adapter.getItemCount(); i++) {
            if (adapter.startsLetter(i)) return true;
        }
        return false;
    }

    private String rowLetter(int position) {
        int span = spanCount();
        int start = Math.max(0, position) / span * span;
        StringBuilder label = new StringBuilder();
        for (int i = start; i < start + span && i < adapter.getItemCount(); i++) {
            if (!adapter.startsLetter(i)) continue;
            if (label.length() > 0) label.append("  ");
            label.append(adapter.letterAt(i));
        }
        return label.toString();
    }

    private void updateStickyLetter() {
        if (stickyLetter == null || adapter == null) return;
        GridLayoutManager grid = recycler.getLayoutManager() instanceof GridLayoutManager
                ? (GridLayoutManager) recycler.getLayoutManager() : null;
        int first = grid == null ? -1 : grid.findFirstVisibleItemPosition();
        if (first < 0 || adapter.getItemCount() == 0) {
            stickyLetter.setVisibility(View.GONE);
            return;
        }
        stickyLetter.setText(adapter.letterAt(first));
        View child = grid.findViewByPosition(first);
        boolean headerOnScreen = rowStartsLetter(first) && child != null && child.getTop() >= recycler.getPaddingTop();
        stickyLetter.setVisibility(headerOnScreen ? View.GONE : View.VISIBLE);
    }

    private void bindLetterIndex() {
        if (letterIndex == null || adapter == null) return;
        endIndexDrag(false);
        letterIndex.removeAllViews();
        java.util.Arrays.fill(availableIndexLetters, false);
        if (adapter.getItemCount() == 0) {
            letterIndex.setVisibility(View.GONE);
            return;
        }
        letterIndex.setVisibility(View.VISIBLE);
        for (int i = 0; i < LETTERS.length(); i++) {
            String letter = String.valueOf(LETTERS.charAt(i));
            boolean present = adapter.positionForLetter(letter) >= 0;
            availableIndexLetters[i] = present;
            TextView tick = new TextView(this);
            tick.setText(letter);
            tick.setTextSize(9);
            tick.setGravity(Gravity.CENTER);
            tick.setIncludeFontPadding(false);
            tick.setTextColor(present ? AppearanceTheme.primaryText(this) : 0xFF44515C);
            tick.setContentDescription(letter + " creators");
            if (present) {
                tick.setFocusable(true);
                tick.setOnClickListener(v -> jumpToLetter(letter));
            }
            letterIndex.addView(tick, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
    }

    private boolean handleIndexTouch(android.view.MotionEvent event) {
        switch (event.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                if (adapter == null || adapter.getItemCount() == 0 || letterIndex.getHeight() <= 0) return false;
                indexDragging = true;
                indexPointer = event.getPointerId(0);
                activeIndexLetter = null;
                letterIndex.getParent().requestDisallowInterceptTouchEvent(true);
                recycler.stopScroll();
                recycler.removeCallbacks(avatarPrefetch);
                prefetchPosted = false;
                adapter.clearPrefetch();
                updateIndexDrag(event.getY(0));
                return true;
            case android.view.MotionEvent.ACTION_MOVE:
                if (!indexDragging) return false;
                int pointer = event.findPointerIndex(indexPointer);
                if (pointer >= 0) updateIndexDrag(event.getY(pointer));
                return true;
            case android.view.MotionEvent.ACTION_POINTER_UP:
                if (indexDragging && event.getPointerId(event.getActionIndex()) == indexPointer) {
                    endIndexDrag(true);
                }
                return true;
            case android.view.MotionEvent.ACTION_UP:
                if (indexDragging) {
                    int last = event.findPointerIndex(indexPointer);
                    if (last >= 0) updateIndexDrag(event.getY(last));
                    endIndexDrag(true);
                }
                return true;
            case android.view.MotionEvent.ACTION_CANCEL:
                endIndexDrag(false);
                return true;
            default:
                return indexDragging;
        }
    }

    private void updateIndexDrag(float y) {
        int childCount = letterIndex.getChildCount();
        if (childCount == 0) return;
        int requested = childCount - 1;
        for (int i = 0; i < childCount; i++) {
            if (y < letterIndex.getChildAt(i).getBottom()) {
                requested = i;
                break;
            }
        }
        int resolved = nearestAvailableIndex(requested, availableIndexLetters);
        if (resolved < 0) return;
        String letter = String.valueOf(LETTERS.charAt(resolved));
        if (!letter.equals(activeIndexLetter)) {
            activeIndexLetter = letter;
            jumpToLetter(letter);
            highlightIndex(letter);
            if (getSharedPreferences("app_prefs", MODE_PRIVATE).getBoolean("haptics_enabled", true)) {
                letterIndex.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
        }
        if (letterBubble.getVisibility() != View.VISIBLE || letterBubble.getAlpha() != 1f) {
            letterBubble.animate().cancel();
            letterBubble.setAlpha(1f);
            letterBubble.setVisibility(View.VISIBLE);
        }
        if (!letter.contentEquals(letterBubble.getText())) letterBubble.setText(letter);
        View stage = (View) letterIndex.getParent();
        float maxTop = Math.max(0, stage.getHeight() - dp(58));
        letterBubble.setTranslationY(Math.max(0, Math.min(maxTop,
                letterIndex.getTop() + y - dp(29))));
    }

    // Prefer the next letter on a tie; missing letters never jump to an empty section.
    static int nearestAvailableIndex(int requested, boolean[] available) {
        if (available == null || available.length == 0) return -1;
        int index = Math.max(0, Math.min(requested, available.length - 1));
        for (int distance = 0; distance < available.length; distance++) {
            int next = index + distance;
            if (next < available.length && available[next]) return next;
            int previous = index - distance;
            if (previous >= 0 && available[previous]) return previous;
        }
        return -1;
    }

    private void highlightIndex(String active) {
        for (int i = 0; i < letterIndex.getChildCount(); i++) {
            TextView tick = (TextView) letterIndex.getChildAt(i);
            String letter = tick.getText().toString();
            boolean selected = letter.equals(active);
            boolean present = availableIndexLetters[i];
            tick.setSelected(selected);
            tick.setTextColor(selected ? AppearanceTheme.onAccent(this)
                    : present ? AppearanceTheme.primaryText(this) : 0xFF44515C);
            tick.setBackground(selected ? BrowseUi.rounded(this, AppearanceTheme.accent(this), 10) : null);
        }
    }

    private void endIndexDrag(boolean animate) {
        boolean wasDragging = indexDragging;
        indexDragging = false;
        indexPointer = -1;
        activeIndexLetter = null;
        if (letterIndex != null && letterIndex.getParent() != null && wasDragging) {
            letterIndex.getParent().requestDisallowInterceptTouchEvent(false);
            highlightIndex(null);
        }
        if (letterBubble != null) {
            letterBubble.animate().cancel();
            if (animate && wasDragging && ZeroChillMotion.animationsEnabled(this)
                    && letterBubble.getVisibility() == View.VISIBLE) {
                letterBubble.animate().alpha(0f).setDuration(130L).withEndAction(() -> {
                    if (!indexDragging) letterBubble.setVisibility(View.GONE);
                }).start();
            } else {
                letterBubble.setVisibility(View.GONE);
                letterBubble.setAlpha(1f);
            }
        }
        if (wasDragging && !stopped) {
            scheduleAvatarPrefetch();
            if (badgesDirty) recycler.post(badgeRefresh);
        }
    }

    private void jumpToLetter(String letter) {
        int position = adapter.positionForLetter(letter);
        if (position < 0 || !(recycler.getLayoutManager() instanceof GridLayoutManager)) return;
        ((GridLayoutManager) recycler.getLayoutManager()).scrollToPositionWithOffset(position, dp(22));
        recycler.post(this::updateStickyLetter);
    }

    private void bindRecent(List<CreatorCatalog.FavoriteGroup> creators) {
        if (recentScroll == null || recentRow == null) return;
        recentRow.removeAllViews();
        boolean searching = input != null && input.length() > 0;
        if (mergeMode || updatesOnly || searching || creators == null || creators.isEmpty()) {
            recentScroll.setVisibility(View.GONE);
            recentLabel.setVisibility(View.GONE);
            return;
        }
        Map<String, CreatorCatalog.FavoriteGroup> byUrl = new HashMap<>();
        for (CreatorCatalog.FavoriteGroup group : creators) {
            if (group.item != null && group.item.url != null && !group.item.url.isEmpty())
                byUrl.put(group.item.url, group);
        }
        int shown = 0;
        for (String url : recentUrls()) {
            CreatorCatalog.FavoriteGroup group = byUrl.get(url);
            if (group == null) continue;
            recentRow.addView(recentChip(group));
            if (++shown == 8) break;
        }
        recentScroll.setVisibility(shown == 0 ? View.GONE : View.VISIBLE);
        recentLabel.setVisibility(shown == 0 ? View.GONE : View.VISIBLE);
    }

    private View recentChip(CreatorCatalog.FavoriteGroup group) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.VERTICAL);
        chip.setGravity(Gravity.CENTER_HORIZONTAL);
        chip.setPadding(dp(6), 0, dp(6), 0);
        chip.setContentDescription("Recent " + group.item.title);
        chip.setOnClickListener(v -> openCreator(group, chip));
        ImageView avatar = new ImageView(this);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackgroundColor(Color.rgb(19, 23, 27));
        avatar.setClipToOutline(true);
        avatar.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        chip.addView(avatar, new LinearLayout.LayoutParams(dp(48), dp(48)));
        if (group.item.imageUrl != null && !group.item.imageUrl.isEmpty()) {
            Glide.with(avatar).load(group.item.imageUrl).dontTransform().override(dp(96), dp(96)).into(avatar);
        } else {
            avatar.setImageResource(R.drawable.ic_more_account);
        }
        TextView name = BrowseUi.text(this, group.item.title, 11, Color.WHITE);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(dp(64), -2);
        nameParams.topMargin = dp(4);
        chip.addView(name, nameParams);
        return chip;
    }

    private void rememberRecent(String url) {
        String value = url == null ? "" : url.trim();
        if (value.isEmpty()) return;
        ArrayList<String> urls = new ArrayList<>();
        urls.add(value);
        for (String existing : recentUrls()) {
            if (existing.equals(value)) continue;
            urls.add(existing);
            if (urls.size() == 8) break;
        }
        getSharedPreferences(RECENT_PREFS, MODE_PRIVATE).edit()
                .putString("urls", TextUtils.join("\n", urls)).apply();
    }

    private List<String> recentUrls() {
        ArrayList<String> urls = new ArrayList<>();
        String raw = getSharedPreferences(RECENT_PREFS, MODE_PRIVATE).getString("urls", "");
        if (raw == null || raw.isEmpty()) return urls;
        for (String existing : raw.split("\n")) if (!existing.isEmpty()) urls.add(existing);
        return urls;
    }

    private void openCreator(CreatorCatalog.FavoriteGroup group, View anchor) {
        if (group == null || group.item == null) return;
        if (group.item.url != null) rememberRecent(group.item.url);
        BrowseUi.hideKeyboard(this, input);
        CreatorGallerySpec spec = CreatorGallerySpec.from(group);
        String sessionId = CreatorGalleryPreloader.sessionId(this, spec.sessionKey);
        if (sessionId.isEmpty() && spec.grouped) {
            sessionId = CreatorGalleryPreloader.composeInMemoryMergedSession(this, spec);
        }
        CreatorGalleryTransition.start(this,
                NativeFeedBrowserActivity.createCreatorGallery(this, spec, sessionId), anchor, group.item);
    }

    private void showMenu(View anchor, CreatorCatalog.FavoriteGroup group) {
        if(mergeMode)return;
        ZeroChillMenu menu = new ZeroChillMenu(this, anchor);
        if (group.manual) {
            menu.getMenu().add("Merged creators").setOnMenuItemClickListener(item -> {
                CreatorMergeSheet.showMembers(this, group.members);
                return true;
            });
            menu.getMenu().add("Change primary").setOnMenuItemClickListener(item -> {
                String name = group.members.keySet().iterator().next();
                String avatar = name;
                for (ManualCreatorMergeStore.Group relation : ManualCreatorMergeStore.load(this))
                    if (relation.keys.equals(group.relationshipKeys)) {
                        name = relation.nameKey; avatar = relation.avatarKey; break;
                    }
                CreatorMergeSheet.show(this, "Change primary", group.members, name, avatar,
                        "Save", (chosenName, chosenAvatar) -> {
                            if (ManualCreatorMergeStore.changePrimary(this, group.relationshipKeys,
                                    chosenName, chosenAvatar)) render();
                        });
                return true;
            });
            menu.getMenu().add("Unmerge").setOnMenuItemClickListener(item -> {
                if (ManualCreatorMergeStore.unmerge(this, group.relationshipKeys)) render();
                return true;
            });
        }
        menu.getMenu().add("Change avatar").setOnMenuItemClickListener(item -> {
            pickAvatar(group);
            return true;
        });
        if (CreatorAvatarOverrideStore.has(this, group.relationshipKeys)) {
            menu.getMenu().add("Use default avatar").setOnMenuItemClickListener(item -> {
                if (CreatorAvatarOverrideStore.clear(this, group.relationshipKeys)) render();
                return true;
            });
        }
        menu.getMenu().add("Remove from favorites").setOnMenuItemClickListener(item -> {
            removeGroup(group); return true;
        });
        showTrackedMenu(menu);
    }

    private void pickAvatar(CreatorCatalog.FavoriteGroup group) {
        if (group == null || group.item == null || group.relationshipKeys.isEmpty()) return;
        BrowseUi.hideKeyboard(this, input);
        pendingAvatarKeys = new ArrayList<>(group.relationshipKeys);
        CreatorGallerySpec spec = CreatorGallerySpec.from(group);
        String sessionId = CreatorGalleryPreloader.sessionId(this, spec.sessionKey);
        if (sessionId.isEmpty() && spec.grouped) {
            sessionId = CreatorGalleryPreloader.composeInMemoryMergedSession(this, spec);
        }
        Intent intent = NativeFeedBrowserActivity.createCreatorGallery(this, spec, sessionId)
                .putExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_AVATAR_PICKER, true);
        startActivityForResult(intent, REQUEST_PICK_AVATAR);
    }

    private void removeGroup(CreatorCatalog.FavoriteGroup group) {
        // Remove just the displayed primary and its reviewed aliases, never other manual members.
        LibrarySaveActions.toggleCreator(this, group.item, this::render);
    }

    static List<String> creatorAliases(CreatorCatalog.FavoriteGroup group) {
        ArrayList<String> aliases = new ArrayList<>();
        if (group == null) return aliases;
        aliases.addAll(group.relationshipKeys);
        if (group.item != null) {
            aliases.add(group.item.title);
            aliases.add(group.item.searchQuery);
        }
        for (Map.Entry<String, NativeContentItem> member : group.members.entrySet()) {
            aliases.add(member.getKey());
            NativeContentItem item = member.getValue();
            if (item != null) {
                aliases.add(item.title);
                aliases.add(item.searchQuery);
            }
        }
        return aliases;
    }

    /** Fixed portrait geometry: decoded artwork never changes the row height. */
    static final class CreatorArtworkFrame extends FrameLayout {
        CreatorArtworkFrame(android.content.Context context) { super(context); }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = View.MeasureSpec.getSize(widthSpec);
            if (width > 0 && View.MeasureSpec.getMode(widthSpec) != View.MeasureSpec.UNSPECIFIED)
                super.onMeasure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(Math.round(width * 4f / 3f), View.MeasureSpec.EXACTLY));
            else super.onMeasure(widthSpec, heightSpec);
        }
    }

    private final class CreatorGridAdapter
            extends RecyclerView.Adapter<CreatorGridAdapter.Holder> {
        private final List<Card> cards = new ArrayList<>();
        private final Map<Integer, CustomTarget<Drawable>> prefetchTargets = new HashMap<>();
        private final int avatarSide = dp(128);
        private final Map<GlideUrl, Long> unavailableArtwork = new LinkedHashMap<GlideUrl, Long>(32, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<GlideUrl, Long> entry) {
                return size() > 128;
            }
        };

        final class Card {
            final CreatorCatalog.FavoriteGroup group;
            final List<String> aliases;
            final CreatorAvatarOverrideStore.Override avatarOverride;
            final GlideUrl avatarUrl;
            final List<GlideUrl> officialArtwork;
            final CreatorGallerySpec gallery;
            final Set<String> sessionKeys;
            final int decodeSide;
            int unread;

            Card(CreatorCatalog.FavoriteGroup group,
                    List<CreatorAvatarOverrideStore.Override> overrides, Map<String, Integer> counts) {
                this.group = group;
                aliases = creatorAliases(group);
                avatarOverride = group.customAvatar
                        ? CreatorAvatarOverrideStore.find(overrides, group.relationshipKeys) : null;
                // Retain the full aspect ratio for focus/zoom. Decode only the pixels the crop needs.
                decodeSide = Math.round(avatarSide * (avatarOverride == null ? 1f : avatarOverride.zoom));
                officialArtwork = CreatorAvatarFallback.favoriteOfficialArtwork(group);
                avatarUrl = avatarOverride != null
                        ? CreatorAvatarFallback.model(avatarOverride.imageUrl, avatarOverride.referer)
                        : officialArtwork.isEmpty() ? null : officialArtwork.get(0);
                gallery = CreatorGallerySpec.from(group);
                sessionKeys = CreatorAvatarFallback.favoriteSessionKeys(gallery);
                unread = UpdateInboxStore.unreadCreatorContentCount(counts, aliases);
            }
        }

        void replace(List<CreatorCatalog.FavoriteGroup> next) {
            clearPrefetch();
            cards.clear();
            List<CreatorAvatarOverrideStore.Override> overrides =
                    CreatorAvatarOverrideStore.load(CreatorsActivity.this);
            Map<String, Integer> counts = UpdateInboxStore.unreadCreatorContentCounts(CreatorsActivity.this);
            for (CreatorCatalog.FavoriteGroup group : next) cards.add(new Card(group, overrides, counts));
            badgesDirty = false;
            notifyDataSetChanged();
            scheduleAvatarPrefetch();
        }

        void refreshArtwork(){
            Map<String,CreatorCatalog.FavoriteGroup> fresh=new HashMap<>();
            for(CreatorCatalog.FavoriteGroup group:CreatorCatalog.favoriteGroups(CreatorsActivity.this))fresh.put(selectionKey(group),group);
            List<CreatorAvatarOverrideStore.Override> overrides=CreatorAvatarOverrideStore.load(CreatorsActivity.this);
            Map<String,Integer> counts=UpdateInboxStore.unreadCreatorContentCounts(CreatorsActivity.this);
            for(int i=0;i<cards.size();i++){
                Card old=cards.get(i);CreatorCatalog.FavoriteGroup group=fresh.get(selectionKey(old.group));
                if(group==null||old.group.item.imageUrl.equals(group.item.imageUrl))continue;
                CustomTarget<Drawable> target=prefetchTargets.remove(i);if(target!=null)Glide.with(CreatorsActivity.this).clear(target);
                cards.set(i,new Card(group,overrides,counts));notifyItemChanged(i);
            }
            scheduleAvatarPrefetch();
        }
        // A search or list refresh can invalidate a holder before the next layout.
        // Never act on a stale bound profile while the filtered grid is rebinding.
        CreatorCatalog.FavoriteGroup actionableGroup(Holder holder){
            int position=holder.getBindingAdapterPosition();
            if(position==RecyclerView.NO_POSITION||position>=cards.size()||holder.bound==null)return null;
            CreatorCatalog.FavoriteGroup current=cards.get(position).group;
            return selectionKey(current).equals(selectionKey(holder.bound))?current:null;
        }
        void refreshSelection(String key){
            for(int i=0;i<cards.size();i++)if(selectionKey(cards.get(i).group).equals(key))notifyItemChanged(i,"selection");
        }
        void bindSelection(Holder holder,Card card){
            boolean selected=mergeMode&&selectedGroups.contains(selectionKey(card.group));
            holder.artworkFrame.setForeground(selected ? holder.selectionOutline : null);
            holder.selection.setVisibility(mergeMode?View.VISIBLE:View.GONE);
            holder.selection.setText(selected?"✓":"");
            holder.selection.setTextColor(AppearanceTheme.onAccent(CreatorsActivity.this));
            holder.selection.setBackground(BrowseUi.rounded(CreatorsActivity.this,selected?AppearanceTheme.accent(CreatorsActivity.this):AppearanceTheme.outline(CreatorsActivity.this),13));
            holder.more.setVisibility(mergeMode ? View.GONE : View.VISIBLE);
            if(mergeMode){
                holder.mergeBadge.setVisibility(View.GONE);
                holder.updateBadge.setVisibility(View.GONE);
                holder.itemView.setContentDescription((selected?"Deselect ":"Select ")+card.group.item.title);
            }
        }
        void bindName(Holder holder, NativeContentItem item) {
            boolean missing = CreatorProfileAvailability.confirmedMissing(CreatorsActivity.this, item.url);
            holder.name.setText(missing ? "404 · " + item.title : item.title);
        }

        void refreshBadges() {
            Map<String, Integer> counts = UpdateInboxStore.unreadCreatorContentCounts(CreatorsActivity.this);
            for (int i = 0; i < cards.size(); i++) {
                Card card = cards.get(i);
                int unread = UpdateInboxStore.unreadCreatorContentCount(counts, card.aliases);
                if (card.unread != unread) {
                    card.unread = unread;
                    notifyItemChanged(i, "badges");
                }
            }
        }

        private RequestBuilder<Drawable> avatarRequest(Card card) {
            return artworkRequest(card.avatarUrl, card.decodeSide);
        }

        private RequestBuilder<Drawable> artworkRequest(Object source, int size) {
            return Glide.with(CreatorsActivity.this).asDrawable().load(source)
                    .override(size, size)
                    .downsample(AVATAR_DOWNSAMPLE)
                    .dontTransform()
                    .dontAnimate();
        }

        private boolean artworkNetworkAvailable() {
            android.net.ConnectivityManager manager = getSystemService(android.net.ConnectivityManager.class);
            return manager != null && manager.getActiveNetwork() != null;
        }

        private void bindArtwork(Holder holder, Card card) {
            cancelArtwork(holder);
            SharedArtworkReveal.finishNow(holder.avatar);
            Glide.with(holder.avatar).clear(holder.avatar);
            holder.avatar.clearAvatarCrop();
            if (holder.itemView.isAttachedToWindow()) startArtwork(holder, card);
        }

        private void startArtwork(Holder holder, Card card) {
            if (stopped) return;
            Object binding = new Object();
            holder.artworkBinding = binding;

            // Chain misses without displaying the default icon while another tier can still load.
            RequestBuilder<Drawable> request = artworkRequest(null, avatarSide)
                    .listener(artworkListener(() -> holder.avatar.post(() -> {
                        if (holder.artworkBinding != binding || stopped) return;
                        holder.needsGalleryArtwork = true;
                        if (holder.itemView.isAttachedToWindow()) loadGalleryArtwork(holder, card);
                    }), null));
            boolean online = artworkNetworkAvailable();
            List<GlideUrl> official = card.officialArtwork;
            if (online) {
                for (int i = official.size() - 1; i >= 0; i--) {
                    GlideUrl source = official.get(i);
                    if (card.avatarOverride != null && source.toStringUrl().equals(card.avatarOverride.imageUrl)) continue;
                    if (unavailableArtwork.getOrDefault(source, 0L) > SystemClock.elapsedRealtime()) continue;
                    request = artworkRequest(source, avatarSide)
                            .listener(artworkListener(() ->
                                    unavailableArtwork.put(source, SystemClock.elapsedRealtime() + 30_000L), null))
                            .error(request);
                }
            }
            // Keep a successfully recovered cover local across visits. Cached official
            // artwork and custom overrides still take priority over a recovered cover.
            request = artworkRequest(CreatorAvatarFallback.favoriteCoverFile(getApplicationContext(), card.sessionKeys),
                    avatarSide).error(request);
            // A merge's preferred image stays first within each tier. All local candidates
            // run before an official image request can reach the network.
            for (int i = official.size() - 1; i >= 0; i--) {
                request = artworkRequest(official.get(i), avatarSide)
                        .onlyRetrieveFromCache(true)
                        .error(request);
            }
            if (card.avatarOverride != null) {
                CreatorAvatarOverrideStore.Override crop = card.avatarOverride;
                holder.avatar.setAvatarCrop(crop.focusX, crop.focusY, crop.zoom);
                request = avatarRequest(card).onlyRetrieveFromCache(!online)
                        .listener(artworkListener(holder.avatar::clearAvatarCrop, null))
                        .error(request);
            }
            request.priority(Priority.HIGH)
                    .transition(SharedArtworkReveal.artwork("favorite-creators", card.group.item.url, false))
                    .placeholder(holder.placeholder)
                    .into(holder.avatar);
        }

        private RequestListener<Drawable> artworkListener(Runnable failed, Runnable loaded) {
            return new RequestListener<Drawable>() {
                @Override public boolean onLoadFailed(GlideException error, Object model,
                        Target<Drawable> target, boolean first) {
                    if (failed != null) failed.run();
                    return false;
                }

                @Override public boolean onResourceReady(Drawable drawable, Object model,
                        Target<Drawable> target, DataSource source, boolean first) {
                    if (loaded != null) loaded.run();
                    return false;
                }
            };
        }

        private void refreshCacheArtwork(Set<String> changed, boolean allChanged) {
            for (int i = 0; i < recycler.getChildCount(); i++) {
                Holder holder = (Holder) recycler.getChildViewHolder(recycler.getChildAt(i));
                int position = holder.getBindingAdapterPosition();
                if (position == RecyclerView.NO_POSITION || position >= cards.size()
                        || !holder.needsGalleryArtwork) continue;
                Card card = cards.get(position);
                if (holder.bound == card.group && (allChanged
                        || !java.util.Collections.disjoint(card.sessionKeys, changed))) {
                    holder.galleryRevision++;
                    loadGalleryArtwork(holder, card);
                }
            }
        }

        private void loadGalleryArtwork(Holder holder, Card card) {
            if (stopped || !holder.needsGalleryArtwork || holder.galleryLoading) return;
            Object binding = holder.artworkBinding;
            int revision = holder.galleryRevision;
            holder.galleryLoading = true;
            android.content.Context app = getApplicationContext();
            boolean online = artworkNetworkAvailable();
            holder.galleryLookup = GALLERY_ARTWORK_IO.submit(() -> {
                java.io.File cover = CreatorAvatarFallback.resolveFavoriteArtwork(app, card.sessionKeys, online, card.group);
                runOnUiThread(() -> {
                    if (stopped || holder.artworkBinding != binding) return;
                    holder.galleryLookup = null;
                    if (cover == null) {
                        holder.galleryLoading = false;
                        holder.avatar.setImageResource(R.drawable.ic_more_account);
                        if (holder.galleryRevision != revision) loadGalleryArtwork(holder, card);
                        return;
                    }
                    artworkRequest(cover, avatarSide)
                            .error(R.drawable.ic_more_account)
                            .listener(artworkListener(() -> holder.avatar.post(() -> {
                                if (holder.artworkBinding != binding || stopped) return;
                                holder.galleryLoading = false;
                                if (holder.galleryRevision != revision) loadGalleryArtwork(holder, card);
                            }), () -> {
                                if (holder.artworkBinding != binding) return;
                                holder.galleryLoading = false;
                                holder.needsGalleryArtwork = false;
                            }))
                            .into(holder.avatar);
                });
            });
        }

        private void cancelArtwork(Holder holder) {
            holder.artworkBinding = null;
            if (holder.galleryLookup != null) {
                holder.galleryLookup.cancel(true);
                GALLERY_ARTWORK_IO.remove((Runnable) holder.galleryLookup);
                holder.galleryLookup = null;
            }
            holder.galleryLoading = false;
            holder.needsGalleryArtwork = false;
        }

        void prefetchAvatars(int direction) {
            GridLayoutManager grid = (GridLayoutManager) recycler.getLayoutManager();
            if (grid == null) return;
            int first = grid.findFirstVisibleItemPosition();
            int last = grid.findLastVisibleItemPosition();
            int[] upcoming = avatarPrefetchPositions(first, last, cards.size(), grid.getSpanCount(), direction);
            java.util.Set<Integer> wanted = new java.util.HashSet<>();
            for (int position : upcoming) wanted.add(position);
            // Cancel requests that are now behind the user, including on direction reversals.
            for (int position : new ArrayList<>(prefetchTargets.keySet())) {
                if (!wanted.contains(position)) Glide.with(CreatorsActivity.this)
                        .clear(prefetchTargets.remove(position));
            }
            for (int position : upcoming) {
                Card card = cards.get(position);
                if (card.avatarUrl == null || prefetchTargets.containsKey(position)) continue;
                CustomTarget<Drawable> target = new CustomTarget<Drawable>(card.decodeSide, card.decodeSide) {
                    @Override public void onResourceReady(Drawable drawable, Transition<? super Drawable> transition) { }
                    @Override public void onLoadCleared(Drawable placeholder) { }
                };
                prefetchTargets.put(position, target);
                avatarRequest(card).onlyRetrieveFromCache(true).priority(Priority.LOW).into(target);
            }
        }

        void clearPrefetch() {
            for (CustomTarget<Drawable> target : prefetchTargets.values())
                Glide.with(CreatorsActivity.this).clear(target);
            prefetchTargets.clear();
        }

        @Override
        public int getItemCount() {
            return cards.size();
        }

        String letterAt(int position) {
            if (position < 0 || position >= cards.size() || cards.get(position).group.item == null) return "#";
            return creatorLetter(cards.get(position).group.item.title);
        }

        boolean startsLetter(int position) {
            return position >= 0 && position < cards.size()
                    && (position == 0 || !letterAt(position).equals(letterAt(position - 1)));
        }

        int positionForLetter(String letter) {
            for (int i = 0; i < cards.size(); i++) if (letterAt(i).equals(letter)) return i;
            return -1;
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            LinearLayout wrapper = new LinearLayout(CreatorsActivity.this);
            wrapper.setOrientation(LinearLayout.VERTICAL);
            wrapper.setGravity(Gravity.CENTER_HORIZONTAL);
            wrapper.setPadding(0, 0, 0, 0);
            RecyclerView.LayoutParams params =
                    new RecyclerView.LayoutParams(-1, -2);
            params.setMargins(dp(3), dp(3), dp(3), dp(4));
            wrapper.setLayoutParams(params);
            wrapper.setFocusable(true);
            wrapper.setClickable(true);
            ZeroChillMotion.installPressFeedback(wrapper);

            FrameLayout avatarFrame = new CreatorArtworkFrame(CreatorsActivity.this);
            avatarFrame.setBackground(LibraryDestinationChrome.panel(CreatorsActivity.this, 13, false));
            avatarFrame.setClipToOutline(true);
            wrapper.addView(avatarFrame, new LinearLayout.LayoutParams(-1, -2));

            CreatorAvatarImageView avatar = new CreatorAvatarImageView(CreatorsActivity.this);
            avatar.setBackgroundColor(Color.rgb(19, 23, 27));
            avatar.setClipToOutline(true);
            avatarFrame.addView(avatar, new FrameLayout.LayoutParams(-1, -1));

            TextView updateBadge = BrowseUi.text(CreatorsActivity.this, "", 11,
                    AppearanceTheme.onAccent(CreatorsActivity.this));
            updateBadge.setTypeface(null, Typeface.BOLD);
            updateBadge.setGravity(Gravity.CENTER);
            updateBadge.setMinWidth(dp(22));
            updateBadge.setPadding(dp(5), 0, dp(5), 0);
            updateBadge.setBackground(BrowseUi.rounded(
                    CreatorsActivity.this, AppearanceTheme.accent(CreatorsActivity.this), 5));
            updateBadge.setVisibility(View.GONE);
            TextView mergeBadge = CreatorMergeUi.badge(CreatorsActivity.this);
            mergeBadge.setBackground(BrowseUi.rounded(CreatorsActivity.this, 0xD91B2025, 5));
            LinearLayout badges = new LinearLayout(CreatorsActivity.this);
            badges.setOrientation(LinearLayout.VERTICAL);
            badges.setGravity(Gravity.END);
            badges.addView(updateBadge, new LinearLayout.LayoutParams(-2, dp(22)));
            LinearLayout.LayoutParams mergeParams = new LinearLayout.LayoutParams(-2, dp(22));
            mergeParams.topMargin = dp(3);
            badges.addView(mergeBadge, mergeParams);
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            badgeParams.setMargins(0, dp(3), dp(4), 0);
            avatarFrame.addView(badges, badgeParams);

            TextView more = BrowseUi.text(CreatorsActivity.this, "⋮", 20, Color.WHITE);
            more.setGravity(Gravity.CENTER);
            more.setFocusable(true);

            TextView name = BrowseUi.text(CreatorsActivity.this, "", 13, Color.WHITE);
            name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            name.setTypeface(null, Typeface.BOLD);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout captionRow = new LinearLayout(CreatorsActivity.this);
            captionRow.setGravity(Gravity.CENTER_VERTICAL);
            captionRow.setPaddingRelative(dp(9), dp(14), 0, dp(2));
            captionRow.setBackground(new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.TRANSPARENT, 0x9903060c, 0xf003060c}));
            name.setPadding(0, dp(6), 0, dp(6));
            captionRow.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            captionRow.addView(more, new LinearLayout.LayoutParams(dp(36), dp(48)));
            avatarFrame.addView(captionRow, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

            SmartCacheIndicator indicator = new SmartCacheIndicator(CreatorsActivity.this,true);
            indicator.setCompactRing();
            // Completed cache status is a small unframed bolt, not a permanent badge.
            FrameLayout.LayoutParams cacheParams = new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP | Gravity.START);
            cacheParams.setMargins(dp(4), dp(4), dp(4), 0);
            avatarFrame.addView(indicator, cacheParams);
            TextView selection=BrowseUi.text(CreatorsActivity.this,"",15,AppearanceTheme.onAccent(CreatorsActivity.this));
            selection.setGravity(Gravity.CENTER);selection.setTypeface(null,Typeface.BOLD);selection.setVisibility(View.GONE);
            selection.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            avatarFrame.addView(selection,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.TOP|Gravity.END));
            Holder holder = new Holder(wrapper, avatar, name, updateBadge, mergeBadge, more);
            holder.artworkFrame = avatarFrame;
            holder.selection = selection;
            holder.cacheIndicator = indicator;
            return holder;
        }

        @Override
        public void onBindViewHolder(Holder holder, int position) {
            Card card = cards.get(position);
            CreatorCatalog.FavoriteGroup group = card.group;
            NativeContentItem item = group.item;
            holder.bound = group;
            holder.cacheIndicator.bind(card.gallery.sessionKey);
            bindName(holder, item);
            CreatorMergeUi.bind(
                    holder.mergeBadge,
                    group,
                    () -> CreatorMergeUi.showMembers(CreatorsActivity.this, group)
            );
            bindBadges(holder, card);

            bindSelection(holder,card);
            holder.itemView.setOnClickListener(v -> {
                CreatorCatalog.FavoriteGroup current=actionableGroup(holder);
                if(current==null)return;
                if(mergeMode)toggleSelection(current);else openCreator(current,holder.avatar);
            });
            holder.more.setContentDescription("Creator options for " + item.title);
            holder.more.setOnClickListener(v -> {
                CreatorCatalog.FavoriteGroup current=actionableGroup(holder);
                if(current!=null)showMenu(v,current);
            });
            holder.itemView.setOnLongClickListener(v -> {
                CreatorCatalog.FavoriteGroup current=actionableGroup(holder);
                if(current==null)return true;
                if(mergeMode){toggleSelection(current);return true;}
                showMenu(v,current);
                return true;
            });

            bindArtwork(holder, card);
        }

        @Override public void onViewAttachedToWindow(Holder holder) {
            super.onViewAttachedToWindow(holder);
            int position = holder.getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION && position < cards.size()) {
                Card card = cards.get(position);
                if (holder.bound != card.group) return;
                if (holder.artworkBinding == null) startArtwork(holder, card);
                else loadGalleryArtwork(holder, card);
            }
        }

        @Override public void onViewDetachedFromWindow(Holder holder) {
            // Do not spend network or decode work on a missing cover that left the viewport.
            if (holder.galleryLookup != null) cancelArtwork(holder);
            super.onViewDetachedFromWindow(holder);
        }

        private void bindBadges(Holder holder, Card card) {
            NativeContentItem item = card.group.item;
            int unread = card.unread;
            if (unread > 0) {
                holder.updateBadge.setText(unread > 9 ? "9+" : String.valueOf(unread));
                holder.updateBadge.setContentDescription(
                        unread + (unread == 1 ? " new item from " : " new items from ") + item.title
                );
                holder.updateBadge.setVisibility(View.VISIBLE);
            } else {
                holder.updateBadge.setText("");
                holder.updateBadge.setContentDescription(null);
                holder.updateBadge.setVisibility(View.GONE);
            }
            holder.itemView.setContentDescription(
                    unread > 0
                            ? "Open " + item.title + ". " + unread
                            + (unread == 1 ? " new item." : " new items.")
                            : "Open " + item.title
            );

        }

        @Override
        public void onBindViewHolder(Holder holder, int position, List<Object> payloads) {
            if (payloads.contains("availability")) bindName(holder, cards.get(position).group.item);
            if (!payloads.isEmpty()){bindBadges(holder,cards.get(position));bindSelection(holder,cards.get(position));}
            else onBindViewHolder(holder, position);
        }

        @Override
        public void onViewRecycled(Holder holder) {
            dismissMenu();
            holder.bound = null;
            holder.cacheIndicator.bind("");
            cancelArtwork(holder);
            SharedArtworkReveal.finishNow(holder.avatar);
            Glide.with(holder.avatar).clear(holder.avatar);
            super.onViewRecycled(holder);
        }

        final class Holder extends RecyclerView.ViewHolder {
            final CreatorAvatarImageView avatar;
            final TextView name;
            final TextView updateBadge;
            final TextView mergeBadge;
            final TextView more;
            final ColorDrawable placeholder = new ColorDrawable(Color.rgb(19, 23, 27));
            CreatorCatalog.FavoriteGroup bound;
            SmartCacheIndicator cacheIndicator;
            Object artworkBinding;
            Future<?> galleryLookup;
            int galleryRevision;
            boolean galleryLoading;
            boolean needsGalleryArtwork;
            FrameLayout artworkFrame;
            final android.graphics.drawable.GradientDrawable selectionOutline =
                    new android.graphics.drawable.GradientDrawable();
            TextView selection;

            Holder(
                    View itemView,
                    CreatorAvatarImageView avatar,
                    TextView name,
                    TextView updateBadge,
                    TextView mergeBadge,
                    TextView more
            ) {
                super(itemView);
                this.avatar = avatar;
                this.name = name;
                this.updateBadge = updateBadge;
                this.mergeBadge = mergeBadge;
                selectionOutline.setColor(Color.TRANSPARENT);
                selectionOutline.setStroke(dp(2), AppearanceTheme.accent(CreatorsActivity.this));
                this.more = more;
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK_AVATAR) return;
        ArrayList<String> keys = pendingAvatarKeys;
        pendingAvatarKeys = null;
        if (resultCode != RESULT_OK || data == null || keys == null || keys.isEmpty()) return;
        String imageUrl = data.getStringExtra(NativeFeedBrowserActivity.EXTRA_PICKED_AVATAR_URL);
        String referer = data.getStringExtra(NativeFeedBrowserActivity.EXTRA_PICKED_AVATAR_REFERER);
        float focusX = data.getFloatExtra(
                NativeFeedBrowserActivity.EXTRA_PICKED_AVATAR_FOCUS_X,
                CreatorAvatarOverrideStore.DEFAULT_FOCUS
        );
        float focusY = data.getFloatExtra(
                NativeFeedBrowserActivity.EXTRA_PICKED_AVATAR_FOCUS_Y,
                CreatorAvatarOverrideStore.DEFAULT_FOCUS
        );
        float zoom = data.getFloatExtra(
                NativeFeedBrowserActivity.EXTRA_PICKED_AVATAR_ZOOM,
                CreatorAvatarOverrideStore.DEFAULT_ZOOM
        );
        if (CreatorAvatarOverrideStore.save(
                this,
                new java.util.LinkedHashSet<>(keys),
                imageUrl,
                referer,
                focusX,
                focusY,
                zoom
        )) {
            render();
            ZeroChillToast.makeText(this, "Avatar updated.", ZeroChillToast.LENGTH_SHORT)
                    .show();
        }
    }

    private final CreatorProfileAvailability.Watch availabilityWatch =
            new CreatorProfileAvailability.Watch(() -> {
                if (adapter != null) adapter.notifyItemRangeChanged(0, adapter.getItemCount(), "availability");
            });

    @Override protected void onResume() {
        availabilityWatch.start(this);
        super.onResume();
        stopped = false;
        UpdateInboxStore.registerChangeListener(this, inboxListener);
        GalleryIndexWorker.preferences(this).registerOnSharedPreferenceChangeListener(cacheArtworkListener);
        render();
    }
    @Override protected void onStop() {
        stopped = true;
        availabilityWatch.stop();
        dismissMenu();
        cancelArtwork();
        endIndexDrag(false);
        UpdateInboxStore.unregisterChangeListener(this, inboxListener);
        GalleryIndexWorker.preferences(this).unregisterOnSharedPreferenceChangeListener(cacheArtworkListener);
        recycler.removeCallbacks(cacheArtworkRefresh);
        cacheArtworkRefreshPosted = false;
        allCacheSessionsChanged = false;
        changedCacheSessions.clear();
        recycler.removeCallbacks(avatarPrefetch);
        recycler.removeCallbacks(badgeRefresh);
        prefetchPosted = false;
        adapter.clearPrefetch();
        for (int i = 0; i < recycler.getChildCount(); i++) {
            CreatorGridAdapter.Holder holder = (CreatorGridAdapter.Holder) recycler.getChildViewHolder(recycler.getChildAt(i));
            if (holder.galleryLookup != null) adapter.cancelArtwork(holder);
        }
        super.onStop();
    }

    /** Two rows ahead of the viewport, never the entire favorite catalog. */
    static int[] avatarPrefetchPositions(int first, int last, int count, int spans, int direction) {
        if (first < 0 || last < first || count <= 0 || spans <= 0) return new int[0];
        int start = direction >= 0 ? last + 1 : first - 1;
        int step = direction >= 0 ? 1 : -1;
        ArrayList<Integer> positions = new ArrayList<>();
        for (int position = start; position >= 0 && position < count && positions.size() < spans * 2;
                position += step) positions.add(position);
        int[] result = new int[positions.size()];
        for (int i = 0; i < result.length; i++) result[i] = positions.get(i);
        return result;
    }

    static final DownsampleStrategy AVATAR_DOWNSAMPLE = new DownsampleStrategy() {
        @Override public float getScaleFactor(int sourceWidth, int sourceHeight, int width, int height) {
            float cover = DownsampleStrategy.CENTER_OUTSIDE
                    .getScaleFactor(sourceWidth, sourceHeight, width, height);
            // Keep the original proportions, with a decode ceiling for extreme panoramas.
            float longEdgeLimit = 3f * Math.max(width, height) / Math.max(sourceWidth, sourceHeight);
            return Math.min(1f, Math.min(cover, longEdgeLimit));
        }
        @Override public SampleSizeRounding getSampleSizeRounding(
                int sourceWidth, int sourceHeight, int width, int height) {
            return SampleSizeRounding.QUALITY;
        }
    };
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("query", input.getText().toString());
        state.putBoolean("updates_only", updatesOnly);
        state.putBoolean("merge_mode", mergeMode);
        state.putStringArrayList("merge_selection",new ArrayList<>(selectedGroups));
        inlineSearch.save(state);
        state.putParcelable("scroll", recycler.getLayoutManager().onSaveInstanceState());
        if (pendingAvatarKeys != null) {
            state.putStringArrayList("pending_avatar_keys", pendingAvatarKeys);
        }
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() {
        dismissMenu();
        cancelArtwork();
        super.onDestroy();
    }

    private int dp(int value) { return BrowseUi.dp(this, value); }
}
