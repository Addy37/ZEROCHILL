package com.webapp.crazyshit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Shared gallery state, with media and paging cursors saved in one atomic snapshot. */
final class BunkrGallerySessionStore {
    private static final int MAX_SESSIONS = 8;
    private static final String HOT_PREFS = "onlyfap_hot_gallery_sessions";
    private static final Map<String, Integer> PINS = new LinkedHashMap<>();
    private static final Map<String, PageAccess> PAGE_ACCESS = new LinkedHashMap<>();

    static synchronized void pin(String id) {
        if (id != null && !id.isEmpty()) PINS.merge(id, 1, Integer::sum);
    }

    static synchronized boolean isPinned(String id) {
        return PINS.containsKey(id);
    }

    static synchronized void unpin(String id) {
        Integer count = PINS.get(id);
        if (count == null) return;
        if (count > 1) PINS.put(id, count - 1);
        else {
            PINS.remove(id);
            PAGE_ACCESS.remove(id);
            trim(null);
        }
    }

    static synchronized PageAccess pageAccess(String id) {
        pin(id);
        return PAGE_ACCESS.computeIfAbsent(id, ignored -> new PageAccess());
    }

    /** Foreground callers queue in order. Preparation only takes an immediately available turn. */
    static final class PageAccess {
        private final Semaphore turn = new Semaphore(1, true);

        void acquireForeground() throws InterruptedException { turn.acquire(); }

        boolean tryAcquireBackground() throws InterruptedException {
            // The timed form honors callers already queued on the fair semaphore.
            return turn.tryAcquire(0, TimeUnit.SECONDS);
        }

        boolean foregroundWaiting() { return turn.hasQueuedThreads(); }

        void release() { turn.release(); }
    }

    private static final LinkedHashMap<String, Session> SESSIONS = new LinkedHashMap<>();

    static final class Snapshot {
        final String title;
        final String albumUrl;
        final String creatorQuery;
        final ArrayList<NativeContentItem> items;
        final int currentPage;
        final boolean endReached;
        final Map<String, String> resolvedUrls;
        final Map<String, String> videoReferers;
        final String cursor;

        Snapshot(Session source, boolean committedOnly) {
            title = source.title;
            albumUrl = source.albumUrl;
            creatorQuery = source.creatorQuery;
            items = new ArrayList<>(committedOnly
                    ? source.items.subList(0, source.committedCount) : source.items);
            currentPage = source.currentPage;
            endReached = source.endReached;
            resolvedUrls = new LinkedHashMap<>(source.resolvedUrls);
            videoReferers = new LinkedHashMap<>(source.videoReferers);
            cursor = source.cursor;
        }
    }

    private static final class Session {
        final String title;
        final String albumUrl;
        final String creatorQuery;
        final ArrayList<NativeContentItem> items = new ArrayList<>();
        final LinkedHashMap<String, String> resolvedUrls = new LinkedHashMap<>();
        final LinkedHashMap<String, String> videoReferers = new LinkedHashMap<>();
        int currentPage;
        int committedCount;
        boolean endReached;
        String cursor = "";
        boolean reconciliationDirty;
        Future<?> restoredInventoryRepair;
        final Map<String, Integer> mediaPositions = new java.util.HashMap<>();

        Session(String title, String albumUrl, String creatorQuery) {
            this.title = title == null ? "OnlyFap gallery" : title;
            this.albumUrl = albumUrl == null ? "" : albumUrl;
            this.creatorQuery = creatorQuery == null ? "" : creatorQuery.trim();
        }
    }

    private BunkrGallerySessionStore() {
    }

    static synchronized String create(String title, String albumUrl) {
        return createInternal(title, albumUrl, "");
    }

    static synchronized void discardProfile(String id) {
        Session session = SESSIONS.get(id);
        if (session != null && session.creatorQuery.isEmpty() && !isPinned(id)) SESSIONS.remove(id);
    }

    static synchronized String createCreator(String title, String albumUrl, String creatorQuery) {
        return createInternal(title, albumUrl, creatorQuery);
    }

    static synchronized Snapshot createMissingCreator(String id, String title, String albumUrl, String query) {
        Session session = SESSIONS.get(id);
        if (session == null) {
            session = new Session(title, albumUrl, query);
            SESSIONS.put(id, session);
            trim(id);
        }
        return new Snapshot(session, false);
    }

