package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.widget.TextView;
import org.json.JSONObject;

import com.bumptech.glide.Glide;

/** Versioned card in the existing DM body contract. Contains no tokens or expiring CDN URL. */
final class ZeroChillVideoCard {
    static final String PREFIX = "ZEROCHILL video · v1\n";
    private static final java.util.concurrent.ExecutorService RESOLVER =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final class Binding {
        final String body;
        Binding(String body) { this.body = body; }
    }
    private ZeroChillVideoCard() { }

    static String encode(NativeContentItem item) {
        if (item == null || !supportedPage(item.url)) return null;
        try {
            String body = PREFIX + new JSONObject().put("page", item.url)
                    .put("title", item.title.length() > 240 ? item.title.substring(0, 240) : item.title);
            return body.length() <= 2000 ? body : null;
        } catch (Exception error) { return null; }
    }

    static NativeContentItem decode(String body) {
        if (body == null || body.length() > 2000 || !body.startsWith(PREFIX)) return null;
        try {
            JSONObject value = new JSONObject(body.substring(PREFIX.length()));
            String page = value.getString("page"), title = value.getString("title");
            if (!supportedPage(page) || title.length() > 240) return null;
            return new NativeContentItem(NativeContentItem.KIND_MEDIA,
                    title.trim().isEmpty() ? "Video" : title, page, "", "", "", "");
        } catch (Exception error) { return null; }
    }

