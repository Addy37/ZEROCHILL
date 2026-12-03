package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Account-scoped Watch Later overlay. The existing device library remains writable offline. */
final class MemberBookmarkSync {
    static final String PREFS = "watch_later";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final long PULL_INTERVAL_MS = 30_000L;
    private static final Set<String> SCHEDULED = new HashSet<>();
    private static final Map<String, Long> LAST_PULL = new HashMap<>();

    private MemberBookmarkSync() {}

    static void readSetting(Context context, String owner, boolean enabled) {
        if (owner.isEmpty()) return;
        synchronized (FavoriteStore.class) {
            SharedPreferences prefs = prefs(context);
            if (enabled != prefs.getBoolean(key(owner, "enabled"), false)) {
                prefs.edit().putBoolean(key(owner, "enabled"), enabled)
                        .putLong(key(owner, "generation"), generation(context, owner) + 1).apply();
            }
        }
    }

    static long generation(Context context, String owner) {
        return prefs(context).getLong(key(owner, "generation"), 0L);
    }

    static void observeSetting(Context context, String owner, boolean enabled, long generation) {
        synchronized (FavoriteStore.class) {
            if (generation != generation(context, owner)) return;
            readSetting(context, owner, enabled);
            if (enabled) request(context, false);
        }
    }

    static void setFromEditor(Context context, String owner, boolean enabled) {
        readSetting(context, owner, enabled);
        if (enabled) {
            request(context, true);
        } else {
            synchronized (FavoriteStore.class) {
                prefs(context).edit().remove(key(owner, "pending")).apply();
            }
        }
    }

    static void localAdd(Context context, NativeContentItem item) {
        String owner = ZeroChillSessionStore.currentUserId(context);
        SharedPreferences prefs = prefs(context);
        if (owner.isEmpty() || !prefs.getBoolean(key(owner, "enabled"), false)) return;
        JSONObject changes = pending(prefs, owner);
        if (addChange(changes, SocialVideoReference.fromItem(item))) storePending(context, owner, prefs, changes);
    }

    static void localRemove(Context context, List<String> urls) {
        String owner = ZeroChillSessionStore.currentUserId(context);
        SharedPreferences prefs = prefs(context);
        if (owner.isEmpty() || !prefs.getBoolean(key(owner, "enabled"), false)) return;
        JSONObject changes = pending(prefs, owner);
        boolean changed = false;
        for (String url : urls) {
            if (url.length() < 12 || url.length() > 420) continue;
            try {
                changes.put(url, JSONObject.NULL);
                changed = true;
            } catch (org.json.JSONException ignored) { }
        }
        if (changed) storePending(context, owner, prefs, changes);
    }

    private static void storePending(Context context, String owner, SharedPreferences prefs, JSONObject changes) {
        prefs.edit().putString(key(owner, "pending"), changes.toString()).apply();
        request(context, true);
    }

    static List<FavoriteStore.Item> merge(Context context, List<FavoriteStore.Item> local) {
        String owner = ZeroChillSessionStore.currentUserId(context);
        if (owner.isEmpty()) return local;
        SharedPreferences prefs = prefs(context);
        synchronized (FavoriteStore.class) {
            if (!prefs.getBoolean(key(owner, "enabled"), false)) return local;
            JSONObject changes = pending(prefs, owner);
            Map<String, FavoriteStore.Item> remote = decodeRows(prefs.getString(key(owner, "rows"), "[]"));
            Set<String> managed = prefs.getStringSet(key(owner, "managed"), java.util.Collections.emptySet());
            return mergeRows(local, remote, managed, changes);
        }
    }

