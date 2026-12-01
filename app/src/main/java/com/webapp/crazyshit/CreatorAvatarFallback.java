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

    /**
     * Worker-thread lookup. Exact session keys tie accepted gallery items to this group,
     * including explicitly merged profiles. Prepared-file lookups never fetch or generate media.
     * A poster URL is only offered for a separate Glide cache-only probe.
     */
    static List<Object> favoriteGalleryArtwork(Context context, Set<String> sessionKeys) {
        Set<File> files = new LinkedHashSet<>();
        Map<String, GlideUrl> posters = new LinkedHashMap<>();
        for (String key : sessionKeys) {
            org.json.JSONObject task = GalleryIndexWorker.record(context, key);
            String smartSession = task == null ? "" : task.optString("session");
            String recentSession = BunkrGallerySessionStore.recentCreatorId(context, key);
            for (String id : new LinkedHashSet<>(Arrays.asList(smartSession, recentSession))) {
                if (id == null || id.isEmpty()) continue;
                BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.restore(context, id);
                if (snapshot == null || !key.equals(snapshot.creatorQuery)) continue;
                for (NativeContentItem media : snapshot.items) {
                    if (Thread.currentThread().isInterrupted()) return Collections.emptyList();
                    if (WikiFeetRepository.isRetiredItem(media)) continue;
                    File file = PreparedGalleryThumbnails.cached(context, media);
                    if (file != null) {
                        files.add(file);
                        if (files.size() >= MAX_ART) return new ArrayList<>(files);
                    }
                    if (posters.size() < MAX_ART && eligibleThumbnail(media)) {
                        posters.computeIfAbsent(media.imageUrl, url ->
                                BunkrGalleryAdapter.withHeaders(url, BunkrGalleryAdapter.imageReferer(media)));
                    }
                }
            }
        }
        List<Object> results = new ArrayList<>(files);
        results.addAll(posters.values());
        return results;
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
