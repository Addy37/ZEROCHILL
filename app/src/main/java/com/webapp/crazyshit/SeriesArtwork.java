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
    private static final Pattern EPISODES = Pattern.compile("(?i)\\b([0-9][0-9,.]*\\s*[kmb]?)\\s+episodes?\\b");
    private static final Pattern VIEWS = Pattern.compile("(?i)\\b([0-9][0-9,.]*\\s*[kmb]?)\\s+views?\\b");
    private static final LinkedHashMap<String, SeriesArtwork> DETAILS = new LinkedHashMap<>();
    final String logo, episodes, views, description;

    SeriesArtwork(String logo, String episodes, String views, String description) {
        this.logo = clean(logo);
        this.episodes = clean(episodes);
        this.views = clean(views);
        this.description = clean(description);
    }

    static boolean applies(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            return host != null && (host.equalsIgnoreCase("crazyshit.com") || host.equalsIgnoreCase("www.crazyshit.com"))
                    && uri.getPath() != null && uri.getPath().matches("/series/[^/]+/?");
        } catch (RuntimeException invalid) { return false; }
    }

    static String clean(String value) {
        return value == null ? "" : value.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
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
        String text = counterText(card);
        Element description = card.selectFirst(".series-description,.series-desc,[data-series-description],p");
        return new SeriesArtwork(logo(card), number(EPISODES, text), number(VIEWS, text),
                description == null ? "" : clean(description.text()));
    }

    /** Only explicit title/series logo roles, never the site's navigation logo or episode images. */
    static String logo(Element scope) {
        for (Element img : scope.select("img")) {
            String role = (img.className() + " " + img.id() + " " + img.attr("data-role")
                    + " " + img.attr("alt")).toLowerCase(Locale.US);
            Element parent = img.parent();
            if (parent != null) role += " " + parent.className().toLowerCase(Locale.US);
            if (!(role.contains("series-logo") || role.contains("series-title")
                    || role.contains("title-logo") || role.contains("title-artwork") || role.contains("series logo"))) continue;
            String url = image(img);
            if (!url.isEmpty()) return url;
        }
        return "";
    }

    SeriesArtwork merge(SeriesArtwork newer) {
        if (newer == null) return this;
        return new SeriesArtwork(newer.logo.isEmpty() ? logo : newer.logo,
                newer.episodes.isEmpty() ? episodes : newer.episodes,
                newer.views.isEmpty() ? views : newer.views,
                newer.description.isEmpty() ? description : newer.description);
    }

    static String image(Element img) {
        for (String attr : new String[]{"data-src", "data-original", "data-lazy-src", "src"}) {
            String value = img.absUrl(attr);
            if ((value.startsWith("https://") || value.startsWith("http://"))
                    && !value.toLowerCase(Locale.US).contains("placeholder")) return value;
        }
        return "";
    }

    static String poster(Element scope) {
        String logo = logo(scope);
        for (Element img : scope.select("img")) {
            String role = (img.className() + " " + img.id() + " " + img.attr("data-role")).toLowerCase(Locale.US);
            String url = image(img);
            if (url.isEmpty() || role.contains("logo") || role.contains("title") || url.equals(logo)) continue;
            double width = dimension(img.attr("width")), height = dimension(img.attr("height"));
            if (role.contains("poster") || role.contains("portrait") || (width > 0 && height > width)) return url;
        }
        return "";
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

    static synchronized void remember(String url, Document doc) {
        if (!applies(url)) return;
        Element header = doc.selectFirst(".series-header,.series-detail,.series-info,.series-meta");
        SeriesArtwork metadata = header == null ? new SeriesArtwork(logo(doc), "", "", "") : fromCard(header);
        DETAILS.put(key(url), metadata);
        while (DETAILS.size() > 64) DETAILS.remove(DETAILS.keySet().iterator().next());
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.SHOWS, ZeroChillDiagnostics.Event.ARTWORK_READY,
                SmartCacheDiagnostics.Provider.CRAZYSHIT, metadata.logo.isEmpty() ? 0 : 1);
    }

    static synchronized SeriesArtwork details(String url) { return DETAILS.get(key(url)); }

    private static String key(String url) {
        return url == null ? "" : url.replaceAll("/+$", "");
    }
}
