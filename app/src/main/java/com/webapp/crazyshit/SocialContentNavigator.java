package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebSettings;

import java.util.Locale;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Opens a social conversation over its native content while retaining the caller's task stack. */
final class SocialContentNavigator {
    private static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    interface Resolver { CrazyShitRepository.StreamInfo resolve(Activity host, String url, NativeContentItem cached) throws Exception; }
    interface Session { String current(Activity host); }
    static Resolver resolver = (host, url, cached) -> cached == null ? PlayableSourceRouter.resolve(host, url) : PlayableSourceRouter.resolve(host, cached);
    static Session session = ZeroChillSessionStore::currentUserId;
    static java.util.concurrent.Executor executor = IO;
    private static final WeakHashMap<Activity, String> PENDING = new WeakHashMap<>();

    private SocialContentNavigator() {}

    static void open(Activity activity, UpdateInboxStore.Entry entry, boolean reply) {
        if (activity == null || entry == null || activity.isFinishing() || activity.isDestroyed()) return;
        String accountId = session.current(activity);
        if (!UpdateInboxStore.CATEGORY_SOCIAL.equals(entry.category)
                || accountId.isEmpty() || !accountId.equals(entry.accountId)) return;
        if (ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW.equals(entry.socialType)) {
            if (!clean(entry.actorId).isEmpty()) {
                activity.startActivity(new Intent(activity, ZeroChillPublicProfileActivity.class)
                        .putExtra(ZeroChillPublicProfileActivity.EXTRA_USER_ID, entry.actorId));
            }
            return;
        }
        String pageUrl = clean(entry.pageUrl);
        if (pageUrl.isEmpty()) return;
        NativeContentItem cached = SocialContentContextStore.find(activity, pageUrl);
        String title = clean(entry.videoTitle);
        String commentId = clean(entry.commentId);
        if (activity instanceof VideoDetailActivity
                && ((VideoDetailActivity) activity)
                .openSocialCommentsIfCurrent(pageUrl, commentId, reply)) {
            return;
        }
        if (!supportsNativeVideo(pageUrl)) {
            showFallback(activity, accountId, pageUrl, title, commentId, reply);
            return;
        }
        String request = pageUrl + "|" + commentId + "|" + reply;
        synchronized (PENDING) {
            if (request.equals(PENDING.get(activity))) return;
            PENDING.put(activity, request);
        }
        executor.execute(() -> {
            CrazyShitRepository.StreamInfo stream = null;
            try {
                // Fapello's existing browser fallback needs the foreground Activity context.
                stream = resolver.resolve(activity, pageUrl, cached);
            } catch (Exception ignored) {
                // Keep the older notification's comment-sheet path if the native source is unavailable.
            }
            CrazyShitRepository.StreamInfo resolved = stream;
            MAIN.post(() -> {
                synchronized (PENDING) {
                    if (!request.equals(PENDING.get(activity))) return;
                    PENDING.remove(activity);
                }
                if (activity.isFinishing() || activity.isDestroyed() || !SocialActivityCoordinator.canNavigate(activity)
                        || !accountId.equals(session.current(activity))) return;
                if (resolved == null || clean(resolved.mediaUrl).isEmpty()
                        || isImageMedia(resolved.mediaUrl)) {
                    showFallback(activity, accountId, pageUrl, title, commentId, reply);
                    return;
                }
                NativeContentItem artwork = cached == null ? entry.firstItem() : cached;
                // Comments are indexed by the original page URL, including when a provider redirects.
                Intent intent = playerIntent(activity, resolved, pageUrl, title, source(pageUrl),
                        artwork == null ? "" : artwork.imageUrl)
                        .putExtra(VideoDetailActivity.EXTRA_SOCIAL_ENTRY, true)
                        .putExtra(VideoDetailActivity.EXTRA_SOCIAL_FOCUS_COMMENT_ID, commentId)
                        .putExtra(VideoDetailActivity.EXTRA_SOCIAL_AUTO_REPLY, reply);
                if (activity instanceof VideoDetailActivity) ((VideoDetailActivity) activity).prepareForSocialNavigation();
                activity.startActivity(intent);
            });
        });
    }

    static void openSharedVideo(Activity activity, SocialVideoReference video) {
        openSharedVideo(activity, video, null, "");
    }

