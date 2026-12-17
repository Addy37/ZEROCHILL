package com.webapp.crazyshit;

import android.app.Application;
import android.content.Intent;

import androidx.media3.exoplayer.ExoPlayer;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class DockAppearanceHandoffTest {
    // Ten milliseconds of local 8-bit PCM silence, no network or media permissions.
    private static final String CLIP = "data:audio/wav;base64,"
            + "UklGRnQAAABXQVZFZm10IBAAAAABAAEAQB8AAEAfAAABAAgAZGF0YVAAAACAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgA==";

    @Test public void changingAccentKeepsCurrentPositionAndExplicitPause() {
        var host = BottomNavigationInsetsTest.createActivity();
        try {
            NativeMainActivity activity = host.get();
            ZeroChillBottomNavigationView nav = ReflectionHelpers.getField(activity, "bottomNavigation");
            nav.selectSquareTab(0);
            NativeMiniPlayer mini = ReflectionHelpers.getField(activity, "miniPlayer");
            mini.start(new Intent().putExtra(PlayerActivity.EXTRA_MEDIA_URL, CLIP)
                    .putExtra(VideoDetailActivity.EXTRA_SHOWS_ORIGIN, true)
                    .putExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, true));
            ExoPlayer player = ReflectionHelpers.getField(mini, "player");
            assertTrue(player.getPlayWhenReady());
            mini.onPause();
            assertFalse(player.getPlayWhenReady());
            assertTrue(mini.retainPlayback().data().getBooleanExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, false));
            mini.onResume();
            player.seekTo(6L);
            DockItem item = ReflectionHelpers.getField(nav, "currentItem");
            nav.dispatchDockAction(item, item.click);
            assertFalse(player.getPlayWhenReady());
            assertNull(activity.onRetainNonConfigurationInstance());

            AppearanceTheme.setAccent(activity, AppearanceTheme.Accent.PURPLE);
            host.recreate();
            NativeMiniPlayer replacement = ReflectionHelpers.getField(host.get(), "miniPlayer");
            assertFalse(mini.isVisible());
            assertTrue(replacement.isVisible());
            Intent restored = ReflectionHelpers.getField(replacement, "handoff");
            assertEquals(6L, restored.getLongExtra(PlayerActivity.EXTRA_START_POSITION, -1));
            assertTrue(restored.getBooleanExtra(VideoDetailActivity.EXTRA_SHOWS_ORIGIN, false));
            assertFalse(restored.getBooleanExtra(NativeMiniPlayer.EXTRA_PLAY_WHEN_READY, true));
            assertFalse(ReflectionHelpers.<ExoPlayer>getField(replacement, "player").getPlayWhenReady());
            ReflectionHelpers.setField(replacement, "handoffAccount", ZeroChillSessionStore.accountEpoch() - 1);
            assertNull(replacement.retainPlayback());
        } finally {
            host.pause().stop().destroy();
        }
    }
}
