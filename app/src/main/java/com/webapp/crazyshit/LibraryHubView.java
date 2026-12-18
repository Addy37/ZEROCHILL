package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.ViewGroup;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.google.android.material.card.MaterialCardView;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Personal ZEROCHILL media hub.
 *
 * Existing stores remain the source of truth. Profile actions precede bounded creator/like
 * previews and a compact grid opening the existing collection screens.
 */
final class LibraryHubView extends ScrollView {
    interface Listener {
        void onOpenWatchLater(NativeContentItem item);
        void onOpenHistory(PlaybackHistoryStore.Item item);
        void onOpenCreator(CreatorCatalog.FavoriteGroup group, View anchor);
    }

    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";

    private final Activity activity;
    private final Listener listener;
    private final LinearLayout content;
    private LibraryProfileHeader socialHub;
    private LibraryCollectionView collection;
    private CustomCollectionsView customCollections;
    private LibraryCacheRow galleryQueue;
    private LinearLayout resumeSection;
    private final Map<String, List<ImageView>> thumbnailTargets = new HashMap<>();
    private final Map<String, String> resolvedThumbnails = new HashMap<>();
    private final Map<String, Boolean> portraitThumbnails = new HashMap<>();
    private final java.util.Set<String> requestedThumbnails = new java.util.HashSet<>();
    private RenderedThumbnailResolver[] thumbnailResolvers = new RenderedThumbnailResolver[0];
    private final ShowsContinueFrameStore.Listener frameListener = this::onContinueFrameUpdated;
    private LinearLayout mediaContent;
    private final Map<String, SectionState> sectionStates = new HashMap<>();
    private final java.util.concurrent.ExecutorService refreshIo =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private final List<SharedPreferences> observedPreferences = new ArrayList<>();
    private final SharedPreferences.OnSharedPreferenceChangeListener invalidation = (prefs, key) ->
            activityOnInvalidation(prefs);
    private final SharedPreferences.OnSharedPreferenceChangeListener accentChange = (prefs, key) -> {
        if (AppearanceTheme.KEY_ACCENT.equals(key)) post(this::recolorSectionActions);
    };

    private void activityOnInvalidation(SharedPreferences changedPreferences) {
        activity.runOnUiThread(() -> {
            if (closed) return;
            revision++;
            // Retain cached media during ordinary refreshes, never across account ownership.
            if (changedPreferences == ZeroChillSessionStore.preferences(activity)
                    && displayed != null && !displayed.owner.equals(ZeroChillSessionStore.currentUserId(activity))) {
                clearPersonalContent();
                clearImages(mediaContent);
                mediaContent.removeAllViews();
                thumbnailTargets.clear();
                sectionStates.clear();
                displayed = null;
                addLoadingState();
            }
            if (active) scheduleRefresh();
        });
    }
    private PrimaryTabWorkQueue.Scheduler work = (key, task) -> post(task);
    private boolean active;
    private boolean loading;
    private boolean contentPrepared;
    private int revision;
    private Snapshot displayed;
    private Map<String, NativeContentItem> videoMetadata = java.util.Collections.emptyMap();
    private int resolverCursor;
    private volatile boolean closed;

    LibraryHubView(Activity activity, Listener listener) {
        this(activity, listener, false);
    }

