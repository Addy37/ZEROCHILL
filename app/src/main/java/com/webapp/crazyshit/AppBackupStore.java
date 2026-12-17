package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

final class AppBackupStore {
    private AppBackupStore() { }

    static JSONObject export(Context context) throws Exception {
        JSONObject document = new JSONObject().put("format", "crazyshit-backup").put("version", 1)
                .put("createdAt", System.currentTimeMillis()).put("appVersion", BuildConfig.VERSION_NAME);
        document.put("creators", ContentItemCodec.encodeList(
                CreatorCatalog.rawFavorites(context), BackupDocument.MAX_ITEMS + 1));
        JSONArray later = new JSONArray();
        for (FavoriteStore.Item item : FavoriteStore.loadLocal(context)) later.put(watchLaterItem(item, item.content));
        document.put("watchLater", later);
        document.put("collections", MediaCollectionStore.encode(MediaCollectionStore.load(context)));
        JSONObject settings = new JSONObject();
        for (Map.Entry<String, ?> entry : context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).getAll().entrySet()) {
            if (BackupDocument.BOOLEAN_SETTINGS.contains(entry.getKey())
                    || BackupDocument.INTEGER_SETTINGS.contains(entry.getKey())
                    || BackupDocument.APPEARANCE_STRING_SETTINGS.contains(entry.getKey())
                    || BackupDocument.APPEARANCE_FLOAT_SETTINGS.contains(entry.getKey())
                    || BackupDocument.APPEARANCE_BOOLEAN_SETTINGS.contains(entry.getKey())
                    || "chaos_preload_mode".equals(entry.getKey()))
                settings.put(entry.getKey(), entry.getValue());
        }
        if (settings.has(AppearanceTheme.KEY_ACCENT))
            settings.put(AppearanceTheme.KEY_ACCENT, AppearanceTheme.accentChoice(context).name());
        if (settings.has(AppearanceTheme.KEY_INTERFACE_STYLE))
            settings.put(AppearanceTheme.KEY_INTERFACE_STYLE, AppearanceTheme.interfaceStyle(context).name());
        document.put("settings", settings);
        DockTheme.export(context, document);
        BackupDocument.validate(document);
        if (document.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > BackupDocument.MAX_BYTES)
            throw new IOException("Your backup is too large to export.");
        return document;
    }

    private static JSONObject watchLaterItem(FavoriteStore.Item item, NativeContentItem content) throws Exception {
        JSONObject json = new JSONObject().put("title", item.title).put("url", item.url).put("savedAt", item.savedAt);
        json.put("mediaFavorite", item.mediaFavorite).put("watchLater", item.watchLater).put("galleryKey", item.galleryKey);
        if (content != null) json.put("content", ContentItemCodec.encode(content));
        return json;
    }

    static synchronized void restore(Context context, JSONObject document) throws Exception {
        BackupDocument.validate(document);
        Set<String> favorites = CreatorFavoriteStore.names(context);
        LinkedHashMap<String, NativeContentItem> creators = new LinkedHashMap<>();
        for (NativeContentItem item : CreatorCatalog.discovery(context)) creators.put(CreatorCatalog.key(item), item);
        for (NativeContentItem incoming : ContentItemCodec.decodeList(document.getJSONArray("creators"), BackupDocument.MAX_ITEMS)) {
            NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_CREATOR, incoming.title,
                    incoming.url, incoming.imageUrl, "", incoming.uploader, "", "", incoming.searchQuery)
                    .withCreatorIdentity(incoming.creatorAliases, incoming.creatorProfileUrls);
            favorites.add(CreatorFavoriteStore.key(item));
            creators.put(CreatorCatalog.key(item), item);
        }
        LinkedHashMap<String, JSONObject> watchLater = new LinkedHashMap<>();
        JSONArray incoming = document.getJSONArray("watchLater");
        for (int i = 0; i < incoming.length(); i++) {
            JSONObject item = incoming.getJSONObject(i);
            watchLater.put(item.getString("url"), item);
        }
        for (FavoriteStore.Item item : FavoriteStore.loadLocal(context)) {
            JSONObject incomingItem = watchLater.get(item.url);
            NativeContentItem imported = incomingItem == null ? null
                    : OnlyFapVideoMetadata.decode(incomingItem.optJSONObject("content"), item.url);
            JSONObject merged = watchLaterItem(item, OnlyFapVideoMetadata.merge(item.content, imported));
            if (incomingItem != null) {
                if (item.galleryKey.isEmpty()) merged.put("galleryKey", incomingItem.optString("galleryKey", ""));
                merged.put("mediaFavorite", item.mediaFavorite || incomingItem.optBoolean("mediaFavorite", false));
                merged.put("watchLater", item.watchLater || incomingItem.optBoolean("watchLater", !incomingItem.optBoolean("mediaFavorite", false)));
            }
            watchLater.put(item.url, merged);
        }
        if (favorites.size() > BackupDocument.MAX_ITEMS || watchLater.size() > BackupDocument.MAX_ITEMS)
            throw new IOException("The combined saved lists exceed the backup limit.");
        ArrayList<JSONObject> ordered = new ArrayList<>(watchLater.values());
        ordered.sort((a, b) -> Long.compare(b.optLong("savedAt"), a.optLong("savedAt")));
        LinkedHashMap<String, Map<String, Object>> changes = new LinkedHashMap<>();
        changes.put("creator_favorites", single("creators", favorites));
        changes.put(CreatorCatalog.activePrefs(context), single("items", ContentItemCodec.encodeList(new ArrayList<>(creators.values()), 10000).toString()));
        Map<String, Object> savedMedia = single("items", new JSONArray(ordered).toString());
        Set<String> allowed = new HashSet<>();
        for (JSONObject item : ordered) if (item.optBoolean("mediaFavorite", false))
            allowed.add(item.getString("url"));
        savedMedia.put(MediaCollectionStore.KEY, MediaCollectionStore.merge(document.optJSONArray("collections"),
                MediaCollectionStore.load(context), allowed).toString());
        changes.put("watch_later", savedMedia);
        Map<String, Object> settings = new LinkedHashMap<>();
        JSONObject values = document.getJSONObject("settings");
        java.util.Iterator<String> keys = values.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = values.get(key);
            // JSON numbers deserialize as Double/Integer; SharedPreferences uses Float.
            if (BackupDocument.APPEARANCE_FLOAT_SETTINGS.contains(key) && value instanceof Number)
                settings.put(key, ((Number) value).floatValue());
            else settings.put(key, value);
        }
        changes.put("app_prefs", settings);
        // Check the combined theme limit before committing any saved lists.
        java.util.function.Consumer<SharedPreferences.Editor> restoreTheme =
                DockTheme.prepareRestore(context, document);

        Map<String, Map<String, ?>> originals = new LinkedHashMap<>();
        for (String name : changes.keySet()) originals.put(name, context.getSharedPreferences(name, Context.MODE_PRIVATE).getAll());
        try {
            for (Map.Entry<String, Map<String, Object>> change : changes.entrySet()) {
                SharedPreferences.Editor editor = context.getSharedPreferences(change.getKey(), Context.MODE_PRIVATE).edit();
                write(editor, change.getValue());
                if ("app_prefs".equals(change.getKey())) restoreTheme.accept(editor);
                if (!editor.commit()) throw new IOException("Couldn't save the restored data.");
            }
        } catch (Exception failure) {
            for (Map.Entry<String, Map<String, ?>> old : originals.entrySet()) {
                SharedPreferences.Editor editor = context.getSharedPreferences(old.getKey(), Context.MODE_PRIVATE).edit().clear();
                write(editor, old.getValue()); editor.commit();
            }
            throw failure;
        }
    }

    private static Map<String, Object> single(String key, Object value) {
        Map<String, Object> map = new LinkedHashMap<>(); map.put(key, value); return map;
    }

    @SuppressWarnings("unchecked")
    private static void write(SharedPreferences.Editor editor, Map<String, ?> values) {
        for (Map.Entry<String, ?> value : values.entrySet()) {
            Object item = value.getValue(); String key = value.getKey();
            if (item instanceof Boolean) editor.putBoolean(key, (Boolean) item);
            else if (item instanceof Integer) editor.putInt(key, (Integer) item);
            else if (item instanceof Long) editor.putLong(key, (Long) item);
            else if (item instanceof Float) editor.putFloat(key, (Float) item);
            else if (item instanceof String) editor.putString(key, (String) item);
            else if (item instanceof Set) editor.putStringSet(key, new HashSet<>((Set<String>) item));
        }
    }
}
