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
        release(true);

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
            DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory();
            if (userAgent != null && !userAgent.isEmpty()) http.setUserAgent(userAgent);

            Map<String, String> headers = new HashMap<>();
            String referer = data.getStringExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER);
            String requestPage = referer == null || referer.isEmpty() ? pageUrl : referer;
            if (requestPage != null && !requestPage.isEmpty()) {
                headers.put("Referer", requestPage);
                Uri page = Uri.parse(requestPage);
                if (page.getScheme() != null && page.getHost() != null) {
                    headers.put("Origin", page.getScheme() + "://" + page.getHost());
                }
            }
            String cookies = data.getStringExtra(PlayerActivity.EXTRA_COOKIES);
            if (cookies != null && !cookies.isEmpty()) headers.put("Cookie", cookies);
            if (!headers.isEmpty()) http.setDefaultRequestProperties(headers);

            ExoPlayer current = new ExoPlayer.Builder(activity)
                    .setMediaSourceFactory(new DefaultMediaSourceFactory(activity)
                            .setDataSourceFactory(new DefaultDataSource.Factory(activity, http)))
                    .build();
            player = current;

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
        if (!hostResumed || competingPlayback || player == null) return;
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
        if (player == null) return;
        lastPercent = UNPUBLISHED_PROGRESS; // The dock clears its snapshot when the host pauses.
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
        if (!showsPlayback || !hostResumed || competingPlayback || player == null || nextTask != null) return;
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
                        || !Objects.equals(expectedPage, pageUrl)) return;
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
        data.putExtra(PlayerActivity.EXTRA_START_POSITION, player.getCurrentPosition());
        data.putExtra(EXTRA_PLAY_WHEN_READY, play);
        return new RetainedPlayback(handoffAccount, data);
    }

    private void reopen() {
        if (player == null || mediaUrl == null) return;
        Class<?> target = reopenDetail ? VideoDetailActivity.class : PlayerActivity.class;
        Intent intent = new Intent(activity, target);
        if (handoff != null) intent.putExtras(handoff);
        intent.removeExtra(PlayerActivity.EXTRA_MINIMIZED);
        intent.putExtra(PlayerActivity.EXTRA_MEDIA_URL, mediaUrl);
        intent.putExtra(PlayerActivity.EXTRA_PAGE_URL, pageUrl);
        intent.putExtra(PlayerActivity.EXTRA_START_POSITION, player.getCurrentPosition());
        intent.putExtra(EXTRA_PLAY_WHEN_READY, player.getPlayWhenReady()
                && player.getPlaybackState() != Player.STATE_ENDED);
        if (showsPlayback) ShowsPlaybackOrientationPolicy.requireManualLandscapeFullscreen(intent);
        release(false);
        host.reopenMiniPlayer(intent);
    }

    private void recordHistory(boolean ended) {
        if (player == null || pageUrl == null || pageUrl.trim().isEmpty()) return;
        PlaybackHistoryStore.record(
                activity,
                title,
                pageUrl,
                posterUrl,
                player.getCurrentPosition(),
                Math.max(0L, player.getDuration()),
                ended || player.getPlaybackState() == Player.STATE_ENDED,
                showsPlayback
        );
    }

    private void release(boolean replacing) {
        cancelPendingShowsResolution();
        handler.removeCallbacks(progressTicker);
        resumeAfterPause = false;
        recordHistory(false);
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