    /** Shares an open gallery with a Smart Cache task, including a gallery loading its first page. */
    static synchronized String pinLiveCreator(String query) {
        String[] ids = SESSIONS.keySet().toArray(new String[0]);
        for (int i = ids.length - 1; i >= 0; i--) {
            String id = ids[i];
            if (isPinned(id) && query.equals(SESSIONS.get(id).creatorQuery)) {
                pin(id);
                return id;
            }
        }
        return null;
    }

    /** Reuse a warm, completed snapshot for a repeat visit within this process. */
    static synchronized String recentCreator(String query) {
        if (query == null || query.trim().isEmpty()) return null;
        String[] ids = SESSIONS.keySet().toArray(new String[0]);
        for (int i = ids.length - 1; i >= 0; i--) {
            Session session = SESSIONS.get(ids[i]);
            if (session != null && query.equalsIgnoreCase(session.creatorQuery)
                    && !session.items.isEmpty() && !session.cursor.isEmpty()) return ids[i];
        }
        return null;
    }

    /**
     * Returns the most recent persisted creator session id without parsing the snapshot.
     * This is cheap enough for a creator tap and lets the activity restore the gallery off-thread.
     */
    static String recentCreatorId(android.content.Context context, String query) {
        String warm = recentCreator(query);
        if (warm != null) return warm;
        if (context == null) return null;
        String key = creatorKey(query);
        if (key.isEmpty()) return null;
        String id = context.getApplicationContext()
                .getSharedPreferences(HOT_PREFS, 0)
                .getString(key, "");
        return id == null || id.trim().isEmpty() ? null : id.trim();
    }

    /**
     * Restores the persisted hot gallery for prewarming. Network work only starts when this misses.
     */
    static Snapshot restoreRecentCreator(android.content.Context context, String query) {
        String id = recentCreatorId(context, query);
        if (id == null) return null;
        Snapshot restored = restore(context, id);
        if (restored != null && query != null &&
                query.trim().equalsIgnoreCase(restored.creatorQuery) &&
                !restored.items.isEmpty() && !restored.cursor.isEmpty()) {
            return restored;
        }
        if (context != null) {
            context.getApplicationContext().getSharedPreferences(HOT_PREFS, 0)
                    .edit().remove(creatorKey(query)).apply();
        }
        return null;
    }

    private static String createInternal(String title, String albumUrl, String creatorQuery) {
        String id = UUID.randomUUID().toString();
        SESSIONS.put(id, new Session(title, albumUrl, creatorQuery));
        trim(id);
        return id;
    }

    static synchronized void replace(
            String id,
            List<NativeContentItem> items,
            int currentPage,
            boolean endReached
    ) {
        Session session = SESSIONS.get(id);
        if (session == null) return;
        session.items.clear();
        session.mediaPositions.clear();
        addUnique(session.items, items);
        session.committedCount = session.items.size();
        session.currentPage = Math.max(0, currentPage);
        session.endReached = endReached;
    }

    static synchronized int append(
            String id,
            List<NativeContentItem> items,
            int currentPage,
            boolean endReached
    ) {
        Session session = SESSIONS.get(id);
        if (session == null) return 0;
        int before = session.items.size();
        addUnique(session.items, items);
        session.committedCount = session.items.size();
        session.currentPage = Math.max(session.currentPage, currentPage);
        session.endReached = endReached;
        return session.items.size() - before;
    }

    static final class Reconciliation {
        int added;
        boolean dirty;
        boolean capped;
    }

    /** Keep the original order and URL identity while reconciling current source metadata. */
    static synchronized Reconciliation reconcileItems(String id, List<NativeContentItem> items, int limit) {
        Session session = SESSIONS.get(id);
        Reconciliation result = new Reconciliation();
        if (session == null) return result;
        if (session.mediaPositions.size() != session.items.size()) {
            session.mediaPositions.clear();
            for (int i = 0; i < session.items.size(); i++) session.mediaPositions.put(session.items.get(i).url, i);
        }
        for (NativeContentItem incoming : items) {
            if (incoming == null || incoming.url.isEmpty()) continue;
            Integer position = session.mediaPositions.get(incoming.url);
            if (position != null) {
                NativeContentItem existing = session.items.get(position);
                NativeContentItem merged = existing.withRefreshedArtwork(incoming);
                if (merged != existing) {
                    session.items.set(position, merged);
                    session.reconciliationDirty = true;
                }
                continue;
            }
            if (session.items.size() >= limit) {
                result.capped = true;
                continue;
            }
            session.mediaPositions.put(incoming.url, session.items.size());
            session.items.add(incoming);
            result.added++;
            session.reconciliationDirty = true;
        }
        session.committedCount = session.items.size();
        result.dirty = session.reconciliationDirty;
        return result;
    }

