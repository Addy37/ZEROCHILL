package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Local, bounded inbox for source activity. Content updates stay in-app instead of spamming Android. */
final class UpdateInboxStore {
    static final String CATEGORY_ONLYFAP = "onlyfap";
    static final String CATEGORY_VIDEOS = "videos";
    static final String CATEGORY_SOCIAL = "social";
    static final String CATEGORY_APP = "app";

    private static final String PREFS = "zerochill_update_inbox_v1";
    private static final String KEY_ENTRIES = "entries";
    private static final int MAX_ENTRIES = 200;
    private static final String KEY_DELETED = "deleted_entries";
    private static final String KEY_SOCIAL_CUTOFFS = "social_cleanup_cutoffs";
    private static final int MAX_DELETED = 2000;
    // Social polling only backfills 30 days. Keep markers for an extra day.
    private static final long SOCIAL_RETENTION_MS = 31L * 24 * 60 * 60 * 1000;
    private static final Object LOCK = new Object();

    private UpdateInboxStore() {
    }

    /** Returns only newly persisted content, so system alerts cannot announce rejected items. */
    static List<NotificationCoordinator.SourceAlert> record(Context context,
            List<NotificationCoordinator.SourceAlert> alerts) {
        return record(context, alerts, () -> {});
    }

    /** Acknowledge durable or intentionally deduplicated updates before advancing the scan. */
    static List<NotificationCoordinator.SourceAlert> record(Context context,
            List<NotificationCoordinator.SourceAlert> alerts, Runnable onHandled) {
        if (context == null || alerts == null || alerts.isEmpty()
                || !ZeroChillNotificationPreferences.cached(context).creatorUpdates) return Collections.emptyList();
        synchronized (LOCK) {
            ArrayList<Entry> incoming = buildEntries(context.getApplicationContext(), alerts);
            CleanupState cleanup = new CleanupState(context);
            incoming.removeIf(cleanup::contains);
            for (Entry entry : incoming) {
                entry.children.removeIf(child -> cleanup.fingerprints.contains("|item:" + child.id)
                        || cleanup.fingerprints.contains("|route:" + CreatorUpdateIdentity.canonical(child.item.url)));
                entry.refreshCreatorState();
            }
            incoming.removeIf(entry -> CATEGORY_ONLYFAP.equals(entry.category) && entry.children.isEmpty());
            if (incoming.isEmpty()) {
                onHandled.run();
                return Collections.emptyList();
            }

            ArrayList<Entry> existing = readLocked(context);
            pruneNonFavoriteContent(context, existing);
            LinkedHashSet<String> storedItems = new LinkedHashSet<>();
            LinkedHashSet<String> storedRoutes = new LinkedHashSet<>();
            for (Entry entry : existing) if (CATEGORY_ONLYFAP.equals(entry.category))
                for (CreatorItem child : entry.children) {
                    storedItems.add(child.id);
                    storedRoutes.add(CreatorUpdateIdentity.canonical(child.item.url));
                }
            LinkedHashSet<String> acceptedItems = new LinkedHashSet<>();
            LinkedHashSet<String> acceptedRoutes = new LinkedHashSet<>();
            for (Entry entry : incoming) {
                entry.children.removeIf(child -> storedItems.contains(child.id)
                        || storedRoutes.contains(CreatorUpdateIdentity.canonical(child.item.url))
                        || !acceptedItems.add(child.id)
                        || !acceptedRoutes.add(CreatorUpdateIdentity.canonical(child.item.url)));
                entry.refreshCreatorState();
            }
            incoming.removeIf(entry -> entry.children.isEmpty());
            if (incoming.isEmpty()) {
                onHandled.run();
                return Collections.emptyList();
            }
            List<NotificationCoordinator.SourceAlert> accepted = acceptedAlerts(incoming);
            ArrayList<Entry> combined = new ArrayList<>(incoming);
            combined.addAll(existing);
            mergeCreatorHistory(combined);
            dedupeAndTrim(combined);
            if (!writeLockedCommitted(context, combined)) throw new PersistenceException();
            LinkedHashSet<String> persisted = new LinkedHashSet<>();
            for (Entry entry : combined) for (CreatorItem child : entry.children)
                persisted.add(CreatorUpdateIdentity.canonical(child.item.url));
            for (NotificationCoordinator.SourceAlert alert : accepted)
                alert.items.removeIf(item -> !persisted.contains(CreatorUpdateIdentity.canonical(item.url)));
            accepted.removeIf(alert -> alert.items.isEmpty());
            onHandled.run();
            return accepted;
        }
    }

    static final class PersistenceException extends IllegalStateException {
        PersistenceException() { super("Could not persist creator updates"); }
    }

    private static List<NotificationCoordinator.SourceAlert> acceptedAlerts(List<Entry> entries) {
        ArrayList<NotificationCoordinator.SourceAlert> accepted = new ArrayList<>();
        for (Entry entry : entries) {
            LinkedHashMap<String, ArrayList<NativeContentItem>> bySource = new LinkedHashMap<>();
            for (CreatorItem child : entry.children)
                bySource.computeIfAbsent(child.sourceKey, ignored -> new ArrayList<>()).add(child.item);
            for (java.util.Map.Entry<String, ArrayList<NativeContentItem>> source : bySource.entrySet())
                accepted.add(new NotificationCoordinator.SourceAlert(
                        source.getKey(), source.getKey(), source.getValue(), entry.creatorName));
        }
        return accepted;
    }

    static void recordAppUpdate(
            Context context,
            String version,
            String title,
            boolean beta
    ) {
        if (context == null || version == null || version.trim().isEmpty()
                || !ZeroChillNotificationPreferences.cached(context).appUpdates) return;
        synchronized (LOCK) {
            Entry entry = new Entry();
            entry.timestamp = System.currentTimeMillis();
            entry.category = CATEGORY_APP;
            entry.sourceKey = "app";
            entry.sourceLabel = beta ? "Beta" : "Stable";
            entry.title = title == null || title.trim().isEmpty()
                    ? "ZeroChill " + version.trim()
                    : title.trim();
            entry.subtitle = "App update " + version.trim() + " is ready";
            entry.appVersion = version.trim();
            entry.count = 1;
            entry.fingerprint = fingerprint(CATEGORY_APP, entry.appVersion, Collections.emptyList());
            entry.id = entry.fingerprint + ":" + entry.timestamp;

            if (new CleanupState(context).contains(entry)) return;
            ArrayList<Entry> existing = readLocked(context);
            pruneNonFavoriteContent(context, existing);
            for (Entry current : existing) {
                if (entry.fingerprint.equals(current.fingerprint)) return;
            }
            ArrayList<Entry> combined = new ArrayList<>();
            combined.add(entry);
            combined.addAll(existing);
            dedupeAndTrim(combined);
            writeLocked(context, combined);
        }
    }

