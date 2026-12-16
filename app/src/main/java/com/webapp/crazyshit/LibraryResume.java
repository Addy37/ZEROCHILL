package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

/** A dismissal belongs to a specific watch, not to the underlying history entry. */
final class LibraryResume {
    static final String PREFS = "library_resume_hidden";
    private LibraryResume() {}

    private static String key(PlaybackHistoryStore.Item item) {
        return UUID.nameUUIDFromBytes(item.pageUrl.getBytes(StandardCharsets.UTF_8)).toString();
    }

    static boolean visible(Context context, PlaybackHistoryStore.Item item) {
        return context.getSharedPreferences(PREFS, 0).getLong(key(item), -1) != item.lastWatched;
    }

    static void hide(Context context, PlaybackHistoryStore.Item item) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        SharedPreferences.Editor edit = prefs.edit();
        if (prefs.getAll().size() >= 200) {
            java.util.Set<String> retained = new java.util.HashSet<>();
            for (PlaybackHistoryStore.Item watch : PlaybackHistoryStore.load(context)) retained.add(key(watch));
            for (String old : prefs.getAll().keySet()) if (!retained.contains(old)) edit.remove(old);
        }
        edit.putLong(key(item), item.lastWatched).apply();
    }
}