    static synchronized void reconciliationSaved(String id) {
        Session session = SESSIONS.get(id);
        if (session != null) session.reconciliationDirty = false;
    }

    static synchronized void updatePaging(String id, int currentPage, boolean endReached) {
        Session session = SESSIONS.get(id);
        if (session == null) return;
        session.currentPage = Math.max(session.currentPage, currentPage);
        session.endReached = endReached;
    }

    /** Make early media available to the fullscreen viewer before the batch cursor is saved. */
    static synchronized void appendPreview(String id, List<NativeContentItem> items) {
        Session session = SESSIONS.get(id);
        if (session != null) addUnique(session.items, items);
    }

    static synchronized void setResolvedUrl(String id, String pageUrl, String mediaUrl) {
        Session session = SESSIONS.get(id);
        if (session == null || pageUrl == null || pageUrl.isEmpty() ||
                mediaUrl == null || mediaUrl.isEmpty()) return;
        session.resolvedUrls.put(pageUrl, mediaUrl);
        session.videoReferers.remove(pageUrl);
    }

    static synchronized void setResolvedVideo(String id, String pageUrl, String mediaUrl,
            String requestReferer) {
        setResolvedUrl(id, pageUrl, mediaUrl);
        Session session = SESSIONS.get(id);
        if (session != null && pageUrl != null && !pageUrl.isEmpty()
                && mediaUrl != null && !mediaUrl.isEmpty()) {
            session.videoReferers.put(pageUrl,
                    requestReferer == null || requestReferer.isEmpty() ? pageUrl : requestReferer);
        }
    }

    static synchronized void clearResolvedUrl(String id, String pageUrl) {
        Session session = SESSIONS.get(id);
        if (session == null || pageUrl == null || pageUrl.isEmpty()) return;
        session.resolvedUrls.remove(pageUrl);
        session.videoReferers.remove(pageUrl);
    }

    static synchronized Snapshot snapshot(String id) {
        Session session = SESSIONS.get(id);
        return session == null ? null : new Snapshot(session, false);
    }

    static synchronized NativeContentItem cachedCollectionItem(String id, String url) {
        Session session = SESSIONS.get(id);
        if (session == null) return null;
        return collectionItem(session, url);
    }

    /** Inspect an exact saved session without restoring it into the active gallery or Smart Cache. */
    static String collectionGalleryQuery(android.content.Context context, String key, String id, String url) {
        if (id.isEmpty()) return "";
        org.json.JSONObject snapshot = ScreenSnapshotStore.read(context, id);
        if (snapshot == null || !key.equals(snapshot.optString("query"))) return "";
        org.json.JSONArray items = snapshot.optJSONArray("items");
        if (items == null) return "";
        for (int i = 0; i < Math.min(10000, items.length()); i++) {
            org.json.JSONObject item = items.optJSONObject(i);
            if (item != null && url.equals(item.optString("url"))) {
                org.json.JSONObject cursor = snapshot.optJSONObject("cursor");
                return cursor == null ? "" : cursor.optString("query");
            }
        }
        return "";
    }

    static synchronized CollectionOrigin.Result knownCollectionOrigin(String url) {
        CollectionOrigin.Link album = CollectionOrigin.Link.NONE;
        boolean ambiguous = false;
        for (Session session : SESSIONS.values()) {
            if (!session.creatorQuery.isEmpty()) continue;
            String parent = AlbumBookmarks.canonical(session.albumUrl);
            if (parent.isEmpty() || EromeRepository.isAlbumUrl(parent) || collectionItem(session, url) == null) continue;
            if (album.present() && !album.url().equals(parent)) {
                album = CollectionOrigin.Link.NONE;
                ambiguous = true;
                break;
            }
            album = new CollectionOrigin.Link(parent, CollectionOrigin.cleanTitle(session.title));
        }
        return new CollectionOrigin.Result(CollectionOrigin.Link.NONE, album, "", ambiguous, false);
    }

