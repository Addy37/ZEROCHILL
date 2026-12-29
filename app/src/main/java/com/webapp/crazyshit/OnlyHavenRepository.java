package com.webapp.crazyshit;

import android.content.Context;
import android.os.SystemClock;
import android.webkit.CookieManager;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import org.jsoup.Connection;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Creator search and mixed-media extraction for OnlyHaven (cum.st). */
final class OnlyHavenRepository {
    static final String BASE = "https://cum.st/";
    private static final long POSTS_RATE_LIMIT_MS = 60_000;
    private static final AtomicLong POSTS_RETRY_AT = new AtomicLong();

    static final class Creator {
        final String service;
        final String id;
        final String name;
        final String url;
        final String imageUrl;
        final String headerImageUrl;
        final String searchAlias;
        final String username;
        final int postCount;
        final int dmCount;

        Creator(String service, String id, String name, String url, String imageUrl) {
            this(service, id, name, url, imageUrl, -1, -1);
        }

        Creator(
                String service,
                String id,
                String name,
                String url,
                String imageUrl,
                int postCount,
                int dmCount
        ) {
            this(service, id, name, url, imageUrl, postCount, dmCount, "");
        }

        Creator(String service, String id, String name, String url, String imageUrl,
                int postCount, int dmCount, String headerImageUrl) {
            this(service, id, name, url, imageUrl, postCount, dmCount, headerImageUrl, name);
        }

        Creator(String service, String id, String name, String url, String imageUrl,
                int postCount, int dmCount, String headerImageUrl, String searchAlias) {
            this(service, id, name, url, imageUrl, postCount, dmCount, headerImageUrl, searchAlias, "");
        }

        Creator(String service, String id, String name, String url, String imageUrl,
                int postCount, int dmCount, String headerImageUrl, String searchAlias, String username) {
            this.headerImageUrl = cleanStatic(headerImageUrl);
            this.searchAlias = cleanStatic(searchAlias);
            this.username = CreatorGalleryMatch.handle(username);
            this.service = cleanStatic(service);
            this.id = cleanStatic(id);
            this.name = cleanStatic(name);
            this.url = cleanStatic(url);
            this.imageUrl = cleanStatic(imageUrl);
            this.postCount = postCount;
            this.dmCount = dmCount;
        }

        boolean isKnownEmpty() {
            return postCount == 0 && dmCount == 0;
        }
    }

    List<Creator> searchCreators(Context context, String query, int limit) throws IOException {
        return searchCreators(context, query, limit, false);
    }

    List<Creator> searchGalleryCreators(Context context, String query, int limit) throws IOException {
        return searchCreators(context, query, limit, true);
    }

    /** One API page for a missing portrait. Never start rendered search or accept a tied match. */
    Creator searchCoverCreator(Context context, String query) throws IOException {
        SourceConfig.OnlyHaven config = config();
        if (!config.enabled || query.trim().length() < 3 || query.matches("[0-9]+")) return null;
        String host = java.net.URI.create(config.baseUrl).getHost();
        if (PreparedGalleryThumbnails.hostCoolingDown(host)) return null;
        try {
            List<Creator> matches = verifiedGalleryCreators(
                    searchCreatorApi(context, config, query, 20), query);
            return matches.isEmpty() ? null : matches.get(0);
        } catch (IOException failure) {
            if (rateLimited(failure)) PreparedGalleryThumbnails.deferHost(host);
            throw failure;
        }
    }

    private List<Creator> searchCreatorApi(Context context, SourceConfig.OnlyHaven config,
            String value, int limit) throws IOException {
        String encoded = URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        String route = config.creatorSearchApiRoute.replace("{query}", encoded)
                .replace("{limit}", String.valueOf(limit)).replace("{offset}", "0");
        String body = fetchConfiguredText(context, config, config.baseUrl + route);
        return parseCreatorSearchJson(body, config, value, limit);
    }

    private List<Creator> searchCreators(Context context, String query, int limit, boolean gallery)
            throws IOException {
        SourceConfig.OnlyHaven config = config();
        if (!config.enabled) throw new IOException("OnlyHaven is temporarily unavailable");
        String value = query == null ? "" : query.trim();
        if (value.length() < 2) return new ArrayList<>();
        // A few broad provider hits should not consume the gallery candidate window.
        int searchLimit = Math.max(gallery ? 20 : 1, Math.min(50, limit));

        IOException apiError = null;
        try {
            List<Creator> apiCreators = searchCreatorApi(context, config, value, searchLimit);
            if (!apiCreators.isEmpty()) return gallery ? verifiedGalleryCreators(apiCreators, value) : apiCreators;
        } catch (IOException error) {
            apiError = error;
        }

        ArrayList<String> routes = new ArrayList<>();
        String encoded = URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        routes.add(config.creatorSearchRoute.replace("{query}", encoded));

        IOException lastError = apiError;
        LinkedHashMap<String, Creator> creators = new LinkedHashMap<>();
        for (String route : routes) {
            try {
                Document document = fetchConfigured(context, config, config.baseUrl + route);
                parseCreators(document, config, creators, searchLimit);
                creators.values().removeIf(creator -> !matchesCreatorQuery(value, creator.name,
                        creator.id, creator.searchAlias));
                if (!creators.isEmpty()) break;
            } catch (IOException error) {
                lastError = error;
            }
        }

        if (creators.isEmpty()) {
            for (String route : routes) {
                try {
                    Document rendered = RenderedSourcePageFetcher.fetch(
                            context,
                            config.baseUrl + route,
                            config.userAgent,
                            config.requestHeaders,
                            config.refererOverride.isEmpty() ? config.baseUrl : config.refererOverride,
                            "/creators/"
                    );
                    parseCreators(rendered, config, creators, searchLimit);
                    creators.values().removeIf(creator -> !matchesCreatorQuery(value, creator.name,
                            creator.id, creator.searchAlias));
                    if (!creators.isEmpty()) break;
                } catch (IOException error) {
                    lastError = error;
                }
            }
        }

        if (creators.isEmpty() && lastError != null) throw lastError;
        List<Creator> result = new ArrayList<>(creators.values());
        return gallery ? verifiedGalleryCreators(result, value) : result;
    }

