package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;

final class LibrarySaveActions {
    private LibrarySaveActions() {}

    static boolean toggleWatchLater(Context context, NativeContentItem item, Runnable refresh) {
        return finish(context, FavoriteStore.changeWatchLater(context, item, null), "Watch Later", refresh);
    }

    static void setWatchLater(Context context, NativeContentItem item, boolean saved, Runnable refresh) {
        finish(context, FavoriteStore.changeWatchLater(context, item, saved), "Watch Later", refresh);
    }

    static void toggleCreator(Context context, NativeContentItem creator, Runnable refresh) {
        finish(context, CreatorFavoriteStore.change(context, creator), "Favorite Creators", refresh);
    }

    // Gallery callers already run these mutations on their media executor.
    static void changeMediaFavorite(Activity activity, NativeContentItem item, Boolean saved,
            String galleryKey, Runnable refresh) {
        FavoriteStore.Change change = FavoriteStore.changeMediaFavorite(activity, item, saved, galleryKey);
        activity.runOnUiThread(() -> finish(activity, change, "Favorites", refresh));
    }

    private static boolean finish(Context context, FavoriteStore.Change change, String destination, Runnable refresh) {
        if (change == null) return false;
        if (refresh != null) refresh.run();
        String title = (change.saved ? "Saved to " : "Removed from ") + destination;
        if (!LiveDock.confirm(context, title, () -> {
            if (change.undo() && refresh != null) refresh.run();
        })) {
            ZeroChillToast.makeText(context, title + ".", ZeroChillToast.LENGTH_SHORT).show();
        }
        return change.saved;
    }
}
