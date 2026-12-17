package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.ImageView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.request.FutureTarget;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import java.io.File;
import java.io.FileOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Display-only, exact-profile avatar fallback. Never edits creator identity or favorites. */
final class CreatorAvatarFallback {
    // Shared with Favorites, Library, profiles and discovery. All cover recovery
    // uses the same two workers rather than starting separate provider pools.
    static final ThreadPoolExecutor COVER_IO = new ThreadPoolExecutor(
            2, 2, 20, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    static { COVER_IO.allowCoreThreadTimeOut(true); }
    private static final int SIDE = 192, MAX_FILES = 512, MAX_ART = 3, MAX_PROFILES = 3;
    private static final long MAX_BYTES = 24L * 1024 * 1024;
    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(16));
    private static final Map<String, List<Runnable>> PENDING = new HashMap<>();
    private static final Map<String, Long> MISSES = new LinkedHashMap<String, Long>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Long> e) { return size() > 128; }
    };
    static { IO.allowCoreThreadTimeOut(true); }
    private CreatorAvatarFallback() {}

    static List<String> profiles(NativeContentItem item, Collection<NativeContentItem> linked) {
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        if (item != null) addProfiles(urls, item);
        if (linked != null) for (NativeContentItem member : linked) if (member != null) addProfiles(urls, member);
        return new ArrayList<>(urls);
    }

    private static void addProfiles(Set<String> urls, NativeContentItem item) {
        if (knownProfile(item.url)) urls.add(item.url);
        for (String url : item.creatorProfileUrls) if (knownProfile(url)) urls.add(url);
    }

    private static boolean knownProfile(String url) {
        return FapelloRepository.isModelUrl(url) || PawchiveRepository.isProfile(url)
                || WikiFeetRepository.isXProfileUrl(url) || havenParts(url) != null;
    }

    private static String[] havenParts(String url) {
        if (!OnlyHavenRepository.isOnlyHavenUrl(url)) return null;
        try {
            URI uri = new URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme())) return null;
            String path = uri.getPath();
            String[] parts = path == null ? new String[0] : path.replaceAll("/+$", "").split("/");
            return parts.length == 4 && "creators".equals(parts[1])
                    && !parts[2].isEmpty() && !parts[3].isEmpty() ? parts : null;
        } catch (Exception ignored) { return null; }
    }

    static String bindingKey(NativeContentItem item) {
        return OnlyFapCreatorResults.key(item) + "|" + item.imageUrl + "|" + item.uploader
                + "|" + profiles(item, null);
    }

    static boolean eligibleThumbnail(NativeContentItem item) {
        if (item == null || !remoteImage(item.imageUrl) || item.isGif()) return false;
        // Provider-supplied still posters are allowed; never submit a video URL to Glide.
        String path;
        try { path = new URI(item.imageUrl).getPath().toLowerCase(Locale.ROOT); }
        catch (Exception ignored) { return false; }
        if (path.matches(".*\\.(mp4|m4v|webm|mov|mkv|wmv|avi|m3u8|mpd|gif)$")) return false;
        return item.isImage() || item.isVideo() && !item.imageUrl.equals(item.url)
                && !item.imageUrl.equals(item.sourceMediaUrl);
    }

    private static boolean remoteImage(String value) {
        if (value == null || value.isEmpty()) return false;
        try {
            URI uri = new URI(value);
            return uri.getHost() != null && "https".equalsIgnoreCase(uri.getScheme());
        } catch (Exception ignored) { return false; }
    }

    private static final class Art {
        final String url, referer;
        Art(String url, String referer) { this.url = url; this.referer = referer == null ? "" : referer; }
    }

    static GlideUrl model(String url, String referer) {
        boolean paw = PawchiveRepository.isArtwork(url) || PawchiveRepository.isDeliveryFor(referer, url);
        String agent = paw ? PawchiveMediaRequests.USER_AGENT :
                "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 Chrome/139.0 Mobile Safari/537.36";
        LazyHeaders.Builder headers = new LazyHeaders.Builder().setHeader("User-Agent", agent)
                .setHeader("Referer", paw ? PawchiveRepository.ORIGIN : referer == null ? "" : referer);
        return new GlideUrl(url, headers.build());
    }

    /** Official artwork from the displayed profile and explicit members, in display order. */
    static List<GlideUrl> favoriteOfficialArtwork(CreatorCatalog.FavoriteGroup group) {
        List<NativeContentItem> members = new ArrayList<>(group.members.values());
        if (!group.customAvatar) members.add(0, group.item);
        Map<String, GlideUrl> models = new LinkedHashMap<>();
        for (NativeContentItem member : members) {
            if (!remoteImage(member.imageUrl) || WikiFeetRepository.isRetiredItem(member)) continue;
            models.computeIfAbsent(member.imageUrl, url ->
                    model(url, member.uploader.isEmpty() ? member.url : member.uploader));
        }
        return new ArrayList<>(models.values());
    }

    static Set<String> favoriteSessionKeys(CreatorGallerySpec spec) {
        Set<String> keys = new LinkedHashSet<>();
        keys.add(spec.sessionKey);
        keys.addAll(spec.memberSessionKeys);
        return keys;
    }

    /** Exact stored sessions only; never match pictures by an unverified creator name. */
    private static List<NativeContentItem> favoriteGalleryMedia(Context context, Set<String> sessionKeys) {
        Map<String, NativeContentItem> media = new LinkedHashMap<>();
        for (String key : sessionKeys) {
            org.json.JSONObject task = GalleryIndexWorker.record(context, key);
            String smartSession = task == null ? "" : task.optString("session");
            String recentSession = BunkrGallerySessionStore.recentCreatorId(context, key);
            for (String id : new LinkedHashSet<>(Arrays.asList(smartSession, recentSession))) {
                if (id == null || id.isEmpty()) continue;
                BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.restore(context, id);
                if (snapshot == null || !key.equals(snapshot.creatorQuery)) continue;
                for (NativeContentItem item : snapshot.items) {
                    if (Thread.currentThread().isInterrupted()) return Collections.emptyList();
                    if ((item.isImage() || item.isVideo()) && !WikiFeetRepository.isRetiredItem(item))
                        media.putIfAbsent(item.kind + "\n" + item.url, item);
                }
            }
        }
        return new ArrayList<>(media.values());
    }

    private static boolean stillUrl(String url) {
        if (!remoteImage(url)) return false;
        try {
            String path = new URI(url).getPath().toLowerCase(Locale.ROOT);
            return path.matches(".*\\.(jpg|jpeg|png|webp|avif|bmp)$");
        } catch (Exception ignored) { return false; }
    }

    private static GlideUrl favoritePoster(NativeContentItem item) {
        if (item.isGif()) return null;
        String artwork = EromeRepository.gridArtwork(item);
        if (!remoteImage(artwork)) artwork = eligibleThumbnail(item) ? item.imageUrl : "";
        // A static picture may be its own artwork rather than having a separate thumbnail.
        if (artwork.isEmpty() && item.isImage()) {
            if (stillUrl(item.sourceMediaUrl)) artwork = item.sourceMediaUrl;
            else if (stillUrl(item.url)) artwork = item.url;
        }
        return artwork.isEmpty() ? null
                : BunkrGalleryAdapter.withHeaders(artwork, BunkrGalleryAdapter.imageReferer(item));
    }

    private static List<Object> favoriteCandidates(Context context, List<NativeContentItem> media,
                                                    boolean photos) {
        Set<File> files = new LinkedHashSet<>();
        Map<String, GlideUrl> posters = new LinkedHashMap<>();
        for (NativeContentItem item : media) {
            if (Thread.currentThread().isInterrupted()) return Collections.emptyList();
            if (item.isImage() != photos || item.isGif()) continue;
            File file = PreparedGalleryThumbnails.cached(context, item);
            if (file == null && item.isVideo()) file = BunkrMediaPreview.cached(context, item);
            if (file != null && files.size() < MAX_ART) files.add(file);
            if (posters.size() < MAX_ART) {
                GlideUrl poster = favoritePoster(item);
                if (poster != null) posters.putIfAbsent(poster.toStringUrl(), poster);
            }
            if (files.size() >= MAX_ART && posters.size() >= MAX_ART) break;
        }
        List<Object> candidates = new ArrayList<>(files);
        candidates.addAll(posters.values());
        return candidates;
    }

    static List<Object> favoriteGalleryArtwork(Context context, Set<String> sessionKeys) {
        List<NativeContentItem> media = favoriteGalleryMedia(context, sessionKeys);
        List<Object> result = favoriteCandidates(context, media, true);
        result.addAll(favoriteCandidates(context, media, false));
        return result;
    }

    static File favoriteCoverFile(Context context, Set<String> sessionKeys) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    String.join("\n", new TreeSet<>(sessionKeys)).getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder();
            for (byte value : digest) name.append(String.format(Locale.ROOT, "%02x", value));
            return new File(new File(context.getCacheDir(), "favorite_creator_covers_v1"), name + ".jpg");
        } catch (Exception impossible) { throw new IllegalStateException(impossible); }
    }

    private static final Map<String, Long> FAVORITE_MISSES = new LinkedHashMap<String, Long>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Long> e) { return size() > 256; }
    };
    private static final Set<String> FAVORITE_IN_FLIGHT = new HashSet<>();

    private static boolean usableFile(File file) {
        if (!file.isFile() || file.length() == 0) return false;
        android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        return bounds.outWidth > 1 && bounds.outHeight > 1;
    }

    static String homeProfile(NativeContentItem creator) {
        return knownProfile(creator.url) ? OnlyFapCreatorResults.profileKey(creator.url) : "";
    }

    static boolean homePortraitUrl(String url) {
        if (!remoteImage(url)) return false;
        String path = URI.create(url).getPath().toLowerCase(Locale.ROOT);
        return !path.contains("/data/avatars/default/") && !path.contains("placeholder")
                && !path.endsWith(".svg");
    }

    static File cachedHomeSharedCover(Context context, NativeContentItem creator) {
        String profile = homeProfile(creator);
        if (profile.isEmpty()) return null;
        File direct = favoriteCoverFile(context, favoriteSessionKeys(CreatorGallerySpec.from(creator)));
        if (usableFile(direct)) return direct;
        // The header may have been constructed from a different saved metadata
        // revision. Mirror its exact-profile lookup, never a display-name match
        // or a manually merged group's cover.
        for (NativeContentItem saved : CreatorCatalog.all(context)) {
            if (WikiFeetRepository.isRetiredItem(saved) || !profile.equals(homeProfile(saved))) continue;
            File alternate = favoriteCoverFile(context, favoriteSessionKeys(CreatorGallerySpec.from(saved)));
            return !direct.equals(alternate) && usableFile(alternate) ? alternate : null;
        }
        return null;
    }

    private static File homePortraitFile(Context app, String profile) {
        return profile.isEmpty() ? null
                : favoriteCoverFile(app, Collections.singleton("onlyfap-portrait:" + profile));
    }

    static File resolveHomePortrait(Context app, NativeContentItem creator, boolean online)
            throws InterruptedException {
        String profile = homeProfile(creator);
        File cover = homePortraitFile(app, profile);
        if (cover == null) return null;
        if (usableFile(cover)) {
            AppPerformance.record("OnlyFap portrait recovery disk hit", 0);
            return cover;
        }
        // The gallery header and Favorites already use the session-keyed cover
        // cache. Reuse its exact single-profile cover before attempting recovery.
        // This is a local file lookup, not a new artwork request.
        File shared = cachedHomeSharedCover(app, creator);
        if (shared != null) return shared;
        long deadline = SystemClock.elapsedRealtime() + (online ? 8_000L : 1_500L);
        OnlyFapHeroMemory.Entry hero = OnlyFapHeroMemory.read(app);
        if (hero != null && profile.equals(homeProfile(hero.creator)) && homePortraitUrl(hero.imageUrl)
                && saveFavoritePoster(app, model(hero.imageUrl, hero.referer), cover, deadline, true))
            return cover;

        String sessionKey = GalleryIndexWorker.resolvedKey(app, CreatorGallerySpec.from(creator));
        org.json.JSONObject cached = GalleryIndexWorker.record(app, sessionKey);
        String recent = BunkrGallerySessionStore.recentCreatorId(app, sessionKey);
        Set<String> sessions = new LinkedHashSet<>(Arrays.asList(recent, cached == null ? "" : cached.optString("session")));
        Set<String> attempted = new HashSet<>();
        for (String id : sessions) {
            if (id == null || id.isEmpty() || SystemClock.elapsedRealtime() >= deadline) continue;
            BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.restore(app, id);
            if (snapshot != null && sessionKey.equals(snapshot.creatorQuery)
                    && tryHomeGallery(app, profile, snapshot.items, cover, deadline, attempted, false)) return cover;
        }
        // Records from other sources can share a display name. The provider profile must match.
        if (online && SystemClock.elapsedRealtime() < deadline) {
            for (NativeContentItem alternative : CreatorCatalog.all(app)) {
                String url = alternative.imageUrl.trim();
                if (url.equals(creator.imageUrl.trim()) || !homePortraitUrl(url)
                        || !profile.equals(homeProfile(alternative))) continue;
                String referer = alternative.uploader.isEmpty() ? alternative.url : alternative.uploader;
                if (!profile.equals(OnlyFapCreatorResults.profileKey(referer))) continue;
                boolean small = PawchiveRepository.isArtwork(url) || !FapelloRepository.originalUrlFromPreview(url).isEmpty();
                if (saveFavoritePoster(app, model(url, referer), cover, deadline, !small)) return cover;
                break;
            }
        }

        if (!online || SystemClock.elapsedRealtime() >= deadline) return null;
        String host = URI.create(creator.url).getHost();
        if (host == null || PreparedGalleryThumbnails.hostCoolingDown(host)) return null;
        AppPerformance.record("OnlyFap portrait recovery profile fetch", 0);
        try {
            if (WikiFeetRepository.isXProfileUrl(creator.url)) {
                WikiFeetRepository.Creator exact = new WikiFeetRepository().fetchProfile(
                        app, WikiFeetRepository.Site.WIKIFEET_X, creator.url);
                if (profile.equals(OnlyFapCreatorResults.profileKey(exact.url))
                        && homePortraitUrl(exact.imageUrl) && !exact.imageUrl.equals(creator.imageUrl.trim())
                        && saveFavoritePoster(app, model(exact.imageUrl, exact.url), cover, deadline, false))
                    return cover;
                return null;
            }
            return tryHomeGallery(app, profile, firstPage(app, creator.title, creator.url),
                    cover, deadline, new HashSet<>(), true) ? cover : null;
        } catch (java.io.IOException error) {
            if (PreparedGalleryThumbnails.isRateLimited(error)) PreparedGalleryThumbnails.deferHost(host);
            return null;
        }
    }

    private static boolean tryHomeGallery(Context app, String profile, List<NativeContentItem> items,
            File cover, long deadline, Set<String> attempted, boolean online) throws InterruptedException {
        // Scan prepared tiles first. Three earlier URLs missing from Glide must not
        // exhaust the request budget before a later, already prepared image.
        List<NativeContentItem> eligible = new ArrayList<>();
        for (boolean photos : new boolean[]{true, false}) {
            for (int i = 0; i < Math.min(32, items.size()); i++) {
                if (SystemClock.elapsedRealtime() >= deadline) return false;
                NativeContentItem item = items.get(i);
                if (item.isImage() != photos || !ownedHomeGalleryMedia(profile, item)) continue;
                File local = PreparedGalleryThumbnails.cached(app, item);
                if (local == null) local = BunkrMediaPreview.cached(app, item);
                if (local != null && saveCover(app, local, cover, deadline, false)) return true;
                eligible.add(item);
            }
        }
        // The OnlyHaven grid may have cached the original instead of the preview.
        // Probe the same Glide model locally, never download an original for a portrait.
        if (!online) {
            int probes = 0;
            for (NativeContentItem item : eligible) {
                if (probes >= MAX_ART || SystemClock.elapsedRealtime() >= deadline) break;
                if (!GalleryBlackImage.eligible(item)) continue;
                probes++;
                if (saveFavoritePoster(app, BunkrGalleryAdapter.withHeaders(item.url,
                        BunkrGalleryAdapter.imageReferer(item)), cover, deadline, true)) return true;
            }
        }
        for (NativeContentItem item : eligible) {
            if (SystemClock.elapsedRealtime() >= deadline || attempted.size() >= MAX_ART) break;
            String url = homeGalleryThumbnail(item, online);
            if (url.isEmpty() || !attempted.add(url)) continue;
            if (saveFavoritePoster(app, BunkrGalleryAdapter.withHeaders(url,
                    BunkrGalleryAdapter.imageReferer(item)), cover, deadline, !online)) return true;
        }
        return false;
    }

    static String homeGalleryThumbnail(NativeContentItem item, boolean online) {
        // OnlyHaven uses the same storage-key preview route for photos and videos.
        // HTML listings may carry only the original. Never fetch it for a card.
        if (OnlyHavenRepository.isOnlyHavenUrl(item.uploader)) {
            SourceConfig.OnlyHaven config = OnlyHavenMedia.currentConfig();
            if (online && config != null && !config.enabled) return "";
            String preview = OnlyHavenMedia.videoArtwork(item.url, config);
            if (!preview.isEmpty()) {
                if (homePortraitUrl(item.imageUrl) && OnlyHavenMedia.sameResource(preview, item.imageUrl))
                    return item.imageUrl;
                return preview;
            }
        }
        return eligibleThumbnail(item) && (!online || homePreviewUrl(item)) ? item.imageUrl : "";
    }

    static boolean ownedHomeGalleryMedia(String profile, NativeContentItem media) {
        return !profile.isEmpty() && (media.isImage() || media.isVideo()) && !media.isGif()
                && profile.equals(OnlyFapCreatorResults.profileKey(media.uploader));
    }

    static boolean homePreviewUrl(NativeContentItem media) {
        String url = media.imageUrl;
        if (!homePortraitUrl(url) || url.equals(media.url) || url.equals(media.sourceMediaUrl)) return false;
        URI parsed = URI.create(url);
        String path = parsed.getPath();
        return !FapelloRepository.originalUrlFromPreview(url.split("[?#]", 2)[0]).isEmpty()
                || PawchiveRepository.isThumbnail(url)
                || ("img.cum.st".equalsIgnoreCase(parsed.getHost()) && path.startsWith("/thumbnail/")
                        && path.endsWith("/preview.webp"));
    }

    /**
     * One visible missing cover, not a gallery recache. Prefer a photo, then a video still.
     * Cache probes are local; a small bounded set of existing gallery artwork URLs can be
     * requested only when browsing online. Never download a video to obtain a cover.
     */
    static File resolveFavoriteArtwork(Context context, Set<String> sessionKeys, boolean online,
                                       CreatorCatalog.FavoriteGroup group) {
        File cover = favoriteCoverFile(context, sessionKeys);
        String key = cover.getName();
        boolean recover = false;
        long deadline = SystemClock.elapsedRealtime() + 18_000L;
        try {
            // A quick rebind can overlap the previous tile's fetch. Wait only on the
            // worker, then reuse the file or take over if that request was cancelled.
            if (online) synchronized (FAVORITE_MISSES) {
                while (FAVORITE_IN_FLIGHT.contains(key)) {
                    long left = deadline - SystemClock.elapsedRealtime();
                    if (left <= 0) return null;
                    FAVORITE_MISSES.wait(left);
                }
                recover = FAVORITE_MISSES.getOrDefault(key, 0L) <= SystemClock.elapsedRealtime()
                        && FAVORITE_IN_FLIGHT.add(key);
            }
            if (usableFile(cover)) return cover;
            if (group != null && group.members.size() <= 1) {
                File portrait = homePortraitFile(context, homeProfile(group.item));
                if (portrait != null && usableFile(portrait)) return portrait;
            }
            List<NativeContentItem> media = favoriteGalleryMedia(context, sessionKeys);
            for (boolean photos : new boolean[]{true, false}) {
                List<Object> candidates = favoriteCandidates(context, media, photos);
                for (Object candidate : candidates) {
                    if (Thread.currentThread().isInterrupted()) return null;
                    if (candidate instanceof File && usableFile((File) candidate)) return (File) candidate;
                }
                for (Object candidate : candidates) {
                    if (candidate instanceof GlideUrl
                            && saveFavoritePoster(context, (GlideUrl) candidate, cover, deadline, true)) return cover;
                }
                if (recover) for (Object candidate : candidates) {
                    if (candidate instanceof GlideUrl
                            && saveFavoritePoster(context, (GlideUrl) candidate, cover, deadline, false)) return cover;
                }
            }
            // Existing local/remote snapshot candidates failed. A visible Favorite can
            // request a single preview without creating a gallery session or a cache job.
            if (recover && group != null && previewAllowed(deadline)) {
                File result = fetchFavoriteCoverPreview(context, group, cover, deadline);
                if (result != null) return result;
            }
            if (recover && !Thread.currentThread().isInterrupted()) synchronized (FAVORITE_MISSES) {
                FAVORITE_MISSES.put(key, SystemClock.elapsedRealtime() + 120_000L);
            }
            return null;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (recover) synchronized (FAVORITE_MISSES) {
                FAVORITE_IN_FLIGHT.remove(key);
                FAVORITE_MISSES.notifyAll();
            }
        }
    }

    private static File saveFavoritePreview(Context app, List<NativeContentItem> preview, File cover,
                                            long deadline) throws InterruptedException {
        for (boolean photos : new boolean[]{true, false}) {
            for (Object candidate : favoriteCandidates(app, preview, photos)) {
                if (!previewAllowed(deadline)) return null;
                if (candidate instanceof File && usableFile((File) candidate)) return (File) candidate;
                if (candidate instanceof GlideUrl
                        && saveFavoritePoster(app, (GlideUrl) candidate, cover, deadline, false)) return cover;
            }
        }
        return null;
    }

    /** Exact selected profiles first; no cross-source guessing for an explicit identity. */
    static List<String> favoritePreviewProfiles(CreatorCatalog.FavoriteGroup group) {
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        List<NativeContentItem> members = new ArrayList<>();
        members.add(group.item);
        members.addAll(group.members.values());
        for (NativeContentItem member : members) {
            if (member == null || WikiFeetRepository.isRetiredItem(member)) continue;
            List<String> candidates = new ArrayList<>(member.creatorProfileUrls);
            candidates.add(0, member.url);
            for (String url : candidates) {
                if (knownProfile(url) || BunkrRepository.isAlbumUrl(url) || EromeRepository.isAlbumUrl(url))
                    urls.add(url);
            }
        }
        return new ArrayList<>(urls);
    }

    private static boolean previewAllowed(long deadline) throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        return SystemClock.elapsedRealtime() < deadline;
    }

    /**
     * Reuse existing provider preview methods for the selected creator only. At most two
     * explicitly linked profiles. For a name-only row, prefer verified search artwork
     * before opening a preview. No gallery pagination, session writes or preloader.
     */
    static File fetchFavoriteCoverPreview(Context app, CreatorCatalog.FavoriteGroup group,
            File cover, long deadline) throws InterruptedException {
        List<String> profiles = favoritePreviewProfiles(group);
        if (!profiles.isEmpty()) {
            List<NativeContentItem> candidates = new ArrayList<>();
            int checked = 0;
            for (String url : profiles) {
                if (++checked > 2 || !previewAllowed(deadline)) break;
                try {
                    List<NativeContentItem> page;
                    if (BunkrRepository.isAlbumUrl(url)) page = new BunkrRepository().fetchAlbum(app, url, 1);
                    else if (EromeRepository.isAlbumUrl(url)) page = new EromeRepository().fetchAlbum(app, url);
                    else page = firstPage(app, group.item.title, url);
                    if (page == null) continue;
                    candidates.addAll(page);
                    if (page.stream().anyMatch(item -> item.isImage() && favoritePoster(item) != null)) break;
                } catch (java.io.IOException ignored) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                }
            }
            return saveFavoritePreview(app, candidates, cover, deadline);
        }
        if (WikiFeetRepository.isRetiredItem(group.item)) return null;
        String query = group.item.searchQuery.trim().isEmpty() ? group.item.title.trim() : group.item.searchQuery.trim();
        if (query.length() < 3 || query.startsWith("pawchive:") || !previewAllowed(deadline)) return null;
        try {
            FapelloRepository repository = new FapelloRepository();
            List<FapelloRepository.Model> matches = repository.searchGalleryModels(app, query, 1);
            if (matches.size() == 1 && CreatorGalleryMatch.fapelloMatches(matches.get(0), query)
                    && previewAllowed(deadline)) {
                FapelloRepository.Model model = matches.get(0);
                // Shared rows often contain only a key. The verified search result
                // can have a usable portrait even when the gallery page is blocked.
                File portrait = homePortraitFile(app, OnlyFapCreatorResults.profileKey(model.url));
                if (portrait != null && usableFile(portrait)) return portrait;
                if (savePortrait(app, model.imageUrl, model.url, cover, deadline)) return cover;
                if (!previewAllowed(deadline)) return null;
                List<NativeContentItem> page = repository.fetchCreatorPreview(app, model, true);
                if (page != null && !page.isEmpty()) {
                    File result = saveFavoritePreview(app, page, cover, deadline);
                    if (result != null) return result;
                }
            }
        } catch (java.io.IOException ignored) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        }
        if (!previewAllowed(deadline)) return null;
        try {
            BunkrRepository repository = new BunkrRepository();
            List<NativeContentItem> albums = repository.searchAlbums(app, query, 1);
            for (NativeContentItem album : albums) {
                if (!previewAllowed(deadline)) break;
                if (BunkrCreatorGalleryRepository.confirmedAlbum(album, Collections.singletonList(query))) {
                    if (savePortrait(app, album.imageUrl, album.url, cover, deadline)) return cover;
                    if (!previewAllowed(deadline)) return null;
                    File result = saveFavoritePreview(app, repository.fetchAlbum(app, album.url, 1), cover, deadline);
                    if (result != null) return result;
                    break; // One confirmed album per lookup, even when it contains no usable still.
                }
            }
        } catch (java.io.IOException ignored) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        }
        // An unlinked, single creator may exist only on OnlyHaven. Limit this
        // last check to the configured search API, with no WebView or gallery.
        if (group.members.isEmpty() && group.item.url.isEmpty() && previewAllowed(deadline)) {
            try {
                OnlyHavenRepository.Creator creator = new OnlyHavenRepository().searchCoverCreator(app, query);
                if (creator != null && savePortrait(app, creator.imageUrl, creator.url, cover, deadline)) return cover;
            } catch (java.io.IOException ignored) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            }
        }
        return null;
    }

    private static boolean savePortrait(Context app, String url, String profile, File cover,
                                        long deadline) throws InterruptedException {
        return stillUrl(url) && homePortraitUrl(url) && previewAllowed(deadline)
                && saveFavoritePoster(app, model(url, profile), cover, deadline, false);
    }

    private static boolean saveFavoritePoster(Context app, GlideUrl source, File file,
                                               long deadline, boolean cacheOnly) throws InterruptedException {
        return saveCover(app, source, file, deadline, cacheOnly);
    }

    private static boolean saveCover(Context app, Object source, File file,
                                     long deadline, boolean cacheOnly) throws InterruptedException {
        FutureTarget<Bitmap> request = null;
        File temporary = null;
        GlideUrl remote = source instanceof GlideUrl ? (GlideUrl) source : null;
        String url = remote == null ? "" : remote.toStringUrl();
        String host = remote == null ? null : android.net.Uri.parse(url).getHost();
        try {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if (!cacheOnly && remote != null) {
                if (host == null || PreparedGalleryThumbnails.hostCoolingDown(host)) return false;
                if (PawchiveRepository.isArtwork(url)
                        || PawchiveRepository.isDeliveryFor(remote.getHeaders().get("Referer"), url))
                    PawchiveMediaRequests.awaitStart();
            }
            long remaining = Math.min(cacheOnly ? 1500L : 6000L, deadline - SystemClock.elapsedRealtime());
            if (remaining <= 0) return false;
            request = Glide.with(app).asBitmap().load(source)
                    .override(SIDE, SIDE * 4 / 3).centerCrop().disallowHardwareConfig()
                    .diskCacheStrategy(DiskCacheStrategy.ALL).onlyRetrieveFromCache(cacheOnly)
                    .priority(Priority.LOW).submit(SIDE, SIDE * 4 / 3);
            Bitmap bitmap = request.get(remaining, TimeUnit.MILLISECONDS);
            if (bitmap == null || bitmap.getWidth() < 2 || bitmap.getHeight() < 2
                    || !BunkrMediaPreview.hasVisiblePixels(bitmap)) return false;
            File dir = file.getParentFile();
            if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) return false;
            temporary = File.createTempFile("cover-", ".tmp", dir);
            try (FileOutputStream stream = new FileOutputStream(temporary)) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 84, stream)) return false;
            }
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            synchronized (CreatorAvatarFallback.class) {
                if (!usableFile(file) && !temporary.renameTo(file)) return false;
                prune(dir, file);
            }
            return true;
        } catch (InterruptedException stopped) { throw stopped; }
        catch (Exception failure) {
            if (!cacheOnly && host != null && PreparedGalleryThumbnails.isRateLimited(failure))
                PreparedGalleryThumbnails.deferHost(host);
            return false;
        } finally {
            if (temporary != null) temporary.delete();
            if (request != null) Glide.with(app).clear(request);
        }
    }

    static RequestListener<Drawable> listener(ImageView image, NativeContentItem item,
            Collection<NativeContentItem> linked, BooleanSupplier current, int size, boolean circle) {
        return new RequestListener<Drawable>() {
            @Override public boolean onLoadFailed(GlideException error, Object model,
                    Target<Drawable> target, boolean first) {
                // Do not recursively replace a Glide request from inside its own callback.
                image.post(() -> start(image, item, linked, current, size, circle));
                return false;
            }
            @Override public boolean onResourceReady(Drawable resource, Object model,
                    Target<Drawable> target, DataSource source, boolean first) { return false; }
        };
    }

    static void start(ImageView image, NativeContentItem item, Collection<NativeContentItem> linked,
                      BooleanSupplier current, int size, boolean circle) {
        start(image, item, linked, current, size, circle, 0);
    }

    private static void start(ImageView image, NativeContentItem item, Collection<NativeContentItem> linked,
                              BooleanSupplier current, int size, boolean circle, int retries) {
        if (!current.getAsBoolean()) return;
        List<NativeContentItem> members = linked == null ? Collections.emptyList() : new ArrayList<>(linked);
        List<String> urls = profiles(item, members);
        if (urls.isEmpty()) return;
        Context app = image.getContext().getApplicationContext();
        File file = cacheFile(app, urls);
        if (file == null) return;
        Runnable deliver = () -> {
            if (!current.getAsBoolean() || !image.isAttachedToWindow() || !file.isFile() || file.length() == 0) return;
            com.bumptech.glide.RequestBuilder<Drawable> request = Glide.with(image).load(file)
                    .override(Math.max(1,size), Math.max(1,size)).diskCacheStrategy(DiskCacheStrategy.NONE)
                    .error(R.drawable.ic_more_account);
            if (circle) request.circleCrop(); else request.centerCrop();
            request.into(image);
        };
        if (file.isFile() && file.length() > 0) { image.post(deliver); return; }
        String key = file.getName();
        synchronized (PENDING) {
            List<Runnable> pending = PENDING.get(key);
            if (pending != null) { if (pending.size() < 8) pending.add(deliver); return; }
            if (MISSES.getOrDefault(key, 0L) > SystemClock.elapsedRealtime()) return;
            PENDING.put(key, new ArrayList<>(Collections.singletonList(deliver)));
        }
        try {
            IO.execute(() -> {
                boolean found = false;
                try { found = resolve(app, item, members, urls, file); }
                catch (Exception ignored) {}
                finally {
                    List<Runnable> callbacks;
                    synchronized (PENDING) {
                        callbacks = PENDING.remove(key);
                        if (!found) MISSES.put(key, SystemClock.elapsedRealtime() + 120_000L);
                    }
                    if (found && callbacks != null) {
                        Handler main = new Handler(Looper.getMainLooper());
                        for (Runnable callback : callbacks) main.post(callback);
                    }
                }
            });
        } catch (RejectedExecutionException ignored) {
            synchronized (PENDING) { PENDING.remove(key); }
            if (retries < 4) image.postDelayed(() -> {
                if (image.isAttachedToWindow() && current.getAsBoolean())
                    start(image, item, members, current, size, circle, retries + 1);
            }, 1500L * (retries + 1));
        }
    }

    private static boolean resolve(Context app, NativeContentItem item, List<NativeContentItem> linked,
                                   List<String> urls, File file) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 30_000L;
        LinkedHashSet<String> attempted = new LinkedHashSet<>();
        attempted.add(item.imageUrl); // The original request has already failed.
        // Known alternate official pictures only, from explicit group membership or the same profile URL.
        List<NativeContentItem> known = new ArrayList<>(linked);
        if (!urls.isEmpty()) {
            Set<String> keys = new HashSet<>();
            for (String url : urls) keys.add(OnlyFapCreatorResults.profileKey(url));
            for (NativeContentItem candidate : CreatorCatalog.all(app)) {
                if (!keys.contains(OnlyFapCreatorResults.profileKey(candidate.url))) continue;
                known.add(candidate);
            }
        }
        int tried = 0;
        for (NativeContentItem member : known) {
            if (tried >= MAX_ART || SystemClock.elapsedRealtime() >= deadline) break;
            if (!remoteImage(member.imageUrl) || !attempted.add(member.imageUrl)) continue;
            tried++;
            if (save(app, new Art(member.imageUrl, member.uploader.isEmpty() ? member.url : member.uploader), file, deadline)) return true;
        }

        // Reuse an already available gallery snapshot before asking an exact source for one page.
        CreatorGallerySpec spec = CreatorGallerySpec.from(item);
        BunkrGallerySessionStore.Snapshot cached = BunkrGallerySessionStore.restoreRecentCreator(app, spec.sessionKey);
        if (cached != null && tryMedia(app, cached.items, attempted, file, deadline)) return true;
        int checked = 0;
        for (String url : urls) {
            if (++checked > MAX_PROFILES || SystemClock.elapsedRealtime() >= deadline) break;
            try {
                List<NativeContentItem> page = firstPage(app, item.title, url);
                if (tryMedia(app, page, attempted, file, deadline)) return true;
            } catch (java.io.IOException ignored) {}
        }
        return false;
    }

    private static boolean tryMedia(Context app, List<NativeContentItem> items, Set<String> attempted,
                                    File file, long deadline) throws InterruptedException {
        int tried = 0;
        ArrayList<NativeContentItem> ranked = new ArrayList<>(items);
        ranked.sort(Comparator.comparing(media -> !media.isImage()));
        for (NativeContentItem media : ranked) {
            if (tried >= MAX_ART || SystemClock.elapsedRealtime() >= deadline) break;
            if (!eligibleThumbnail(media) || !attempted.add(media.imageUrl)) continue;
            String referer = WikiFeetRepository.imageReferer(media);
            if (referer.isEmpty()) referer = media.uploader.isEmpty() ? media.url : media.uploader;
            tried++;
            if (save(app, new Art(media.imageUrl, referer), file, deadline)) return true;
        }
        return false;
    }

    private static List<NativeContentItem> firstPage(Context app, String name, String url) throws java.io.IOException {
        PawchiveRepository.Creator paw = PawchiveRepository.profile(url, name);
        if (paw != null) return new PawchiveRepository().galleryPage(paw, 0, false).items;
        if (FapelloRepository.isModelUrl(url))
            return new FapelloRepository().fetchCreatorPreview(app, new FapelloRepository.Model(name, url, ""), true);
        String[] haven = havenParts(url);
        if (haven != null) return new OnlyHavenRepository().fetchCreatorMedia(app,
                new OnlyHavenRepository.Creator(haven[2], haven[3], name, url, ""), 1, 24);
        if (WikiFeetRepository.isXProfileUrl(url)) return new WikiFeetRepository().fetchCreatorMedia(app,
                new WikiFeetRepository.Creator(WikiFeetRepository.Site.WIKIFEET_X, name, url, "", 0), 1, 24);
        return Collections.emptyList();
    }

    private static boolean save(Context app, Art art, File target, long deadline) throws InterruptedException {
        if (!remoteImage(art.url)) return false;
        FutureTarget<Bitmap> request = null;
        File tmp = null;
        try {
            if (PawchiveRepository.isArtwork(art.url) || PawchiveRepository.isDeliveryFor(art.referer, art.url))
                PawchiveMediaRequests.awaitStart();
            long left = Math.min(8_000L, deadline - SystemClock.elapsedRealtime());
            if (left <= 0) return false;
            request = Glide.with(app).asBitmap().load(model(art.url, art.referer))
                    .override(SIDE, SIDE).centerCrop().disallowHardwareConfig()
                    .diskCacheStrategy(DiskCacheStrategy.RESOURCE).priority(Priority.LOW).submit(SIDE, SIDE);
            Bitmap bitmap = request.get(left, TimeUnit.MILLISECONDS);
            if (bitmap == null || bitmap.getWidth() < 2 || bitmap.getHeight() < 2) return false;
            File dir = target.getParentFile();
            if (!dir.isDirectory() && !dir.mkdirs()) return false;
            tmp = File.createTempFile("avatar-", ".tmp", dir);
            try (FileOutputStream output = new FileOutputStream(tmp)) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 84, output)) return false;
            }
            if (!tmp.renameTo(target)) return false;
            prune(dir, target);
            return true;
        } catch (InterruptedException interrupted) { throw interrupted; }
        catch (Exception ignored) { return false; }
        finally {
            if (tmp != null) tmp.delete();
            if (request != null) Glide.with(app).clear(request);
        }
    }

    private static File cacheFile(Context app, List<String> profiles) {
        try {
            TreeSet<String> canonical = new TreeSet<>();
            for (String profile : profiles) canonical.add(OnlyFapCreatorResults.profileKey(profile));
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    String.join("\n", canonical).getBytes(StandardCharsets.UTF_8));
            StringBuilder key = new StringBuilder();
            for (byte b : digest) key.append(String.format(Locale.ROOT, "%02x", b));
            return new File(new File(app.getCacheDir(), "creator_avatar_fallback_v1"), key + ".jpg");
        } catch (Exception ignored) { return null; }
    }

    private static void prune(File dir, File keep) {
        File[] files = dir.listFiles((folder, name) -> name.endsWith(".jpg"));
        if (files == null) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        long bytes = 0;
        for (File file : files) bytes += file.length();
        int remaining = files.length;
        for (File file : files) {
            if (remaining <= MAX_FILES && bytes <= MAX_BYTES) break;
            if (file.equals(keep)) continue;
            long length = file.length();
            if (file.delete()) { remaining--; bytes -= length; }
        }
    }
}
