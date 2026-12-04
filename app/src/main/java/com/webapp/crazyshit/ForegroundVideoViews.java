package com.webapp.crazyshit;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;

import androidx.media3.common.Player;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;

/** Attach only to the visible playback owner. All player and lifecycle callbacks run on main. */
final class ForegroundVideoViews {
    private static final long SAMPLE_MS = 500L;

    private final Activity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ForegroundPlaybackTime time = new ForegroundPlaybackTime();
    private final Runnable tick = this::tick;
    private final ViewTreeObserver.OnWindowFocusChangeListener focus = focused -> signal();
    private final Player.Listener listener = new Player.Listener() {
        @Override public void onRenderedFirstFrame() {
            rendered = true;
            signal();
        }

        @Override public void onEvents(Player source, Player.Events events) {
            if (events.containsAny(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) time.interrupt();
            if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)
                    && source.getPlaybackState() == Player.STATE_ENDED) ended();
            if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) signal();
        }
    };

    private String key = "";
    private Player player;
    private View decor;
    private ViewTreeObserver tree;
    private BooleanSupplier visible;
    private BooleanSupplier playing;
    private LongSupplier position;
    private DoubleSupplier speed;
    private Runnable unobserve;
    private boolean foreground;
    private boolean rendered;
    private boolean submitted;
    private long epoch = -1L;
    private long utcDay = Long.MIN_VALUE;

    ForegroundVideoViews(Activity activity) { this.activity = activity; }

    void bind(String page, Player player, BooleanSupplier visible, Runnable onCountChanged) {
        if (!bindSource(page, () -> rendered && visible.getAsBoolean(), player::isPlaying,
                player::getCurrentPosition, () -> player.getPlaybackParameters().speed, onCountChanged)) return;
        // A ShitTok lease may already be playing when its visible holder adopts it.
        rendered = player.isPlaying();
        this.player = player;
        player.addListener(listener);
        signal();
    }

    boolean bindSource(String page, BooleanSupplier visible, BooleanSupplier playing,
                       LongSupplier position, DoubleSupplier speed, Runnable onCountChanged) {
        unbind();
        if (!BuildConfig.ZEROCHILL_V7_TRAFFIC || !ZeroChillAccountRepository.isConfigured()) return false;
        key = ZeroChillSocialRepository.videoViewKey(page);
        if (key.isEmpty()) return false;
        this.visible = visible;
        this.playing = playing;
        this.position = position;
        this.speed = speed;
        decor = activity.getWindow().getDecorView();
        tree = decor.getViewTreeObserver();
        tree.addOnWindowFocusChangeListener(focus);
        if (onCountChanged != null) unobserve = ZeroChillSocialRepository.observeVideoViews(key, onCountChanged);
        signal();
        return true;
    }

    void setForeground(boolean active) {
        foreground = active;
        signal();
    }

    /** Native decoder state changes call this. A seek additionally interrupts the sample window. */
    void signal() {
        handler.removeCallbacks(tick);
        if (!canSample()) {
            time.interrupt();
            return;
        }
        tick();
    }

    void seek() { time.interrupt(); }

    void ended() {
        if (hasForegroundWindow() && visible.getAsBoolean()) recordProgress();
        time.interrupt();
    }

    private boolean hasForegroundWindow() {
        return !key.isEmpty() && foreground && decor.hasWindowFocus()
                && decor.getWindowVisibility() == View.VISIBLE && !activity.isInPictureInPictureMode()
                && !activity.isFinishing();
    }

    private boolean canSample() {
        return hasForegroundWindow() && playing.getAsBoolean();
    }

    private void tick() {
        if (!canSample()) {
            time.interrupt();
            return;
        }
        if (visible.getAsBoolean()) recordProgress();
        else time.interrupt();
        handler.postDelayed(tick, SAMPLE_MS);
    }

    private void recordProgress() {
        // UTC epoch days are cheap to compare, and sessions can change while the same clip is open.
        long day = Math.floorDiv(System.currentTimeMillis(), 86_400_000L);
        long currentEpoch = ZeroChillSessionStore.videoViewEpoch();
        if (day != utcDay || currentEpoch != epoch) {
            utcDay = day;
            epoch = currentEpoch;
            submitted = false;
            time.reset();
        }
        if (!submitted) {
            time.sample(SystemClock.elapsedRealtime(), position.getAsLong(), (float) speed.getAsDouble());
            if (time.qualified()) {
                submitted = true;
                ZeroChillVideoViewQueue.record(activity, key, LocalDate.ofEpochDay(day), epoch);
            }
        }
    }

    void unbind() {
        handler.removeCallbacks(tick);
        if (player != null) player.removeListener(listener);
        if (tree != null) {
            if (tree.isAlive()) tree.removeOnWindowFocusChangeListener(focus);
            else decor.getViewTreeObserver().removeOnWindowFocusChangeListener(focus);
        }
        if (unobserve != null) unobserve.run();
        key = "";
        player = null;
        tree = null;
        decor = null;
        unobserve = null;
        rendered = false;
        utcDay = Long.MIN_VALUE;
        time.reset();
    }
}
