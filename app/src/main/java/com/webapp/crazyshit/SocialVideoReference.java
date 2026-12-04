package com.webapp.crazyshit;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/** A shareable provider page and optional public poster, independent of playback URLs. */
final class SocialVideoReference {
    private static final Pattern MEDIA = Pattern.compile("(?i).*[.](mp4|webm|m4v|m3u8|mpd)$");
    private static final Pattern POSTER = Pattern.compile(
            "https://([a-z0-9-]+[.])*(crazyshit[.]com|efukt[.]com|kaotic[.]com|fapello[.]com"
            + "|bunkr[.](cr|fi|site|ph)|cdn[.]cr|cum[.]st|baddiehub[.]com|xmegadrive[.]com"
            + "|erome[.]com)/.+[.](jpg|jpeg|png|webp|avif)");
    static final String LEGACY_HEADING = "Shared a video";

    final String pageUrl;
    final String source;
    final String title;
    final String thumbnailUrl;

    private SocialVideoReference(String pageUrl, String source, String title, String thumbnailUrl) {
        this.pageUrl = pageUrl;
        this.source = source;
        this.title = title;
        this.thumbnailUrl = thumbnailUrl;
    }

    static SocialVideoReference fromItem(NativeContentItem item) {
        if (item == null || !item.isVideo()) return null;
        String source = sourceFor(page(item.url));
        if (source.isEmpty()) return null;
        String title = item.title.replaceAll("[\\p{Cntrl}]+", " ").trim();
        int length = title.codePointCount(0, title.length());
        if (length > 160) title = title.substring(0, title.offsetByCodePoints(0, 160));
        return new SocialVideoReference(item.url, source, title.isEmpty() ? "Video" : title,
                thumbnail(item.imageUrl, source));
    }

    static SocialVideoReference fromJson(JSONObject value) {
        if (value == null) return null;
        String link = value.optString("page_url");
        String source = sourceFor(page(link));
        String title = value.optString("title").trim();
        if (source.isEmpty() || !source.equals(value.optString("source")) || title.isEmpty()
                || title.codePointCount(0, title.length()) > 160 || title.matches("(?s).*[\\p{Cntrl}].*")) return null;
        return new SocialVideoReference(link, source, title, thumbnail(value.optString("thumbnail_url"), source));
    }

    JSONObject toJson() throws JSONException {
        JSONObject value = new JSONObject().put("page_url", pageUrl).put("source", source).put("title", title);
        if (!thumbnailUrl.isEmpty()) value.put("thumbnail_url", thumbnailUrl);
        return value;
    }

    String providerName() {
        switch (source) {
            case "crazyshit": return "CrazyShit";
            case "efukt": return "eFukt";
            case "kaotic": return "Kaotic";
            case "fapello": return "Fapello";
            case "bunkr": return "Bunkr";
            case "onlyhaven": return "OnlyHaven";
            case "baddiehub": return "BaddieHub";
            case "xmegadrive": return "XMegaDrive";
            case "erome": return "Erome";
            default: return "Video";
        }
    }

    static boolean isLegacyShare(String body) {
        if (body == null || !body.startsWith(LEGACY_HEADING + "\n")) return false;
        String[] lines = body.split("\n", 3);
        return lines.length >= 2 && !sourceFor(page(lines[1])).isEmpty();
    }

    private static URI page(String raw) {
        if (raw == null || raw.length() > 420) return null;
        try {
            URI uri = URI.create(raw);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null
                    || !uri.getHost().equals(uri.getHost().toLowerCase(Locale.ROOT))
                    || uri.getRawUserInfo() != null || uri.getPort() != -1 || uri.getRawQuery() != null
                    || uri.getRawPath() == null || uri.getRawPath().length() <= 1) return null;
            return uri;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    static boolean isShitShowStory(String value) {
        URI uri = page(value);
        return uri != null && uri.getRawFragment() == null && site(uri.getHost(), "crazyshit.com")
                && uri.getRawPath().matches("/shitshow/[A-Za-z0-9_-]+/?");
    }

    private static String sourceFor(URI uri) {
        if (uri == null) return "";
        String host = uri.getHost();
        String path = uri.getRawPath();
        String fragment = uri.getRawFragment();
        if (site(host, "erome.com")) {
            return path.matches("/a/[A-Za-z0-9_-]+") && fragment != null
                    && fragment.matches("[A-Za-z0-9_-]{2,80}") ? "erome" : "";
        }
        if (fragment != null) return "";
        if (isPublishedBunkrHost(host)) {
            return path.matches("/(f|v|d)/.+") ? "bunkr" : "";
        }
        if (MEDIA.matcher(path).matches()) return "";
        if (site(host, "crazyshit.com") && (path.startsWith("/cnt/medias/") && path.length() > 12
                || isShitShowStory(uri.toString()))) return "crazyshit";
        if (site(host, "efukt.com")) return "efukt";
        if (site(host, "kaotic.com") && path.startsWith("/video/") && path.length() > 7) return "kaotic";
        if (subdomain(host, "fapello.com")) return "fapello";
        if (subdomain(host, "cum.st")) return "onlyhaven";
        if (site(host, "baddiehub.com")) return "baddiehub";
        if (subdomain(host, "xmegadrive.com")) return "xmegadrive";
        return "";
    }

    static boolean isPublishedBunkrHost(String host) {
        return host.matches("(www[.])?bunkr[.](fi|cr|site|ph|ru|sk|si|la|su|is|ws)");
    }

    private static boolean site(String host, String domain) {
        return host.equals(domain) || host.equals("www." + domain);
    }

    private static boolean subdomain(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    private static String thumbnail(String raw, String source) {
        URI uri = page(raw);
        if (uri == null || uri.getRawFragment() != null || !POSTER.matcher(raw).matches()) return "";
        String host = uri.getHost();
        if (source.equals("onlyhaven")) return subdomain(host, "cum.st") ? raw : "";
        if (source.equals("bunkr")) return host.matches("([a-z0-9-]+[.])*bunkr[.](cr|fi|site|ph)")
                || subdomain(host, "cdn.cr") ? raw : "";
        return subdomain(host, source + ".com") ? raw : "";
    }
}