    static List<FavoriteStore.Item> mergeRows(List<FavoriteStore.Item> local, Map<String, FavoriteStore.Item> remote,
                                               Set<String> managed, JSONObject changes) {
        Map<String, FavoriteStore.Item> combined = new LinkedHashMap<>();
        for (FavoriteStore.Item item : local) {
            boolean saved = item.watchLater;
            if (changes.has(item.url)) saved = !changes.isNull(item.url);
            else if (managed.contains(item.url)) saved = remote.containsKey(item.url);
            if (!saved && !item.mediaFavorite) continue;
            FavoriteStore.Item match = remote.get(item.url);
            NativeContentItem content = item.content != null || match == null ? item.content : match.content;
            combined.put(item.url, new FavoriteStore.Item(item.title, item.url, item.savedAt, content,
                    item.mediaFavorite, saved, item.galleryKey));
        }
        for (FavoriteStore.Item item : remote.values()) {
            if (!changes.has(item.url) || !changes.isNull(item.url)) combined.putIfAbsent(item.url, item);
        }
        List<FavoriteStore.Item> result = new ArrayList<>(combined.values());
        result.sort(java.util.Comparator.comparingLong((FavoriteStore.Item item) -> item.savedAt).reversed());
        return result;
    }

    static boolean enabled(Context context) {
        String owner = ZeroChillSessionStore.currentUserId(context);
        return !owner.isEmpty() && prefs(context).getBoolean(key(owner, "enabled"), false);
    }

    static void request(Context context, boolean immediate) {
        Context app = context.getApplicationContext();
        String owner = ZeroChillSessionStore.currentUserId(app);
        if (owner.isEmpty()) return;
        synchronized (FavoriteStore.class) {
            long now = SystemClock.elapsedRealtime();
            Long last = LAST_PULL.get(owner);
            if (!prefs(app).getBoolean(key(owner, "enabled"), false) && (immediate || last != null)) return;
            if (!immediate && last != null && now - last < PULL_INTERVAL_MS) return;
            if (!SCHEDULED.add(owner)) return;
            LAST_PULL.put(owner, now);
        }
        IO.execute(() -> sync(app, owner));
    }

    private static void sync(Context context, String owner) {
        SharedPreferences prefs = prefs(context);
        boolean success = false;
        try {
            while (owner.equals(ZeroChillSessionStore.currentUserId(context))) {
                Map<String, Object> sent = new LinkedHashMap<>();
                JSONArray batch = new JSONArray();
                long revision, generation;
                synchronized (FavoriteStore.class) {
                    JSONObject changes = pending(prefs, owner);
                    List<String> urls = new ArrayList<>();
                    changes.keys().forEachRemaining(urls::add);
                    urls.sort(java.util.Comparator.comparing(url -> !changes.isNull(url)));
                    for (String url : urls) {
                        if (batch.length() == 50) break;
                        Object video = changes.get(url);
                        sent.put(url, video);
                        batch.put(new JSONObject().put("page_url", url).put("video", video));
                    }
                    revision = prefs.getLong(key(owner, "revision"), -1L);
                    generation = generation(context, owner);
                }
                JSONObject snapshot = ZeroChillSocialRepository.memberRpc(context, owner, "zerochill_sync_bookmarks",
                        new JSONObject().put("changes", batch).put("known_revision", revision));
                if (snapshot == null) return;
                synchronized (FavoriteStore.class) {
                    if (generation != generation(context, owner)) {
                        success = true;
                        return;
                    }
                    if (!snapshot.optBoolean("enabled")) {
                        readSetting(context, owner, false);
                        return;
                    }
                    readSetting(context, owner, true);
                    JSONObject changes = pending(prefs, owner);
                    for (Map.Entry<String, Object> entry : sent.entrySet()) {
                        Object current = changes.opt(entry.getKey());
                        if (current != null && current.toString().equals(entry.getValue().toString())) changes.remove(entry.getKey());
                    }
                    SharedPreferences.Editor edit = prefs.edit();
                    long currentRevision = snapshot.getLong("revision");
                    if (currentRevision != revision) edit.putLong(key(owner, "revision"), currentRevision);
                    if (!sent.isEmpty()) edit.putString(key(owner, "pending"), changes.toString());
                    JSONArray rows = snapshot.optJSONArray("rows");
                    JSONArray delta = snapshot.optJSONArray("delta");
                    JSONArray rejected = snapshot.optJSONArray("rejected");
                    if (delta != null) rows = applyDelta(prefs.getString(key(owner, "rows"), "[]"), delta);
                    if (rows != null || rejected != null) {
                        Map<String, FavoriteStore.Item> incoming = decodeRows(rows == null
                                ? prefs.getString(key(owner, "rows"), "[]") : rows.toString());
                        Set<String> managed = new HashSet<>(prefs.getStringSet(key(owner, "managed"), java.util.Collections.emptySet()));
                        Set<String> localUrls = new HashSet<>();
                        for (FavoriteStore.Item item : FavoriteStore.loadLocal(context)) {
                            if (item.watchLater) localUrls.add(item.url);
                        }
                        managed.retainAll(localUrls);
                        managed.addAll(incoming.keySet());
                        if (rejected != null) {
                            for (int i = 0; i < rejected.length(); i++) managed.remove(rejected.optString(i));
                            android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
                            main.post(() -> {
                                if (owner.equals(ZeroChillSessionStore.currentUserId(context))) {
                                    ZeroChillToast.makeText(context, "Cloud bookmarks are full. Saved on this device.",
                                            ZeroChillToast.LENGTH_LONG).show();
                                }
                            });
                        }
                        edit.putStringSet(key(owner, "managed"), managed);
                        if (rows != null) edit.putString(key(owner, "rows"), rows.toString());
                    }
                    edit.apply();
                    if (changes.length() == 0) {
                        success = true;
                        return;
                    }
                }
            }
        } catch (Exception ignored) {
            // Queued edits remain durable and retry on the next Library visit or local change.
        } finally {
            synchronized (FavoriteStore.class) {
                SCHEDULED.remove(owner);
                if (success && pending(prefs, owner).length() > 0
                        && owner.equals(ZeroChillSessionStore.currentUserId(context))) request(context, true);
            }
        }
    }

