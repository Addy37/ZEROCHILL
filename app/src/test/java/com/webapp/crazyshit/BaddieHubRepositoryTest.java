package com.webapp.crazyshit;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class BaddieHubRepositoryTest {
    private static BaddieHubRepository.Resolved player(String html) {
        return BaddieHubRepository.parsePlayer(
                org.jsoup.Jsoup.parse(html, "https://baddiehub.com/sample/"),
                SourceConfig.defaultBaddieHub());
    }

    private static String inline(String markup) {
        return "<div class='video-player'><div class='responsive-player'><iframe srcdoc=\""
                + org.jsoup.nodes.Entities.escape(markup) + "\"></iframe></div></div>";
    }

    @Test public void currentInlinePlayerPreservesVideoQueryAndPoster() {
        var result = player("<h1>Sample</h1>" + inline(
                "<video controls poster='/poster.jpg'><source type='video/mp4' "
                + "src='https://cdn.baddiehub.com/movie.mp4?token=a%2Bb&amp;v=1'></video>"));
        assertEquals("Sample", result.title);
        assertEquals("https://cdn.baddiehub.com/movie.mp4?token=a%2Bb&v=1", result.mediaUrl);
        assertEquals("https://baddiehub.com/poster.jpg", result.posterUrl);
    }

    @Test public void inlinePlayerSkipsAdsUnsupportedSourcesAndUntrustedUrls() {
        String unrelated = "<iframe srcdoc=\"<video src='/ad.mp4'></video>\"></iframe>";
        String rejected = inline("<source src='/sound.mp4'><video>"
                + "<source src='https://cdn.baddiehub.com.other.example/a.mp4'>"
                + "<source src='https://untrusted@cdn.baddiehub.com/a.mp4'>"
                + "<source src='http://cdn.baddiehub.com/a.mp4'>"
                + "<source src='file:///tmp/a.mp4'><source src='/a.jpg'></video>");
        assertEquals("", player(unrelated + rejected).mediaUrl);
        var result = player(unrelated + rejected + inline(
                "<video src='//cdn.baddiehub.com/next.mp4' poster='https://outside.example/p.jpg'></video>"));
        assertEquals("https://cdn.baddiehub.com/next.mp4", result.mediaUrl);
        assertEquals("", result.posterUrl);
    }

    @Test public void mediaTimeFragmentDoesNotHideAnInlineVideo() {
        assertEquals("https://cdn.baddiehub.com/movie.mp4#t=0.1", player(inline(
                "<video src='https://cdn.baddiehub.com/movie.mp4#t=0.1'></video>")).mediaUrl);
    }

    @Test public void unusableInlinePlayerKeepsDirectVideoFallback() {
        var result = player(inline("<video></video>") + "<picture><source src='/hero.webp'></picture>"
                + "<video><source src='/direct.mp4'></video>");
        assertEquals("https://baddiehub.com/direct.mp4", result.mediaUrl);
    }

    private static java.util.List<NativeContentItem> directory(String html) {
        java.util.Map<String, NativeContentItem> rows = new java.util.LinkedHashMap<>();
        BaddieHubRepository.parseCategories(org.jsoup.Jsoup.parse(html, "https://baddiehub.com/categories/"),
                SourceConfig.defaultBaddieHub(), rows);
        return new java.util.ArrayList<>(rows.values());
    }

    @Test public void categoryUsesLazyImageAndCardSizedSrcsetWithoutChangingPage() {
        var rows = directory("<a href='/category/latina/'><img src='data:image/gif;base64,AA' "
                + "data-src='//cdn.example.org/latina.webp?size=card'>Latina</a>"
                + "<a href='/category/muscle/'><img src='/blank.gif' "
                + "srcset='/tiny.jpg 120w, /large.jpg 1200w, /muscle.jpg 500w'>Muscle</a>"
                + "<a href='/category/outdoor/'><img data-srcset='data:image/gif;base64,AAA 1x, /outdoor.jpg 2x'></a>");
        assertEquals(3, rows.size());
        assertEquals("https://baddiehub.com/category/latina/", rows.get(0).url);
        assertEquals("https://cdn.example.org/latina.webp?size=card", rows.get(0).imageUrl);
        assertEquals("https://baddiehub.com/muscle.jpg", rows.get(1).imageUrl);
        assertEquals("https://baddiehub.com/outdoor.jpg", rows.get(2).imageUrl);
        assertEquals("Outdoor", rows.get(2).title);
    }

    @Test public void realCategoryImageReplacesPlaceholderWithoutBorrowingFromNeighbor() {
        var rows = directory("<a href='/category/a/'><img src='/placeholder.jpg'>One</a>"
                + "<a href='/category/b/'>Two</a>"
                + "<a href='/category/a/?q=1'><img src='/one.jpg'>One</a>"
                + "<a href='/category/c/'><img src='javascript:void(0)' data-src='file:///tmp/no'>Three</a>"
                + "<div><img data-lazy-src='/four.jpg'><a href='/category/d/'>Four</a></div>");
        assertEquals(4, rows.size());
        assertEquals("https://baddiehub.com/one.jpg", rows.get(0).imageUrl);
        assertEquals("", rows.get(1).imageUrl);
        assertEquals("", rows.get(2).imageUrl);
        assertEquals("https://baddiehub.com/four.jpg", rows.get(3).imageUrl);
    }

    @Test public void separateDirectoryLinksMergeExplicitTitleAndImageInEitherOrder() {
        String text = "<a href='/category/only-fans/'>Only Fans</a>";
        for (String alt : new String[]{"", "Latest uploads"}) {
            String photo = "<a href='/category/only-fans/?ref=cover'><img alt='" + alt
                    + "' data-src='/cover.jpg?token=abc'></a>";
            for (String markup : new String[]{text + photo, photo + text}) {
                var rows = directory(markup);
                assertEquals(1, rows.size());
                assertEquals("Only Fans", rows.get(0).title);
                assertEquals("https://baddiehub.com/category/only-fans/", rows.get(0).url);
                assertEquals("https://baddiehub.com/cover.jpg?token=abc", rows.get(0).imageUrl);
            }
        }
    }

    @Test public void directoryRetainsEachSignedCoverRegardlessOfShapeOrSharedRendition() {
        String base = "https://baddiehub.com/";
        var rows = directory("<article><img width='480' height='240' data-src='/wide-480x240.jpg?signature=abc'>"
                + "<a href='/category/only-fans/'>Only Fans</a></article>"
                + "<a href='/category/latina/'><img src='/wide-480x240.jpg?signature=def'>Latina</a>"
                + "<a href='/category/tattoos/'><img src='/tall.jpg'>Tattoos</a>"
                + "<div><a href='/category/muscle/'>Muscle</a><a href='/category/toys/'>Toys</a>"
                + "<img src='/unrelated.jpg'></div>");
        assertEquals(5, rows.size());
        assertEquals("Only Fans", rows.get(0).title);
        assertEquals(base + "category/only-fans/", rows.get(0).url);
        assertEquals(base + "wide-480x240.jpg?signature=abc", rows.get(0).imageUrl);
        assertEquals(base + "wide-480x240.jpg?signature=def", rows.get(1).imageUrl);
        assertEquals(base + "tall.jpg", rows.get(2).imageUrl);
        assertEquals("", rows.get(3).imageUrl);
        assertEquals("", rows.get(4).imageUrl);
    }

    @Test public void acceptsOnlyBaddieHubPageHosts() {
        assertTrue(BaddieHubRepository.isBaddieHubUrl("https://baddiehub.com/lala-koi-54/"));
        assertTrue(BaddieHubRepository.isBaddieHubUrl("https://www.baddiehub.com/lala-koi-54/"));
        assertTrue(BaddieHubRepository.isBaddieHubUrl("https://WwW.BADDIEHUB.com/fixture/"));
        assertFalse(BaddieHubRepository.isBaddieHubUrl("https://www.www.baddiehub.com/fixture/"));
        assertFalse(BaddieHubRepository.isBaddieHubUrl("https://www.baddiehub.com.example.org/fixture/"));
        assertFalse(BaddieHubRepository.isBaddieHubUrl("https://cdn.baddiehub.com/a68436.mp4"));
        assertFalse(BaddieHubRepository.isBaddieHubUrl("http://baddiehub.com/lala-koi-54/"));
        assertFalse(BaddieHubRepository.isBaddieHubUrl("https://example.com/lala-koi-54/"));
    }

    @Test public void portraitGateRejectsLandscapeAndSquare() {
        assertTrue(BaddieHubRepository.isPortraitDimensions(1080, 1920, 0));
        assertTrue(BaddieHubRepository.isPortraitDimensions(720, 1280, 0));
        assertFalse(BaddieHubRepository.isPortraitDimensions(1920, 1080, 0));
        assertFalse(BaddieHubRepository.isPortraitDimensions(1080, 1080, 0));
    }

    @Test public void portraitGateHonorsRotationMetadata() {
        assertTrue(BaddieHubRepository.isPortraitDimensions(1920, 1080, 90));
        assertTrue(BaddieHubRepository.isPortraitDimensions(1920, 1080, 270));
        assertFalse(BaddieHubRepository.isPortraitDimensions(1080, 1920, 90));
    }

    @Test public void acceptsConfiguredCategoryPathsAndRejectsPaginationPaths() {
        assertEquals("only-fans", BaddieHubRepository.categorySlug(
                "https://baddiehub.com/category/only-fans/"));
        assertEquals("", BaddieHubRepository.categorySlug(
                "https://baddiehub.com/category/only-fans/page/2/"));
    }

    @Test public void showsListingKeepsAllNormalVideoCardsWithoutPortraitFiltering() {
        String html = "<main>" +
                "<a href='/portrait-clip/'><img width='320' height='480' src='/portrait.jpg' alt='Portrait clip'></a>" +
                "<a href='/landscape-clip/'><img width='640' height='360' src='/landscape.jpg' alt='Landscape clip'></a>" +
                "<a href='/square-clip/'><img width='320' height='320' src='/square.jpg' alt='Square clip'></a>" +
                "</main>";
        java.util.List<NativeContentItem> items = BaddieHubRepository.parseShowsListing(
                html,
                "https://baddiehub.com/category/sample/",
                "a[href]"
        );

        assertEquals(3, items.size());
        assertEquals("https://baddiehub.com/portrait-clip/", items.get(0).url);
        assertEquals("https://baddiehub.com/landscape-clip/", items.get(1).url);
        assertEquals("https://baddiehub.com/square-clip/", items.get(2).url);
    }

    @Test public void showsListingDoesNotUseShitTokEighteenItemCandidateCap() {
        StringBuilder html = new StringBuilder("<main>");
        for (int index = 0; index < 30; index++) {
            html.append("<a href='/clip-").append(index).append("/'>")
                    .append("<img src='/clip-").append(index).append(".jpg'></a>");
        }
        html.append("</main>");

        assertEquals(30, BaddieHubRepository.parseShowsListing(
                html.toString(),
                "https://baddiehub.com/category/sample/",
                "a[href]"
        ).size());
    }

    @Test public void longFeedSessionRetainsOnlyRecentlyUsedRelatedShelves() {
        var cache = BaddieHubRepository.relatedPageCache();
        for (int i = 0; i < 24; i++) cache.put("clip-" + i, java.util.List.of());
        cache.get("clip-0");
        cache.put("clip-24", java.util.List.of());
        assertTrue(cache.containsKey("clip-0"));
        assertFalse(cache.containsKey("clip-1"));
        for (int i = 25; i < 1_000; i++) cache.put("clip-" + i, java.util.List.of());
        assertEquals(24, cache.size());
        assertTrue(cache.containsKey("clip-999"));
    }

    @Test public void relatedListingUsesBaddieHubCardsAndExcludesCurrentVideo() {
        String html = "<main>" +
                "<a href='/current-video/'><img src='/current.jpg' alt='Current video'></a>" +
                "<a href='/related-one/'><img src='/one.jpg' alt='Related one'></a>" +
                "<a href='/related-two/'><img src='/two.jpg' alt='Related two'></a>" +
                "<a href='https://crazyshit.com/cnt/medias/123/example/'>" +
                "<img src='/wrong-source.jpg' alt='Wrong source'></a>" +
                "</main>";

        java.util.List<NativeContentItem> items = BaddieHubRepository.parseRelatedListing(
                html,
                "https://baddiehub.com/current-video/",
                "a[href]",
                "https://baddiehub.com/current-video/"
        );

        assertEquals(2, items.size());
        assertEquals("https://baddiehub.com/related-one/", items.get(0).url);
        assertEquals("https://baddiehub.com/related-two/", items.get(1).url);
        assertEquals(BaddieHubRepository.LABEL, items.get(0).uploader);
    }
    @Test public void listingSeparatesPlainNumericViewsFromTitle() {
        assertCardTitle("587", "Toni Camille");
    }

    @Test public void listingSeparatesKViewsFromTitle() {
        assertCardTitle("153K", "Hailey & Sarah");
        assertCardTitle("107K", "Dessy");
        assertCardTitle("167K", "Mandy Muse");
        assertCardTitle("76K", "Cherry Milk");
    }

    @Test public void listingSeparatesDecimalMViewsFromTitle() {
        assertCardTitle("1.2M", "Example Name");
    }

    @Test public void listingKeepsNormalTitleWithoutCount() {
        assertCardTitle("", "Example Name");
    }

    @Test public void listingPreservesNumberLeadingTitlesEvenWithViews() {
        assertCardTitle("118K", "1 v 3");
        assertCardTitle("587", "2 Friends");
        assertCardTitle("153K", "153K Challenge");
        assertEquals("2026 Highlights", listingTitle(
                "<a href='/clip/'><img src='/clip.jpg'>2026 Highlights</a>"));
        assertEquals("587 Toni Camille", listingTitle(
                "<a href='/clip/'><img src='/clip.jpg'>587 Toni Camille</a>"));
    }

    @Test public void missingHeaderUsesExplicitLinkTitle() {
        assertEquals("2 Friends", listingTitle(
                "<a href='/clip/' title='2 Friends'><img src='/clip.jpg'>"
                + "<span class='views'>153K</span></a>"));
    }

    @Test public void missingHeaderAndAttributeRemoveOnlyThumbnailMetadata() {
        assertEquals("2 Friends", listingTitle(
                "<a href='/clip/'><div class='post-thumbnail'><img src='/clip.jpg'>"
                + "<span class='views'>1.2M</span><span class='duration'>02:48</span>"
                + "</div>2 Friends</a>"));
        assertEquals("2026 Highlights", listingTitle(
                "<a href='/clip/'><div class='post-thumbnail'><img src='/clip.jpg' "
                + "alt='2026 Highlights'><span class='views'>587</span></div></a>"));
    }

    @Test public void relatedTitlesUseSameCleanExtractionAndKeepCurrentVideoExcluded() {
        String html = card("/current/", "587", "Current")
                + card("/related/", "1.2M", "1 v 3");
        java.util.List<NativeContentItem> items = BaddieHubRepository.parseRelatedListing(
                html, "https://baddiehub.com/current/", "a[href]", "https://baddiehub.com/current/");
        assertEquals(1, items.size());
        assertEquals("1 v 3", items.get(0).title);
        assertEquals("https://baddiehub.com/related/", items.get(0).url);
        assertEquals("https://baddiehub.com/thumb.jpg", items.get(0).imageUrl);
        assertEquals(BaddieHubRepository.LABEL, items.get(0).uploader);
    }

    private static void assertCardTitle(String views, String title) {
        assertEquals(title, listingTitle(card("/clip/", views, title)));
    }

    private static String listingTitle(String html) {
        return BaddieHubRepository.parseShowsListing(
                html, "https://baddiehub.com/category/sample/", "a[href]").get(0).title;
    }

    private static String card(String url, String views, String title) {
        // Structure captured from live related cards: the link wraps thumbnail metadata + header.
        // Deliberately different alt/title attributes verify that the visible header wins.
        return "<a href='" + url + "' title='Fallback title'><div class='post-thumbnail'>"
                + "<div class='post-thumbnail-container'><img src='/thumb.jpg' alt='Fallback alt'></div>"
                + "<div class='video-overlay'></div><span class='views'><i class='fa fa-eye'></i> "
                + views + "</span><span class='duration'><i class='fa fa-clock-o'></i>02:48</span>"
                + "</div><header class='entry-header'><span>" + title + "</span></header></a>";
    }
}
