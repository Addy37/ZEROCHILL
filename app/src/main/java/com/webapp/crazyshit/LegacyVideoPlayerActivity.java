package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import android.widget.SeekBar;
import android.widget.TextView;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.util.VLCVideoLayout;

import java.util.Locale;

/**
 * Isolated software-capable player for legacy Bunkr containers.
 * This activity never replaces Media3 for ordinary media or changes gallery sessions.
 */
public final class LegacyVideoPlayerActivity extends Activity {
    private static final String EXTRA_MEDIA = "legacy_media";
    private static final String EXTRA_REFERER = "legacy_referer";
    private static final String EXTRA_PAGE = "legacy_page";
    private static final String STATE_TIME = "legacy_time";
    private static final String STATE_PLAYING = "legacy_playing";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";

    private LibVLC libVlc;
    private MediaPlayer vlcPlayer;
    private VLCVideoLayout videoLayout;
    private FullscreenVideoGestures seekGestures;
    private TextView stateText;
    private ImageButton playButton;
    private TextView timeText;
    private SeekBar seekBar;
    private long resumeAtMs;
    private boolean playOnStart = true;
    private boolean seeking;
    private boolean active;
    private boolean resumed;
    private boolean playbackActive;
    private boolean pauseAfterStart;
    private boolean reachedEnd;
    private String mediaUrl;
    private boolean viewBuffering = true;
    private boolean viewOutput;
    private final ForegroundVideoViews communityViews = new ForegroundVideoViews(this);
    private TextView communityViewLabel;
    private String referer;

    static LibVLC createDecoder(Context context) {
        // LibVLC appends audio and display defaults to its option list.
        return new LibVLC(context);
    }

    static Intent intent(Context context, String pageUrl, String mediaUrl, String requestReferer) {
        return new Intent(context, LegacyVideoPlayerActivity.class)
                .putExtra(EXTRA_PAGE, pageUrl)
                .putExtra(EXTRA_MEDIA, mediaUrl)
                .putExtra(EXTRA_REFERER, requestReferer);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        mediaUrl = getIntent().getStringExtra(EXTRA_MEDIA);
        referer = getIntent().getStringExtra(EXTRA_REFERER);
        String page = getIntent().getStringExtra(EXTRA_PAGE);
        if (!LegacyVideoFormatSupport.validHttpsMedia(mediaUrl)
                || !BunkrRepository.isBunkrUrl(page)) {
            finish();
            return;
        }
        if (state != null) {
            resumeAtMs = state.getLong(STATE_TIME, 0L);
            playOnStart = state.getBoolean(STATE_PLAYING, true);
        }
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        videoLayout = new VLCVideoLayout(this);
        root.addView(videoLayout, new FrameLayout.LayoutParams(-1, -1));
        seekGestures = new FullscreenVideoGestures(root, this::seekVideoBy,
                () -> active && vlcPlayer != null && !seeking);
        root.setOnTouchListener(seekGestures);

        int accent = AppearanceTheme.accent(this);
        ImageButton close = watchButton(R.drawable.ic_more_close, "Close viewer", Color.WHITE);
        FrameLayout.LayoutParams closeParams = new FrameLayout.LayoutParams(dp(44), dp(44),
                Gravity.TOP | Gravity.START);
        closeParams.setMargins(dp(12), dp(8), dp(12), 0);
        root.addView(close, closeParams);

        communityViewLabel = label("", 12);
        communityViewLabel.setBackground(OnlyFapViewerChrome.watchGlass(this, 18));
        communityViewLabel.setPadding(dp(12), 0, dp(12), 0);
        FrameLayout.LayoutParams viewParams = new FrameLayout.LayoutParams(-2, dp(34), Gravity.TOP | Gravity.END);
        viewParams.setMargins(0, dp(12), dp(12), 0);
        root.addView(communityViewLabel, viewParams);
        updateCommunityViewLabel();
        close.setOnClickListener(v -> finish());

        stateText = label("Opening video…", 14);
        stateText.setBackground(OnlyFapViewerChrome.watchGlass(this, 20));
        stateText.setPadding(dp(16), 0, dp(16), 0);
        root.addView(stateText, new FrameLayout.LayoutParams(-2, dp(48), Gravity.CENTER));

        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(dp(4), 0, dp(12), 0);
        controls.setBackground(OnlyFapViewerChrome.watchGlass(this, 20));
        FrameLayout.LayoutParams controlParams = new FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM);
        controlParams.setMargins(dp(12), 0, dp(12), dp(8));
        root.addView(controls, controlParams);

