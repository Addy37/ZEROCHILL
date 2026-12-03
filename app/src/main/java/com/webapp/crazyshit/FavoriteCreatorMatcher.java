package com.webapp.crazyshit;

import android.content.Context;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Resolves notification names against the same saved groups shown in Favorites. */
final class FavoriteCreatorMatcher {
    private final List<CreatorCatalog.FavoriteGroup> groups;
    private final Map<String, Integer> names = new HashMap<>();
    private final Map<String, Integer> reviewedIdentities = new HashMap<>();

    FavoriteCreatorMatcher(Context context) {
        groups = CreatorCatalog.favoriteGroups(context);
        for (int index = 0; index < groups.size(); index++) {
            CreatorCatalog.FavoriteGroup group = groups.get(index);
            add(group.item.title, index);
            for (NativeContentItem member : group.members.values()) {
                add(member.title, index);
                add(member.searchQuery, index);
            }
            for (String key : group.relationshipKeys) add(key, index);
        }
    }

    CreatorCatalog.FavoriteGroup find(String name) {
        String normalized = CreatorNameMatcher.normalized(name);
        if (normalized.isEmpty()) return null;
        Integer exact = names.get(normalized);
        Integer reviewed = reviewedIdentities.get(CreatorIdentity.key(name));
        if (exact == null) return reviewed == null ? null : groups.get(reviewed);
        return groups.get(reviewed == null ? exact : Math.min(exact, reviewed));
    }

    private void add(String name, int index) {
        String normalized = CreatorNameMatcher.normalized(name);
        if (normalized.isEmpty()) return;
        names.putIfAbsent(normalized, index);
        if (CreatorIdentity.reviewed(name)) reviewedIdentities.putIfAbsent(CreatorIdentity.key(name), index);
    }
}
