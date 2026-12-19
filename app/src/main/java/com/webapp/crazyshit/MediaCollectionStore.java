package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.net.URI;
import java.util.*;

/** Local collections hold favorite memberships and optional private album links. */
final class MediaCollectionStore {
    static final String KEY = "collections_v1";
    static final int MAX_COLLECTIONS = 64, MAX_NAME = 80, MAX_MEMBERSHIPS = 10000;
    private MediaCollectionStore() { }

    static final class Group {
        final String id, name;
        final LinkedHashSet<String> urls;
        // Keep live references separate so pruning favorites and syncing shared videos never touch them.
        final Map<String, FavoriteStore.Item> albums = new LinkedHashMap<>();
        Group(String id, String name, Collection<String> urls) {
            this.id = id; this.name = name; this.urls = new LinkedHashSet<>(urls);
        }
    }

    static final class Preview {
        final Group group;
        final int count;
        final List<String> images;
        final boolean pinned, customCover;
        Preview(Group group, int count, List<String> images) {
            this(group, count, images, false, false);
        }
        Preview(Group group, int count, List<String> images, boolean pinned, boolean customCover) {
            this.group = group; this.count = count; this.images = images;
            this.pinned = pinned; this.customCover = customCover;
        }
    }

    static List<Group> load(Context context) {
        synchronized (FavoriteStore.class) {
            return decode(context.getSharedPreferences("watch_later", Context.MODE_PRIVATE)
                    .getString(KEY, "[]"));
        }
    }

