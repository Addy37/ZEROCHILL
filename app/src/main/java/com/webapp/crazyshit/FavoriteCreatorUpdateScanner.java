package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;

/** Bounded rotating favorite-profile polling. No gallery session/player/cache warm-up is created. */
final class FavoriteCreatorUpdateScanner {
    static final int MAX_PROFILES_PER_CHECK = 4;
    static final int MAX_MEDIA_PER_PROFILE = 40;
    private static final int MAX_ONLYHAVEN_PAGES = 3;
    private static final int MAX_SEEN = 160;
    private FavoriteCreatorUpdateScanner() { }

    static final class Profile {
        final String source;
        final String name;
        final NativeContentItem item;
        final String watchKey;
        private FapelloRepository.Model model;
        private String album;
        Profile(String source, NativeContentItem item) {
            this.source = source;
            this.item = item;
            name = item.title.isEmpty() ? item.searchQuery : item.title;
            watchKey = "favorite_posts_v2:" + source + ":" + CreatorFavoriteStore.key(item);
        }
        List<NativeContentItem> fetchPage(Context context, int page) throws IOException {
            return fetchPage(context, page, true);
        }

        private List<NativeContentItem> fetchPage(Context context, int page, boolean galleryCache) throws IOException {
            if ("fapello".equals(source)) {
                FapelloRepository repository = new FapelloRepository();
                if (model == null && FapelloRepository.isModelUrl(item.url))
                    model = new FapelloRepository.Model(name, item.url, item.imageUrl);
                if (model == null) for (FapelloRepository.Model candidate : repository.searchConfirmedModels(context, name, 2)) {
                    if (CreatorNameMatcher.normalized(name).equals(CreatorNameMatcher.normalized(candidate.name))
                            || CreatorIdentity.sameReviewedIdentity(name, candidate.name)) { model = candidate; break; }
                }
                if (model == null) throw new IOException("Favorite creator profile not found");
                return galleryCache ? repository.fetchGalleryModelMediaPage(context, model, page).items
                        : repository.fetchModelMedia(context, model, page);
            }
            if ("bunkr".equals(source)) {
                BunkrRepository repository = new BunkrRepository();
                if (album == null && BunkrRepository.isAlbumUrl(item.url)) album = item.url;
                if (album == null) for (NativeContentItem candidate : repository.searchAlbums(context, name, 1)) {
                    String creator = NotificationCoordinator.onlyFapCreatorName(
                            new NotificationCoordinator.ExperienceItem("bunkr", candidate));
                    if (CreatorNameMatcher.normalized(name).equals(CreatorNameMatcher.normalized(creator))) {
                        album = candidate.url;
                        break;
                    }
                }
                if (album == null) throw new IOException("Favorite creator album not found");
                return repository.fetchAlbum(context, album, page);
            }
            if ("wikifeetx".equals(source)) {
                return new WikiFeetRepository().fetchCreatorMedia(context,
                        new WikiFeetRepository.Creator(WikiFeetRepository.Site.WIKIFEET_X,
                                name, item.url, item.imageUrl, 0), page, MAX_MEDIA_PER_PROFILE);
            }
            return Collections.emptyList();
        }

        OnlyHavenRepository.MediaPage fetchOnlyHavenPage(Context context, int page) throws IOException {
            Matcher profile = RemoteSourceConfigManager.snapshot().onlyHaven.creatorUrlPattern.matcher(item.url);
            if (!profile.find() || profile.groupCount() < 2) throw new IOException("Invalid OnlyHaven creator profile");
            return new OnlyHavenRepository().fetchCreatorMediaPage(context, new OnlyHavenRepository.Creator(
                    profile.group(1), profile.group(2), name, item.url, item.imageUrl), page, MAX_MEDIA_PER_PROFILE);
        }

        Scan fetch(Context context) throws IOException {
            return "onlyhaven".equals(source)
                    ? scanOnlyHaven(page -> fetchOnlyHavenPage(context, page))
                    : new Scan(fetchPage(context, 1, false), 1, true);
        }
    }