    static List<Creator> verifiedGalleryCreators(List<Creator> candidates, String query) {
        Creator best = null;
        int rank = CreatorGalleryMatch.NO_MATCH;
        boolean ambiguous = false;
        for (Creator candidate : candidates) {
            int candidateRank = CreatorGalleryMatch.onlyHavenRank(candidate, query);
            if (candidateRank == CreatorGalleryMatch.NO_MATCH) continue;
            if (candidateRank < rank) {
                best = candidate;
                rank = candidateRank;
                ambiguous = false;
            } else if (candidateRank == rank && (!best.service.equalsIgnoreCase(candidate.service)
                    || !best.id.equalsIgnoreCase(candidate.id))) {
                ambiguous = true;
            }
        }
        return best == null || ambiguous ? java.util.Collections.emptyList()
                : java.util.Collections.singletonList(best);
    }

    /** The category filter is supplied by OnlyHaven itself, never inferred from a name. */
    List<Creator> searchCategoryCreators(Context context, String query, int limit,
                                         ContentPreference preference) throws IOException {
        if (preference == ContentPreference.ALL) return searchCreators(context, query, limit);
        SourceConfig.OnlyHaven config = config();
        if (!config.enabled) throw new IOException("OnlyHaven is temporarily unavailable");
        String category = config.categoryValues.get(preference.value);
        if (category == null) throw new IOException("OnlyHaven category is not configured");
        String encoded = URLEncoder.encode(query == null ? "" : query.trim(), "UTF-8").replace("+", "%20");
        String route = config.creatorCategorySearchApiRoute
                .replace("{query}", encoded).replace("{category}", category)
                .replace("{limit}", String.valueOf(Math.max(1, Math.min(50, limit))))
                .replace("{offset}", "0");
        List<Creator> creators = parseCreatorSearchJson(fetchConfiguredText(context, config,
                config.baseUrl + route), config, query, Math.max(1, limit));
        CreatorCategoryIndex.remember(context, preference, creators);
        rememberConfirmedCreators(context, creators);
        return creators;
    }

    /**
     * Returns OnlyHaven's live creator ordering. The creators endpoint uses the same
     * default popularity ordering as the website's creator search when no query is supplied.
     * Known-empty profiles are skipped when the API exposes content counts.
     */
    List<Creator> fetchTrendingCreators(Context context, int limit) throws IOException {
        SourceConfig.OnlyHaven config = config();
        if (!config.enabled) throw new IOException("OnlyHaven is temporarily unavailable");
        int safeLimit = Math.max(1, Math.min(50, limit));

        IOException apiError = null;
        try {
            String apiRoute = config.creatorSearchApiRoute
                    .replace("{query}", "")
                    .replace("{limit}", String.valueOf(safeLimit))
                    .replace("{offset}", "0");
            String body = fetchConfiguredText(context, config, config.baseUrl + apiRoute);
            List<Creator> apiCreators = parseCreatorSearchJson(body, config, "", safeLimit);
            ArrayList<Creator> withContent = new ArrayList<>();
            for (Creator creator : apiCreators) {
                if (creator == null || creator.isKnownEmpty()) continue;
                withContent.add(creator);
                if (withContent.size() >= safeLimit) break;
            }
            if (!withContent.isEmpty()) return withContent;
        } catch (IOException error) {
            apiError = error;
        }

        String route = config.creatorSearchRoute.replace("{query}", "");
        LinkedHashMap<String, Creator> creators = new LinkedHashMap<>();
        try {
            Document document = fetchConfigured(context, config, config.baseUrl + route);
            parseCreators(document, config, creators, safeLimit);
        } catch (IOException error) {
            if (apiError == null) apiError = error;
        }

        if (creators.isEmpty()) {
            try {
                Document rendered = RenderedSourcePageFetcher.fetch(
                        context,
                        config.baseUrl + route,
                        config.userAgent,
                        config.requestHeaders,
                        config.refererOverride.isEmpty() ? config.baseUrl : config.refererOverride,
                        "/creators/"
                );
                parseCreators(rendered, config, creators, safeLimit);
            } catch (IOException error) {
                if (apiError == null) apiError = error;
            }
        }

        if (!creators.isEmpty()) return new ArrayList<>(creators.values());
        if (apiError != null) throw apiError;
        throw new IOException("OnlyHaven returned no trending creators");
    }

    /** Reuses the configured creator search route with its existing offset token; no category inference. */
    CategoryPage fetchTrendingPage(Context context, int limit, int offset) throws IOException {
        if (offset == 0) return new CategoryPage(fetchTrendingCreators(context, limit), true);
        SourceConfig.OnlyHaven config = config();
        if (!config.enabled) throw new IOException("OnlyHaven is temporarily unavailable");
        String route = config.creatorSearchApiRoute.replace("{query}", "")
                .replace("{limit}", String.valueOf(limit)).replace("{offset}", String.valueOf(offset));
        List<Creator> creators = parseCreatorSearchJson(
                fetchConfiguredText(context, config, config.baseUrl + route), config, "", limit);
        rememberConfirmedCreators(context, creators);
        return new CategoryPage(creators, creators.size() >= limit);
    }

    static String categoryRoute(SourceConfig.OnlyHaven config, ContentPreference preference, int limit, int offset) {
        String category = config.categoryValues.get(preference.value);
        if (category == null) throw new IllegalArgumentException("A category preference is required");
        return config.creatorCategoryApiRoute.replace("{category}", category)
                .replace("{limit}", String.valueOf(Math.max(1, Math.min(50, limit))))
                .replace("{offset}", String.valueOf(Math.max(0, offset)));
    }

    static final class CategoryPage {
        final List<Creator> creators;
        final boolean hasMore;
        CategoryPage(List<Creator> creators, boolean hasMore) {
            this.creators = creators;
            this.hasMore = hasMore;
        }
    }

    List<Creator> fetchCategoryCreators(Context context, ContentPreference preference, int limit) throws IOException {
        if (preference == ContentPreference.ALL) return fetchTrendingCreators(context, limit);
        return fetchCategoryPage(context, preference, limit, 0).creators;
    }

