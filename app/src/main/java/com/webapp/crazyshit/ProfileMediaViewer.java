package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Account-scoped, in-memory snapshot of media that a profile has already disclosed. */
final class ProfileMediaViewer {
    static final String ACCOUNT = "profile_viewer_account";
    static final String POSITIONS = "profile_viewer_positions";
    private ProfileMediaViewer() {}

    static NativeContentItem item(ProfileContent.Tile tile) {
        if (tile == null || tile.creator != null || tile.contents != null) return null;
        NativeContentItem media = tile.media;
        if (tile.video != null && (media == null || !tile.video.pageUrl.equals(media.url)))
            media = new NativeContentItem(NativeContentItem.KIND_MEDIA, tile.video.title,
                    tile.video.pageUrl, tile.video.thumbnailUrl, "", "", "");
        if (media == null || media.url.isEmpty() || WikiFeetRepository.isRetiredItem(media)
                || (!media.isVideo() && !media.isImage())) return null;
        LibraryPlayback.Route route = LibraryPlayback.route(media);
        if (route == LibraryPlayback.Route.EROME_ALBUM || route == LibraryPlayback.Route.BUNKR_ALBUM) return null;
        return media;
    }

    static ArrayList<NativeContentItem> queue(List<ProfileContent.Tile> rows, ProfileContent.Tile selected) {
        LinkedHashMap<String, NativeContentItem> media = new LinkedHashMap<>();
        for (ProfileContent.Tile row : rows) {
            NativeContentItem item = item(row);
            if (item != null) media.putIfAbsent(item.url, item);
        }
        NativeContentItem start = item(selected);
        if (start != null) media.putIfAbsent(start.url, start);
        return new ArrayList<>(media.values());
    }

    static boolean open(Activity host, List<ProfileContent.Tile> rows, ProfileContent.Tile selected, String title) {
        NativeContentItem start = item(selected);
        if (start == null) return false;
        String account = ZeroChillSessionStore.currentUserId(host);
        if (account.isEmpty() || host.isFinishing() || host.isDestroyed()) return true;
        String session = BunkrGallerySessionStore.create(title, "");
        BunkrGallerySessionStore.replace(session, queue(rows, selected), 1, true);
        host.startActivity(new Intent(host, BunkrGalleryActivity.class)
                .putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, session)
                .putExtra(BunkrGalleryActivity.EXTRA_TITLE, title)
                .putExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL, start.url)
                .putExtra(ACCOUNT, account));
        return true;
    }
}
