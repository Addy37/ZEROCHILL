package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.graphics.Rect;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;

import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.AssetDataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.CacheWriter;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.ArrayList;
import java.nio.file.Files;

/** Inputs and observations only. Production activities own all controls and player state. */
@UnstableApi
final class PlayerJourney implements Application.ActivityLifecycleCallbacks {
    static final int REQUEST = 43;
    private static final String TAG = "PlayerToolkit";
    private final String asset;
    private final String clipUri;
    private final String stream;
    private static final String CREATOR = "Northbound";
    private static final long POSITION = 9_000L;
    private final Activity host;
    private String poster, wideClip, session;
    private int route;
    private boolean reopened;

    PlayerJourney(Activity host) {
        this.host = host;
        // The API 35 goldfish H.264 decoder can report a rendered frame but lose the
        // graphics buffer. Exercise the same pattern with Android's MPEG-4 decoder by
        // default. Keep the original H.264 path for comparisons, with distinct cache keys.
        // ffmpeg -i search-probe.mp4 -an -c:v mpeg4 -bf 0 -g 45 -q:v 10 -movflags +faststart player-mp4v.mp4
        asset = host.getIntent().getBooleanExtra("h264", false) ? "search-probe.mp4" : "player-mp4v.mp4";
        clipUri = "file:///android_asset/" + asset;
        stream = "https://example.invalid/gallery/" + asset;
        host.getApplication().registerActivityLifecycleCallbacks(this);
    }

    // Runs on the toolkit's artwork worker. Reuse the silent 40s debug asset in both orientations.
    void prepare(File cover) throws IOException {
        poster = Uri.fromFile(cover).toString();
        File rotated = new File(host.getCacheDir(), "player-landscape.mp4");
        MediaExtractor input = new MediaExtractor();
        MediaMuxer output = new MediaMuxer(rotated.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try (AssetFileDescriptor file = host.getAssets().openFd(asset)) {
            input.setDataSource(file.getFileDescriptor(), file.getStartOffset(), file.getLength());
            input.selectTrack(0);
            output.setOrientationHint(90);
            int track = output.addTrack(input.getTrackFormat(0));
            output.start();
            ByteBuffer bytes = ByteBuffer.allocateDirect(128 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            for (int size; (size = input.readSampleData(bytes, 0)) >= 0; input.advance()) {
                int flags = (input.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) == 0
                        ? 0 : MediaCodec.BUFFER_FLAG_KEY_FRAME;
                info.set(0, size, input.getSampleTime(), flags);
                output.writeSampleData(track, bytes, info);
            }
            output.stop();
        } finally {
            input.release();
            output.release();
        }
        wideClip = Uri.fromFile(rotated).toString();

        // Feed a production creator cache entry. No socket, permission or resolver override.
        GalleryVideoCache.factory(host, new DefaultHttpDataSource.Factory());
        CacheDataSource cache = new CacheDataSource.Factory().setCache(GalleryVideoCache.existing())
                .setUpstreamDataSourceFactory(() -> new AssetDataSource(host)).createDataSource();
        DataSpec source = new DataSpec.Builder().setUri(clipUri).setKey(stream).build();
        new CacheWriter(cache, source, null, null).cache();
        String key = CreatorGallerySpec.sessionKey(CREATOR, "", CREATOR, null, null, null);
        session = BunkrGallerySessionStore.createCreator(CREATOR, "", key);
        NativeContentItem clip = item("Night crossing", 4);
        // A long gallery, with only the first few viewports prepared. No network permission.
        ArrayList<NativeContentItem> gallery = new ArrayList<>();
        byte[][] images = new byte[6][];
        for (int i = 0; i < images.length; i++) images[i] = ShowsJourney.cover(i);
        for (int i = 0; i < 1001; i++) {
            NativeContentItem page = i == 0 ? clip : new NativeContentItem("media", "Trail " + i,
                    "https://example.invalid/filmstrip/" + i, "", "", "", "");
            gallery.add(page);
            if (i < 64 && i != 3) {
                File file = PreparedGalleryThumbnails.file(host, page);
                Files.createDirectories(file.getParentFile().toPath());
                Files.write(file.toPath(), images[i % images.length]);
            }
        }
        BunkrGallerySessionStore.append(session, gallery, 1, true);
        BunkrGallerySessionStore.setResolvedVideo(session, clip.url, stream, clip.url);
    }

    private NativeContentItem item(String title, int id) {
        // Creator thumbnails use an HTTP-only loader. Test a cached clip with no
        // thumbnail instead of sending a fixture file URI through the HTTP stack.
        return new NativeContentItem("media", title, "https://example.invalid/watch/" + id,
                id == 4 ? "" : poster, "", "", "");
    }

    void bind(LinearLayout triggers) {
        triggers.setOrientation(LinearLayout.VERTICAL);
        triggers.addView(BrowseUi.action(host, "Watch show", "Watch show", v -> {
            NativeContentItem first = item("Alpine passage", 1);
            Intent watch = detail(ShowsWatchActivity.class, first, wideClip);
            ShowsPlaybackOrientationPolicy.requireManualLandscapeFullscreen(watch);
            ShowsWatchSession.attach(watch, Arrays.asList(first, item("Dawn trail", 2),
                    item("High country", 3)), true, "Northbound");
            launch(MainPagerAdapter.PAGE_SERIES, watch);
        }));
        triggers.addView(BrowseUi.action(host, "Library clip", "Library clip", v ->
                launch(MainPagerAdapter.PAGE_LIBRARY,
                        detail(VideoDetailActivity.class, item("Lake reflections", 5), clipUri)
                                .putExtra(VideoDetailActivity.EXTRA_LIBRARY_CONTEXT, true))));
        triggers.addView(BrowseUi.action(host, "Creator clip", "Creator clip", v ->
                launch(MainPagerAdapter.PAGE_ONLYFAP, new Intent(host, BunkrGalleryActivity.class)
                        .putExtra(BunkrGalleryActivity.EXTRA_CREATOR_QUERY, CREATOR)
                        .putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, session)
                        .putExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL, item("Night crossing", 4).url))));
        Log.i(TAG, "Fixtures ready " + asset);
    }

