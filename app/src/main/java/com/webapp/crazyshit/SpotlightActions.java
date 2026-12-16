package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Context actions for a particular search hit. Opening always follows its original search route. */
final class SpotlightActions {
    private static final ExecutorService MEDIA = Executors.newFixedThreadPool(2);
    // Main-thread only. Closing one panel must not invalidate a result in a different window.
    private static final WeakHashMap<Activity, Object> PENDING = new WeakHashMap<>();

    private SpotlightActions() {}

    static void cancelPending(Activity activity) {
        PENDING.remove(activity);
    }

    public static void show(Activity activity, NativeContentItem item, Runnable open, Runnable refresh) {
        show(activity, item, open, refresh, false);
    }

    static void show(Activity activity, NativeContentItem item, Runnable open, Runnable refresh, boolean library) {
        if (activity == null || item == null || open == null || (!item.isCreator() && item.url.trim().isEmpty())
                || item.isSection() || activity.isFinishing() || activity.isDestroyed()) return;
        cancelPending(activity);
        String owner = ZeroChillSessionStore.currentUserId(activity);
        if (item.isCreator()) {
            boolean saved = CreatorFavoriteStore.contains(activity, item);
            ShitTokShareSheet.share(activity, item, null, VideoActionSheet.section("CREATOR",
                    VideoActionSheet.action(R.drawable.ic_more_account, "Open creator", "", open),
                    favorite(saved, () -> {
                        if (current(activity, owner) && saved == CreatorFavoriteStore.contains(activity, item))
                            LibrarySaveActions.toggleCreator(activity, item, refresh);
                    })));
            return;
        }
        if (item.isCategory() || item.isSeries() || LibraryPlayback.isEromeAlbum(item)) {
            boolean album = LibraryPlayback.isEromeAlbum(item) || LibraryPlayback.isBunkrAlbum(item);
            String label = item.isCategory() ? "Open category" : album ? "Open album" : "Open show";
            ShitTokShareSheet.share(activity, item, null, VideoActionSheet.section("OPEN",
                    VideoActionSheet.action(R.drawable.ic_nav_series, label, "", open)));
            return;
        }
        if (!(item.isImage() || item.isVideo()) || WikiFeetRepository.isRetiredItem(item)) return;

        // A library can be large. Read its merged snapshot and query DownloadManager off the UI thread.
        boolean focused = activity.hasWindowFocus();
        Object token = new Object();
        PENDING.put(activity, token);
        MEDIA.execute(() -> {
            VideoActionSheet.Section actions = mediaActions(activity, owner, item, open, refresh, library);
            activity.runOnUiThread(() -> {
                if (PENDING.get(activity) != token) return;
                PENDING.remove(activity);
                if (current(activity, owner) && (!focused || activity.hasWindowFocus()))
                    ShitTokShareSheet.share(activity, item, null, actions);
            });
        });
    }

    private static VideoActionSheet.Section mediaActions(Activity activity, String owner,
            NativeContentItem item, Runnable open, Runnable refresh, boolean library) {
        List<VideoActionSheet.Action> actions = new ArrayList<>();
        // Only a Library result carries the resume point through its normal playback route.
        boolean resume = library && item.isVideo() && LibraryPlayback.resumePosition(activity, item.url) > 0;
        actions.add(item.isVideo() ? VideoActionSheet.action(R.drawable.ic_player_play, resume ? "Resume" : "Play", "", open)
                : VideoActionSheet.action(R.drawable.ic_more_view_style, "Open photo", "", open));

        FavoriteStore.Item saved = null;
        for (FavoriteStore.Item candidate : FavoriteStore.load(activity)) {
            if (item.url.equals(candidate.url)) {
                saved = candidate;
                break;
            }
        }
        boolean starred = saved != null && saved.mediaFavorite;
        String gallery = saved == null ? "" : saved.galleryKey;
        if (item.isVideo()) {
            boolean later = saved != null && saved.watchLater;
            actions.add(VideoActionSheet.action(later ? R.drawable.ic_shittok_rail_bookmark_filled
                            : R.drawable.ic_action_save_outline, later ? "Remove from Watch Later" : "Watch Later", "",
                    () -> {
                        if (current(activity, owner))
                            LibrarySaveActions.setWatchLater(activity, item, !later, refresh);
                    }));
        }
        actions.add(favorite(starred, () -> MEDIA.execute(() -> {
            if (current(activity, owner))
                LibrarySaveActions.changeMediaFavorite(activity, item, !starred, gallery, refresh);
        })));
        actions.add(VideoActionSheet.action(R.drawable.ic_nav_saved, "Save to collections", "", () -> {
            if (current(activity, owner)) MediaCollectionPicker.show(activity, item, gallery, refresh);
        }));
        NativeContentItem creator = OnlyFapVideoMetadata.creator(item);
        if (creator != null) actions.add(VideoActionSheet.action(R.drawable.ic_more_account,
                "Open creator", "", () -> activity.startActivity(
                        NativeFeedBrowserActivity.createCreatorGallery(activity, creator))));
        actions.add(download(activity, item));
        return new VideoActionSheet.Section("ACTIONS", actions);
    }

    private static VideoActionSheet.Action download(Activity activity, NativeContentItem item) {
        if (item.isVideo()) {
            for (VideoDownloadStore.Entry entry : VideoDownloadStore.entries(activity)) {
                if (item.url.equals(entry.pageUrl))
                    return VideoActionSheet.action(R.drawable.ic_action_download, "Manage download",
                            VideoDownloadStore.statusText(entry),
                            () -> activity.startActivity(new Intent(activity, DownloadedActivity.class)));
            }
        }
        return VideoActionSheet.action(R.drawable.ic_action_download, "Download", "",
                () -> GalleryMediaDownloader.download(activity, MEDIA, item, "", "", null));
    }

    private static VideoActionSheet.Action favorite(boolean saved, Runnable run) {
        return VideoActionSheet.action(saved ? R.drawable.ic_action_heart_filled
                : R.drawable.ic_action_heart_outline, saved ? "Unfavorite" : "Favorite", "", run);
    }

    private static boolean current(Activity activity, String owner) {
        return !activity.isFinishing() && !activity.isDestroyed()
                && owner.equals(ZeroChillSessionStore.currentUserId(activity));
    }
}
