package com.webapp.crazyshit;

import java.net.URI;
import java.util.Locale;

/** Stable provider identities, or opaque member links whose contents are loaded for the viewer. */
final class SharedContentReference {
    enum Kind {
        VIDEO("video"), PHOTO("photo"), ALBUM("album"), CREATOR("creator gallery"),
        SHOW("show"), PROFILE("profile"), COLLECTION("collection");

        final String label;
        Kind(String label) { this.label = label; }

        String heading() { return "ZeroChill shared " + label; }
    }

    static final String MEMBER_SCHEME = "com.addy37.zerochill";
    private static final String MEMBER_LINK = MEMBER_SCHEME + "://share/";
    private static final String ID = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final int MAX_BODY = 2000;
    final Kind kind;
    final String url, title, thumbnail, creator, source;
    final SocialVideoReference legacyVideo;

    private SharedContentReference(Kind kind, String url, String title, String thumbnail,
                                   String creator, String source, SocialVideoReference legacyVideo) {
        this.kind = kind;
        this.url = url;
        this.title = title;
        this.thumbnail = thumbnail;
        this.creator = creator;
        this.source = source;
        this.legacyVideo = legacyVideo;
    }

    static SharedContentReference shittok(SocialVideoReference video) {
        if (video == null) return null;
        return new SharedContentReference(Kind.VIDEO, video.pageUrl, video.title, video.thumbnailUrl,
                "", video.source, video);
    }

    static SharedContentReference fromItem(NativeContentItem item) {
        if (item == null || WikiFeetRepository.isRetiredItem(item)) return null;
        Kind kind;
        if (item.isCreator()) kind = Kind.CREATOR;
        else if (item.isSeries() && (BunkrRepository.isAlbumUrl(item.url)
                || EromeRepository.isAlbumUrl(item.url))) kind = Kind.ALBUM;
        else if (item.isSeries() || item.isCategory()) kind = Kind.SHOW;
        else if (item.isImage()) kind = Kind.PHOTO;
        else if (item.isVideo()) kind = Kind.VIDEO;
        else return null;
        String page = item.url;
        if (PawchiveRepository.isDirectMedia(page)) {
            return pawchiveAttachment(kind, item);
        }
        String poster = EromeRepository.isAlbumUrl(page) ? EromeRepository.gridArtwork(item) : item.imageUrl;
        if (poster.isEmpty()) poster = item.imageUrl;
        if (OnlyHavenRepository.isShareableMedia(page, kind == Kind.VIDEO))
            poster = OnlyHavenRepository.shareArtwork(item);
        String creator = item.uploader.startsWith("https://") ? item.searchQuery : item.uploader;
        if (creator.isEmpty() && kind == Kind.CREATOR) creator = item.title;
        return provider(kind, page, item.title, poster, creator);
    }

    static SharedContentReference fromHistory(PlaybackHistoryStore.Item item) {
        return fromItem(historyItem(item));
    }

    static NativeContentItem historyItem(PlaybackHistoryStore.Item item) {
        NativeContentItem fallback = new NativeContentItem(NativeContentItem.KIND_MEDIA,
                item.title, item.pageUrl, item.posterUrl, "", "", "");
        return item.content == null ? fallback : item.content.merge(fallback);
    }

    static SharedContentReference fromVideo(SocialVideoReference video) {
        return video == null ? null : provider(Kind.VIDEO, video.pageUrl, video.title, video.thumbnailUrl, "");
    }

    static SharedContentReference member(String user, String collection) {
        return fromMemberLink(MEMBER_LINK + "profile/" + user
                + (collection.isEmpty() ? "" : "/collection/" + collection));
    }

    static SharedContentReference fromMemberLink(String url) {
        if (url == null || !url.matches(MEMBER_LINK.replace(".", "[.]") + "profile/" + ID
                + "(/collection/" + ID + ")?")) return null;
        Kind kind = url.contains("/collection/") ? Kind.COLLECTION : Kind.PROFILE;
        return new SharedContentReference(kind, url, kind == Kind.COLLECTION ? "Shared collection"
                : "ZeroChill profile", "", "", "zerochill", null);
    }

    String memberId() {
        int start = (MEMBER_LINK + "profile/").length();
        return url.substring(start, start + 36);
    }

    String collectionId() { return kind == Kind.COLLECTION ? url.substring(url.length() - 36) : ""; }

    String externalUrl() {
        if (source.equals("pawchive") && (kind == Kind.VIDEO || kind == Kind.PHOTO))
            return url.substring(0, url.indexOf('#'));
        return url;
    }

    NativeContentItem item() {
        String type;
        switch (kind) {
            case PHOTO: type = NativeContentItem.KIND_IMAGE; break;
            case CREATOR: type = NativeContentItem.KIND_CREATOR; break;
            case ALBUM:
            case SHOW: type = NativeContentItem.KIND_SERIES; break;
            default: type = NativeContentItem.KIND_MEDIA; break;
        }
        return new NativeContentItem(type, title, url, thumbnail, "", creator, "");
    }

