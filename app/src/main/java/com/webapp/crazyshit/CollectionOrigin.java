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
        SHITSHOW("Shit Show"), KAOTIC("Kaotic"), EFUKT("eFukt"), UNKNOWN("");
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
        if (saved.content == null) return provider;
        if ((provider == Provider.UNKNOWN || provider == Provider.CRAZYSHIT)
                && ("Shit Show".equalsIgnoreCase(saved.content.uploader)
                || SocialVideoReference.isShitShowStory(saved.content.sourcePageUrl))) return Provider.SHITSHOW;
        if (provider == Provider.UNKNOWN) provider = provider(saved.content.sourcePageUrl);
        return provider == Provider.UNKNOWN ? provider(saved.content.sourceMediaUrl) : provider;
    }

    static Provider provider(String url) {
        URI uri = webUri(url);
        if (uri == null) return Provider.UNKNOWN;
        if (BunkrRepository.isBunkrUrl(url) || SocialVideoReference.isPublishedBunkrHost(uri.getHost()))
            return Provider.BUNKR;
        if (EromeRepository.isEromeHttpUrl(url)) return Provider.EROME;
        if (PawchiveRepository.isDirectMedia(url) || PawchiveRepository.isPostLink(url)
                || PawchiveRepository.isProfile(url)) return Provider.PAWCHIVE;
        if (WikiFeetRepository.isRetiredPageUrl(url)) return Provider.WIKIFEET;
        if (WikiFeetRepository.isXPageUrl(url) || WikiFeetRepository.isXMediaUrl(url)) return Provider.WIKIFEET_X;
        if (FapelloRepository.isFapelloUrl(url)) return Provider.FAPELLO;
        if (OnlyHavenRepository.isOnlyHavenUrl(url)) return Provider.ONLYHAVEN;
        if (BaddieHubRepository.isBaddieHubUrl(url)) return Provider.BADDIEHUB;
        if (XMegaDriveRepository.isXMegaDriveUrl(url)) return Provider.XMEGADRIVE;
        if (WebVideoSourceRepository.isKaoticUrl(url)) return Provider.KAOTIC;
        if (EfuktRepository.isEfuktUrl(url)) return Provider.EFUKT;
        if (SocialVideoReference.isShitShowStory(url)) return Provider.SHITSHOW;
        if (uri.getHost().equalsIgnoreCase("crazyshit.com")
                || uri.getHost().equalsIgnoreCase("www.crazyshit.com")) return Provider.CRAZYSHIT;
        return Provider.UNKNOWN;
    }

    /** Exact aliases only. A filename, caption, or bare post number is not a global identity. */
    static String mediaKey(String url) {
        URI uri = webUri(url);
        if (uri == null || uri.getRawPath().isEmpty()) return "";
        String path = uri.getRawPath();
        if (path.startsWith("/media/") || path.startsWith("/data/")) {
            String key = OnlyHavenMedia.identity(url, OnlyHavenMedia.currentConfig());
            if (key.startsWith("storage:") || key.startsWith("data:")) return "onlyhaven:" + key;
        }
        if (path.length() > 3 && path.charAt(2) == '/') {
            String file = BunkrRepository.videoViewIdentity(url, path);
            if (file != null && !file.isEmpty()) return file;
        }
        if (FapelloRepository.isFapelloUrl(url)) return FapelloRepository.collectionKey(url, path);
        if (EromeRepository.isEromeHttpUrl(url)) {
            String fragment = uri.getRawFragment();
            if (fragment != null && fragment.matches("[A-Za-z0-9_-]{2,80}") && EromeRepository.isAlbumUrl(url))
                return EromeRepository.canonicalAlbum(url) + "#" + fragment;
            String page = EromePages.originalContentPage(url, !EromeRepository.isDirectVideo(url));
            if (!page.isEmpty()) return page;
        }
        return url;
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
        addProfile(candidates, media.sourcePageUrl);
        if (PawchiveRepository.isPostLink(media.url))
            addProfile(candidates, media.url.substring(0, media.url.indexOf("/post/")));
        if (PawchiveRepository.isPostLink(media.sourcePageUrl))
            addProfile(candidates, media.sourcePageUrl.substring(0, media.sourcePageUrl.indexOf("/post/")));
        addProfile(candidates, OnlyHavenRepository.creatorProfileForPost(media.url));
        addProfile(candidates, OnlyHavenRepository.creatorProfileForPost(media.sourcePageUrl));
        String post = FapelloRepository.originPost(media);
        addProfile(candidates, FapelloRepository.creatorProfileFromPost(post));
        if (candidates.isEmpty()) {
            addProfile(candidates, FapelloRepository.creatorProfileFromAsset(media.url, post));
            if (!media.sourceMediaUrl.isEmpty() && (!post.isEmpty() || FapelloRepository.isFapelloUrl(media.url)
                    || provider(media.url) == Provider.UNKNOWN)) {
                addProfile(candidates, FapelloRepository.creatorProfileFromAsset(media.sourceMediaUrl, post));
            }
            if (!post.isEmpty()) addProfile(candidates, FapelloRepository.creatorProfileFromAsset(media.imageUrl, post));
        }
        if (candidates.isEmpty()) {
            for (String linked : media.creatorProfileUrls) addProfile(candidates, linked);
        }
        boolean ambiguous = candidates.size() > 1;
        Link creator = Link.NONE;
        if (candidates.size() == 1) {
            String url = candidates.values().iterator().next();
            creator = new Link(url, creatorName(media, url));
        }
        boolean standalone = media.isVideo() && !album.present() && switch (provider(source)) {
            case EFUKT, KAOTIC, CRAZYSHIT, SHITSHOW -> true;
            default -> false;
        };
        return new Result(creator, album, source, ambiguous, standalone);
    }

    private static Link album(NativeContentItem media) {
        Provider provider = provider(media.url);
        if (provider == Provider.UNKNOWN) provider = provider(media.sourcePageUrl);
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
            case SHITSHOW -> SocialVideoReference.isShitShowStory(url) ? url : "";
            case BADDIEHUB, CRAZYSHIT, KAOTIC, EFUKT -> SocialVideoReference.fromItem(
                    OnlyFapVideoMetadata.basic("", url, "")) == null ? "" : url;
            default -> "";
        };
    }

    private static void addProfile(Map<String, String> output, String candidate) {
        String exact = profile(candidate);
        if (!exact.isEmpty()) output.putIfAbsent(OnlyFapCreatorResults.profileKey(exact), exact);
    }

    private static String creatorName(NativeContentItem media, String profile) {
        String name = "";
        if (OnlyHavenRepository.isOnlyHavenUrl(profile) || PawchiveRepository.isProfile(profile)) {
            // Captions on these providers are post titles. Only the creator field names the owner.
            if (profile.equals(media.uploader)) name = media.searchQuery;
        } else if (WikiFeetRepository.isXProfileUrl(profile)) {
            if (media.title.matches(".+\\s+#[0-9]+$")) name = media.title.replaceFirst("\\s+#[0-9]+$", "");
        } else if (FapelloRepository.isModelUrl(profile)) {
            name = ShitTokCreatorMetadata.creatorName(media);
        }
        return cleanCreatorName(name);
    }

    private static String cleanCreatorName(String value) {
        if (value.isEmpty()) return "";
        String name = cleanTitle(value);
        if (name.matches("(?i)(?:(?:saved|liked|onlyfap|onlyhaven|fapello|bunkr) )?"
                + "(?:video|media|image|photo)(?: #?[0-9]+)?|onlyfap|onlyhaven|fapello|bunkr")
                || name.contains("://") || LibraryBrowseGroups.isRawIdentifier(name)) return "";
        return name;
    }

    /** Keep the stored name empty for catalog enrichment, then fall back to the exact profile handle. */
    static String creatorLabel(Link creator) {
        String name = cleanCreatorName(creator.title());
        if (!name.isEmpty()) return name;
        if (profile(creator.url()).isEmpty()) return "";
        String path = URI.create(creator.url()).getPath().replaceFirst("/+$", "");
        return cleanTitle(path.substring(path.lastIndexOf('/') + 1));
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