    CategoryPage fetchCategoryPage(Context context, ContentPreference preference, int limit, int offset) throws IOException {
        if (preference == ContentPreference.TRANS)
            return combinedCategoryPage(limit, offset, (mode, count, start) ->
                    fetchCategoryPage(context, mode, count, start));
        SourceConfig.OnlyHaven config = config();
        if (!config.enabled) throw new IOException("OnlyHaven is temporarily unavailable");
        int size = Math.max(1, Math.min(50, limit));
        String route = categoryRoute(config, preference, size, offset);
        // No unfiltered fallback: only the configured category endpoint classifies these results.
        String body = fetchConfiguredText(context, config, config.baseUrl + route);
        CategoryPage page = parseCategoryPage(body, config, preference, size);
        if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
        CreatorCategoryIndex.remember(context, preference, page.creators);
        rememberConfirmedCreators(context, page.creators);
        return page;
    }

    interface CategoryPageSource {
        CategoryPage fetch(ContentPreference mode, int count, int offset) throws IOException;
    }

    /** Split a virtual page between the existing two category streams without changing provider tokens. */
    static CategoryPage combinedCategoryPage(int limit, int offset, CategoryPageSource source) throws IOException {
        int size = Math.max(1, Math.min(50, limit));
        int start = Math.max(0, offset);
        int womenOffset = start / 2 + start % 2;
        int menOffset = start / 2;
        int womenCount = size / 2 + (size % 2 == 1 && start % 2 == 0 ? 1 : 0);
        int menCount = size - womenCount;
        CategoryPage women = null, men = null;
        IOException failure = null;
        if (womenCount > 0) {
            try { women = source.fetch(ContentPreference.TRANS_WOMEN, womenCount, womenOffset); }
            catch (IOException error) { failure = error; }
        }
        if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
        if (menCount > 0) {
            try { men = source.fetch(ContentPreference.TRANS_MEN, menCount, menOffset); }
            catch (IOException error) { failure = error; }
        }
        if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
        if (women == null && men == null) throw failure != null ? failure : new IOException("Category unavailable");
        List<Creator> first = women == null ? java.util.Collections.emptyList() : women.creators;
        List<Creator> second = men == null ? java.util.Collections.emptyList() : men.creators;
        Map<String, Creator> unique = new LinkedHashMap<>();
        for (int i = 0; i < Math.max(first.size(), second.size()); i++) {
            if (start % 2 == 0) {
                if (i < first.size()) unique.putIfAbsent(first.get(i).url, first.get(i));
                if (i < second.size()) unique.putIfAbsent(second.get(i).url, second.get(i));
            } else {
                if (i < second.size()) unique.putIfAbsent(second.get(i).url, second.get(i));
                if (i < first.size()) unique.putIfAbsent(first.get(i).url, first.get(i));
            }
        }
        // A failed or not-yet-requested stream is not proof of exhaustion.
        boolean more = women == null || women.hasMore || men == null || men.hasMore;
        return new CategoryPage(new ArrayList<>(unique.values()), more);
    }

    CategoryPage parseCategoryPage(String body, SourceConfig.OnlyHaven config,
            ContentPreference preference, int limit) throws IOException {
        try {
            Object root = new JSONTokener(body).nextValue();
            JSONArray rows = root instanceof JSONArray ? (JSONArray) root : null;
            if (root instanceof JSONObject) {
                for (String key : new String[]{"creators", "items", "results", "data"}) {
                    rows = ((JSONObject) root).optJSONArray(key);
                    if (rows != null) break;
                }
            }
            if (rows == null) throw new IOException("OnlyHaven category response lacked a creator list");
            JSONArray confirmed = new JSONArray();
            String category = config.categoryValues.get(preference.value);
            for (int i = 0; i < Math.min(rows.length(), limit); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String gender = row.optString("gender", "");
                if (!gender.isEmpty() && !gender.equals(category)) continue;
                confirmed.put(row);
            }
            List<Creator> creators = parseCreatorSearchJson(confirmed.toString(), config, "", limit);
            creators.removeIf(Creator::isKnownEmpty);
            // Count raw rows, including unusable identities/empty creators, so filtering never rewinds paging.
            return new CategoryPage(creators, rows.length() >= limit);
        } catch (Exception error) {
            throw new IOException("OnlyHaven category API returned unreadable JSON", error);
        }
    }

    private static void rememberConfirmedCreators(Context context, List<Creator> creators) {
        if (context == null || creators.isEmpty()) return;
        ArrayList<NativeContentItem> items = new ArrayList<>();
        for (Creator creator : creators) if (creator != null && !creator.url.isEmpty()
                && !creator.name.isEmpty()) items.add(creatorItem(creator));
        CreatorCatalog.remember(context, items);
    }