    interface OnlyHavenPageLoader {
        OnlyHavenRepository.MediaPage load(int page) throws IOException;
    }

    static final class Scan {
        final List<NativeContentItem> items;
        final int page;
        final boolean confirmed;
        final boolean emptyProfile;

        Scan(List<NativeContentItem> items, int page, boolean confirmed) {
            this(items, page, confirmed, false);
        }

        Scan(List<NativeContentItem> items, int page, boolean confirmed, boolean emptyProfile) {
            ArrayList<NativeContentItem> media = new ArrayList<>();
            if (items != null) for (NativeContentItem item : items) {
                if (item == null || !(item.isImage() || item.isVideo()) || item.url.isEmpty()) continue;
                media.add(item);
                if (media.size() == MAX_MEDIA_PER_PROFILE) break;
            }
            this.items = media;
            this.page = page;
            this.confirmed = confirmed;
            this.emptyProfile = emptyProfile;
        }
    }

    static Scan scanOnlyHaven(OnlyHavenPageLoader loader) throws IOException {
        // Preserve the normal single-page poll. Look ahead only when post filtering
        // removes every attachment and the provider still has subsequent posts.
        for (int page = 1; page <= MAX_ONLYHAVEN_PAGES; page++) {
            OnlyHavenRepository.MediaPage result = loader.load(page);
            if (!result.items.isEmpty() || !result.hasNext)
                return new Scan(result.items, page, true, page == 1 && result.rawEmpty);
        }
        return new Scan(Collections.emptyList(), MAX_ONLYHAVEN_PAGES, false);
    }

    static List<Profile> plan(Context context, SharedPreferences state) {
        LinkedHashMap<String, Profile> profiles = new LinkedHashMap<>();
        for (CreatorCatalog.FavoriteGroup group : CreatorCatalog.favoriteGroups(context)) {
            for (NativeContentItem member : group.members.values()) {
                String source = profileSource(member);
                if (source.isEmpty()) continue;
                Profile profile = new Profile(source, member);
                profiles.putIfAbsent(profile.watchKey, profile);
            }
        }
        ArrayList<Profile> ordered = new ArrayList<>(profiles.values());
        ordered.sort(Comparator.comparing(profile -> profile.watchKey));
        if (ordered.isEmpty()) return ordered;
        int start = Math.floorMod(state.getInt("favorite_profile_poll_cursor_v2", 0), ordered.size());
        ArrayList<Profile> selected = new ArrayList<>();
        for (int i = 0; i < Math.min(MAX_PROFILES_PER_CHECK, ordered.size()); i++)
            selected.add(ordered.get((start + i) % ordered.size()));
        state.edit().putInt("favorite_profile_poll_cursor_v2", (start + selected.size()) % ordered.size()).apply();
        return selected;
    }

    static String profileSource(NativeContentItem item) {
        if (WikiFeetRepository.isRetiredItem(item)) return "";
        if (FapelloRepository.isModelUrl(item.url) || item.url.isEmpty()) return "fapello";
        if (OnlyHavenRepository.isOnlyHavenUrl(item.url)) return "onlyhaven";
        if (BunkrRepository.isBunkrUrl(item.url) || BunkrRepository.isBalbumsUrl(item.url)) return "bunkr";
        return WikiFeetRepository.isXProfileUrl(item.url) ? "wikifeetx" : "";
    }

    static NotificationCoordinator.SourceAlert detect(SharedPreferences state, Profile profile,
            List<NativeContentItem> items) {
        return detect(state, profile, new Scan(items, 1, items != null), false);
    }

    /** Advance newly discovered IDs only after their inbox write has succeeded. */
    static void markSeen(SharedPreferences state, Profile profile, List<NativeContentItem> items) {
        detect(state, profile, new Scan(items, 1, items != null), true);
    }

