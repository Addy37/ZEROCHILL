package com.webapp.crazyshit;

import org.json.JSONException;
import org.json.JSONObject;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only closed vocabularies and numbers cross the persistence or clipboard boundary. */
final class SmartCacheDiagnostics {
    static final String FIELD = "lastPreparationFailure";
    enum Provider { BUNKR, FAPELLO, PAWCHIVE, ONLYHAVEN, WIKIFEET_X, EROME, BADDIEHUB, XMEGADRIVE, CRAZYSHIT, KAOTIC, EFUKT, LOCAL, UNKNOWN }
    enum Stage { DISCOVERY, PAGE, THUMBNAIL, STORAGE, FOREGROUND, PREPARATION }
    enum Reason {
        RATE_LIMITED, HTTP_ERROR, SOURCE_BLOCKED, NOT_FOUND, PARSE_FAILED, INVALID_RESPONSE,
        DNS_FAILURE, TIMEOUT, CONNECTION_FAILED, TLS_FAILURE, NETWORK_ERROR, IO_ERROR,
        STORAGE_LIMIT, WRITE_FAILED, ENCODE_FAILED, CHECKPOINT_FAILED, FOREGROUND_DENIED,
        STALLED, INCOMPLETE_PAGINATION, UNSUPPORTED_ARTWORK, MISSING_PREVIEWS,
        INVALID_RECORD, NO_ITEMS, PREPARATION_FAILED, UNAVAILABLE
    }
    private static final Pattern HTTP = Pattern.compile("(?i)\\bHTTP(?:/\\d(?:\\.\\d)?)?\\s+([45]\\d\\d)\\b");
    record Failure(Provider provider, Stage stage, Reason reason, int http, long time) {}

    static Provider provider(String url) {
        if (url == null || url.isEmpty()) return Provider.UNKNOWN;
        try {
            String host = java.net.URI.create(url).getHost();
            if (host == null) return Provider.UNKNOWN;
            host = host.toLowerCase(Locale.ROOT);
            if (host.contains("erome")) return Provider.EROME;
            if (host.contains("baddiehub")) return Provider.BADDIEHUB;
            if (host.contains("xmegadrive")) return Provider.XMEGADRIVE;
            if (host.contains("crazyshit")) return Provider.CRAZYSHIT;
            if (host.contains("kaotic")) return Provider.KAOTIC;
            if (host.contains("efukt")) return Provider.EFUKT;
            if (host.contains("pawchive")) return Provider.PAWCHIVE;
            if (host.contains("bunkr")) return Provider.BUNKR;
            if (host.contains("fapello")) return Provider.FAPELLO;
            if (host.contains("onlyhaven")) return Provider.ONLYHAVEN;
            if (host.contains("wikifeet")) return Provider.WIKIFEET_X;
        } catch (IllegalArgumentException ignored) { }
        return Provider.UNKNOWN;
    }

    static Failure classify(Provider provider, Stage stage, Throwable error) {
        return classify(provider, stage, error, 0);
    }

    private static Failure classify(Provider provider, Stage stage, Throwable error, int depth) {
        int status = 0;
        Reason reason = Reason.PREPARATION_FAILED;
        if (error instanceof FapelloSourceException source) {
            provider = Provider.FAPELLO;
            status = source.statusCode;
            reason = switch (source.reason) {
                case BLOCKED -> Reason.SOURCE_BLOCKED;
                case RATE_LIMITED -> Reason.RATE_LIMITED;
                case NOT_FOUND -> Reason.NOT_FOUND;
                case HTTP -> Reason.HTTP_ERROR;
                case MALFORMED -> Reason.INVALID_RESPONSE;
                case PARSER -> Reason.PARSE_FAILED;
                case NETWORK -> Reason.NETWORK_ERROR;
            };
        } else if (error instanceof PawchiveRepository.RateLimited) {
            provider = Provider.PAWCHIVE;
            status = 429;
        } else if (error instanceof org.jsoup.HttpStatusException http) status = http.getStatusCode();
        else if (error instanceof com.bumptech.glide.load.HttpException http) status = http.getStatusCode();
        else if (error instanceof PreparedGalleryThumbnails.CacheFull) {
            stage = Stage.STORAGE;
            reason = Reason.STORAGE_LIMIT;
        } else if (error instanceof java.net.UnknownHostException) reason = Reason.DNS_FAILURE;
        else if (error instanceof java.net.SocketTimeoutException || error instanceof java.util.concurrent.TimeoutException)
            reason = Reason.TIMEOUT;
        else if (error instanceof java.net.ConnectException) reason = Reason.CONNECTION_FAILED;
        else if (error instanceof javax.net.ssl.SSLException) reason = Reason.TLS_FAILURE;
        else if (error instanceof JSONException) reason = Reason.PARSE_FAILED;
        else if (error instanceof java.io.IOException) reason = Reason.IO_ERROR;

        if (status <= 0 && error != null && !(error instanceof com.bumptech.glide.load.engine.GlideException)) {
            String message = error.getMessage();
            if (message != null) {
                Matcher match = HTTP.matcher(message);
                if (match.find()) status = Integer.parseInt(match.group(1));
                if ("Preview encode failed".equals(message)) reason = Reason.ENCODE_FAILED;
                if ("Preview cache write failed".equals(message) || "Prepared cache unavailable".equals(message)) {
                    stage = Stage.STORAGE;
                    reason = Reason.WRITE_FAILED;
                }
            }
        }
        if (status < 100 || status > 599) status = 0;
        if (status == 429) reason = Reason.RATE_LIMITED;
        else if (status == 404) reason = Reason.NOT_FOUND;
        else if (status > 0 && (reason == Reason.IO_ERROR || reason == Reason.PREPARATION_FAILED))
            reason = Reason.HTTP_ERROR;
        if (stage == Stage.FOREGROUND) reason = Reason.FOREGROUND_DENIED;
        Failure result = new Failure(provider, stage, reason, status, System.currentTimeMillis());
        if (depth < 8 && status == 0 && error != null) {
            if (error instanceof com.bumptech.glide.load.engine.GlideException glide) {
                for (Throwable cause : glide.getCauses()) {
                    Failure nested = classify(provider, stage, cause, depth + 1);
                    if (nested.http > 0) return nested;
                    result = prefer(result, nested);
                }
            } else if (error.getCause() != null && error.getCause() != error) {
                result = prefer(result, classify(provider, stage, error.getCause(), depth + 1));
            }
        }
        return result;
    }

