package com.webapp.crazyshit;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Combines creator cards using profile identity and explicitly reviewed aliases. */
final class OnlyFapCreatorResults {
    private OnlyFapCreatorResults() { }

    static String key(NativeContentItem item) {
        String profile = profileKey(item.url);
        if (!profile.isEmpty()) return "profile:" + profile;
        return "name:" + CreatorIdentity.key(item.title)
                + (item.creatorAliases.isEmpty() ? "" : ":" + item.creatorAliases.get(0));
    }

    static int rank(NativeContentItem item, String query) {
        int rank = Math.min(CreatorNameMatcher.rank(item.title, query),
                CreatorNameMatcher.rank(item.searchQuery, query));
        for (String alias : item.creatorAliases) {
            rank = Math.min(rank, CreatorNameMatcher.rank(alias, query));
        }
        return rank;
    }

    static List<NativeContentItem> merge(List<NativeContentItem> local,
                                         List<NativeContentItem> live, int limit) {
        ArrayList<NativeContentItem> input = new ArrayList<>();
        if (local != null) input.addAll(local);
        if (live != null) input.addAll(live);
        ArrayList<NativeContentItem> result = new ArrayList<>();
        ArrayList<Set<String>> profiles = new ArrayList<>();
        ArrayList<String> names = new ArrayList<>();
        Map<String, Set<String>> profilesByName = new HashMap<>();
        for (NativeContentItem item : input) {
            if (!usable(item)) continue;
            String profile = profileKey(item.url);
            if (!profile.isEmpty()) {
                profilesByName.computeIfAbsent(CreatorIdentity.key(item.title),
                        unused -> new LinkedHashSet<>()).add(profile);
            }
        }
        for (NativeContentItem item : input) {
            if (!usable(item)) continue;
            Set<String> itemProfiles = profileKeys(item);
            String name = CreatorIdentity.key(item.title);
            Set<String> namedProfiles = profilesByName.get(name);
            boolean uniqueName = namedProfiles == null || namedProfiles.size() <= 1;
            boolean reviewedName = CreatorIdentity.reviewed(item.title);
            int match = -1;
            for (int i = 0; i < result.size(); i++) {
                Set<String> existingProfiles = profiles.get(i);
                boolean sameName = name.equals(names.get(i));
                boolean reviewed = sameName && reviewedName
                        && compatibleSources(existingProfiles, itemProfiles);
                boolean placeholder = sameName && uniqueName
                        && canEnrichPlaceholder(result.get(i), existingProfiles, item, itemProfiles);
                boolean isolatedPawchive = PawchiveRepository.isProfile(item.url)
                        || PawchiveRepository.isProfile(result.get(i).url);
                boolean mirroredAccount = compatibleSources(existingProfiles, itemProfiles)
                        && sameUpstreamAccount(result.get(i), item, sameName);
                if (overlaps(existingProfiles, itemProfiles) || mirroredAccount
                        || (!isolatedPawchive && (reviewed || placeholder))) {
                    match = i;
                    break;
                }
            }
            if (match < 0) {
                result.add(PawchiveRepository.isProfile(item.url) ? item : titled(item, CreatorIdentity.display(item.title)));
                profiles.add(itemProfiles);
                names.add(name);
            } else {
                boolean expandsProfiles = !profiles.get(match).containsAll(itemProfiles);
                NativeContentItem previous = result.get(match);
                NativeContentItem combined = combine(previous, item);
                result.set(match, combined);
                profiles.set(match, profileKeys(combined));
                // A newly arrived record can bridge two previously separate rows.
                // Collapse only explicitly overlapping profile sets, never a name
                // resemblance alone. Keep the first row's position and existing route preference.
                for (int i = match + 1; expandsProfiles && i < result.size();) {
                    if (!overlaps(profiles.get(match), profiles.get(i))) {
                        i++;
                        continue;
                    }
                    combined = combine(result.get(match), result.get(i));
                    result.set(match, combined);
                    profiles.set(match, profileKeys(combined));
                    result.remove(i);
                    profiles.remove(i);
                    names.remove(i);
                }
            }
        }
        return result.size() > limit ? new ArrayList<>(result.subList(0, limit)) : result;
    }

