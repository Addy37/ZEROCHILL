package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Refreshes explicit publications only. The server refuses to recreate a removed publication. */
final class MemberCollectionSync {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Set<String> RUNNING = new HashSet<>();

    private MemberCollectionSync() {}

    static void observePublished(Context context, String owner, List<ZeroChillSocialRepository.SharedCollection> rows) {
        Set<String> ids = new HashSet<>();
        for (ZeroChillSocialRepository.SharedCollection row : rows) ids.add(row.id);
        synchronized (FavoriteStore.class) {
            prefs(context).edit().putStringSet(owner + ":published", ids).apply();
        }
    }

    static void publicationChanged(Context context, String owner, String id, boolean published) {
        synchronized (FavoriteStore.class) {
            SharedPreferences prefs = prefs(context);
            Set<String> ids = read(prefs, owner + ":published");
            SharedPreferences.Editor edit = prefs.edit();
            if (published) {
                ids.add(id);
            } else {
                ids.remove(id);
                JSONObject pending = pending(prefs, owner);
                pending.remove(id);
                edit.putString(owner + ":pending", pending.toString());
            }
            edit.putStringSet(owner + ":published", ids).apply();
        }
    }

    static void localChanges(Context context, Set<String> changed) {
        String owner = ZeroChillSessionStore.currentUserId(context);
        if (owner.isEmpty() || changed.isEmpty()) return;
        synchronized (FavoriteStore.class) {
            SharedPreferences prefs = prefs(context);
            Set<String> ids = read(prefs, owner + ":published");
            if (java.util.Collections.disjoint(changed, ids)) return;
            JSONObject pending = pending(prefs, owner);
            for (String id : changed) if (ids.contains(id)) {
                try {
                    MediaCollectionStore.Group collection = MediaCollectionStore.find(context, id);
                    JSONObject args = refreshArguments(context, id, collection);
                    pending.put(id, new JSONObject().put("mutation", java.util.UUID.randomUUID().toString())
                            .put("args", args));
                } catch (org.json.JSONException ignored) { }
            }
            prefs.edit().putString(owner + ":pending", pending.toString()).apply();
        }
        request(context);
    }

    static JSONObject refreshArguments(Context context, String id, MediaCollectionStore.Group collection)
            throws org.json.JSONException {
        org.json.JSONArray videos = collection == null ? null
                : ZeroChillSocialRepository.collectionReferences(context, id, 20);
        // If only private links remain, withdraw the public copy via the existing delete contract.
        boolean withdraw = collection == null || (!collection.albums.isEmpty() && videos.length() == 0);
        return new JSONObject().put("collection_id", id)
                .put("collection_name", withdraw ? JSONObject.NULL : collection.name)
                .put("video_refs", withdraw ? JSONObject.NULL : videos);
    }

    static void request(Context context) {
        Context app = context.getApplicationContext();
        String owner = ZeroChillSessionStore.currentUserId(app);
        synchronized (FavoriteStore.class) {
            if (owner.isEmpty() || pending(prefs(app), owner).length() == 0 || !RUNNING.add(owner)) return;
        }
        IO.execute(() -> drain(app, owner));
    }

    private static void drain(Context context, String owner) {
        SharedPreferences prefs = prefs(context);
        boolean failed = false;
        try {
            while (owner.equals(ZeroChillSessionStore.currentUserId(context))) {
                String id;
                String mutation;
                JSONObject args;
                synchronized (FavoriteStore.class) {
                    JSONObject pending = pending(prefs, owner);
                    if (pending.length() == 0) break;
                    id = pending.keys().next();
                    JSONObject row = pending.optJSONObject(id);
                    if (row == null || row.optJSONObject("args") == null) {
                        pending.remove(id);
                        prefs.edit().putString(owner + ":pending", pending.toString()).apply();
                        continue;
                    }
                    mutation = row.optString("mutation");
                    args = row.optJSONObject("args");
                }
                try {
                    JSONObject result = ZeroChillSocialRepository.memberRpc(context, owner, "zerochill_refresh_shared_collection", args);
                    if (result == null) throw new IllegalStateException("Collection synchronization unavailable");
                    synchronized (FavoriteStore.class) {
                        JSONObject pending = pending(prefs, owner);
                        JSONObject current = pending.optJSONObject(id);
                        if (current == null || !mutation.equals(current.optString("mutation"))) continue;
                        if (!result.optBoolean("published")) {
                            publicationChanged(context, owner, id, false);
                        } else {
                            pending.remove(id);
                            prefs.edit().putString(owner + ":pending", pending.toString()).apply();
                        }
                    }
                } catch (Exception ex) {
                    failed = true;
                    break;
                }
            }
        } finally {
            synchronized (FavoriteStore.class) { RUNNING.remove(owner); }
            if (!failed) request(context);
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("member_collections_sync", Context.MODE_PRIVATE);
    }

    private static JSONObject pending(SharedPreferences prefs, String owner) {
        try { return new JSONObject(prefs.getString(owner + ":pending", "{}")); }
        catch (org.json.JSONException ignored) { return new JSONObject(); }
    }

    private static Set<String> read(SharedPreferences prefs, String key) {
        return new LinkedHashSet<>(prefs.getStringSet(key, java.util.Collections.emptySet()));
    }
}
