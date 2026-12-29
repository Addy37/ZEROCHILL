package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.JsonReader;
import android.util.JsonToken;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class FavoriteStore {
    private static final String PREFS = "watch_later";
    private static final String KEY_ITEMS = "items";
    private static long watchLaterRevision;
    private static long mediaFavoriteRevision;

    private FavoriteStore() {
    }

    public static List<Item> load(Context context) {
        return MemberBookmarkSync.merge(context, loadLocal(context));
    }

    static List<Item> loadLocal(Context context) {
        List<Item> items = new ArrayList<>();
        String raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_ITEMS, "[]");
        try {
            JSONArray array = new JSONArray(raw == null ? "[]" : raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) continue;
                String url = object.optString("url", "");
                if (url.isEmpty()) continue;
                items.add(new Item(
                        object.optString("title", "Saved video"),
                        url,
                        object.optLong("savedAt", 0L),
                        decodeSavedContent(object, url),
                        object.optBoolean("mediaFavorite", false),
                        object.optBoolean("watchLater", !object.optBoolean("mediaFavorite", false)),
                        object.optString("galleryKey", "")
                ));
            }
        } catch (Exception ignored) {
        }
        return items;
    }

    private static NativeContentItem decodeSavedContent(JSONObject object, String url) {
        JSONObject encoded = object.optJSONObject("content");
        NativeContentItem decoded = OnlyFapVideoMetadata.decode(encoded, url);
        // Collection-backed ordinary videos need their thumbnail and source metadata too.
        if (decoded == null && encoded != null && object.optBoolean("mediaFavorite", false)) {
            NativeContentItem item = ContentItemCodec.decode(encoded);
            if (item.isVideo() && url.equals(item.url)) return item;
        }
        return decoded;
    }

    public static void add(Context context, String title, String url) {
        add(context, OnlyFapVideoMetadata.basic(title, url, ""));
    }

    public static synchronized void add(Context context, NativeContentItem content) {
        if (content == null || content.url.trim().isEmpty()) return;
        watchLaterRevision++;
        String title = content.title, url = content.url;
        List<Item> items = loadLocal(context);
        NativeContentItem saved = null;
        boolean favorite = false;
        String galleryKey = "";
        for (Item item : items) if (item.url.equals(url)) { saved = item.content; favorite = item.mediaFavorite; galleryKey = item.galleryKey; }
        content = OnlyFapVideoMetadata.merge(content, saved);
        items.removeIf(item -> item.url.equals(url));
        items.add(0, new Item(
                title == null || title.trim().isEmpty() ? "Saved video" : title.trim(),
                url,
                System.currentTimeMillis(),
                favorite || OnlyFapVideoMetadata.applies(content) || LibraryPlayback.keepStored(content) ? content : null, favorite, true, galleryKey
        ));
        save(context, items);
        MemberBookmarkSync.localAdd(context, content);
    }

    public static synchronized void remove(Context context, String url) {
        watchLaterRevision++;
        List<Item> items = loadLocal(context);
        for (int i = items.size() - 1; i >= 0; i--) {
            Item item = items.get(i);
            if (!item.url.equals(url)) continue;
            if (item.mediaFavorite) items.set(i, new Item(item.title, item.url, item.savedAt, item.content, true, false, item.galleryKey));
            else items.remove(i);
        }
        save(context, items);
        MemberBookmarkSync.localRemove(context, java.util.Collections.singletonList(url));
    }

    static synchronized void enrich(Context context, NativeContentItem content) {
        List<Item> items = loadLocal(context);
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            if (!item.url.equals(content.url)) continue;
            NativeContentItem merged = OnlyFapVideoMetadata.merge(content, item.content);
            items.set(i, new Item(item.title, item.url, item.savedAt, merged, item.mediaFavorite, item.watchLater, item.galleryKey));
            save(context, items);
            return;
        }
    }

    public static boolean contains(Context context, String url) {
        if (url == null || url.isEmpty()) return false;
        // Checking a single button's state must not inflate the whole library's
        // metadata. Keep the same account overlay and pending-change precedence.
        String raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ITEMS, "[]");
        List<Item> matches = new ArrayList<>(1);
        try (JsonReader reader = new JsonReader(new StringReader(raw == null ? "[]" : raw))) {
            reader.beginArray();
            while (reader.hasNext()) {
                if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                    reader.skipValue();
                    continue;
                }
                reader.beginObject();
                boolean matched = false, favorite = false;
                Boolean watchLater = null;
                while (reader.hasNext()) {
                    String key = reader.nextName();
                    if ("url".equals(key) && reader.peek() == JsonToken.STRING) {
                        matched = url.equals(reader.nextString());
                    } else if ("mediaFavorite".equals(key)) {
                        favorite = Boolean.TRUE.equals(readFlag(reader));
                    } else if ("watchLater".equals(key)) {
                        watchLater = readFlag(reader);
                    } else reader.skipValue();
                }
                reader.endObject();
                if (matched) matches.add(new Item("", url, 0L, null, favorite,
                        watchLater == null ? !favorite : watchLater));
            }
            reader.endArray();
        } catch (IOException | IllegalStateException malformed) {
            matches.clear();
            ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.LIBRARY, ZeroChillDiagnostics.Event.REQUEST_FAILED);
        }
        for (Item item : MemberBookmarkSync.merge(context, matches)) {
            if (url.equals(item.url) && item.watchLater) return true;
        }
        return false;
    }

    private static Boolean readFlag(JsonReader reader) throws IOException {
        if (reader.peek() == JsonToken.BOOLEAN) return reader.nextBoolean();
        if (reader.peek() == JsonToken.STRING) {
            String value = reader.nextString();
            if ("true".equalsIgnoreCase(value)) return true;
            if ("false".equalsIgnoreCase(value)) return false;
        } else reader.skipValue();
        return null;
    }

    public static synchronized void clear(Context context) {
        watchLaterRevision++;
        List<Item> remaining = new ArrayList<>();
        for (Item item : loadLocal(context)) if (item.mediaFavorite)
            remaining.add(new Item(item.title, item.url, item.savedAt, item.content, true, false, item.galleryKey));
        save(context, remaining);
    }

    static synchronized void clearMediaFavorites(Context context) {
        mediaFavoriteRevision++;
        List<Item> remaining = new ArrayList<>();
        for (Item item : loadLocal(context)) if (item.watchLater)
            remaining.add(new Item(item.title, item.url, item.savedAt, item.content, false, true, item.galleryKey));
        save(context, remaining);
    }

    public static List<Item> watchLater(Context context) {
        List<Item> items = load(context);
        items.removeIf(item -> !item.watchLater);
        return items;
    }

    public static List<Item> mediaFavorites(Context context) {
        List<Item> items = loadLocal(context);
        items.removeIf(item -> !item.mediaFavorite);
        return items;
    }

    static synchronized void setMediaFavorite(Context context, NativeContentItem content, boolean favorite) {
        setMediaFavorite(context, content, favorite, "");
    }

    static synchronized void setMediaFavorite(Context context, NativeContentItem content, boolean favorite, String galleryKey) {
        if (content == null || content.url.isEmpty()) return;
        mediaFavoriteRevision++;
        List<Item> items = loadLocal(context);
        Item previous = null;
        for (Item item : items) if (item.url.equals(content.url)) previous = item;
        items.removeIf(item -> item.url.equals(content.url));
        if (favorite || (previous != null && previous.watchLater)) {
            items.add(0, new Item(content.title.isEmpty() ? "Saved media" : content.title, content.url,
                    previous == null ? System.currentTimeMillis() : previous.savedAt,
                    OnlyFapVideoMetadata.merge(content, previous == null ? null : previous.content),
                    favorite, previous != null && previous.watchLater,
                    !galleryKey.isEmpty() ? galleryKey : previous == null ? "" : previous.galleryKey));
        }
        save(context, items);
    }

    static synchronized Change changeWatchLater(Context context, NativeContentItem content, Boolean save) {
        if (content == null || content.url.trim().isEmpty()) return null;
        String url = content.url;
        Item visible = find(watchLater(context), url);
        boolean saved = save == null ? visible == null : save;
        if (saved == (visible != null)) return null;

        Context app = context.getApplicationContext();
        List<Item> local = loadLocal(app);
        Item before = find(local, url);
        int index = local.indexOf(before);
        String owner = ZeroChillSessionStore.currentUserId(app);
        long syncGeneration = MemberBookmarkSync.generation(app, owner);
        if (saved) add(app, content);
        else remove(app, url);
        long revision = watchLaterRevision;

        return new Change(saved, () -> undoWatchLater(app, url, visible, before, index,
                owner, syncGeneration, revision));
    }

    private static synchronized boolean undoWatchLater(Context app, String url, Item visible,
            Item before, int index, String owner, long syncGeneration, long revision) {
        if (revision != watchLaterRevision || !owner.equals(ZeroChillSessionStore.currentUserId(app))
                || syncGeneration != MemberBookmarkSync.generation(app, owner)) return false;
        boolean wasSaved = visible != null;
        if (wasSaved == contains(app, url)) return false;

        List<Item> local = loadLocal(app);
        Item current = find(local, url);
        Item original = before == null ? visible : before;
        boolean favorite = current != null && current.mediaFavorite;
        boolean watchLater = wasSaved || (before != null && before.watchLater);
        Item restored = restoreItem(current, original, favorite, watchLater,
                current != null ? current.galleryKey : original == null ? "" : original.galleryKey);
        replace(local, url, current, restored, index);
        save(app, local);
        watchLaterRevision++;
        if (wasSaved) {
            NativeContentItem content = restored.content;
            if (content == null) content = OnlyFapVideoMetadata.basic(restored.title, url, "");
            MemberBookmarkSync.localAdd(app, content);
        } else {
            MemberBookmarkSync.localRemove(app, java.util.Collections.singletonList(url));
        }
        return true;
    }

    static synchronized Change changeMediaFavorite(Context context, NativeContentItem content,
            Boolean save, String galleryKey) {
        if (content == null || content.url.isEmpty()) return null;
        Context app = context.getApplicationContext();
        String url = content.url;
        List<Item> local = loadLocal(app);
        Item before = find(local, url);
        boolean wasFavorite = before != null && before.mediaFavorite;
        boolean favorite = save == null ? !wasFavorite : save;
        if (favorite == wasFavorite) return null;

        Set<String> collections = new HashSet<>();
        if (wasFavorite) {
            for (MediaCollectionStore.Group group : MediaCollectionStore.load(app))
                if (group.urls.contains(url)) collections.add(group.id);
        }
        String owner = ZeroChillSessionStore.currentUserId(app);
        setMediaFavorite(app, content, favorite, galleryKey);
        long revision = mediaFavoriteRevision;
        int index = local.indexOf(before);
        return new Change(favorite, () -> undoMediaFavorite(app, url, before, index,
                wasFavorite, owner, collections, revision));
    }

    private static synchronized boolean undoMediaFavorite(Context app, String url, Item before,
            int index, boolean wasFavorite, String owner, Set<String> collections, long revision) {
        if (revision != mediaFavoriteRevision
                || !owner.equals(ZeroChillSessionStore.currentUserId(app))) return false;
        List<Item> local = loadLocal(app);
        Item current = find(local, url);
        if (wasFavorite == (current != null && current.mediaFavorite)) return false;
        boolean watchLater = current != null && current.watchLater;
        Item restored = restoreItem(current, before, wasFavorite, watchLater,
                before == null ? "" : before.galleryKey);
        replace(local, url, current, restored, index);
        if (!save(app, local, url, collections)) return false;
        mediaFavoriteRevision++;
        return true;
    }

    private static Item find(List<Item> items, String url) {
        for (Item item : items) if (url.equals(item.url)) return item;
        return null;
    }

    private static void replace(List<Item> items, String url, Item current, Item restored, int index) {
        int position = index < 0 ? Math.max(0, items.indexOf(current)) : index;
        items.removeIf(item -> url.equals(item.url));
        if (restored != null) items.add(Math.min(position, items.size()), restored);
    }

    private static Item restoreItem(Item current, Item before, boolean favorite, boolean watchLater,
            String galleryKey) {
        if (!favorite && !watchLater) return null;
        Item original = before == null ? current : before;
        NativeContentItem content = current == null || current.content == null ? original.content
                : OnlyFapVideoMetadata.merge(current.content, original.content);
        return new Item(original.title, original.url, original.savedAt, content, favorite, watchLater, galleryKey);
    }

    static final class Change {
        final boolean saved;
        private final java.util.function.BooleanSupplier undo;

        Change(boolean saved, java.util.function.BooleanSupplier undo) {
            this.saved = saved;
            this.undo = undo;
        }

        boolean undo() {
            return undo.getAsBoolean();
        }
    }

    private static void save(Context context, List<Item> items) {
        save(context, items, "", java.util.Collections.emptySet());
    }

    private static boolean save(Context context, List<Item> items, String restoredUrl,
            Set<String> restoredCollections) {
        JSONArray array = new JSONArray();
        try {
            for (Item item : items) {
                JSONObject object = new JSONObject();
                object.put("title", item.title);
                object.put("url", item.url);
                object.put("savedAt", item.savedAt);
                object.put("mediaFavorite", item.mediaFavorite);
                object.put("watchLater", item.watchLater);
                object.put("galleryKey", item.galleryKey);
                if (item.content != null) object.put("content", ContentItemCodec.encode(item.content));
                array.put(object);
            }
        } catch (Exception ignored) {
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit().putString(KEY_ITEMS, array.toString());
        java.util.Set<String> changedCollections = MediaCollectionStore.prune(context, editor, items);
        if (!restoredCollections.isEmpty()) {
            try {
                changedCollections = MediaCollectionStore.restoreMemberships(context, editor,
                        restoredUrl, restoredCollections);
            } catch (Exception invalid) {
                return false;
            }
        }
        editor.apply();
        MemberCollectionSync.localChanges(context, changedCollections);
        return true;
    }

    public static final class Item {
        public final String title;
        public final String url;
        public final long savedAt;
        public final NativeContentItem content;
        public final boolean mediaFavorite;
        public final boolean watchLater;
        public final String galleryKey;

        public Item(String title, String url, long savedAt) {
            this(title, url, savedAt, null);
        }

        Item(String title, String url, long savedAt, NativeContentItem content) {
            this(title, url, savedAt, content, false, true);
        }

        Item(String title, String url, long savedAt, NativeContentItem content, boolean mediaFavorite, boolean watchLater) {
            this(title, url, savedAt, content, mediaFavorite, watchLater, "");
        }

        Item(String title, String url, long savedAt, NativeContentItem content, boolean mediaFavorite, boolean watchLater, String galleryKey) {
            this.galleryKey = galleryKey;
            this.mediaFavorite = mediaFavorite;
            this.watchLater = watchLater;
            this.content = content;
            this.title = title;
            this.url = url;
            this.savedAt = savedAt;
        }
    }
}
