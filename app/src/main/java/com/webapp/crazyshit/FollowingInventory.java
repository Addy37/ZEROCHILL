package com.webapp.crazyshit;

import android.content.Context;

import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Demand-driven favorite creator pages and cached gallery inventory. One worker owns its cursors. */
final class FollowingInventory {
    enum State { MORE, NO_FAVORITES, EMPTY, UNAVAILABLE, FAILED }
    private static final int BATCH_SIZE = 12;
    private static final int CACHE_PER_CREATOR = 12;

    static final class Candidate {
        final NativeContentItem item;
        final CreatorGallerySpec creator;

        Candidate(NativeContentItem item, CreatorGallerySpec creator) {
            this.item = item;
            this.creator = creator;
        }
    }

    static final class Batch {
        final List<Candidate> items;
        final State state;

        Batch(List<Candidate> items, State state) {
            this.items = items;
            this.state = state;
        }
    }

    interface PageLoader {
        List<NativeContentItem> load(FavoriteCreatorUpdateScanner.Profile profile, int page) throws IOException;
    }

    private final Context context;
    private final boolean refresh;
    private final PageLoader loader;
    private final ArrayDeque<Gallery> galleries = new ArrayDeque<>();
    private final Set<String> offered = new HashSet<>();
    private final ArrayList<Candidate> ready = new ArrayList<>();
    private boolean initialized, hasFavorites, loadedPage, unavailable, failed;
    private String lastCreator = "";

    FollowingInventory(Context context, boolean refresh) {
        this(context, refresh, null);
    }

    FollowingInventory(Context context, boolean refresh, PageLoader loader) {
        this.context = context.getApplicationContext();
        this.refresh = refresh;
        this.loader = loader;
    }

    Batch next(BooleanSupplier allowed) {
        if (!initialized) initialize();
        // A demand may read three local snapshots and fetch one remote page.
        int visits = 0;
        for (Gallery gallery : galleries) {
            if (visits++ == 3 || !allowed.getAsBoolean()) break;
            if (!refresh || gallery.profiles.isEmpty()) readCache(gallery);
        }
        int remaining = galleries.size();
        while (remaining-- > 0 && allowed.getAsBoolean() && ready.size() < 4) {
            Gallery gallery = galleries.removeFirst();
            boolean requested = readPage(gallery);
            readCache(gallery);
            if (!gallery.cacheRead || !gallery.profiles.isEmpty()) galleries.addLast(gallery);
            if (requested) break;
        }
        galleries.removeIf(gallery -> gallery.cacheRead && gallery.profiles.isEmpty());

        List<Candidate> ranked = order(ready, lastCreator);
        // Let the next creator contribute before using up the first available creator's page.
        int limit = galleries.isEmpty() ? BATCH_SIZE : 4;
        ArrayList<Candidate> items = new ArrayList<>(ranked.subList(0, Math.min(limit, ranked.size())));
        ready.removeAll(items);
        if (!items.isEmpty()) lastCreator = items.get(items.size() - 1).creator.sessionKey;
        if (!galleries.isEmpty() || !ready.isEmpty()) return new Batch(items, State.MORE);
        if (!hasFavorites) return new Batch(items, State.NO_FAVORITES);
        if (failed) return new Batch(items, State.FAILED);
        return new Batch(items, unavailable && !loadedPage ? State.UNAVAILABLE : State.EMPTY);
    }

    private void initialize() {
        initialized = true;
        List<CreatorCatalog.FavoriteGroup> groups = CreatorCatalog.favoriteGroups(context);
        hasFavorites = !groups.isEmpty();
        if (!hasFavorites) return;
        List<JSONObject> records = GalleryIndexWorker.records(context);
        for (CreatorCatalog.FavoriteGroup group : groups) {
            CreatorGallerySpec spec = CreatorGallerySpec.from(group);
            String key = GalleryIndexWorker.resolvedKey(spec.sessionKey, spec.profileHint,
                    spec.cacheKey, spec.seedUrls, records);
            JSONObject record = null;
            for (JSONObject candidate : records) {
                if (key.equals(candidate.optString("key"))) { record = candidate; break; }
            }
            ArrayDeque<ProfileCursor> profiles = profiles(group, spec);
            unavailable |= profiles.isEmpty();
            galleries.addLast(new Gallery(spec, record, profiles));
        }
    }