        playButton = watchButton(R.drawable.ic_player_pause, "Pause video", accent);
        controls.addView(playButton, new LinearLayout.LayoutParams(dp(44), -1));
        playButton.setOnClickListener(v -> {
            if (vlcPlayer == null) return;
            if (vlcPlayer.isPlaying()) {
                playOnStart = false;
                syncPlaybackScreen();
                vlcPlayer.pause();
            } else {
                playOnStart = true;
                if (reachedEnd) { communityViews.seek(); vlcPlayer.setTime(0L); reachedEnd = false; }
                vlcPlayer.play();
            }
            updatePlayButton();
        });

        seekBar = new SeekBar(this);
        seekBar.setContentDescription("Video position");
        seekBar.setMax(1000);
        seekBar.setEnabled(false);
        seekBar.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        seekBar.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        controls.addView(seekBar, new LinearLayout.LayoutParams(0, -1, 1f));

        timeText = label("0:00 / 0:00", 11);
        timeText.setTypeface(android.graphics.Typeface.MONOSPACE);
        controls.addView(timeText, new LinearLayout.LayoutParams(-2, -1));
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            closeParams.setMargins(dp(12) + safe.left, dp(8) + safe.top, dp(12) + safe.right, 0);
            close.setLayoutParams(closeParams);
            controlParams.setMargins(dp(12) + safe.left, 0, dp(12) + safe.right, dp(8) + safe.bottom);
            controls.setLayoutParams(controlParams);
            return insets;
        });
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (vlcPlayer != null) {
                    long length = vlcPlayer.getLength();
                    if (length > 0L && vlcPlayer.isSeekable()) {
                        communityViews.seek();
                        vlcPlayer.setTime(length * bar.getProgress() / 1000L);
                    }
                }
                seeking = false;
            }
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) { }
        });
        setContentView(root);
    }

    @Override protected void onStart() {
        super.onStart();
        active = true;
        if (videoLayout != null) videoLayout.post(() -> {
            if (active && !isFinishing() && !isDestroyed() && vlcPlayer == null) startPlayback();
        });
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        syncPlaybackScreen();
        communityViews.setForeground(true);
    }

    @Override protected void onPause() {
        resumed = false;
        syncPlaybackScreen();
        communityViews.setForeground(false);
        super.onPause();
    }

    void playbackScreenEvent(int type) {
        if (type == MediaPlayer.Event.Opening || type == MediaPlayer.Event.Buffering
                || type == MediaPlayer.Event.Playing) playbackActive = true;
        else if (type == MediaPlayer.Event.Paused || type == MediaPlayer.Event.Stopped
                || type == MediaPlayer.Event.EndReached || type == MediaPlayer.Event.EncounteredError)
            playbackActive = false;
        else return;
        syncPlaybackScreen();
    }

    private void syncPlaybackScreen() {
        // VLC briefly plays to seek a restored, explicitly paused session.
        if (videoLayout != null) PlaybackScreen.setAwake(videoLayout,
                resumed && active && playbackActive && playOnStart && !pauseAfterStart && !reachedEnd);
    }

    private void updateCommunityViewLabel() {
        String label = ZeroChillSocialRepository.videoViewsLabel(getIntent().getStringExtra(EXTRA_PAGE));
        communityViewLabel.setText(label);
        communityViewLabel.setVisibility(label.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void startPlayback() {
        try {
            libVlc = createDecoder(this);
            MediaPlayer started = new MediaPlayer(libVlc);
            vlcPlayer = started;
            started.attachViews(videoLayout, null, false, false);
            viewBuffering = true;
            viewOutput = false;
            communityViews.bindSource(getIntent().getStringExtra(EXTRA_PAGE),
                    () -> active && viewOutput && videoLayout.isShown() && !seeking,
                    () -> !viewBuffering && !reachedEnd && !pauseAfterStart && started.isPlaying(),
                    started::getTime, started::getRate, this::updateCommunityViewLabel);
            started.setEventListener(event -> {
                int type = event.type;
                boolean buffering = type == MediaPlayer.Event.Buffering && event.getBuffering() < 100f;
                boolean videoOutput = type == MediaPlayer.Event.Vout && event.getVoutCount() > 0;
                runOnUiThread(() -> {
                if (vlcPlayer != started || isFinishing()) return;
                playbackScreenEvent(type);
                if (type == MediaPlayer.Event.Vout) {
                    viewOutput = videoOutput;
                    communityViews.signal();
                } else if (type == MediaPlayer.Event.Buffering) {
                    viewBuffering = buffering;
                    communityViews.signal();
                } else if (type == MediaPlayer.Event.Playing) {
                    viewBuffering = false;
                    if (resumeAtMs > 0L) {
                        communityViews.seek();
                        started.setTime(resumeAtMs);
                        resumeAtMs = 0L;
                    }
                    stateText.setVisibility(View.GONE);
                    if (pauseAfterStart) {
                        pauseAfterStart = false;
                        started.pause();
                    }
                    updatePlayButton();
                    communityViews.signal();
                } else if (type == MediaPlayer.Event.TimeChanged
                        || type == MediaPlayer.Event.LengthChanged) {
                    updateSeek();
                } else if (type == MediaPlayer.Event.Paused) {
                    communityViews.signal();
                    updatePlayButton();
                } else if (type == MediaPlayer.Event.EndReached) {
                    communityViews.ended();
                    playOnStart = false;
                    reachedEnd = true;
                    updatePlayButton();
                } else if (type == MediaPlayer.Event.EncounteredError) {
                    communityViews.signal();
                    playOnStart = false;
                    stateText.setText("This video could not play. Go back to the gallery to retry.");
                    stateText.setVisibility(View.VISIBLE);
                    updatePlayButton();
                }
                });
            });
            Media media = new Media(libVlc, Uri.parse(mediaUrl));
            media.setHWDecoderEnabled(true, false);
            media.addOption(":http-user-agent=" + USER_AGENT);
            if (referer != null && LegacyVideoFormatSupport.validHttpsMedia(referer)) {
                media.addOption(":http-referrer=" + referer);
            }
            started.setMedia(media);
            media.release();
            // Parse and seek before restoring a paused session.
            pauseAfterStart = !playOnStart;
            started.play();
        } catch (RuntimeException | LinkageError failure) {
            releasePlayer();
            stateText.setText("Legacy playback isn't available on this device.");
            stateText.setVisibility(View.VISIBLE);
        }
    }

    private void updatePlayButton() {
        boolean playing = vlcPlayer != null && vlcPlayer.isPlaying() && !reachedEnd;
        playButton.setImageResource(playing ? R.drawable.ic_player_pause : R.drawable.ic_player_play);
        playButton.setContentDescription(reachedEnd ? "Replay video" : playing ? "Pause video" : "Play video");
    }

    private boolean seekVideoBy(long delta) {
        MediaPlayer current = vlcPlayer;
        if (current == null || !current.isSeekable()) return false;
        long duration = current.getLength();
        if (duration <= 0L) return false;
        long position = Math.max(0L, current.getTime());
        long target = FullscreenVideoGestures.clampedPosition(position, duration, delta);
        if (target != position) {
            communityViews.seek();
            current.setTime(target);
            reachedEnd = target == duration;
        }
        return true;
    }

    private void updateSeek() {
        if (vlcPlayer == null) return;
        long length = Math.max(0L, vlcPlayer.getLength());
        long current = Math.max(0L, vlcPlayer.getTime());
        if (!seeking) seekBar.setProgress(length > 0L
                ? (int) Math.min(1000L, current * 1000L / length) : 0);
        seekBar.setEnabled(length > 0L && vlcPlayer.isSeekable());
        timeText.setText(format(current) + " / " + format(length));
    }

    private static String format(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        return String.format(Locale.US, "%d:%02d", sec / 60L, sec % 60L);
    }

    private ImageButton watchButton(int icon, String description, int tint) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(icon);
        button.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        button.setPadding(dp(12), dp(12), dp(12), dp(12));
        button.setColorFilter(tint);
        button.setBackground(OnlyFapViewerChrome.watchGlass(this, 24));
        button.setContentDescription(description);
        ZeroChillMotion.installPressFeedback(button);
        return button;
    }

    private TextView label(String text, int sp) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.WHITE);
        view.setTextSize(sp);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    private long savedPlaybackTime() {
        // Another recreation can interrupt startup before VLC applies the restored seek.
        if (resumeAtMs > 0L || vlcPlayer == null) return Math.max(0L, resumeAtMs);
        return Math.max(0L, vlcPlayer.getTime());
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLong(STATE_TIME, savedPlaybackTime());
        state.putBoolean(STATE_PLAYING, playOnStart && (vlcPlayer == null || vlcPlayer.isPlaying()));
        super.onSaveInstanceState(state);
    }

    @Override protected void onStop() {
        active = false;
        if (vlcPlayer != null) {
            resumeAtMs = savedPlaybackTime();
            playOnStart = playOnStart && vlcPlayer.isPlaying();
        }
        releasePlayer();
        super.onStop();
    }

    private void releasePlayer() {
        playbackActive = false;
        syncPlaybackScreen();
        communityViews.unbind();
        if (seekGestures != null) seekGestures.cancel();
        if (vlcPlayer != null) {
            MediaPlayer old = vlcPlayer;
            vlcPlayer = null;
            old.setEventListener(null);
            old.stop();
            old.detachViews();
            old.release();
        }
        if (libVlc != null) {
            libVlc.release();
            libVlc = null;
        }
    }
}
