package com.webapp.crazyshit;

import android.app.Activity;
import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Save a live album link, never a search query, gallery session or resolved media URL. */
final class AlbumBookmarks {
    private AlbumBookmarks() { }

    static String canonical(String url) {
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getPort() != -1 || uri.getUserInfo() != null || uri.getFragment() != null
                    || !uri.getRawPath().matches("/a/[A-Za-z0-9_-]{1,128}/?")) return "";
            if (EromeRepository.isAlbumUrl(url)) return EromeRepository.canonicalAlbum(url);
            if ("bunkr.cr".equalsIgnoreCase(uri.getHost()) || BunkrRepository.isAlbumUrl(url))
                return "https://bunkr.cr" + uri.getRawPath().replaceFirst("/$", "");
        } catch (IllegalArgumentException ignored) { }
        return "";
    }

    static String artwork(String image, boolean erome) {
        if (image.isEmpty() || image.length() > 2048) return "";
        try {
            URI uri = URI.create(image);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getPort() != -1 || !uri.getPath().toLowerCase(Locale.US).matches(".*[.](webp|jpe?g|png|avif)"))
                return "";
            String host = uri.getHost().toLowerCase(Locale.US);
            if (erome ? EromeRepository.isEromeHttpUrl(image)
                    : host.matches("([a-z0-9-]+[.])*(scdn[.]st|cdn[.]cr|bunkr[.]ru|bunkrr[.]su|bunkr[.]cr)"))
                return image.split("[?#]", 2)[0];
        } catch (IllegalArgumentException ignored) { }
        return "";
    }

    static NativeContentItem reference(NativeContentItem album) {
        if (album == null || !album.isSeries()) throw new IllegalArgumentException("Expected an album");
        String url = canonical(album.url);
        if (url.isEmpty()) throw new IllegalArgumentException("Unsupported album");
        boolean erome = EromeRepository.isAlbumUrl(url);
        String source = erome ? "Erome" : "Bunkr";
        String title = album.title.trim();
        if (title.isEmpty()) title = source + " album";
        return new NativeContentItem(NativeContentItem.KIND_SERIES, title.substring(0, Math.min(title.length(), 512)),
                url, artwork(album.imageUrl, erome), "", source, "", source + " album");
    }

    static String label(FavoriteStore.Item item) {
        return EromeRepository.isAlbumUrl(item.url) ? "Erome album" : "Bunkr album";
    }

    static void show(Activity activity, NativeContentItem album) {
        show(activity, album, null);
    }

    static void show(Activity activity, NativeContentItem album, Runnable changed) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        NativeContentItem link;
        try { link = reference(album); }
        catch (IllegalArgumentException invalid) { MediaCollectionPicker.failure(activity); return; }
        List<MediaCollectionStore.Group> groups = MediaCollectionStore.load(activity);
        Set<String> selected = new LinkedHashSet<>();
        String[] labels = new String[groups.size()];
        boolean[] checked = new boolean[groups.size()];
        for (int i = 0; i < groups.size(); i++) {
            MediaCollectionStore.Group group = groups.get(i);
            labels[i] = group.name;
            checked[i] = group.albums.containsKey(link.url);
            if (checked[i]) selected.add(group.id);
        }
        Runnable create = () -> MediaCollectionPicker.name(activity, "Save album as collection",
                link.title.substring(0, Math.min(link.title.length(), MediaCollectionStore.MAX_NAME)),
                name -> save(activity, link, selected, name, changed));
        if (groups.isEmpty()) { create.run(); return; }
        new ZeroChillDialog.Builder(activity).setTitle("Save album to collections")
                .setMultiChoiceItems(labels, checked, (dialog, index, value) -> {
                    String id = groups.get(index).id;
                    if (value) selected.add(id); else selected.remove(id);
                })
                .setNeutralButton("+ New collection", (dialog, which) -> create.run())
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Done", (dialog, which) -> {
                    try { save(activity, link, selected, null, changed); }
                    catch (Exception error) { MediaCollectionPicker.failure(activity); }
                }).show();
    }

    private static void save(Activity activity, NativeContentItem link, Set<String> selected,
            String name, Runnable changed) throws Exception {
        int count = MediaCollectionStore.assignAlbum(activity, link, selected, name);
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.LIBRARY, ZeroChillDiagnostics.Event.ALBUM_BOOKMARK,
                SmartCacheDiagnostics.provider(link.url), count);
        ZeroChillToast.makeText(activity, count == 0 ? "Album removed from collections"
                : "Album saved to My Collections", ZeroChillToast.LENGTH_SHORT).show();
        if (changed != null) changed.run();
    }
}