    private Intent detail(Class<?> target, NativeContentItem clip, String file) {
        return new Intent(host, target).putExtra(PlayerActivity.EXTRA_TITLE, clip.title)
                .putExtra(PlayerActivity.EXTRA_MEDIA_URL, file)
                .putExtra(PlayerActivity.EXTRA_PAGE_URL, clip.url)
                .putExtra(VideoDetailActivity.EXTRA_POSTER_URL, poster)
                .putExtra(DockPlayback.EXTRA_SPEED, 1.25f).putExtra(DockPlayback.EXTRA_VOLUME, .5f);
    }

    private void launch(int page, Intent intent) {
        route = page;
        reopened = false;
        host.startActivityForResult(intent.putExtra(DockPlayback.EXTRA_RETURN_RESULT, true)
                .putExtra(PlayerActivity.EXTRA_START_POSITION, POSITION)
                .putExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, false), REQUEST);
    }

    void reopen(Intent intent) {
        verify(intent);
        reopened = true;
        host.startActivityForResult(intent.putExtra(DockPlayback.EXTRA_RETURN_RESULT, true), REQUEST);
    }

    private void verify(Intent data) {
        // Local files (including our Shows fixture) belong to Library for navigation.
        int destination = route == MainPagerAdapter.PAGE_SERIES ? MainPagerAdapter.PAGE_LIBRARY : route;
        if (DockPlayback.destination(data) != destination
                || data.getLongExtra(PlayerActivity.EXTRA_START_POSITION, -1) != POSITION
                || data.getBooleanExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, true))
            throw new AssertionError("Dock route " + route + ", destination " + DockPlayback.destination(data)
                    + ", position " + data.getLongExtra(PlayerActivity.EXTRA_START_POSITION, -1)
                    + ", playing " + data.getBooleanExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, true));
        if (route == MainPagerAdapter.PAGE_SERIES) {
            ShowsWatchSession queue = ShowsWatchSession.from(data);
            if (!data.getBooleanExtra(VideoDetailActivity.EXTRA_SHOWS_ORIGIN, false)
                    || !queue.episodic || queue.items.size() != 3 || !"Dawn trail".equals(queue.items.get(1).title))
                throw new AssertionError("Shows queue lost");
        }
        if (route == MainPagerAdapter.PAGE_ONLYFAP && (!session.equals(DockPlayback.session(data))
                || !item("Night crossing", 4).url.equals(data.getStringExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL))
                || !item("Night crossing", 4).url.equals(data.getStringExtra(PlayerActivity.EXTRA_PAGE_URL))))
            throw new AssertionError("Gallery session or selected page lost");
    }

    void observeDock(Intent payload, NativeMiniPlayer mini) {
        verify(payload);
        observe(host, NativeMiniPlayer.class, mini, "dock");
    }

    private void observe(Activity activity, Class<?> source, Object owner, String stage) {
        String name = route == MainPagerAdapter.PAGE_SERIES ? "shows"
                : route == MainPagerAdapter.PAGE_LIBRARY ? "library" : "gallery";
        View root = activity.getWindow().getDecorView();
        root.post(new Runnable() {
            int attempts;
            @Override public void run() {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                try {
                    Field field = source.getDeclaredField("player");
                    field.setAccessible(true);
                    Player player = (Player) field.get(owner);
                    if (player != null && player.getPlaybackState() == Player.STATE_READY) {
                        if (player.getPlayWhenReady() || player.getCurrentPosition() != POSITION
                                || (!name.equals("gallery") && (player.getPlaybackParameters().speed != 1.25f
                                || player.getVolume() != .5f))) throw new AssertionError(name + " " + stage);
                        Log.i(TAG, "PASS " + name + " " + stage + " paused ms=" + player.getCurrentPosition());
                        if (!stage.equals("dock")) {
                            root.postDelayed(() -> {
                                if (activity.isDestroyed() || activity.isFinishing()) return;
                                if (!(player instanceof androidx.media3.exoplayer.ExoPlayer exo)) return;
                                var counters = exo.getVideoDecoderCounters();
                                if (counters == null) return;
                                counters.ensureUpdated();
                                Log.i(TAG, name + " " + stage + " rendered=" + counters.renderedOutputBufferCount
                                        + " dropped=" + counters.droppedBufferCount);
                            }, 550L);
                        }
                        if (name.equals("gallery") && stage.equals("reopened")) {
                            // Observe actual tile movement and player time together.
                            root.post(new Runnable() {
                                int attempts;
                                @Override public void run() {
                                    if (activity.isDestroyed() || activity.isFinishing()) return;
                                    ArrayList<View> views = new ArrayList<>();
                                    root.findViewsWithText(views, "Gallery filmstrip",
                                            View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                                    if (!views.isEmpty() && views.get(0) instanceof OnlyFapFilmstrip strip
                                            && strip.isShown() && player.isPlaying() && strip.getChildCount() > 0) {
                                        int first = strip.getChildAdapterPosition(strip.getChildAt(0));
                                        if (first > 0 && player.getCurrentPosition() > POSITION) {
                                            Log.i(TAG, "PASS playing during strip scroll first=" + first
                                                    + " children=" + strip.getChildCount()
                                                    + " ms=" + player.getCurrentPosition());
                                            return;
                                        }
                                    }
                                    if (++attempts < 900) root.postDelayed(this, 120L);
                                }
                            });
                            player.addListener(new Player.Listener() {
                                @Override public void onIsPlayingChanged(boolean playing) {
                                    if (playing) root.postDelayed(() -> {
                                        // Inspect the actual transport during its 3.2s visibility window.
                                        // MCP may wait for the playing surface to settle past auto-hide.
                                        if (activity.isFinishing() || activity.isDestroyed()) return;
                                        java.util.ArrayList<View> matches = new java.util.ArrayList<>();
                                        root.findViewsWithText(matches, "Pause video",
                                                View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                                        if (player.isPlaying() && player.getCurrentPosition() > POSITION
                                                && matches.stream().anyMatch(View::isShown))
                                            Log.i(TAG, "PASS gallery playback advanced with Pause video visible");
                                    }, 400L);
                                }
                            });
                        }
                        return;
                    }
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                if (++attempts < 100) root.postDelayed(this, 100L);
            }
        });
    }

    @Override public void onActivityCreated(Activity a, Bundle state) {
        String stage = reopened ? "reopened" : "initial";
        if (a instanceof VideoDetailActivity) {
            observe(a, VideoDetailActivity.class, a, stage);
            if (a instanceof ShowsWatchActivity) observeQueue(a);
        } else if (a instanceof BunkrGalleryActivity) {
            observe(a, BunkrGalleryActivity.class, a, stage);
        }
    }

    private void observeQueue(Activity activity) {
        View root = activity.getWindow().getDecorView();
        Rect closed = new Rect();
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            if (root.getWidth() <= root.getHeight()) return;
            View queue = root.findViewById(R.id.shows_queue);
            View surface = root.findViewById(androidx.media3.ui.R.id.exo_content_frame);
            if (queue == null || !queue.isShown() || surface == null) return;
            Rect frame = new Rect();
            if (!surface.getGlobalVisibleRect(frame)) return;
            if ("Show Up next".contentEquals(queue.getContentDescription())) closed.set(frame);
            else if (!closed.isEmpty() && "Hide Up next".contentEquals(queue.getContentDescription())) {
                if (!closed.equals(frame)) throw new AssertionError("Queue resized video " + closed + " -> " + frame);
                FullscreenTimeBar bar = root.findViewById(R.id.shows_fullscreen_chrome)
                        .findViewById(androidx.media3.ui.R.id.exo_progress);
                try {
                    Field position = FullscreenTimeBar.class.getDeclaredField("position");
                    position.setAccessible(true);
                    if (position.getLong(bar) != POSITION) throw new AssertionError("Stale paused thumb");
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                Log.i(TAG, "PASS landscape queue stable " + frame + " thumb ms=" + POSITION);
            }
        });
    }

    @Override public void onActivityStarted(Activity activity) {}
    @Override public void onActivityResumed(Activity activity) {}
    @Override public void onActivityPaused(Activity activity) {}
    @Override public void onActivityStopped(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {
        if (activity == host) host.getApplication().unregisterActivityLifecycleCallbacks(this);
    }
}
