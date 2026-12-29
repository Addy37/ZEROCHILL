package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;

import androidx.media3.common.Player;

/** Let Android keep the visible surface awake only while its owner is playing. */
final class PlaybackScreen implements Player.Listener, SharedPreferences.OnSharedPreferenceChangeListener {
    private Player player;
    private View surface;

    void bind(View target, Player next) {
        clear();
        if (target == null || next == null) return;
        player = next;
        surface = target;
        player.addListener(this);
        preferences().registerOnSharedPreferenceChangeListener(this);
        PlaybackQuality.apply(surface.getContext(), player, false);
        update(surface, player);
    }

    @Override public void onEvents(Player source, Player.Events events) {
        if (source != player) return;
        update(surface, source);
        if (events.contains(Player.EVENT_TRACKS_CHANGED))
            PlaybackQuality.apply(surface.getContext(), source, false);
    }

    private SharedPreferences preferences() {
        return surface.getContext().getSharedPreferences("app_prefs", Context.MODE_PRIVATE);
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (player != null && PlaybackQuality.KEY.equals(key))
            PlaybackQuality.apply(surface.getContext(), player, false);
    }

    void clear() {
        if (player != null) player.removeListener(this);
        if (surface != null) {
            preferences().unregisterOnSharedPreferenceChangeListener(this);
            update(surface, null);
        }
        player = null;
        surface = null;
    }

    static void update(View target, Player owner) {
        boolean active = owner != null && owner.getPlayWhenReady() && owner.getPlayerError() == null
                && owner.getPlaybackSuppressionReason() == Player.PLAYBACK_SUPPRESSION_REASON_NONE
                && (owner.getPlaybackState() == Player.STATE_READY || owner.getPlaybackState() == Player.STATE_BUFFERING);
        setAwake(target, active);
    }

    static void setAwake(View target, boolean active) {
        if (target.getKeepScreenOn() == active) return;
        target.setKeepScreenOn(active);
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.PLAYBACK,
                ZeroChillDiagnostics.Event.SCREEN_AWAKE, SmartCacheDiagnostics.Provider.UNKNOWN, active ? 1 : 0);
    }
}