    static Failure prefer(Failure older, Failure newer) {
        if (older == null) return newer;
        if (newer == null || newer.reason == Reason.PREPARATION_FAILED ||
                (newer.reason == Reason.IO_ERROR && older.reason != Reason.PREPARATION_FAILED)) return older;
        return newer;
    }

    static boolean failed(JSONObject task) {
        if (task == null) return false;
        String status = task.optString("status");
        return "Failed".equals(status) || "Partial".equals(status)
                || ("Waiting".equals(status) && task.has(FIELD) && task.optInt("retryCount") > 0);
    }

    static void checkpoint(JSONObject task, Failure error) throws JSONException {
        if ("Ready".equals(task.optString("status"))) {
            task.remove(FIELD);
            return;
        }
        JSONObject saved = task.optJSONObject(FIELD);
        if (saved != null && error != null && error.http == 0
                && (error.reason == Reason.IO_ERROR || error.reason == Reason.PREPARATION_FAILED))
            error = null;
        if (error == null && saved == null && failed(task)) error = fallback(task);
        if (error != null && (saved == null || error.time >= saved.optLong("time")
                || (error.http > 0 && saved.optInt("http") <= 0))) {
            saved = new JSONObject().put("provider", error.provider.name()).put("stage", error.stage.name())
                    .put("reason", error.reason.name()).put("http", error.http).put("time", error.time);
            task.put(FIELD, saved);
        }
        if (saved != null) saved.put("retries", task.optInt("retryCount"));
    }

    private static Failure fallback(JSONObject task) {
        String detail = task.optString("detail");
        Reason reason;
        Stage stage = Stage.PAGE;
        if (detail.contains("checkpoint")) { reason = Reason.CHECKPOINT_FAILED; stage = Stage.STORAGE; }
        else if (detail.contains("identity") || detail.contains("record incomplete")) {
            stage = Stage.PREPARATION;
            reason = Reason.INVALID_RECORD;
        } else if (task.optBoolean("stalled") || detail.contains("stalled")) reason = Reason.STALLED;
        else if (task.optBoolean("paginationIncomplete") || detail.contains("pagination")) reason = Reason.INCOMPLETE_PAGINATION;
        else if (task.optBoolean("unsupported")) { reason = Reason.UNSUPPORTED_ARTWORK; stage = Stage.THUMBNAIL; }
        else if (task.optInt("ready") < task.optInt("total")) { reason = Reason.MISSING_PREVIEWS; stage = Stage.THUMBNAIL; }
        else if (task.optInt("items") == 0) reason = Reason.NO_ITEMS;
        else { stage = Stage.PREPARATION; reason = Reason.PREPARATION_FAILED; }
        return new Failure(stage == Stage.STORAGE ? Provider.LOCAL : provider(task.optString("profile")),
                stage, reason, 0, System.currentTimeMillis());
    }

    private static <E extends Enum<E>> E safe(JSONObject data, String key, E fallback) {
        try { return Enum.valueOf(fallback.getDeclaringClass(), data.optString(key)); }
        catch (IllegalArgumentException invalid) { return fallback; }
    }

    static Failure persisted(JSONObject task) {
        JSONObject data = task.optJSONObject(FIELD);
        if (data == null) return null;
        return new Failure(safe(data, "provider", Provider.UNKNOWN), safe(data, "stage", Stage.PREPARATION),
                safe(data, "reason", Reason.UNAVAILABLE), data.optInt("http"), data.optLong("time"));
    }

    static String summary(JSONObject task) {
        JSONObject data = task.optJSONObject(FIELD);
        if (data == null) return "";
        int http = data.optInt("http");
        return "\nLast error · " + safe(data, "provider", Provider.UNKNOWN) + " · "
                + safe(data, "stage", Stage.PREPARATION).name().toLowerCase(Locale.ROOT)
                + " · " + safe(data, "reason", Reason.UNAVAILABLE).name().toLowerCase(Locale.ROOT).replace('_', ' ')
                + (http >= 100 && http <= 599 ? " (HTTP " + http + ")" : "");
    }

    static String report(JSONObject task) {
        JSONObject data = task.optJSONObject(FIELD);
        if (data == null) data = new JSONObject();
        int http = data.optInt("http");
        long time = data.optLong("time");
        return "ZEROCHILL Smart Cache\nProvider: " + safe(data, "provider", provider(task.optString("profile")))
                + "\nStage: " + safe(data, "stage", Stage.PREPARATION)
                + "\nReason: " + safe(data, "reason", Reason.UNAVAILABLE)
                + "\nHTTP: " + (http >= 100 && http <= 599 ? http : "unavailable")
                + "\nRetries: " + Math.max(0, data.optInt("retries", task.optInt("retryCount")))
                + "\nFailure time: " + (time > 0 ? java.time.Instant.ofEpochMilli(time) : "unavailable")
                + "\nPreviews: " + task.optInt("ready") + "/" + task.optInt("total");
    }
}
