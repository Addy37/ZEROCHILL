package com.webapp.crazyshit;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Conservative lookup for a prepared gallery after its display metadata changes. */
final class SmartCacheIdentity {
    private SmartCacheIdentity() { }

    static String findKey(String requested, String profile, String favorite,
                          List<String> urls, List<JSONObject> records) {
        if (requested == null || requested.isEmpty()) return requested;
        if (records == null) return requested;
        for (JSONObject record : records) {
            if (record != null && requested.equals(record.optString("key"))) return requested;
        }
        if (merged(favorite)) return requested;
        String primary = providerKey(profile);
        if (primary.isEmpty() || !safeSeeds(urls)) return requested;
        Set<String> incoming = profiles(profile, urls);
        if (incoming.isEmpty()) return requested;

        String match = "";
        for (JSONObject record : records) {
            if (record == null || merged(record.optString("favorite"))) continue;
            String key = record.optString("key");
            if (key.isEmpty() || !primary.equals(providerKey(record.optString("profile")))) continue;
            if (!safeSeeds(record.optJSONArray("urls"))) continue;
            Set<String> previous = profiles(record.optString("profile"), record.optJSONArray("urls"));
            // A newly learned supplementary profile can extend the same gallery. A removed
            // member or a second account on one provider changes its identity.
            if (!incoming.containsAll(previous) || conflictingProviderAccounts(incoming)) continue;
            if (!match.isEmpty()) return requested;
            match = key;
        }
        return match.isEmpty() ? requested : match;
    }

    /** Stable direct provider profile identity; empty for albums, media and unknown URLs. */
    static String providerKey(String url) {
        if (FapelloRepository.isModelUrl(url) || OnlyHavenRepository.isOnlyHavenUrl(url)
                || WikiFeetRepository.isXProfileUrl(url) || PawchiveRepository.isProfile(url)) {
            return OnlyFapCreatorResults.profileKey(url);
        }
        return "";
    }

    private static Set<String> profiles(String primary, List<String> urls) {
        Set<String> result = new HashSet<>();
        add(result, primary);
        if (urls != null) for (String url : urls) add(result, url);
        return result;
    }

    private static Set<String> profiles(String primary, JSONArray urls) {
        Set<String> result = new HashSet<>();
        add(result, primary);
        if (urls != null) for (int i = 0; i < urls.length(); i++) add(result, urls.optString(i));
        return result;
    }

    private static void add(Set<String> result, String url) {
        String key = providerKey(url);
        if (!key.isEmpty()) result.add(key);
    }

    private static boolean conflictingProviderAccounts(Set<String> keys) {
        Set<String> providers = new HashSet<>();
        for (String key : keys) {
            String provider = key.substring(0, key.indexOf('/'));
            if (!providers.add(provider)) return true;
        }
        return false;
    }

    private static boolean safeSeeds(List<String> urls) {
        if (urls == null) return true;
        for (String url : urls) {
            if (url != null && !url.trim().isEmpty() && providerKey(url).isEmpty()
                    && !BunkrRepository.isAlbumUrl(url)) return false;
        }
        return true;
    }

    private static boolean safeSeeds(JSONArray urls) {
        if (urls == null) return true;
        for (int i = 0; i < urls.length(); i++) {
            String url = urls.optString(i);
            if (!url.trim().isEmpty() && providerKey(url).isEmpty()
                    && !BunkrRepository.isAlbumUrl(url)) return false;
        }
        return true;
    }

    private static boolean merged(String favorite) {
        return favorite != null && favorite.startsWith("merged:");
    }
}