    String subtitle() {
        String byline = providerName();
        if (!creator.isEmpty() && !creator.equalsIgnoreCase(byline)) byline = creator + " · " + byline;
        return byline;
    }

    private String providerName() {
        switch (source) {
            case "crazyshit": return "CrazyShit";
            case "efukt": return "eFukt";
            case "kaotic": return "Kaotic";
            case "baddiehub": return "BaddieHub";
            case "xmegadrive": return "XMegaDrive";
            case "bunkr": return "Bunkr";
            case "erome": return "Erome";
            case "fapello": return "Fapello";
            case "onlyhaven": return "OnlyHaven";
            case "wikifeetx": return "WikiFeet X";
            case "pawchive": return "Pawchive";
            default: return "ZeroChill";
        }
    }

    String body(String note) {
        StringBuilder text = new StringBuilder(kind.heading()).append('\n').append(url);
        if (kind != Kind.PROFILE && kind != Kind.COLLECTION) {
            text.append("\nTitle: ").append(title);
            if (!creator.isEmpty()) text.append("\nCreator: ").append(creator);
            if (!thumbnail.isEmpty()) text.append("\nPreview: ").append(thumbnail);
        }
        if (!note.isEmpty()) text.append("\n\n").append(note);
        return text.toString();
    }

    int noteLimit() {
        return legacyVideo != null && !SocialVideoReference.isShitShowStory(url)
                ? 1500 : Math.min(1500, MAX_BODY - body("").length() - 2);
    }

    static final class Message {
        final SharedContentReference reference;
        final String note;
        Message(SharedContentReference reference, String note) {
            this.reference = reference;
            this.note = note;
        }
    }

    static Message decode(String body) {
        if (body == null || body.length() > MAX_BODY || !body.startsWith("ZeroChill shared ")) return null;
        String[] parts = body.split("\n\n", 2);
        String[] lines = parts[0].split("\n");
        if (lines.length < 2 || lines.length > 5) return null;
        for (Kind kind : Kind.values()) {
            if (!kind.heading().equals(lines[0])) continue;
            SharedContentReference target;
            if (kind == Kind.PROFILE || kind == Kind.COLLECTION) {
                target = lines.length == 2 ? fromMemberLink(lines[1]) : null;
            } else {
                if (lines.length < 3 || !lines[2].startsWith("Title: ")) return null;
                String creator = "", poster = "";
                int next = 3;
                if (next < lines.length && lines[next].startsWith("Creator: ")) creator = lines[next++].substring(9);
                if (next < lines.length && lines[next].startsWith("Preview: ")) poster = lines[next++].substring(9);
                if (next != lines.length) return null;
                target = provider(kind, lines[1], lines[2].substring(7), poster, creator);
            }
            return target == null || target.kind != kind ? null
                    : new Message(target, parts.length == 2 ? parts[1] : "");
        }
        return null;
    }

    private static SharedContentReference provider(Kind kind, String url, String title, String poster, String creator) {
        URI page = https(url);
        if (page == null) return null;
        String source = source(kind, page);
        if (source.isEmpty()) return null;
        String cleanTitle = label(title, 140);
        SocialVideoReference rich = kind == Kind.VIDEO && SocialVideoReference.isShitShowStory(url)
                ? SocialVideoReference.fromItem(new NativeContentItem(NativeContentItem.KIND_MEDIA,
                        cleanTitle, url, poster, "", creator, "")) : null;
        return new SharedContentReference(kind, url, cleanTitle.isEmpty() ? kind.label : cleanTitle,
                poster(poster, source), label(creator, 80), source, rich);
    }

