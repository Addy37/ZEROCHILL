package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@UnstableApi
public final class NativeMiniPlayer {
    static final String EXTRA_PLAY_WHEN_READY = "mini_play_when_ready";
    private static final long PROGRESS_INTERVAL_MS = 350L;
    private static final int UNPUBLISHED_PROGRESS = -2;
    private static final java.util.concurrent.ExecutorService NEXT_RESOLVER =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    public interface Host {
        void reopenMiniPlayer(Intent intent);
        void onMiniDock(DockItem item);
    }

    private final Activity activity;
    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable progressTicker = this::refreshDock;

    private ExoPlayer player;
    private Intent handoff;
    private long handoffAccount;
    private String pinnedSession;
    private String mediaUrl;
    private String pageUrl;
    private String title;
    private String posterUrl;
    private String userAgent;
    private boolean reopenDetail;
    private boolean showsPlayback;
    private boolean resumeAfterPause;
    private boolean hostResumed;
    private boolean competingPlayback;
    private boolean dockPublished;
    private String lastAction;
    private boolean lastPlaying;
    private int lastPercent = UNPUBLISHED_PROGRESS;
    private int nextGeneration;
    private java.util.concurrent.Future<?> nextTask;

    public NativeMiniPlayer(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
    }

    public boolean isVisible() {
        return player != null;
    }

    public void start(Intent data) {
        if (data == null) return;
        String url = data.getStringExtra(PlayerActivity.EXTRA_MEDIA_URL);
        if (url == null || url.trim().isEmpty()) return;
        String session = DockPlayback.session(data);
        BunkrGallerySessionStore.pin(session);
        release(true);
        pinnedSession = session;

        handoff = new Intent(data);
        handoffAccount = ZeroChillSessionStore.accountEpoch();
        mediaUrl = url;
        pageUrl = data.getStringExtra(PlayerActivity.EXTRA_PAGE_URL);
        title = data.getStringExtra(PlayerActivity.EXTRA_TITLE);
        posterUrl = data.getStringExtra(VideoDetailActivity.EXTRA_POSTER_URL);
        userAgent = data.getStringExtra(PlayerActivity.EXTRA_USER_AGENT);
        reopenDetail = data.getBooleanExtra(VideoDetailActivity.EXTRA_REOPEN_DETAIL, false);
        showsPlayback = data.getBooleanExtra(VideoDetailActivity.EXTRA_SHOWS_ORIGIN, false)
                || data.getBooleanExtra(VideoDetailActivity.EXTRA_MANUAL_LANDSCAPE_FULLSCREEN, false);
        resumeAfterPause = !competingPlayback && data.getBooleanExtra(EXTRA_PLAY_WHEN_READY, true);
        long start = data.getLongExtra(PlayerActivity.EXTRA_START_POSITION, 0L);

        try {
            ExoPlayer current = new ExoPlayer.Builder(activity)
                    .setMediaSourceFactory(sourceFactory(data))
                    .build();
            player = current;
            PlaybackQuality.apply(activity, current, false);
            current.setPlaybackSpeed(DockPlayback.speed(data));
            current.setVolume(DockPlayback.volume(data));

            MediaItem.Builder item = new MediaItem.Builder().setUri(mediaUrl);
            String lower = mediaUrl.toLowerCase(Locale.ROOT);
            if (lower.contains(".m3u8")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
            else if (lower.contains(".mpd")) item.setMimeType(MimeTypes.APPLICATION_MPD);
            current.setMediaItem(item.build());
            if (start > 0L) current.seekTo(start);
            current.addListener(new Player.Listener() {
                @Override
                public void onPlayerError(androidx.media3.common.PlaybackException error) {
                    if (player == current) ZeroChillDiagnostics.playback(error);
                }

                @Override
                public void onPlaybackStateChanged(int playbackState) {
                    if (player != current) return;
                    ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.PLAYBACK, ZeroChillDiagnostics.Event.PLAYBACK_STATE, SmartCacheDiagnostics.Provider.UNKNOWN, playbackState);
                    if (playbackState == Player.STATE_READY) {
                        RatingFeedbackPrompt.recordSuccessfulPlayback(activity, url);
                    } else if (playbackState == Player.STATE_ENDED) {
                        recordHistory(true);
                        playPendingShowsNext();
                    }
                }

                @Override
                public void onEvents(Player source, Player.Events events) {
                    if (player == source && events.contains(Player.EVENT_TRACKS_CHANGED))
                        PlaybackQuality.apply(activity, source, false);
                    if (player == source) refreshDock();
                }
            });
            current.setPlayWhenReady(hostResumed && resumeAfterPause);
            current.prepare();
            refreshDock();
        } catch (Exception e) {
            stop();
            ZeroChillToast.makeText(activity, "Couldn't start the mini-player.", ZeroChillToast.LENGTH_SHORT).show();
        }
    }

