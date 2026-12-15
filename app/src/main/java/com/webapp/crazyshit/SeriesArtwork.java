package com.webapp.crazyshit;

import java.net.URI;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;

/** Optional series presentation metadata; no media fetching or route changes. */
final class SeriesArtwork {
    private static final Pattern SPACE = Pattern.compile("\\s+");
    private static final Pattern EPISODES = Pattern.compile("(?i)\\b([0-9][0-9,.]*\\s*[kmb]?)\\s+episodes?\\b");
    private static final Pattern VIEWS = Pattern.compile("(?i)\\b([0-9][0-9,.]*\\s*[kmb]?)\\s+views?\\b");
    private static final LinkedHashMap<String, SeriesArtwork> DETAILS = new LinkedHashMap<>();
    private static final Pattern SERIES_PATH = Pattern.compile("/series/([^/]+)/?");
    private static final Pattern VIDEO_THUMB = Pattern.compile("(?i)/thumbs/[0-9]{4}/[0-9]{1,2}/");
    final String logo, episodes, views, description, poster;

    SeriesArtwork(String logo, String episodes, String views, String description) {
        this(logo, episodes, views, description, "");
    }

    SeriesArtwork(String logo, String episodes, String views, String description, String poster) {
        this.logo = clean(logo);
        String cover = clean(poster);
        this.poster = (cover.startsWith("https://") || cover.startsWith("http://"))
                && !cover.equals(this.logo) && !VIDEO_THUMB.matcher(cover).find() ? cover : "";
        this.episodes = clean(episodes);
        this.views = clean(views);
        this.description = clean(description);
    }

    /** Preserve an explicit poster over generic artwork from older snapshots or duplicate cards. */
    String cover(String fallback) {
        if (!poster.isEmpty()) return poster;
        return fallback == null || fallback.equals(logo) || VIDEO_THUMB.matcher(fallback).find() ? "" : fallback;
    }

    static boolean applies(String url) {
        return !key(url).isEmpty();
    }