    private static String source(Kind kind, URI page) {
        String url = page.toString(), host = page.getHost(), path = page.getRawPath();
        String fragment = page.getRawFragment();
        if (site(host, "erome.com")) {
            if (!EromePages.isAlbumPath(path)) return "";
            if (kind == Kind.ALBUM && fragment == null
                    || kind == Kind.PHOTO && fragment != null && fragment.matches("img-[A-Za-z0-9_-]{2,76}")
                    || kind == Kind.VIDEO && fragment != null && !fragment.startsWith("img-")
                        && fragment.matches("[A-Za-z0-9_-]{2,80}")) return "erome";
            return "";
        }
        if (host.equals("pawchive.pw")) {
            if (kind == Kind.CREATOR && fragment == null && PawchiveRepository.isProfile(url)) return "pawchive";
            if ((kind == Kind.PHOTO || kind == Kind.VIDEO) && fragment != null
                    && fragment.matches("media-[A-Za-z0-9_-]{43}")
                    && PawchiveRepository.isPostLink(url.substring(0, url.indexOf('#')))) return "pawchive";
            return "";
        }
        if (fragment != null) return "";
        if (host.matches("(www[.])?bunkr[.](fi|cr|site|ph|ru|sk|si|la|su|is|ws)")) {
            if (kind == Kind.ALBUM && path.matches("/a/[A-Za-z0-9_-]+/?")
                    || kind == Kind.PHOTO && path.matches("/[ifd]/[^/]+/?")
                    || kind == Kind.VIDEO && path.matches("/[fvd]/[^/]+/?")) return "bunkr";
            return "";
        }
        if (kind == Kind.CREATOR) {
            if (FapelloRepository.isModelUrl(url)) return "fapello";
            if (WikiFeetRepository.isXProfileUrl(url)) return "wikifeetx";
            if (OnlyHavenRepository.isShareableProfile(url)) return "onlyhaven";
            return "";
        }
        if ((kind == Kind.VIDEO || kind == Kind.PHOTO)
                && OnlyHavenRepository.isShareableMedia(url, kind == Kind.VIDEO)) return "onlyhaven";
        if (kind == Kind.PHOTO) {
            if (MemeRepository.isShareablePage(url)) return "crazyshit";
            if (FapelloRepository.isPostUrl(url) || FapelloRepository.isPublicPhotoUrl(url)) return "fapello";
            if (WikiFeetRepository.isXPageUrl(url)) return "wikifeetx";
        }
        if (kind == Kind.VIDEO) {
            if (WikiFeetRepository.isXPageUrl(url)) return "wikifeetx";
            if (site(host, "baddiehub.com") && !BaddieHubRepository.isVideoPage(url)) return "";
            if (XMegaDriveRepository.isXMegaDriveUrl(url) && (!path.matches("/videos/[^/]+/?")
                    || XMegaDriveRepository.isPremiumVideoUrl(url))) return "";
            if (FapelloRepository.isFapelloUrl(url) && !FapelloRepository.isPostUrl(url)) return "";
            if (OnlyHavenRepository.isShareableProfile(url)) return "";
        }
        if (kind == Kind.VIDEO || kind == Kind.SHOW) {
            if (path.toLowerCase(Locale.ROOT).matches(".*[.](mp4|m4v|webm|m3u8|mpd|jpe?g|png|gif|webp|avif)$"))
                return "";
            SocialVideoReference video = SocialVideoReference.fromItem(new NativeContentItem(
                    NativeContentItem.KIND_MEDIA, "", url, "", "", "", ""));
            if (video != null) return video.source;
            if (kind == Kind.SHOW && site(host, "crazyshit.com") && path.startsWith("/cnt/"))
                return "crazyshit";
            if (kind == Kind.SHOW && site(host, "kaotic.com") && path.startsWith("/category/"))
                return "kaotic";
        }
        return "";
    }

    private static SharedContentReference pawchiveAttachment(Kind kind, NativeContentItem item) {
        String post = PawchiveRepository.pageUrl(item);
        if (!PawchiveRepository.isPostLink(post)) return null;
        return provider(kind, post + "#" + PawchiveRepository.shareMediaKey(item.url), item.title,
                item.imageUrl, item.searchQuery);
    }

    private static String poster(String raw, String source) {
        URI uri = https(raw);
        if (uri == null || uri.getRawFragment() != null
                || !uri.getRawPath().toLowerCase(Locale.ROOT).matches(".*[.](jpe?g|png|webp|avif)$")) return "";
        String host = uri.getHost();
        switch (source) {
            case "bunkr":
                return host.matches("([a-z0-9-]+[.])*bunkr[.](fi|cr|site|ph)") || subdomain(host, "cdn.cr") ? raw : "";
            case "onlyhaven": return subdomain(host, "cum.st") ? raw : "";
            case "pawchive": return PawchiveRepository.isThumbnail(raw) ? raw : "";
            case "wikifeetx": return WikiFeetRepository.isXMediaUrl(raw) ? raw : "";
            default: return subdomain(host, source + ".com") ? raw : "";
        }
    }

    private static URI https(String raw) {
        if (raw == null || raw.length() > 420) return null;
        try {
            URI uri = URI.create(raw);
            return "https".equals(uri.getScheme()) && uri.getHost() != null
                    && uri.getHost().equals(uri.getHost().toLowerCase(Locale.ROOT))
                    && uri.getRawUserInfo() == null && uri.getPort() == -1 && uri.getRawQuery() == null
                    && uri.getRawPath() != null && uri.getRawPath().length() > 1
                    && uri.normalize().equals(uri) && !uri.getPath().contains("\\") ? uri : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static boolean site(String host, String domain) {
        return host.equals(domain) || host.equals("www." + domain);
    }

    private static boolean subdomain(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    private static String label(String value, int limit) {
        String label = value.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]+", " ").trim();
        return label.substring(0, label.offsetByCodePoints(0, Math.min(limit, label.codePointCount(0, label.length()))));
    }
}
