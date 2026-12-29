package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.exoplayer.ExoPlayer;

/** Cap adaptive video without reloading playback, replacing a URL or touching download quality. */
final class PlaybackQuality {
    static final String KEY = "video_quality_limit";
    private static final int[] HEIGHTS = {0, 720, 480, 360};
    private static final String[] LABELS = {"Auto", "Up to 720p", "Up to 480p", "Up to 360p"};

    private PlaybackQuality() { }

    private static int selected(Context context) {
        int choice = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).getInt(KEY, 0);
        return choice >= 0 && choice < HEIGHTS.length ? choice : 0;
    }

    static String label(Context context) {
        return LABELS[selected(context)];
    }

    static void choose(Activity activity, Runnable update) {
        new ZeroChillDialog.Builder(activity).bottom()
                .setTitle("Video quality")
                .setSingleChoiceItems(LABELS, selected(activity), (dialog, which) -> {
                    activity.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                            .edit().putInt(KEY, which).apply();
                    ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.PLAYBACK,
                            ZeroChillDiagnostics.Event.QUALITY_LIMIT, HEIGHTS[which]);
                    dialog.dismiss();
                    if (update != null) update.run();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    static VideoActionSheet.Action action(Activity activity) {
        return VideoActionSheet.action(R.drawable.ic_more_settings, "Video quality",
                label(activity) + " · Adaptive streams only", () -> choose(activity, null));
    }

    static VideoActionSheet.Section playbackSection(Activity activity, Player player,
            VideoActionSheet.Action... actions) {
        VideoActionSheet.Section section = VideoActionSheet.section("PLAYBACK", actions);
        if (offersChoice(player)) section.actions.add(action(activity));
        return section;
    }

    static boolean offersChoice(Player player) {
        if (!(player instanceof ExoPlayer)) return false;
        Tracks tracks = player.getCurrentTracks();
        if (tracks == null) return false;
        int first = 0;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_VIDEO) continue;
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                Format format = group.getTrackFormat(i);
                int height = Math.min(format.width, format.height);
                if (height <= 0) continue;
                if (first > 0 && height != first) return true;
                first = height;
            }
        }
        return false;
    }

    static void apply(Context context, Player player, boolean feed) {
        if (!(player instanceof ExoPlayer)) return;
        int limit = HEIGHTS[selected(context)];
        TrackSelectionParameters previous = player.getTrackSelectionParameters();
        if (previous == null) return;
        TrackSelectionParameters.Builder builder = previous.buildUpon();
        if (limit == 0) {
            if (feed) builder.setMaxVideoSize(1920, 1080);
            else builder.clearVideoSizeConstraints();
        } else {
            int longEdge = (limit * 16 + 8) / 9;
            // A vertical 720p clip is 720 × 1280. Media3 applies both bounds
            // literally, so orient them to the source, never the phone.
            boolean portrait = portrait(player.getCurrentTracks());
            builder.setMaxVideoSize(portrait ? limit : longEdge, portrait ? longEdge : limit);
        }
        if (feed) builder.setMaxVideoBitrate(8_000_000);
        TrackSelectionParameters next = builder.build();
        if (!previous.equals(next)) player.setTrackSelectionParameters(next);
    }

    private static boolean portrait(Tracks tracks) {
        if (tracks == null) return false;
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_VIDEO) continue;
            for (int i = 0; i < group.length; i++) {
                Format format = group.getTrackFormat(i);
                if (group.isTrackSupported(i) && format.width > 0 && format.height > 0)
                    return format.height > format.width;
            }
        }
        return false;
    }
}
