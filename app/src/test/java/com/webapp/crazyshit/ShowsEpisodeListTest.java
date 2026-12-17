package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;

import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import org.junit.Test;
import org.junit.Before;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import java.util.Arrays;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h800dp-port-mdpi")
public class ShowsEpisodeListTest {
    private Context context;
    @Before public void clear() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("player_positions", 0).edit().clear().commit();
        context.getSharedPreferences("native_video_downloads", 0).edit().clear().commit();
    }
    private NativeContentItem episode(String id) {
        return new NativeContentItem(NativeContentItem.KIND_MEDIA, "Episode " + id,
                "https://example.test/" + id, "", "123", "", "", "Long episode description");
    }
    private PlaybackHistoryStore.Item watched(String id, long position, long last, boolean complete) {
        return new PlaybackHistoryStore.Item("Episode", episode(id).url, "", position, 100_000, last, complete, true);
    }
    @Test public void firstPlaybackSkipsNonMediaAndEmptyUrls() {
        NativeContentItem first = episode("first");
        ShowsEpisodePlayback.Selection choice = ShowsEpisodePlayback.select(Arrays.asList(
                new NativeContentItem(NativeContentItem.KIND_SECTION, "Season", "", "", "", "", ""),
                new NativeContentItem(NativeContentItem.KIND_MEDIA, "Invalid", "", "", "", "", ""), first), Collections.emptyList());
        assertSame(first, choice.item);
        assertEquals(0L, choice.positionMs);
        assertNull(ShowsEpisodePlayback.select(Collections.emptyList(), Collections.emptyList()).item);
    }
    @Test public void resumeSelectsLatestUnfinishedSeriesMemberUsingHistoryThreshold() {
        NativeContentItem first = episode("first"), second = episode("second");
        ShowsEpisodePlayback.Selection choice = ShowsEpisodePlayback.select(Arrays.asList(first, second), Arrays.asList(
                watched("other", 20_000, 100, false), watched("first", 40_000, 10, false),
                watched("second", 5_000, 20, false)));
        assertSame(second, choice.item);
        assertEquals(5_000, choice.positionMs);
        // Same timestamp picks the first episode in source order, even with older duplicate history.
        choice = ShowsEpisodePlayback.select(Arrays.asList(first, second), Arrays.asList(
                watched("second", 20_000, 30, false), watched("first", 14_000, 30, false),
                watched("first", 5_000, 10, false)));
        assertSame(first, choice.item);
        assertEquals(14_000, choice.positionMs);
        choice = ShowsEpisodePlayback.select(Arrays.asList(first, second), Arrays.asList(
                watched("first", 95_000, 100, false), watched("second", 4_999, 200, false),
                watched("second", 30_000, 300, true)));
        assertSame(first, choice.item);
        assertEquals(0, choice.positionMs);
    }
    @Test public void playNextPersistsSingleSelectionAndCannotClearNewerSelection() throws Exception {
        VideoDetailActivity.setShowsPlayNext(context, episode("one"), "efukt", "series");
        String old = VideoDetailActivity.pendingShowsNext(context, "current").toString();
        VideoDetailActivity.setShowsPlayNext(context, episode("two"), "kaotic", "series2");
        VideoDetailActivity.clearShowsNext(context, old);
        org.json.JSONObject next = VideoDetailActivity.pendingShowsNext(context, "current");
        assertEquals(episode("two").url, ContentItemCodec.decode(next).url);
        assertEquals("kaotic", next.getString("source"));
        VideoDetailActivity.setShowsPlayNext(context, episode("two"), "kaotic", "series2");
        assertNull(VideoDetailActivity.pendingShowsNext(context, episode("two").url));
        assertNull(VideoDetailActivity.pendingShowsNext(context, "current"));
    }
    @Test public void switchedEpisodeLaunchIdentityAndBackContextSurvive() {
        VideoDetailActivity activity = Robolectric.buildActivity(VideoDetailActivity.class).get();
        activity.setIntent(new android.content.Intent());
        String[][] values = {{"mediaUrl", "https://cdn.test/new.mp4"}, {"pageUrl", episode("new").url},
                {"title", "New episode"}, {"posterUrl", "poster"}, {"source", "efukt"},
                {"relatedFeedUrl", "series2"}, {"mediaReferer", "referer"}, {"views", "123"},
                {"uploader", "author"}, {"comments", "1"}, {"userAgent", "agent"}, {"cookies", ""}};
        for (String[] value : values) ReflectionHelpers.setField(activity, value[0], value[1]);
        ReflectionHelpers.callInstanceMethod(activity, "syncShowsPlaybackIntent");
        assertEquals(episode("new").url, activity.getIntent().getStringExtra(PlayerActivity.EXTRA_PAGE_URL));
        assertEquals("series2", activity.getIntent().getStringExtra(VideoDetailActivity.EXTRA_RELATED_FEED_URL));
        ReflectionHelpers.callInstanceMethod(activity, "pushCurrentVideo");
        java.util.ArrayDeque<?> history = ReflectionHelpers.getField(activity, "relatedHistory");
        Object previous = history.peekLast();
        assertEquals("efukt", ReflectionHelpers.getField(previous, "source"));
        assertEquals("series2", ReflectionHelpers.getField(previous, "relatedFeedUrl"));
    }

    @Test public void pendingNextDoesNotStartInNonShowsOrStoppedPlayer() {
        VideoDetailActivity activity = Robolectric.buildActivity(VideoDetailActivity.class).get();
        VideoDetailActivity.setShowsPlayNext(context, episode("one"), "efukt", "series");
        ReflectionHelpers.setField(activity, "recoveryResumed", true);
        ReflectionHelpers.callInstanceMethod(activity, "playPendingShowsNext");
        assertFalse((boolean) ReflectionHelpers.getField(activity, "showsNextResolving"));
        ReflectionHelpers.setField(activity, "manualLandscapeFullscreen", true);
        ReflectionHelpers.setField(activity, "recoveryResumed", false);
        ReflectionHelpers.callInstanceMethod(activity, "playPendingShowsNext");
        assertFalse((boolean) ReflectionHelpers.getField(activity, "showsNextResolving"));
        assertNotNull(VideoDetailActivity.pendingShowsNext(context, "current"));
    }

    private ExoPlayer miniPlayerStub(boolean[] playWhenReady) {
        return (ExoPlayer) java.lang.reflect.Proxy.newProxyInstance(
                ExoPlayer.class.getClassLoader(),
                new Class<?>[] {ExoPlayer.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getCurrentPosition": return 5_000L;
                        case "getDuration": return 100_000L;
                        case "getPlaybackState": return Player.STATE_READY;
                        case "getPlayWhenReady": return playWhenReady[0];
                        case "play": playWhenReady[0] = true; return null;
                        case "pause": playWhenReady[0] = false; return null;
                        default: break;
                    }
                    if (method.getReturnType() == boolean.class) return false;
                    if (method.getReturnType() == int.class) return 0;
                    if (method.getReturnType() == long.class) return 0L;
                    if (method.getReturnType() == float.class) return 0f;
                    return null;
                });
    }

    @Test public void minimizedShowsRetainTheirIdentityWhenReopened() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final android.content.Intent[] reopened = {null};
        NativeMiniPlayer mini = new NativeMiniPlayer(activity, new NativeMiniPlayer.Host() {
            @Override public void reopenMiniPlayer(android.content.Intent intent) { reopened[0] = intent; }
            @Override public void onMiniDock(DockItem item) {}
        });
        ReflectionHelpers.setField(mini, "player", miniPlayerStub(new boolean[] {false}));
        ReflectionHelpers.setField(mini, "mediaUrl", "https://cdn.test/episode.mp4");
        ReflectionHelpers.setField(mini, "pageUrl", episode("mini").url);
        ReflectionHelpers.setField(mini, "showsPlayback", true);
        ReflectionHelpers.setField(mini, "reopenDetail", true);
        ReflectionHelpers.callInstanceMethod(mini, "reopen");
        assertNotNull(reopened[0]);
        assertTrue(reopened[0].getBooleanExtra(VideoDetailActivity.EXTRA_MANUAL_LANDSCAPE_FULLSCREEN, false));
        assertEquals(episode("mini").url, reopened[0].getStringExtra(PlayerActivity.EXTRA_PAGE_URL));
        assertEquals(5_000L, reopened[0].getLongExtra(PlayerActivity.EXTRA_START_POSITION, -1L));
        assertFalse(reopened[0].getBooleanExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, true));
        activity.finish();
    }

    @Test public void minimizedNextCannotResolveOutsideShowsAndPauseCancelsStaleWork() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        NativeMiniPlayer mini = new NativeMiniPlayer(activity, new NativeMiniPlayer.Host() {
            @Override public void reopenMiniPlayer(android.content.Intent intent) {}
            @Override public void onMiniDock(DockItem item) {}
        });
        ReflectionHelpers.setField(mini, "player", miniPlayerStub(new boolean[] {false}));
        ReflectionHelpers.setField(mini, "pageUrl", episode("current").url);
        VideoDetailActivity.setShowsPlayNext(context, episode("next"), "efukt", "series");
        ReflectionHelpers.callInstanceMethod(mini, "playPendingShowsNext");
        assertNull(ReflectionHelpers.getField(mini, "nextTask"));
        ReflectionHelpers.setField(mini, "showsPlayback", true);
        ReflectionHelpers.setField(mini, "hostResumed", false);
        ReflectionHelpers.callInstanceMethod(mini, "playPendingShowsNext");
        assertNull(ReflectionHelpers.getField(mini, "nextTask"));
        java.util.concurrent.CompletableFuture<Void> task = new java.util.concurrent.CompletableFuture<>();
        ReflectionHelpers.setField(mini, "nextTask", task);
        ReflectionHelpers.setField(mini, "hostResumed", true);
        mini.onPause();
        assertTrue(task.isCancelled());
        assertNull(ReflectionHelpers.getField(mini, "nextTask"));
        assertNotNull(VideoDetailActivity.pendingShowsNext(context, "current"));
        mini.stop(); activity.finish();
    }

    @Test public void miniDockRestoresPausedSnapshotAndYieldsToCompetingPlayback() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        List<DockItem> updates = new ArrayList<>();
        NativeMiniPlayer mini = new NativeMiniPlayer(activity, new NativeMiniPlayer.Host() {
            @Override public void reopenMiniPlayer(Intent intent) {}
            @Override public void onMiniDock(DockItem item) { updates.add(item); }
        });
        boolean[] playWhenReady = {true};
        ReflectionHelpers.setField(mini, "player", miniPlayerStub(playWhenReady));
        mini.onResume();
        assertEquals("Pause", updates.get(0).action);
        assertEquals(5, updates.get(0).percent);
        updates.get(0).click.run();
        assertFalse(playWhenReady[0]);
        assertEquals("Play", updates.get(1).action);

        mini.onPause();
        mini.onResume();
        assertFalse(playWhenReady[0]);
        assertEquals("Play", updates.get(2).action);
        updates.get(2).click.run();
        assertTrue(playWhenReady[0]);

        mini.setCompetingPlayback(true);
        assertFalse(playWhenReady[0]);
        assertNull(updates.get(4).click);
        mini.setCompetingPlayback(false);
        assertEquals("Play", updates.get(5).action);
        updates.get(5).secondary.run();
        assertNull(updates.get(6));
        assertFalse(mini.isVisible());
        activity.finish();
    }

    @Test public void minimizedProgressUsesPlaybackPositionAndWaitsForKnownDuration() {
        assertEquals(-1, NativeMiniPlayer.progressPercent(20_000L, C.TIME_UNSET));
        assertEquals(0, NativeMiniPlayer.progressPercent(0L, 100_000L));
        assertEquals(23, NativeMiniPlayer.progressPercent(23_500L, 100_000L));
        assertEquals(100, NativeMiniPlayer.progressPercent(105_000L, 100_000L));
    }

    @Test public void invalidNextDoesNotReplacePendingEpisodeAndFailureLeavesItPending() {
        VideoDetailActivity.setShowsPlayNext(context, episode("one"), "efukt", "series");
        VideoDetailActivity.setShowsPlayNext(context, null, "", "");
        assertNotNull(VideoDetailActivity.pendingShowsNext(context, "current"));
        assertNotNull(VideoDetailActivity.pendingShowsNext(context, "current"));
    }
    @Test public void repeatedSeriesNameAndMissingArtResetWhenNextEpisodeHasOwnTitle() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        NativeFeedAdapter adapter = new NativeFeedAdapter(activity, new NativeFeedAdapter.Listener() {
            public void onOpen(NativeContentItem item) { }
            public void onLongPress(NativeContentItem item, View anchor) { }
            public void onComments(NativeContentItem item) { }
        });
        adapter.setEpisodePresentation(true);
        adapter.setSeriesTitle("A Series");
        NativeContentItem same = new NativeContentItem(NativeContentItem.KIND_MEDIA, "A SERIES",
                "https://example.test/episode/1", "", "", "", "");
        adapter.replace(java.util.Arrays.asList(same, episode("two")));
        NativeFeedAdapter.Holder h = adapter.onCreateViewHolder(new FrameLayout(activity), NativeFeedAdapter.VIEW_LIST);
        adapter.onBindViewHolder(h, 0);
        assertEquals(View.GONE, h.title.getVisibility());
        assertTrue(h.card.getContentDescription().toString().contains("A Series"));
        assertEquals("A SERIES", adapter.snapshot().get(0).title);
        adapter.setResolvedThumbnail(same.url, "https://media.crazyshit.com/content/collections/logo.png");
        java.util.Map<?,?> resolved = ReflectionHelpers.getField(adapter, "resolvedThumbnails");
        assertFalse(resolved.containsKey(same.url));
        adapter.onViewRecycled(h);
        assertNull(h.card.getContentDescription());
        adapter.onBindViewHolder(h, 1);
        assertEquals(View.VISIBLE, h.title.getVisibility());
        assertEquals("Episode two", h.title.getText().toString());
        assertEquals("EPISODE 02", h.episodeNumber.getText().toString());
        assertTrue(h.episodeNumber.getTextSize() < h.title.getTextSize());
        adapter.close();
        activity.finish();
    }

    @Test public void oldStylesCannotChangeEpisodeRowsAndDescriptionsStayHidden() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        NativeFeedAdapter adapter = new NativeFeedAdapter(activity, new NativeFeedAdapter.Listener() {
            public void onOpen(NativeContentItem item) { }
            public void onLongPress(NativeContentItem item, View anchor) { }
            public void onComments(NativeContentItem item) { }
        });
        adapter.setEpisodePresentation(true);
        adapter.replace(Collections.singletonList(episode("one")));
        FrameLayout parent = new FrameLayout(activity);
        for (int mode = 0; mode <= 3; mode++) {
            context.getSharedPreferences("app_prefs", 0).edit().putInt("native_view_collection", mode).commit();
            adapter.setViewMode(mode);
            assertEquals(NativeFeedAdapter.VIEW_LIST, adapter.getItemViewType(0));
        }
        NativeFeedAdapter.Holder holder = adapter.onCreateViewHolder(parent, adapter.getItemViewType(0));
        adapter.onBindViewHolder(holder, 0);
        View description = ReflectionHelpers.getField(holder, "description");
        assertEquals(View.GONE, description.getVisibility());
        assertTrue(holder.itemView.isLongClickable());
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, holder.itemView.getLayoutParams().height);
        assertEquals("EPISODE 01", holder.episodeNumber.getText().toString());
        adapter.setEpisodeNumberOffset(10);
        adapter.onBindViewHolder(holder, 0);
        assertEquals("EPISODE 11", holder.episodeNumber.getText().toString());
        assertEquals("Episode one", holder.title.getText().toString());
        assertTrue(holder.episodeNumber.getTextSize() < holder.title.getTextSize());
        View media = (View) holder.image.getParent();
        assertEquals(144, media.getLayoutParams().width);
        assertEquals(81, media.getLayoutParams().height);
        assertTrue(media.getClipToOutline());
        assertEquals(6f, ((android.graphics.drawable.GradientDrawable) media.getBackground()).getCornerRadius(), 0f);
        assertNotNull(holder.card.getTag(R.id.zerochill_motion_installed));
        assertEquals(View.VISIBLE, holder.play.getVisibility());
        LinearLayout column = (LinearLayout) media.getParent();
        assertEquals(LinearLayout.HORIZONTAL, column.getOrientation());
        assertTrue(column.indexOfChild((View) holder.title.getParent()) >
                column.indexOfChild(media));
        assertEquals(3, holder.title.getMaxLines());
        adapter.close(); activity.finish();
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void longSourceTitleHasThreeLinesBesideFixedArtwork() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        NativeContentItem longEpisode = new NativeContentItem(NativeContentItem.KIND_MEDIA,
                "A long original source title with enough words to wrap over three lines " +
                        "on a portrait phone while preserving the exact title from the source. " +
                        "More original source text fills all three lines and should ellipsize only after the third line.",
                "https://example.test/long", "", "123", "", "");
        NativeFeedAdapter adapter = new NativeFeedAdapter(activity, new NativeFeedAdapter.Listener() {
            public void onOpen(NativeContentItem item) { }
            public void onLongPress(NativeContentItem item, View anchor) { }
            public void onComments(NativeContentItem item) { }
        });
        adapter.setEpisodePresentation(true);
        adapter.replace(Collections.singletonList(longEpisode));
        NativeFeedAdapter.Holder holder = adapter.onCreateViewHolder(new FrameLayout(activity),
                NativeFeedAdapter.VIEW_LIST);
        adapter.onBindViewHolder(holder, 0);
        assertEquals(longEpisode.title, holder.title.getText().toString());
        assertEquals(3, holder.title.getMaxLines());
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, holder.itemView.getLayoutParams().height);
        holder.itemView.measure(View.MeasureSpec.makeMeasureSpec(336, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        holder.itemView.layout(0, 0, 336, holder.itemView.getMeasuredHeight());
        assertNotNull(holder.title.getLayout());
        assertEquals(3, holder.title.getLineCount());
        assertTrue(holder.title.getHeight() - holder.title.getCompoundPaddingTop()
                - holder.title.getCompoundPaddingBottom() >= holder.title.getLayout().getLineBottom(2));
        View media = (View) holder.image.getParent();
        View copy = (View) holder.title.getParent();
        assertTrue(holder.itemView.getMeasuredHeight() >= Math.max(media.getMeasuredHeight(), copy.getMeasuredHeight()));
        adapter.close(); activity.finish();
    }

    @Test @Config(qualifiers = "w800dp-h400dp-land-mdpi")
    public void landscapeEpisodeKeepsCompactHorizontalArtwork() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        NativeFeedAdapter adapter = new NativeFeedAdapter(activity, new NativeFeedAdapter.Listener() {
            public void onOpen(NativeContentItem item) { }
            public void onLongPress(NativeContentItem item, View anchor) { }
            public void onComments(NativeContentItem item) { }
        });
        adapter.setEpisodePresentation(true);
        adapter.replace(Collections.singletonList(episode("landscape")));
        FrameLayout parent = new FrameLayout(activity);
        parent.layout(0, 0, 720, 400);
        NativeFeedAdapter.Holder holder = adapter.onCreateViewHolder(parent, NativeFeedAdapter.VIEW_LIST);
        View media = (View) holder.image.getParent();
        // The measured RecyclerView width, rather than display width, determines the card.
        assertEquals(176, media.getLayoutParams().width);
        assertEquals(99, media.getLayoutParams().height);
        assertEquals(LinearLayout.HORIZONTAL, ((LinearLayout) media.getParent()).getOrientation());
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, holder.itemView.getLayoutParams().height);
        adapter.close(); activity.finish();
    }

    @Test public void ordinaryFeedKeepsItsOriginalHorizontalRowGeometry() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        NativeFeedAdapter adapter = new NativeFeedAdapter(activity, new NativeFeedAdapter.Listener() {
            public void onOpen(NativeContentItem item) { }
            public void onLongPress(NativeContentItem item, View anchor) { }
            public void onComments(NativeContentItem item) { }
        });
        NativeFeedAdapter.Holder holder = adapter.onCreateViewHolder(new FrameLayout(activity),
                NativeFeedAdapter.VIEW_LIST);
        View media = (View) holder.image.getParent();
        assertEquals(166, media.getLayoutParams().width);
        assertEquals(118, media.getLayoutParams().height);
        assertEquals(118, holder.itemView.getLayoutParams().height);
        assertEquals(LinearLayout.HORIZONTAL, ((LinearLayout) media.getParent()).getOrientation());
        assertEquals(2, holder.title.getMaxLines());
        adapter.close(); activity.finish();
    }

    @Test public void episodeWarmupWaitsForLayoutAndMatchesNarrowMeasuredSlot() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        RecyclerView list = new RecyclerView(activity);
        NativeFeedAdapter adapter = new NativeFeedAdapter(activity, new NativeFeedAdapter.Listener() {
            public void onOpen(NativeContentItem item) { }
            public void onLongPress(NativeContentItem item, View anchor) { }
            public void onComments(NativeContentItem item) { }
        });
        try {
            adapter.setEpisodePresentation(true);
            list.setAdapter(adapter);
            List<NativeContentItem> page = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                page.add(new NativeContentItem(NativeContentItem.KIND_MEDIA, "Episode " + i,
                        "https://example.test/" + i, "file:///missing-" + i + ".jpg", "", "", ""));
            }
            adapter.replace(page);
            PreloadRequestTracker old = ReflectionHelpers.getField(adapter, "directThumbnailPreloads");
            assertEquals(0, old.size());
            OnlyFapArtworkQueue queue = ReflectionHelpers.getField(adapter, "episodeQueue");
            adapter.preloadVisible(0, 2);
            assertTrue(((List<?>) ReflectionHelpers.getField(queue, "runway")).isEmpty());
            list.layout(0, 0, 320, 480);
            NativeFeedAdapter.Holder holder = adapter.onCreateViewHolder(list, NativeFeedAdapter.VIEW_LIST);
            View slot = (View) holder.image.getParent();
            assertEquals(125, slot.getLayoutParams().width);
            assertEquals(70, slot.getLayoutParams().height);
            adapter.preloadVisible(0, 2);
            List<OnlyFapArtworkQueue.Artwork> plan = ReflectionHelpers.getField(queue, "runway");
            assertEquals(2, plan.size());
            assertTrue(plan.get(0).key.startsWith(page.get(3).url + "\n"));
            assertTrue(plan.get(1).key.startsWith(page.get(4).url + "\n"));
            com.bumptech.glide.RequestBuilder<?> request = plan.get(0).request.get();
            assertEquals(slot.getLayoutParams().width, request.getOverrideWidth());
            assertEquals(slot.getLayoutParams().height, request.getOverrideHeight());
            assertTrue(request.getTransformations().get(android.graphics.Bitmap.class)
                    instanceof com.bumptech.glide.load.resource.bitmap.CenterCrop);
            assertEquals(Boolean.FALSE, request.getOptions().get(
                    com.bumptech.glide.load.resource.bitmap.Downsampler.ALLOW_HARDWARE_CONFIG));
            adapter.preloadVisible(1, 2);
            assertSame(plan, ReflectionHelpers.getField(queue, "runway"));
            adapter.setEpisodeActive(false);
            adapter.preloadVisible(1, 3);
            assertTrue(((List<?>) ReflectionHelpers.getField(queue, "runway")).isEmpty());
            adapter.setEpisodeActive(true);
            adapter.preloadVisible(1, 3);
            assertEquals(2, ((List<?>) ReflectionHelpers.getField(queue, "runway")).size());
            list.setAdapter(null);
            assertTrue(((List<?>) ReflectionHelpers.getField(queue, "runway")).isEmpty());
            assertNull(ReflectionHelpers.getField(adapter, "episodeQueue"));
        } finally {
            adapter.close();
            activity.finish();
        }
    }

    @Test public void pausedArtworkDeliveryOnlyRefreshesCurrentRowsOnceOnResume() {
        NativeFeedAdapter adapter = new NativeFeedAdapter(context, new NativeFeedAdapter.Listener() {
            public void onOpen(NativeContentItem item) { }
            public void onLongPress(NativeContentItem item, View anchor) { }
            public void onComments(NativeContentItem item) { }
        });
        try {
            List<Integer> refreshed = new ArrayList<>();
            adapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
                @Override public void onItemRangeChanged(int start, int count, Object payload) {
                    if ("thumbnail".equals(payload)) refreshed.add(start);
                }
            });
            adapter.setEpisodePresentation(true);
            adapter.replace(Arrays.asList(episode("one"), episode("two")));
            adapter.setEpisodeActive(false);
            RenderedThumbnailResolver[] resolvers = ReflectionHelpers.getField(adapter, "thumbnailResolvers");
            for (RenderedThumbnailResolver resolver : resolvers)
                assertFalse((boolean) ReflectionHelpers.getField(resolver, "active"));
            adapter.setResolvedThumbnail(episode("two").url, "file:///first.jpg");
            adapter.setResolvedThumbnail(episode("two").url, "file:///second.jpg");
            assertTrue(refreshed.isEmpty());
            adapter.setEpisodeActive(true);
            for (RenderedThumbnailResolver resolver : resolvers)
                assertTrue((boolean) ReflectionHelpers.getField(resolver, "active"));
            assertEquals(Collections.singletonList(1), refreshed);
            adapter.setEpisodeActive(false);
            adapter.setResolvedThumbnail(episode("one").url, "file:///third.jpg");
            adapter.replace(Collections.singletonList(episode("new")));
            adapter.setResolvedThumbnail(episode("two").url, "file:///obsolete.jpg");
            adapter.setEpisodeActive(true);
            assertEquals(Collections.singletonList(1), refreshed);
        } finally {
            adapter.close();
        }
    }

    @Test public void repairedDirectCoverDoesNotRequestAnotherResolutionOnRebind() {
        NativeFeedAdapter adapter = new NativeFeedAdapter(context, new NativeFeedAdapter.Listener() {
            public void onOpen(NativeContentItem item) { }
            public void onLongPress(NativeContentItem item, View anchor) { }
            public void onComments(NativeContentItem item) { }
        });
        try {
            adapter.setEpisodePresentation(true);
            NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_MEDIA,
                    "Repaired episode", "https://example.test/video", "https://example.test/broken.jpg", "", "", "");
            adapter.replace(Collections.singletonList(item));
            java.util.Set<String> failed = ReflectionHelpers.getField(adapter, "failedDirectThumbnails");
            failed.add(item.url);
            adapter.setResolvedThumbnail(item.url, "file:///repaired.jpg");
            ReflectionHelpers.callInstanceMethod(adapter, "requestThumbnail",
                    ReflectionHelpers.ClassParameter.from(NativeContentItem.class, item));
            java.util.Map<?, ?> jobs = ReflectionHelpers.getField(adapter, "thumbnailJobs");
            assertTrue(jobs.isEmpty());
        } finally {
            adapter.close();
        }
    }

    @Test public void progressUsesExistingHistoryAndRecyclingClearsIt() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        NativeFeedAdapter adapter = new NativeFeedAdapter(activity, new NativeFeedAdapter.Listener() {
            public void onOpen(NativeContentItem item) { }
            public void onLongPress(NativeContentItem item, View anchor) { }
            public void onComments(NativeContentItem item) { }
        });
        adapter.setEpisodePresentation(true);
        adapter.replace(Arrays.asList(episode("one"), episode("two")));
        java.util.Map<String, PlaybackHistoryStore.Item> history = ReflectionHelpers.getField(adapter, "playbackByUrl");
        history.put(episode("one").url, watched("one", 25_000, 10, false));
        NativeFeedAdapter.Holder holder = adapter.onCreateViewHolder(new FrameLayout(activity), NativeFeedAdapter.VIEW_LIST);
        adapter.onBindViewHolder(holder, 0);
        View track = ReflectionHelpers.getField(holder, "progressTrack");
        View fill = ReflectionHelpers.getField(holder, "progressFill");
        TextView badge = ReflectionHelpers.getField(holder, "watchBadge");
        assertEquals(View.VISIBLE, track.getVisibility());
        assertEquals(0.25f, fill.getScaleX(), 0.001f);
        assertEquals("Resume · 0:25 / 1:40", badge.getText().toString());
        assertSame(holder.title.getParent(), badge.getParent());
        history.put(episode("one").url, watched("one", 100_000, 10, true));
        adapter.onBindViewHolder(holder, 0, Arrays.asList("thumbnail", "playback"));
        assertTrue(badge.getText().toString().contains("Watched"));
        assertEquals(View.GONE, track.getVisibility());
        assertEquals(episode("one").url, holder.image.getTag(R.id.shows_watch_source_page));
        adapter.onViewRecycled(holder);
        assertNull(holder.image.getTag(R.id.shows_watch_source_page));
        assertFalse(holder.card.hasOnClickListeners());
        assertEquals(View.GONE, holder.play.getVisibility());
        assertEquals(1f, holder.image.getAlpha(), 0f);
        adapter.onBindViewHolder(holder, 1);
        assertEquals(episode("two").url, holder.image.getTag(R.id.shows_watch_source_page));
        assertTrue(holder.card.hasOnClickListeners());
        assertEquals(View.GONE, badge.getVisibility());
        assertEquals(0f, fill.getScaleX(), 0.001f);
        adapter.close(); activity.finish();
    }

    private String dialogText(View view) {
        StringBuilder text = new StringBuilder();
        if (view instanceof TextView) text.append(((TextView) view).getText()).append('\n');
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++)
            text.append(dialogText(((ViewGroup) view).getChildAt(i)));
        return text.toString();
    }

    @Test public void episodeSheetKeepsInternalActionsAndWatchLaterState() {
        NativeFeedBrowserActivity browser = Robolectric.buildActivity(NativeFeedBrowserActivity.class).get();
        browser.setTheme(R.style.Theme_CrazyShit);
        ReflectionHelpers.setField(browser, "showDetailsMode", true);
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_MEDIA, "Episode menu",
                "https://crazyshit.com/cnt/medias/123", "", "123", "", "", "Long episode description");
        FavoriteStore.remove(browser, item.url);
        ReflectionHelpers.callInstanceMethod(browser, "showVideoItemMenu",
                ReflectionHelpers.ClassParameter.from(NativeContentItem.class, item));
        android.app.Dialog sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        String text = dialogText(sheet.getWindow().getDecorView());
        assertTrue(sheet instanceof ShitTokShareSheet);
        SharedContentReference reference = ReflectionHelpers.getField(sheet, "reference");
        assertNotNull(reference);
        assertEquals(item.title, reference.title);
        assertEquals(item.url, reference.externalUrl());
        for (String action : new String[] {"Download", "Watch Later", "Comments", "Share Video", "Copy Link", "Play Next"})
            assertTrue(action + " missing: " + text, text.contains(action));
        assertTrue(text.contains("VIDEO ACTIONS"));
        assertFalse(text.contains("SAVE"));
        assertFalse(text.contains("Open source website"));
        assertFalse(text.contains("Video details"));
        assertFalse(text.contains("Video actions")); // no legacy menu heading
        sheet.dismiss();
        FavoriteStore.add(browser, item);
        ReflectionHelpers.callInstanceMethod(browser, "showVideoItemMenu",
                ReflectionHelpers.ClassParameter.from(NativeContentItem.class, item));
        sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertTrue(dialogText(sheet.getWindow().getDecorView()).contains("Remove from Watch Later"));
        sheet.dismiss(); FavoriteStore.remove(browser, item.url);
    }

    @Test public void episodeDownloadActionUsesExistingCompletedAndActiveStates() throws Exception {
        NativeFeedBrowserActivity browser = Robolectric.buildActivity(NativeFeedBrowserActivity.class).get();
        browser.setTheme(R.style.Theme_CrazyShit);
        ReflectionHelpers.setField(browser, "showDetailsMode", true);
        NativeContentItem item = episode("download");
        for (int status : new int[] {android.app.DownloadManager.STATUS_SUCCESSFUL, android.app.DownloadManager.STATUS_RUNNING}) {
            String metadata = new org.json.JSONObject().put("id", -99).put("page", item.url)
                    .put("title", item.title).put("status", status).toString();
            context.getSharedPreferences("native_video_downloads", 0).edit()
                    .putStringSet("ids", Collections.singleton("-99")).putString("entry_-99", metadata).commit();
            ReflectionHelpers.callInstanceMethod(browser, "showVideoItemMenu",
                    ReflectionHelpers.ClassParameter.from(NativeContentItem.class, item));
            android.app.Dialog sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            String text = dialogText(sheet.getWindow().getDecorView());
            assertTrue(text, text.contains(status == android.app.DownloadManager.STATUS_SUCCESSFUL ? "Delete download" : "Manage download"));
            sheet.dismiss();
        }
    }

    @Test public void seriesSettingsIgnoreLegacyStylesAndOptionsCannotOpen() {
        NativeFeedBrowserActivity browser = Robolectric.buildActivity(NativeFeedBrowserActivity.class).get();
        browser.setTheme(R.style.Theme_CrazyShit);
        ReflectionHelpers.setField(browser, "showDetailsMode", true);
        for (int mode = 0; mode <= 3; mode++) {
            browser.getSharedPreferences("app_prefs", 0).edit().putInt("native_view_collection", mode).commit();
            int actual = ReflectionHelpers.callInstanceMethod(browser, "viewMode");
            assertEquals(NativeFeedAdapter.VIEW_LIST, actual);
        }
        android.app.Dialog before = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        ReflectionHelpers.callInstanceMethod(browser, "showViewStyleDialog");
        ReflectionHelpers.callInstanceMethod(browser, "showOptions", ReflectionHelpers.ClassParameter.from(View.class, new View(browser)));
        assertSame(before, org.robolectric.shadows.ShadowDialog.getLatestDialog());
    }

    @Test public void episodeHeaderReflectsPlaybackAvailabilityAndResume() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        ShowDetailsHeader header = new ShowDetailsHeader(activity, "Series", "Source", "Description", "", "", () -> {});
        TextView action = ReflectionHelpers.getField(header, "action");
        assertFalse(action.isEnabled());
        header.setPlaybackAction(false, true);
        assertEquals("PLAY FIRST", action.getText().toString());
        header.setPlaybackAction(true, true);
        assertEquals("RESUME", action.getText().toString());
        assertTrue(action.isEnabled());
        activity.finish();
    }

    @Test public void categoryHeaderKeepsArtworkFallbackAndStopsRotationWhenInactive() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        ShowDetailsHeader header = new ShowDetailsHeader(activity, "Category", "XMEGADRIVE CATEGORY",
                "Category", "", "", () -> {});
        activity.setContentView(header);
        header.setCategoryItems(Collections.singletonList(episode("one")));
        android.widget.ImageView[] layers = ReflectionHelpers.getField(header, "episodeArtwork");
        assertEquals(0f, layers[0].getAlpha(), 0f);
        assertEquals(0f, layers[1].getAlpha(), 0f);
        header.setItemCount(12);
        TextView count = ReflectionHelpers.getField(header, "count");
        assertEquals("12 videos", count.getText().toString());
        header.setActive(false);
        assertFalse((boolean) ReflectionHelpers.getField(header, "active"));
        activity.finish();
    }

    @Test public void selectedRangeAndFullWatchSnapshotSurviveSavedState() {
        NativeFeedBrowserActivity browser = Robolectric.buildActivity(NativeFeedBrowserActivity.class).get();
        browser.setTheme(R.style.Theme_CrazyShit);
        ReflectionHelpers.setField(browser, "showDetailsMode", true);
        NativeFeedAdapter adapter = new NativeFeedAdapter(browser, new NativeFeedAdapter.Listener() {
            @Override public void onOpen(NativeContentItem item) { }
            @Override public void onLongPress(NativeContentItem item, View anchor) { }
            @Override public void onComments(NativeContentItem item) { }
        });
        adapter.setEpisodePresentation(true);
        ReflectionHelpers.setField(browser, "adapter", adapter);
        ArrayList<NativeContentItem> all = ReflectionHelpers.getField(browser, "showEpisodes");
        for (int i = 0; i < 124; i++) all.add(episode(Integer.toString(i)));
        ReflectionHelpers.setField(browser, "episodeRangeStart", 120);
        ReflectionHelpers.callInstanceMethod(browser, "applyEpisodeRange",
                ReflectionHelpers.ClassParameter.from(boolean.class, false),
                ReflectionHelpers.ClassParameter.from(int.class, -1));
        assertEquals(4, adapter.getItemCount());
        List<NativeContentItem> watch = ReflectionHelpers.callInstanceMethod(browser, "showEpisodeSnapshot");
        assertEquals(124, watch.size());
        assertSame(all.get(123), watch.get(123));
        android.os.Bundle saved = new android.os.Bundle();
        browser.onSaveInstanceState(saved);
        assertEquals(120, saved.getInt("episode_range_start"));
        // Search returns an absolute source index, including videos outside the visible page.
        ReflectionHelpers.callInstanceMethod(browser, "applyEpisodeRange",
                ReflectionHelpers.ClassParameter.from(boolean.class, true),
                ReflectionHelpers.ClassParameter.from(int.class, 76));
        assertEquals(70, (int) ReflectionHelpers.getField(browser, "episodeRangeStart"));
        assertEquals(10, adapter.getItemCount());
        assertSame(all.get(70), adapter.snapshot().get(0));
        assertEquals(124, all.size());
        adapter.close();
    }
}
