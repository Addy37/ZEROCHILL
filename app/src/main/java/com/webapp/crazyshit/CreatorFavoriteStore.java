package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Persistent creator favorites used by Fapzone cards. */
final class CreatorFavoriteStore {
    private static final String PREFS = "creator_favorites";
    private static final String KEY_CREATORS = "creators";
    private static long revision;

    private CreatorFavoriteStore() {
    }

    static boolean contains(Context context, NativeContentItem creator) {
        String key = key(creator);
        if (key.isEmpty()) return false;
        Set<String> stored = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_CREATORS, java.util.Collections.emptySet());
        return linkedKeys(creator).stream().anyMatch(stored::contains) || CreatorIdentity.hasStoredAlias(stored, key);
    }

    static synchronized boolean toggle(Context context, NativeContentItem creator) {
        FavoriteStore.Change change = change(context, creator);
        return change != null && change.saved;
    }

    static synchronized FavoriteStore.Change change(Context context, NativeContentItem creator) {
        String key = key(creator);
        if (key.isEmpty()) return null;

        Context app = context.getApplicationContext();
        SharedPreferences preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> favorites = new HashSet<>(
                preferences.getStringSet(KEY_CREATORS, new HashSet<>())
        );
        boolean favorite;
        Set<String> linked = linkedKeys(creator);
        Set<String> removed = new HashSet<>();
        if (linked.stream().anyMatch(favorites::contains) || CreatorIdentity.hasStoredAlias(favorites, key)) {
            for (String saved : favorites)
                if (linked.contains(saved) || CreatorIdentity.sameReviewedIdentity(saved, key)) removed.add(saved);
            favorites.removeAll(removed);
            favorite = false;
        } else {
            favorites.add(key);
            favorite = true;
        }
        preferences.edit().putStringSet(KEY_CREATORS, favorites).apply();
        CreatorCatalog.remember(context, java.util.Collections.singletonList(creator));
        if (favorite) ZeroChillAccountRepository.setCreatorFavorite(context, key, creator.title, true);
        else {
            // Existing reviewed aliases retain their original sync behavior, and explicitly
            // linked mirror keys are removed only after a user presses Unfavorite.
            if (!removed.contains(key)) ZeroChillAccountRepository.setCreatorFavorite(context, key, creator.title, false);
            for (String saved : removed)
                ZeroChillAccountRepository.setCreatorFavorite(context, saved, creator.title, false);
        }
        String owner = preferences.getString("account_owner", "");
        String session = ZeroChillSessionStore.currentUserId(app);
        long changedAt = ++revision;
        return new FavoriteStore.Change(favorite,
                () -> undo(app, creator, key, linked, removed, favorite, owner, session, changedAt));
    }

    private static synchronized boolean undo(Context app, NativeContentItem creator, String key,
            Set<String> linked, Set<String> removed, boolean favorite, String owner, String session, long changedAt) {
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (changedAt != revision || !owner.equals(prefs.getString("account_owner", ""))
                || !session.equals(ZeroChillSessionStore.currentUserId(app))) return false;
        Set<String> names = names(app);
        Set<String> matching = new HashSet<>();
        for (String saved : names)
            if (linked.contains(saved) || CreatorIdentity.sameReviewedIdentity(saved, key)) matching.add(saved);
        if (favorite) {
            if (!matching.equals(java.util.Collections.singleton(key))) return false;
            names.remove(key);
        } else {
            if (!matching.isEmpty()) return false;
            names.addAll(removed);
        }
        prefs.edit().putStringSet(KEY_CREATORS, names).apply();
        revision++;
        if (favorite) ZeroChillAccountRepository.setCreatorFavorite(app, key, creator.title, false);
        else for (String saved : removed)
            ZeroChillAccountRepository.setCreatorFavorite(app, saved, creator.title, true);
        return true;
    }

    static Set<String> names(Context context) {
        return new HashSet<>(context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_CREATORS, new HashSet<>()));
    }

    static synchronized void mergeNames(Context context, Set<String> remote) {
        if (remote == null || remote.isEmpty()) return;
        SharedPreferences preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> merged = new HashSet<>(
                preferences.getStringSet(KEY_CREATORS, new HashSet<>())
        );
        merged.addAll(remote);
        preferences.edit().putStringSet(KEY_CREATORS, merged).apply();
    }

    /** Switches only account favorites, preserving the original signed-out local collection. */
    static synchronized Set<String> activateAccount(Context context, String userId) {
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String active = prefs.getString("account_owner", "");
        Set<String> current = names(context);
        SharedPreferences.Editor edit = prefs.edit();
        if (!userId.equals(active)) {
            revision++;
            if (active.isEmpty()) edit.putStringSet("guest_creators", current);
            else edit.putStringSet("account_creators_" + active, current);
            Set<String> scoped = new HashSet<>(prefs.getStringSet("account_creators_" + userId, new HashSet<>()));
            edit.putStringSet(KEY_CREATORS, scoped).putString("account_owner", userId);
        }
        // Legacy local favorites are imported once, into the first account used after this upgrade.
        String importer = prefs.getString("legacy_import_owner", "");
        if (importer.isEmpty()) {
            importer = userId;
            edit.putString("legacy_import_owner", userId).putStringSet("legacy_import_pending", current);
        }
        edit.apply();
        return userId.equals(importer) ? new HashSet<>(prefs.getStringSet("legacy_import_pending", new HashSet<>())) : new HashSet<>();
    }

    static synchronized void replaceAccountNames(Context context, String userId, Set<String> names) {
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!userId.equals(prefs.getString("account_owner", ""))) return;
        SharedPreferences.Editor edit = prefs.edit().putStringSet(KEY_CREATORS, new HashSet<>(names))
                .putStringSet("account_creators_" + userId, new HashSet<>(names));
        if (userId.equals(prefs.getString("legacy_import_owner", ""))) edit.remove("legacy_import_pending");
        edit.apply();
    }

    static synchronized void deactivateAccount(Context context) {
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String active = prefs.getString("account_owner", "");
        if (active.isEmpty()) return;
        revision++;
        prefs.edit().putStringSet("account_creators_" + active, names(context))
                .putStringSet(KEY_CREATORS, new HashSet<>(prefs.getStringSet("guest_creators", new HashSet<>())))
                .remove("account_owner").apply();
    }

    static synchronized void removeAccount(Context context, String userId) {
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (userId.equals(prefs.getString("account_owner", ""))) deactivateAccount(context);
        SharedPreferences.Editor edit = prefs.edit().remove("account_creators_" + userId);
        if (userId.equals(prefs.getString("legacy_import_owner", ""))) edit.remove("legacy_import_pending");
        edit.apply();
    }

    static Set<String> linkedKeys(NativeContentItem creator) {
        Set<String> keys = new HashSet<>();
        keys.add(key(creator));
        if (creator == null) return keys;
        java.util.ArrayList<String> profiles = new java.util.ArrayList<>(creator.creatorProfileUrls);
        profiles.add(creator.url);
        for (String url : profiles) {
            PawchiveRepository.Creator paw = PawchiveRepository.profile(url, "");
            if (paw == null) continue;
            for (String other : profiles) {
                if (OnlyFapCreatorResults.mirroredProfiles(url, other) || ReviewedCreatorProfiles.linked(url, other)) {
                    keys.add("pawchive:" + paw.key().toLowerCase(Locale.US));
                    break;
                }
            }
        }
        return keys;
    }

    static String key(NativeContentItem creator) {
        if (creator == null) return "";
        String value = clean(creator.searchQuery);
        if (value.isEmpty()) value = clean(creator.title);
        return value.toLowerCase(Locale.US).replaceAll("\\s+", " ");
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}