    /** Directory sort links are navigation, never series. Keep real slugs (including popular_ID). */
    static String key(String url) {
        if (url == null || !url.contains("/series/")) return "";
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (!("crazyshit.com".equalsIgnoreCase(host) || "www.crazyshit.com".equalsIgnoreCase(host))
                    || !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) return "";
            Matcher path = SERIES_PATH.matcher(uri.getPath());
            if (!path.matches()) return "";
            String slug = path.group(1);
            return "popular".equalsIgnoreCase(slug) ? "" : slug;
        } catch (IllegalArgumentException invalid) { return ""; }
    }

    static String clean(String value) {
        return value == null ? "" : SPACE.matcher(value.replace('\u00a0', ' ')).replaceAll(" ").trim();
    }

    private static String number(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1).trim().toUpperCase(Locale.US) : "";
    }

    // Inline spans can be concatenated by Element.text(), e.g. "182 Episodes21.8M Views".
    // Keep text-node boundaries so adjacent counters remain independently parseable.
    private static String counterText(Element card) {
        StringBuilder text = new StringBuilder();
        NodeTraversor.traverse(new NodeVisitor() {
            @Override public void head(Node node, int depth) {
                if (node instanceof TextNode) {
                    text.append(((TextNode) node).getWholeText()).append(' ');
                }
            }
            @Override public void tail(Node node, int depth) { }
        }, card);
        return clean(text.toString());
    }

    static SeriesArtwork fromCard(Element card) {
        return fromCard(card, null);
    }

    private static SeriesArtwork fromCard(Element card, String detailKey) {
        String text = counterText(card);
        Element description = card.selectFirst(".series-description,.series-desc,[data-series-description],p");
        String logo = logo(card, detailKey);
        return new SeriesArtwork(logo, number(EPISODES, text), number(VIEWS, text),
                description == null ? "" : description.text(), poster(card, logo, detailKey));
    }

    /** Only explicit title/series logo roles, never the site's navigation logo or episode images. */
    private static String logo(Element scope, String detailKey) {
        for (Element img : scope.select("img")) {
            String role = (img.className() + " " + img.id() + " " + img.attr("data-role")
                    + " " + img.attr("alt")).toLowerCase(Locale.US);
            Element parent = img.parent();
            if (parent != null) role += " " + parent.className().toLowerCase(Locale.US);
            if (!(role.contains("series-logo") || role.contains("series-title")
                    || role.contains("title-logo") || role.contains("title-artwork") || role.contains("series logo"))) continue;
            String url = image(img);
            if (!url.isEmpty() && !unrelated(img, url, detailKey)) return url;
        }
        return "";
    }

    SeriesArtwork merge(SeriesArtwork newer) {
        if (newer == null) return this;
        return new SeriesArtwork(newer.logo.isEmpty() ? logo : newer.logo,
                newer.episodes.isEmpty() ? episodes : newer.episodes,
                newer.views.isEmpty() ? views : newer.views,
                newer.description.isEmpty() ? description : newer.description,
                newer.poster.isEmpty() ? poster : newer.poster);
    }

    private static String image(Element img) {
        for (String attr : new String[]{"data-src", "data-original", "data-lazy-src", "src"}) {
            String value = img.absUrl(attr);
            if ((value.startsWith("https://") || value.startsWith("http://"))
                    && !value.toLowerCase(Locale.US).contains("placeholder")) return value;
        }
        return "";
    }

    static boolean unrelated(Element element, String url, String detailKey) {
        if (VIDEO_THUMB.matcher(url).find()) return true;
        for (Element e = element; e != null; e = e.parent()) {
            String role = (e.className() + " " + e.attr("data-role")).toLowerCase(Locale.US);
            if (role.contains("episode-") || role.contains("video-thumb") || role.contains("video-poster")
                    || e.hasClass("episode") || e.attr("href").contains("/cnt/medias/")) return true;
            if (e.normalName().equals("a")) {
                return detailKey != null && e.attr("href").contains("/series/")
                        && !detailKey.equals(key(e.absUrl("href")));
            }
        }
        return false;
    }

    private static String poster(Element scope, String logo, String detailKey) {
        String portrait = "";
        for (Element img : scope.select("img,[data-poster],[style*=url]")) {
            String role = (img.className() + " " + img.id() + " " + img.attr("data-role")).toLowerCase(Locale.US);
            if (role.contains("logo") || role.contains("title")) continue;
            if (img.parent() != null) role += " " + img.parent().className().toLowerCase(Locale.US);
            // Without a scoped header the document also contains episode and related-show art.
            if (scope instanceof Document && !(role.contains("series-poster") || role.contains("series-portrait")))
                continue;
            boolean labeled = role.contains("poster") || role.contains("portrait") || img.hasAttr("data-poster");
            if (!labeled && (!img.hasAttr("width") || !img.hasAttr("height"))) continue;
            String url = BrowseRepository.imageFromElement(img);
            if (url.isEmpty() || url.equals(logo) || unrelated(img, url, detailKey)) continue;
            if (labeled) return url;
            double width = dimension(img.attr("width")), height = dimension(img.attr("height"));
            if (portrait.isEmpty() && width > 0 && height > width) portrait = url;
        }
        return portrait;
    }

    private static double dimension(String value) {
        try { return Double.parseDouble(value); } catch (RuntimeException invalid) { return 0; }
    }

    static void bindLogo(android.widget.ImageView image, android.widget.TextView fallback,
                         String logo, String page) {
        String safe = logo == null ? "" : logo;
        if (safe.equals(image.getTag())) return;
        image.setTag(safe);
        com.bumptech.glide.Glide.with(image).clear(image);
        image.setVisibility(android.view.View.GONE);
        fallback.setVisibility(android.view.View.VISIBLE);
        if (!(safe.startsWith("https://") || safe.startsWith("http://"))) return;
        com.bumptech.glide.load.model.LazyHeaders headers = new com.bumptech.glide.load.model.LazyHeaders.Builder()
                .addHeader("Referer", page).build();
        int width = Math.round(320 * image.getResources().getDisplayMetrics().density);
        int height = Math.round(64 * image.getResources().getDisplayMetrics().density);
        com.bumptech.glide.Glide.with(image).load(new com.bumptech.glide.load.model.GlideUrl(safe, headers))
                .fitCenter().override(width, height).dontAnimate()
                .listener(new com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable>() {
                    @Override public boolean onLoadFailed(com.bumptech.glide.load.engine.GlideException error,
                            Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target,
                            boolean first) {
                        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SHOWS, ZeroChillDiagnostics.Event.ARTWORK_OMITTED,
                                SmartCacheDiagnostics.Provider.CRAZYSHIT, 1);
                        return false;
                    }
                    @Override public boolean onResourceReady(android.graphics.drawable.Drawable resource, Object model,
                            com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target,
                            com.bumptech.glide.load.DataSource source, boolean first) {
                        image.post(() -> {
                            if (safe.equals(image.getTag())) {
                                image.setVisibility(android.view.View.VISIBLE);
                                fallback.setVisibility(android.view.View.GONE);
                            }
                        });
                        return false;
                    }
                }).into(image);
    }

    static void remember(String url, Document doc) {
        String id = key(url);
        if (id.isEmpty()) return;
        Element header = doc.selectFirst(".series-header,.series-hero,.series-detail,.series-info,.series-meta");
        SeriesArtwork metadata;
        if (header == null) {
            String logo = logo(doc, id);
            metadata = new SeriesArtwork(logo, "", "", "", poster(doc, logo, id));
        } else {
            metadata = fromCard(header, id);
        }
        // DOM parsing runs on a fetch worker. Hold the lock only for publication to UI readers.
        synchronized (DETAILS) {
            SeriesArtwork previous = DETAILS.get(id);
            DETAILS.put(id, previous == null ? metadata : previous.merge(metadata));
            while (DETAILS.size() > 64) DETAILS.remove(DETAILS.keySet().iterator().next());
        }
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SHOWS, ZeroChillDiagnostics.Event.ARTWORK_READY,
                SmartCacheDiagnostics.Provider.CRAZYSHIT, (metadata.logo.isEmpty() ? 0 : 1)
                        + (metadata.poster.isEmpty() ? 0 : 1));
    }

    static SeriesArtwork details(String url) {
        String id = key(url);
        synchronized (DETAILS) { return DETAILS.get(id); }
    }
}