    LibraryHubView(Activity activity, Listener listener, boolean deferContent) {
        super(activity);
        this.activity = activity;
        this.listener = listener;

        setFillViewport(true);
        setContentDescription("Library media hub");
        setVerticalScrollBarEnabled(false);
        setClipToPadding(false);
        setBackgroundColor(ZeroChillUi.background(activity));

        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(16), dp(16),
                ZeroChillUi.dimension(activity, R.dimen.zc_bottom_nav_height) + dp(32));
        addView(content, new ScrollView.LayoutParams(-1, -2));
        // Always provide a visible first frame, even while activation waits for the pager.
        prepareForDisplay();
        if (!deferContent) ensureContent();
    }

    void prepareForDisplay() {
        if (closed || socialHub != null) return;
        socialHub = new LibraryProfileHeader(activity, refreshIo);
        content.addView(socialHub, new LinearLayout.LayoutParams(-1, -2));

        collection = new LibraryCollectionView(activity,
                () -> openSavedVideos(FavoritesActivity.START_WATCH_LATER),
                () -> activity.startActivity(new Intent(activity, DownloadedActivity.class)),
                () -> openSavedVideos(FavoritesActivity.START_HISTORY), this::openMediaFavorites);
        content.addView(collection, new LinearLayout.LayoutParams(-1, -2));
        customCollections = new CustomCollectionsView(activity);
        content.addView(customCollections, new LinearLayout.LayoutParams(-1, -2));
        mediaContent = new LinearLayout(activity);
        mediaContent.setOrientation(LinearLayout.VERTICAL);
        content.addView(mediaContent, new LinearLayout.LayoutParams(-1, -2));
        galleryQueue = new LibraryCacheRow(activity);
        content.addView(galleryQueue, new LinearLayout.LayoutParams(-1, -2));
        addLoadingState();
    }

    private void clearPersonalContent() {
        socialHub.clearStats();
        collection.clear();
        customCollections.bind(java.util.Collections.emptyList());
        if (resumeSection != null) {
            clearImages(resumeSection);
            content.removeView(resumeSection);
            resumeSection = null;
        }
    }

    @Override protected void onScrollChanged(int l, int t, int oldL, int oldT) {
        super.onScrollChanged(l, t, oldL, oldT);
        if (socialHub != null) socialHub.setScrollOffset(t);
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
            CreatorGalleryTransition.clearTap(getContext());
        }
        CreatorGalleryTransition.recordTap(getContext(), event);
        return super.dispatchTouchEvent(event);
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        CreatorGalleryTransition.clearTap(getContext());
        return super.dispatchKeyEvent(event);
    }

    private void ensureContent() {
        if (closed || contentPrepared) return;
        contentPrepared = true;
        long started = android.os.SystemClock.elapsedRealtime();
        thumbnailResolvers = new RenderedThumbnailResolver[] {
                new RenderedThumbnailResolver(activity, this::onThumbnailResolved),
                new RenderedThumbnailResolver(activity, this::onThumbnailResolved)
        };
        for (RenderedThumbnailResolver resolver : thumbnailResolvers) resolver.setActive(active);
        ShowsContinueFrameStore.addListener(frameListener);
        for (String name : new String[] {"playback_history", "watch_later", "creator_favorites",
                "creator_catalog_v1", "creator_avatar_overrides_v1", "manual_creator_merges_v1",
                "native_video_downloads", "zerochill_account_secure_state", "popular_creator_feed_v3",
                "popular_creator_feed_v2", "onlyfap_trending_v4", "fapzone_creator_feed_v3_1",
                "fapzone_creator_feed_v3_2", "fapzone_creator_feed_v3_3", "fapzone_creator_feed_v1_1",
                "fapzone_creator_feed_v1_2", "fapzone_creator_feed_v1_3", UpdateInboxStore.PREFS,
                LibraryResume.PREFS, SocialContentContextStore.PREFS}) {
            SharedPreferences prefs = activity.getSharedPreferences(name, Activity.MODE_PRIVATE);
            observedPreferences.add(prefs);
            prefs.registerOnSharedPreferenceChangeListener(invalidation);
        }
        AppPerformance.startupCost("library_content", started);
    }

    void setWorkScheduler(PrimaryTabWorkQueue.Scheduler scheduler) { work = scheduler; }

    private void scheduleRefresh() { work.schedule("library-refresh", this::refresh); }

    void refresh() {
        if (closed || !active || loading) return;
        loading = true;
        final int requestedRevision = revision;
        final Snapshot previous = displayed;
        refreshIo.execute(() -> {
            final Snapshot snapshot;
            try { snapshot = new Snapshot(activity, observedPreferences, previous); }
            catch (RuntimeException error) {
                ZeroChillDiagnostics.failure(ZeroChillDiagnostics.Area.LIBRARY, SmartCacheDiagnostics.Provider.LOCAL,
                        SmartCacheDiagnostics.Stage.STORAGE, error);
                post(() -> {
                    loading = false;
                    if (!closed && displayed == null) {
                        View label = mediaContent.findViewWithTag("library-loading-label");
                        if (label instanceof TextView) {
                            ((TextView) label).setText("Couldn’t load Library. Tap to retry.");
                            label.setMinimumHeight(dp(48));
                            label.setOnClickListener(v -> scheduleRefresh());
                        }
                    }
                });
                return;
            }
            if (closed) return;
            post(() -> {
                loading = false;
                if (closed || !active) return;
                work.schedule("library-publish", () -> {
                if (closed || !active) return;
                if (requestedRevision != revision || !snapshot.owner.equals(ZeroChillSessionStore.currentUserId(activity))) {
                    if (active) scheduleRefresh();
                    return;
                }
                if (displayed != null && displayed.sameData(snapshot)) return;
                android.os.Trace.beginSection("ZeroChill.Library.publish");
                try { render(snapshot); } finally { android.os.Trace.endSection(); }
                displayed = snapshot;
                });
            });
        });
    }

    private void render(Snapshot snapshot) {
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.LIBRARY, ZeroChillDiagnostics.Event.LIBRARY_REFRESH, 1);
        if (customCollections != null) customCollections.bind(snapshot.customCollections);
        socialHub.setStats(snapshot.customCollections.size(), snapshot.favoriteCount, snapshot.creatorCount);
        collection.bind(snapshot.watchLater, snapshot.mediaFavorites, snapshot.history,
                snapshot.downloads, snapshot.watchLaterCount, snapshot.favoriteCount);
        videoMetadata = snapshot.videoMetadata;
        updateResume(snapshot);
        int scrollY = getScrollY();
        Map<String, int[]> railPositions = new HashMap<>();
        for (int i = 0; i < mediaContent.getChildCount(); i++) {
            View section = mediaContent.getChildAt(i);
            if (section instanceof ViewGroup && ((ViewGroup) section).getChildCount() > 1) {
                View rail = ((ViewGroup) section).getChildAt(((ViewGroup) section).getChildCount() - 1);
                railPositions.put(String.valueOf(section.getTag()), rail instanceof LibraryMediaRows
                        ? ((LibraryMediaRows) rail).scrollPositions() : new int[]{rail.getScrollX()});
            }
        }
        LinearLayout previous = mediaContent;
        mediaContent = new LinearLayout(activity);
        mediaContent.setOrientation(LinearLayout.VERTICAL);
        // Unchanged rails keep their existing views, image requests and horizontal position.
        List<PlaybackHistoryStore.Item> history = snapshot.history;
        List<Object> creatorState = new ArrayList<>(snapshot.inputs.subList(2, 6));
        creatorState.addAll(snapshot.inputs.subList(8, snapshot.inputs.size() - 2));
        retainSection("creators", creatorState, () -> {
            if (!snapshot.creators.isEmpty()) addCreatorSection(snapshot.creators, snapshot.avatars, snapshot.unread);
        });
        retainSection("media", java.util.Arrays.asList(snapshot.owner, snapshot.inputs.get(1),
                snapshot.inputs.get(snapshot.inputs.size() - 1), snapshot.metadataKey, snapshot.availableFiles),
                () -> addMediaPreview(snapshot));
        if (snapshot.likedVideos.isEmpty() && snapshot.creators.isEmpty() && snapshot.watchLater.isEmpty() && snapshot.mediaFavorites.isEmpty()
                && snapshot.downloads.isEmpty() && history.isEmpty()) retainSection("empty", true, this::addGlobalEmptyState);
        else sectionStates.remove("empty");
        int mediaIndex = content.indexOfChild(previous);
        content.removeView(previous);
        content.addView(mediaContent, mediaIndex, new LinearLayout.LayoutParams(-1, -2));
        clearImages(previous);
        for (List<ImageView> targets : thumbnailTargets.values()) {
            targets.removeIf(image -> !belongsToMediaContent(image));
        }
        thumbnailTargets.values().removeIf(List::isEmpty);
        resolvedThumbnails.keySet().retainAll(thumbnailTargets.keySet());
        requestedThumbnails.retainAll(thumbnailTargets.keySet());
        post(() -> {
            if (closed) return;
            scrollTo(0, Math.min(scrollY, Math.max(0, content.getHeight() + getPaddingTop() + getPaddingBottom() - getHeight())));
            for (int i = 0; i < mediaContent.getChildCount(); i++) {
                View section = mediaContent.getChildAt(i);
                int[] x = railPositions.get(String.valueOf(section.getTag()));
                if (x != null && section instanceof ViewGroup &&
                        ((ViewGroup) section).getChildCount() > 1) {
                    View rail = ((ViewGroup) section).getChildAt(((ViewGroup) section).getChildCount() - 1);
                    if (rail instanceof LibraryMediaRows) ((LibraryMediaRows) rail).restoreScroll(x);
                    else rail.scrollTo(x[0], 0);
                }
            }
        });
    }

    private void retainSection(String key, Object state, Runnable build) {
        SectionState previous = sectionStates.get(key);
        if (previous != null && previous.state.equals(state)) {
            if (previous.view != null) {
                ((ViewGroup) previous.view.getParent()).removeView(previous.view);
                mediaContent.addView(previous.view);
            }
            return;
        }
        int before = mediaContent.getChildCount();
        build.run();
        View view = mediaContent.getChildCount() > before ? mediaContent.getChildAt(before) : null;
        sectionStates.put(key, new SectionState(state, view));
    }



    private boolean belongsToMediaContent(View view) {
        android.view.ViewParent parent = view.getParent();
        while (parent != null) {
            if (parent == mediaContent || parent == resumeSection) return true;
            parent = parent.getParent();
        }
        return false;
    }

    private static final class SectionState {
        final Object state;
        final View view;
        SectionState(Object state, View view) { this.state = state; this.view = view; }
    }

    private void clearImages(View view) {
        if (view instanceof ImageView) {
            CreatorCoverArtwork.cancel((ImageView) view);
            Glide.with(view).clear(view);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) clearImages(group.getChildAt(i));
        }
    }

    private static final class Snapshot {
        final List<String> inputs = new ArrayList<>();
        final List<PlaybackHistoryStore.Item> history;
        final List<PlaybackHistoryStore.Item> resume;
        final int watchLaterCount, favoriteCount, creatorCount;
        final Map<String, Integer> unread;
        final Map<String, NativeContentItem> videoMetadata;
        final String metadataKey;
        final List<NativeContentItem> likedVideos;
        final String owner;
        final List<CreatorCatalog.FavoriteGroup> creators;
        final List<CreatorAvatarOverrideStore.Override> avatars;
        final List<FavoriteStore.Item> watchLater;
        final List<FavoriteStore.Item> mediaFavorites;
        final List<MediaCollectionStore.Preview> customCollections;
        final List<VideoDownloadStore.Entry> downloads;
        final String downloadState;
        final List<Long> availableFiles = new ArrayList<>();
        final List<LibraryMedia.Entry> preview;

        Snapshot(Activity activity, List<SharedPreferences> preferences, Snapshot previous) {
            for (SharedPreferences prefs : preferences) inputs.add(PreferenceSnapshot.key(prefs));
            owner = ZeroChillSessionStore.currentUserId(activity);
            downloads = VideoDownloadStore.entries(activity);
            StringBuilder state = new StringBuilder();
            for (VideoDownloadStore.Entry entry : downloads) {
                if (entry.status == android.app.DownloadManager.STATUS_SUCCESSFUL) availableFiles.add(entry.id);
                state.append(entry.id).append(':').append(entry.status).append(':')
                        .append(entry.downloadedBytes).append(':').append(entry.totalBytes)
                        .append(':').append(entry.localUri).append(':').append(entry.reason).append(';');
            }
            downloadState = state.toString();
            if (previous != null && owner.equals(previous.owner) && inputs.equals(previous.inputs)) {
                videoMetadata = previous.videoMetadata;
                history = previous.history;
                resume = previous.resume;
                unread = previous.unread;
                watchLaterCount = previous.watchLaterCount;
                favoriteCount = previous.favoriteCount;
                creatorCount = previous.creatorCount;
                likedVideos = previous.likedVideos;
                creators = previous.creators;
                avatars = previous.avatars;
                watchLater = previous.watchLater;
                mediaFavorites = previous.mediaFavorites;
                customCollections = previous.customCollections;
            } else {
                videoMetadata = OnlyFapVideoMetadata.snapshot(activity);
                history = PlaybackHistoryStore.load(activity);
                resume = new ArrayList<>();
                for (PlaybackHistoryStore.Item entry : history) {
                    if (PlaybackHistoryStore.isContinueCandidate(entry) && LibraryResume.visible(activity, entry))
                        resume.add(entry);
                    if (resume.size() == 10) break;
                }
                unread = UpdateInboxStore.unreadCreatorContentCounts(activity);
                likedVideos = first(SocialContentContextStore.likedVideos(activity, owner), 10);
                List<CreatorCatalog.FavoriteGroup> groups = CreatorCatalog.favoriteGroups(activity);
                creatorCount = groups.size();
                creators = first(groups, 14);
                List<CreatorAvatarOverrideStore.Override> allAvatars = CreatorAvatarOverrideStore.load(activity);
                avatars = new ArrayList<>();
                for (CreatorCatalog.FavoriteGroup creator : creators) {
                    CreatorAvatarOverrideStore.Override avatar =
                            CreatorAvatarOverrideStore.find(allAvatars, creator.relationshipKeys);
                    if (avatar != null) avatars.add(avatar);
                }
                List<FavoriteStore.Item> later = new ArrayList<>(), saved = new ArrayList<>();
                for (FavoriteStore.Item bookmark : FavoriteStore.load(activity)) {
                    if (bookmark.watchLater) later.add(bookmark);
                    if (bookmark.mediaFavorite) saved.add(bookmark);
                }
                watchLaterCount = later.size();
                favoriteCount = saved.size();
                watchLater = first(later, 10);
                mediaFavorites = first(saved, 10);
                customCollections = MediaCollectionStore.previews(activity);
            }
            if (previous != null && inputs.equals(previous.inputs) && owner.equals(previous.owner)
                    && availableFiles.equals(previous.availableFiles)) preview = previous.preview;
            else {
                List<FavoriteStore.Item> saved = new ArrayList<>(mediaFavorites);
                saved.addAll(watchLater);
                preview = first(LibraryMedia.combine(likedVideos, saved, downloads), 12);
            }
            String encoded = "";
            try { encoded = ContentItemCodec.encodeList(new ArrayList<>(videoMetadata.values()),
                    videoMetadata.size()).toString(); } catch (Exception ignored) { }
            metadataKey = encoded;
        }
        private static <T> List<T> first(List<T> items, int limit) {
            return new ArrayList<>(items.subList(0, Math.min(items.size(), limit)));
        }

        boolean sameData(Snapshot other) {
            return owner.equals(other.owner) && inputs.equals(other.inputs) && downloadState.equals(other.downloadState);
        }
    }

    void close() {
        if (closed) return;
        closed = true;
        active = false;
        AppearanceTheme.prefs(activity).unregisterOnSharedPreferenceChangeListener(accentChange);
        refreshIo.shutdownNow();
        for (SharedPreferences prefs : observedPreferences) {
            prefs.unregisterOnSharedPreferenceChangeListener(invalidation);
        }
        if (mediaContent != null) clearImages(mediaContent);
        if (customCollections != null) customCollections.release();
        ShowsContinueFrameStore.removeListener(frameListener);
        if (galleryQueue != null) galleryQueue.close();
        if (!activity.isDestroyed()) clearPersonalContent();
        if (socialHub != null) socialHub.close();
        for (RenderedThumbnailResolver resolver : thumbnailResolvers) {
            if (resolver != null) resolver.close();
        }
        thumbnailTargets.clear();
        portraitThumbnails.clear();
        requestedThumbnails.clear();
        sectionStates.clear();
    }

    void setSocialActive(boolean active) {
        if (closed || this.active == active) return;
        this.active = active;
        if (active) ensureContent();
        galleryQueue.setActive(active);
        if (socialHub != null) socialHub.setActive(active);
        for (RenderedThumbnailResolver resolver : thumbnailResolvers) resolver.setActive(active);
        if (active) {
            AppearanceTheme.prefs(activity).registerOnSharedPreferenceChangeListener(accentChange);
            recolorSectionActions();
            MemberBookmarkSync.request(activity, false);
            MemberCollectionSync.request(activity);
        } else {
            AppearanceTheme.prefs(activity).unregisterOnSharedPreferenceChangeListener(accentChange);
        }
        // DownloadManager can change without a preference write. Check once on settled entry.
        if (active) scheduleRefresh();
    }

    private void recolorSectionActions() {
        if (closed || !active || mediaContent == null) return;
        if (collection != null) collection.applyTheme();
        if (customCollections != null) customCollections.applyTheme();
        int accent = AppearanceTheme.accent(activity);
        galleryQueue.applyTheme();
        if (resumeSection != null) {
            recolorHeading(resumeSection, accent);
            LinearLayout rail = resumeSection.findViewWithTag("library-resume-rail");
            for (int i = 0; i < rail.getChildCount(); i++) {
                ResumeCaption caption = rail.getChildAt(i).findViewWithTag("library-resume-caption");
                caption.applyTheme();
            }
        }
        for (int i = 0; i < mediaContent.getChildCount(); i++) {
            recolorHeading(mediaContent.getChildAt(i), accent);
        }
    }

    private static void recolorHeading(View section, int accent) {
        TextView action = section.findViewWithTag("library-section-action");
        if (action != null) action.setTextColor(accent);
    }

    private void addMediaPreview(Snapshot snapshot) {
        LibraryMediaRows rail = addMediaSectionShell("Your Media", "View all",
                () -> activity.startActivityForResult(new Intent(activity, LibraryMediaActivity.class),
                        NativeMainActivity.FAVORITES_REQUEST));
        LinearLayout section = (LinearLayout) rail.getParent();
        HorizontalScrollView shortcuts = new HorizontalScrollView(activity);
        shortcuts.setHorizontalScrollBarEnabled(false);
        LinearLayout filters = new LinearLayout(activity);
        shortcuts.addView(filters);
        section.addView(shortcuts, 1, new LinearLayout.LayoutParams(-1, -2));
        for (int i = 0; i < LibraryMedia.TYPES.length; ++i) {
            int type = i;
            String label = type == 0 ? "Likes" : LibraryMedia.TYPES[type];
            TextView chip = text(label, 13, AppearanceTheme.primaryText(activity));
            chip.setGravity(Gravity.CENTER);
            chip.setContentDescription(type == 0 ? "Open Liked Videos" : "Browse saved " + label);
            chip.setBackground(ZeroChillUi.ripple(activity, ZeroChillUi.rounded(activity,
                    AppearanceTheme.raised(activity), AppearanceTheme.outline(activity), R.dimen.zc_radius_pill),
                    R.dimen.zc_radius_pill));
            chip.setPadding(dp(14), 0, dp(14), 0);
            chip.setOnClickListener(v -> {
                if (type == 0) openLikedVideos();
                else activity.startActivityForResult(new Intent(activity, LibraryMediaActivity.class)
                        .putExtra("type", type), NativeMainActivity.FAVORITES_REQUEST);
            });
            ZeroChillMotion.installPressFeedback(chip);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, dp(38));
            size.setMargins(dp(3), dp(3), dp(4), dp(4));
            filters.addView(chip, size);
        }
        for (LibraryMedia.Entry entry : snapshot.preview) {
            NativeContentItem item = entry.item;
            View card = compactMediaCard(item.title, entry.retired() ? "" : item.url, entry.artwork(),
                    entry.download != null ? "Downloaded" : entry.photo() ? "Photo" : "", false,
                    WikiFeetRepository.imageReferer(item));
            if ((!entry.liked && entry.saved != null) || entry.download != null || entry.photo())
                card.setOnClickListener(v -> entry.open(activity));
            if (!item.url.isEmpty()) ShitTokShareSheet.attach(card, () -> item);
            rail.addCard(card, item.url, portraitThumbnails.getOrDefault(item.url,
                    item.aspectRatioHint > 0 && item.aspectRatioHint < 1));
        }
    }

    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    private void openLikedVideos() {
        activity.startActivityForResult(new Intent(activity, LikedVideosActivity.class), NativeMainActivity.FAVORITES_REQUEST);
    }

    private void updateResume(Snapshot snapshot) {
        int hidden = snapshot.inputs.size() - 2;
        if (displayed != null && displayed.inputs.get(0).equals(snapshot.inputs.get(0))
                && displayed.inputs.get(hidden).equals(snapshot.inputs.get(hidden))
                && displayed.metadataKey.equals(snapshot.metadataKey)) return;
        int x = 0;
        if (resumeSection != null) {
            x = resumeSection.getChildAt(1).getScrollX();
            clearImages(resumeSection);
            content.removeView(resumeSection);
            resumeSection = null;
        }
        if (snapshot.resume.isEmpty()) return;
        LinearLayout rail = addSectionShell("Continue Watching", "View all",
                () -> openSavedVideos(FavoritesActivity.START_CONTINUE));
        resumeSection = (LinearLayout) mediaContent.findViewWithTag("Continue Watching");
        mediaContent.removeView(resumeSection);
        content.addView(resumeSection, content.indexOfChild(customCollections));
        rail.setTag("library-resume-rail");
        boolean single = snapshot.resume.size() == 1;
        int height = dp(single ? 166 : 140);
        int fontRoom = Math.max(0, Math.round((getResources().getConfiguration().fontScale - 1f) * dp(80)));
        if (single) ((HorizontalScrollView) rail.getParent()).setFillViewport(true);
        for (PlaybackHistoryStore.Item entry : snapshot.resume) {
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(248), height + fontRoom, single ? 1 : 0);
            if (!single) size.setMarginEnd(dp(10));
            rail.addView(continueCard(entry), size);
        }
        View scroll = resumeSection.getChildAt(1);
        int offset = x;
        scroll.post(() -> scroll.scrollTo(offset, 0));
    }

    private View continueCard(PlaybackHistoryStore.Item item) {
        MaterialCardView card = mediaCard(11);
        FrameLayout frame = new FrameLayout(activity);
        card.addView(frame, new MaterialCardView.LayoutParams(-1, -1));

        ImageView image = mediaImage(frame);
        // Apply the same conservative border crop used by the Shows resume shelf.
        image.setTag(R.id.shows_watch_source_page, item.pageUrl);
        loadMediaImage(image, item.pageUrl, item.posterUrl, true);

        frame.addView(new ResumeCaption(item), new FrameLayout.LayoutParams(-1, -1));
        String source = LibraryMedia.source(SharedContentReference.historyItem(item), item.fromShows);
        if (!source.isEmpty()) {
            FrameLayout.LayoutParams start = new FrameLayout.LayoutParams(-2, dp(28), Gravity.TOP | Gravity.START);
            start.setMargins(dp(10), dp(10), 0, 0);
            frame.addView(pill(source), start);
        }
        card.setContentDescription((item.complete ? "Watch again " : "Resume ") + item.title
                + (item.durationMs > 0L ? ". " + item.progressPercent() + "% watched" : ""));
        card.setOnClickListener(v -> openHistoryItem(item));
        card.setOnLongClickListener(v -> {
            ShitTokShareSheet.open(activity, SharedContentReference.historyItem(item), null,
                    SharedContentReference.fromHistory(item), VideoActionSheet.section("LIBRARY",
                            VideoActionSheet.action(R.drawable.ic_action_hide, "Remove from Continue Watching",
                                    "Keep progress in History", () -> LibraryResume.hide(activity, item))));
            return true;
        });
        return card;
    }

    /** One tap target, with the title and playback state grouped above the progress line. */
    private final class ResumeCaption extends LinearLayout {
        private final TextView action;
        private final View progress;

        ResumeCaption(PlaybackHistoryStore.Item item) {
            super(activity);
            setTag("library-resume-caption");
            setOrientation(VERTICAL);
            setGravity(Gravity.BOTTOM);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            setPadding(dp(10), 0, dp(10), dp(8));
            setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x00040810, 0x14040810, 0x74040810, 0xd9040810, 0xf5040810}));

            TextView title = mediaTitle(OnlyFapVideoMetadata.displayTitle(
                    videoItem(item.title, item.pageUrl, item.posterUrl)));
            title.setMinLines(1);
            title.setTextSize(14f);
            title.setIncludeFontPadding(false);
            addView(title, new LayoutParams(-1, -2));
            LinearLayout buttons = new LinearLayout(activity);
            buttons.setGravity(Gravity.CENTER_VERTICAL);
            buttons.setPadding(0, dp(6), 0, dp(7));
            action = text(item.complete ? "Watch again" : "Resume", 12, AppearanceTheme.onAccent(activity));
            action.setTypeface(null, android.graphics.Typeface.BOLD);
            AppearanceFont.body(action);
            action.setIncludeFontPadding(false);
            action.setGravity(Gravity.CENTER);
            action.setPadding(dp(5), dp(4), dp(11), dp(4));
            action.setCompoundDrawablePadding(dp(2));
            buttons.addView(action);
            if (!item.complete) {
                String time = item.durationMs > 0L ? formatRemaining(item.positionMs, item.durationMs)
                        : "At " + FullscreenPlayerStyle.time(item.positionMs);
                TextView remaining = text(time, 12f, Color.WHITE);
                remaining.setPaddingRelative(dp(9), 0, 0, 0);
                remaining.setMaxLines(2);
                buttons.addView(remaining, new LayoutParams(0, -2, 1));
            }
            addView(buttons, new LayoutParams(-1, -2));
            FrameLayout track = new FrameLayout(activity);
            track.setBackground(BrowseUi.rounded(activity, 0x66ffffff, 2));
            progress = new View(activity);
            progress.setPivotX(0);
            progress.setScaleX(item.progressPercent() / 100f);
            track.addView(progress, new FrameLayout.LayoutParams(-1, -1));
            if (item.durationMs <= 0) track.setVisibility(INVISIBLE);
            addView(track, new LayoutParams(-1, dp(3)));
            applyTheme();
        }

        void applyTheme() {
            int accent = AppearanceTheme.accent(activity);
            action.setBackground(BrowseUi.rounded(activity, accent, 24));
            action.setTextColor(AppearanceTheme.onAccent(activity));
            android.graphics.drawable.Drawable play = activity.getDrawable(R.drawable.ic_player_play).mutate();
            play.setTint(action.getCurrentTextColor());
            play.setBounds(0, 0, dp(17), dp(17));
            action.setCompoundDrawables(play, null, null, null);
            progress.setBackground(BrowseUi.rounded(activity, accent, 2));
        }
    }

    private void addCreatorSection(List<CreatorCatalog.FavoriteGroup> creators,
            List<CreatorAvatarOverrideStore.Override> avatarOverrides, Map<String, Integer> unread) {
        LinearLayout rail = addSectionShell(
                "Favorite Creators",
                "View all",
                () -> activity.startActivity(new Intent(activity, CreatorsActivity.class))
        );
        int count = Math.min(14, creators.size());
        for (int i = 0; i < count; i++) {
            LinearLayout.LayoutParams params = creatorRailParams(i == count - 1);
            CreatorCatalog.FavoriteGroup group = creators.get(i);
            rail.addView(creatorCard(group, avatarOverrides, UpdateInboxStore.unreadCreatorContentCount(
                    unread, CreatorsActivity.creatorAliases(group))), params);
        }
    }

    private View creatorCard(
            CreatorCatalog.FavoriteGroup group,
            List<CreatorAvatarOverrideStore.Override> avatarOverrides, int unread
    ) {
        NativeContentItem creator = group.item;
        LinearLayout wrapper = new LinearLayout(activity);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setGravity(Gravity.CENTER_HORIZONTAL);
        wrapper.setClickable(true);
        wrapper.setFocusable(true);
        wrapper.setContentDescription("Open " + creator.title);
        ZeroChillMotion.installPressFeedback(wrapper);

        MaterialCardView avatar = mediaCard(40);
        avatar.setRadius(dp(40));
        avatar.setStrokeWidth(dp(unread > 0 ? 2 : 1));
        avatar.setStrokeColor(unread > 0 ? AppearanceTheme.accent(activity) : 0x36ffffff);
        avatar.setClipToOutline(true);
        avatar.setCardBackgroundColor(Color.rgb(19, 23, 27));

        FrameLayout frame = new FrameLayout(activity);
        avatar.addView(frame, new MaterialCardView.LayoutParams(-1, -1));

        TextView initials = text(initials(creator.title), 24f,
                Color.argb(105, 255, 255, 255));
        initials.setTypeface(null, android.graphics.Typeface.BOLD);
        initials.setGravity(Gravity.CENTER);
        frame.addView(initials, new FrameLayout.LayoutParams(-1, -1));

        CreatorAvatarImageView image = new CreatorAvatarImageView(activity);
        image.setBackgroundColor(Color.TRANSPARENT);
        image.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        image.setClipToOutline(true);
        frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
        loadCreatorImage(image, group, avatarOverrides);

        if (unread > 0) {
            wrapper.setContentDescription("Open " + creator.title + ", " + unread + " unread updates");
            TextView badge = text(unread > 9 ? "9+" : String.valueOf(unread), 11, AppearanceTheme.onAccent(activity));
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(BrowseUi.rounded(activity, AppearanceTheme.accent(activity), 12));
            FrameLayout.LayoutParams badgeSize = new FrameLayout.LayoutParams(dp(24), dp(20), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            badgeSize.bottomMargin = dp(3);
            frame.addView(badge, badgeSize);
        }
        wrapper.addView(avatar, new LinearLayout.LayoutParams(dp(80), dp(80)));

        TextView name = text(creator.title, 12.5f,
                ZeroChillUi.color(activity, R.color.zc_text_primary));
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(dp(90), -2);
        nameParams.topMargin = dp(7);
        wrapper.addView(name, nameParams);

        View.OnClickListener openCreator = v -> {
            if (listener != null) listener.onOpenCreator(group, image);
        };
        wrapper.setOnClickListener(openCreator);
        avatar.setOnClickListener(openCreator);
        avatar.setContentDescription("Open " + creator.title);
        return wrapper;
    }

    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    private void addMediaFavoritesSection(List<FavoriteStore.Item> items) {
        LibraryMediaRows rail = addMediaSectionShell("Favorites", "View all", this::openMediaFavorites);
        for (FavoriteStore.Item item : items) {
            NativeContentItem content = item.content;
            if (content == null) continue;
            boolean retired = WikiFeetRepository.isRetiredItem(content);
            View card = compactMediaCard(item.title, retired ? "" : item.url,
                    retired ? "" : content.imageUrl, "♥", false, WikiFeetRepository.imageReferer(content));
            card.setOnClickListener(v -> {
                if (LibraryPlayback.route(content) == LibraryPlayback.Route.SHOWS && listener != null) {
                    listener.onOpenWatchLater(content);
                    return;
                }
                LibraryPlayback.openSaved(activity, item);
            });
            ShitTokShareSheet.attach(card, () -> content);
            rail.addCard(card, item.url, portraitThumbnails.getOrDefault(item.url, false));
        }
    }

    private void addWatchLaterSection(
            List<FavoriteStore.Item> items,
            Map<String, PlaybackHistoryStore.Item> historyByUrl
    ) {
        LibraryMediaRows rail = addMediaSectionShell(
                "Watch Later",
                "View all",
                () -> openSavedVideos(FavoritesActivity.START_WATCH_LATER)
        );

        int count = Math.min(10, items.size());
        for (int i = 0; i < count; i++) {
            FavoriteStore.Item item = items.get(i);
            PlaybackHistoryStore.Item historyItem = historyByUrl.get(item.url);
            boolean hasPoster = item.content != null && item.content.imageUrl != null
                    && !item.content.imageUrl.isEmpty();
            String poster = hasPoster ? item.content.imageUrl
                    : historyItem == null ? "" : historyItem.posterUrl;
            View card = compactMediaCard(item.title, item.url, poster, "", false);
            ShitTokShareSheet.attach(card, () -> item.content == null
                    ? videoItem(item.title, item.url, poster) : item.content);
            rail.addCard(card, item.url, portraitThumbnails.getOrDefault(item.url, false));
        }
    }

    private void addDownloadsSection(List<VideoDownloadStore.Entry> entries) {
        LibraryMediaRows rail = addMediaSectionShell(
                "Downloads",
                "View all",
                () -> activity.startActivity(new Intent(activity, DownloadedActivity.class))
        );

        int count = Math.min(10, entries.size());
        for (int i = 0; i < count; i++) {
            VideoDownloadStore.Entry entry = entries.get(i);
            rail.addCard(downloadCard(entry), entry.pageUrl,
                    portraitThumbnails.getOrDefault(entry.pageUrl, false));
        }
    }

    private View downloadCard(VideoDownloadStore.Entry entry) {
        MaterialCardView card = mediaCard(16);
        FrameLayout frame = new FrameLayout(activity);
        card.addView(frame, new MaterialCardView.LayoutParams(-1, -1));

        ImageView image = mediaImage(frame);
        if (!entry.imageUrl.isEmpty()) {
            loadMediaImage(image, entry.pageUrl, entry.imageUrl, false);
        } else if (!entry.pageUrl.isEmpty()) {
            loadMediaImage(image, entry.pageUrl, "", false);
        } else {
            image.setImageResource(R.drawable.ic_action_download);
            image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            image.setPadding(dp(58), dp(32), dp(58), dp(32));
            image.setColorFilter(AppearanceTheme.accent(activity));
        }

        View shade = new View(activity);
        shade.setBackground(bottomShade());
        frame.addView(shade, new FrameLayout.LayoutParams(-1, dp(88), Gravity.BOTTOM));

        if (entry.status == android.app.DownloadManager.STATUS_SUCCESSFUL) {
            ImageView offline = new ImageView(activity);
            offline.setImageResource(R.drawable.ic_library_offline);
            offline.setColorFilter(AppearanceTheme.accent(activity));
            offline.setPadding(dp(5), dp(5), dp(5), dp(5));
            offline.setBackground(BrowseUi.rounded(activity, Color.argb(190, 5, 7, 9), 9));
            offline.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            offline.setTag("library-offline");
            FrameLayout.LayoutParams statusParams =
                    new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.TOP | Gravity.END);
            statusParams.setMargins(0, dp(7), dp(7), 0);
            frame.addView(offline, statusParams);
        } else {
            String statusLabel = entry.status == android.app.DownloadManager.STATUS_FAILED ? "Download failed"
                    : entry.status == android.app.DownloadManager.STATUS_PAUSED ? "Paused"
                    : VideoDownloadStore.statusText(entry);
            TextView status = pill(statusLabel);
            status.setTextSize(11f);
            status.setMaxLines(2);
            status.setEllipsize(TextUtils.TruncateAt.END);
            FrameLayout.LayoutParams statusParams =
                    new FrameLayout.LayoutParams(-2, dp(30), Gravity.TOP | Gravity.END);
            statusParams.setMargins(dp(6), dp(7), dp(7), 0);
            frame.addView(status, statusParams);
        }

        TextView title = mediaTitle(OnlyFapVideoMetadata.displayTitle(
                videoItem(entry.title, entry.pageUrl, entry.imageUrl)));
        FrameLayout.LayoutParams titleParams =
                new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        titleParams.setMargins(dp(10), 0, dp(10), dp(8));
        frame.addView(title, titleParams);

        card.setContentDescription(entry.title + ". " + VideoDownloadStore.statusText(entry));
        if (entry.status == android.app.DownloadManager.STATUS_SUCCESSFUL)
            ShitTokShareSheet.attach(card, () -> entry.content == null
                    ? videoItem(entry.title, entry.pageUrl, entry.imageUrl) : entry.content);
        card.setOnClickListener(v -> VideoDownloadStore.open(activity, entry));
        return card;
    }

    private void addHistorySection(List<PlaybackHistoryStore.Item> items) {
        LibraryMediaRows rail = addMediaSectionShell(
                "History",
                "View all",
                () -> openSavedVideos(FavoritesActivity.START_HISTORY)
        );

        int count = Math.min(12, items.size());
        for (int i = 0; i < count; i++) {
            PlaybackHistoryStore.Item item = items.get(i);
            rail.addCard(continueCard(item), item.pageUrl,
                    portraitThumbnails.getOrDefault(item.pageUrl, false));
        }
    }

    private View compactMediaCard(
            String title,
            String pageUrl,
            String posterUrl,
            String badge,
            boolean small
    ) {
        return compactMediaCard(title, pageUrl, posterUrl, badge, small, "");
    }

    private View compactMediaCard(String title, String pageUrl, String posterUrl, String badge,
                                  boolean small, String referer) {
        MaterialCardView card = mediaCard(small ? 16 : 18);
        FrameLayout frame = new FrameLayout(activity);
        card.addView(frame, new MaterialCardView.LayoutParams(-1, -1));

        NativeContentItem content = videoItem(title, pageUrl, posterUrl);
        ImageView image = mediaImage(frame);
        loadMediaImage(image, pageUrl, content.imageUrl, false, referer);

        View shade = new View(activity);
        shade.setBackground(bottomShade());
        frame.addView(shade, new FrameLayout.LayoutParams(-1, dp(88), Gravity.BOTTOM));

        if ((badge == null || badge.isEmpty()) && EromeRepository.isEromeHttpUrl(pageUrl)) badge = "Erome";
        else if ((badge == null || badge.isEmpty()) && PawchiveRepository.isDirectMedia(pageUrl)) badge = "Pawchive";
        else if ((badge == null || badge.isEmpty()) && OnlyFapVideoMetadata.applies(
                videoItem(title, pageUrl, posterUrl))) badge = "OnlyFap";
        if (badge != null && !badge.isEmpty()) {
            TextView badgeView = pill(badge);
            FrameLayout.LayoutParams badgeParams =
                    new FrameLayout.LayoutParams(-2, dp(26), Gravity.TOP | Gravity.END);
            badgeParams.setMargins(0, dp(8), dp(8), 0);
            frame.addView(badgeView, badgeParams);
        }

        TextView titleView = mediaTitle(OnlyFapVideoMetadata.displayTitle(content));
        FrameLayout.LayoutParams titleParams =
                new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        titleParams.setMargins(dp(10), 0, dp(10), dp(8));
        frame.addView(titleView, titleParams);

        card.setContentDescription(OnlyFapVideoMetadata.displayTitle(content));
        card.setOnClickListener(v -> {
            if (listener != null && !clean(pageUrl).isEmpty()) {
                listener.onOpenWatchLater(videoItem(title, pageUrl, posterUrl));
            }
        });
        return card;
    }

    private LibraryMediaRows addMediaSectionShell(String title, String actionLabel, Runnable action) {
        LinearLayout oldRail = addSectionShell(title, actionLabel, action);
        View scroll = (View) oldRail.getParent();
        LinearLayout section = (LinearLayout) scroll.getParent();
        android.view.ViewGroup.LayoutParams params = scroll.getLayoutParams();
        section.removeView(scroll);
        LibraryMediaRows rows = new LibraryMediaRows(activity);
        section.addView(rows, params);
        return rows;
    }

    private LinearLayout addSectionShell(
            String title,
            String actionLabel,
            Runnable action
    ) {
        LinearLayout section = new LinearLayout(activity);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setTag(title);

        LinearLayout headingRow = new LinearLayout(activity);
        headingRow.setOrientation(LinearLayout.HORIZONTAL);
        headingRow.setGravity(Gravity.CENTER_VERTICAL);
        headingRow.setPadding(dp(4), 0, dp(2), 0);

        LinearLayout copy = new LinearLayout(activity);
        copy.setOrientation(LinearLayout.VERTICAL);

        TextView heading = text(title, 20f,
                ZeroChillUi.color(activity, R.color.zc_text_primary));
        ZeroChillTypography.apply(heading, ZeroChillTypography.Role.SECTION);
        heading.setContentDescription(title);
        copy.addView(heading);

        headingRow.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView viewAll = text(actionLabel, 13f, AppearanceTheme.accent(activity));
        viewAll.setTag("library-section-action");
        viewAll.setTypeface(null, android.graphics.Typeface.BOLD);
        AppearanceFont.body(viewAll);
        viewAll.setGravity(Gravity.CENTER);
        viewAll.setPadding(dp(14), dp(10), dp(14), dp(10));
        viewAll.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        viewAll.setClickable(true);
        viewAll.setFocusable(true);
        viewAll.setContentDescription(actionLabel + " " + title);
        ZeroChillMotion.installPressFeedback(viewAll);
        viewAll.setOnClickListener(v -> action.run());
        headingRow.addView(viewAll, new LinearLayout.LayoutParams(-2, dp(48)));

        section.addView(headingRow, new LinearLayout.LayoutParams(-1, -2));

        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setClipChildren(false);
        scroll.setPadding(dp(4), 0, dp(4), 0);

        LinearLayout rail = new LinearLayout(activity);
        rail.setOrientation(LinearLayout.HORIZONTAL);
        rail.setGravity(Gravity.TOP);
        rail.setClipChildren(false);
        rail.setClipToPadding(false);
        scroll.addView(rail, new HorizontalScrollView.LayoutParams(-2, -2));

        LinearLayout.LayoutParams railParams = new LinearLayout.LayoutParams(-1, -2);
        railParams.topMargin = dp(3);
        section.addView(scroll, railParams);

        LinearLayout.LayoutParams sectionParams = new LinearLayout.LayoutParams(-1, -2);
        sectionParams.setMargins(0, 0, 0, dp(13));
        mediaContent.addView(section, sectionParams);
        return rail;
    }

    private void addLoadingState() {
        LinearLayout loadingState = new LinearLayout(activity);
        loadingState.setOrientation(LinearLayout.VERTICAL);
        loadingState.setContentDescription("Loading your Library");
        TextView label = text("Loading your Library…", 13f, AppearanceTheme.mutedText(activity));
        label.setPadding(dp(4), dp(16), 0, dp(12));
        label.setTag("library-loading-label");
        loadingState.addView(label);
        View placeholder = new View(activity);
        placeholder.setBackground(BrowseUi.rounded(activity, AppearanceTheme.surface(activity), 16));
        loadingState.addView(placeholder, new LinearLayout.LayoutParams(-1, dp(105)));
        mediaContent.addView(loadingState, new LinearLayout.LayoutParams(-1, -2));
    }

    private void addGlobalEmptyState() {
        LinearLayout empty = new LinearLayout(activity);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(26), dp(54), dp(26), dp(42));

        TextView icon = text("♡", 36f, AppearanceTheme.mutedText(activity));
        icon.setGravity(Gravity.CENTER);
        empty.addView(icon, new LinearLayout.LayoutParams(dp(60), dp(60)));

        TextView title = text("Your Library is ready", 20f,
                ZeroChillUi.color(activity, R.color.zc_text_primary));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = dp(10);
        empty.addView(title, titleParams);

        TextView body = text(
                "Like a video, favorite a creator, save something for later, or download a video. Your recent viewing appears in History.",
                13f,
                ZeroChillUi.color(activity, R.color.zc_text_secondary)
        );
        body.setGravity(Gravity.CENTER);
        body.setLineSpacing(0f, 1.08f);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(-1, -2);
        bodyParams.setMargins(dp(18), dp(8), dp(18), 0);
        empty.addView(body, bodyParams);

        mediaContent.addView(empty, new LinearLayout.LayoutParams(-1, -2));
    }

    private MaterialCardView mediaCard(int radiusDp) {
        MaterialCardView card = new MaterialCardView(activity);
        ZeroChillUi.styleMediaCard(card, R.dimen.zc_radius_medium);
        card.setRadius(dp(radiusDp));
        card.setStrokeWidth(0);
        card.setCardElevation(0f);
        card.setClickable(true);
        card.setFocusable(true);
        card.setClipToOutline(true);
        ZeroChillMotion.installPressFeedback(card);
        return card;
    }

    private ImageView mediaImage(FrameLayout frame) {
        ImageView image = new ImageView(activity);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackgroundColor(Color.rgb(13, 16, 19));
        frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
        return image;
    }

    private void loadMediaImage(
            ImageView image,
            String pageUrl,
            String preferredImage,
            boolean preferContinueFrame
    ) {
        loadMediaImage(image, pageUrl, preferredImage, preferContinueFrame, "");
    }

    private void loadMediaImage(ImageView image, String pageUrl, String preferredImage,
                                boolean preferContinueFrame, String referer) {
        String cleanPage = clean(pageUrl);
        if (WikiFeetRepository.isRetiredPageUrl(cleanPage)) return;
        if (!cleanPage.isEmpty()) {
            thumbnailTargets.computeIfAbsent(cleanPage, key -> new ArrayList<>()).add(image);
        }

        if (preferContinueFrame && !cleanPage.isEmpty()) {
            File frame = ShowsContinueFrameStore.find(activity, cleanPage);
            if (frame != null) {
                loadResolvedImage(image, frame.toURI().toString(), cleanPage);
                return;
            }
        }

        String preferred = clean(preferredImage);
        if (!preferred.isEmpty()) {
            loadResolvedImage(image, preferred, cleanPage, referer);
            return;
        }

        String resolved = resolvedThumbnails.get(cleanPage);
        if (resolved != null && !resolved.isEmpty()) {
            loadResolvedImage(image, resolved, cleanPage);
            return;
        }

        image.setImageDrawable(new ColorDrawable(Color.rgb(22, 25, 29)));
        requestThumbnail(cleanPage);
    }

    private void loadCreatorImage(
            CreatorAvatarImageView image,
            CreatorCatalog.FavoriteGroup group,
            List<CreatorAvatarOverrideStore.Override> avatarOverrides
    ) {
        if (group == null || group.item == null) return;
        CreatorAvatarOverrideStore.Override avatarOverride = group.customAvatar
                ? CreatorAvatarOverrideStore.find(avatarOverrides, group.relationshipKeys) : null;
        CreatorCoverArtwork.bind(image, group, avatarOverride, true, false, "library-avatar",
                () -> !closed, null);
    }

    private void requestThumbnail(String pageUrl) {
        if (pageUrl.isEmpty() || closed || !active || thumbnailResolvers.length == 0
                || !requestedThumbnails.add(pageUrl)) return;
        RenderedThumbnailResolver resolver =
                thumbnailResolvers[resolverCursor++ % thumbnailResolvers.length];
        resolver.request(pageUrl);
    }

    private void onThumbnailResolved(String pageUrl, String thumbnailUrl) {
        if (closed || clean(pageUrl).isEmpty() || clean(thumbnailUrl).isEmpty() ||
                !thumbnailTargets.containsKey(pageUrl)) return;
        resolvedThumbnails.put(pageUrl, thumbnailUrl);
        work.schedule("thumbnail:" + pageUrl, () -> applyResolvedThumbnail(pageUrl, thumbnailUrl));
    }

    private void applyResolvedThumbnail(String pageUrl, String thumbnailUrl) {
        if (closed || !active) return;
        List<ImageView> targets = thumbnailTargets.get(pageUrl);
        if (targets == null) return;
        for (ImageView image : new ArrayList<>(targets)) {
            loadResolvedImage(image, thumbnailUrl, pageUrl);
        }
    }

    private void onContinueFrameUpdated(String pageUrl) {
        if (closed || pageUrl == null || pageUrl.isEmpty() ||
                !thumbnailTargets.containsKey(pageUrl)) return;
        work.schedule("thumbnail:" + pageUrl, () -> {
            if (closed) return;
            File frame = ShowsContinueFrameStore.find(activity, pageUrl);
            if (frame != null) applyResolvedThumbnail(pageUrl, frame.toURI().toString());
        });
    }

    private void loadResolvedImage(ImageView image, String source, String pageUrl) {
        loadResolvedImage(image, source, pageUrl, "");
    }

    private void loadResolvedImage(ImageView image, String source, String pageUrl, String referer) {
        if (closed || image == null || clean(source).isEmpty()) return;
        Object model = source.startsWith("file:")
                ? source
                : remoteImage(source, referer.isEmpty() ? pageUrl : referer);
        try {
            if (pageUrl.equals(image.getTag(R.id.shows_watch_source_page))) {
                Glide.with(image).load(model).disallowHardwareConfig()
                        .transform(new com.bumptech.glide.load.MultiTransformation<>(
                                new ShowsContinueFrameCrop(),
                                new com.bumptech.glide.load.resource.bitmap.CenterCrop()))
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .transition(SharedArtworkReveal.artwork("library-media", pageUrl, false))
                        .placeholder(new ColorDrawable(Color.rgb(22, 25, 29)))
                        .error(new ColorDrawable(Color.rgb(22, 25, 29)))
                        .into(image);
                return;
            }
            Glide.with(image)
                    .load(model)
                    .dontTransform()
                    .downsample(com.bumptech.glide.load.resource.bitmap.DownsampleStrategy.AT_MOST)
                    .override(dp(256), dp(256))
                    .listener(new com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable>() {
                        @Override public boolean onLoadFailed(com.bumptech.glide.load.engine.GlideException error,
                                Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target,
                                boolean first) { return false; }
                        @Override public boolean onResourceReady(android.graphics.drawable.Drawable resource,
                                Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target,
                                com.bumptech.glide.load.DataSource source, boolean first) {
                            if (resource.getIntrinsicWidth() > 0 && resource.getIntrinsicHeight() > 0) {
                                boolean portrait = resource.getIntrinsicHeight() > resource.getIntrinsicWidth();
                                post(() -> {
                                    if (belongsToMediaContent(image)) recordThumbnailOrientation(pageUrl, portrait);
                                });
                            }
                            return false;
                        }
                    })
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .dontAnimate()
                    .transition(SharedArtworkReveal.artwork("library-media", pageUrl, false))
                    .placeholder(new ColorDrawable(Color.rgb(22, 25, 29)))
                    .error(new ColorDrawable(Color.rgb(22, 25, 29)))
                    .into(image);
        } catch (Exception ignored) {
        }
    }

    private void recordThumbnailOrientation(String pageUrl, boolean portrait) {
        if (closed || pageUrl.isEmpty() || !thumbnailTargets.containsKey(pageUrl)) return;
        Boolean previous = portraitThumbnails.put(pageUrl, portrait);
        if (previous != null && previous == portrait) return;
        work.schedule("library-orientation:" + pageUrl, () -> {
            if (closed || !active || mediaContent == null) return;
            for (int i = 0; i < mediaContent.getChildCount(); i++) {
                View section = mediaContent.getChildAt(i);
                if (!(section instanceof ViewGroup) || ((ViewGroup) section).getChildCount() < 2) continue;
                View rows = ((ViewGroup) section).getChildAt(((ViewGroup) section).getChildCount() - 1);
                if (rows instanceof LibraryMediaRows) ((LibraryMediaRows) rows).setPortrait(pageUrl, portrait);
            }
        });
    }

    static Object remoteImage(String imageUrl, String pageUrl) {
        if (imageUrl.startsWith("file:")) return imageUrl;
        LazyHeaders.Builder headers = new LazyHeaders.Builder()
                .addHeader("User-Agent", USER_AGENT);
        if (PawchiveRepository.isArtwork(imageUrl)) headers.setHeader("Referer", PawchiveRepository.ORIGIN);
        else if (pageUrl != null && !pageUrl.isEmpty()) headers.addHeader("Referer", pageUrl);
        return new GlideUrl(imageUrl, headers.build());
    }

    private void openHistoryItem(PlaybackHistoryStore.Item item) {
        if (item == null || clean(item.pageUrl).isEmpty() || listener == null) return;
        listener.onOpenHistory(item);
    }

    private NativeContentItem videoItem(String title, String pageUrl, String posterUrl) {
        return OnlyFapVideoMetadata.merge(videoMetadata.get(pageUrl), new NativeContentItem(
                NativeContentItem.KIND_MEDIA,
                clean(title).isEmpty() ? "Saved video" : title,
                pageUrl,
                posterUrl,
                "",
                "",
                ""
        ));
    }

    private void openSavedVideos(int startTab) {
        Intent intent = new Intent(activity, FavoritesActivity.class)
                .putExtra(FavoritesActivity.EXTRA_START_TAB, startTab);
        activity.startActivityForResult(intent, NativeMainActivity.FAVORITES_REQUEST);
    }

    private void openMediaFavorites() {
        Intent intent = new Intent(activity, FavoritesActivity.class)
                .putExtra(FavoritesActivity.EXTRA_START_TAB, FavoritesActivity.START_WATCH_LATER)
                .putExtra(FavoritesActivity.EXTRA_MEDIA_FAVORITES, true);
        activity.startActivityForResult(intent, NativeMainActivity.FAVORITES_REQUEST);
    }

    /** Display-only: original titles, metadata and playback payloads stay intact. */
    private String previewTitle(String value) {
        String title = clean(value);
        if (title.isEmpty()) return "Saved video";
        return title.matches("(?i)OnlyFap video\\s*#\\d+") ? "OnlyFap video" : title;
    }

    private TextView mediaTitle(String value) {
        TextView title = text(
                previewTitle(value),
                13f,
                Color.WHITE
        );
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        AppearanceFont.heading(title);
        title.setMinLines(2);
        title.setMaxLines(2);
        title.setGravity(Gravity.BOTTOM);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setShadowLayer(5f, 0f, dp(1), Color.BLACK);
        return title;
    }

    private TextView pill(String value) {
        TextView badge = text(value, 12f, Color.WHITE);
        badge.setTypeface(null, android.graphics.Typeface.BOLD);
        AppearanceFont.body(badge);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(9), 0, dp(9), 0);
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.argb(190, 5, 7, 9));
        background.setCornerRadius(dp(9));
        badge.setBackground(background);
        return badge;
    }

    private GradientDrawable bottomShade() {
        return new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {
                        Color.argb(0, 0, 0, 0),
                        Color.argb(32, 0, 0, 0),
                        Color.argb(210, 0, 0, 0)
                }
        );
    }

    private LinearLayout.LayoutParams creatorRailParams(boolean last) {
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(dp(92), -2);
        params.setMarginEnd(last ? 0 : dp(5));
        return params;
    }

    private TextView text(String value, float size, int color) {
        TextView text = new TextView(activity);
        text.setText(value == null ? "" : value);
        text.setTextSize(size);
        text.setTextColor(color);
        return text;
    }

    private String formatRemaining(long positionMs, long durationMs) {
        if (durationMs <= 0L) return "";
        long remainingMs = Math.max(0L, durationMs - Math.max(0L, positionMs));
        long totalMinutes = Math.max(1L, (remainingMs + 59_999L) / 60_000L);
        long hours = totalMinutes / 60L;
        long minutes = totalMinutes % 60L;
        if (hours > 0L && minutes > 0L) return hours + "h " + minutes + "m left";
        if (hours > 0L) return hours + "h left";
        return minutes + "m left";
    }

    private String initials(String value) {
        String clean = clean(value);
        if (clean.isEmpty()) return "?";
        String[] parts = clean.split("\\s+");
        if (parts.length == 1) return parts[0].substring(0, 1).toUpperCase(java.util.Locale.US);
        return (parts[0].substring(0, 1) + parts[parts.length - 1].substring(0, 1))
                .toUpperCase(java.util.Locale.US);
    }

    private String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