    static List<Entry> recordSocialActivities(
            Context context,
            String accountId,
            List<ZeroChillSocialRepository.SocialActivity> activity
    ) {
        if (context == null || clean(accountId).isEmpty() || activity == null || activity.isEmpty()) return Collections.emptyList();
        synchronized (LOCK) {
            ArrayList<Entry> existing = readLocked(context);
            pruneNonFavoriteContent(context, existing);
            LinkedHashSet<String> fingerprints = new LinkedHashSet<>();
            for (Entry current : existing) fingerprints.add(current.fingerprint);

            CleanupState cleanup = new CleanupState(context);
            boolean refreshed = false;
            ArrayList<Entry> incoming = new ArrayList<>();
            for (ZeroChillSocialRepository.SocialActivity item : activity) {
                if (item == null || clean(item.eventId).isEmpty() || item.actor == null
                        || !ZeroChillNotificationPreferences.cachedForAccount(context, accountId).allowsSocial(item.type)) continue;
                Entry entry = new Entry();
                entry.timestamp = parseTimestamp(item.createdAt);
                if (entry.timestamp <= 0L) entry.timestamp = System.currentTimeMillis();
                entry.category = CATEGORY_SOCIAL;
                entry.sourceKey = "social";
                entry.sourceLabel = "Social";
                entry.accountId = clean(accountId);
                entry.socialType = clean(item.type);
                entry.pageUrl = clean(item.pageUrl);
                entry.videoTitle = clean(item.videoTitle);
                entry.commentId = clean(item.commentId);
                NativeContentItem content = SocialContentContextStore.find(context, entry.pageUrl);
                if (content != null) entry.items.add(content);
                String actor = SocialUi.name(item.actor.displayName, item.actor.username);
                entry.actorName = actor;
                entry.actorId = clean(item.actor.userId);
                entry.title = actor + (ZeroChillSocialRepository.SocialActivity.TYPE_REPLY.equals(item.type)
                        ? " replied to your comment"
                        : " liked your comment");
                entry.subtitle = truncate(
                        ZeroChillSocialRepository.SocialActivity.TYPE_REPLY.equals(item.type)
                                ? item.replyBody
                                : item.originalBody,
                        180
                );
                entry.avatarUrl = ZeroChillAccountRepository.avatarUrl(item.actor.avatarPath);
                entry.count = 1;
                entry.fingerprint = fingerprint(
                        CATEGORY_SOCIAL,
                        entry.accountId + "|" + item.eventId,
                        Collections.emptyList()
                );
                entry.id = entry.fingerprint + ":" + entry.timestamp;
                if (cleanup.contains(entry)) continue;
                if (fingerprints.add(entry.fingerprint)) {
                    incoming.add(entry);
                } else {
                    for (Entry current : existing) {
                        if (!entry.accountId.equals(current.accountId)
                                || !entry.fingerprint.equals(current.fingerprint)) continue;
                        boolean changed = false;
                        if (!entry.avatarUrl.equals(current.avatarUrl)) { current.avatarUrl = entry.avatarUrl; changed = true; }
                        if (!entry.actorId.equals(current.actorId)) { current.actorId = entry.actorId; changed = true; }
                        if (!entry.actorName.equals(current.actorName)) { current.actorName = entry.actorName; changed = true; }
                        if (!entry.title.equals(current.title)) { current.title = entry.title; changed = true; }
                        if (!entry.subtitle.equals(current.subtitle)) { current.subtitle = entry.subtitle; changed = true; }
                        if (!entry.pageUrl.equals(current.pageUrl)) { current.pageUrl = entry.pageUrl; changed = true; }
                        if (!entry.videoTitle.equals(current.videoTitle)) { current.videoTitle = entry.videoTitle; changed = true; }
                        if (!entry.commentId.equals(current.commentId)) { current.commentId = entry.commentId; changed = true; }
                        if (changed) refreshed = true;
                        break;
                    }
                }
            }

            if (incoming.isEmpty()) {
                if (refreshed) writeLocked(context, existing);
                return Collections.emptyList();
            }
            ArrayList<Entry> inserted = new ArrayList<>(incoming);
            incoming.addAll(existing);
            dedupeAndTrim(incoming);
            writeLocked(context, incoming);
            return inserted;
        }
    }

    static Entry recordSocialPush(
            Context context,
            String accountId,
            String eventId,
            String socialType,
            String actorId,
            String actorName,
            String pageUrl,
            String commentId
    ) {
        return recordSocialPush(context, accountId, eventId, socialType, actorId, actorName,
                pageUrl, commentId, "", System.currentTimeMillis());
    }

    static Entry recordFollowApproval(Context context, String accountId, String eventId, String actorId,
                                      String actorName, String avatarPath, long approvedAt) {
        return recordSocialPush(context, accountId, eventId, ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW_APPROVED,
                actorId, actorName, "", "", ZeroChillAccountRepository.avatarUrl(avatarPath), approvedAt);
    }

