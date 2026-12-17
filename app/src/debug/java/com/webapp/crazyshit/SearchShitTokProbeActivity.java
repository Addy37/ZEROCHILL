package com.webapp.crazyshit;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import java.lang.reflect.Field;
import java.util.*;

/** Real feed/player/texture and Search, with the existing local video and no source requests. */
@androidx.media3.common.util.UnstableApi
@android.annotation.SuppressLint("SetTextI18n")
public final class SearchShitTokProbeActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ChaosFeedView feed;
    private SearchPanel search;
    private SearchGlassOwner glassOwner;
    private FrameLayout root;
    private FrostedNavigationLayout shell;
    private PlayerView surface;
    private ExoPlayer player;
    private boolean manualPause;
    private boolean swipeProbe, trackingDrag;
    private long down = -1;
    private String priorMode;
    private ShitTokFrameDiagnostics windowMetrics;
    private boolean pruneProbe, pruned;
    private ExoPlayer retainedPrunePlayer;
    private long beforePrunePosition;
    private Bitmap motionFrame;
    private long openedAt;
    private long pausedAt;
    private long deadline;
    private final String url = "https://example.invalid/search-video";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        glassOwner = new SearchGlassOwner(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", true).apply();
        getSharedPreferences("chaos_feed", 0).edit().putBoolean("muted", false).apply();
        swipeProbe = getIntent().getBooleanExtra("overdrive", false);
        if (swipeProbe) {
            priorMode = ChaosPreloadPolicy.getMode(this);
            ChaosPreloadPolicy.setMode(this, getIntent().getStringExtra("preload"));
        }
        pruneProbe = !swipeProbe && getIntent().getBooleanExtra("prune_regression", false);
        if (pruneProbe) {
            ContentPreference.set(this, ContentPreference.ALL);
            ShitTokSourceMode.set(this, ShitTokSourceMode.ALL);
        }
        manualPause = getIntent().getBooleanExtra("manual_pause", false);
        root = new FrameLayout(this);
        shell = new FrostedNavigationLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this); title.setText("ShitTok Search video check");
        title.setTextColor(Color.WHITE); title.setGravity(Gravity.CENTER);
        GlassHeaderView header = new GlassHeaderView(this, title);
        shell.addView(header, new LinearLayout.LayoutParams(-1, BrowseUi.dp(this, 56)));
        shell.setFrostedHeaderView(header);
        feed = new ChaosFeedView(this, item -> {}, false);
        shell.addView(feed, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        try {
            ArrayList<NativeContentItem> items = field(feed, "items");
            if (pruneProbe) for (int i = 0; i < 10; i++)
                items.add(new NativeContentItem(NativeContentItem.KIND_MEDIA, "History " + i,
                        "https://example.invalid/prune-history-" + i, "", "", "Kaotic", ""));
            items.add(new NativeContentItem(NativeContentItem.KIND_MEDIA, "Local video", url, "", "",
                    swipeProbe ? "Kaotic" : "", ""));
            Map<String, CrazyShitRepository.StreamInfo> cache = field(feed, "streamCache");
            String mediaUrl = "https://example.invalid/local-search-probe.mp4";
            seedVideoCache(this, mediaUrl);
            cache.put(url, new CrazyShitRepository.StreamInfo(mediaUrl, url, "Local video"));
            if (pruneProbe) for (NativeContentItem history : items)
                cache.put(history.url, new CrazyShitRepository.StreamInfo(mediaUrl, history.url, history.title));
            ViewPager2 pager = field(feed, "pager"); pager.getAdapter().notifyItemRangeInserted(0, items.size());
            if (swipeProbe) {
                for (int i = 1; i <= 16; i++) {
                    String page = url + "/" + i;
                    String media = "https://example.invalid/overdrive-" + i + ".mp4";
                    seedVideoCache(this, media);
                    // Same synthetic provider marker as ShitTokContinuityTest. Unknown hosts fail Chaos admission.
                    NativeContentItem clip = new NativeContentItem(NativeContentItem.KIND_MEDIA,
                            "Local " + i, page, "", "", "Kaotic", "");
                    check(ChaosMix.allows(this, clip), "fixture excluded by Your Mix");
                    items.add(clip);
                    cache.put(page, new CrazyShitRepository.StreamInfo(media, page, "Local " + i));
                }
                pager.getAdapter().notifyItemRangeInserted(1, 16);
                windowMetrics = field(feed, "frameDiagnostics");
                observeDrag(pager);
            }
            feed.setActive(true);
            deadline = SystemClock.uptimeMillis() + 15000;
            if (pruneProbe) pager.post(() -> pager.setCurrentItem(10, false));
            handler.postDelayed(this::awaitVideo, 100);
        } catch (Exception e) { fail(e); }
    }
    private void awaitVideo() {
        try {
            ViewPager2 pager = field(feed, "pager");
            RecyclerView.ViewHolder holder = ((RecyclerView) pager.getChildAt(0)).findViewHolderForAdapterPosition(pager.getCurrentItem());
            if (holder != null) surface = field(holder, "playerView");
            player = surface == null ? null : (ExoPlayer) surface.getPlayer();
            if (player == null || player.getCurrentPosition() < 150 || !hasVideo()) {
                check(SystemClock.uptimeMillis() < deadline, "video never rendered");
                handler.postDelayed(this::awaitVideo, 100); return;
            }
            if (swipeProbe) {
                handler.postDelayed(() -> {
                    windowMetrics.resetWindow();
                    android.util.Log.i("ZeroChillSwipe", "READY mode=" + ChaosPreloadPolicy.getMode(this));
                }, 1000);
                return;
            }
            if (pruneProbe) {
                ShitTokPlaybackOwner owner = field(feed, "playbackOwner");
                if (!pruned) {
                    retainedPrunePlayer = player;
                    beforePrunePosition = player.getCurrentPosition();
                    int token = owner.token(url);
                    pager.getAdapter().registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
                        private boolean delivered;
                        @Override public void onItemRangeRemoved(int first, int count) {
                            if (delivered) return;
                            delivered = true;
                            try {
                                Object callbacks = field(pager, "mExternalPageChangeCallbacks");
                                java.lang.reflect.Method callback = callbacks.getClass().getDeclaredMethod("onPageSelected", int.class);
                                callback.setAccessible(true); callback.invoke(callbacks, 10);
                            } catch (Exception e) { throw new IllegalStateException(e); }
                        }
                    });
                    ShitTokSourceMode.set(this, ShitTokSourceMode.ONLY_FAP);
                    java.lang.reflect.Method apply = ChaosFeedView.class.getDeclaredMethod("applyContentPreference");
                    apply.setAccessible(true); apply.invoke(feed);
                    check(((ArrayList<?>) field(feed, "items")).size() == 1, "history was not pruned");
                    check((int) field(feed, "selectedPosition") == 0 && pager.getCurrentItem() == 0,
                            "pager/selection diverged after prune");
                    check(owner.token(url) == token && owner.player(url) == player, "prune replaced current lease");
                    pruned = true;
                    handler.postDelayed(this::awaitVideo, 250); return;
                }
                check(player == retainedPrunePlayer && player.getCurrentPosition() >= beforePrunePosition - 50,
                        "prune reset selected playback");
                feed.onSearchOpened(); feed.onSearchClosed();
                check(owner.player(url) == player && hasVideo(), "Search return lost pruned playback");
                android.util.Log.i("ZeroChillShitTokPrune", "PASS deep source prune, stale pager callback, retained player/position, Search return");
                return;
            }
            if (manualPause) ((ShitTokPlaybackOwner) field(feed, "playbackOwner")).setUserPaused(url, true);
            pausedAt = player.getCurrentPosition();
            feed.onSearchOpened();
            check(surface.getPlayer() == player, "Search detached selected surface");
            check(player.getVolume() == (manualPause ? 0f : 1f), "Search changed audio state");
            motionFrame = ((TextureView) surface.getVideoSurfaceView()).getBitmap(48, 80);
            openedAt = player.getCurrentPosition();
            RecentSearchStore.clear(this);
            for (String query : new String[]{"One", "Two", "Three"}) RecentSearchStore.remember(this, query);
            search = new SearchPanel(this, new android.content.Intent(), true, this::closeSearch);
            search.create(null); search.setEmptyBackdrop(shell.pageBackdropForOverlay());
            root.addView(search.view, new FrameLayout.LayoutParams(-1, -1));
            search.field().clearFocus();
            handler.postDelayed(() -> {
                try {
                    check(hasVideo(), "Search blacked out video");
                    ShitTokPlaybackOwner owner = field(feed, "playbackOwner");
                    check(surface.getPlayer() == player && owner.player(url) == player, "Search changed engine");
                    check(player.getVolume() == 0f, "Search leaked audio");
                    Bitmap current = ((TextureView) surface.getVideoSurfaceView()).getBitmap(48, 80);
                    long delta = player.getCurrentPosition() - openedAt;
                    if (manualPause) check(Math.abs(delta) < 50, "manual pause moved");
                    else {
                        check(delta > 200, "playback did not advance underneath Search");
                        check(!motionFrame.sameAs(current), "video texture did not move");
                    }
                    current.recycle(); motionFrame.recycle(); motionFrame = null;
                    android.util.Log.i("ZeroChillSearchVideo", "READY live selected video; delta=" + delta + "; manual=" + manualPause);
                } catch (Exception e) { fail(e); }
            }, 500);
        } catch (Exception e) { fail(e); }
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (swipeProbe && event.getActionMasked() == MotionEvent.ACTION_DOWN) down = event.getDownTime();
        return super.dispatchTouchEvent(event);
    }

    // First submitted frame following pager motion, not a claim about panel presentation.
    private void observeDrag(ViewPager2 pager) {
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageScrollStateChanged(int state) {
                trackingDrag = state == ViewPager2.SCROLL_STATE_DRAGGING;
            }
            @Override public void onPageScrolled(int position, float offset, int pixels) {
                if (!trackingDrag || pixels == 0 || down < 0 || Build.VERSION.SDK_INT < 29) return;
                long at = down;
                down = -1;
                pager.getViewTreeObserver().registerFrameCommitCallback(() ->
                        android.util.Log.i("ZeroChillSwipe", "motionCommitMs=" + (SystemClock.uptimeMillis() - at)));
            }
        });
    }

    static void seedVideoCache(android.content.Context context, String mediaUrl) throws Exception {
        byte[] bytes;
        try (java.io.InputStream input = context.getAssets().open("search-probe.mp4");
                java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1;) output.write(buffer, 0, count);
            bytes = output.toByteArray();
        }
        androidx.media3.datasource.cache.Cache cache = ShitTokMediaCache.get(context);
        androidx.media3.datasource.cache.CacheDataSource source = new androidx.media3.datasource.cache.CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(() -> new androidx.media3.datasource.ByteArrayDataSource(bytes))
                .createDataSource();
        new androidx.media3.datasource.cache.CacheWriter(source,
                new androidx.media3.datasource.DataSpec.Builder().setUri(mediaUrl).setKey(mediaUrl).setLength(bytes.length).build(),
                null, null).cache();
        androidx.media3.datasource.cache.ContentMetadataMutations metadata = new androidx.media3.datasource.cache.ContentMetadataMutations();
        androidx.media3.datasource.cache.ContentMetadataMutations.setContentLength(metadata, bytes.length);
        cache.applyContentMetadataMutations(mediaUrl, metadata);
    }
    private boolean hasVideo() {
        if (surface == null || !(surface.getVideoSurfaceView() instanceof TextureView)) return false;
        // Android 17's emulator can assert in texture/screenshot readback. Decoder output
        // counters prove the pruning probe still renders to its live TextureView without readback.
        if (pruneProbe || swipeProbe) {
            androidx.media3.exoplayer.DecoderCounters counters = player == null ? null : player.getVideoDecoderCounters();
            if (counters != null) counters.ensureUpdated();
            return ((TextureView) surface.getVideoSurfaceView()).isAvailable()
                    && counters != null && counters.renderedOutputBufferCount > 0;
        }
        Bitmap bitmap = ((TextureView) surface.getVideoSurfaceView()).getBitmap(24, 40);
        if (bitmap == null) return false;
        int lit = 0;
        for (int y=0; y<40; y++) for (int x=0; x<24; x++) {
            int c=bitmap.getPixel(x,y);
            if (Color.red(c)+Color.green(c)+Color.blue(c)>90) lit++;
        }
        bitmap.recycle();
        return lit > 100;
    }
    private void closeSearch() {
        if (search == null) return;
        root.removeView(search.view); search.close(); search = null;
        feed.onSearchClosed();
        deadline = SystemClock.uptimeMillis() + 15000;
        handler.postDelayed(this::awaitReturn, 100);
    }
    private void awaitReturn() {
        try {
            ExoPlayer resumed = (ExoPlayer) surface.getPlayer();
            if (resumed == null || resumed.getPlaybackState() != androidx.media3.common.Player.STATE_READY
                    || !hasVideo()) {
                check(SystemClock.uptimeMillis() < deadline, "video never returned after Search");
                handler.postDelayed(this::awaitReturn, 100); return;
            }
            check(resumed == player, "Search close recreated selected engine");
            check(resumed.getVolume() == (manualPause ? 0f : 1f), "Search close changed audio state");
            check(manualPause ? !resumed.getPlayWhenReady() : resumed.getPlayWhenReady(), "manual pause intent changed");
            if (manualPause) check(Math.abs(resumed.getCurrentPosition()-pausedAt)<50, "manual pause position changed");
            android.util.Log.i("ZeroChillSearchVideo", "PASS live video, foreground audio during Search, same-surface return; manual=" + manualPause);
        } catch (Exception e) { fail(e); }
    }
    @Override public void onBackPressed() { if (search != null) search.back(); else super.onBackPressed(); }
    @Override protected void onPause() {
        super.onPause();
        if (feed != null) {
            if (swipeProbe && windowMetrics != null) {
                try {
                    ShitTokPlaybackOwner owner = field(feed, "playbackOwner");
                    ViewPager2 pager = field(feed, "pager");
                    android.util.Log.i("ZeroChillSwipe", "window " + windowMetrics.summary()
                            + " page=" + pager.getCurrentItem() + " bufferedMs=" + owner.selectedBufferedMs()
                            + " state=" + owner.selectedPlaybackState()
                            + " created=" + (int) field(owner, "created")
                            + " rebufferEvents=" + (int) field(owner, "selectedRebuffers"));
                } catch (Exception e) { fail(e); }
            }
            feed.onHostPause();
            if (swipeProbe) ChaosPreloadPolicy.setMode(this, priorMode);
            try {
                check(surface == null || surface.getPlayer() == null, "background retained surface");
                check(((ShitTokPlaybackOwner) field(feed, "playbackOwner")).player(url) == null, "background retained player");
                android.util.Log.i("ZeroChillSearchVideo", "PASS background released playback");
            } catch (Exception e) { fail(e); }
        }
    }
    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (search != null) search.close();
        if (feed != null) feed.close();
        if (glassOwner != null) glassOwner.close();
        super.onDestroy();
    }
    @SuppressWarnings("unchecked") private <T> T field(Object value, String name) throws Exception {
        Field field = value.getClass().getDeclaredField(name); field.setAccessible(true); return (T) field.get(value);
    }
    private void check(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
    private void fail(Exception e) { android.util.Log.e("ZeroChillSearchVideo", "FAIL", e); }
}