    static List<Group> decode(String raw) {
        List<Group> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(raw == null ? "[]" : raw);
            validate(array);
            for (int i = 0; i < array.length(); i++) {
                JSONObject value = array.getJSONObject(i);
                JSONArray members = value.getJSONArray("urls");
                List<String> urls = new ArrayList<>();
                for (int j = 0; j < members.length(); j++) urls.add(members.getString(j));
                Group group = new Group(value.getString("id"), value.getString("name"), urls);
                JSONArray albums = value.optJSONArray("albums");
                for (int j = 0; albums != null && j < albums.length(); j++) {
                    JSONObject row = albums.getJSONObject(j);
                    String url = row.getString("url");
                    String source = EromeRepository.isAlbumUrl(url) ? "Erome" : "Bunkr";
                    NativeContentItem link = new NativeContentItem(NativeContentItem.KIND_SERIES,
                            row.getString("title"), url, row.getString("image"), "", source, "", source + " album");
                    group.albums.put(url, new FavoriteStore.Item(link.title, url, row.getLong("savedAt"), link, false, false));
                }
                result.add(group);
            }
        } catch (Exception ignored) { }
        return result;
    }

    static JSONArray encode(List<Group> groups) throws Exception {
        JSONArray result = new JSONArray();
        for (Group group : groups) {
            JSONObject row = new JSONObject().put("id", group.id).put("name", group.name)
                    .put("urls", new JSONArray(group.urls));
            if (!group.albums.isEmpty()) {
                JSONArray albums = new JSONArray();
                for (FavoriteStore.Item link : group.albums.values()) {
                    albums.put(new JSONObject().put("url", link.url).put("title", link.title)
                            .put("image", link.content.imageUrl).put("savedAt", link.savedAt));
                }
                row.put("albums", albums);
            }
            result.put(row);
        }
        validate(result);
        return result;
    }

    static void validate(JSONArray array) throws Exception {
        if (array.length() > MAX_COLLECTIONS) throw new IOException("Too many collections.");
        Set<String> ids = new HashSet<>();
        int memberships = 0;
        for (int i = 0; i < array.length(); i++) {
            JSONObject value = array.getJSONObject(i);
            String id = value.getString("id"), name = value.getString("name");
            if (!(value.get("id") instanceof String) || !id.matches("[0-9a-fA-F-]{36}") || !ids.add(id)
                    || !(value.get("name") instanceof String) || name.trim().isEmpty() || name.length() > MAX_NAME)
                throw new IOException("Invalid collection.");
            if (value.has("albums")) {
                JSONArray albums = value.getJSONArray("albums");
                if ((memberships += albums.length()) > MAX_MEMBERSHIPS) throw new IOException("Too many collection items.");
                Set<String> seen = new HashSet<>();
                for (int j = 0; j < albums.length(); j++) {
                    JSONObject row = albums.getJSONObject(j);
                    String url = row.getString("url"), title = row.getString("title"), image = row.getString("image");
                    if (!(row.get("title") instanceof String) || title.trim().isEmpty() || title.length() > 512
                            || !(row.get("url") instanceof String) || url.isEmpty() || !seen.add(url)
                            || !url.equals(AlbumBookmarks.canonical(url))
                            || !(row.get("image") instanceof String)
                            || !image.equals(AlbumBookmarks.artwork(image, EromeRepository.isAlbumUrl(url)))
                            || !(row.get("savedAt") instanceof Number) || row.getLong("savedAt") < 0)
                        throw new IOException("Invalid album reference.");
                }
            }
            JSONArray urls = value.getJSONArray("urls");
            if ((memberships += urls.length()) > MAX_MEMBERSHIPS) throw new IOException("Too many collection items.");
            for (int j = 0; j < urls.length(); j++) {
                if (!(urls.get(j) instanceof String)) throw new IOException("Invalid collection link.");
                String url = urls.getString(j);
                URI uri = new URI(url);
                if (url.length() > 4096 || uri.getHost() == null || uri.getUserInfo() != null
                        || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())))
                    throw new IOException("Invalid collection link.");
            }
        }
    }

    private static void save(Context context, List<Group> groups) throws Exception {
        Map<String, Group> previous = new HashMap<>();
        for (Group group : load(context)) previous.put(group.id, group);
        Set<String> changed = new HashSet<>();
        for (Group group : groups) {
            Group old = previous.remove(group.id);
            if (old == null || !old.name.equals(group.name) || !old.urls.equals(group.urls)) changed.add(group.id);
        }
        changed.addAll(previous.keySet());
        SharedPreferences.Editor editor = preferences(context).edit().putString(KEY, encode(groups).toString());
        for (String deleted : previous.keySet()) editor.remove(PIN + deleted).remove(COVER + deleted);
        editor.apply();
        MemberCollectionSync.localChanges(context, changed);
    }

    static Group find(Context context, String id) {
        for (Group group : load(context)) if (group.id.equals(id)) return group;
        return null;
    }

    static String create(Context context, String name) throws Exception {
        synchronized (FavoriteStore.class) {
            List<Group> groups = load(context);
            String id = UUID.randomUUID().toString();
            groups.add(new Group(id, name.trim(), Collections.emptyList()));
            save(context, groups);
            return id;
        }
    }

    static void rename(Context context, String id, String name) throws Exception {
        synchronized (FavoriteStore.class) {
            List<Group> groups = load(context);
            for (int i = 0; i < groups.size(); i++) {
                Group old = groups.get(i);
                if (old.id.equals(id)) {
                    Group renamed = new Group(id, name.trim(), old.urls);
                    renamed.albums.putAll(old.albums);
                    groups.set(i, renamed);
                }
            }
            save(context, groups);
        }
    }

    static void delete(Context context, String id) throws Exception {
        synchronized (FavoriteStore.class) {
            List<Group> groups = load(context);
            groups.removeIf(group -> group.id.equals(id));
            save(context, groups);
        }
    }

    static void remove(Context context, String id, String url) throws Exception {
        synchronized (FavoriteStore.class) {
            List<Group> groups = load(context);
            for (Group group : groups) if (group.id.equals(id)) {
                group.urls.remove(url);
                group.albums.remove(url);
            }
            save(context, groups);
        }
    }

    /** Create and populate in a single validated write. No media favorites or Watch Later entries. */
    static int assignAlbum(Context context, NativeContentItem album, Set<String> selected, String createName)
            throws Exception {
        NativeContentItem link = AlbumBookmarks.reference(album);
        synchronized (FavoriteStore.class) {
            List<Group> groups = load(context);
            Set<String> ids = new HashSet<>(selected);
            if (createName != null) {
                String id = UUID.randomUUID().toString();
                groups.add(new Group(id, createName.trim(), Collections.emptyList()));
                ids.add(id);
            }
            int count = 0;
            for (Group group : groups) {
                if (!ids.contains(group.id)) { group.albums.remove(link.url); continue; }
                FavoriteStore.Item existing = group.albums.get(link.url);
                long saved = existing == null ? System.currentTimeMillis() : existing.savedAt;
                NativeContentItem item = existing != null && link.imageUrl.isEmpty() ? existing.content : link;
                group.albums.put(link.url, new FavoriteStore.Item(item.title, link.url, saved, item, false, false));
                count++;
            }
            if (count != ids.size()) throw new IOException("A collection is no longer available.");
            save(context, groups);
            return count;
        }
    }

    static void assign(Context context, NativeContentItem item, String galleryKey, Set<String> selected) throws Exception {
        synchronized (FavoriteStore.class) {
            List<Group> groups = load(context);
            boolean any = false;
            for (Group group : groups) {
                if (selected.contains(group.id)) { group.urls.add(item.url); any = true; }
                else group.urls.remove(item.url);
            }
            // Validate before modifying either saved list.
            encode(groups);
            if (any) {
                FavoriteStore.Item existing = null;
                for (FavoriteStore.Item saved : FavoriteStore.mediaFavorites(context))
                    if (saved.url.equals(item.url)) { existing = saved; break; }
                if (existing == null) FavoriteStore.setMediaFavorite(context, item, true, galleryKey);
                else if (!item.creatorProfileUrls.isEmpty()) {
                    NativeContentItem saved = CollectionOrigin.content(existing);
                    NativeContentItem enriched = saved.withOriginCreatorProfile(item.creatorProfileUrls.get(0));
                    if (enriched != saved) FavoriteStore.enrich(context, enriched);
                }
            }
            save(context, groups);
        }
    }

    static List<FavoriteStore.Item> items(Context context, String id) {
        return items(context, id, false);
    }

    static List<FavoriteStore.Item> items(Context context, String id, boolean includeAlbums) {
        synchronized (FavoriteStore.class) {
            Group group = find(context, id);
            List<FavoriteStore.Item> items = FavoriteStore.mediaFavorites(context);
            if (group == null) items.clear();
            else {
                items.removeIf(item -> !group.urls.contains(item.url));
                if (includeAlbums) items.addAll(group.albums.values());
            }
            return items;
        }
    }

    // Device-only display choices, separate from the synced and backed-up membership document.
    // Keep them in the observed preference file so Library refreshes even when membership is unchanged.
    private static final String PIN = "collection_pin_";
    private static final String COVER = "collection_cover_";

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("watch_later", Context.MODE_PRIVATE);
    }

    // Disposable local evidence, outside the backed-up and synced library document.
    static SharedPreferences originCache(Context context) {
        return context.getSharedPreferences("collection_origin_v1", Context.MODE_PRIVATE);
    }

    static boolean pinned(Context context, String id) {
        return preferences(context).getBoolean(PIN + id, false);
    }

    static void setPinned(Context context, String id, boolean value) {
        SharedPreferences.Editor editor = preferences(context).edit();
        if (value) editor.putBoolean(PIN + id, true); else editor.remove(PIN + id);
        editor.apply();
    }

    private static String coverKey(String url) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(url.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return android.util.Base64.encodeToString(digest, android.util.Base64.NO_WRAP);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static boolean canCover(FavoriteStore.Item item) {
        return item.content != null && !item.content.imageUrl.isEmpty()
                && !WikiFeetRepository.isRetiredItem(item.content);
    }

    static boolean hasCover(Context context, String id) {
        return preferences(context).contains(COVER + id);
    }

    static boolean setCover(Context context, String id, FavoriteStore.Item item) {
        synchronized (FavoriteStore.class) {
            if (item == null) {
                preferences(context).edit().remove(COVER + id).apply();
                return true;
            }
            Group group = find(context, id);
            if (group == null || (!group.urls.contains(item.url) && !group.albums.containsKey(item.url)) || !canCover(item)) return false;
            preferences(context).edit().putString(COVER + id, coverKey(item.url)).apply();
            return true;
        }
    }

    static List<Preview> previews(Context context) {
        return previews(context, true);
    }

    static List<Preview> previews(Context context, boolean includeAlbums) {
        synchronized (FavoriteStore.class) {
            List<FavoriteStore.Item> favorites = FavoriteStore.mediaFavorites(context);
            List<Preview> result = new ArrayList<>();
            for (Group group : load(context)) {
                int count = 0;
                List<String> images = new ArrayList<>();
                String choice = preferences(context).getString(COVER + group.id, "");
                boolean found = false;
                List<FavoriteStore.Item> members = new ArrayList<>();
                for (FavoriteStore.Item item : favorites) if (group.urls.contains(item.url)) members.add(item);
                if (includeAlbums) members.addAll(group.albums.values());
                else if (members.isEmpty() && !group.albums.isEmpty()) continue;
                for (FavoriteStore.Item item : members) {
                    count++;
                    if (images.size() == 3 && (choice.isEmpty() || found)) continue;
                    if (!canCover(item)) continue;
                    String image = item.content.imageUrl;
                    if (!choice.isEmpty() && !found && choice.equals(coverKey(item.url))) {
                        found = true;
                        images.remove(image);
                        images.add(0, image);
                        if (images.size() > 3) images.remove(3);
                    } else if (images.size() < 3 && !images.contains(image)) images.add(image);
                }
                result.add(new Preview(group, count, images, pinned(context, group.id), found));
            }
            result.sort((a, b) -> Boolean.compare(b.pinned, a.pinned));
            return result;
        }
    }

    // Use the same SharedPreferences editor as FavoriteStore, so unfavoriting cannot leave stale membership.
    static Set<String> prune(Context context, android.content.SharedPreferences.Editor editor, List<FavoriteStore.Item> favorites) {
        List<Group> groups = load(context);
        Set<String> allowed = new HashSet<>();
        for (FavoriteStore.Item item : favorites) if (item.mediaFavorite) allowed.add(item.url);
        Set<String> changed = new HashSet<>();
        for (Group group : groups) if (group.urls.retainAll(allowed)) changed.add(group.id);
        if (!changed.isEmpty()) {
            try { editor.putString(KEY, encode(groups).toString()); }
            catch (Exception ignored) { return Collections.emptySet(); }
        }
        return changed;
    }

    static Set<String> restoreMemberships(Context context, android.content.SharedPreferences.Editor editor,
            String url, Set<String> collectionIds) throws Exception {
        List<Group> groups = load(context);
        Set<String> changed = new HashSet<>();
        for (Group group : groups)
            if (collectionIds.contains(group.id) && group.urls.add(url)) changed.add(group.id);
        if (!changed.isEmpty()) editor.putString(KEY, encode(groups).toString());
        return changed;
    }

    static JSONArray merge(JSONArray incoming, List<Group> local, Set<String> allowed) throws Exception {
        LinkedHashMap<String, Group> merged = new LinkedHashMap<>();
        if (incoming != null) {
            validate(incoming);
            for (Group group : decode(incoming.toString())) merged.put(group.id, group);
        }
        for (Group group : local) {
            Group previous = merged.get(group.id);
            Group copy = new Group(group.id, group.name, group.urls);
            if (previous != null) {
                copy.urls.addAll(previous.urls);
                copy.albums.putAll(previous.albums);
            }
            copy.albums.putAll(group.albums);
            merged.put(copy.id, copy);
        }
        for (Group group : merged.values()) group.urls.retainAll(allowed);
        return encode(new ArrayList<>(merged.values()));
    }
}
