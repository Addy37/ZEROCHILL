package com.webapp.crazyshit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Compact local snapshots. Large lists stay on disk, outside saved-instance Bundles. */
final class ContentItemCodec {
    private ContentItemCodec() { }

    static JSONObject encode(NativeContentItem item) throws JSONException {
        JSONObject encoded = new JSONObject().put("kind", item.kind).put("name", item.title)
                .put("url", item.url).put("image", item.imageUrl).put("views", item.views)
                .put("referer", item.uploader).put("comments", item.comments)
                .put("description", item.description).put("query", item.searchQuery)
                .put("aspectRatio", item.aspectRatioHint);
        if (item.publishedAtMillis > 0) encoded.put("publishedAt", item.publishedAtMillis);
        if (item.galleryPost.durationMs > 0) encoded.put("durationMs", item.galleryPost.durationMs);
        if (!item.galleryPost.keywords.isEmpty()) encoded.put("postTags", item.galleryPost.keywords);
        if (!item.creatorAliases.isEmpty()) encoded.put("creatorAliases", new JSONArray(item.creatorAliases));
        if (!item.creatorProfileUrls.isEmpty()) {
            encoded.put("creatorProfiles", new JSONArray(item.creatorProfileUrls));
        }
        if (!item.sourceMediaUrl.isEmpty()) encoded.put("sourceMediaUrl", item.sourceMediaUrl);
        if (!item.sourcePageUrl.isEmpty()) encoded.put("sourcePageUrl", item.sourcePageUrl);
        if (item.seriesArtwork != null) {
            encoded.put("seriesLogo", item.seriesArtwork.logo)
                    .put("seriesPoster", item.seriesArtwork.poster)
                    .put("seriesEpisodes", item.seriesArtwork.episodes)
                    .put("seriesViews", item.seriesArtwork.views)
                    .put("seriesDescription", item.seriesArtwork.description);
        }
        return encoded;
    }

    static NativeContentItem decode(JSONObject item) {
        String kind = item.optString("kind", NativeContentItem.KIND_CREATOR);
        String url = item.optString("url");
        return new NativeContentItem(kind, item.optString("name"), url,
                PawchiveRepository.savedArtwork(kind, url, item.optString("image")),
                item.optString("views", item.optString("rank")), item.optString("referer"),
                item.optString("comments"), item.optString("description"),
                item.optString("query", item.optString("name")), 0L, (float) item.optDouble("aspectRatio", 0))
                .withGalleryPost(GalleryPost.of(item.optLong("publishedAt"), item.optLong("durationMs"),
                        item.optString("postTags")))
                .withCreatorIdentity(strings(item.optJSONArray("creatorAliases")),
                        strings(item.optJSONArray("creatorProfiles")))
                .withSourceMedia(item.optString("sourceMediaUrl"), item.optString("sourcePageUrl"))
                .withSeriesArtwork(item.has("seriesLogo") ? new SeriesArtwork(item.optString("seriesLogo"),
                        item.optString("seriesEpisodes"), item.optString("seriesViews"),
                        item.optString("seriesDescription"), item.optString("seriesPoster")) : null);
    }

    static ArrayList<String> strings(JSONArray values) {
        ArrayList<String> result = new ArrayList<>();
        for (int i = 0; values != null && i < Math.min(values.length(), 8); i++) result.add(values.optString(i));
        return result;
    }

    static JSONArray encodeList(List<NativeContentItem> items, int limit) throws JSONException {
        JSONArray out = new JSONArray();
        for (NativeContentItem item : items) {
            if (item != null) out.put(encode(item));
            if (out.length() >= limit) break;
        }
        return out;
    }

    static List<NativeContentItem> decodeList(JSONArray values, int limit) {
        List<NativeContentItem> out = new ArrayList<>();
        if (values == null) return out;
        for (int i = 0; i < Math.min(limit, values.length()); i++) {
            JSONObject value = values.optJSONObject(i);
            if (value != null) out.add(decode(value));
        }
        return out;
    }
}