    static void openSharedVideo(Activity activity, SocialVideoReference video,
                                android.widget.ImageView thumbnail, String transitionName) {
        if (activity == null || video == null || activity.isFinishing() || activity.isDestroyed()) return;
        String account = session.current(activity);
        if (account.isEmpty()) return;
        String request = "share:" + video.pageUrl;
        synchronized (PENDING) {
            if (request.equals(PENDING.get(activity))) return;
            PENDING.put(activity, request);
        }
        ZeroChillToast.makeText(activity, "Opening video…", ZeroChillToast.LENGTH_SHORT).show();
        executor.execute(() -> {
            CrazyShitRepository.StreamInfo stream = null;
            try {
                // Resolve against the recipient's current source configuration, never the sender's media URL.
                stream = resolver.resolve(activity, video.pageUrl, null);
            } catch (Exception ignored) {
                // An expired reference must leave the conversation or profile visible.
            }
            CrazyShitRepository.StreamInfo resolved = stream;
            MAIN.post(() -> {
                synchronized (PENDING) {
                    if (!request.equals(PENDING.get(activity))) return;
                    PENDING.remove(activity);
                }
                if (activity.isFinishing() || activity.isDestroyed()
                        || !activity.hasWindowFocus() || !account.equals(session.current(activity))) return;
                if (resolved == null || clean(resolved.mediaUrl).isEmpty() || isImageMedia(resolved.mediaUrl)) {
                    ZeroChillToast.makeText(activity, "This video is no longer available from its source.",
                            ZeroChillToast.LENGTH_LONG).show();
                    return;
                }
                Intent intent = sharedGalleryIntent(activity, account, video, resolved);
                NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_MEDIA,
                        video.title, video.pageUrl, video.thumbnailUrl, "", "", "");
                // A conversation may recycle the tapped row while resolution is pending.
                if (thumbnail != null && transitionName != null && !transitionName.isEmpty()
                        && transitionName.equals(androidx.core.view.ViewCompat.getTransitionName(thumbnail))
                        && thumbnail.getDrawable() != null) {
                    GalleryMediaTransition.startNamed(activity, intent, thumbnail, item, transitionName);
                } else activity.startActivity(intent);
            });
        });
    }

    /** Reuse the private, in-memory profile viewer lane for a single shared clip.
     * The recipient's resolved stream is retained only in that session. */
    static Intent sharedGalleryIntent(Activity activity, String account, SocialVideoReference video,
                                      CrazyShitRepository.StreamInfo resolved) {
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_MEDIA,
                video.title, video.pageUrl, video.thumbnailUrl, "", "", "");
        String gallery = BunkrGallerySessionStore.create(video.title, "");
        BunkrGallerySessionStore.replace(gallery, java.util.Collections.singletonList(item), 1, true);
        BunkrGallerySessionStore.setResolvedVideo(gallery, item.url, resolved.mediaUrl,
                resolved.requestReferer);
        return new Intent(activity, BunkrGalleryActivity.class)
                .putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, gallery)
                .putExtra(BunkrGalleryActivity.EXTRA_TITLE, video.title)
                .putExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL, item.url)
                .putExtra(PlayerActivity.EXTRA_START_POSITION, 0L)
                .putExtra(BunkrGalleryActivity.EXTRA_SHARED_MESSAGE_VIDEO, true)
                .putExtra(ProfileMediaViewer.ACCOUNT, account);
    }

    private static Intent playerIntent(Activity activity, CrazyShitRepository.StreamInfo stream,
                                       String pageUrl, String title, String source, String poster) {
        Intent intent = new Intent(activity, VideoDetailActivity.class)
                .putExtra(PlayerActivity.EXTRA_MEDIA_URL, stream.mediaUrl)
                .putExtra(PlayerActivity.EXTRA_PAGE_URL, pageUrl)
                .putExtra(PlayerActivity.EXTRA_TITLE, title.isEmpty() ? clean(stream.title) : title)
                .putExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER, stream.requestReferer)
                .putExtra(VideoDetailActivity.EXTRA_SOURCE, source);
        if (!poster.isEmpty()) intent.putExtra(VideoDetailActivity.EXTRA_POSTER_URL, poster);
        try {
            intent.putExtra(PlayerActivity.EXTRA_USER_AGENT, WebSettings.getDefaultUserAgent(activity));
        } catch (Exception ignored) { }
        try {
            String cookies = CookieManager.getInstance().getCookie(stream.mediaUrl);
            if ((cookies == null || cookies.isEmpty()) && stream.pageUrl != null) {
                cookies = CookieManager.getInstance().getCookie(stream.pageUrl);
            }
            if (cookies != null) intent.putExtra(PlayerActivity.EXTRA_COOKIES, cookies);
        } catch (Exception ignored) { }
        return intent;
    }

    private static void showFallback(Activity activity, String accountId, String pageUrl,
                                     String title, String commentId, boolean reply) {
        if (activity.isFinishing() || activity.isDestroyed() || !SocialActivityCoordinator.canNavigate(activity)
                || !accountId.equals(session.current(activity))) return;
        if (!InlineCommentsDialog.isOpenFor(activity, pageUrl))
            new InlineCommentsDialog(activity, pageUrl, title, "", commentId, reply, null).show();
    }

    /** Only route recognized page hosts through the native resolver; unknown/local URLs use comments. */
    static boolean supportsNativeVideo(String url) {
        String host;
        try {
            Uri parsed = Uri.parse(url);
            String scheme = parsed.getScheme();
            if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) return false;
            host = parsed.getHost();
        } catch (Exception ignored) { return false; }
        if (host == null) return false;
        host = host.toLowerCase(Locale.US);
        String baseHost = Uri.parse(CrazyShitRepository.BASE).getHost();
        if (host.equals(baseHost) || host.equals("www." + baseHost)) return true;
        return EfuktRepository.isEfuktUrl(url)
                || WebVideoSourceRepository.isKaoticUrl(url)
                || FapelloRepository.isPostUrl(url)
                || BunkrRepository.isBunkrUrl(url) && !BunkrRepository.isAlbumUrl(url)
                || OnlyHavenRepository.isOnlyHavenUrl(url);
    }

    static boolean isImageMedia(String mediaUrl) {
        String path;
        try { path = Uri.parse(mediaUrl).getPath(); }
        catch (Exception ignored) { return false; }
        return path != null && path.toLowerCase(Locale.US)
                .matches(".*\\.(jpg|jpeg|png|gif|webp|avif|heic|bmp)$");
    }

    private static String source(String url) {
        if (EfuktRepository.isEfuktUrl(url)) return NativeFeedBrowserActivity.SOURCE_EFUKT;
        if (BunkrRepository.isBunkrUrl(url)) return NativeFeedBrowserActivity.SOURCE_BUNKR;
        if (WebVideoSourceRepository.isKaoticUrl(url)) return "kaotic";
        if (FapelloRepository.isFapelloUrl(url)) return "fapello";
        if (OnlyHavenRepository.isOnlyHavenUrl(url)) return "onlyhaven";
        return "crazyshit";
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
