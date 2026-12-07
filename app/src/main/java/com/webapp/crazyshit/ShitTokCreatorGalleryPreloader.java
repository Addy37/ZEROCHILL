package com.webapp.crazyshit;

import android.content.Context;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Keeps ShitTok creator taps on the shared creator-gallery prewarm path. */
final class ShitTokCreatorGalleryPreloader {
    private ShitTokCreatorGalleryPreloader() {
    }

    static void warm(Context context, NativeContentItem item) {
        if (context == null) return;
        // Immediate metadata only. Catalog enrichment belongs to the existing async loader.
        NativeContentItem creator = ShitTokCreatorMetadata.creatorIdentity(null, item);
        CreatorGalleryPreloader.warm(context, creator);
    }

    private static final int PREVIEW_TILES = 24;

    static final class Preview {
        final CreatorGallerySpec spec;
        final String sessionId;
        final List<NativeContentItem> tiles = new ArrayList<>();
        final Map<String, File> files = new LinkedHashMap<>();
        final Map<String, android.graphics.Bitmap> artwork = new LinkedHashMap<>();
        NativeContentItem banner;
        int all, pictures, videos;

        Preview(CreatorGallerySpec spec, String sessionId) {
            this.spec = spec;
            this.sessionId = sessionId;
        }
    }

    /** Reads the same indexed gallery identity as the destination. Runs on the feed worker. */
    static Preview restorePreview(Context context, CreatorGallerySpec spec) {
        String key = GalleryIndexWorker.resolvedKey(context, spec);
        org.json.JSONObject record = GalleryIndexWorker.record(context, key);
        String indexed = record == null ? "" : record.optString("session");
        String recent = CreatorGalleryPreloader.sessionId(context, key);
        BunkrGallerySessionStore.Snapshot snapshot = readMatching(context, indexed, key);
        String id = indexed;
        if (snapshot == null || snapshot.items.isEmpty()) {
            snapshot = readMatching(context, recent, key);
            id = recent;
        }
        Preview result = new Preview(spec, snapshot == null ? "" : id);
        if (snapshot == null) return result;
        for (NativeContentItem item : snapshot.items) {
            if (Thread.currentThread().isInterrupted()) break;
            if (item == null || WikiFeetRepository.isRetiredItem(item)) continue;
            result.all++;
            if (item.isImage()) result.pictures++;
            if (item.isVideo()) result.videos++;
            if (result.tiles.size() == PREVIEW_TILES) continue;
            result.tiles.add(item);
            File file = PreparedGalleryThumbnails.cached(context, item);
            if (file == null && BunkrRepository.isBunkrUrl(item.url))
                file = BunkrMediaPreview.cached(context, item);
            if (file != null) {
                result.files.put(item.url, file);
                if (result.artwork.size() < 12) {
                    android.graphics.Bitmap bitmap = decodePreparedArtwork(file);
                    if (bitmap != null) {
                        result.artwork.put(item.url, bitmap);
                        if (result.banner == null && item.isImage()) result.banner = item;
                    }
                }
            }
        }
        return result;
    }

    static android.graphics.Bitmap decodePreparedArtwork(File file) {
        android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(file.getPath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 512)
            options.inSampleSize *= 2;
        return android.graphics.BitmapFactory.decodeFile(file.getPath(), options);
    }

    private static BunkrGallerySessionStore.Snapshot readMatching(Context context, String id, String key) {
        if (id == null || id.isEmpty()) return null;
        BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.restore(context, id);
        return snapshot != null && key.equals(snapshot.creatorQuery) ? snapshot : null;
    }
}