    static JSONArray applyDelta(String raw, JSONArray delta) throws org.json.JSONException {
        Map<String, JSONObject> rows = new LinkedHashMap<>();
        JSONArray previous = new JSONArray(raw);
        for (int i = 0; i < previous.length(); i++) {
            JSONObject row = previous.optJSONObject(i);
            JSONObject video = row == null ? null : row.optJSONObject("video");
            if (video != null) rows.put(video.optString("page_url"), row);
        }
        for (int i = 0; i < delta.length(); i++) {
            JSONObject row = delta.getJSONObject(i);
            String page = row.getString("page_url");
            if (row.isNull("video")) rows.remove(page);
            else rows.put(page, row);
        }
        return new JSONArray(rows.values());
    }

    private static Map<String, FavoriteStore.Item> decodeRows(String raw) {
        Map<String, FavoriteStore.Item> result = new LinkedHashMap<>();
        try {
            JSONArray rows = new JSONArray(raw);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                SocialVideoReference video = row == null ? null : SocialVideoReference.fromJson(row.optJSONObject("video"));
                if (video != null) {
                    NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_MEDIA, video.title,
                            video.pageUrl, video.thumbnailUrl, "", "", "");
                    result.put(video.pageUrl, new FavoriteStore.Item(video.title, video.pageUrl,
                            row.optLong("saved_at_ms"), item));
                }
            }
        } catch (org.json.JSONException ignored) { }
        return result;
    }

    private static boolean addChange(JSONObject changes, SocialVideoReference video) {
        if (video == null) return false;
        try {
            changes.put(video.pageUrl, video.toJson());
            return true;
        } catch (org.json.JSONException ignored) {
            return false;
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static JSONObject pending(SharedPreferences prefs, String owner) {
        try { return new JSONObject(prefs.getString(key(owner, "pending"), "{}")); }
        catch (org.json.JSONException ignored) { return new JSONObject(); }
    }

    private static String key(String owner, String entry) {
        return "member_bookmarks:" + owner + ":" + entry;
    }
}
