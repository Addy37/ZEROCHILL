package com.webapp.crazyshit;

import android.content.Intent;

import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Search-session metadata only. Pass just the opened album's file pages to its details screen. */
final class AlbumSearchHits {
    private static final String QUERY = "album_search_phrase";
    private static final String ALBUM = "album_search_parent";
    private static final String FILES = "album_search_files";
    private static final int LIMIT = 24;
    private static final Pattern SLUG = Pattern.compile("[a-zA-Z0-9_-]{2,160}");
    private static final Pattern FILE = Pattern.compile("/([fvi])/([a-zA-Z0-9_-]{2,160})/?");
    private final Map<String, LinkedHashMap<String, NativeContentItem>> byAlbum = new LinkedHashMap<>();

    void add(String album, JSONObject hit, String thumbnail) {
        String slug = hit.optString("slug", "").trim();
        String link = hit.optString("file_url", "").trim();
        String route = "f";
        if (!link.isEmpty()) {
            try {
                URI uri = URI.create(link);
                if (!secure(uri) || !pageHost(uri)
                        || uri.getRawQuery() != null || uri.getRawFragment() != null) return;
                Matcher parsed = FILE.matcher(uri.getRawPath());
                if (!parsed.matches() || (!slug.isEmpty() && !slug.equals(parsed.group(2)))) return;
                slug = parsed.group(2);
                route = parsed.group(1);
            } catch (IllegalArgumentException ignored) { return; }
        }
        if (!SLUG.matcher(slug).matches()) return;
        String name = hit.optString("original", "").trim();
        if (name.isEmpty()) name = hit.optString("name", "").trim();
        String mime = hit.optString("mime", "").toLowerCase(Locale.US);
        String ext = hit.optString("ext", "");
        boolean video = "v".equals(route) || mime.startsWith("video/") || "video".equals(mime)
                || BunkrRepository.isPlayableName(ext) || BunkrRepository.isPlayableName(name);
        boolean photo = "i".equals(route) || mime.startsWith("image/") || "image".equals(mime)
                || BunkrRepository.isImageName(ext) || BunkrRepository.isImageName(name);
        if (video == photo) return;
        // Use the same canonical file route as parseAlbumFiles. Never retain the signed download URL.
        String page = "https://bunkr.cr/f/" + slug;
        NativeContentItem item = new NativeContentItem(photo ? NativeContentItem.KIND_IMAGE : NativeContentItem.KIND_MEDIA,
                name.isEmpty() ? slug : limit(name), page, artwork(thumbnail), "", "Bunkr", "");
        LinkedHashMap<String, NativeContentItem> files = byAlbum.computeIfAbsent(album, ignored -> new LinkedHashMap<>());
        if (files.size() < LIMIT) files.putIfAbsent(slug, item);
    }

    /** Preserve first-page order and cover association even when the index repeats albums. */
    AlbumSearchHits append(AlbumSearchHits page) {
        AlbumSearchHits merged = new AlbumSearchHits();
        byAlbum.forEach((album, hits) -> merged.byAlbum.put(album, new LinkedHashMap<>(hits)));
        page.byAlbum.forEach((album, hits) -> {
            Map<String, NativeContentItem> files = merged.byAlbum.computeIfAbsent(album, ignored -> new LinkedHashMap<>());
            hits.forEach((slug, item) -> {
                if (files.size() < LIMIT) files.putIfAbsent(slug, item);
            });
        });
        return merged;
    }

    void attach(Intent intent, NativeContentItem album, String query) {
        if (query == null || query.trim().isEmpty()) return;
        intent.putExtra(QUERY, limit(query.trim()));
        Map<String, NativeContentItem> files = byAlbum.get(album.url);
        if (files == null || files.isEmpty()) return;
        ArrayList<String> data = new ArrayList<>();
        for (NativeContentItem item : files.values()) {
            data.add(item.kind);
            data.add(item.title);
            data.add(item.url);
            data.add(item.imageUrl);
        }
        intent.putExtra(ALBUM, album.url);
        intent.putStringArrayListExtra(FILES, data);
    }

    static String query(Intent intent) {
        String text = intent == null ? null : intent.getStringExtra(QUERY);
        return text == null ? "" : limit(text.trim());
    }

    static List<NativeContentItem> matches(Intent intent, String albumUrl) {
        if (query(intent).isEmpty() || !BunkrRepository.isAlbumUrl(albumUrl)
                || !albumUrl.equals(intent.getStringExtra(ALBUM))) return Collections.emptyList();
        ArrayList<String> data = intent.getStringArrayListExtra(FILES);
        if (data == null || data.size() > LIMIT * 4 || data.size() % 4 != 0) return Collections.emptyList();
        List<NativeContentItem> matches = new ArrayList<>();
        for (int i = 0; i < data.size(); i += 4) {
            String kind = data.get(i), title = data.get(i + 1), page = data.get(i + 2);
            if (!NativeContentItem.KIND_MEDIA.equals(kind) && !NativeContentItem.KIND_IMAGE.equals(kind)) continue;
            if (page == null || title == null || !page.matches("https://bunkr[.]cr/f/[a-zA-Z0-9_-]{2,160}")) continue;
            matches.add(new NativeContentItem(kind, limit(title), page, artwork(data.get(i + 3)), "", "Bunkr", "")
                    .withSourceMedia("", albumUrl));
        }
        return matches;
    }

    private static boolean pageHost(URI uri) {
        // The general Bunkr detector accepts legacy mirror patterns before initialization.
        // Search results must be from a known page host even without a config snapshot.
        return RemoteSourceConfigManager.snapshotOrNull() == null
                ? SocialVideoReference.isPublishedBunkrHost(uri.getHost().toLowerCase(Locale.US))
                : BunkrRepository.isBunkrUrl(uri.toString());
    }

    private static boolean secure(URI uri) {
        return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                && uri.getRawUserInfo() == null && uri.getPort() == -1;
    }

    private static String artwork(String url) {
        if (url == null || url.length() > 1024 || !BunkrRepository.isUsableArtwork(url)) return "";
        URI uri = URI.create(url);
        if (!secure(uri)) return "";
        String host = uri.getHost().toLowerCase(Locale.US);
        SourceConfig config = RemoteSourceConfigManager.snapshotOrNull();
        List<String> allowed = config == null ? java.util.Arrays.asList("cdn.cr", "scdn.st", "bunkr.ru", "bunkrr.su")
                : config.bunkr.cdnHosts;
        for (String cdn : allowed) if (host.equals(cdn) || host.endsWith("." + cdn)) return url;
        return pageHost(uri) ? url : "";
    }

    private static String limit(String value) {
        return value.substring(0, Math.min(value.length(), 256));
    }
}
