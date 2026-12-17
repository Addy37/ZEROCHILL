package com.webapp.crazyshit;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Resolves profile rows from local metadata and explicit public keys. No source calls. */
final class ProfileContent {
    static final class Tile {
        final String key, title;
        NativeContentItem media;
        FavoriteStore.Item saved;
        SocialVideoReference video;
        ZeroChillSocialRepository.SharedCreator creator;
        List<Tile> contents;
        boolean publishedCollection;

        Tile(String key, String title) { this.key = key; this.title = title; }
    }

    private ProfileContent() { }

    static List<Tile> remote(Context context, String owner, String section, JSONArray rows) {
        if ("creators".equals(section)) return creators(context, rows);
        Map<String, NativeContentItem> known = SocialContentContextStore.knownVideos(context, owner);
        List<Tile> tiles = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            if ("collections".equals(section)) {
                String id = row.optString("id");
                if (id.isEmpty()) continue;
                Tile collection = new Tile(id, row.optString("name"));
                collection.publishedCollection = true;
                collection.contents = new ArrayList<>();
                JSONArray videos = row.optJSONArray("videos");
                for (int j = 0; videos != null && j < videos.length(); j++) {
                    Tile video = video(videos.optJSONObject(j), "", known);
                    if (video != null) collection.contents.add(video);
                }
                tiles.add(collection);
            } else {
                Tile item = video(row.optJSONObject("video"), row.optString("content_key"), known);
                // Legacy likes can be hash-only. Keep their server rows intact,
                // but never render a tile that cannot open a video.
                if (item != null && (!"liked".equals(section) || item.video != null
                        || (item.media != null && item.media.isVideo() && !item.media.url.isEmpty()))) {
                    tiles.add(item);
                }
            }
        }
        return tiles;
    }

    private static List<Tile> creators(Context context, JSONArray rows) {
        List<Tile> result = new ArrayList<>();
        if (rows.length() == 0) return result;
        Map<String, NativeContentItem> metadata = CreatorCatalog.profileCandidates(context);
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String key = row.optString("creator_key");
            if (key.isEmpty()) continue;
            NativeContentItem item = metadata.get(key);
            if (item == null || (item.url.isEmpty() && item.imageUrl.isEmpty() && item.creatorProfileUrls.isEmpty())) {
                NativeContentItem linked = creatorFromPublicKey(key, row.optString("creator_name").trim());
                if (linked != null) item = linked;
            }
            ZeroChillSocialRepository.SharedCreator creator = new ZeroChillSocialRepository.SharedCreator(row, item);
            Tile tile = new Tile(key, creator.name.isEmpty() ? key : creator.name);
            tile.creator = creator;
            tile.media = creator.metadata;
            result.add(tile);
        }
        return result;
    }

    private static NativeContentItem creatorFromPublicKey(String key, String name) {
        // Other providers store unqualified names or handles. Pawchive keys carry the service
        // and ID, but favorite keys are lowercased so a case-sensitive ID cannot be restored.
        String prefix = "pawchive:";
        if (!key.startsWith(prefix)) return null;
        String[] parts = key.substring(prefix.length()).split("/", 3);
        if (parts.length != 2 || !parts[1].matches("[0-9]+")) return null;
        PawchiveRepository.Creator creator = PawchiveRepository.profile(
                PawchiveRepository.ORIGIN + parts[0] + "/user/" + parts[1], name.isEmpty() ? key : name);
        return creator == null ? null : PawchiveRepository.creatorItem(creator);
    }

    private static Tile video(JSONObject row, String key, Map<String, NativeContentItem> known) {
        SocialVideoReference reference = SocialVideoReference.fromJson(row);
        if (reference != null) key = ZeroChillSocialRepository.contentKey(reference.pageUrl);
        NativeContentItem item = known.get(key);
        if (reference == null && item == null) {
            return key.isEmpty() ? null : new Tile(key, "Video details unavailable");
        }
        Tile tile = new Tile(key, reference == null ? item.title : reference.title);
        tile.video = reference;
        tile.media = item == null && reference != null
                ? new NativeContentItem(NativeContentItem.KIND_MEDIA, reference.title, reference.pageUrl,
                reference.thumbnailUrl, "", "", "")
                : item;
        return tile;
    }

    static List<Tile> local(Context context, String section) {
        List<Tile> result = new ArrayList<>();
        if ("saved".equals(section)) {
            for (FavoriteStore.Item item : FavoriteStore.watchLater(context)) result.add(saved(item));
        } else if ("collections".equals(section)) {
            List<FavoriteStore.Item> saved = FavoriteStore.mediaFavorites(context);
            for (MediaCollectionStore.Group group : MediaCollectionStore.load(context)) {
                Tile tile = new Tile(group.id, group.name);
                tile.contents = new ArrayList<>();
                for (FavoriteStore.Item item : saved) if (group.urls.contains(item.url)) tile.contents.add(saved(item));
                if (tile.contents.isEmpty() && !group.albums.isEmpty()) continue;
                result.add(tile);
            }
        }
        return result;
    }

    private static Tile saved(FavoriteStore.Item item) {
        String key = ZeroChillSocialRepository.contentKey(item.url);
        Tile tile = new Tile(key.isEmpty() ? item.url : key, item.title);
        tile.saved = item;
        tile.media = item.content == null ? OnlyFapVideoMetadata.basic(item.title, item.url, "") : item.content;
        return tile;
    }
}