    static NotificationCoordinator.SourceAlert recordUpdates(Context context, SharedPreferences state,
            Profile profile, Scan scan, List<NotificationCoordinator.SourceAlert> persisted) {
        NotificationCoordinator.SourceAlert alert = detect(state, profile, scan, false);
        if (alert != null) {
            persisted.addAll(UpdateInboxStore.record(context, Collections.singletonList(alert),
                    () -> detect(state, profile, scan, true)));
        }
        return alert;
    }

    private static NotificationCoordinator.SourceAlert detect(SharedPreferences state, Profile profile,
            Scan scan, boolean commitNew) {
        if (!scan.confirmed) return null;
        LinkedHashMap<String, NativeContentItem> current = new LinkedHashMap<>();
        for (NativeContentItem item : scan.items)
            current.putIfAbsent(CreatorUpdateIdentity.key(profile.source, item), item);
        boolean onlyHaven = "onlyhaven".equals(profile.source);
        if (current.isEmpty() && !onlyHaven) return null;
        String seenKey = "seen_ids_" + profile.watchKey;
        LinkedHashSet<String> previous = new LinkedHashSet<>();
        String encoded = state.getString(seenKey, "");
        SourceConfig.OnlyHaven config = onlyHaven ? OnlyHavenMedia.currentConfig() : null;
        String legacyPrefix = "onlyhaven:url:";
        if (encoded != null) for (String line : encoded.split("\n")) {
            if (line.isEmpty()) continue;
            if (onlyHaven && line.startsWith(legacyPrefix)) {
                String url = line.substring(legacyPrefix.length());
                if (OnlyHavenMedia.isSiteAsset(url, config, null)) continue;
                line = "onlyhaven:" + OnlyHavenMedia.identity(url, config);
            }
            previous.add(line);
        }
        boolean initialized = state.getBoolean("seen_initialized_" + profile.watchKey, false);
        String coverageKey = "seen_onlyhaven_page_" + profile.watchKey;
        String emptyProfileKey = "seen_onlyhaven_empty_" + profile.watchKey;
        int coveredPage = onlyHaven ? state.getInt(coverageKey, initialized ? 1 : 0) : 1;
        boolean observedNoPosts = onlyHaven && state.getBoolean(emptyProfileKey, false);
        boolean legacyBlank = onlyHaven && initialized && (encoded == null || encoded.isEmpty())
                && !state.contains(emptyProfileKey);
        ArrayList<NativeContentItem> added = new ArrayList<>();
        // Beta 9 sampled only page one. Quietly baseline the first usable page
        // beyond prior coverage, where unseen attachments may predate this watch.
        if (initialized && (scan.page <= coveredPage || observedNoPosts || legacyBlank)) {
            for (java.util.Map.Entry<String, NativeContentItem> entry : current.entrySet()) {
                if (previous.contains(entry.getKey())) continue;
                added.add(entry.getValue());
                // Beta 9 could have written a blank baseline for a filtered page.
                // Allow one first-upload alert without announcing a newly uncovered backlog.
                if (scan.page > coveredPage && legacyBlank) break;
            }
        }
        LinkedHashSet<String> combined = new LinkedHashSet<>(current.keySet());
        combined.addAll(previous);
        StringBuilder saved = new StringBuilder();
        int count = 0;
        for (String id : combined) {
            if (count++ == MAX_SEEN) break;
            if (saved.length() > 0) saved.append('\n');
            saved.append(id);
        }
        if (added.isEmpty() || commitNew) {
            SharedPreferences.Editor edit = state.edit().putString(seenKey, saved.toString())
                    .putBoolean("seen_initialized_" + profile.watchKey, true);
            if (onlyHaven) {
                if (scan.page > coveredPage) edit.putInt(coverageKey, scan.page);
                if (!legacyBlank || scan.emptyProfile || !current.isEmpty()) {
                    boolean waitingForFirstUpload = current.isEmpty() && previous.isEmpty()
                            && (scan.emptyProfile || observedNoPosts);
                    edit.putBoolean(emptyProfileKey, waitingForFirstUpload);
                }
            }
            edit.apply();
        }
        return added.isEmpty() ? null : new NotificationCoordinator.SourceAlert(
                profile.source, profile.source, added, profile.name);
    }
}