    // Candidate names are intentionally separate from the identity decision.
    // Require independent account evidence before linking two profiles.
    static boolean likelySameName(String first, String second) {
        String a = CreatorIdentity.key(first).replace(" ", "");
        String b = CreatorIdentity.key(second).replace(" ", "");
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        // Only longer handles receive one-edit tolerance. Short/common handles
        // and different numeric account suffixes must not be blurred together.
        if (Math.min(a.length(), b.length()) < 8 || Math.abs(a.length() - b.length()) > 1
                || !a.replaceAll("[^0-9]", "").equals(b.replaceAll("[^0-9]", ""))) return false;
        if (a.length() > b.length()) { String swap = a; a = b; b = swap; }
        int left = 0, right = 0, edits = 0;
        while (left < a.length() && right < b.length()) {
            if (a.charAt(left) == b.charAt(right)) { left++; right++; }
            else {
                if (++edits > 1) return false;
                if (a.length() == b.length()) left++;
                right++;
            }
        }
        return edits + (b.length() - right) <= 1;
    }

    // The two mirrors expose an upstream service and account ID in their profile routes.
    // Require independent account evidence and a compatible name, or a reviewed link.
    private static boolean sameUpstreamAccount(NativeContentItem first, NativeContentItem second, boolean sameName) {
        ArrayList<String> a = new ArrayList<>(first.creatorProfileUrls);
        ArrayList<String> b = new ArrayList<>(second.creatorProfileUrls);
        a.add(first.url); b.add(second.url);
        for (String left : a) for (String right : b) {
            if (ReviewedCreatorProfiles.linked(left, right)
                    || mirroredProfiles(left, right)
                        && (sameName || likelySameName(first.title, second.title))) return true;
        }
        return false;
    }

    static boolean mirroredProfiles(String a, String b) {
        PawchiveRepository.Creator paw = PawchiveRepository.profile(a, "");
        String haven = b;
        if (paw == null) { paw = PawchiveRepository.profile(b, ""); haven = a; }
        if (paw == null || !OnlyHavenRepository.isOnlyHavenUrl(haven)) return false;
        try {
            URI url = new URI(haven);
            if (!"https".equalsIgnoreCase(url.getScheme())) return false;
            String path = url.getPath();
            if (path == null) return false;
            String[] parts = path.replaceAll("/+$", "").split("/");
            return parts.length == 4 && "creators".equals(parts[1])
                    && paw.service.equalsIgnoreCase(parts[2]) && paw.id.equals(parts[3]);
        } catch (Exception ignored) { return false; }
    }

    /** In the full-result list, prioritize actual source profiles over name-only suggestions. */
    static List<NativeContentItem> prioritizeConfirmed(List<NativeContentItem> items, int limit) {
        ArrayList<NativeContentItem> sorted = new ArrayList<>(items);
        sorted.sort(java.util.Comparator.comparing(OnlyFapCreatorResults::unresolved));
        return sorted.size() > limit ? new ArrayList<>(sorted.subList(0, limit)) : sorted;
    }

    static boolean unresolved(NativeContentItem item) {
        return OnlyFapSearchSource.labels(item).isEmpty();
    }

    private static boolean canEnrichPlaceholder(NativeContentItem previous, Set<String> existingProfiles,
                                                NativeContentItem item, Set<String> itemProfiles) {
        if (!existingProfiles.isEmpty() && !itemProfiles.isEmpty()) return false;
        NativeContentItem placeholder = existingProfiles.isEmpty() ? previous : item;
        NativeContentItem other = existingProfiles.isEmpty() ? item : previous;
        if (placeholder.creatorAliases.isEmpty()) return true;
        for (String alias : placeholder.creatorAliases) {
            for (String otherAlias : other.creatorAliases) {
                if (CreatorGalleryMatch.exactName(alias, otherAlias)) return true;
            }
        }
        return false;
    }

    private static boolean usable(NativeContentItem item) {
        return item != null && item.isCreator() && !WikiFeetRepository.isRetiredItem(item)
                && !CreatorIdentity.key(item.title).isEmpty();
    }

