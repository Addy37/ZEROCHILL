package com.webapp.crazyshit;

import android.content.Context;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Worker-owned lookup. The social store's keys are account content hashes, never raw URLs. */
final class CollectionOriginLibrary {
    private final Map<String, List<NativeContentItem>> byMedia = new HashMap<>();
    private final Context app;
    private boolean checkedCatalog;

    CollectionOriginLibrary(Context context, String owner) {
        app = context;
        for (NativeContentItem entry : SocialContentContextStore.knownVideos(context, owner).values()) add(entry);
        for (NativeContentItem entry : VideoDownloadStore.collectionEvidence(context)) add(entry);
    }

    private void add(NativeContentItem entry) {
        if (entry == null || entry.url.isEmpty()) return;
        String key = CollectionOrigin.mediaKey(entry.url);
        index(key, entry);
        if (!entry.sourceMediaUrl.isEmpty()) {
            String asset = CollectionOrigin.mediaKey(entry.sourceMediaUrl);
            if (!asset.equals(key)) index(asset, entry);
        }
    }

    private void index(String key, NativeContentItem entry) {
        if (key.isEmpty()) return;
        byMedia.computeIfAbsent(key, ignored -> new ArrayList<>(1)).add(entry);
    }

    CollectionOrigin.Result find(String url) {
        if (!checkedCatalog && (FapelloRepository.isPostUrl(url) || OnlyHavenRepository.isOnlyHavenUrl(url))) {
            checkedCatalog = true;
            // ShitTok's learned profile can retain the exact originating clip in its referer.
            for (NativeContentItem creator : CreatorCatalog.all(app)) {
                if (creator.uploader.isEmpty() || creator.uploader.equals(creator.url)) continue;
                String profile = CollectionOrigin.profile(creator.url);
                if (profile.isEmpty()) continue;
                boolean fapello = FapelloRepository.isModelUrl(profile) && FapelloRepository.isPostUrl(creator.uploader);
                boolean haven = OnlyHavenRepository.isOnlyHavenUrl(profile)
                        && OnlyHavenRepository.isShareableMedia(creator.uploader, true);
                if (fapello || haven) add(new NativeContentItem(NativeContentItem.KIND_MEDIA, "",
                        creator.uploader, "", "", profile, "", creator.description, creator.title));
            }
        }
        List<NativeContentItem> matches = byMedia.get(CollectionOrigin.mediaKey(url));
        if (matches == null) return null;
        CollectionOrigin.Link creator = CollectionOrigin.Link.NONE, album = CollectionOrigin.Link.NONE;
        String source = "";
        boolean conflictingCreator = false, conflictingAlbum = false, standalone = false;
        for (NativeContentItem item : matches) {
            CollectionOrigin.Result evidence = CollectionOrigin.inspect(item);
            if (evidence.ambiguous()) conflictingCreator = true;
            if (evidence.creator().present()) {
                if (creator.present() && !OnlyFapCreatorResults.profileKey(creator.url())
                        .equals(OnlyFapCreatorResults.profileKey(evidence.creator().url()))) conflictingCreator = true;
                if (!creator.present() || creator.title().isEmpty()) creator = evidence.creator();
            }
            if (evidence.album().present()) {
                if (album.present() && !album.url().equals(evidence.album().url())) conflictingAlbum = true;
                if (!album.present() || album.title().isEmpty()) album = evidence.album();
            }
            if (source.isEmpty() || url.equals(item.url) && !evidence.source().isEmpty()) source = evidence.source();
            standalone |= evidence.standalone();
        }
        return new CollectionOrigin.Result(conflictingCreator ? CollectionOrigin.Link.NONE : creator,
                conflictingAlbum ? CollectionOrigin.Link.NONE : album, source,
                conflictingCreator || conflictingAlbum, standalone);
    }
}
