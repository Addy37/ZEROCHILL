package com.webapp.crazyshit;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.nodes.Element;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.regex.Pattern;

/** Small, optional facts supplied with an individual post or attachment. */
final class GalleryPost {
    static final GalleryPost EMPTY = new GalleryPost(0, 0, "");
    private static final int MAX_TEXT = 320;
    private static final Pattern SPACE = Pattern.compile("\\s+");
    private static final Pattern EPOCH = Pattern.compile("[0-9]{10}([0-9]{3})?");

    final long publishedAtMillis;
    final long durationMs;
    final String keywords;

    private GalleryPost(long publishedAtMillis, long durationMs, String keywords) {
        this.publishedAtMillis = publishedAtMillis;
        this.durationMs = durationMs;
        this.keywords = keywords;
    }

    static GalleryPost of(long publishedAtMillis, long durationMs, String keywords) {
        String safe = keywords == null ? "" : keywords.trim();
        if (publishedAtMillis <= 0 && durationMs <= 0 && safe.isEmpty()) return EMPTY;
        return new GalleryPost(Math.max(0, publishedAtMillis), Math.max(0, durationMs),
                safe.substring(0, Math.min(safe.length(), MAX_TEXT)));
    }

    /** Reconciliation may encounter older rows saved before the provider supplied these fields. */
    GalleryPost fillMissing(GalleryPost other) {
        if (other == EMPTY || other == this) return this;
        if (this == EMPTY) return other;
        if ((publishedAtMillis > 0 || other.publishedAtMillis == 0)
                && (durationMs > 0 || other.durationMs == 0)
                && (!keywords.isEmpty() || other.keywords.isEmpty())) return this;
        return of(publishedAtMillis > 0 ? publishedAtMillis : other.publishedAtMillis,
                durationMs > 0 ? durationMs : other.durationMs, keywords.isEmpty() ? other.keywords : keywords);
    }

    /** Use a parent duration only when the post describes a single attachment. */
    GalleryPost withParent(GalleryPost parent, boolean single) {
        if (parent == EMPTY) return this;
        if (this == EMPTY && (single || parent.durationMs == 0)) return parent;
        return of(parent.publishedAtMillis > 0 ? parent.publishedAtMillis : publishedAtMillis,
                durationMs > 0 || !single ? durationMs : parent.durationMs,
                parent.keywords.equals(keywords) ? keywords : parent.keywords + " " + keywords);
    }

    static GalleryPost fromJson(JSONObject row) {
        long date = date(first(row, "published", "published_at", "publishedAt", "datePublished",
                "uploadDate", "created_at", "createdAt"));
        long duration = GalleryDuration.parseMillis(first(row, "durationMs", "duration_ms"), true);
        if (duration == 0) duration = GalleryDuration.parseMillis(
                first(row, "duration", "duration_seconds", "durationSeconds"), false);
        StringBuilder text = new StringBuilder();
        for (String field : new String[]{"tags", "hashtags", "category", "categories", "keywords", "caption"}) {
            Object part = row.opt(field);
            if (part instanceof JSONArray) {
                JSONArray parts = (JSONArray) part;
                for (int i = 0; i < Math.min(24, parts.length()); i++) add(text, parts.opt(i));
            } else add(text, part);
        }
        return of(date, duration, text.toString());
    }

    /** Scope selectors to the supplied card. A page header or adjacent card is not evidence. */
    static GalleryPost fromCard(Element card) {
        if (card == null) return EMPTY;
        String time = card.attr("data-published");
        if (time.isEmpty()) time = card.attr("data-created-at");
        if (time.isEmpty()) {
            Element when = card.selectFirst("time[datetime], [itemprop=datePublished][content]");
            if (when != null) time = when.hasAttr("datetime") ? when.attr("datetime") : when.attr("content");
        }
        long duration = GalleryDuration.parseMillis(card.attr("data-duration-ms"), true);
        if (duration == 0) {
            Element clock = card.selectFirst("[data-duration], [itemprop=duration], .duration, .video-duration");
            if (clock != null) duration = GalleryDuration.parseMillis(
                    clock.hasAttr("data-duration") ? clock.attr("data-duration")
                            : clock.hasAttr("content") ? clock.attr("content") : clock.text(), false);
        }
        StringBuilder text = new StringBuilder();
        for (String key : new String[]{"data-tags", "data-category", "data-caption", "title"})
            add(text, card.attr(key));
        for (Element field : card.select("[rel=tag], .tag, .category, .caption")) {
            if (text.length() >= MAX_TEXT) break;
            add(text, field.text());
        }
        return of(date(time), duration, text.toString());
    }

    static long date(String value) {
        if (value == null || value.isEmpty() || value.length() > 40) return 0;
        String iso = value.trim().replace(' ', 'T');
        try {
            if (EPOCH.matcher(iso).matches())
                return Long.parseLong(iso) * (iso.length() == 10 ? 1000 : 1);
            if (iso.length() == 10)
                return LocalDate.parse(iso).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();
            if (iso.length() < 16) return 0;
            if (iso.endsWith("Z") || iso.indexOf('+', 10) >= 0 || iso.indexOf('-', 10) >= 0)
                return OffsetDateTime.parse(iso).toInstant().toEpochMilli();
            return LocalDateTime.parse(iso).toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (RuntimeException invalid) {
            return 0;
        }
    }

    private static String first(JSONObject row, String... keys) {
        for (String key : keys) {
            Object raw = row.opt(key);
            if (raw instanceof Number || raw instanceof String && !raw.toString().trim().isEmpty())
                return raw.toString().trim();
        }
        return "";
    }

    private static void add(StringBuilder result, Object raw) {
        if (result.length() >= MAX_TEXT) return;
        if (raw instanceof JSONObject) raw = first((JSONObject) raw, "name", "label");
        if (!(raw instanceof String)) return;
        String value = ((String) raw).trim();
        if (value.isEmpty() || value.contains("://") || value.contains("<")) return;
        if (result.length() > 0) result.append(' ');
        result.append(SPACE.matcher(value.substring(0, Math.min(MAX_TEXT, value.length()))).replaceAll(" "));
    }
}