    private static NativeContentItem collectionItem(Session session, String url) {
        Integer index = session.mediaPositions.get(url);
        if (index != null && index < session.committedCount && url.equals(session.items.get(index).url))
            return session.items.get(index);
        // Ordinary album sessions have no incremental index. This remains a bounded local lookup.
        for (int i = 0; i < Math.min(2048, session.committedCount); i++) {
            NativeContentItem item = session.items.get(i);
            if (url.equals(item.url)) return item;
        }
        return null;
    }

    static synchronized int committedItemCount(String id) {
        Session session = SESSIONS.get(id);
        return session == null ? 0 : session.committedCount;
    }

    static synchronized List<String> collectionSessionIds() {
        return new ArrayList<>(SESSIONS.keySet());
    }

    static synchronized Snapshot committedSnapshot(String id) {
        Session session = SESSIONS.get(id);
        return session == null ? null : new Snapshot(session, true);
    }

    static synchronized void recordCreatorBatch(android.content.Context context, String id,
            List<NativeContentItem> items, boolean endReached, org.json.JSONObject cursor) {
        Session session = SESSIONS.get(id);
        if (session == null) {
            restore(context, id);
            session = SESSIONS.get(id);
        }
        if (session == null) {
            String query = cursor.optString("query");
            session = new Session(query, BunkrRepository.searchUrl(query), query);
            SESSIONS.put(id, session);
            trim(id);
        }
        addUnique(session.items, items);
        session.committedCount = session.items.size();
        session.currentPage++;
        session.endReached = endReached;
        session.cursor = cursor.toString();
        persist(context, id);
    }

    static synchronized void persist(android.content.Context context, String id) {
        Snapshot snapshot = committedSnapshot(id);
        if (snapshot == null) return;
        android.content.Context app = context.getApplicationContext();
        SNAPSHOT_IO.execute(() -> {
            try {
                org.json.JSONObject value = new org.json.JSONObject()
                        .put("title", snapshot.title).put("album", snapshot.albumUrl)
                        .put("query", snapshot.creatorQuery).put("page", snapshot.currentPage)
                        .put("end", snapshot.endReached)
                        .put("items", ContentItemCodec.encodeList(snapshot.items, 10000));
                if (!snapshot.cursor.isEmpty()) value.put("cursor", new org.json.JSONObject(snapshot.cursor));
                if (!snapshot.creatorQuery.isEmpty() && !snapshot.items.isEmpty()
                        && !snapshot.cursor.isEmpty()) {
                    // Publish the hot pointer only after the paired media/cursor snapshot is on disk.
                    boolean saved = ScreenSnapshotStore.saveRecentChecked(app, id, value);
                    if (saved) app.getSharedPreferences(HOT_PREFS, 0).edit()
                            .putString(creatorKey(snapshot.creatorQuery), id)
                            .apply();
                    GalleryIndexWorker.sharedProgress(app, snapshot.creatorQuery, id, snapshot.items.size());
                } else {
                    ScreenSnapshotStore.save(app, id, value);
                }
            } catch (Exception ignored) { }
        });
    }

    static boolean persistForIndex(android.content.Context context, String id) throws Exception {
        return enqueueIndexCheckpoint(context, id).get();
    }

    static synchronized Future<Boolean> enqueueIndexCheckpoint(
            android.content.Context context, String id) {
        Snapshot snapshot = committedSnapshot(id);
        if (snapshot == null || snapshot.items.size() > 10000) {
            return java.util.concurrent.CompletableFuture.completedFuture(false);
        }
        android.content.Context app = context.getApplicationContext();
        return SNAPSHOT_IO.submit(() -> {
            org.json.JSONObject value = new org.json.JSONObject()
                    .put("title", snapshot.title).put("album", snapshot.albumUrl)
                    .put("query", snapshot.creatorQuery).put("page", snapshot.currentPage)
                    .put("end", snapshot.endReached)
                    .put("items", ContentItemCodec.encodeList(snapshot.items, 10000));
            if (!snapshot.cursor.isEmpty()) {
                org.json.JSONObject cursor = new org.json.JSONObject(snapshot.cursor);
                // The prepared snapshot already contains these URLs; avoid duplicating them on disk.
                cursor.remove("media");
                value.put("cursor", cursor);
            }
            if (!ScreenSnapshotStore.saveChecked(app, id, value)) return false;
            if (!snapshot.creatorQuery.isEmpty() && !snapshot.items.isEmpty()
                    && !snapshot.cursor.isEmpty()) {
                return app.getSharedPreferences(HOT_PREFS, 0).edit()
                        .putString(creatorKey(snapshot.creatorQuery), id).commit();
            }
            return true;
        });
    }

