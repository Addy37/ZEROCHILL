package com.webapp.crazyshit;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A read-only union. A like, a bookmark and a local file can refer to the same item. */
final class LibraryMedia {
    static final String[] TYPES = {"All", "Videos", "Photos", "Shows"};
    static final String[] SOURCES = {"All sources", "Shows", "ShitTok", "OnlyFap", "Downloads", "Liked"};
    static final class Entry {
        NativeContentItem item;
        FavoriteStore.Item saved;
        VideoDownloadStore.Entry download;
        boolean liked, seenInFeed, fromShows;
        String source;
        long position, duration;

        Entry(NativeContentItem item) { this.item = item; }

        boolean photo() { return item.isImage() || item.isMeme(); }

        boolean retired() {
            return WikiFeetRepository.isRetiredPageUrl(item.url) || WikiFeetRepository.isRetiredItem(item);
        }

        String artwork() {
            if (retired()) return "";
            if (!item.imageUrl.isEmpty()) return item.imageUrl;
            if (download != null && !download.imageUrl.isEmpty()) return download.imageUrl;
            return photo() ? item.url : "";
        }

        boolean matches(int type, int origin, String query) {
            if (type == 1 && !item.isVideo() || type == 2 && !photo()
                    || type == 3 && !"Shows".equals(source)) return false;
            if (origin == 1 && !"Shows".equals(source) || origin == 2 && !seenInFeed
                    || origin == 3 && !"OnlyFap".equals(source) || origin == 4 && download == null
                    || origin == 5 && !liked) return false;
            return query.isEmpty() || LibrarySearch.matches(query, item.title, item.uploader,
                    OnlyFapVideoMetadata.displayTitle(item), source, item.searchQuery);
        }

        String label() {
            if (download != null) return "Downloaded";
            if (photo()) return "Photo";
            if (!source.isEmpty()) return source;
            return item.isSeries() ? "Series" : "Video";
        }

        void open(Activity activity) {
            if (download != null) VideoDownloadStore.open(activity, download);
            else if (saved != null) LibraryPlayback.openSaved(activity, saved);
            else LibraryPlayback.openSaved(activity, item, -1, false);
        }
    }

    static String source(NativeContentItem item, boolean fromShows) {
        if (fromShows || LibraryPlayback.isShowsPage(item.url)) return "Shows";
        if (OnlyFapVideoMetadata.applies(item)) return "OnlyFap";
        return "";
    }

    static List<Entry> load(Context context, String owner) {
        List<Entry> entries = combine(SocialContentContextStore.likedVideos(context, owner),
                FavoriteStore.load(context), VideoDownloadStore.entries(context));
        Map<String, PlaybackHistoryStore.Item> history = new LinkedHashMap<>();
        for (PlaybackHistoryStore.Item watch : PlaybackHistoryStore.load(context)) history.put(watch.pageUrl, watch);
        ShitTokSeenStore feed = ShitTokSeenStore.get(context);
        for (Entry entry : entries) {
            PlaybackHistoryStore.Item watch = history.get(entry.item.url);
            if (watch != null) {
                entry.fromShows = watch.fromShows;
                entry.position = watch.positionMs;
                entry.duration = watch.durationMs;
                if (entry.item.imageUrl.isEmpty()) entry.item = entry.item.merge(SharedContentReference.historyItem(watch));
            }
            entry.seenInFeed = feed.seen(entry.item.url, entry.item.sourceMediaUrl);
            entry.source = source(entry.item, entry.fromShows);
            if (entry.source.isEmpty() && entry.seenInFeed) entry.source = "ShitTok";
        }
        return entries;
    }

    static List<Entry> combine(List<NativeContentItem> liked, List<FavoriteStore.Item> saved,
                               List<VideoDownloadStore.Entry> files) {
        Map<String, Entry> rows = new LinkedHashMap<>();
        for (NativeContentItem item : liked) {
            if (!item.url.isEmpty()) rows.computeIfAbsent(item.url, k -> new Entry(item)).liked = true;
        }
        for (FavoriteStore.Item bookmark : saved) {
            if (bookmark.url.isEmpty()) continue;
            NativeContentItem item = bookmark.content == null
                    ? OnlyFapVideoMetadata.basic(bookmark.title, bookmark.url, "") : bookmark.content;
            Entry row = rows.computeIfAbsent(bookmark.url, k -> new Entry(item));
            if (row.item != item) row.item = item.isImage() || item.isMeme()
                    ? item.merge(row.item) : row.item.merge(item);
            row.saved = bookmark;
        }
        for (VideoDownloadStore.Entry file : files) {
            if (file.status != DownloadManager.STATUS_SUCCESSFUL) continue;
            NativeContentItem item = file.content == null
                    ? OnlyFapVideoMetadata.basic(file.title, file.pageUrl, file.imageUrl) : file.content;
            String key = item.url.isEmpty() ? "download:" + file.id : item.url;
            Entry row = rows.computeIfAbsent(key, k -> new Entry(item));
            if (row.item != item) row.item = row.item.merge(item);
            if (row.download == null) row.download = file;
        }
        return new ArrayList<>(rows.values());
    }

    private LibraryMedia() {}
}
