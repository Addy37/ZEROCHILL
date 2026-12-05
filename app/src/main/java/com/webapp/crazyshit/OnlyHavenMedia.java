package com.webapp.crazyshit;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Identities for OnlyHaven's post storage and separately hosted site assets. */
final class OnlyHavenMedia {
    private static final Pattern STORAGE_VARIANT = Pattern.compile(
            "([a-zA-Z0-9_-]+)/[^/]+\\.(?:jpg|jpeg|png|webp|gif|avif|mp4|webm|m4v|m3u8|mpd)",
            Pattern.CASE_INSENSITIVE);

    private OnlyHavenMedia() { }

    static boolean isGalleryItem(NativeContentItem item) {
        return (item.isImage() || item.isVideo())
                && (OnlyHavenRepository.isOnlyHavenUrl(item.uploader)
                    || item.description.toLowerCase(Locale.ROOT).endsWith(" · onlyhaven"));
    }

    static String identity(String url, SourceConfig.OnlyHaven config) {
        URI uri = uri(url);
        String path = uri.getRawPath();
        if (path != null) {
            String prefix = uri(config.mediaBaseUrl).getRawPath();
            if (prefix != null && matchesOrigin(uri, config.mediaBaseUrl) && path.startsWith(prefix)) {
                Matcher media = STORAGE_VARIANT.matcher(path.substring(prefix.length()));
                if (media.matches()) return "storage:" + media.group(1);
            }
            if (isSiteHost(uri.getHost(), config) && path.startsWith("/data/")) {
                return "data:" + path.substring(6);
            }
        }
        return "url:" + CreatorUpdateIdentity.canonical(url);
    }

    static String videoArtwork(String url, SourceConfig.OnlyHaven config) {
        String identity = identity(url, config);
        return identity.startsWith("storage:")
                ? config.imageBaseUrl + "thumbnail/" + identity.substring("storage:".length()) + "/preview.webp"
                : "";
    }

    static boolean isSiteAsset(String url, SourceConfig.OnlyHaven config, OnlyHavenRepository.Creator creator) {
        if (creator != null && (sameResource(url, creator.imageUrl)
                || sameResource(url, creator.headerImageUrl))) return true;
        URI asset = uri(url);
        String path = asset.getRawPath();
        if (path == null) return false;
        if (matchesOrigin(asset, config.imageBaseUrl)
                && (path.startsWith("/creator/") || path.startsWith("/thumbnail/"))) return true;
        return isSiteHost(asset.getHost(), config)
                && (path.startsWith("/assets/") || path.startsWith("/_app/")
                    || path.startsWith("/_next/static/") || path.startsWith("/static/")
                    || path.equals("/favicon.ico") || path.equals("/logo.svg")
                    || path.equals("/logo.png") || path.equals("/logo.webp"));
    }

    static boolean sameResource(String first, String second) {
        URI a = uri(first);
        URI b = uri(second);
        return a.getHost() != null && a.getHost().equalsIgnoreCase(b.getHost())
                && a.getPort() == b.getPort() && a.getRawPath() != null
                && a.getRawPath().equals(b.getRawPath());
    }

    static boolean isSiteHost(String host, SourceConfig.OnlyHaven config) {
        if (host == null) return false;
        String base = uri(config.baseUrl).getHost();
        if (host.equalsIgnoreCase(base) || ("www." + base).equalsIgnoreCase(host)) return true;
        for (String fallback : config.fallbackDomains) {
            if (host.equalsIgnoreCase(uri(fallback).getHost())) return true;
        }
        return host.equalsIgnoreCase("cum.st") || host.equalsIgnoreCase("www.cum.st");
    }

    private static boolean matchesOrigin(URI value, String base) {
        URI origin = uri(base);
        if (value.getHost() == null || value.getPort() != origin.getPort()) return false;
        return value.getHost().equalsIgnoreCase(origin.getHost());
    }

    private static URI uri(String url) {
        try {
            return URI.create(url == null ? "" : url.trim());
        } catch (IllegalArgumentException ignored) {
            return URI.create("");
        }
    }
}
