package com.webapp.crazyshit;

import android.os.SystemClock;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.HttpDataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.UUID;

/** Local, opt-in, bounded process history. Never records raw URLs, titles, headers or exception messages. */
final class PlaybackFailureHistory {
    enum Event {
        FEED_PLAYER_ERROR(true), FEED_RETRY_STARTED(true), FEED_RETRY_RESOLVED(true),
        FEED_RETRY_FAILED(true), FEED_RETRY_STALE(true), FEED_FINAL_FAILURE(true),
        FEED_SWIPE_BEGIN(false), FEED_SWIPE_COMMIT(false), FEED_SWIPE_CANCEL(false),
        FEED_SWIPE_HANDOFF(false), FEED_SWIPE_HANDOFF_REJECTED(true),
        FEED_GALLERY_RETURN(false), FEED_RETURN_WATCH_FINISHED(false), FEED_RETURN_WATCH_TIMEOUT(true),
        FEED_SWIPE_SNAPSHOT_MISSING(true), FEED_SWIPE_SNAPSHOT_INSTALLED(false),
        FEED_SWIPE_SNAPSHOT_CLEARED(false), FEED_GALLERY_HOST_PAUSE(false),
        CREATOR_GRID_TAP(false), ALBUM_GRID_TAP(false), GRID_OPEN_BLOCKED(true),
        GRID_VIEWER_LAUNCHED(false), CREATOR_VIEWER_OPEN(false), ALBUM_VIEWER_OPEN(false),
        GALLERY_SESSION_MISMATCH(true), GALLERY_SELECTION_MISSING(true),
        GALLERY_CACHED_STREAM(false), GALLERY_FRESH_LOOKUP(false),
        GALLERY_LOOKUP_ALREADY_PENDING(true), GALLERY_FRESH_RESOLVED(false),
        GALLERY_RESOLVE_FAILED(true), GALLERY_PLAYER_ERROR(true),
        RECOVERY_REQUEST(true), RECOVERY_DENIED(true), RECOVERY_EXHAUSTED(true),
        RECOVERY_STALE(true), RECOVERY_FAILED(true), RECOVERY_RESOLVED(true);

        final boolean failure;
        Event(boolean failure) { this.failure = failure; }
    }

    static final class History {
        private final int limit;
        private final ArrayDeque<String> failures = new ArrayDeque<>();
        private final ArrayDeque<String> navigation = new ArrayDeque<>();
        History(int limit) { this.limit = Math.max(1, limit); }
        synchronized void add(Event event, String line) {
            ArrayDeque<String> target = event.failure ? failures : navigation;
            if (target.size() >= limit) target.removeFirst();
            target.addLast(line);
        }
        synchronized String report() {
            return "Failures and recovery (" + failures.size() + "):\n" + String.join("\n", failures)
                    + "\nNavigation and resolution (" + navigation.size() + "):\n" + String.join("\n", navigation);
        }
    }

    private static final History HISTORY = new History(80);
    private static final String SALT = UUID.randomUUID().toString();

    private PlaybackFailureHistory() {}

    static void record(Event event, String page, String media, Player player, Throwable error) {
        switch (event) {
            case FEED_SWIPE_HANDOFF_REJECTED, FEED_RETURN_WATCH_TIMEOUT ->
                    ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.NAVIGATION, ZeroChillDiagnostics.Event.HANDOFF_REJECTED);
            case GALLERY_SESSION_MISMATCH -> ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.NAVIGATION, ZeroChillDiagnostics.Event.SESSION_MISMATCH);
            case GALLERY_SELECTION_MISSING -> ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.NAVIGATION, ZeroChillDiagnostics.Event.MISSING_SELECTION);
            case GRID_OPEN_BLOCKED -> ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.NAVIGATION, ZeroChillDiagnostics.Event.BLOCKED);
            default -> { }
        }
        if (!ShitTokPoolDiagnostics.isEnabled()) return;
        try {
            int state = player == null ? -1 : player.getPlaybackState();
            long buffered = player == null ? -1 : player.getTotalBufferedDuration();
            boolean playing = player != null && player.isPlaying();
            boolean wantsPlay = player != null && player.getPlayWhenReady();
            int code = error instanceof PlaybackException ? ((PlaybackException) error).errorCode : -1;
            int http = -1;
            String cause = "none";
            Throwable cursor = error;
            for (int depth = 0; cursor != null && depth < 8; depth++, cursor = cursor.getCause()) {
                if (cursor instanceof HttpDataSource.InvalidResponseCodeException) {
                    http = ((HttpDataSource.InvalidResponseCodeException) cursor).responseCode;
                    cause = "http";
                    break;
                }
                if (cursor instanceof java.net.SocketTimeoutException) cause = "timeout";
                else if (cursor instanceof java.net.UnknownHostException) cause = "dns";
                else if (cursor instanceof javax.net.ssl.SSLException) cause = "tls";
                else if ("none".equals(cause)) cause = cursor instanceof java.io.IOException ? "io" : "other";
            }
            String mode = event.name().startsWith("FEED_") ? ShitTokPoolDiagnostics.failureMode() : "n/a";
            HISTORY.add(event, SystemClock.elapsedRealtime() + " " + event.name()
                    + " item=" + token(page) + " source=" + GalleryDiagnostics.hostLabel(page)
                    + " media=" + GalleryDiagnostics.hostLabel(media) + " mode=" + mode
                    + " state=" + state + " bufferedMs=" + buffered
                    + " playing=" + playing + " playWhenReady=" + wantsPlay
                    + " media3=" + code + " http=" + http + " cause=" + cause
                    + (code == PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK
                            ? " runtimeSite=" + runtimeSite(error) : ""));
        } catch (RuntimeException ignored) {
            // A diagnostic must never interfere with playback or navigation.
        }
    }

    static String token(String url) {
        if (url == null || url.isEmpty()) return "none";
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest((SALT + url).getBytes(StandardCharsets.UTF_8));
            return Long.toHexString(java.nio.ByteBuffer.wrap(hash).getLong());
        } catch (java.security.NoSuchAlgorithmException ignored) { return "unknown"; }
    }

    static String report() { return HISTORY.report(); }

    static String runtimeSite(Throwable error) {
        if (error == null) return "none";
        Throwable root = error;
        for (int i = 0; i < 8 && root.getCause() != null && root.getCause() != root; i++)
            root = root.getCause();
        String name = root.getClass().getName();
        StringBuilder result = new StringBuilder(safeSymbol(name) ? name : "other");
        int count = 0;
        for (StackTraceElement frame : root.getStackTrace()) {
            String type = frame.getClassName();
            if (!(type.startsWith("androidx.media3.") || type.startsWith("android.")
                    || type.startsWith("com.webapp.crazyshit.") || type.startsWith("com.google.common.base."))) continue;
            String method = frame.getMethodName();
            if (!safeSymbol(type) || !safeSymbol(method)) continue;
            result.append('@').append(type).append('.').append(method).append(':').append(frame.getLineNumber());
            if (++count == 3) break;
        }
        return result.toString();
    }

    private static boolean safeSymbol(String value) {
        return value != null && value.length() <= 180 && value.matches("[A-Za-z0-9_.$<>]+");
    }
}