    private void readCache(Gallery gallery) {
        if (gallery.cacheRead || ready.size() >= 48) return;
        gallery.cacheRead = true;
        int limit = Math.min(48, ready.size() + CACHE_PER_CREATOR);
        if (gallery.record != null) {
            String session = gallery.record.optString("session");
            BunkrGallerySessionStore.Snapshot cached = BunkrGallerySessionStore.restore(context, session);
            if (cached != null) add(gallery, cached.items, limit);
        }
        BunkrGallerySessionStore.Snapshot warm =
                BunkrGallerySessionStore.restoreRecentCreator(context, gallery.spec.sessionKey);
        if (warm != null) add(gallery, warm.items, limit);
        for (String key : gallery.spec.memberSessionKeys) {
            if (ready.size() >= limit) break;
            BunkrGallerySessionStore.Snapshot member = BunkrGallerySessionStore.restoreRecentCreator(context, key);
            if (member != null) add(gallery, member.items, limit);
        }
    }

    private boolean readPage(Gallery gallery) {
        while (!gallery.profiles.isEmpty()) {
            ProfileCursor cursor = gallery.profiles.removeFirst();
            if (!available(cursor.source)) { unavailable = true; continue; }
            JSONObject record = gallery.record == null ? null
                    : GalleryIndexWorker.record(context, gallery.record.optString("key"));
            if (record != null && GalleryIndexWorker.running(record)) {
                // Smart Cache owns the active scan. Consume its published snapshot and let a
                // later explicit refresh pick up its new inventory.
                unavailable = true;
                gallery.profiles.clear();
                return false;
            }
            try {
                List<NativeContentItem> items;
                boolean more;
                if ("pawchive".equals(cursor.source)) {
                    PawchiveRepository.GalleryPage page = new PawchiveRepository().followingVideos(
                            cursor.pawchive, (cursor.page - 1) * PawchiveRepository.PAGE_SIZE);
                    items = page.items;
                    more = page.hasMore;
                } else {
                    items = loader == null ? cursor.profile.fetchPage(context, cursor.page)
                            : loader.load(cursor.profile, cursor.page);
                    more = !items.isEmpty();
                }
                loadedPage = true;
                int newRows = 0;
                for (NativeContentItem item : items)
                    if (item != null && cursor.rows.add(CreatorUpdateIdentity.key(cursor.source, item))) newRows++;
                cursor.repeatedPages = newRows > 0 ? 0 : cursor.repeatedPages + 1;
                cursor.photoPages = items.stream().anyMatch(item -> item != null && item.isVideo())
                        ? 0 : cursor.photoPages + 1;
                if (more && cursor.repeatedPages < 2 && cursor.photoPages < 3) {
                    cursor.page++;
                    gallery.profiles.addLast(cursor);
                }
                add(gallery, items, Integer.MAX_VALUE);
            } catch (IOException | RuntimeException error) {
                failed = true;
            }
            return true;
        }
        return false;
    }

    private void add(Gallery gallery, List<NativeContentItem> items, int limit) {
        // Provider order is the fallback where timestamps are absent.
        for (NativeContentItem item : orderPage(items)) {
            if (ready.size() >= limit) break;
            if (!available(source(item))) { unavailable = true; continue; }
            String url = ShitTokContentIdentity.page(item.url);
            String post = CreatorUpdateIdentity.key(source(item), item);
            String media = ShitTokContentIdentity.media(item.sourceMediaUrl);
            if (offered.contains(url) || offered.contains(post)
                    || (!media.isEmpty() && offered.contains(media))) continue;
            offered.add(url);
            offered.add(post);
            if (!media.isEmpty()) offered.add(media);
            ready.add(new Candidate(item, gallery.spec));
        }
    }

    private static List<NativeContentItem> orderPage(List<NativeContentItem> items) {
        ArrayList<NativeContentItem> videos = new ArrayList<>();
        for (NativeContentItem item : items) if (item != null && item.isVideo() && !item.url.trim().isEmpty()) videos.add(item);
        videos.sort(Comparator.comparingLong((NativeContentItem item) -> item.publishedAtMillis).reversed());
        return videos;
    }