    /** Both inputs have already been established as the same creator. */
    static NativeContentItem combine(NativeContentItem first, NativeContentItem second) {
        LinkedHashSet<String> aliases = new LinkedHashSet<>(first.creatorAliases);
        aliases.addAll(second.creatorAliases);
        LinkedHashSet<String> profiles = new LinkedHashSet<>(first.creatorProfileUrls);
        profiles.addAll(second.creatorProfileUrls);
        if (!first.url.isEmpty()) profiles.add(first.url);
        if (!second.url.isEmpty()) profiles.add(second.url);

        NativeContentItem updated = second.merge(first);
        NativeContentItem route = first.url.isEmpty()
                || FapelloRepository.isModelUrl(second.url) && !FapelloRepository.isModelUrl(first.url)
                || PawchiveRepository.isProfile(first.url) && OnlyHavenRepository.isOnlyHavenUrl(second.url)
                ? second : first;
        NativeContentItem artwork = second.imageUrl.isEmpty() ? first : second;
        // A linked mirror may advertise a non-working icon. Prefer the existing native
        // creator picture instead of replacing it with the Pawchive icon on arrival.
        if (PawchiveRepository.isProfile(first.url) && OnlyHavenRepository.isOnlyHavenUrl(second.url)
                && !second.imageUrl.isEmpty()) artwork = second;
        else if (OnlyHavenRepository.isOnlyHavenUrl(first.url) && PawchiveRepository.isProfile(second.url)
                && !first.imageUrl.isEmpty()) artwork = first;
        String name = PawchiveRepository.isProfile(route.url) ? updated.title : CreatorIdentity.display(first.title);
        return new NativeContentItem(updated.kind, name, route.url,
                artwork.imageUrl, updated.views, artwork.uploader, updated.comments, updated.description,
                route.searchQuery, updated.publishedAtMillis, updated.aspectRatioHint)
                .withCreatorIdentity(new ArrayList<>(aliases), new ArrayList<>(profiles));
    }

    private static NativeContentItem titled(NativeContentItem item, String title) {
        if (title.equals(item.title)) return item;
        return new NativeContentItem(item.kind, title, item.url, item.imageUrl,
                item.views, item.uploader, item.comments, item.description,
                item.searchQuery, item.publishedAtMillis, item.aspectRatioHint)
                .withCreatorIdentity(item.creatorAliases, item.creatorProfileUrls);
    }

    private static Set<String> profileKeys(NativeContentItem item) {
        Set<String> result = new LinkedHashSet<>();
        String primary = profileKey(item.url);
        if (!primary.isEmpty()) result.add(primary);
        for (String url : item.creatorProfileUrls) {
            String profile = profileKey(url);
            if (!profile.isEmpty()) result.add(profile);
        }
        return result;
    }

    private static boolean overlaps(Set<String> first, Set<String> second) {
        for (String profile : first) if (second.contains(profile)) return true;
        return false;
    }

    /** A reviewed name cannot override two different profile IDs on the same provider. */
    private static boolean compatibleSources(Set<String> first, Set<String> second) {
        for (String left : first) {
            int boundary = left.indexOf('/');
            String provider = boundary < 0 ? left : left.substring(0, boundary);
            for (String right : second) {
                if (!left.equals(right) && (right.startsWith(provider + "/") || right.equals(provider))) {
                    return false;
                }
            }
        }
        return true;
    }

    static String profileKey(String value) {
        String url = value == null ? "" : value.trim();
        if (url.isEmpty() || WikiFeetRepository.isRetiredPageUrl(url)) return "";
        if (FapelloRepository.isModelUrl(url)) url = FapelloRepository.canonicalModelUrl(url);
        try {
            URI parsed = new URI(url);
            if (parsed.getHost() == null || !"https".equalsIgnoreCase(parsed.getScheme())) return "";
            String host = parsed.getHost().toLowerCase(Locale.ROOT);
            if (host.startsWith("www.")) host = host.substring(4);
            String path = parsed.getRawPath();
            return host + (path == null ? "" : path.replaceAll("/+$", ""));
        } catch (java.net.URISyntaxException ignored) {
            return "";
        }
    }
}