    private static Entry recordSocialPush(Context context, String accountId, String eventId, String socialType,
                                          String actorId, String actorName, String pageUrl, String commentId,
                                          String avatarUrl, long timestamp) {
        if (context == null) return null;
        String account = clean(accountId);
        String event = clean(eventId);
        String type = clean(socialType);
        String actor = clean(actorId);
        String page = clean(pageUrl);
        String comment = clean(commentId);
        boolean follow = ZeroChillSocialRepository.SocialActivity.opensProfile(type);
        boolean approved = ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW_APPROVED.equals(type);
        if (account.isEmpty() || event.isEmpty() || actor.isEmpty()
                || (!follow && (page.isEmpty() || comment.isEmpty()))) return null;
        if (follow && (!event.matches((approved ? "follow_approved:" : "follow:") + "[a-fA-F0-9-]{36}")
                || !actor.matches("[a-fA-F0-9-]{36}") || actor.equals(account))) return null;
        if (!account.equals(ZeroChillSessionStore.currentUserId(context))) return null;
        if (!ZeroChillSocialRepository.SocialActivity.TYPE_REPLY.equals(type)
                && !ZeroChillSocialRepository.SocialActivity.TYPE_LIKE.equals(type) && !follow) return null;

        Entry entry = new Entry();
        entry.timestamp = timestamp;
        entry.avatarUrl = avatarUrl;
        entry.category = CATEGORY_SOCIAL;
        entry.sourceKey = "social";
        entry.sourceLabel = "Social";
        entry.accountId = account;
        entry.socialType = type;
        entry.pageUrl = page;
        entry.commentId = comment;
        entry.actorId = actor;
        entry.actorName = clean(actorName).isEmpty() ? "Someone on ZEROCHILL" : clean(actorName);
        boolean reply = ZeroChillSocialRepository.SocialActivity.TYPE_REPLY.equals(type);
        entry.title = entry.actorName + (approved ? " approved your follow request" : follow ? " followed you" : reply ? " replied to your comment" : " liked your comment");
        entry.subtitle = follow ? "Open their profile." : reply ? "Open to view the reply." : "Open to view your comment.";
        entry.count = 1;
        entry.fingerprint = fingerprint(CATEGORY_SOCIAL, account + "|" + event, Collections.emptyList());
        entry.id = entry.fingerprint + ":" + entry.timestamp;

        synchronized (LOCK) {
            ArrayList<Entry> existing = readLocked(context);
            pruneNonFavoriteContent(context, existing);
            CleanupState cleanup = new CleanupState(context);
            if (cleanup.contains(entry)) return null;
            for (Entry current : existing) {
                if (!account.equals(current.accountId) || !entry.fingerprint.equals(current.fingerprint)) continue;
                if (follow) return null;
                boolean changed = false;
                if (current.pageUrl.isEmpty()) { current.pageUrl = entry.pageUrl; changed = true; }
                if (current.commentId.isEmpty()) { current.commentId = entry.commentId; changed = true; }
                if (current.actorId.isEmpty()) { current.actorId = entry.actorId; changed = true; }
                if (current.actorName.isEmpty()) { current.actorName = entry.actorName; changed = true; }
                if (changed) writeLocked(context, existing);
                return current;
            }
            existing.add(0, entry);
            dedupeAndTrim(existing);
            writeLocked(context, existing);
            return entry;
        }
    }

    static Entry findVisibleById(Context context, String id, String accountId) {
        String wanted = clean(id);
        if (context == null || wanted.isEmpty()) return null;
        for (Entry entry : allForAccount(context, accountId)) {
            if (wanted.equals(entry.id)) return entry;
        }
        return null;
    }

    static void removeAccount(Context context, String accountId) {
        synchronized (LOCK) {
            ArrayList<Entry> entries = readLocked(context);
            entries.removeIf(entry -> CATEGORY_SOCIAL.equals(entry.category) && accountId.equals(entry.accountId));
            ArrayList<Entry> deleted = readDeletedLocked(context);
            deleted.removeIf(entry -> accountId.equals(entry.accountId));
            JSONObject cutoffs = readCutoffsLocked(context);
            cutoffs.remove(accountId);
            writeCleanupLocked(context, deleted, cutoffs);
            writeLocked(context, entries);
        }
    }

    /** Only current-account social history and installation-wide creator/app history are removable. */
    static boolean delete(Context context, String id, String accountId) {
        synchronized (LOCK) {
            if (!clean(accountId).equals(ZeroChillSessionStore.currentUserId(context))) return false;
            ArrayList<Entry> entries = readLocked(context);
            pruneNonFavoriteContent(context, entries);
            for (Entry grouped : groupCreators(context, entries)) {
                if (!clean(id).equals(grouped.id) || !visibleTo(grouped, accountId)) continue;
                ArrayList<Entry> removed = new ArrayList<>();
                entries.removeIf(entry -> {
                    if (!grouped.backingIds.contains(entry.id) && !grouped.id.equals(entry.id)) return false;
                    removed.add(entry);
                    return true;
                });
                rememberDeletedLocked(context, removed);
                writeLocked(context, entries);
                return true;
            }
            return false;
        }
    }

    static int clearAll(Context context, String accountId) {
        synchronized (LOCK) {
            if (!clean(accountId).equals(ZeroChillSessionStore.currentUserId(context))) return 0;
            ArrayList<Entry> entries = readLocked(context);
            pruneNonFavoriteContent(context, entries);
            ArrayList<Entry> removed = new ArrayList<>();
            entries.removeIf(entry -> {
                if (!visibleTo(entry, accountId)) return false;
                removed.add(entry);
                return true;
            });
            if (!removed.isEmpty()) {
                rememberDeletedLocked(context, removed);
                writeLocked(context, entries);
            }
            return removed.size();
        }
    }

    static void refreshActorAvatar(Context context, String actorId, String avatarPath) {
        if (clean(actorId).isEmpty()) return;
        synchronized (LOCK) {
            String accountId = ZeroChillSessionStore.currentUserId(context);
            String url = ZeroChillAccountRepository.avatarUrl(avatarPath);
            ArrayList<Entry> entries = readLocked(context);
            boolean changed = false;
            for (Entry entry : entries) {
                if (!CATEGORY_SOCIAL.equals(entry.category) || !accountId.equals(entry.accountId)
                        || !actorId.equals(entry.actorId) || url.equals(entry.avatarUrl)) continue;
                entry.avatarUrl = url;
                changed = true;
            }
            if (changed) writeLocked(context, entries);
        }
    }

    private static boolean visibleTo(Entry entry, String accountId) {
        return !CATEGORY_SOCIAL.equals(entry.category)
                || (!clean(accountId).isEmpty() && clean(accountId).equals(entry.accountId));
    }

    private static final class CleanupState {
        final LinkedHashSet<String> fingerprints = new LinkedHashSet<>();
        final JSONObject cutoffs;
        CleanupState(Context context) {
            cutoffs = readCutoffsLocked(context);
            for (Entry deleted : readDeletedLocked(context)) {
                fingerprints.add(deleted.accountId + "|" + deleted.fingerprint);
                String oldOnlyHaven = "item:onlyhaven:url:";
                if (deleted.fingerprint.startsWith(oldOnlyHaven)) {
                    String url = deleted.fingerprint.substring(oldOnlyHaven.length());
                    fingerprints.add(deleted.accountId + "|item:onlyhaven:" + OnlyHavenMedia.identity(
                            url, OnlyHavenMedia.currentConfig()));
                }
            }
        }
        boolean contains(Entry entry) {
            return (CATEGORY_SOCIAL.equals(entry.category)
                    && entry.timestamp <= cutoffs.optLong(entry.accountId, -1L))
                    || fingerprints.contains(entry.accountId + "|" + entry.fingerprint);
        }
    }

