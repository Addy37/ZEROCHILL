package com.webapp.crazyshit;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class FapelloRepositoryTest {
    private final FapelloRepository repository = new FapelloRepository();

    @Test public void truncatedCreatorPageStaysOnCheckedFallbackPath() throws IOException {
        java.net.SocketTimeoutException timeout = new java.net.SocketTimeoutException("read interrupted");
        org.jsoup.Connection.Response response = (org.jsoup.Connection.Response) java.lang.reflect.Proxy.newProxyInstance(
                org.jsoup.Connection.Response.class.getClassLoader(),
                new Class<?>[]{org.jsoup.Connection.Response.class}, (proxy, method, args) -> {
                    if ("readBody".equals(method.getName())) throw timeout;
                    throw new AssertionError(method.getName());
                });
        try {
            FapelloRepository.readResponseBody(response, FapelloRepository.BASE);
            fail("Expected a checked timeout");
        } catch (java.net.SocketTimeoutException expected) {
            assertEquals(timeout, expected);
        }
    }

    @Test public void duplicateWeeklyClipKeepsCreatorEvenWhenFirstEntryHasThumbnail() {
        String video = "https://fapello.com/video/week/31142429/";
        String html = "<div><a href='" + video + "'><img src='/preview.jpg'></a></div>"
                + "<div><a href='/carrotsoki-2/' title='CarrotSoki'>CarrotSoki</a>"
                + "<a href='" + video + "'>Video</a></div>"
                + "<a href='/other-profile/'>Another creator outside the cards</a>";
        List<NativeContentItem> items = repository.parsePopularVideos(Jsoup.parse(html, FapelloRepository.BASE),
                FapelloRepository.BASE);
        assertEquals(1, items.size());
        assertEquals("https://fapello.com/preview.jpg", items.get(0).imageUrl);
        assertEquals("CarrotSoki", items.get(0).uploader);
        assertEquals("https://fapello.com/carrotsoki-2/", items.get(0).searchQuery);
    }

    @Test public void richerThumbnailDuplicateDoesNotEraseEarlierCreatorProfile() {
        String video = "https://fapello.com/video/week/31142429/";
        String html = "<div><a href='/carrotsoki-2/' title='CarrotSoki'>CarrotSoki</a>"
                + "<a href='" + video + "'>Video</a></div>"
                + "<div><a href='" + video + "'><img src='/preview.jpg'></a></div>"
                + "<a href='/other-profile/'>Another creator outside the cards</a>";
        NativeContentItem item = repository.parsePopularVideos(Jsoup.parse(html, FapelloRepository.BASE),
                FapelloRepository.BASE).get(0);
        assertEquals("https://fapello.com/preview.jpg", item.imageUrl);
        assertEquals("CarrotSoki", item.uploader);
        assertEquals("https://fapello.com/carrotsoki-2/", item.searchQuery);
    }

    @Test public void liveCarrotSokiResultThirtyOneIsMatchedBeforeDisplayLimit() throws Exception {
        String body = fixture("search-carrotsoki-window.json");
        assertEquals("CarrotSoki", repository.parseSearchResponse(body).get(30).name);
        int[] calls = {0};
        List<FapelloRepository.Model> found = repository.searchMatchingModels("CarrotSoki", 8,
                (offset, size) -> {
                    assertEquals(0, offset);
                    assertEquals(40, size);
                    calls[0]++;
                    return body;
                });
        assertEquals(1, calls[0]);
        assertEquals(1, found.size());
        assertEquals("CarrotSoki", found.get(0).name);
        assertEquals("https://fapello.com/carrotsoki-2/", found.get(0).url);
    }

    @Test public void creatorSearchCanContinuePastAFuzzyWindowWithinItsBound() throws Exception {
        java.util.ArrayList<Integer> offsets = new java.util.ArrayList<>();
        List<FapelloRepository.Model> found = repository.searchMatchingModels("Later Creator", 8,
                (offset, size) -> {
                    offsets.add(offset);
                    if (offset == 0) return fixture("search-carrotsoki-window.json");
                    return "{\"results\":[{\"name\":\"Later Creator\",\"url\":\"https://fapello.com/later-creator/\"}],\"has_more\":true}";
                });
        assertEquals(java.util.Arrays.asList(0, 40), offsets);
        assertEquals("Later Creator", found.get(0).name);
    }

    @Test public void boundedUnmatchedSearchCannotClaimACompleteEmptyResult() throws Exception {
        int[] calls = {0};
        try {
            repository.searchMatchingModels("No Related Name", 8, (offset, size) -> {
                calls[0]++;
                return fixture("search-carrotsoki-window.json");
            });
            fail("More source results remain outside the bounded search");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("incomplete"));
        }
        assertEquals(3, calls[0]);
    }

    @Test public void confirmedMatchesRemainUsableIfALaterSearchWindowFails() throws Exception {
        List<FapelloRepository.Model> found = repository.searchMatchingModels("carrot", 8, (offset, size) -> {
            if (offset == 0) return fixture("search-carrotsoki-window.json");
            throw new IOException("later request unavailable");
        });
        assertTrue(found.stream().anyMatch(model -> model.name.equals("CarrotSoki")));
        assertTrue(found.stream().allMatch(model -> CreatorNameMatcher.rank(model.name, "carrot") != Integer.MAX_VALUE));
    }

    @Test public void searchWindowsUseConfiguredOffsetAndKeepExplicitEmptyResponsesValid() throws Exception {
        String url = FapelloRepository.searchUrl("CarrotSoki", 40, 40);
        assertTrue(url.contains("limit=40"));
        assertTrue(url.contains("offset=40"));
        int[] calls = {0};
        assertTrue(repository.searchMatchingModels("Nobody", 8, (offset, size) -> {
            calls[0]++;
            return "{\"results\":[],\"has_more\":false}";
        }).isEmpty());
        assertEquals(1, calls[0]);
    }

    @Test public void spacedHandleRetriesCompactSourceQueryAfterUnrelatedResults() throws Exception {
        java.util.ArrayList<String> queries = new java.util.ArrayList<>();
        List<FapelloRepository.Model> found = repository.searchModelsWithQueryFallback("Carrot Soki", 8,
                (query, offset, size) -> {
                    queries.add(query);
                    if (query.equals("Carrot Soki")) return "{\"results\":[{\"name\":\"Sasha_candy\","
                            + "\"url\":\"https://fapello.com/sasha-candy/\"}],\"has_more\":false}";
                    return fixture("search-carrotsoki-window.json");
                }, null);
        assertEquals(java.util.Arrays.asList("Carrot Soki", "CarrotSoki"), queries);
        assertEquals("CarrotSoki", found.get(0).name);
    }

    @Test public void exactNameNeedsNoCompactQueryRetry() throws Exception {
        int[] queries = {0};
        List<FapelloRepository.Model> found = repository.searchModelsWithQueryFallback("Sample Creator", 8,
                (query, offset, size) -> { queries[0]++; return fixture("search.json"); }, null);
        assertFalse(found.isEmpty());
        assertEquals(1, queries[0]);
    }

    @Test public void replacedNumberedRouteFindsExactHandleAndSkipsTheRetiredUrl() throws Exception {
        FapelloRepository repository = new FapelloRepository();
        FapelloRepository.Model stale = new FapelloRepository.Model(
                "Haesicks", "https://fapello.com/haesicks-2/", "");
        FapelloRepository.Model recovered = repository.findReplacementProfile(stale, (query, offset, limit) -> {
            assertEquals("haesicks", query);
            assertEquals(0, offset);
            assertEquals(8, limit);
            return "{\"results\":["
                    + "{\"name\":\"Haesicks\",\"url\":\"/haesicks-2/\",\"username\":\"haesicks\"},"
                    + "{\"name\":\"Haesicks archive\",\"url\":\"/haesicks-archive/\"},"
                    + "{\"name\":\"Haesicks\",\"url\":\"/haesicks/\"}]}";
        }, null);

        assertEquals("https://fapello.com/haesicks/", recovered.url);
    }

    @Test public void staleProfileRecoveryRequiresHandleEvidenceAndRejectsAmbiguity() throws Exception {
        FapelloRepository repository = new FapelloRepository();
        FapelloRepository.Model stale = new FapelloRepository.Model(
                "Fixture", "https://fapello.com/fixture-2/", "");
        assertNull(repository.findReplacementProfile(stale, (query, offset, limit) ->
                "{\"results\":[{\"name\":\"Fixture\",\"url\":\"/wrong-person/\"}]}", null));
        assertNull(repository.findReplacementProfile(stale, (query, offset, limit) ->
                "{\"results\":[{\"name\":\"Fixture\",\"url\":\"/fixture/\"},"
                        + "{\"name\":\"Another Fixture\",\"url\":\"/other/\",\"username\":\"fixture\"}]}",
                null));
        assertEquals("different-handle", FapelloRepository.galleryHandle(
                new FapelloRepository.Model("Fixture", "https://fapello.com/different-handle/", "")));
        assertEquals("fixture-2", FapelloRepository.galleryHandle(
                new FapelloRepository.Model("Fixture", "https://fapello.com/fixture-2/", "",
                        "fixture-2", "")));
    }

    private static Document aliasProfile(String canonical, String heading, String aliases) {
        return Jsoup.parse("<link rel='canonical' href='" + canonical + "'>"
                + "<h2>" + heading + "</h2><p class='font-semibold'>" + aliases + "</p>",
                FapelloRepository.BASE);
    }

    @Test public void sourceAliasIsVerifiedWithoutChangingCreatorIdentity() throws Exception {
        int[] profiles = {0};
        List<FapelloRepository.Model> found = repository.searchMatchingModels("sofiavictoria_iris", 8,
                (offset, size) -> "{\"results\":[{\"name\":\"CarrotSoki\","
                        + "\"url\":\"https://fapello.com/carrotsoki-2/\"}],\"has_more\":false}",
                model -> {
                    profiles[0]++;
                    return aliasProfile(model.url, model.name, "Sofia Victoria, sofiavictoria_iris");
                });
        assertEquals(1, profiles[0]);
        assertEquals("CarrotSoki", found.get(0).name);
        assertEquals("https://fapello.com/carrotsoki-2/", found.get(0).url);
    }

    @Test public void aliasVerificationRejectsWrongProfilesAndUnrelatedPageText() {
        FapelloRepository.Model model = new FapelloRepository.Model("CarrotSoki",
                "https://fapello.com/carrotsoki-2/", "");
        assertFalse(FapelloRepository.profileConfirmsAlias(aliasProfile("https://fapello.com/other/",
                model.name, "sofiavictoria_iris"), model, "sofiavictoria_iris"));
        assertFalse(FapelloRepository.profileConfirmsAlias(aliasProfile(model.url,
                "Other Creator", "sofiavictoria_iris"), model, "sofiavictoria_iris"));
        Document unrelated = aliasProfile(model.url, model.name, "Other Handle");
        unrelated.body().append("<p>sofiavictoria_iris</p>");
        assertFalse(FapelloRepository.profileConfirmsAlias(unrelated, model, "sofiavictoria_iris"));
        assertFalse(FapelloRepository.profileConfirmsAlias(aliasProfile(model.url, model.name,
                "sofiavictoria_iris"), model, "sofia"));
        assertFalse(FapelloRepository.profileConfirmsAlias(aliasProfile(model.url, model.name,
                "sofiavictoria_iris"), model, "sofiavictoria.iris"));
    }

    @Test public void galleryMatchesUsernameEvenWhenTheDisplayNameDiffers() throws Exception {
        String body = "{\"results\":["
                + "{\"name\":\"Rynkerbelle Archive\",\"url\":\"https://fapello.com/rynkerbelle-archive/\"},"
                + "{\"displayName\":\"ryn! >_<\",\"username\":\"rynkerbelle\","
                + "\"url\":\"https://fapello.com/profile-123/\"}]}";
        List<FapelloRepository.Model> found = repository.searchModelsWithQueryFallback("rynkerbelle", 4,
                (query, offset, size) -> body, model -> {
                    fail("An explicit username needs no profile lookup");
                    return null;
                }, true);
        assertEquals(1, found.size());
        assertEquals("ryn! >_<", found.get(0).name);
        assertEquals("https://fapello.com/profile-123/", found.get(0).url);
    }

    @Test public void galleryPreservesVerifiedProfileAliasInPresenceOfPartialSearchHit() throws Exception {
        String body = "{\"results\":["
                + "{\"name\":\"Rynkerbelle Archive\",\"url\":\"https://fapello.com/rynkerbelle-archive/\"},"
                + "{\"name\":\"ryn! >_<\",\"url\":\"https://fapello.com/profile-123/\"}],\"has_more\":false}";
        List<FapelloRepository.Model> found = repository.searchModelsWithQueryFallback("rynkerbelle", 4,
                (query, offset, size) -> body,
                model -> {
                    if (model.url.contains("-archive")) throw new IOException("Unrelated profile unavailable");
                    return aliasProfile(model.url, model.name, "rynkerbelle");
                }, true);
        assertEquals(1, found.size());
        assertEquals("rynkerbelle", found.get(0).verifiedAlias);
        assertTrue(CreatorGalleryMatch.fapelloMatches(found.get(0), "rynkerbelle"));
        assertTrue(repository.searchModelsWithQueryFallback("rynkerbelle", 4,
                (query, offset, size) -> body, null, true).isEmpty());
    }

    @Test public void sameDisplayNameOnDifferentUrlsIsAmbiguousEvenWithOneRequestedResult() throws Exception {
        String body = "{\"results\":["
                + "{\"name\":\"Shared Name\",\"url\":\"https://fapello.com/first-profile/\"},"
                + "{\"name\":\"Shared Name\",\"url\":\"https://fapello.com/second-profile/\"}]}";
        assertTrue(repository.searchModelsWithQueryFallback("Shared Name", 1,
                (query, offset, size) -> body, null, true).isEmpty());
    }

    @Test public void namedSearchAndBroadFuzzyResultsNeverFetchAliasProfiles() throws Exception {
        int[] profiles = {0};
        FapelloRepository.SearchProfileFetcher unexpected = model -> {
            profiles[0]++;
            throw new IOException("No alias profile should be needed");
        };
        repository.searchMatchingModels("CarrotSoki", 8,
                (offset, size) -> fixture("search-carrotsoki-window.json"), unexpected);
        try {
            repository.searchMatchingModels("unrelated handle", 8,
                    (offset, size) -> fixture("search-carrotsoki-window.json"), unexpected);
            fail("Broad incomplete result set must not be reported as empty");
        } catch (IOException expected) { }
        assertEquals(0, profiles[0]);
    }

    @Test public void searchParsingReturnsCanonicalDeduplicatedCreators() throws Exception {
        List<FapelloRepository.Model> models = repository.parseSearchResponse(fixture("search.json"));
        assertEquals(2, models.size());
        assertEquals("Sample Creator", models.get(0).name);
        assertEquals("https://fapello.com/sample-creator/", models.get(0).url);
        assertEquals("https://cdn.fapello.com/content/sample/avatar_300px.webp", models.get(0).imageUrl);
        assertEquals("Second Sample", models.get(1).name);
        assertEquals("https://fapello.com/second-sample/", models.get(1).url);
    }

    @Test public void sourceHtmlEntitiesBecomeReadableCreatorNames() throws Exception {
        String json = "{\"results\":[{\"name\":\"Taliya &Amp; Gustavo\","
                + "\"url\":\"https://fapello.com/taliya-gustavo/\"}]}";
        assertEquals("Taliya & Gustavo", repository.parseSearchResponse(json).get(0).name);
    }

    @Test public void creatorParsingExtractsImagesVideosLazyUrlsAndPagination() throws Exception {
        FapelloRepository.Model model = model();
        String endpoint = FapelloRepository.modelProfilePageUrl(model.url, 1);
        FapelloRepository.MediaPage page = repository.parseModelMedia(
                document("creator-page.html", endpoint), model, 1, endpoint);
        assertEquals(2, page.items.size());
        assertTrue(page.hasNext);
        assertEquals("https://fapello.com/sample-creator/page-2/", page.nextPageUrl);

        NativeContentItem image = page.items.get(0);
        assertTrue(image.isImage());
        assertEquals("https://fapello.com/sample-creator/1001/", image.url);
        assertEquals("https://cdn.fapello.com/content/sample/photo_300px.webp", image.imageUrl);

        NativeContentItem video = page.items.get(1);
        assertTrue(video.isVideo());
        assertEquals("https://fapello.com/video/new/1002/", video.url);
        assertEquals("https://fapello.com/content/sample/poster.webp", video.imageUrl);
    }

    @Test public void listingClocksAndStructuredMetadataStayWithTheCorrectVideo() throws Exception {
        String endpoint = FapelloRepository.modelMediaUrl(model().url, 1);
        String listing = """
                <a href="/video/week/1814/" data-duration="0:42" data-category="Studio">
                    <time datetime="2025-09-03T02:03:04Z"></time><span class="tag">Painting</span>
                </a>
                <a href="/video/week/1815/"><img src="/content/sample/thumb.jpg"></a>
                <script type="application/ld+json">
                    {"@type":"VideoObject","url":"https://fapello.com/video/week/1815/",
                    "duration":"PT1M1S","uploadDate":"2025-09-04","keywords":"study"}
                </script>
                """;
        List<NativeContentItem> items = repository.parseModelMedia(
                Jsoup.parse(listing, endpoint), model(), 1, endpoint).items;
        assertEquals(2, items.size());
        assertEquals("0:42", GalleryDuration.label(items.get(0)));
        assertEquals("1:01", GalleryDuration.label(items.get(1)));
        assertTrue(items.get(0).publishedAtMillis > 0);
        assertTrue(items.get(1).publishedAtMillis > items.get(0).publishedAtMillis);
        assertTrue(new CreatorGalleryFilter("studio #painting", 0).matches(items.get(0)));
        assertFalse(new CreatorGalleryFilter("#painting", 0).matches(items.get(1)));
        assertTrue(new CreatorGalleryFilter("study", 0).matches(items.get(1)));
    }

    @Test public void currentAjaxCardsPreservePostsPreviewsAndVideoType() throws Exception {
        String endpoint = FapelloRepository.modelMediaUrl(model().url, 1);
        FapelloRepository.MediaPage page = repository.parseModelMedia(
                document("creator-ajax.html", endpoint), model(), 1, endpoint);
        assertEquals(2, page.items.size());
        assertTrue(page.items.get(0).isImage());
        assertEquals("https://fapello.com/sample-creator/1815/", page.items.get(0).url);
        assertEquals(
                "https://fapello.com/content/s/a/sample-creator/100000/sample-creator_1815_300px.jpg",
                page.items.get(0).imageUrl
        );
        assertTrue(page.items.get(1).isVideo());
        assertEquals("https://fapello.com/video/week/1814/", page.items.get(1).url);
    }

    @Test public void fullImageResolutionPrefersOriginalSizedUrl() throws Exception {
        CrazyShitRepository.StreamInfo stream = repository.parsePlayable(
                document("post-image.html", "https://fapello.com/sample-creator/1001/"),
                "https://fapello.com/sample-creator/1001/"
        );
        assertEquals("https://cdn.fapello.com/content/sample/photo.jpg", stream.mediaUrl);
    }

    @Test public void galleryThumbnailCanPointDirectlyToOriginalWithoutPostPage() {
        assertEquals(
                "https://fapello.com/content/s/a/sample-creator/100000/sample-creator_1815.jpg",
                FapelloRepository.originalUrlFromPreview(
                        "https://fapello.com/content/s/a/sample-creator/100000/sample-creator_1815_300px.jpg")
        );
        assertEquals(
                "https://cdn.fapello.com/content/sample/photo.webp",
                FapelloRepository.originalUrlFromPreview(
                        "https://cdn.fapello.com/content/sample/photo_300px.webp")
        );
        assertEquals("", FapelloRepository.originalUrlFromPreview(
                "https://cdn.fapello.com/content/sample/photo.webp"));
    }

    @Test public void videoResolutionUsesPlayableSourceInsteadOfPoster() throws Exception {
        CrazyShitRepository.StreamInfo stream = repository.parsePlayable(
                document("post-video.html", "https://fapello.com/video/new/1002/"),
                "https://fapello.com/video/new/1002/"
        );
        assertEquals("https://video.fapello.com/content/sample/clip.mp4", stream.mediaUrl);
        assertFalse(stream.mediaUrl.contains("poster"));
    }

    @Test public void relativeAndProtocolRelativeUrlsResolveAgainstTheCurrentPage() {
        assertEquals(
                "https://fapello.com/sample-creator/page-2/",
                FapelloRepository.normalizeUrl("page-2/", "https://fapello.com/sample-creator/")
        );
        assertEquals(
                "https://cdn.fapello.com/content/sample/photo.webp",
                FapelloRepository.normalizeUrl("//cdn.fapello.com/content/sample/photo.webp", FapelloRepository.BASE)
        );
        assertEquals("", FapelloRepository.normalizeUrl("javascript:alert(1)", FapelloRepository.BASE));
    }

    @Test public void creatorPaginationUsesCurrentAjaxAndPublicRoutes() throws Exception {
        assertEquals(
                "https://fapello.com/ajax/model/sample-creator/page-1/",
                FapelloRepository.modelMediaUrl("https://fapello.com/sample-creator/", 1)
        );
        assertEquals(
                "https://fapello.com/ajax/model/sample-creator/page-3/",
                FapelloRepository.modelMediaUrl("https://fapello.com/sample-creator/", 3)
        );
        assertEquals(
                "https://fapello.com/sample-creator/",
                FapelloRepository.modelProfilePageUrl("https://fapello.com/sample-creator/", 1)
        );
        assertEquals(
                "https://fapello.com/sample-creator/page-3/",
                FapelloRepository.modelProfilePageUrl("https://fapello.com/sample-creator/", 3)
        );
    }

    @Test public void ajaxPaginationContinuesOnlyForFullPages() throws Exception {
        StringBuilder full = new StringBuilder();
        for (int id = 1; id <= 30; id++) {
            full.append("<a href='/sample-creator/").append(id).append("/'>")
                    .append("<img src='/content/sample-creator/photo_")
                    .append(id).append("_300px.jpg'></a>");
        }
        String firstUrl = FapelloRepository.modelMediaUrl(model().url, 1);
        FapelloRepository.MediaPage first = repository.parseModelMedia(
                Jsoup.parse(full.toString(), firstUrl), model(), 1, firstUrl);
        assertEquals(30, first.items.size());
        assertTrue(first.hasNext);
        assertEquals(FapelloRepository.modelMediaUrl(model().url, 2), first.nextPageUrl);

        String lastUrl = FapelloRepository.modelMediaUrl(model().url, 2);
        FapelloRepository.MediaPage last = repository.parseModelMedia(
                Jsoup.parse(full.substring(0, full.indexOf("</a>") + 4), lastUrl),
                model(), 2, lastUrl);
        assertEquals(1, last.items.size());
        assertFalse(last.hasNext);
    }

    @Test public void emptyCreatorIsDifferentFromParserFailure() throws Exception {
        FapelloRepository.MediaPage empty = repository.parseModelMedia(
                document("empty-creator.html", model().url), model(), 1, model().url);
        assertTrue(empty.items.isEmpty());
        assertFalse(empty.hasNext);

        FapelloRepository.MediaPage malformed = repository.parseModelMedia(
                document("malformed.html", model().url), model(), 1, model().url);
        assertTrue(malformed.items.isEmpty());
        assertFalse(malformed.hasNext);
        repository.validateParsedModelPage(
                document("empty-creator.html", model().url), empty, 1);
        try {
            repository.validateParsedModelPage(
                    document("malformed.html", model().url), malformed, 1);
            fail("Expected parser failure");
        } catch (FapelloSourceException error) {
            assertEquals(FapelloSourceException.Reason.PARSER, error.reason);
        }
    }

    @Test public void malformedSearchResponseHasTypedFailure() throws Exception {
        try {
            repository.parseSearchResponse(fixture("malformed.html"));
            fail("Expected malformed response");
        } catch (FapelloSourceException error) {
            assertEquals(FapelloSourceException.Reason.MALFORMED, error.reason);
        }
    }

    @Test public void cloudflareAndHttpFailuresAreClassified() throws Exception {
        try {
            FapelloRepository.validateResponse(
                    403, "text/html", "cloudflare", "sample-ray", fixture("blocked.html"), false);
            fail("Expected blocked response");
        } catch (FapelloSourceException error) {
            assertEquals(FapelloSourceException.Reason.BLOCKED, error.reason);
        }

        assertReason(429, FapelloSourceException.Reason.RATE_LIMITED);
        assertReason(404, FapelloSourceException.Reason.NOT_FOUND);
        assertReason(500, FapelloSourceException.Reason.HTTP);
    }

    @Test public void duplicateMediaCardsCollapseToOneEntry() throws Exception {
        FapelloRepository.MediaPage page = repository.parseModelMedia(
                document("creator-page.html", model().url), model(), 1, model().url);
        long images = page.items.stream()
                .filter(item -> item.url.contains("/sample-creator/1001"))
                .count();
        assertEquals(1L, images);
    }

    @Test public void creatorListingsIgnoreNavigationAndEditorialPages() throws Exception {
        String endpoint = FapelloRepository.listingUrl(FapelloRepository.LIST_HOT, 1);
        List<FapelloRepository.Model> models = repository.parseModelListing(
                document("creator-listing.html", endpoint), endpoint);

        assertEquals(2, models.size());
        assertEquals("Britney Spears", models.get(0).name);
        assertEquals("https://fapello.com/britney-spears-1/", models.get(0).url);
        assertEquals("Anya Taylor-Joy", models.get(1).name);
        assertEquals("https://fapello.com/anya-taylor-joy/", models.get(1).url);
    }

    @Test public void utilityRoutesAreNeverAcceptedAsCreatorProfiles() {
        for (String slug : new String[]{
                "upload", "daily-search-ranking", "posts", "2257", "what-is-fapello"
        }) {
            assertFalse(slug, FapelloRepository.isModelUrl("https://fapello.com/" + slug + "/"));
        }
        assertTrue(FapelloRepository.isModelUrl("https://fapello.com/anya-taylor-joy/"));
    }

    private void assertReason(int status, FapelloSourceException.Reason reason) throws Exception {
        try {
            FapelloRepository.validateResponse(status, "text/html", "origin", "", "response", false);
            fail("Expected HTTP failure");
        } catch (FapelloSourceException error) {
            assertEquals(reason, error.reason);
        }
    }

    private FapelloRepository.Model model() {
        return new FapelloRepository.Model(
                "Sample Creator", "https://fapello.com/sample-creator/", "");
    }

    private Document document(String name, String base) throws Exception {
        return Jsoup.parse(fixture(name), base);
    }

    private String fixture(String name) throws IOException {
        try (InputStream input = getClass().getResourceAsStream("/fapello/" + name)) {
            if (input == null) throw new IOException("Missing fixture " + name);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