    static List<Candidate> order(List<Candidate> items, String precedingCreator) {
        Map<String, ArrayDeque<Candidate>> byCreator = new LinkedHashMap<>();
        ArrayList<Candidate> sorted = new ArrayList<>(items);
        sorted.sort(Comparator.comparingLong((Candidate candidate) -> candidate.item.publishedAtMillis).reversed());
        for (Candidate candidate : sorted)
            byCreator.computeIfAbsent(candidate.creator.sessionKey, ignored -> new ArrayDeque<>()).add(candidate);
        ArrayList<Candidate> result = new ArrayList<>();
        String previous = precedingCreator;
        while (!byCreator.isEmpty()) {
            String pick = null;
            for (Map.Entry<String, ArrayDeque<Candidate>> entry : byCreator.entrySet()) {
                if (byCreator.size() > 1 && entry.getKey().equals(previous)) continue;
                if (pick == null || entry.getValue().peekFirst().item.publishedAtMillis
                        > byCreator.get(pick).peekFirst().item.publishedAtMillis) pick = entry.getKey();
            }
            ArrayDeque<Candidate> queue = byCreator.get(pick);
            result.add(queue.removeFirst());
            if (queue.isEmpty()) byCreator.remove(pick);
            previous = pick;
        }
        return result;
    }

    static String source(NativeContentItem item) {
        if (PawchiveRepository.isDirectMedia(item.url)) return "pawchive";
        if (OnlyHavenRepository.isOnlyHavenUrl(item.url)) return "onlyhaven";
        if (WikiFeetRepository.isXMediaUrl(item.url) || WikiFeetRepository.isXPageUrl(item.url)) return "wikifeetx";
        return ShitTokAspectPriority.sourceKey(item);
    }

    static boolean available(String source) {
        SourceConfig config = RemoteSourceConfigManager.snapshotOrNull();
        if (config == null) return true;
        if ("onlyhaven".equals(source)) return config.onlyHaven.enabled;
        if (!config.sourceKillSwitchesEnabled) return true;
        if (source.equals("fapello") || source.endsWith("fapello.com")) return config.fapello.enabled;
        if ("bunkr".equals(source)) return config.bunkr.enabled;
        if ("wikifeetx".equals(source)) return config.wikiFeetX.enabled;
        return true;
    }

    private static ArrayDeque<ProfileCursor> profiles(CreatorCatalog.FavoriteGroup group, CreatorGallerySpec spec) {
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        urls.add(spec.item.url);
        for (NativeContentItem member : group.members.values()) {
            urls.add(member.url);
            urls.addAll(member.creatorProfileUrls);
        }
        urls.addAll(spec.seedUrls);
        ArrayDeque<ProfileCursor> profiles = new ArrayDeque<>();
        for (String url : urls) {
            if (url.trim().isEmpty()) continue;
            PawchiveRepository.Creator paw = PawchiveRepository.profile(url, spec.query);
            NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_CREATOR,
                    spec.item.title, url, spec.item.imageUrl, "", "", "", "", spec.query);
            String source = paw == null ? FavoriteCreatorUpdateScanner.profileSource(item) : "pawchive";
            if (!source.isEmpty()) profiles.addLast(new ProfileCursor(source, item, paw));
        }
        if (profiles.isEmpty() && spec.item.url.isEmpty() && !spec.query.isEmpty())
            profiles.add(new ProfileCursor("fapello", spec.item, null));
        return profiles;
    }

    private static final class ProfileCursor {
        final String source;
        final FavoriteCreatorUpdateScanner.Profile profile;
        final PawchiveRepository.Creator pawchive;
        final Set<String> rows = new HashSet<>();
        int page = 1, repeatedPages, photoPages;

        ProfileCursor(String source, NativeContentItem item, PawchiveRepository.Creator pawchive) {
            this.source = source;
            this.profile = new FavoriteCreatorUpdateScanner.Profile(source, item);
            this.pawchive = pawchive;
        }
    }

    private static final class Gallery {
        final CreatorGallerySpec spec;
        final JSONObject record;
        final ArrayDeque<ProfileCursor> profiles;
        boolean cacheRead;

        Gallery(CreatorGallerySpec spec, JSONObject record, ArrayDeque<ProfileCursor> profiles) {
            this.spec = spec;
            this.record = record;
            this.profiles = profiles;
        }
    }
}
