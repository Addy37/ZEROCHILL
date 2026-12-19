package com.webapp.crazyshit;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

/** Routes collection actions only from exact provider identifiers. */
final class CollectionOrigin {
    enum Provider {
        BUNKR("Bunkr"), EROME("Erome"), FAPELLO("Fapello"), PAWCHIVE("Pawchive"),
        ONLYHAVEN("OnlyHaven"), WIKIFEET_X("WikiFeet X"), WIKIFEET("WikiFeet"),
        BADDIEHUB("BaddieHub"), XMEGADRIVE("XMegaDrive"), CRAZYSHIT("CrazyShit"),
        KAOTIC("Kaotic"), EFUKT("eFukt"), UNKNOWN("");
        final String label;
        Provider(String label) { this.label = label; }
    }

    enum Association { CONFIRMED, STANDALONE, UNRESOLVED, AMBIGUOUS }

    record Link(String url, String title, CreatorGallerySpec gallery) {
        static final Link NONE = new Link("", "");
        Link(String url, String title) { this(url, title, null); }
        boolean present() { return !url.isEmpty(); }
    }

    record Result(Link creator, Link album, String source, boolean ambiguous, boolean standalone) {
        Association association() {
            if (creator.present() || album.present()) return Association.CONFIRMED;
            if (ambiguous) return Association.AMBIGUOUS;
            return standalone ? Association.STANDALONE : Association.UNRESOLVED;
        }

        Result fill(Result other) {
            // Keep explicit saved evidence. An older cache entry is only a fallback.
            return new Result(fillLink(creator, other.creator), fillLink(album, other.album),
                    source.isEmpty() ? other.source : source, ambiguous || other.ambiguous,
                    standalone || other.standalone);
        }

        private static Link fillLink(Link first, Link second) {
            if (!first.present()) return second;
            if (first.title.isEmpty() && first.url.equals(second.url)) return second;
            return first;
        }
    }

    private CollectionOrigin() { }

    static Provider provider(FavoriteStore.Item saved) {
        Provider provider = provider(saved.url);
        return provider == Provider.UNKNOWN && saved.content != null
                ? provider(saved.content.sourcePageUrl) : provider;
    }

    static Provider provider(String url) {
        URI uri = webUri(url);
        if (uri == null) return Provider.UNKNOWN;
        if (BunkrRepository.isBunkrUrl(url) || SocialVideoReference.isPublishedBunkrHost(uri.getHost()))
            return Provider.BUNKR;
        if (EromeRepository.isEromeHttpUrl(url)) return Provider.EROME;
        if (PawchiveRepository.isDirectMedia(url) || PawchiveRepository.isPostLink(url)) return Provider.PAWCHIVE;
        if (WikiFeetRepository.isRetiredPageUrl(url)) return Provider.WIKIFEET;
        if (WikiFeetRepository.isXPageUrl(url) || WikiFeetRepository.isXMediaUrl(url)) return Provider.WIKIFEET_X;
        if (FapelloRepository.isFapelloUrl(url)) return Provider.FAPELLO;
        if (OnlyHavenRepository.isOnlyHavenUrl(url)) return Provider.ONLYHAVEN;
        if (BaddieHubRepository.isBaddieHubUrl(url)) return Provider.BADDIEHUB;
        if (XMegaDriveRepository.isXMegaDriveUrl(url)) return Provider.XMEGADRIVE;
        if (WebVideoSourceRepository.isKaoticUrl(url)) return Provider.KAOTIC;
        if (EfuktRepository.isEfuktUrl(url)) return Provider.EFUKT;
        if (uri.getHost().equalsIgnoreCase("crazyshit.com")
                || uri.getHost().equalsIgnoreCase("www.crazyshit.com")) return Provider.CRAZYSHIT;
        return Provider.UNKNOWN;
    }

    static NativeContentItem content(FavoriteStore.Item saved) {
        return saved.content == null ? OnlyFapVideoMetadata.basic(saved.title, saved.url, "") : saved.content;
    }

    static Result saved(FavoriteStore.Item saved) {
        return inspect(content(saved));
    }

