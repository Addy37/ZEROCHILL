package com.webapp.crazyshit;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conservative aliases, based on the parsers' existing post IDs. Never match filenames globally. */
final class ShitTokContentIdentity {
    private static final Pattern CRAZY_POST = Pattern.compile("^/cnt/medias/(\\d+)(?:/.*)?$");
    private static final Pattern FAPELLO_POST = Pattern.compile("^/(?:video/)?([^/]+)/(\\d+)/?$");
    private static final Pattern FILE = Pattern.compile("(?i).+\\.(?:mp4|m4v|mov|webm|m3u8|mpd)$");
    private static final Pattern BUNKR_EXPIRY = Pattern.compile("(?:^|[?&])ex=[0-9]+(?:&|$)");

    static String page(String raw) {
        try {
            URI uri = new URI(raw);
            String host = host(uri), path = uri.getRawPath();
            if (host.isEmpty() || path == null) return "";
            Matcher id = CRAZY_POST.matcher(path);
            if (host.equals("crazyshit.com") && id.matches()) return "crazyshit:post:" + id.group(1);
            id = FAPELLO_POST.matcher(path);
            if (FapelloRepository.isFapelloUrl(raw) && id.matches())
                return "fapello:post:" + id.group(1) + ":" + id.group(2);
            // Known page parsers ignore query/fragment. Unknown routes retain meaningful queries.
            boolean page = WebVideoSourceRepository.isKaoticUrl(raw)
                    || EfuktRepository.isEfuktUrl(raw) || BaddieHubRepository.isBaddieHubUrl(raw);
            int end = path.length();
            while (end > 0 && path.charAt(end - 1) == '/') end--;
            return "url:" + host + path.substring(0, end) + query(uri, page, FILE.matcher(path).matches());
        } catch (Exception invalid) { return ""; }
    }

    /** Earlier page keys kept signatures. Resolved Bunkr media keys kept the numeric expiry. */
    static String restoredKey(String key) {
        if (key == null) return null;
        boolean media = key.startsWith("media:");
        if (!media && !key.startsWith("url:")) return key;
        int queryStart = key.indexOf('?');
        if (queryStart < 0 || (media && !BUNKR_EXPIRY.matcher(key).find())) return key;
        try {
            URI uri = new URI("https://" + key.substring(media ? 6 : 4));
            if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                    || !FILE.matcher(uri.getRawPath()).matches() || (media && !bunkrCdn(uri))) return key;
            return key.substring(0, queryStart) + query(uri, false, true);
        } catch (java.net.URISyntaxException malformed) {
            return key;
        }
    }

    static String media(String raw) {
        try {
            URI uri = new URI(raw);
            String host = host(uri), path = uri.getRawPath();
            if (host.isEmpty() || path == null) return "";
            // Opaque download endpoints may use a token as the content ID. Preserve it there.
            return "media:" + host + path + query(uri, false, FILE.matcher(path).matches());
        } catch (Exception invalid) { return ""; }
    }

    private static String host(URI uri) {
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.US);
        if (host.startsWith("www.")) host = host.substring(4);
        return host + (uri.getPort() > 0 ? ":" + uri.getPort() : "");
    }

    private static boolean bunkrCdn(URI uri) {
        return uri.getHost() != null && uri.getRawUserInfo() == null
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && BunkrRepository.isCdnHost(uri.getHost().toLowerCase(Locale.US));
    }

    private static String query(URI uri, boolean ignore, boolean media) {
        if (ignore || uri.getRawQuery() == null) return "";
        java.util.ArrayList<String> kept = new java.util.ArrayList<>();
        for (String part : uri.getRawQuery().split("&")) {
            int separator = part.indexOf('=');
            String key = (separator < 0 ? part : part.substring(0, separator)).toLowerCase(Locale.US);
            if (key.startsWith("utm_") || key.equals("fbclid")) continue;
            if (media && key.equals("ex") && BUNKR_EXPIRY.matcher(part).matches() && bunkrCdn(uri)) continue;
            if (media && (key.equals("token") || key.equals("expires") || key.equals("signature")
                    || key.equals("policy") || key.equals("key-pair-id") || key.startsWith("x-amz-"))) continue;
            kept.add(part);
        }
        return kept.isEmpty() ? "" : "?" + String.join("&", kept);
    }
    private ShitTokContentIdentity() {}
}