    static Snapshot restore(android.content.Context context, String id) {
        Snapshot warm = snapshot(id);
        if (warm != null) return warm;
        org.json.JSONObject value = ScreenSnapshotStore.read(context, id);
        if (value == null) return null;
        synchronized (BunkrGallerySessionStore.class) {
            Snapshot newer = snapshot(id);
            if (newer != null) return newer;
            Session restored = new Session(value.optString("title"), value.optString("album"), value.optString("query"));
            restored.items.addAll(ContentItemCodec.decodeList(value.optJSONArray("items"), 10000));
            restored.committedCount = restored.items.size();
            restored.currentPage = value.optInt("page");
            restored.endReached = value.optBoolean("end");
            org.json.JSONObject cursor = value.optJSONObject("cursor");
            boolean repaired = !restored.creatorQuery.isEmpty() && repairOnlyHaven(restored, cursor);
            restored.cursor = cursor == null ? "" : cursor.toString();
            SESSIONS.put(id, restored);
            trim(id);
            if (repaired) {
                android.content.Context app = context.getApplicationContext();
                restored.restoredInventoryRepair = SNAPSHOT_IO.submit(() ->
                        GalleryIndexWorker.repairRestoredInventory(app, restored.creatorQuery, id));
                if (ScreenSnapshotStore.hasPrepared(context, id)) enqueueIndexCheckpoint(context, id);
                else persist(context, id);
            }
            return new Snapshot(restored, false);
        }
    }

    static synchronized Future<?> restoredInventoryRepair(String id) {
        Session session = SESSIONS.get(id);
        return session == null ? null : session.restoredInventoryRepair;
    }

    private static boolean repairOnlyHaven(Session session, org.json.JSONObject cursor) {
        SourceConfig.OnlyHaven config = null;
        java.util.Set<String> identities = new java.util.HashSet<>();
        java.util.Set<String> removed = new java.util.HashSet<>();
        for (java.util.Iterator<NativeContentItem> iterator = session.items.iterator(); iterator.hasNext();) {
            NativeContentItem item = iterator.next();
            if (!OnlyHavenMedia.isGalleryItem(item)) continue;
            if (config == null) config = OnlyHavenMedia.currentConfig();
            if (OnlyHavenMedia.isSiteAsset(item.url, config, null)
                    || !identities.add(OnlyHavenMedia.identity(item.url, config))) {
                removed.add(item.url);
                iterator.remove();
            }
        }
        if (removed.isEmpty()) return false;
        session.committedCount = session.items.size();
        org.json.JSONArray previous = cursor == null ? null : cursor.optJSONArray("media");
        if (previous != null) {
            org.json.JSONArray kept = new org.json.JSONArray();
            for (int i = 0; i < previous.length(); i++) {
                String url = previous.optString(i);
                if (!removed.contains(url)) kept.put(url);
            }
            try { cursor.put("media", kept); } catch (org.json.JSONException ignored) { }
        }
        return true;
    }

    private static String creatorKey(String query) {
        if (query == null) return "";
        String normalized = CreatorNameMatcher.normalized(query);
        if (normalized.isEmpty()) normalized = query.trim().toLowerCase(java.util.Locale.US);
        return normalized.isEmpty() ? "" : "creator:" + normalized;
    }

    private static final java.util.concurrent.ExecutorService SNAPSHOT_IO = java.util.concurrent.Executors.newSingleThreadExecutor();

    private static void addUnique(
            ArrayList<NativeContentItem> destination,
            List<NativeContentItem> incoming
    ) {
        if (incoming == null) return;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (NativeContentItem existing : destination) seen.add(existing.url);
        for (NativeContentItem candidate : incoming) {
            if (candidate != null && !candidate.url.isEmpty() && seen.add(candidate.url)) destination.add(candidate);
        }
    }

    private static void trim(String keep) {
        while (SESSIONS.size() > MAX_SESSIONS) {
            String oldest = null;
            for (String id : SESSIONS.keySet()) {
                if (!id.equals(keep) && !isPinned(id)) { oldest = id; break; }
            }
            if (oldest == null) break;
            SESSIONS.remove(oldest);
        }
    }
}