    private DefaultMediaSourceFactory sourceFactory(Intent data) {
        String referer = data.getStringExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER);
        if (DockPlayback.isGallery(data)) {
            return BunkrGalleryActivity.galleryFactory(activity, pageUrl, mediaUrl, referer,
                    data.getBooleanExtra(DockPlayback.EXTRA_CREATOR, false));
        }
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory();
        if (userAgent != null && !userAgent.isEmpty()) http.setUserAgent(userAgent);
        Map<String, String> headers = new HashMap<>();
        // Only the basic player falls back to the page as referer. Detail can
        // deliberately suppress this header for a resolved stream.
        if (!reopenDetail && (referer == null || referer.isEmpty())) referer = pageUrl;
        if (referer != null && !referer.isEmpty()) {
            headers.put("Referer", referer);
            Uri page = Uri.parse(referer);
            if (page.getScheme() != null && page.getHost() != null)
                headers.put("Origin", page.getScheme() + "://" + page.getHost());
        }
        String cookies = data.getStringExtra(PlayerActivity.EXTRA_COOKIES);
        if (cookies != null && !cookies.isEmpty()) headers.put("Cookie", cookies);
        if (!headers.isEmpty()) http.setDefaultRequestProperties(headers);
        return new DefaultMediaSourceFactory(activity)
                .setDataSourceFactory(new DefaultDataSource.Factory(activity, http));
    }

    private boolean discardStalePlayback() {
        if (handoff == null || handoffAccount == ZeroChillSessionStore.accountEpoch()) return false;
        stop();
        ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.DOCK,
                ZeroChillDiagnostics.Event.SESSION_MISMATCH);
        return true;
    }

    private void refreshDock() {
        handler.removeCallbacks(progressTicker);
        ExoPlayer current = player;
        if (current == null) return;

        boolean wantsPlayback = current.getPlayWhenReady()
                && current.getPlaybackState() != Player.STATE_ENDED && current.getPlayerError() == null;
        String action = competingPlayback ? null : wantsPlayback ? "Pause" : "Play";
        int percent = progressPercent(current.getCurrentPosition(), current.getDuration());
        boolean playing = current.isPlaying();
        if (!dockPublished || percent != lastPercent || !Objects.equals(action, lastAction) || playing != lastPlaying) {
            lastPlaying = playing;
            dockPublished = true;
            lastPercent = percent;
            lastAction = action;
            String displayTitle = title == null || title.trim().isEmpty() ? "Video" : title;
            host.onMiniDock(new DockItem(displayTitle, percent, action,
                    action == null ? null : () -> { if (player == current) togglePlayback(); },
                    "Close", () -> { if (player == current) stop(); },
                    posterUrl, () -> { if (player == current) reopen(); }, playing));
        }
        if (hostResumed && player == current && current.isPlaying()) {
            handler.postDelayed(progressTicker, PROGRESS_INTERVAL_MS);
        }
    }

    static int progressPercent(long position, long duration) {
        if (duration <= 0L) return -1;
        return (int) (100d * Math.min(duration, Math.max(0L, position)) / duration);
    }

    private void togglePlayback() {
        if (!hostResumed || competingPlayback || player == null || discardStalePlayback()) return;
        if (player.getPlaybackState() == Player.STATE_ENDED) {
            cancelPendingShowsResolution();
            player.seekToDefaultPosition();
            player.play();
        } else if (player.getPlaybackState() == Player.STATE_IDLE) {
            player.prepare();
            player.play();
        } else if (player.getPlayWhenReady()) {
            player.pause();
            recordHistory(false);
        } else {
            player.play();
        }
        refreshDock();
    }

    void setCompetingPlayback(boolean competing) {
        if (competing == competingPlayback) return;
        competingPlayback = competing;
        if (competing) {
            cancelPendingShowsResolution();
            resumeAfterPause = false;
            if (player != null && player.getPlayWhenReady()) {
                player.pause();
                recordHistory(false);
            }
        }
        refreshDock();
    }

    public void onPause() {
        if (!hostResumed) return;
        hostResumed = false;
        handler.removeCallbacks(progressTicker);
        cancelPendingShowsResolution();
        if (player == null) return;
        resumeAfterPause = player.getPlayWhenReady() && player.getPlayerError() == null;
        recordHistory(false);
        player.pause();
    }

    public void onResume() {
        if (hostResumed) return;
        hostResumed = true;
        if (player == null) {
            unpinSession(); // The expanded player has already had a chance to claim its queue.
            return;
        }
        if (discardStalePlayback()) return;
        lastPercent = UNPUBLISHED_PROGRESS; // The dock clears its snapshot when the host pauses.
        PlaybackQuality.apply(activity, player, false);
        if (player.getPlaybackState() == Player.STATE_ENDED) playPendingShowsNext();
        else if (resumeAfterPause) player.play();
        resumeAfterPause = false;
        refreshDock();
    }

    private void cancelPendingShowsResolution() {
        nextGeneration++;
        if (nextTask != null) nextTask.cancel(true);
        nextTask = null;
    }

    private void playPendingShowsNext() {
        if (!showsPlayback || !hostResumed || competingPlayback || player == null || nextTask != null
                || discardStalePlayback()) return;
        org.json.JSONObject next = VideoDetailActivity.pendingShowsNext(activity, pageUrl);
        if (next == null) return;
        final int generation = nextGeneration;
        final String expectedPage = pageUrl;
        final String expectedNext = next.toString();
        final String requestAgent = userAgent;
        nextTask = NEXT_RESOLVER.submit(() -> {
            CrazyShitRepository.StreamInfo stream = null;
            try { stream = PlayableSourceRouter.resolve(activity, ContentItemCodec.decode(next)); }
            catch (Exception ignored) { }
            CrazyShitRepository.StreamInfo resolved = stream;
            activity.runOnUiThread(() -> {
                if (generation != nextGeneration) return;
                nextTask = null;
                if (!hostResumed || competingPlayback || player == null || activity.isFinishing() || activity.isDestroyed()
                        || !Objects.equals(expectedPage, pageUrl) || discardStalePlayback()) return;
                org.json.JSONObject current = VideoDetailActivity.pendingShowsNext(activity, pageUrl);
                if (current == null) return;
                if (!expectedNext.equals(current.toString())) { playPendingShowsNext(); return; }
                if (resolved == null || resolved.mediaUrl == null || resolved.mediaUrl.isEmpty()) {
                    ZeroChillToast.makeText(activity, "Couldn't load the next episode. Try again.", ZeroChillToast.LENGTH_SHORT).show();
                    return;
                }
                NativeContentItem item = ContentItemCodec.decode(next);
                Intent handoff = new Intent();
                handoff.putExtra(PlayerActivity.EXTRA_MEDIA_URL, resolved.mediaUrl);
                handoff.putExtra(PlayerActivity.EXTRA_PAGE_URL, item.url);
                handoff.putExtra(PlayerActivity.EXTRA_TITLE, item.title);
                handoff.putExtra(PlayerActivity.EXTRA_USER_AGENT, requestAgent);
                handoff.putExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER, resolved.requestReferer);
                handoff.putExtra(VideoDetailActivity.EXTRA_REOPEN_DETAIL, true);
                handoff.putExtra(VideoDetailActivity.EXTRA_SHOWS_ORIGIN, true);
                copyShowsQueue(handoff);
                copyPlaybackSettings(handoff);
                handoff.putExtra(VideoDetailActivity.EXTRA_MANUAL_LANDSCAPE_FULLSCREEN, true);
                handoff.putExtra(VideoDetailActivity.EXTRA_SOURCE, next.optString("source"));
                handoff.putExtra(VideoDetailActivity.EXTRA_RELATED_FEED_URL, next.optString("feed"));
                handoff.putExtra(VideoDetailActivity.EXTRA_POSTER_URL, item.imageUrl);
                handoff.putExtra(VideoDetailActivity.EXTRA_VIEWS, item.views);
                handoff.putExtra(VideoDetailActivity.EXTRA_UPLOADER, item.uploader);
                handoff.putExtra(VideoDetailActivity.EXTRA_COMMENTS, item.comments);
                try { handoff.putExtra(PlayerActivity.EXTRA_COOKIES,
                        android.webkit.CookieManager.getInstance().getCookie(resolved.mediaUrl)); }
                catch (Exception ignored) { }
                start(handoff);
                if (player != null && item.url.equals(pageUrl)) VideoDetailActivity.clearShowsNext(activity, expectedNext);
            });
        });
    }

    private void copyShowsQueue(Intent next) {
        if (handoff == null) return;
        next.putExtra(ShowsWatchSession.EXTRA_ITEMS, handoff.getStringExtra(ShowsWatchSession.EXTRA_ITEMS));
        next.putExtra(ShowsWatchSession.EXTRA_LABEL, handoff.getStringExtra(ShowsWatchSession.EXTRA_LABEL));
        next.putExtra(ShowsWatchSession.EXTRA_EPISODIC, handoff.getBooleanExtra(ShowsWatchSession.EXTRA_EPISODIC, false));
        ShowsWatchSession.attachAlbum(next, handoff.getStringExtra(ShowsWatchSession.EXTRA_ALBUM_SESSION));
    }

    private void copyPlaybackSettings(Intent data) {
        if (player.getPlaybackParameters() != null)
            data.putExtra(DockPlayback.EXTRA_SPEED, player.getPlaybackParameters().speed);
        data.putExtra(DockPlayback.EXTRA_VOLUME, player.getVolume());
    }

    public void stop() {
        release(false);
    }

    // NativeMain recreates its native views when the accent changes. Keep this
    // handoff in memory only: source extras may include short-lived credentials.
    record RetainedPlayback(long account, Intent data) {}

    RetainedPlayback retainPlayback() {
        if (player == null || handoff == null || handoffAccount != ZeroChillSessionStore.accountEpoch()) return null;
        boolean play = (hostResumed ? player.getPlayWhenReady() : resumeAfterPause)
                && !competingPlayback && player.getPlayerError() == null
                && player.getPlaybackState() != Player.STATE_ENDED;
        Intent data = new Intent(handoff);
        copyPlaybackSettings(data);
        data.putExtra(PlayerActivity.EXTRA_START_POSITION, player.getCurrentPosition());
        data.putExtra(EXTRA_PLAY_WHEN_READY, play);
        return new RetainedPlayback(handoffAccount, data);
    }

    private void reopen() {
        if (player == null || mediaUrl == null || discardStalePlayback()) return;
        Class<?> target = DockPlayback.isGallery(handoff) ? BunkrGalleryActivity.class
                : reopenDetail ? VideoDetailActivity.class : PlayerActivity.class;
        Intent intent = new Intent(activity, target);
        if (handoff != null) intent.putExtras(handoff);
        intent.removeExtra(PlayerActivity.EXTRA_MINIMIZED);
        copyPlaybackSettings(intent);
        if (mediaUrl.startsWith("content:")) intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.putExtra(PlayerActivity.EXTRA_MEDIA_URL, mediaUrl);
        intent.putExtra(PlayerActivity.EXTRA_PAGE_URL, pageUrl);
        intent.putExtra(PlayerActivity.EXTRA_START_POSITION, player.getCurrentPosition());
        intent.putExtra(EXTRA_PLAY_WHEN_READY, player.getPlayWhenReady()
                && player.getPlaybackState() != Player.STATE_ENDED);
        if (showsPlayback) ShowsPlaybackOrientationPolicy.requireManualLandscapeFullscreen(intent);
        // Keep the active queue pinned through the expanded player's onCreate.
        String session = pinnedSession;
        pinnedSession = null;
        release(false);
        pinnedSession = session;
        host.reopenMiniPlayer(intent);
    }

    private void recordHistory(boolean ended) {
        if (player == null || pageUrl == null || pageUrl.trim().isEmpty() || DockPlayback.isGallery(handoff)
                || (handoff != null && handoffAccount != ZeroChillSessionStore.accountEpoch())) return;
        long position = Math.max(0L, player.getCurrentPosition());
        long duration = Math.max(0L, player.getDuration());
        boolean finished = ended || player.getPlaybackState() == Player.STATE_ENDED;
        NativeContentItem content = handoff == null || !handoff.hasExtra(OnlyFapVideoMetadata.EXTRA_CONTENT)
                ? null : OnlyFapVideoMetadata.fromIntent(handoff, pageUrl);
        PlaybackHistoryStore.record(activity,
                content != null ? content : OnlyFapVideoMetadata.basic(title, pageUrl, posterUrl),
                position, duration, finished, showsPlayback);

        // Match the two players' existing resume keys and thresholds. A later full
        // launch must not rewind to the point where playback was first minimized.
        String identity = reopenDetail ? pageUrl : mediaUrl;
        if (identity == null || identity.isEmpty()) return;
        String key = "position_" + Integer.toHexString(identity.hashCode());
        if (finished || (duration > 0L && position >= duration - 5_000L))
            activity.getSharedPreferences("player_positions", Activity.MODE_PRIVATE).edit().remove(key).apply();
        else if (position > 3_000L)
            activity.getSharedPreferences("player_positions", Activity.MODE_PRIVATE).edit().putLong(key, position).apply();
    }

    private void unpinSession() {
        if (pinnedSession != null) BunkrGallerySessionStore.unpin(pinnedSession);
        pinnedSession = null;
    }

    private void release(boolean replacing) {
        unpinSession();
        cancelPendingShowsResolution();
        handler.removeCallbacks(progressTicker);
        resumeAfterPause = false;
        // onPause already persisted the outgoing player. A later minimize from
        // that same page may carry a newer position than this suspended engine.
        if (!replacing || hostResumed) recordHistory(false);
        ExoPlayer previous = player;
        player = null;
        if (previous != null) previous.release();

        handoff = null;
        mediaUrl = null;
        pageUrl = null;
        title = null;
        posterUrl = null;
        userAgent = null;
        reopenDetail = false;
        showsPlayback = false;
        lastPercent = UNPUBLISHED_PROGRESS;
        lastAction = null;
        if (!replacing && dockPublished) {
            dockPublished = false;
            host.onMiniDock(null);
        }
    }
}
