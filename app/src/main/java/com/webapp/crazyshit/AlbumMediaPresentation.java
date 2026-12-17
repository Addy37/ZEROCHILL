package com.webapp.crazyshit;

import java.util.ArrayList;
import java.util.List;

/** Layout and viewer filter policy for mixed-media albums. */
final class AlbumMediaPresentation {
    static final int ALL = 0;
    static final int PICTURES = 1;
    static final int VIDEOS = 2;

    static int normalize(int filter) {
        return filter >= ALL && filter <= VIDEOS ? filter : ALL;
    }

    static int availableFilter(int selected, int pictures, int videos) {
        if (pictures == 0 || videos == 0) return ALL;
        return normalize(selected);
    }

    static List<NativeContentItem> pictures(List<NativeContentItem> items) {
        List<NativeContentItem> result = new ArrayList<>();
        for (NativeContentItem item : items) {
            if (item != null && item.isImage()) result.add(item);
        }
        return result;
    }

    static List<NativeContentItem> visible(List<NativeContentItem> items, int filter) {
        List<NativeContentItem> result = new ArrayList<>();
        for (NativeContentItem item : items) {
            if (item == null) continue;
            if (item.isImage() && filter != VIDEOS || item.isVideo() && filter != PICTURES)
                result.add(item);
        }
        return result;
    }

    // Match both original file names and display names with punctuation cleaned up.
    static String searchable(String text) {
        StringBuilder out = new StringBuilder(text.length());
        boolean gap = false;
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isLetterOrDigit(c)) {
                if (gap) out.append(' ');
                out.appendCodePoint(Character.toLowerCase(c));
                gap = false;
            } else gap = out.length() > 0;
        }
        return out.toString();
    }

    static List<NativeContentItem> matching(List<NativeContentItem> items, String query) {
        String raw = query.trim().toLowerCase(java.util.Locale.ROOT);
        if (raw.isEmpty()) return items;
        String phrase = searchable(raw);
        List<NativeContentItem> result = new ArrayList<>();
        for (NativeContentItem item : items) {
            if (matches(item.title, raw, phrase) || (!item.sourceMediaUrl.isEmpty()
                    && matches(fileName(item.sourceMediaUrl), raw, phrase))) result.add(item);
        }
        return result;
    }

    private static boolean matches(String name, String raw, String phrase) {
        return name.toLowerCase(java.util.Locale.ROOT).contains(raw)
                || (!phrase.isEmpty() && searchable(name).contains(phrase));
    }

    // Erome often supplies only an album title. Exclude signatures and parent paths.
    private static String fileName(String source) {
        try {
            String path = java.net.URI.create(source).getPath();
            if (path != null) return path.substring(path.lastIndexOf('/') + 1);
        } catch (IllegalArgumentException ignored) { }
        return "";
    }

    static String viewerFilter(int filter) {
        switch (normalize(filter)) {
            case PICTURES: return BunkrGalleryActivity.FILTER_PICTURES;
            case VIDEOS: return BunkrGalleryActivity.FILTER_VIDEOS;
            default: return BunkrGalleryActivity.FILTER_ALL;
        }
    }

    static String countLabel(int pictures, int videos) {
        return pictures + (pictures == 1 ? " picture" : " pictures")
                + " · " + videos + (videos == 1 ? " video" : " videos");
    }
}
