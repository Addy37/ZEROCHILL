package com.webapp.crazyshit;

import android.content.Context;
import android.util.JsonReader;
import android.util.JsonToken;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/** Reverse lookup for old saves which lost the gallery key. One local pass per collection. */
final class GalleryOriginIndex {
    private static final int MAX_FILES = 192;
    private static final long MAX_BYTES = 96L * 1024 * 1024;
    private static final CollectionOrigin.Result NONE = new CollectionOrigin.Result(
            CollectionOrigin.Link.NONE, CollectionOrigin.Link.NONE, "", false, false);

    private final Context app;
    private volatile Map<String, CollectionOrigin.Result> found = Map.of();

    GalleryOriginIndex(Context context) {
        app = context.getApplicationContext();
    }

    CollectionOrigin.Result find(String url) {
        return found.getOrDefault(url, NONE);
    }

    void scan(Collection<String> urls) {
        scan(urls, () -> false);
    }

    /** Worker only. Do not restore sessions, touch Smart Cache's LRU or read a snapshot per tile. */
    void scan(Collection<String> urls, BooleanSupplier cancelled) {
        Targets targets = new Targets(urls);
        if (targets.byUrl.isEmpty() || cancelled.getAsBoolean()) return;
        Galleries specs = new Galleries();
        for (String id : BunkrGallerySessionStore.collectionSessionIds()) {
            if (cancelled.getAsBoolean()) return;
            BunkrGallerySessionStore.Snapshot session = BunkrGallerySessionStore.committedSnapshot(id);
            if (session == null || session.items.isEmpty()) continue;
            Snapshot snapshot = new Snapshot();
            snapshot.key = session.creatorQuery;
            snapshot.album = session.albumUrl;
            snapshot.title = session.title;
            // The viewer appends pinned favorites and provisional thumbnails beyond committedCount.
            for (int i = 0; i < Math.min(session.items.size(), GalleryIndexQueue.MAX_ITEMS); i++) {
                NativeContentItem item = session.items.get(i);
                if (targets.lookup(item.url) != null) snapshot.hits.add(item);
            }
            if (snapshot.hits.isEmpty()) continue;
            if (!session.cursor.isEmpty()) {
                try (JsonReader cursor = new JsonReader(new StringReader(session.cursor))) {
                    snapshot.readCursor(cursor, targets);
                } catch (IOException | RuntimeException ignored) { continue; }
            }
            snapshot.collect(targets, specs);
        }
        long remaining = MAX_BYTES;
        int files = 0;
        for (File file : ScreenSnapshotStore.originSnapshots(app)) {
            if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) return;
            if (++files > MAX_FILES) break;
            long bytes = file.length();
            if (bytes > remaining) continue;
            remaining -= bytes;
            // Open a read-only descriptor to the published file. Atomic replacement leaves this
            // descriptor intact. Never hold the persistence lock while parsing a large gallery.
            try (JsonReader reader = new JsonReader(new InputStreamReader(
                    new FileInputStream(file), StandardCharsets.UTF_8))) {
                Snapshot snapshot = new Snapshot();
                snapshot.read(reader, targets, cancelled);
                if (!snapshot.hits.isEmpty()) snapshot.collect(targets, specs);
            } catch (IOException | RuntimeException ignored) {
                // Missing, expired or damaged snapshots provide no evidence.
            }
        }
        Map<String, CollectionOrigin.Result> result = new HashMap<>();
        targets.byUrl.forEach((url, match) -> {
            CollectionOrigin.Result origin = match.result();
            if (!NONE.equals(origin)) result.put(url, origin);
        });
        found = result;
    }

    /** Catalog names are never used as match keys. Rebuild a launch only for the exact session. */
    private final class Galleries {
        final Map<String, CreatorGallerySpec> bySession = new HashMap<>();
        boolean catalogLoaded;

        Galleries() {
            for (JSONObject record : GalleryIndexWorker.records(app)) {
                CreatorGallerySpec spec = CreatorGallerySpec.fromPrepared(record);
                if (spec != null) bySession.put(spec.sessionKey, spec);
            }
        }

        CreatorGallerySpec get(String key, String query) {
            if (key.isBlank()) return null;
            if (bySession.containsKey(key)) return bySession.get(key);
            if (!query.isBlank()) {
                CreatorGallerySpec plain = CreatorGallerySpec.from(new NativeContentItem(
                        NativeContentItem.KIND_CREATOR, query, "", "", "", "", "", "", query));
                if (key.equals(plain.sessionKey) || key.equals(query)) return plain;
            }
            if (!catalogLoaded && key.startsWith("creator-gallery:")) {
                catalogLoaded = true;
                for (CreatorCatalog.FavoriteGroup group : CreatorCatalog.favoriteGroups(app))
                    add(CreatorGallerySpec.from(group));
                for (NativeContentItem candidate : CreatorCatalog.all(app))
                    if (!WikiFeetRepository.isRetiredItem(candidate)) add(CreatorGallerySpec.from(candidate));
            }
            return bySession.get(key);
        }

        void add(CreatorGallerySpec spec) {
            bySession.putIfAbsent(spec.sessionKey, spec);
        }
    }

    private static final class Targets {
        private static final Pattern ASSET_ID = Pattern.compile("^.*_([0-9]+)(?:_[0-9]+px?)?[.].+$");
        final Map<String, Match> byUrl = new HashMap<>(), byKey = new HashMap<>();
        // Avoid running every provider's URL parser for tens of thousands of unrelated files.
        final Set<String> tokens = new HashSet<>();

        Targets(Collection<String> urls) {
            for (String url : urls) {
                if (byUrl.size() >= MediaCollectionStore.MAX_MEMBERSHIPS) break;
                String key = CollectionOrigin.mediaKey(url);
                if (key.isEmpty()) continue;
                byUrl.put(url, byKey.computeIfAbsent(key, ignored -> new Match()));
                tokens.add(token(url));
            }
        }

        Match lookup(String url) {
            Match exact = byUrl.get(url);
            if (exact != null || (!tokens.contains(token(url)) && !url.contains("erome.com/"))) return exact;
            return byKey.get(CollectionOrigin.mediaKey(url));
        }

        // This inexpensive filter cannot grant a match. Only the qualified media key can.
        private static String token(String url) {
            int end = url.indexOf('?');
            if (end < 0) end = url.length();
            int fragment = url.indexOf('#');
            if (fragment >= 0 && fragment < end) end = fragment;
            while (end > 0 && url.charAt(end - 1) == '/') end--;
            int slash = url.lastIndexOf('/', end - 1);
            if (slash < 0) return "";
            int media = url.indexOf("/media/");
            if (media >= 0 && media + 7 < slash) return url.substring(media + 7, slash);
            String tail = url.substring(slash + 1, end);
            if (url.contains("/content/") && tail.contains("_"))
                return ASSET_ID.matcher(tail).replaceFirst("$1");
            return tail;
        }
    }

    private static final class Snapshot {
        String key = "", query = "", title = "", album = "";
        final List<NativeContentItem> hits = new ArrayList<>();
        Set<String> members;

        void read(JsonReader reader, Targets targets, BooleanSupplier cancelled) throws IOException {
            reader.beginObject();
            while (reader.hasNext()) {
                switch (reader.nextName()) {
                    case "title" -> title = reader.nextString();
                    case "album" -> album = reader.nextString();
                    case "query" -> key = reader.nextString();
                    case "cursor" -> readCursor(reader, targets);
                    case "items" -> {
                        reader.beginArray();
                        int count = 0;
                        while (reader.hasNext()) {
                            if (++count > GalleryIndexQueue.MAX_ITEMS) throw new IOException("Oversized gallery");
                            if ((count & 511) == 0 && cancelled.getAsBoolean()) throw new IOException("Cancelled");
                            readItem(reader, targets);
                        }
                        reader.endArray();
                    }
                    default -> reader.skipValue();
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Unexpected snapshot data");
        }

        void readCursor(JsonReader reader, Targets targets) throws IOException {
            reader.beginObject();
            while (reader.hasNext()) {
                switch (reader.nextName()) {
                    case "query" -> query = reader.nextString();
                    case "media" -> {
                        // Older sessions can include viewer-only pinned favorites. When the provider's
                        // own URL list survives, require membership there too. Prepared indexes omit it.
                        members = new HashSet<>();
                        reader.beginArray();
                        while (reader.hasNext()) {
                            String url = reader.nextString();
                            if (targets.lookup(url) != null) members.add(url);
                        }
                        reader.endArray();
                    }
                    default -> reader.skipValue();
                }
            }
            reader.endObject();
        }

        private void readItem(JsonReader reader, Targets targets) throws IOException {
            // ContentItemCodec stores kind, name and url first. Materialize only matched rows.
            String kind = "", name = "", url = "", image = "", uploader = "", description = "";
            String search = "", sourcePage = "", sourceMedia = "";
            ArrayList<String> profiles = null;
            reader.beginObject();
            while (reader.hasNext()) {
                String field = reader.nextName();
                switch (field) {
                    case "kind" -> kind = reader.nextString();
                    case "name" -> name = reader.nextString();
                    case "url" -> {
                        url = reader.nextString();
                        if (targets.lookup(url) == null) {
                            while (reader.hasNext()) { reader.nextName(); reader.skipValue(); }
                            reader.endObject();
                            return;
                        }
                    }
                    case "image" -> image = reader.nextString();
                    case "referer" -> uploader = reader.nextString();
                    case "description" -> description = reader.nextString();
                    case "query" -> search = reader.nextString();
                    case "sourcePageUrl" -> sourcePage = reader.nextString();
                    case "sourceMediaUrl" -> sourceMedia = reader.nextString();
                    case "creatorProfiles" -> {
                        profiles = new ArrayList<>();
                        reader.beginArray();
                        while (reader.hasNext()) {
                            if (profiles.size() < 8) profiles.add(reader.nextString());
                            else reader.skipValue();
                        }
                        reader.endArray();
                    }
                    default -> reader.skipValue();
                }
            }
            reader.endObject();
            if (url.isEmpty()) return;
            NativeContentItem item = new NativeContentItem(kind, name, url, image, "", uploader, "",
                    description, search).withSourceMedia(sourceMedia, sourcePage);
            hits.add(profiles == null ? item : item.withCreatorIdentity(List.of(), profiles));
        }

        void collect(Targets targets, Galleries specs) {
            CreatorGallerySpec gallery = specs.get(key, query);
            String parent = key.isBlank() ? AlbumBookmarks.canonical(album) : "";
            for (NativeContentItem item : hits) {
                if (!(item.isVideo() || item.isImage()) || WikiFeetRepository.isRetiredItem(item)) continue;
                Match match = targets.lookup(item.url);
                if (match == null) continue;
                match.add(CollectionOrigin.inspect(item), members == null || members.contains(item.url) ? gallery : null);
                if (!parent.isEmpty() && CollectionOrigin.provider(parent) == CollectionOrigin.provider(item.url))
                    match.album.add(new CollectionOrigin.Link(parent, CollectionOrigin.cleanTitle(title)));
            }
        }
    }

    /** An individual item profile is stronger than gallery membership. Albums are independent. */
    private static final class Match {
        final Choice profile = new Choice(), gallery = new Choice(), album = new Choice();
        String source = "";

        void add(CollectionOrigin.Result origin, CreatorGallerySpec spec) {
            profile.conflict |= origin.ambiguous();
            profile.add(origin.creator());
            album.add(origin.album());
            if (source.isEmpty()) source = origin.source();
            if (spec != null) gallery.add(new CollectionOrigin.Link(
                    spec.sessionKey, CollectionOrigin.cleanTitle(spec.item.title), spec));
        }

        CollectionOrigin.Result result() {
            Choice creator = profile.link.present() || profile.conflict ? profile : gallery;
            return new CollectionOrigin.Result(creator.get(), album.get(), source,
                    creator.conflict || album.conflict, false);
        }
    }

    private static final class Choice {
        CollectionOrigin.Link link = CollectionOrigin.Link.NONE;
        boolean conflict;

        void add(CollectionOrigin.Link next) {
            if (!next.present()) return;
            if (link.present() && !link.url().equals(next.url())
                    && (link.gallery() != null || !OnlyFapCreatorResults.profileKey(link.url())
                    .equals(OnlyFapCreatorResults.profileKey(next.url())))) conflict = true;
            else if (!link.present() || link.title().isEmpty()) link = next;
        }

        CollectionOrigin.Link get() { return conflict ? CollectionOrigin.Link.NONE : link; }
    }
}
