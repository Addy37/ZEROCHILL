package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Device-local discovery exclusions. Separate keys leave legacy history/backups untouched. */
final class ShitTokSeenStore {
    static final int SEEN_LIMIT = 8192, LIKED_LIMIT = 32768;
    private static final ExecutorService DISK = Executors.newSingleThreadExecutor();
    private static ShitTokSeenStore shared;
    static synchronized ShitTokSeenStore get(Context context) {
        if (shared == null || shared.app != context.getApplicationContext())
            shared = new ShitTokSeenStore(context.getApplicationContext());
        return shared;
    }
    private final Context app;
    private final LinkedHashSet<String> seen = new LinkedHashSet<>(), liked = new LinkedHashSet<>();
    private boolean dirtySeen, dirtyLiked, saving;
    ShitTokSeenStore(Context app) {
        this.app = app;
        ShitTokSmartRanker.initialize(app);
        read("seen_v1", seen, SEEN_LIMIT);
        read("liked_v1", liked, LIKED_LIMIT);
        // Legacy recent URLs are reset once and are no longer imported as exclusions.
    }
    synchronized boolean seen(String page, String media) {
        return seen.contains(ShitTokContentIdentity.page(page)) || seen.contains(ShitTokContentIdentity.media(page))
                || (media != null && !media.isEmpty() && seen.contains(ShitTokContentIdentity.media(media)));
    }
    synchronized boolean liked(String page, String media) {
        return liked.contains("key:" + ZeroChillSocialRepository.contentKey(page))
                || liked.contains(ShitTokContentIdentity.media(page))
                || liked.contains(ShitTokContentIdentity.page(page))
                || (media != null && !media.isEmpty() && liked.contains(ShitTokContentIdentity.media(media)));
    }

    /** Compute each potentially expensive page/media alias once for both collections. */
    synchronized boolean inHistory(String page, String media) {
        if (seen.isEmpty() && liked.isEmpty()) return false;
        if (contains(ShitTokContentIdentity.page(page)) || contains(ShitTokContentIdentity.media(page))) return true;
        if (media != null && !media.isEmpty() && !media.equals(page)
                && contains(ShitTokContentIdentity.media(media))) return true;
        return !liked.isEmpty() && liked.contains("key:" + ZeroChillSocialRepository.contentKey(page));
    }

    private boolean contains(String key) {
        return !key.isEmpty() && (seen.contains(key) || liked.contains(key));
    }
    synchronized void watch(String page, String media) {
        add(seen, ShitTokContentIdentity.page(page), SEEN_LIMIT);
        if (media != null && !media.isEmpty()) add(seen, ShitTokContentIdentity.media(media), SEEN_LIMIT);
        dirtySeen = true;
    }
    synchronized void heart(String page, String media) {
        addLike("key:" + ZeroChillSocialRepository.contentKey(page));
        addLike(ShitTokContentIdentity.page(page));
        if (media != null && !media.isEmpty()) addLike(ShitTokContentIdentity.media(media));
        flush();
    }
    private void addLike(String key) {
        if (key.isEmpty() || key.length() > 2048 || liked.contains(key)) return;
        add(liked, key, LIKED_LIMIT);
        dirtyLiked = true;
    }
    synchronized void importLikes(Collection<String> keys) {
        if (keys.isEmpty()) return;
        for (String key : keys) if (key != null && key.matches("[0-9a-f]{64}")) addLike("key:" + key);
        flush();
    }
    synchronized int seenSize() { return seen.size(); }
    synchronized int likedSize() { return liked.size(); }
    synchronized void flush() {
        ShitTokSmartRanker.flush();
        if (saving || (!dirtySeen && !dirtyLiked)) return;
        saving = true;
        DISK.execute(this::persist);
    }
    // Keep a single writer. A flurry of swipes must not queue copies of the entire likes list.
    private void persist() {
        for (;;) {
            ArrayList<String> seenCopy, likedCopy;
            synchronized (this) {
                if (!dirtySeen && !dirtyLiked) { saving = false; return; }
                seenCopy = dirtySeen ? new ArrayList<>(seen) : null;
                likedCopy = dirtyLiked ? new ArrayList<>(liked) : null;
                dirtySeen = dirtyLiked = false;
            }
            SharedPreferences.Editor editor = app.getSharedPreferences("shittok_discovery", 0).edit();
            if (seenCopy != null) editor.putString("seen_v1", new JSONArray(seenCopy).toString());
            if (likedCopy != null) editor.putString("liked_v1", new JSONArray(likedCopy).toString());
            if (!editor.commit()) {
                synchronized (this) {
                    dirtySeen |= seenCopy != null;
                    dirtyLiked |= likedCopy != null;
                    saving = false;
                }
                return;
            }
        }
    }
    private void read(String key, LinkedHashSet<String> target, int limit) {
        try {
            JSONArray values = new JSONArray(app.getSharedPreferences("shittok_discovery", 0).getString(key, "[]"));
            for (int i = Math.max(0, values.length() - limit); i < values.length(); i++) {
                String value = values.optString(i);
                if (!value.isEmpty() && value.length() <= 2048)
                    add(target, ShitTokContentIdentity.restoredKey(value), limit);
            }
        } catch (Exception ignored) {}
    }
    private static void add(LinkedHashSet<String> set, String value, int limit) {
        if (value == null || value.isEmpty() || value.length() > 2048) return;
        set.remove(value); set.add(value);
        while (set.size() > limit) set.remove(set.iterator().next());
    }
}