    static NativeContentItem creatorItem(Creator creator) {
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, creator.name, creator.url,
                creator.imageUrl, "", creator.url, "", "OnlyHaven", creator.searchAlias)
                .withCreatorIdentity(java.util.Collections.singletonList(creator.username),
                        java.util.Collections.singletonList(creator.url));
    }

    List<Creator> parseCreatorSearchJson(
            String body,
            SourceConfig.OnlyHaven config,
            String query,
            int limit
    ) throws IOException {
        try {
            Object root = new JSONTokener(body == null ? "" : body).nextValue();
            JSONArray creators = null;
            if (root instanceof JSONArray) {
                creators = (JSONArray) root;
            } else if (root instanceof JSONObject) {
                JSONObject object = (JSONObject) root;
                for (String key : new String[]{"creators", "items", "results", "data"}) {
                    creators = object.optJSONArray(key);
                    if (creators != null) break;
                }
            }
            if (creators == null) throw new IOException("OnlyHaven creator API response lacked a creator list");

            LinkedHashMap<String, Creator> result = new LinkedHashMap<>();
            for (int index = 0; index < creators.length() && result.size() < limit; index++) {
                JSONObject row = creators.optJSONObject(index);
                if (row == null) continue;
                String service = firstJsonText(row, "service");
                String id = firstJsonText(row, "id", "creatorId", "creator_id", "user");
                String display = firstJsonText(row, "displayName", "display_name");
                String name = display.isEmpty() ? firstJsonText(row, "name", "username") : display;
                String username = firstJsonText(row, "username", "handle");
                if (username.isEmpty() && !display.isEmpty()) username = firstJsonText(row, "name");
                String alias = username.isEmpty() ? firstJsonText(row, "user", "name") : username;
                // Only accept the provider's canonical service/id path segments.
                if (!service.matches("[A-Za-z0-9_-]+") || !id.matches("[A-Za-z0-9_-]+")) continue;
                if (name.isEmpty()) name = id;
                if (!matchesCreatorQuery(query, name, id, alias)) continue;

                String url = config.baseUrl + "creators/" + urlToken(service) + "/" + urlToken(id);
                String image = creatorImageUrl(config, row, service, id);
                int postCount = firstJsonInt(
                        row,
                        "postCount",
                        "post_count",
                        "postsCount",
                        "posts_count",
                        "posts"
                );
                int dmCount = firstJsonInt(
                        row,
                        "dmCount",
                        "dm_count",
                        "dmsCount",
                        "dms_count",
                        "dms"
                );
                String key = service.toLowerCase(Locale.US) + ":" + id.toLowerCase(Locale.US);
                result.putIfAbsent(
                        key,
                        new Creator(service, id, name, url, image, postCount, dmCount,
                                creatorHeaderImage(config, row, service, id),
                                alias.isEmpty() ? name : alias, username)
                );
            }
            return new ArrayList<>(result.values());
        } catch (Exception error) {
            throw new IOException("OnlyHaven creator search API returned unreadable JSON", error);
        }
    }

    private boolean matchesCreatorQuery(String query, String name, String id, String alias) {
        String wanted = compactName(query);
        if (wanted.isEmpty()) return true;
        return CreatorNameMatcher.rank(name, query) != Integer.MAX_VALUE
                || CreatorNameMatcher.rank(alias, query) != Integer.MAX_VALUE
                || compactName(id).equals(wanted);
    }

    private String compactName(String value) {
        return clean(value).toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
    }

    static final class MediaPage {
        final List<NativeContentItem> items;
        final boolean hasNext;
        final boolean rawEmpty;

        MediaPage(List<NativeContentItem> items, boolean hasNext) {
            this(items, hasNext, false);
        }

        MediaPage(List<NativeContentItem> items, boolean hasNext, boolean rawEmpty) {
            this.items = items;
            this.hasNext = hasNext;
            this.rawEmpty = rawEmpty;
        }
    }

    List<NativeContentItem> fetchCreatorMedia(Context context, Creator creator, int page, int limit)
            throws IOException {
        int safeLimit = Math.max(1, limit);
        List<NativeContentItem> items = fetchCreatorMediaPage(context, creator, page, safeLimit).items;
        return items.size() <= safeLimit ? items : new ArrayList<>(items.subList(0, safeLimit));
    }

    MediaPage fetchCreatorMediaPage(Context context, Creator creator, int page, int limit)
            throws IOException {
        if (creator == null || creator.service.isEmpty() || creator.id.isEmpty()) {
            return new MediaPage(new ArrayList<>(), false);
        }
        SourceConfig.OnlyHaven config = config();
        if (!config.enabled) throw new IOException("OnlyHaven is temporarily unavailable");
        if (SystemClock.elapsedRealtime() < POSTS_RETRY_AT.get())
            throw new IOException("OnlyHaven HTTP 429 cooldown");

        int safePage = Math.max(1, page);
        int safeLimit = Math.max(1, limit);
        int offset = (safePage - 1) * safeLimit;
        String apiRoute = config.creatorPostsApiRoute
                .replace("{service}", urlToken(creator.service))
                .replace("{id}", urlToken(creator.id))
                .replace("{offset}", String.valueOf(offset))
                .replace("{limit}", String.valueOf(safeLimit));

        String route = config.creatorPageRoute
                .replace("{service}", urlToken(creator.service))
                .replace("{id}", urlToken(creator.id))
                .replace("{page}", String.valueOf(safePage));
        try {
            return loadPosts(config, creator, offset, safeLimit,
                    () -> fetchConfiguredText(context, config, config.baseUrl + apiRoute),
                    () -> fetchConfigured(context, config, config.baseUrl + route));
        } catch (IOException failure) {
            if (rateLimited(failure))
                POSTS_RETRY_AT.accumulateAndGet(SystemClock.elapsedRealtime() + POSTS_RATE_LIMIT_MS, Math::max);
            throw failure;
        }
    }

    interface PostsResponse<T> {
        T read() throws IOException;
    }

    MediaPage loadPosts(SourceConfig.OnlyHaven config, Creator creator, int offset, int limit,
            PostsResponse<String> api, PostsResponse<Document> html) throws IOException {
        try {
            return parsePosts(api.read(), config, creator, offset, limit);
        } catch (IOException apiFailure) {
            if (rateLimited(apiFailure)) throw apiFailure;
            try {
                MediaPage fallback = parseMedia(html.read(), config, creator, offset, limit);
                if (fallback != null) return fallback;
            } catch (IOException htmlFailure) {
                if (rateLimited(htmlFailure)) throw htmlFailure;
                apiFailure.addSuppressed(htmlFailure);
            }
            throw apiFailure;
        }
    }

    private static boolean rateLimited(IOException failure) {
        return failure instanceof HttpStatusException && ((HttpStatusException) failure).getStatusCode() == 429;
    }

    List<NativeContentItem> parseCreatorMediaJson(String body, SourceConfig.OnlyHaven config,
            Creator creator, int limit) throws IOException {
        return parsePosts(body, config, creator, 0, limit).items;
    }

    private MediaPage parsePosts(String body, SourceConfig.OnlyHaven config, Creator creator,
            int offset, int limit) throws IOException {
        try {
            JSONTokener tokener = new JSONTokener(body == null ? "" : body);
            Object root = tokener.nextValue();
            if (tokener.nextClean() != 0) throw new IOException("Trailing data in OnlyHaven posts");
            JSONObject envelope = root instanceof JSONObject ? (JSONObject) root : null;
            JSONArray posts = root instanceof JSONArray ? (JSONArray) root : null;
            if (envelope != null) {
                Object error = envelope.opt("error");
                JSONArray errors = envelope.optJSONArray("errors");
                if ((error != null && error != JSONObject.NULL && !Boolean.FALSE.equals(error))
                        || (!envelope.isNull("errors") && (errors == null || errors.length() > 0))
                        || !envelope.optBoolean("success", true)) {
                    throw new IOException("OnlyHaven posts response reported an error");
                }
                for (String key : new String[]{"posts", "items", "results", "data"}) {
                    posts = envelope.optJSONArray(key);
                    if (posts != null) break;
                }
            }
            if (posts == null) throw new IOException("OnlyHaven posts array missing");

            LinkedHashMap<String, NativeContentItem> items = new LinkedHashMap<>();
            for (int index = 0; index < posts.length(); index++) {
                JSONObject post = posts.optJSONObject(index);
                if (post == null) throw new IOException("Invalid OnlyHaven post record");
                if (!matchesPostOwner(post, creator)) continue;
                String title = firstJsonText(post, "title", "caption", "name");
                if (title.isEmpty()) title = creator.name.isEmpty() ? "OnlyHaven media" : creator.name;

                ArrayList<JSONObject> files = new ArrayList<>();
                addJsonObject(files, post.optJSONObject("file"));
                addJsonArray(files, post.optJSONArray("attachments"));
                addJsonArray(files, post.optJSONArray("files"));
                addJsonArray(files, post.optJSONArray("media"));

                GalleryPost metadata = GalleryPost.fromJson(post);
                for (JSONObject file : files) {
                    String candidate = mediaUrl(config, file);
                    boolean video = isDirectVideo(candidate);
                    if ((!video && !isDirectImage(candidate)) || !isHttpUrl(candidate)
                            || OnlyHavenMedia.isSiteAsset(candidate, config, creator)) continue;
                    String itemPreview = firstUseful(videoPreviewUrl(config, file),
                            video ? OnlyHavenMedia.videoArtwork(candidate, config) : candidate);
                    NativeContentItem item = new NativeContentItem(
                            video ? NativeContentItem.KIND_MEDIA : NativeContentItem.KIND_IMAGE,
                            title,
                            candidate,
                            itemPreview,
                            "",
                            creator.url,
                            "",
                            creator.service + " · OnlyHaven", creator.name
                    ).withGalleryPost(GalleryPost.fromJson(file).withParent(metadata, files.size() == 1));
                    items.putIfAbsent(OnlyHavenMedia.identity(candidate, config), item);
                }
            }
            int total = envelope == null ? -1 : envelope.optInt("total", -1);
            boolean hasNext = posts.length() > 0 && (total >= 0 ? offset + posts.length() < total
                    : envelope != null && envelope.has("hasNext") ? envelope.optBoolean("hasNext")
                    : posts.length() >= limit);
            return new MediaPage(new ArrayList<>(items.values()), hasNext, posts.length() == 0);
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("OnlyHaven posts API returned unreadable JSON", error);
        }
    }

    private boolean matchesPostOwner(JSONObject post, Creator creator) {
        String service = firstJsonText(post, "service");
        String owner = firstJsonText(post, "user", "userId", "user_id", "creatorId", "creator_id");
        return (service.isEmpty() || service.equalsIgnoreCase(creator.service))
                && (owner.isEmpty() || owner.equals(creator.id));
    }

    private boolean isHttpUrl(String url) {
        try {
            URI uri = new URI(url);
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (Exception ignored) {
            return false;
        }
    }

    private void addJsonObject(List<JSONObject> output, JSONObject value) {
        if (value != null) output.add(value);
    }

    private void addJsonArray(List<JSONObject> output, JSONArray values) {
        if (values == null) return;
        for (int index = 0; index < values.length(); index++) {
            JSONObject value = values.optJSONObject(index);
            if (value != null) output.add(value);
        }
    }

    private String firstJsonText(JSONObject object, String... keys) {
        for (String key : keys) {
            Object raw = object.opt(key);
            if (!(raw instanceof String) && !(raw instanceof Number)) continue;
            String value = clean(String.valueOf(raw));
            if (!value.isEmpty() && !"null".equalsIgnoreCase(value)) return value;
        }
        return "";
    }

    private String creatorImageUrl(
            SourceConfig.OnlyHaven config,
            JSONObject row,
            String service,
            String id
    ) {
        String direct = firstJsonText(row, "avatarUrl", "avatar_url", "imageUrl", "image_url");
        if (direct.startsWith("https://")) return direct;

        // avatarThumbhash is Base64 placeholder metadata, never a CDN asset key.
        // The provider serves creator portraits by service/id, like creator headers.
        String avatar = firstJsonText(row, "avatar");
        if (avatar.startsWith("https://")) return avatar;

        if (!clean(service).isEmpty() && !clean(id).isEmpty()) {
            return imageBase(config) + "creator/" + urlToken(service) + "/" +
                    urlToken(id) + "/avatar.webp";
        }
        return "";
    }

    String creatorHeaderUrl(Creator creator) {
        return creator == null ? "" : creator.headerImageUrl;
    }

    private String creatorHeaderImage(SourceConfig.OnlyHaven config, JSONObject row,
            String service, String id) {
        // ThumbHash is Base64 image metadata, not an asset path. Its presence is
        // evidence of a custom header; unknown/HTML-only records keep the avatar.
        String hash = firstJsonText(row, "headerThumbhash", "header_thumbhash");
        if (row.has("hasHeader") && !row.optBoolean("hasHeader")) return "";
        try {
            byte[] metadata = java.util.Base64.getDecoder().decode(hash);
            if (metadata.length < 12 || metadata.length > 64) return "";
        } catch (IllegalArgumentException invalid) { return ""; }
        return imageBase(config) + "creator/" + urlToken(service) + "/" + urlToken(id) + "/header.webp";
    }

    static boolean matchesHeaderCreator(String query, Creator creator) {
        return CreatorGalleryMatch.onlyHavenMatches(creator, query);
    }

    private String imageBase(SourceConfig.OnlyHaven config) {
        String base = clean(config.imageBaseUrl);
        if (base.isEmpty()) base = "https://img.cum.st/";
        return base.endsWith("/") ? base : base + "/";
    }

    private int firstJsonInt(JSONObject object, String... keys) {
        for (String key : keys) {
            Object raw = object.opt(key);
            if (raw instanceof Number) return Math.max(0, ((Number) raw).intValue());
            if (!(raw instanceof String)) continue;
            String value = clean(String.valueOf(raw)).replace(",", "");
            if (value.isEmpty()) continue;
            try {
                return Math.max(0, Integer.parseInt(value));
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    private String mediaUrl(SourceConfig.OnlyHaven config, JSONObject file) {
        if (file == null) return "";

        String direct = firstJsonText(file, "url", "src");
        if (direct.startsWith("https://")) return cleanUrl(direct);

        String storageKey = storageKey(file);
        String path = firstJsonText(file, "path");

        if (!storageKey.isEmpty()) {
            String variant = preferredVariant(file.optJSONArray("variants"));
            if (variant.isEmpty()) {
                String name = firstJsonText(file, "name", "originalFilename", "filename");
                String extension = extension(name);
                if (extension.isEmpty()) extension = extensionForMime(firstJsonText(file, "mimeType", "mime_type"));
                if (extension.isEmpty()) extension = "jpg";
                variant = "original." + extension;
            }
            return config.mediaBaseUrl + stripSlashes(storageKey) + "/" + stripSlashes(variant);
        }

        if (path.startsWith("https://")) return cleanUrl(path);
        if (!path.isEmpty()) {
            String normalized = path.startsWith("/") ? path : "/" + path;
            if (normalized.startsWith("/data/")) normalized = normalized.substring(5);
            return config.baseUrl + "data" + normalized;
        }
        return "";
    }

    String videoPreviewUrl(SourceConfig.OnlyHaven config, JSONObject file) {
        if (config == null || file == null) return "";
        String key = storageKey(file);
        if (key.isEmpty()) return "";
        return config.imageBaseUrl + "thumbnail/" + stripSlashes(key) + "/preview.webp";
    }

    private String storageKey(JSONObject file) {
        if (file == null) return "";
        String key = firstJsonText(file, "storageKey", "storage_key", "sha256", "id");
        String path = firstJsonText(file, "path");
        if (key.isEmpty() && path.matches("(?i)^[0-9a-f]{16,}$")) key = path;
        return stripSlashes(key);
    }

    private String preferredVariant(JSONArray variants) {
        if (variants == null || variants.length() == 0) return "";
        String first = "";
        for (int index = 0; index < variants.length(); index++) {
            Object raw = variants.opt(index);
            String name = "";
            if (raw instanceof JSONObject) {
                name = firstJsonText((JSONObject) raw, "name", "path", "filename");
            } else if (raw instanceof String) {
                name = clean((String) raw);
            }
            if (name.isEmpty()) continue;
            if (first.isEmpty()) first = name;
            if (name.toLowerCase(Locale.US).contains("original")) return name;
        }
        return first;
    }

    private String extension(String value) {
        String clean = value == null ? "" : value.trim();
        int query = clean.indexOf('?');
        if (query >= 0) clean = clean.substring(0, query);
        int dot = clean.lastIndexOf('.');
        if (dot < 0 || dot + 1 >= clean.length()) return "";
        String extension = clean.substring(dot + 1).toLowerCase(Locale.US);
        return extension.matches("[a-z0-9]{2,5}") ? extension : "";
    }

    private String extensionForMime(String mime) {
        String value = mime == null ? "" : mime.toLowerCase(Locale.US);
        if (value.contains("jpeg")) return "jpg";
        if (value.contains("png")) return "png";
        if (value.contains("gif")) return "gif";
        if (value.contains("webp")) return "webp";
        if (value.contains("avif")) return "avif";
        if (value.contains("mp4")) return "mp4";
        if (value.contains("webm")) return "webm";
        if (value.contains("quicktime")) return "mov";
        return "";
    }

    private String stripSlashes(String value) {
        String result = value == null ? "" : value.trim();
        while (result.startsWith("/")) result = result.substring(1);
        while (result.endsWith("/")) result = result.substring(0, result.length() - 1);
        return result;
    }

    CrazyShitRepository.StreamInfo resolvePlayable(Context context, String pageUrl)
            throws IOException {
        if (isDirectVideo(pageUrl)) {
            return new CrazyShitRepository.StreamInfo(pageUrl, BASE, "OnlyHaven");
        }
        SourceConfig.OnlyHaven config = config();
        if (!config.enabled) throw new IOException("OnlyHaven is temporarily unavailable");
        Document page = fetchConfigured(context, config, pageUrl);
        for (Element element : page.select(config.playableVideoSelector)) {
            String attr = element.hasAttr("src") ? "src" : "content";
            String candidate = absolute(element, attr, page.location());
            if (isDirectVideo(candidate)) {
                return new CrazyShitRepository.StreamInfo(candidate, pageUrl, clean(page.title()));
            }
        }
        String scriptMedia = scriptMedia(page, config, true);
        return scriptMedia.isEmpty()
                ? null
                : new CrazyShitRepository.StreamInfo(scriptMedia, pageUrl, clean(page.title()));
    }

    private void parseCreators(
            Document document,
            SourceConfig.OnlyHaven config,
            LinkedHashMap<String, Creator> output,
            int limit
    ) {
        for (Element link : document.select(config.creatorLinksSelector)) {
            String url = absolute(link, "href", document.location());
            Matcher matcher = config.creatorUrlPattern.matcher(url);
            if (!matcher.find() || matcher.groupCount() < 2) continue;
            String service = matcher.group(1);
            String id = matcher.group(2);
            Element scope = cardScope(link);
            String name = firstUseful(
                    link.attr("title"),
                    link.attr("aria-label"),
                    link.ownText(),
                    link.text(),
                    heading(scope),
                    id
            );
            String image = image(scope == null ? link : scope, document.location());
            String key = service.toLowerCase(Locale.US) + ":" + id;
            output.putIfAbsent(key, new Creator(service, id, name, url, image));
            if (output.size() >= limit) break;
        }
    }

    private MediaPage parseMedia(Document document, SourceConfig.OnlyHaven config, Creator creator,
            int offset, int limit) throws IOException {
        // The HTML fallback accepts structured posts scoped to this creator, or explicitly linked
        // post cards. Generic page scripts, images and surrounding profile markup are not evidence.
        for (Element script : document.select(
                "script[type=application/json][data-creator-posts][data-service][data-creator-id]")) {
            if (!creator.service.equalsIgnoreCase(script.attr("data-service"))
                    || !creator.id.equals(script.attr("data-creator-id"))) continue;
            return parsePosts(script.data(), config, creator, offset, limit);
        }

        LinkedHashMap<String, NativeContentItem> items = new LinkedHashMap<>();
        boolean verifiedPosts = false;
        String postCards = "article, [data-post-id], .post-card";
        for (Element card : document.select(postCards)) {
            for (Element link : card.select("a[href]")) {
                if (link.closest(postCards) != card) continue;
                String postUrl = absolute(link, "href", document.location());
                if (!isCreatorPostUrl(postUrl, config, creator)) continue;
                verifiedPosts = true;
                GalleryPost metadata = GalleryPost.fromCard(card);
                org.jsoup.select.Elements attachments = card.select(config.mediaLinksSelector);
                for (Element media : attachments) {
                    if (media.closest(postCards) != card) continue;
                    String attribute = media.hasAttr("href") ? "href" : "src";
                    String url = absolute(media, attribute, document.location());
                    boolean video = isDirectVideo(url);
                    boolean attachment = media.hasAttr("href")
                            || media.closest("[data-post-media], .post-media") != null
                            || !OnlyHavenMedia.identity(url, config).startsWith("url:");
                    if ((!video && (!attachment || !isDirectImage(url))) || !isHttpUrl(url)
                            || OnlyHavenMedia.isSiteAsset(url, config, creator)) continue;
                    NativeContentItem item = new NativeContentItem(
                            video ? NativeContentItem.KIND_MEDIA : NativeContentItem.KIND_IMAGE,
                            creator.name, url, video ? "" : url, "", creator.url, "",
                            creator.service + " · OnlyHaven", creator.name)
                            .withGalleryPost(GalleryPost.fromCard(media)
                                    .withParent(metadata, attachments.size() == 1));
                    items.putIfAbsent(OnlyHavenMedia.identity(url, config), item);
                }
                break;
            }
        }
        if (!verifiedPosts) return null;
        int nextPage = offset / limit + 2;
        boolean hasNext = document.select("a[rel=next][href]").stream().anyMatch(link -> {
            String url = absolute(link, "href", document.location());
            if (!OnlyHavenMedia.sameResource(url, creator.url)) return false;
            String query = URI.create(url).getRawQuery();
            return query != null && java.util.Arrays.asList(query.split("&")).contains("page=" + nextPage);
        });
        return new MediaPage(new ArrayList<>(items.values()), hasNext);
    }

    private boolean isCreatorPostUrl(String url, SourceConfig.OnlyHaven config, Creator creator) {
        try {
            URI uri = new URI(url);
            if (!OnlyHavenMedia.isSiteHost(uri.getHost(), config) || uri.getUserInfo() != null) return false;
            String creatorPath = urlToken(creator.service) + "/" + urlToken(creator.id);
            String path = uri.getRawPath().replaceFirst("/+$", "");
            return path.matches("/(?:creators/" + creatorPath + "/posts|posts/" + creatorPath
                    + "|" + urlToken(creator.service) + "/user/" + urlToken(creator.id)
                    + "/post)/[A-Za-z0-9_-]+");
        } catch (Exception ignored) {
            return false;
        }
    }

    private static final Pattern CREATOR_POST = Pattern.compile(
            "^/(?:creators/([A-Za-z0-9_-]+)/([A-Za-z0-9_-]+)/posts"
            + "|posts/([A-Za-z0-9_-]+)/([A-Za-z0-9_-]+)"
            + "|([A-Za-z0-9_-]+)/user/([A-Za-z0-9_-]+)/post)/[A-Za-z0-9_-]+/?$");

    /** Public post routes contain the provider's exact service and account IDs. */
    static String creatorProfileForPost(String url) {
        if (url == null || !isOnlyHavenUrl(url)) return "";
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null
                    || uri.getPort() != -1 || !OnlyHavenMedia.isSiteHost(uri.getHost(), OnlyHavenMedia.currentConfig()))
                return "";
            Matcher match = CREATOR_POST.matcher(uri.getRawPath());
            if (!match.matches()) return "";
            for (int i = 1; i <= 5; i += 2)
                if (match.group(i) != null) return "https://" + uri.getHost()
                        + "/creators/" + match.group(i) + "/" + match.group(i + 1);
        } catch (IllegalArgumentException ignored) { }
        return "";
    }

    private String scriptMedia(Document document, SourceConfig.OnlyHaven config, boolean videoOnly) {
        for (Element script : document.select("script")) {
            String body = script.data();
            if (body == null || body.isEmpty()) body = script.html();
            if (body == null || body.isEmpty()) continue;
            body = body.replace("\\/", "/").replace("&amp;", "&");
            Matcher matcher = config.scriptMediaUrlPattern.matcher(body);
            while (matcher.find()) {
                String candidate = cleanUrl(matcher.group());
                if (videoOnly ? isDirectVideo(candidate) : (isDirectVideo(candidate) || isDirectImage(candidate))) {
                    return candidate;
                }
            }
        }
        return "";
    }

    private String fetchConfiguredText(
            Context context,
            SourceConfig.OnlyHaven config,
            String requested
    ) throws IOException {
        IOException failure = null;
        for (String candidate : candidates(config, requested)) {
            for (int attempt = 0; attempt <= config.retryCount; attempt++) {
                try {
                    Connection connection = Jsoup.connect(candidate)
                            .userAgent(config.userAgent)
                            .referrer(config.refererOverride.isEmpty() ? config.baseUrl : config.refererOverride)
                            .timeout(config.requestTimeoutMs)
                            .maxBodySize(16 * 1024 * 1024)
                            .followRedirects(true)
                            .ignoreContentType(true)
                            .ignoreHttpErrors(false);
                    for (Map.Entry<String, String> header : config.requestHeaders.entrySet()) {
                        connection.header(header.getKey(), header.getValue());
                    }
                    connection.header("Accept", "application/json,text/plain,*/*;q=0.8");
                    try {
                        String cookies = CookieManager.getInstance().getCookie(candidate);
                        if (cookies != null && !cookies.trim().isEmpty()) connection.header("Cookie", cookies);
                    } catch (Exception ignored) {
                    }
                    // jsoup body() wraps a read failure in UncheckedIOException.
                    // readBody() keeps it checked so existing candidate/retry handling works.
                    String body = readCreatorApiBody(connection.execute());
                    if (body.toLowerCase(Locale.US).contains("<h1>site unavailable</h1>"))
                        throw new IOException("OnlyHaven upstream is unavailable");
                    return body;
                } catch (IOException error) {
                    if (rateLimited(error)) throw error;
                    failure = error;
                }
            }
        }
        throw failure == null ? new IOException("OnlyHaven API request failed") : failure;
    }

    static String readCreatorApiBody(Connection.Response response) throws IOException {
        return response.readBody();
    }

    private Document fetchConfigured(
            Context context,
            SourceConfig.OnlyHaven config,
            String requested
    ) throws IOException {
        IOException failure = null;
        for (String candidate : candidates(config, requested)) {
            for (int attempt = 0; attempt <= config.retryCount; attempt++) {
                try {
                    Connection connection = Jsoup.connect(candidate)
                            .userAgent(config.userAgent)
                            .referrer(config.refererOverride.isEmpty() ? config.baseUrl : config.refererOverride)
                            .timeout(config.requestTimeoutMs)
                            .maxBodySize(12 * 1024 * 1024)
                            .followRedirects(true)
                            .ignoreHttpErrors(false);
                    for (Map.Entry<String, String> header : config.requestHeaders.entrySet()) {
                        connection.header(header.getKey(), header.getValue());
                    }
                    try {
                        String cookies = CookieManager.getInstance().getCookie(candidate);
                        if (cookies != null && !cookies.trim().isEmpty()) connection.header("Cookie", cookies);
                    } catch (Exception ignored) {
                    }
                    return connection.get();
                } catch (IOException error) {
                    if (rateLimited(error)) throw error;
                    failure = error;
                }
            }
        }
        throw failure == null ? new IOException("OnlyHaven request failed") : failure;
    }

    private List<String> candidates(SourceConfig.OnlyHaven config, String requested) {
        ArrayList<String> values = new ArrayList<>();
        values.add(requested);
        if (!RemoteSourceConfigManager.snapshot().fallbacksEnabled) return values;
        try {
            URI requestedUri = new URI(requested);
            URI baseUri = new URI(config.baseUrl);
            if (!baseUri.getHost().equalsIgnoreCase(requestedUri.getHost())) return values;
            String suffix = requestedUri.getRawPath();
            if (requestedUri.getRawQuery() != null) suffix += "?" + requestedUri.getRawQuery();
            for (String fallback : config.fallbackDomains) {
                values.add(fallback + (suffix.startsWith("/") ? suffix.substring(1) : suffix));
            }
        } catch (Exception ignored) {
        }
        return values;
    }

    private SourceConfig.OnlyHaven config() {
        return RemoteSourceConfigManager.snapshot().onlyHaven;
    }

    private Element cardScope(Element element) {
        Element best = element;
        Element current = element;
        for (int depth = 0; depth < 6 && current != null; depth++) {
            current = current.parent();
            if (current == null) break;
            String text = clean(current.text());
            boolean visual = !current.select("img,video,source").isEmpty();
            boolean heading = !current.select("h1,h2,h3,h4,h5,.title,.name,.username").isEmpty();
            if ((visual || heading) && text.length() < 1800) {
                best = current;
                if (visual && heading) break;
            }
        }
        return best;
    }

    private String heading(Element scope) {
        if (scope == null) return "";
        Element heading = scope.selectFirst("h1,h2,h3,h4,h5,.title,.name,.username");
        return heading == null ? "" : clean(heading.text());
    }

    private String image(Element root, String base) {
        if (root == null) return "";
        for (Element element : root.select("img[src],img[data-src],video[poster],meta[property=og:image][content]")) {
            String attr = element.hasAttr("poster") ? "poster"
                    : element.hasAttr("data-src") ? "data-src"
                    : element.hasAttr("src") ? "src" : "content";
            String candidate = absolute(element, attr, base);
            if (isDirectImage(candidate)) return candidate;
        }
        return "";
    }

    private String firstUseful(String... values) {
        for (String value : values) {
            String candidate = clean(value);
            if (!candidate.isEmpty() && candidate.length() <= 180) return candidate;
        }
        return "";
    }

    private String absolute(Element element, String attr, String base) {
        if (element == null || !element.hasAttr(attr)) return "";
        String value = element.absUrl(attr);
        if (!value.isEmpty()) return cleanUrl(value);
        return absolute(base, element.attr(attr));
    }

    private String absolute(String base, String value) {
        String clean = cleanUrl(value);
        if (clean.isEmpty()) return "";
        try {
            return new URI(base).resolve(clean).toASCIIString();
        } catch (Exception ignored) {
            return clean;
        }
    }

    private String urlToken(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (Exception ignored) {
            return value;
        }
    }

    /** Public storage keys returned by the directory API can identify a photo or clip directly. */
    static boolean isShareableMedia(String url, boolean video) {
        if (url == null || !url.matches("https://(?:cdn[.]cum[.]st/media|(?:www[.])?cum[.]st/data)/[^?#]+")) {
            return false;
        }
        return video ? url.toLowerCase(Locale.ROOT).matches(".*[.](mp4|webm|m4v)$")
                : isDirectImageUrl(url);
    }

    static String shareArtwork(NativeContentItem item) {
        if (!item.isVideo()) return item.imageUrl;
        // Older listings could use an adjacent photo as the video artwork.
        String[] path = item.url.split("/");
        if (path.length < 6 || !"media".equals(path[3])) return "";
        return item.imageUrl.equals("https://img.cum.st/thumbnail/" + path[4] + "/preview.webp")
                ? item.imageUrl : "";
    }

    CrazyShitRepository.StreamInfo resolveSharedMedia(String url, boolean video, String title) {
        SourceConfig.OnlyHaven source = config();
        if (!source.enabled || !isShareableMedia(url, video)) return null;
        return new CrazyShitRepository.StreamInfo(url, url, title, source.baseUrl);
    }

    static boolean isShareableProfile(String url) {
        return isOnlyHavenUrl(url) && url.matches("https://(?:www[.])?cum[.]st/creators/[^/]+/[^/]+/?");
    }

    static boolean isOnlyHavenUrl(String url) {
        try {
            String host = new URI(url == null ? "" : url).getHost();
            return host != null && (host.equalsIgnoreCase("cum.st") ||
                    host.toLowerCase(Locale.US).endsWith(".cum.st"));
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isDirectVideo(String url) {
        return cleanStatic(url).toLowerCase(Locale.US)
                .matches(".*\\.(?:mp4|m3u8|mpd|webm|m4v)(?:\\?.*)?$");
    }

    static boolean isDirectImageUrl(String url) {
        return cleanStatic(url).toLowerCase(Locale.US)
                .matches(".*\\.(?:jpg|jpeg|png|webp|gif|avif)(?:\\?.*)?$");
    }

    private static boolean isDirectImage(String url) {
        return isDirectImageUrl(url);
    }

    private String clean(String value) {
        return cleanStatic(value);
    }

    private String cleanUrl(String value) {
        return cleanStatic(value).replace("&amp;", "&").replace("\\/", "/");
    }

    private static String cleanStatic(String value) {
        return value == null ? "" : value.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }
}
