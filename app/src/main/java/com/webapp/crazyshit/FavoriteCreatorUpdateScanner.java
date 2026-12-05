package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;

/** Bounded rotating favorite-profile polling. No gallery session/player/cache warm-up is created. */
final class FavoriteCreatorUpdateScanner {
    static final int MAX_PROFILES_PER_CHECK = 4;
    static final int MAX_MEDIA_PER_PROFILE = 40;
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
            if ("onlyhaven".equals(source)) {
                Matcher profile = RemoteSourceConfigManager.snapshot().onlyHaven.creatorUrlPattern.matcher(item.url);
                if (!profile.find() || profile.groupCount() < 2) throw new IOException("Invalid OnlyHaven creator profile");
                return new OnlyHavenRepository().fetchCreatorMedia(context, new OnlyHavenRepository.Creator(
                        profile.group(1), profile.group(2), name, item.url, item.imageUrl), page, MAX_MEDIA_PER_PROFILE);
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
            return java.util.Collections.emptyList();
        }

        List<NativeContentItem> fetch(Context context) throws IOException {
            List<NativeContentItem> result = fetchPage(context, 1, false);
            ArrayList<NativeContentItem> media = new ArrayList<>();
            for (NativeContentItem content : result) {
                if (content == null || !(content.isImage() || content.isVideo()) || content.url.isEmpty()) continue;
                media.add(content);
                if (media.size() == MAX_MEDIA_PER_PROFILE) break;
            }
            return media;
        }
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
        return detect(state, profile, items, false);
    }

    /** Advance newly discovered IDs only after their inbox write has succeeded. */
    static void markSeen(SharedPreferences state, Profile profile, List<NativeContentItem> items) {
        detect(state, profile, items, true);
    }

    private static NotificationCoordinator.SourceAlert detect(SharedPreferences state, Profile profile,
            List<NativeContentItem> items, boolean commitNew) {
        LinkedHashMap<String, NativeContentItem> current = new LinkedHashMap<>();
        if (items != null) for (NativeContentItem item : items) {
            if (item == null || !(item.isImage() || item.isVideo()) || item.url.isEmpty()) continue;
            current.putIfAbsent(CreatorUpdateIdentity.key(profile.source, item), item);
            if (current.size() == MAX_MEDIA_PER_PROFILE) break;
        }
        boolean onlyHaven = "onlyhaven".equals(profile.source);
        if (current.isEmpty() && (!onlyHaven || items == null)) return null;
        String seenKey = "seen_ids_" + profile.watchKey;
        LinkedHashSet<String> previous = new LinkedHashSet<>();
        String encoded = state.getString(seenKey, "");
        SourceConfig.OnlyHaven config = onlyHaven ? RemoteSourceConfigManager.snapshot().onlyHaven : null;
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
        ArrayList<NativeContentItem> added = new ArrayList<>();
        if (initialized) for (java.util.Map.Entry<String, NativeContentItem> entry : current.entrySet())
            if (!previous.contains(entry.getKey())) added.add(entry.getValue());
        LinkedHashSet<String> combined = new LinkedHashSet<>(current.keySet());
        combined.addAll(previous);
        StringBuilder saved = new StringBuilder();
        int count = 0;
        for (String id : combined) {
            if (count++ == MAX_SEEN) break;
            if (saved.length() > 0) saved.append('\n');
            saved.append(id);
        }
        if (added.isEmpty() || commitNew) state.edit().putString(seenKey, saved.toString())
                .putBoolean("seen_initialized_" + profile.watchKey, true).apply();
        return added.isEmpty() ? null : new NotificationCoordinator.SourceAlert(
                profile.source, profile.source, added, profile.name);
    }
}