    static boolean supportedPage(String page) {
        if (page == null || page.length() > 1500) return false;
        try {
            Uri uri = Uri.parse(page);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null
                    || uri.getPort() != -1 || uri.getHost() == null
                    || uri.getQuery() != null || uri.getFragment() != null) return false;
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(java.util.Locale.ROOT);
            boolean bunkrPage = BunkrRepository.isBunkrUrl(page)
                    && (path.startsWith("/f/") || path.startsWith("/v/"));
            if (!bunkrPage && path.matches(".*\\.(mp4|webm|m4v|m3u8|mpd)$")) return false;
            String host = uri.getHost();
            return host.equalsIgnoreCase("crazyshit.com") || host.equalsIgnoreCase("www.crazyshit.com")
                    || EfuktRepository.isEfuktUrl(page) || FapelloRepository.isFapelloUrl(page)
                    || BunkrRepository.isBunkrUrl(page) || OnlyHavenRepository.isOnlyHavenUrl(page)
                    || BaddieHubRepository.isBaddieHubUrl(page) || XMegaDriveRepository.isXMegaDriveUrl(page)
                    || WebVideoSourceRepository.isKaoticUrl(page) || WikiFeetRepository.isWikiFeetUrl(page);
        } catch (Exception error) { return false; }
    }

    static String preview(String body) {
        SharedContentReference.Message shared = SharedContentReference.decode(body);
        if (shared != null) return shared.reference.title;
        NativeContentItem card = decode(body);
        if (card != null) return "Video · " + card.title;
        return SocialVideoReference.isLegacyShare(body) ? SocialVideoReference.LEGACY_HEADING : body;
    }

    static final class Rich extends LinearLayout {
        private final Activity activity;
        private final ImageView thumbnail;
        private final ImageView icon;
        private final TextView title;
        private final TextView provider;

        Rich(Activity activity) {
            super(activity);
            this.activity = activity;
            setOrientation(VERTICAL);
            setFocusable(true);
            setBackground(ZeroChillUi.rounded(activity, AppearanceTheme.raised(activity),
                    AppearanceTheme.outline(activity), R.dimen.zc_radius_medium));
            setClipToOutline(true);

            FrameLayout artwork = new FrameLayout(activity);
            artwork.setBackgroundColor(Color.BLACK);
            thumbnail = new ImageView(activity);
            thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
            artwork.addView(thumbnail, new FrameLayout.LayoutParams(-1, -1));
            icon = new ImageView(activity);
            icon.setImageResource(android.R.drawable.ic_media_play);
            icon.setColorFilter(Color.WHITE);
            icon.setBackground(ZeroChillUi.rounded(activity, 0xCC161619, 0x88FFFFFF, R.dimen.zc_radius_large));
            icon.setPadding(dp(7), dp(7), dp(7), dp(7));
            artwork.addView(icon, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
            artwork.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            addView(artwork, new LayoutParams(-1, dp(106)));

            title = BrowseUi.text(activity, "", 14, AppearanceTheme.primaryText(activity));
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setPadding(dp(10), dp(7), dp(10), 0);
            title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(title);
            provider = BrowseUi.text(activity, "", 12, AppearanceTheme.secondaryText(activity));
            provider.setPadding(dp(10), dp(3), dp(10), dp(8));
            provider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(provider);
            ZeroChillMotion.installPressFeedback(this);
        }

        void bind(SocialVideoReference video, int width) {
            bind(video, width, "");
        }

        void bind(SocialVideoReference video, int width, String messageId) {
            bind(video, null, width, messageId);
        }

        void bind(SocialVideoReference video, SharedContentReference reference, int width, String messageId) {
            String poster = video != null ? video.thumbnailUrl : reference != null ? reference.thumbnail : "";
            String name = poster.isEmpty() ? "" : GalleryMediaTransition.messageTransitionName(messageId);
            androidx.core.view.ViewCompat.setTransitionName(thumbnail, name.isEmpty() ? null : name);
            if (video == null && reference == null) {
                Glide.with(thumbnail).clear(thumbnail);
                setVisibility(GONE);
                setOnClickListener(null);
                setOnLongClickListener(null);
                setContentDescription(null);
                return;
            }
            setVisibility(VISIBLE);
            LayoutParams params = (LayoutParams) getLayoutParams();
            params.width = Math.min(width, dp(240));
            setLayoutParams(params);
            if (video != null) {
                icon.setImageResource(android.R.drawable.ic_media_play);
                title.setText(video.title);
                provider.setText(video.providerName() + " · Video");
                setContentDescription("Play " + video.title + " from " + video.providerName());
                setOnClickListener(v -> SocialContentNavigator.openSharedVideo(activity, video, thumbnail, name));
            } else {
                boolean isVideo = reference.kind == SharedContentReference.Kind.VIDEO;
                icon.setImageResource(isVideo ? android.R.drawable.ic_media_play : R.drawable.ic_action_share);
                title.setText(reference.title);
                provider.setText(reference.subtitle());
                setContentDescription("Open " + reference.title + " · " + reference.kind.label);
                setOnClickListener(v -> SocialContentNavigator.openSharedContent(activity, reference, thumbnail, name));
            }
            com.bumptech.glide.RequestManager images = Glide.with(thumbnail);
            if (poster.isEmpty()) {
                images.clear(thumbnail);
                thumbnail.setImageDrawable(null);
            } else {
                images.load(poster).centerCrop().into(thumbnail);
            }
        }

        private int dp(int value) {
            return BrowseUi.dp(activity, value);
        }
    }

    /** Reset the recycled text view for ordinary messages as well as cards. */
    static void bind(Activity activity, TextView view, String body) {
        NativeContentItem card = decode(body);
        Object previous = view.getTag();
        boolean unchanged = card != null && previous instanceof Binding
                && ((Binding) previous).body.equals(body);
        // Inbox refreshes/reactions rebind stable rows while source resolution is pending.
        // Retain an unchanged card's request and disabled state; recycling invalidates the tag.
        if (!unchanged) {
            view.setTag(card == null ? new Object() : new Binding(body));
            view.setEnabled(true);
        }
        view.setText(card == null ? body : "▶  " + card.title + "\n\nVideo · Tap to play in ZEROCHILL");
        view.setOnClickListener(card == null ? null : v -> play(activity, view, card));
        view.setClickable(card != null);
        view.setFocusable(card != null);
    }

    private static void play(Activity activity, TextView view, NativeContentItem card) {
        if (!view.isEnabled()) return;
        final CharSequence boundText = view.getText();
        final Object binding = view.getTag();
        final String owner = ZeroChillSessionStore.currentUserId(activity);
        view.setEnabled(false);
        ZeroChillToast.makeText(activity, "Opening video…", ZeroChillToast.LENGTH_SHORT).show();
        RESOLVER.execute(() -> {
            CrazyShitRepository.StreamInfo stream = null;
            try { stream = PlayableSourceRouter.resolve(activity, card.url); } catch (Exception ignored) { }
            final CrazyShitRepository.StreamInfo resolved = stream;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()
                        || !owner.equals(ZeroChillSessionStore.currentUserId(activity))
                        || view.getTag() != binding || !boundText.equals(view.getText())) return;
                view.setEnabled(true);
                if (resolved == null || resolved.mediaUrl == null || resolved.mediaUrl.isEmpty()) {
                    ZeroChillToast.makeText(activity, "This source's video is unavailable. Try again later.",
                            ZeroChillToast.LENGTH_LONG).show();
                    return;
                }
                Intent intent = new Intent(activity, VideoDetailActivity.class)
                        .putExtra(PlayerActivity.EXTRA_PAGE_URL, card.url)
                        .putExtra(PlayerActivity.EXTRA_TITLE, card.title)
                        .putExtra(PlayerActivity.EXTRA_MEDIA_URL, resolved.mediaUrl)
                        .putExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER, resolved.requestReferer);
                try { intent.putExtra(PlayerActivity.EXTRA_USER_AGENT, WebSettings.getDefaultUserAgent(activity)); }
                catch (Exception ignored) { }
                try { intent.putExtra(PlayerActivity.EXTRA_COOKIES, CookieManager.getInstance().getCookie(resolved.mediaUrl)); }
                catch (Exception ignored) { }
                activity.startActivity(intent);
            });
        });
    }
}
