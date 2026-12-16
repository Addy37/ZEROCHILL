package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;

import java.net.URI;
import java.util.regex.Pattern;

/** Pasted links stay local. Only an explicit tap can enter an existing native destination. */
final class SpotlightLinks {
    private static final Pattern LINK = Pattern.compile(
            "(?i)(?:^|\\s)(?:[a-z][a-z0-9+.-]{0,63}:\\S|www\\.|//|"
            + "(?:(?:[a-z0-9-]+\\.){1,10}[a-z]{2,63}|(?:\\d{1,3}\\.){3}\\d{1,3})(?:[/:?#]|\\s|$))");
    private static final String SLUG = "[a-zA-Z0-9_-]+";

    private SpotlightLinks() {}

    // Broader than supports() so unsupported links, signed queries and pasted share text
    // never get forwarded to search providers as free text.
    static boolean looksLikeLink(String input) {
        return input != null && (input.contains("://") || LINK.matcher(input).find());
    }

    static boolean supports(String input) {
        return reference(input) != null;
    }

    static void open(Activity activity, String input) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        SharedContentReference target = reference(input);
        if (target == null) return;
        Intent destination = SocialContentNavigator.sharedDestination(activity, target);
        if (destination != null) activity.startActivity(destination);
        else if (target.kind == SharedContentReference.Kind.VIDEO) {
            LibraryPlayback.open(activity, target.item(), -1L);
        }
    }

    private static SharedContentReference reference(String input) {
        String link = input == null ? "" : input.trim();
        if (!link.startsWith("https://") || link.length() > 420) return null;
        URI page;
        try {
            page = URI.create(link);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        String host = page.getHost();
        if (host == null || !host.equals(page.getRawAuthority()) || page.getRawQuery() != null
                || page.getRawFragment() != null) return null;
        String path = page.getRawPath();
        if (path == null || !path.matches("/[a-zA-Z0-9_./-]+") || path.contains("..")) return null;

        String kind = kind(host, path, link);
        if (kind == null) return null;
        String withoutSlash = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        String title = withoutSlash.substring(withoutSlash.lastIndexOf('/') + 1);
        if (NativeContentItem.KIND_MEDIA.equals(kind)) {
            title = title.replaceFirst("\\.html$", "").replace('_', ' ').replace('-', ' ');
        }
        return SharedContentReference.fromItem(new NativeContentItem(kind, title, link, "", "", "", ""));
    }

    // Sharing enforces the provider policy. Narrow it to pages whose native destination
    // and media type are known without fetching the page.
    private static String kind(String host, String path, String link) {
        String site = host.startsWith("www.") ? host.substring(4) : host;
        switch (site) {
            case "erome.com":
                return EromePages.isAlbumPath(path) ? NativeContentItem.KIND_SERIES : null;
            case "fapello.com":
            case "wikifeetx.com":
                return path.matches("/" + SLUG + "/?") ? NativeContentItem.KIND_CREATOR : null;
            case "cum.st":
                return path.matches("/creators/" + SLUG + "/" + SLUG + "/?") ? NativeContentItem.KIND_CREATOR : null;
            case "pawchive.pw":
                return PawchiveRepository.isProfile(link) ? NativeContentItem.KIND_CREATOR : null;
            case "efukt.com":
                if (path.matches("/series/" + SLUG + "/?")) return NativeContentItem.KIND_SERIES;
                return path.matches("/(?:" + SLUG + "/)*[0-9]+_[a-zA-Z0-9_.-]+\\.html")
                        ? NativeContentItem.KIND_MEDIA : null;
            case "kaotic.com":
                if (path.matches("/category/" + SLUG + "/?")) return NativeContentItem.KIND_SERIES;
                return path.matches("/video/" + SLUG + "/?") ? NativeContentItem.KIND_MEDIA : null;
            case "crazyshit.com":
                return path.matches("/cnt/medias/" + SLUG + "(/" + SLUG + ")?/?")
                        || SocialVideoReference.isShitShowStory(link) ? NativeContentItem.KIND_MEDIA : null;
            case "xmegadrive.com":
                return path.matches("/videos/" + SLUG + "/?") ? NativeContentItem.KIND_MEDIA : null;
            case "baddiehub.com":
                return path.matches("/" + SLUG + "/?") ? NativeContentItem.KIND_MEDIA : null;
            default:
                if (!SocialVideoReference.isPublishedBunkrHost(host) || !BunkrRepository.isBunkrUrl(link)) return null;
                if (BunkrRepository.isAlbumUrl(link)) return NativeContentItem.KIND_SERIES;
                return path.matches("/(?:v/" + SLUG + "|[fvd]/" + SLUG + "\\.(?:mp4|webm|m4v))/?")
                        ? NativeContentItem.KIND_MEDIA : null;
        }
    }
}