    static Result inspect(NativeContentItem media) {
        if (WikiFeetRepository.isRetiredItem(media) || provider(media.url) == Provider.WIKIFEET)
            return new Result(Link.NONE, Link.NONE, "", false, false);
        Link album = album(media);
        String source = sourcePage(media.url, media.isSeries());
        if (source.isEmpty() && album.present() && EromeRepository.isAlbumUrl(album.url))
            source = EromePages.originalContentPage(media.url, media.isImage());
        if (source.isEmpty()) source = sourcePage(media.sourcePageUrl, true);

        String profile = profile(ShitTokCreatorMetadata.knownProfileUrl(media));
        Map<String, String> candidates = new LinkedHashMap<>();
        addProfile(candidates, profile);
        addProfile(candidates, media.uploader);
        if (PawchiveRepository.isPostLink(media.url))
            addProfile(candidates, media.url.substring(0, media.url.indexOf("/post/")));
        if (PawchiveRepository.isPostLink(media.sourcePageUrl))
            addProfile(candidates, media.sourcePageUrl.substring(0, media.sourcePageUrl.indexOf("/post/")));
        addProfile(candidates, OnlyHavenRepository.creatorProfileForPost(media.url));
        addProfile(candidates, OnlyHavenRepository.creatorProfileForPost(media.sourcePageUrl));
        if (candidates.isEmpty()) {
            String post = FapelloRepository.originPost(media);
            addProfile(candidates, FapelloRepository.creatorProfileFromPost(post));
            if (candidates.isEmpty()) {
                addProfile(candidates, FapelloRepository.creatorProfileFromAsset(media.url, post));
                if (!post.isEmpty()) {
                    addProfile(candidates, FapelloRepository.creatorProfileFromAsset(media.sourceMediaUrl, post));
                    addProfile(candidates, FapelloRepository.creatorProfileFromAsset(media.imageUrl, post));
                }
            }
        }
        if (candidates.isEmpty()) {
            for (String linked : media.creatorProfileUrls) addProfile(candidates, linked);
        }
        boolean ambiguous = candidates.size() > 1;
        Link creator = Link.NONE;
        if (candidates.size() == 1) {
            String url = candidates.values().iterator().next();
            NativeContentItem named = OnlyFapVideoMetadata.creator(media);
            String name = named == null ? ShitTokCreatorMetadata.creatorName(media) : named.title;
            if (name.isEmpty() && (PawchiveRepository.isProfile(media.uploader)
                    || WikiFeetRepository.isXProfileUrl(url))) {
                name = media.searchQuery.isEmpty() ? media.title.replaceFirst("\\s+#\\d+$", "") : media.searchQuery;
            }
            creator = new Link(url, cleanTitle(name));
        }
        boolean standalone = media.isVideo() && !source.isEmpty() && !album.present()
                && (provider(source) == Provider.EFUKT || provider(source) == Provider.KAOTIC
                || provider(source) == Provider.CRAZYSHIT);
        return new Result(creator, album, source, ambiguous, standalone);
    }

    private static Link album(NativeContentItem media) {
        Provider provider = provider(media.url);
        String url = "";
        if (provider == Provider.EROME) {
            url = LibraryPlayback.albumOf(media);
            if (url.isEmpty()) url = EromePages.albumOfAsset(media.url);
        } else if (provider == Provider.BUNKR) {
            url = AlbumBookmarks.canonical(media.isSeries() ? media.url : media.sourcePageUrl);
            if (EromeRepository.isAlbumUrl(url)) url = "";
        }
        if (url.isEmpty()) return Link.NONE;
        boolean titleIsAlbum = media.isSeries() || provider == Provider.EROME
                && url.equals(EromeRepository.canonicalAlbum(media.sourcePageUrl))
                && EromeRepository.isMediaUrl(media.sourceMediaUrl)
                && !media.title.equals("Video") && !media.title.equals("Picture");
        return new Link(url, titleIsAlbum ? cleanTitle(media.title) : "");
    }

    static String sourcePage(String url, boolean albumAllowed) {
        URI uri = webUri(url);
        if (uri == null || uri.getRawPath().isEmpty()) return "";
        String path = uri.getRawPath();
        return switch (provider(url)) {
            case BUNKR -> BunkrMaintenance.isFilePage(url) || albumAllowed && !AlbumBookmarks.canonical(url).isEmpty()
                    ? url : "";
            case EROME -> EromeRepository.isAlbumUrl(url) && (albumAllowed || uri.getRawFragment() != null)
                    ? url : "";
            case PAWCHIVE -> PawchiveRepository.isPostLink(url) ? url : "";
            case FAPELLO -> FapelloRepository.isPostUrl(url) ? url : "";
            case ONLYHAVEN -> OnlyHavenRepository.creatorProfileForPost(url).isEmpty() ? "" : url;
            case WIKIFEET_X -> WikiFeetRepository.isXPageUrl(url) && !WikiFeetRepository.isXProfileUrl(url)
                    ? url : "";
            case XMEGADRIVE -> XMegaDriveRepository.isPlayablePage(url) ? url : "";
            case BADDIEHUB, CRAZYSHIT, KAOTIC, EFUKT -> SocialVideoReference.fromItem(
                    OnlyFapVideoMetadata.basic("", url, "")) == null ? "" : url;
            default -> "";
        };
    }

    private static void addProfile(Map<String, String> output, String candidate) {
        String exact = profile(candidate);
        if (!exact.isEmpty()) output.putIfAbsent(OnlyFapCreatorResults.profileKey(exact), exact);
    }

    static String profile(String value) {
        URI uri = webUri(value);
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme())
                || uri.getRawQuery() != null || uri.getRawFragment() != null) return "";
        if (PawchiveRepository.isProfile(value)
                || FapelloRepository.isModelUrl(value) && uri.getRawPath().matches("/[A-Za-z0-9_-]+/?")
                || WikiFeetRepository.isXProfileUrl(value)
                || OnlyHavenMedia.isSiteHost(uri.getHost(), OnlyHavenMedia.currentConfig())
                && uri.getRawPath().matches("/creators/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+/?")) return value;
        return "";
    }

    static String cleanTitle(String title) {
        String clean = title.replaceAll("[\\p{Cntrl}]+", " ").trim();
        return clean.length() > 160 ? clean.substring(0, 160).trim() : clean;
    }

    static URI webUri(String url) {
        if (url == null || url.isEmpty() || url.length() > 4096) return null;
        try {
            URI uri = URI.create(url);
            return uri.getHost() != null && uri.getRawUserInfo() == null && uri.getPort() == -1
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    ? uri : null;
        } catch (IllegalArgumentException ignored) { return null; }
    }

}
