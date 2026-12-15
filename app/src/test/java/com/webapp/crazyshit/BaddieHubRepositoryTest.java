package com.webapp.crazyshit;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class BaddieHubRepositoryTest {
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

    @Test public void categoryCoverPrefersItsPortraitAndNeverFiltersTheActualVideos() {
        String url = "https://baddiehub.com/category/sample/";
        String html = "<main><a href='/wide/'><img width='640' height='360' src='/wide.jpg'></a>"
                + "<a href='/uncertain/'><img src='/unknown.jpg'></a>"
                + "<a href='/square/'><img width='320' height='320' src='/square.jpg'></a>"
                + "<a href='/tall/'><img width='320' height='480' data-src='/tall.jpg' src='/blank.gif'></a></main>"
                + "<aside><a href='/neighbor/'><img width='320' height='480' src='/other.jpg'></a></aside>";
        assertEquals(java.util.List.of("https://baddiehub.com/tall.jpg", "https://baddiehub.com/unknown.jpg"),
                BaddieHubRepository.categoryCovers(org.jsoup.Jsoup.parse(html, url), SourceConfig.defaultBaddieHub().cardLinksSelector));
        var items = BaddieHubRepository.parseShowsListing(html, url, "main a[href]");
        assertEquals(4, items.size());
        assertTrue(items.get(0).url.endsWith("/wide/"));
        assertTrue(items.get(2).url.endsWith("/square/"));
    }

    @Test public void overlappingCategoriesCanChooseDistinctArtBeyondTheFirstThreeWithoutMoreProbes() {
        var markup = new java.util.ArrayList<String>();
        for (int i = 0; i < 36; i++) {
            markup.add("<a href='/clip-" + i + "/'><img data-src='/art-" + i + ".jpg'></a>");
        }
        String base = "https://baddiehub.com/category/";
        String selector = SourceConfig.defaultBaddieHub().cardLinksSelector;
        var first = BaddieHubRepository.categoryCovers(
                org.jsoup.Jsoup.parse(String.join("", markup), base + "one/"), selector);
        assertEquals(24, first.size());
        java.util.Collections.reverse(markup);
        var reordered = BaddieHubRepository.categoryCovers(
                org.jsoup.Jsoup.parse(String.join("", markup), base + "one/"), selector);
        assertEquals(first, reordered);
        var other = BaddieHubRepository.categoryCovers(
                org.jsoup.Jsoup.parse(String.join("", markup), base + "two/"), selector);
        assertFalse(first.equals(other));
        var occupied = new java.util.HashSet<>(first.subList(0, 12));
        var choices = BaddieHubRepository.availableCovers(first, "https://example.org/directory", occupied);
        assertEquals(first.subList(12, 15), choices.subList(0, 3));
        assertEquals("https://example.org/directory", choices.get(3));
        assertEquals(4, choices.size());
    }

    @Test public void coverSelectionSkipsClaimedSizesButPreservesActualUrlsAndDifferentImages() {
        String base = "https://cdn.example.org/";
        String resized = base + "card-420x630.jpg?w=420";
        String original = base + "card.jpg";
        String other = base + "image?id=23&width=900";
        var claimed = java.util.Set.of(original, BaddieHubRepository.coverKey(base + "image?id=24"));
        var candidates = java.util.List.of(resized, original, other, base + "image?id=24&resize=small");
        assertEquals(java.util.List.of(other), BaddieHubRepository.availableCovers(candidates, resized, claimed));
        assertEquals(java.util.List.of(resized, other, base + "image?id=24&resize=small"),
                BaddieHubRepository.availableCovers(candidates, original, java.util.Set.of()));
    }

    @Test public void coverPoolUnderstandsPortraitFileDimensionsAndOnlyUnambiguousSiblingImages() {
        String base = "https://baddiehub.com/";
        String html = "<main><article><img width='400' height='250' data-src='/real-360x560.jpg?signature=abc'>"
                + "<a href='/real/'>Clip</a></article>"
                + "<article><a href='/wide/'><img src='/wide-720x480.jpg'></a></article>"
                + "<div><a href='/a/'>A</a><a href='/b/'>B</a><img src='/unrelated.jpg'></div></main>";
        var choices = BaddieHubRepository.categoryCovers(org.jsoup.Jsoup.parse(html, base + "category/example/"),
                SourceConfig.defaultBaddieHub().cardLinksSelector);
        assertEquals(java.util.List.of(base + "real-360x560.jpg?signature=abc"), choices);
        assertEquals(base + "real.jpg", BaddieHubRepository.coverKey(choices.get(0)));
    }

    @Test public void acceptsOnlyBaddieHubPageHosts() {
        assertTrue(BaddieHubRepository.isBaddieHubUrl("https://baddiehub.com/lala-koi-54/"));
        assertTrue(BaddieHubRepository.isBaddieHubUrl("https://www.baddiehub.com/lala-koi-54/"));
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
                "<a href='/portrait-clip/'><img src='/portrait.jpg' alt='Portrait clip'></a>" +
                "<a href='/landscape-clip/'><img src='/landscape.jpg' alt='Landscape clip'></a>" +
                "</main>";
        java.util.List<NativeContentItem> items = BaddieHubRepository.parseShowsListing(
                html,
                "https://baddiehub.com/category/sample/",
                "a[href]"
        );

        assertEquals(2, items.size());
        assertEquals("https://baddiehub.com/portrait-clip/", items.get(0).url);
        assertEquals("https://baddiehub.com/landscape-clip/", items.get(1).url);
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
