package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Menu;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.media3.common.Player;
import com.bumptech.glide.Glide;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;

/** Offline input host. The dock, Media3 session, control sheet and Appearance are production code. */
@androidx.media3.common.util.UnstableApi
public final class DockToolkitActivity extends Activity implements NativeMiniPlayer.Host {
    private static final String TAG = "DockToolkit";
    private static final String THEME = "Summit";
    private ZeroChillBottomNavigationView nav;
    private LiveDock dock;
    private NativeMiniPlayer mini;
    private PlayerJourney journey;
    private WelcomeJourney welcome;
    private Player playback;
    private long pausedAt = -1;
    private boolean ready, undone;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Only the offline toolkit package has this activity. Keep repeated runs deterministic.
        if (getIntent().getBooleanExtra("fresh", false) && state == null) {
            DockTheme.defaults().apply(this);
            DockTheme.delete(this, THEME);
        }
        ZeroChillUi.applySystemBars(this);
        FrostedNavigationLayout shell = new FrostedNavigationLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        FrameLayout scene = new FrameLayout(this);
        shell.addView(scene, new LinearLayout.LayoutParams(-1, 0, 1f));
        ImageView backdrop = new ImageView(this);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        scene.addView(backdrop);
        LinearLayout triggers = new LinearLayout(this);
        int pad = BrowseUi.dp(this, 24);
        triggers.setPadding(pad, pad, pad, 0);
        if (getIntent().getBooleanExtra("welcome", false)) {
            welcome = new WelcomeJourney(this, triggers);
        } else if (getIntent().getBooleanExtra("player", false)) {
            journey = new PlayerJourney(this);
        } else {
            triggers.addView(BrowseUi.action(this, "Save clip", "Save clip", v ->
                    LiveDock.confirm(this, "Saved to Favorites", () -> undone = true)));
            triggers.addView(BrowseUi.action(this, "Queue download", "Queue download", v ->
                    dock.download(new DockItem("Downloading · 64%", 64, "Cancel",
                            () -> dock.download(null, 0, false), null, null, null, null), 1L, false)));
        }
        scene.addView(triggers, new FrameLayout.LayoutParams(-1, -2));

        nav = new ZeroChillBottomNavigationView(this);
        String[] labels = {"Shows", "ShitTok", "OnlyFap", "Library"};
        for (int i = 0; i < labels.length; i++)
            nav.getMenu().add(Menu.NONE, ZeroChillBottomNavigationView.PAGE_NAV_IDS[i], i, labels[i]);
        nav.setOnItemSelectedListener(item -> { nav.setPagerPosition(item.getOrder()); return true; });
        shell.addView(nav, new LinearLayout.LayoutParams(-1, BrowseUi.dp(this, 61)));
        shell.setFrostedNavigationView(nav);
        nav.reapplyCurrentGeometry();
        DownloadProgressStrip transfers = new DownloadProgressStrip(this, nav, () -> true);
        dock = new LiveDock(this, nav, transfers, () -> {});
        transfers.attach(dock);
        mini = new NativeMiniPlayer(this, this);
        setContentView(shell);

        new Thread(() -> {
            try {
                File cover = new File(getCacheDir(), "dock-cover.png");
                if (!cover.isFile()) Files.write(cover.toPath(), ShowsJourney.cover(4));
                if (journey != null) journey.prepare(cover);
                nav.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Glide.with(this).load(cover).into(backdrop);
                    if (journey != null) journey.bind(triggers);
                    else if (welcome == null) play(Uri.fromFile(cover).toString());
                });
            } catch (IOException e) { throw new AssertionError(e); }
        }, "DockArtwork").start();
    }

    private void play(String poster) {
        mini.start(new Intent().putExtra(PlayerActivity.EXTRA_MEDIA_URL, "file:///android_asset/glass-probe.mp4")
                .putExtra(PlayerActivity.EXTRA_TITLE, "Alpine passage")
                .putExtra(VideoDetailActivity.EXTRA_POSTER_URL, poster));
        // Keep the two-second local Debug clip active long enough for a real Pause tap.
        try {
            Field field = NativeMiniPlayer.class.getDeclaredField("player");
            field.setAccessible(true);
            playback = (Player) field.get(mini);
            playback.setVolume(0f);
            playback.setRepeatMode(Player.REPEAT_MODE_ONE);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    @Override public void onMiniDock(DockItem item) {
        dock.player(item);
        if (journey != null) return;
        if (!ready && item != null && item.playing && item.percent > 0) {
            ready = true;
            // Derive the swipe centre from the measured activity row, including real system insets.
            nav.postDelayed(() -> {
                int[] origin = new int[2];
                nav.getLocationOnScreen(origin);
                int height = getWindowManager().getCurrentWindowMetrics().getBounds().height();
                int y = Math.round(100f * (origin[1] + nav.downloadExtensionHeight() / 2f) / height);
                Log.i(TAG, "Media3 playing rowY=" + y);
            }, 550);
        }
    }

    @Override public void reopenMiniPlayer(Intent intent) {
        if (journey != null) journey.reopen(intent);
        else startActivity(intent);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (journey != null && request == PlayerJourney.REQUEST && result == RESULT_OK) {
            Intent payload = DockPlayback.take(data);
            if (payload == null || DockPlayback.take(data) != null) throw new AssertionError("Playback ticket");
            nav.setPagerPosition(DockPlayback.destination(payload) - MainPagerAdapter.PAGE_SERIES);
            mini.start(payload);
            journey.observeDock(payload, mini);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        dock.resume();
        mini.onResume();
        if (journey != null || welcome != null) return;
        cache(true);
        if (undone) Log.i(TAG, "PASS undo");
        if (pausedAt >= 0 && !playback.getPlayWhenReady()
                && Math.abs(playback.getCurrentPosition() - pausedAt) < 80) {
            Log.i(TAG, "PASS paused return");
        }
        DockTheme current = DockTheme.read(this);
        DockTheme saved = DockTheme.saved(this).get(THEME);
        if (current.getStyle() == DockStyle.NEON && saved != null && saved.getStyle() == DockStyle.NEON
                && current.getAccent() == saved.getAccent())
            Log.i(TAG, "PASS applied and saved");
    }

    private void cache(boolean paused) {
        dock.cache(new DockItem("Smart Cache · 37 of 64", 58, paused ? "Resume" : "Pause",
                () -> cache(!paused), "Stop", () -> dock.cache(null, false, false), null, null), true, false);
    }

    @Override protected void onPause() {
        if (playback != null && !playback.getPlayWhenReady()) pausedAt = playback.getCurrentPosition();
        mini.onPause();
        dock.pause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (welcome != null) welcome.close();
        mini.stop();
        dock.close();
        super.onDestroy();
    }
}