    private static ArrayList<Entry> readDeletedLocked(Context context) {
        ArrayList<Entry> deleted = new ArrayList<>();
        try {
            JSONArray values = new JSONArray(context.getApplicationContext()
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_DELETED, "[]"));
            long cutoff = System.currentTimeMillis() - SOCIAL_RETENTION_MS;
            for (int i = 0; i < values.length(); i++) {
                JSONObject value = values.optJSONObject(i);
                if (value == null) continue;
                Entry entry = new Entry();
                entry.fingerprint = value.optString("fingerprint");
                entry.accountId = value.optString("accountId");
                entry.timestamp = value.optLong("timestamp");
                if (!entry.accountId.isEmpty() && entry.timestamp < cutoff) continue;
                deleted.add(entry);
            }
        } catch (Exception ignored) { }
        return deleted;
    }

    private static JSONObject readCutoffsLocked(Context context) {
        try {
            return new JSONObject(context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_SOCIAL_CUTOFFS, "{}"));
        } catch (Exception ignored) { return new JSONObject(); }
    }

    private static void rememberDeletedLocked(Context context, List<Entry> removed) {
        ArrayList<Entry> deleted = readDeletedLocked(context);
        JSONObject cutoffs = readCutoffsLocked(context);
        deleted.addAll(removed);
        for (Entry entry : removed) for (CreatorItem child : entry.children) {
            Entry marker = new Entry();
            marker.fingerprint = "item:" + child.id;
            marker.timestamp = entry.timestamp;
            deleted.add(marker);
            Entry route = new Entry();
            route.fingerprint = "route:" + CreatorUpdateIdentity.canonical(child.item.url);
            route.timestamp = entry.timestamp;
            deleted.add(route);
        }
        while (deleted.size() > MAX_DELETED) {
            Entry oldest = deleted.remove(0);
            // Compact excessive social markers into an account cutoff. Existing unremoved rows
            // stay visible; only old polling backfill is suppressed. Other accounts stay isolated.
            if (!oldest.accountId.isEmpty()) {
                try { cutoffs.put(oldest.accountId, Math.max(oldest.timestamp,
                        cutoffs.optLong(oldest.accountId, -1L))); } catch (Exception ignored) { }
            }
        }
        writeCleanupLocked(context, deleted, cutoffs);
    }

    private static void writeCleanupLocked(Context context, List<Entry> deleted, JSONObject cutoffs) {
        JSONArray values = new JSONArray();
        for (Entry entry : deleted) {
            try {
                values.put(new JSONObject().put("fingerprint", entry.fingerprint)
                        .put("accountId", entry.accountId).put("timestamp", entry.timestamp));
            } catch (Exception ignored) { }
        }
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_DELETED, values.toString()).putString(KEY_SOCIAL_CUTOFFS, cutoffs.toString()).apply();
    }

    static List<Entry> all(Context context) {
        return allForAccount(context, ZeroChillSessionStore.currentUserId(context));
    }

    static List<Entry> allForAccount(Context context, String accountId) {
        ArrayList<Entry> visible = new ArrayList<>();
        FavoriteCreatorMatcher favorites;
        synchronized (LOCK) {
            ArrayList<Entry> entries = readLocked(context);
            favorites = entries.stream().anyMatch(entry -> entry != null && CATEGORY_ONLYFAP.equals(entry.category))
                    ? new FavoriteCreatorMatcher(context) : null;
            if (pruneNonFavoriteContent(entries, favorites)) writeLocked(context, entries);
            String current = clean(accountId);
            for (Entry entry : entries) {
                if (CATEGORY_SOCIAL.equals(entry.category)
                        && (current.isEmpty() || !current.equals(entry.accountId))) {
                    continue;
                }
                visible.add(entry);
            }
        }
        // Entries were decoded into this call's own snapshot. Grouping does not
        // mutate storage and must not hold the inbox lock during catalog work.
        return groupCreators(visible, favorites);
    }

    static List<Entry> filtered(Context context, String category) {
        ArrayList<Entry> result = new ArrayList<>();
        for (Entry entry : all(context)) {
            if (category == null || category.isEmpty() || category.equals(entry.category)) {
                result.add(entry);
            }
        }
        return result;
    }

    static int unreadCount(Context context) {
        int count = 0;
        for (Entry entry : all(context)) if (!entry.read) count++;
        return count;
    }

    static int unreadCreatorContentCount(
            Context context,
            java.util.Collection<String> creatorNames
    ) {
        return unreadCreatorContentCount(unreadCreatorContentCounts(context), creatorNames);
    }

    /** One inbox decode per Favorites render/update cycle, rather than per card bind. */
    private static final class CreatorCounts extends java.util.HashMap<String, Integer> {
        final java.util.Map<String, String> groups = new java.util.HashMap<>();
    }

    static java.util.Map<String, Integer> unreadCreatorContentCounts(Context context) {
        CreatorCounts counts = new CreatorCounts();
        for (Entry entry : all(context)) {
            if (entry.read || !CATEGORY_ONLYFAP.equals(entry.category)) continue;
            String group = CreatorNameMatcher.normalized(entry.creatorName);
            LinkedHashSet<String> aliases = normalizedCreatorNames(entry.creatorAliases);
            aliases.add(group);
            for (String name : aliases) {
                if (name.isEmpty()) continue;
                counts.put(name, entry.unreadItems());
                counts.groups.put(name, group);
            }
        }
        return counts;
    }

    static int unreadCreatorContentCount(
            java.util.Map<String, Integer> counts,
            java.util.Collection<String> creatorNames
    ) {
        LinkedHashSet<String> wanted = normalizedCreatorNames(creatorNames);
        LinkedHashSet<String> counted = new LinkedHashSet<>();
        int count = 0;
        for (String name : wanted) {
            String group = counts instanceof CreatorCounts
                    ? ((CreatorCounts) counts).groups.getOrDefault(name, name) : name;
            if (counted.add(group)) count += counts.getOrDefault(name, 0);
        }
        return count;
    }

    static void registerChangeListener(Context context,
            SharedPreferences.OnSharedPreferenceChangeListener listener) {
        context.getApplicationContext().getSharedPreferences(PREFS, 0)
                .registerOnSharedPreferenceChangeListener(listener);
    }

    static void unregisterChangeListener(Context context,
            SharedPreferences.OnSharedPreferenceChangeListener listener) {
        context.getApplicationContext().getSharedPreferences(PREFS, 0)
                .unregisterOnSharedPreferenceChangeListener(listener);
    }

    static void markCreatorItemRead(Context context, String itemId) {
        synchronized (LOCK) {
            ArrayList<Entry> entries = readLocked(context);
            boolean changed = false;
            for (Entry entry : entries) {
                boolean entryChanged = false;
                for (CreatorItem child : entry.children) {
                    if (child.id.equals(itemId) && !child.read) {
                        child.read = true;
                        entryChanged = true;
                        changed = true;
                    }
                }
                if (entryChanged) entry.refreshCreatorState();
            }
            if (changed) writeLocked(context, entries);
        }
    }

    static CreatorCatalog.FavoriteGroup favoriteGroup(Context context, String creator) {
        return new FavoriteCreatorMatcher(context).find(creator);
    }

    /** Coalesce batches without dropping older children or resetting their read state. */
    private static void mergeCreatorHistory(ArrayList<Entry> entries) {
        LinkedHashMap<String, Entry> creators = new LinkedHashMap<>();
        java.util.Iterator<Entry> iterator = entries.iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next();
            if (!CATEGORY_ONLYFAP.equals(entry.category)) continue;
            String key = CreatorNameMatcher.normalized(entry.creatorName);
            Entry grouped = creators.get(key);
            if (grouped == null) { creators.put(key, entry); continue; }
            grouped.mergeChildren(entry);
            iterator.remove();
        }
    }

    /** Display grouping follows current aliases and the user's selected name/artwork. */
    private static List<Entry> groupCreators(Context context, List<Entry> entries) {
        if (entries.stream().noneMatch(entry -> CATEGORY_ONLYFAP.equals(entry.category)))
            return new ArrayList<>(entries);
        return groupCreators(entries, new FavoriteCreatorMatcher(context));
    }

    private static List<Entry> groupCreators(List<Entry> entries, FavoriteCreatorMatcher favorites) {
        if (favorites == null) return new ArrayList<>(entries);
        ArrayList<Entry> result = new ArrayList<>();
        LinkedHashMap<String, Entry> creators = new LinkedHashMap<>();
        for (Entry entry : entries) {
            if (!CATEGORY_ONLYFAP.equals(entry.category)) { result.add(entry); continue; }
            CreatorCatalog.FavoriteGroup favorite = favorites.find(entry.creatorName);
            String name = favorite == null ? entry.creatorName : favorite.item.title;
            String key = CreatorNameMatcher.normalized(name);
            Entry grouped = creators.get(key);
            if (grouped == null) {
                try { grouped = Entry.decode(entry.encode()); }
                catch (Exception ignored) { grouped = entry; }
                grouped.backingIds.add(entry.id);
                grouped.creatorAliases.add(entry.creatorName);
                grouped.creatorName = name;
                grouped.title = name;
                if (favorite != null) {
                    grouped.avatarUrl = favorite.item.imageUrl;
                    grouped.avatarReferer = favorite.item.uploader.isEmpty() ? favorite.item.url : favorite.item.uploader;
                    for (NativeContentItem member : favorite.members.values()) {
                        grouped.creatorAliases.add(member.title);
                        grouped.creatorAliases.add(member.searchQuery);
                    }
                    grouped.creatorAliases.addAll(favorite.relationshipKeys);
                }
                creators.put(key, grouped);
                result.add(grouped);
            } else {
                grouped.backingIds.add(entry.id);
                grouped.mergeChildren(entry);
            }
            grouped.creatorAliases.add(entry.creatorName);
            grouped.refreshCreatorState();
        }
        return result;
    }

    static void markCreatorRead(
            Context context,
            java.util.Collection<String> creatorNames
    ) {
        LinkedHashSet<String> wanted = normalizedCreatorNames(creatorNames);
        if (wanted.isEmpty()) return;
        synchronized (LOCK) {
            ArrayList<Entry> entries = readLocked(context);
            boolean changed = false;
            for (Entry entry : entries) {
                if (entry.read || !CATEGORY_ONLYFAP.equals(entry.category)) continue;
                if (!wanted.contains(CreatorNameMatcher.normalized(entry.creatorName))) continue;
                entry.markChildrenRead();
                entry.read = true;
                changed = true;
            }
            if (changed) writeLocked(context, entries);
        }
    }

    static void markRead(Context context, String id) {
        if (id == null || id.trim().isEmpty()) return;
        synchronized (LOCK) {
            ArrayList<Entry> entries = readLocked(context);
            boolean changed = false;
            for (Entry entry : entries) {
                if (id.equals(entry.id) && !entry.read) {
                    entry.markChildrenRead();
                    entry.read = true;
                    changed = true;
                    break;
                }
            }
            if (changed) writeLocked(context, entries);
        }
    }

    static void markAllRead(Context context) {
        synchronized (LOCK) {
            ArrayList<Entry> entries = readLocked(context);
            String accountId = ZeroChillSessionStore.currentUserId(context);
            boolean changed = false;
            for (Entry entry : entries) {
                if (CATEGORY_SOCIAL.equals(entry.category)
                        && (accountId.isEmpty() || !accountId.equals(entry.accountId))) {
                    continue;
                }
                if (!entry.read) {
                    entry.markChildrenRead();
                    entry.read = true;
                    changed = true;
                }
            }
            if (changed) writeLocked(context, entries);
        }
    }

    private static ArrayList<Entry> buildEntries(
            Context context,
            List<NotificationCoordinator.SourceAlert> alerts
    ) {
        long now = System.currentTimeMillis();
        ArrayList<Entry> result = new ArrayList<>();
        LinkedHashMap<String, CreatorAccumulator> creators = new LinkedHashMap<>();
        FavoriteCreatorMatcher favorites = new FavoriteCreatorMatcher(context);
        int sequence = 0;

        for (NotificationCoordinator.SourceAlert alert : alerts) {
            if (alert == null || alert.items == null || alert.items.isEmpty()) continue;
            String sourceKey = clean(alert.key).toLowerCase(Locale.US);
            if (!isOnlyFapSource(sourceKey)) continue;

            for (NativeContentItem item : alert.items) {
                if (item == null || item.url == null || item.url.trim().isEmpty()) continue;
                NotificationCoordinator.ExperienceItem wrapped =
                        new NotificationCoordinator.ExperienceItem(sourceKey, item);
                String creator = alert.creatorName.isEmpty()
                        ? NotificationCoordinator.onlyFapCreatorName(wrapped) : alert.creatorName;
                if (favorites.find(creator) == null) continue;

                String key = CreatorNameMatcher.normalized(creator);
                CreatorAccumulator acc = creators.get(key);
                if (acc == null) {
                    acc = new CreatorAccumulator(creator);
                    creators.put(key, acc);
                }
                acc.add(sourceKey, item);
            }
        }

        for (CreatorAccumulator acc : creators.values()) {
            result.add(creatorEntry(context, now + sequence++, acc));
        }

        Collections.sort(result, (left, right) -> Long.compare(right.timestamp, left.timestamp));
        return result;
    }

    private static Entry creatorEntry(Context context, long timestamp, CreatorAccumulator acc) {
        Entry entry = new Entry();
        entry.timestamp = timestamp;
        entry.category = CATEGORY_ONLYFAP;
        entry.sourceKey = "onlyfap";
        entry.sourceLabel = "OnlyFap";
        entry.creatorName = acc.name;
        entry.title = acc.name;
        entry.count = acc.items.size();
        entry.videoCount = acc.videoCount;
        entry.subtitle = acc.videoCount == acc.items.size() && entry.count > 0
                ? entry.count + (entry.count == 1 ? " new video" : " new videos")
                : entry.count == 1 ? "New content" : entry.count + " new items";
        entry.freshUrls.addAll(acc.urls);
        entry.items.addAll(acc.items);
        for (SourceItem source : acc.sourceItems) {
            entry.children.add(new CreatorItem(source.sourceKey, acc.name, source.item, timestamp, false));
        }
        entry.refreshCreatorState();
        applyCreatorMetadata(context, entry, acc);
        entry.fingerprint = fingerprint(entry.category, entry.creatorName, entry.freshUrls);
        entry.id = entry.fingerprint + ":" + timestamp;
        return entry;
    }

    private static void applyCreatorMetadata(
            Context context,
            Entry entry,
            CreatorAccumulator acc
    ) {
        String wanted = CreatorNameMatcher.normalized(entry.creatorName);
        for (NativeContentItem candidate : CreatorCatalog.all(context)) {
            if (!wanted.equals(CreatorNameMatcher.normalized(candidate.title)) &&
                    !wanted.equals(CreatorNameMatcher.normalized(candidate.searchQuery))) continue;
            if (entry.avatarUrl.isEmpty() && candidate.imageUrl != null &&
                    !candidate.imageUrl.trim().isEmpty()) {
                entry.avatarUrl = candidate.imageUrl.trim();
                entry.avatarReferer = candidate.uploader == null || candidate.uploader.trim().isEmpty()
                        ? clean(candidate.url)
                        : candidate.uploader.trim();
            }
            if (entry.fapelloProfileUrl.isEmpty() &&
                    FapelloRepository.isModelUrl(candidate.url)) {
                entry.fapelloProfileUrl = candidate.url.trim();
            }
        }

        if (entry.avatarUrl.isEmpty()) {
            for (SourceItem sourceItem : acc.sourceItems) {
                if (!"onlyhaven".equals(sourceItem.sourceKey)) continue;
                NativeContentItem item = sourceItem.item;
                if (item.imageUrl != null && !item.imageUrl.trim().isEmpty()) {
                    entry.avatarUrl = item.imageUrl.trim();
                    entry.avatarReferer = clean(item.url);
                    break;
                }
            }
        }
    }

    private static String fingerprint(String category, String subject, List<String> urls) {
        ArrayList<String> stable = new ArrayList<>();
        if (urls != null) stable.addAll(urls);
        Collections.sort(stable);
        return Integer.toHexString(
                (clean(category) + "|" + clean(subject) + "|" + stable.toString()).hashCode()
        );
    }

    private static void dedupeAndTrim(ArrayList<Entry> entries) {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        java.util.Iterator<Entry> iterator = entries.iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next();
            if (entry == null || entry.fingerprint.isEmpty() || !seen.add(entry.fingerprint)) {
                iterator.remove();
            }
        }
        Collections.sort(entries, (left, right) -> Long.compare(right.timestamp, left.timestamp));
        while (entries.size() > MAX_ENTRIES) entries.remove(entries.size() - 1);
    }

    private static ArrayList<Entry> readLocked(Context context) {
        ArrayList<Entry> result = new ArrayList<>();
        try {
            String encoded = context.getApplicationContext()
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_ENTRIES, "[]");
            JSONArray values = new JSONArray(encoded);
            for (int i = 0; i < Math.min(values.length(), MAX_ENTRIES); i++) {
                JSONObject value = values.optJSONObject(i);
                Entry entry = Entry.decode(value);
                if (entry != null) result.add(entry);
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    private static void writeLocked(Context context, List<Entry> entries) {
        writeLocked(context, entries, false);
    }

    private static boolean writeLockedCommitted(Context context, List<Entry> entries) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String previous = prefs.getString(KEY_ENTRIES, "[]");
        if (writeLocked(context, entries, true)) return true;
        // SharedPreferences updates memory even when the disk commit fails. Restore that
        // snapshot so a retry still sees the fresh posts as unrecorded.
        prefs.edit().putString(KEY_ENTRIES, previous).commit();
        return false;
    }

    private static boolean writeLocked(Context context, List<Entry> entries, boolean durable) {
        JSONArray values = new JSONArray();
        for (Entry entry : entries) {
            if (entry == null) continue;
            try {
                values.put(entry.encode());
            } catch (Exception error) {
                if (durable) return false;
            }
            if (values.length() >= MAX_ENTRIES) break;
        }
        SharedPreferences.Editor editor = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ENTRIES, values.toString());
        if (durable) return editor.commit();
        editor.apply();
        return true;
    }

    private static boolean isOnlyFapSource(String key) {
        return "fapello".equals(key) || "bunkr".equals(key) || "onlyhaven".equals(key)
                || "wikifeet".equals(key) || "wikifeetx".equals(key);
    }

    static boolean isFavoriteCreator(Context context, String creatorName) {
        return context != null && new FavoriteCreatorMatcher(context).find(creatorName) != null;
    }

    private static boolean pruneNonFavoriteContent(Context context, ArrayList<Entry> entries) {
        FavoriteCreatorMatcher favorites = entries.stream()
                .anyMatch(entry -> entry != null && CATEGORY_ONLYFAP.equals(entry.category))
                ? new FavoriteCreatorMatcher(context) : null;
        return pruneNonFavoriteContent(entries, favorites);
    }

    private static boolean pruneNonFavoriteContent(ArrayList<Entry> entries, FavoriteCreatorMatcher favorites) {
        boolean changed = false;
        java.util.Iterator<Entry> iterator = entries.iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next();
            if (entry == null) {
                iterator.remove();
                changed = true;
                continue;
            }
            if (CATEGORY_APP.equals(entry.category) || CATEGORY_SOCIAL.equals(entry.category)) continue;
            boolean keepFavoriteCreator = CATEGORY_ONLYFAP.equals(entry.category)
                    && !entry.creatorName.isEmpty()
                    && favorites != null && favorites.find(entry.creatorName) != null;
            if (!keepFavoriteCreator) {
                iterator.remove();
                changed = true;
            }
        }
        return changed;
    }

    private static LinkedHashSet<String> normalizedCreatorNames(
            java.util.Collection<String> creatorNames
    ) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (creatorNames == null) return result;
        for (String name : creatorNames) {
            String normalized = CreatorNameMatcher.normalized(name);
            if (!normalized.isEmpty()) result.add(normalized);
        }
        return result;
    }

    private static long parseTimestamp(String value) {
        try {
            return java.time.Instant.parse(clean(value)).toEpochMilli();
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static String truncate(String value, int max) {
        String clean = clean(value);
        if (clean.length() <= max) return clean;
        return clean.substring(0, Math.max(0, max - 1)).trim() + "…";
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    static final class Entry {
        // Transient flattened UI child. It never becomes a top-level persisted entry.
        CreatorItem creatorItem;
        Entry creatorParent;
        String id = "";
        String fingerprint = "";
        String category = "";
        String sourceKey = "";
        String sourceLabel = "";
        String title = "";
        String subtitle = "";
        String creatorName = "";
        String avatarUrl = "";
        String avatarReferer = "";
        String fapelloProfileUrl = "";
        String appVersion = "";
        String accountId = "";
        String socialType = "";
        String pageUrl = "";
        String videoTitle = "";
        String commentId = "";
        String actorName = "";
        String actorId = "";
        long timestamp;
        int count;
        int videoCount;
        boolean read;
        final ArrayList<CreatorItem> children = new ArrayList<>();
        final LinkedHashSet<String> backingIds = new LinkedHashSet<>();
        final LinkedHashSet<String> creatorAliases = new LinkedHashSet<>();
        final ArrayList<String> freshUrls = new ArrayList<>();
        final ArrayList<NativeContentItem> items = new ArrayList<>();

        JSONObject encode() throws Exception {
            JSONArray childValues = new JSONArray();
            for (CreatorItem child : children) childValues.put(child.encode());
            JSONObject value = new JSONObject()
                    .put("id", id)
                    .put("fingerprint", fingerprint)
                    .put("category", category)
                    .put("sourceKey", sourceKey)
                    .put("sourceLabel", sourceLabel)
                    .put("title", title)
                    .put("subtitle", subtitle)
                    .put("creatorName", creatorName)
                    .put("avatarUrl", avatarUrl)
                    .put("avatarReferer", avatarReferer)
                    .put("fapelloProfileUrl", fapelloProfileUrl)
                    .put("appVersion", appVersion)
                    .put("accountId", accountId)
                    .put("socialType", socialType)
                    .put("pageUrl", pageUrl)
                    .put("videoTitle", videoTitle)
                    .put("commentId", commentId)
                    .put("actorName", actorName)
                    .put("actorId", actorId)
                    .put("timestamp", timestamp)
                    .put("count", count)
                    .put("videoCount", videoCount)
                    .put("read", read)
                    .put("freshUrls", new JSONArray(freshUrls))
                    .put("items", ContentItemCodec.encodeList(items, MAX_ENTRIES))
                    .put("creatorItems", childValues);
            return value;
        }

        static Entry decode(JSONObject value) {
            if (value == null) return null;
            Entry entry = new Entry();
            entry.id = value.optString("id", "");
            entry.fingerprint = value.optString("fingerprint", "");
            entry.category = value.optString("category", "");
            entry.sourceKey = value.optString("sourceKey", "");
            entry.sourceLabel = value.optString("sourceLabel", "");
            entry.title = value.optString("title", "");
            entry.subtitle = value.optString("subtitle", "");
            entry.creatorName = value.optString("creatorName", "");
            entry.avatarUrl = value.optString("avatarUrl", "");
            entry.avatarReferer = value.optString("avatarReferer", "");
            entry.fapelloProfileUrl = value.optString("fapelloProfileUrl", "");
            entry.appVersion = value.optString("appVersion", "");
            entry.accountId = value.optString("accountId", "");
            entry.socialType = value.optString("socialType", "");
            entry.pageUrl = value.optString("pageUrl", "");
            entry.videoTitle = value.optString("videoTitle", "");
            entry.commentId = value.optString("commentId", "");
            entry.actorName = value.optString("actorName", "");
            entry.actorId = value.optString("actorId", "");
            if (entry.actorId.isEmpty() && CATEGORY_SOCIAL.equals(entry.category)) {
                String base = clean(BuildConfig.ACCOUNT_SUPABASE_URL) + "/storage/v1/object/public/avatars/";
                if (entry.avatarUrl.startsWith(base)) {
                    String folder = entry.avatarUrl.substring(base.length()).split("/", 2)[0];
                    try { entry.actorId = java.util.UUID.fromString(folder).toString(); } catch (Exception ignored) { }
                }
            }
            entry.timestamp = value.optLong("timestamp", 0L);
            entry.count = value.optInt("count", 0);
            entry.videoCount = value.optInt("videoCount", 0);
            entry.read = value.optBoolean("read", false);
            JSONArray urls = value.optJSONArray("freshUrls");
            if (urls != null) {
                for (int i = 0; i < urls.length(); i++) {
                    String url = urls.optString(i, "").trim();
                    if (!url.isEmpty()) entry.freshUrls.add(url);
                }
            }
            entry.items.addAll(ContentItemCodec.decodeList(value.optJSONArray("items"), MAX_ENTRIES));
            JSONArray children = value.optJSONArray("creatorItems");
            if (children != null) for (int i = 0; i < Math.min(children.length(), MAX_ENTRIES); i++) {
                CreatorItem child = CreatorItem.decode(children.optJSONObject(i));
                if (child != null) entry.children.add(child);
            }
            if (CATEGORY_ONLYFAP.equals(entry.category) && children == null) {
                // Old snapshots kept only one item. Recover remaining URLs as actionable rows.
                LinkedHashSet<String> known = new LinkedHashSet<>();
                for (NativeContentItem item : entry.items) {
                    CreatorItem child = new CreatorItem(CreatorUpdateIdentity.source(item),
                            entry.creatorName, item, entry.timestamp, entry.read);
                    if (known.add(child.id)) entry.children.add(child);
                }
                for (String url : entry.freshUrls) {
                    String kind = legacyItemKind(url, entry.videoCount == entry.count && entry.count > 0);
                    String thumbnail = kind.equals(NativeContentItem.KIND_IMAGE)
                            && url.matches("(?i).*\\.(?:jpg|jpeg|png|webp|gif|avif)(?:[?#].*)?$") ? url : "";
                    NativeContentItem item = new NativeContentItem(kind,
                            "Content", url, thumbnail, "", "", "");
                    CreatorItem child = new CreatorItem(CreatorUpdateIdentity.source(item),
                            entry.creatorName, item, entry.timestamp, entry.read);
                    if (known.add(child.id)) entry.children.add(child);
                }
            }
            entry.refreshCreatorState();
            if (entry.fingerprint.isEmpty()) {
                entry.fingerprint = fingerprint(entry.category, entry.title, entry.freshUrls);
            }
            if (entry.id.isEmpty()) entry.id = entry.fingerprint + ":" + entry.timestamp;
            return entry;
        }

        int unreadItems() {
            int count = 0;
            for (CreatorItem child : children) if (!child.read) count++;
            return children.isEmpty() ? (read ? 0 : Math.max(1, this.count)) : count;
        }

        void markChildrenRead() { for (CreatorItem child : children) child.read = true; }

        void refreshCreatorState() {
            if (!CATEGORY_ONLYFAP.equals(category) || children.isEmpty()) return;
            // Decoding recalculates identities, including duplicate URLs from older installs.
            LinkedHashMap<String, CreatorItem> unique = new LinkedHashMap<>();
            for (CreatorItem child : children) {
                CreatorItem existing = unique.putIfAbsent(child.id, child);
                if (existing != null) {
                    existing.read |= child.read;
                    existing.item = existing.item.merge(child.item);
                }
            }
            children.clear();
            children.addAll(unique.values());
            children.sort((a, b) -> Long.compare(b.timestamp, a.timestamp));
            count = children.size();
            videoCount = 0;
            freshUrls.clear();
            items.clear();
            for (CreatorItem child : children) {
                items.add(child.item);
                freshUrls.add(child.item.url);
                if (child.item.isVideo()) videoCount++;
            }
            read = unreadItems() == 0;
            int unread = unreadItems();
            subtitle = unread == 0 ? "All items read" : unread + (unread == 1 ? " new item" : " new items");
        }

        void mergeChildren(Entry other) {
            for (CreatorItem child : other.children) {
                CreatorItem existing = null;
                for (CreatorItem current : children) if (current.id.equals(child.id)
                        || CreatorUpdateIdentity.canonical(current.item.url).equals(CreatorUpdateIdentity.canonical(child.item.url))) {
                    existing = current; break;
                }
                if (existing == null) children.add(child);
                else {
                    existing.read |= child.read;
                    existing.item = existing.item.merge(child.item);
                }
            }
            while (children.size() > MAX_ENTRIES) children.remove(children.size() - 1);
            refreshCreatorState();
        }

        NativeContentItem firstItem() {
            return children.isEmpty() ? (items.isEmpty() ? null : items.get(0)) : children.get(0).item;
        }
    }

    private static String legacyItemKind(String url, boolean allVideos) {
        if (url.matches("(?i).*\\.(?:jpg|jpeg|png|webp|gif|avif)(?:[?#].*)?$")) return NativeContentItem.KIND_IMAGE;
        if (allVideos || url.matches("(?i).*\\.(?:mp4|webm|m4v|mov|m3u8|mpd)(?:[?#].*)?$"))
            return NativeContentItem.KIND_MEDIA;
        if (FapelloRepository.isPostUrl(url)) {
            try { return new java.net.URI(url).getPath().startsWith("/video/")
                    ? NativeContentItem.KIND_MEDIA : NativeContentItem.KIND_IMAGE; }
            catch (Exception ignored) { }
        }
        // Legacy profile/album markers lack media type. Keep their original focused-gallery route.
        return NativeContentItem.KIND_SERIES;
    }

    static final class CreatorItem {
        final String id;
        final String sourceKey;
        final String creatorName;
        NativeContentItem item;
        final long timestamp;
        boolean read;

        CreatorItem(String source, String creator, NativeContentItem item, long timestamp, boolean read) {
            sourceKey = source;
            creatorName = creator;
            this.item = item;
            id = CreatorUpdateIdentity.key(source, item);
            this.timestamp = timestamp;
            this.read = read;
        }
        JSONObject encode() throws Exception {
            return new JSONObject().put("source", sourceKey).put("creator", creatorName)
                    .put("content", ContentItemCodec.encode(item)).put("timestamp", timestamp).put("read", read);
        }
        static CreatorItem decode(JSONObject value) {
            if (value == null || value.optJSONObject("content") == null) return null;
            return new CreatorItem(value.optString("source"), value.optString("creator"),
                    ContentItemCodec.decode(value.optJSONObject("content")), value.optLong("timestamp"),
                    value.optBoolean("read"));
        }
    }

    private static final class CreatorAccumulator {
        final String name;
        final ArrayList<NativeContentItem> items = new ArrayList<>();
        final ArrayList<String> urls = new ArrayList<>();
        final ArrayList<SourceItem> sourceItems = new ArrayList<>();
        int videoCount;

        CreatorAccumulator(String name) {
            this.name = clean(name);
        }

        void add(String sourceKey, NativeContentItem item) {
            String identity = CreatorUpdateIdentity.key(sourceKey, item);
            for (SourceItem existing : sourceItems)
                if (identity.equals(CreatorUpdateIdentity.key(existing.sourceKey, existing.item))) return;
            items.add(item);
            sourceItems.add(new SourceItem(sourceKey, item));
            if (!urls.contains(item.url.trim())) urls.add(item.url.trim());
            if (item.isVideo()) videoCount++;
        }
    }

    private static final class SourceItem {
        final String sourceKey;
        final NativeContentItem item;

        SourceItem(String sourceKey, NativeContentItem item) {
            this.sourceKey = sourceKey;
            this.item = item;
        }
    }
}

