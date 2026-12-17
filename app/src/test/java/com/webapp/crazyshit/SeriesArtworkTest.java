package com.webapp.crazyshit;

import static org.junit.Assert.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.Test;
import java.util.List;

public class SeriesArtworkTest {
    @Test public void noCoverIsBorrowedFromAnotherDirectoryEntry() {
        String grid = "<div><h2><a href='/category/fights'>Fights</a></h2>"
                + "<div><a href='/category/funny'>Funny</a><img src='/only-for-funny.jpg'></div></div>";
        List<NativeContentItem> cs = new BrowseRepository().parseBrowse(
                Jsoup.parse(grid, BrowseRepository.CATEGORIES), "/category/", NativeContentItem.KIND_CATEGORY);
        assertEquals(2, cs.size());
        assertEquals("", cs.get(0).imageUrl);
        assertTrue(cs.get(1).imageUrl.endsWith("/only-for-funny.jpg"));

        String series = "<div><a href='/series/fixture-1/'>Favorites</a>"
                + "<a href='/series/fixture-2/'><img src='/second.jpg'>Camtastrophes</a></div>";
        List<NativeContentItem> efukt = new EfuktRepository().parseSeries(Jsoup.parse(series, EfuktRepository.SERIES));
        assertEquals(2, efukt.size());
        assertEquals("Favorites", efukt.get(0).title);
        assertEquals("", efukt.get(0).imageUrl);
        assertTrue(efukt.get(1).imageUrl.endsWith("/second.jpg"));
    }

    @Test public void separatesPortraitFromTitleAndPreservesOfficialTotals() throws Exception {
        Document doc = Jsoup.parse("<a href='/series/example_30/'>"
                + "<img class='series-logo' src='/assets/title.png' alt='Example' width='650' height='80'>"
                + "<img class='poster' data-src='/assets/poster.jpg' width='300' height='450'>"
                + "<h2>Example</h2><p>A series description.</p>"
                + "<span>182 Episodes</span><span>21.8M Views</span></a>", "https://crazyshit.com/");
        List<NativeContentItem> items = new BrowseRepository().parseBrowse(doc, "/series/", NativeContentItem.KIND_SERIES);
        assertEquals(1, items.size());
        NativeContentItem item = items.get(0);
        assertEquals("Example", item.title);
        assertEquals("https://crazyshit.com/assets/poster.jpg", item.imageUrl);
        assertEquals("https://crazyshit.com/assets/title.png", item.seriesArtwork.logo);
        assertEquals("182", item.seriesArtwork.episodes);
        assertEquals("21.8M", item.seriesArtwork.views);
        assertEquals("A series description.", item.description);
    }

    @Test public void adjacentInlineCountersKeepTheirTextBoundaries() {
        Document doc = Jsoup.parse("<div><span><b>1,234</b><i>Episodes</i></span>"
                + "<span><b>21.8M</b><i>Views</i></span></div>");
        SeriesArtwork metadata = SeriesArtwork.fromCard(doc.selectFirst("div"));
        assertEquals("1,234", metadata.episodes);
        assertEquals("21.8M", metadata.views);

        Document single = Jsoup.parse("<div><span>1 Episode</span><span>987 Views</span></div>");
        SeriesArtwork singleMetadata = SeriesArtwork.fromCard(single.selectFirst("div"));
        assertEquals("1", singleMetadata.episodes);
        assertEquals("987", singleMetadata.views);
    }

    @Test public void missingLogoFallsBackWithoutTreatingNavigationArtworkAsSeriesTitle() {
        Document doc = Jsoup.parse("<a href='/series/example_30/'>"
                + "<img class='site-logo' src='/assets/logo.png'><h3>Example</h3>"
                + "<img width='300' height='450' src='/assets/poster.jpg'></a>",
                "https://crazyshit.com/");
        NativeContentItem item = new BrowseRepository().parseBrowse(doc, "/series/", NativeContentItem.KIND_SERIES).get(0);
        assertEquals("", item.seriesArtwork.logo);
        assertTrue(item.imageUrl.endsWith("poster.jpg"));
        assertEquals("", item.seriesArtwork.episodes);
        assertFalse(SeriesArtwork.applies("https://example.com/series/example/"));
        assertFalse(SeriesArtwork.applies("https://crazyshit.com/category/example/"));
    }

    private static List<NativeContentItem> listing(String html) {
        return new BrowseRepository().parseBrowse(Jsoup.parse(html, BrowseRepository.SERIES),
                "/series/", NativeContentItem.KIND_SERIES);
    }

    @Test public void sortLinksAreNotShowsAndARealSeriesCanStillBeCalledPopular() {
        List<NativeContentItem> shows = listing("<a href='/series/?sort=popular'>Popular</a>"
                + "<a href='/series/popular/'>Popular</a>"
                + "<a href='https://www.crazyshit.com/series/#popular'>Popular</a>"
                + "<a href='/series/popular/page/2'>More</a>"
                + "<a href='https://notcrazyshit.com/series/wrong_1/'>Other</a>"
                + "<a href='/series/popular_33/'>Popular</a>");
        assertEquals(1, shows.size());
        assertEquals("Popular", shows.get(0).title);
        assertTrue(shows.get(0).url.endsWith("/popular_33/"));
        assertFalse(SeriesArtwork.applies("https://crazyshit.com/series/Popular?order=all"));
    }

    @Test public void incompleteCardsCannotBorrowOtherShowsEpisodesOrTitleLogos() {
        List<NativeContentItem> shows = listing("<div><a href='/series/one_1/'>One</a>"
                + "<a href='/series/two_2/'><img src='/assets/two.jpg'>Two</a>"
                + "<a href='/series/three_3/'><img class='episode-thumbnail' src='/new.jpg'>Three</a>"
                + "<a href='/series/four_4/'><img class='series-logo' src='/title.png'>Four</a></div>");
        assertEquals(4, shows.size());
        assertEquals("", shows.get(0).imageUrl);
        assertTrue(shows.get(1).imageUrl.endsWith("two.jpg"));
        assertEquals("", shows.get(2).imageUrl);
        assertEquals("", shows.get(3).imageUrl);
        assertTrue(shows.get(3).seriesArtwork.logo.endsWith("title.png"));
    }

    @Test public void explicitCssPosterBeatsGenericPortraitOrEpisodeInSameCard() {
        NativeContentItem show = listing("<a href='/series/sample_9/'>"
                + "<img width='200' height='500' src='/portrait.jpg'>"
                + "<img class='episode-poster' src='/video.jpg'>"
                + "<div class='series-poster' style='background-image:url(/cover.jpg)'></div>"
                + "<h2>Sample</h2></a>").get(0);
        assertEquals("https://crazyshit.com/cover.jpg", show.imageUrl);
        assertEquals(show.imageUrl, show.seriesArtwork.poster);
    }

    @Test public void splitCardsAndSnapshotsKeepTheOfficialPosterOverAnEpisode() throws Exception {
        List<NativeContentItem> shows = listing("<a href='/series/sample_9/'>Sample"
                + "<img src='/thumbs/2026/01/old.jpg' width='200' height='400'></a>"
                + "<a href='https://www.crazyshit.com/series/sample_9?ref=popular'>"
                + "<img class='series-logo' src='/badge.png'><span>99 Episodes</span></a>"
                + "<a href='/series/sample_9#top'><img src='/thumbs/2026/01/one.jpg'>"
                + "<img class='series-poster' data-src='/cover.jpg'></a>");
        assertEquals(1, shows.size());
        NativeContentItem item = shows.get(0);
        assertEquals("https://crazyshit.com/cover.jpg", item.imageUrl);
        assertEquals(item.imageUrl, item.seriesArtwork.poster);
        assertEquals("99", item.seriesArtwork.episodes);
        org.json.JSONObject snapshot = ContentItemCodec.encode(item)
                .put("image", "https://media.crazyshit.com/thumbs/2026/05/episode.jpg");
        NativeContentItem decoded = ContentItemCodec.decode(snapshot);
        assertEquals(item.imageUrl, decoded.imageUrl);
        assertEquals(item.seriesArtwork.logo, decoded.seriesArtwork.logo);
        snapshot.remove("seriesPoster");
        NativeContentItem legacy = ContentItemCodec.decode(snapshot);
        assertEquals("", legacy.imageUrl);
        assertEquals(item.imageUrl, legacy.merge(decoded).imageUrl);
        assertEquals(item.seriesArtwork.logo, legacy.seriesArtwork.logo);
    }

    @Test public void headerlessDetailRequiresAnExplicitSeriesRole() {
        String url = "https://crazyshit.com/series/unscoped_8/";
        SeriesArtwork.remember(url, Jsoup.parse("<img class='poster' src='/episode.jpg'>"
                + "<a href='/series/another_2/'><img class='series-poster' src='/wrong.jpg'></a>"
                + "<img class='series-poster' src='/right.jpg'>", url));
        assertEquals("https://crazyshit.com/right.jpg", SeriesArtwork.details(url).poster);
    }

    @Test public void detailCacheUsesOnlyThisSeriesAndKeepsArtworkAcrossPartialRefresh() {
        String url = "https://www.crazyshit.com/series/identity_3/?mode=popular";
        SeriesArtwork.remember(url, Jsoup.parse("<section class='series-header'>"
                + "<a href='/cnt/medias/998/'><img class='poster' src='/episode.jpg'></a>"
                + "<a href='/series/another_1/'><img class='series-logo' src='/wrong.png'></a>"
                + "<img class='series-logo' data-original='/official.png'>"
                + "<div class='series-poster'><img data-src='/series.jpg'></div></section>", url));
        String canonical = "https://crazyshit.com/series/identity_3";
        SeriesArtwork.remember(canonical, Jsoup.parse("<div class='series-meta'>7 Episodes</div>", canonical));
        SeriesArtwork art = SeriesArtwork.details(canonical + "/#details");
        assertEquals("https://www.crazyshit.com/official.png", art.logo);
        assertEquals("https://www.crazyshit.com/series.jpg", art.poster);
        assertEquals("7", art.episodes);
        assertNull(SeriesArtwork.details("https://example.net/series/identity_3"));
        assertNull(SeriesArtwork.details("https://crazyshit.com/series/identity_4"));
    }

    private static final String PREPARED =
            "https://media.crazyshit.com/content/collections/59/86/a7/5986a796616e67f2c8749bd4bd916fe6.png";

    @Test public void seriesPlayIsAnActionAndNeverTakesTheFirstEpisodeOrItsThumbnail() {
        String url = "https://crazyshit.com/series/always-be-prepared_30/";
        Document page = Jsoup.parse("<div class='collection-header'>"
                + "<h1><img alt='ALWAYS BE PREPARED' src='" + PREPARED + "'></h1>"
                + "<span>182 Episodes</span><span>21.8M Views</span>"
                + "<a title='Play latest from ALWAYS BE PREPARED' href='/cnt/medias/120'>Play</a></div>"
                + "<article><a href='/cnt/medias/120'><img src='/first.jpg'></a>"
                + "<h2><a href='/cnt/medias/120'>The first episode</a></h2></article>"
                + "<article><a href='/cnt/medias/119' title='The second episode'></a></article>", url);
        List<NativeContentItem> episodes = new CrazyShitRepository().parseFeed(page, url, 1);
        assertEquals(2, episodes.size());
        assertEquals("The first episode", episodes.get(0).title);
        assertEquals("https://crazyshit.com/first.jpg", episodes.get(0).imageUrl);
        assertEquals("", episodes.get(1).imageUrl);
        SeriesArtwork metadata = SeriesArtwork.details(url);
        assertEquals(PREPARED, metadata.logo);
        assertEquals("", metadata.poster);
        assertEquals("182", metadata.episodes);
        assertEquals("21.8M", metadata.views);
    }

    @Test public void collectionWordmarkSurvivesLazyAndCssHeadersWithoutLeakingOtherCollections() {
        String url = "https://crazyshit.com/series/fixture_41/";
        Document page = Jsoup.parse("<nav><img src='/content/collections/nav.png'></nav>"
                + "<a href='/series/other_3/'><img class='series-logo' src='/content/collections/other.png'></a>"
                + "<img class='poster' width='300' height='420' src='/content/collections/portrait.png'>"
                + "<a href='/cnt/medias/12' aria-label='Play latest episode of Sample'>"
                + "<img data-src='" + PREPARED + "' src='/loading.gif'></a>"
                + "<div class='series-info'>50 Episodes</div>"
                + "<a href='/cnt/medias/11'><img src='/content/collections/wrong.png'>Episode 11</a>", url);
        List<NativeContentItem> episodes = new CrazyShitRepository().parseFeed(page, url, 1);
        assertEquals(1, episodes.size());
        assertEquals("Episode 11", episodes.get(0).title);
        assertEquals("", episodes.get(0).imageUrl);
        assertEquals(PREPARED, SeriesArtwork.details(url).logo);
        assertEquals("50", SeriesArtwork.details(url).episodes);
        SeriesArtwork.remember(url, Jsoup.parse("<h1 style='background:url(/content/collections/fresh.webp)'></h1>", url));
        assertEquals("https://crazyshit.com/content/collections/fresh.webp", SeriesArtwork.details(url).logo);
    }

    @Test public void aRedirectCannotReplaceTheSelectedSeriesLogoAndPlainPlayDoesNotBecomeAnEpisode() {
        String url = "https://crazyshit.com/series/selected_55/";
        Document page = Jsoup.parse("<div class='series-header'><img class='series-logo' src='/selected.png'>"
                + "<a href='/cnt/medias/93'>PLAY</a></div><a href='/cnt/medias/77'>Episode</a>", url);
        List<NativeContentItem> episodes = new CrazyShitRepository().parseFeed(page, url, 1);
        assertEquals(1, episodes.size());
        assertEquals("Episode", episodes.get(0).title);
        SeriesArtwork.remember(url, Jsoup.parse("<img class='series-logo' src='/other.png'>",
                "https://crazyshit.com/series/other_56/"));
        assertEquals("https://crazyshit.com/selected.png", SeriesArtwork.details(url).logo);
    }

    @Test public void ownerWordmarkOnlyFillsTheExactMissingTitleAndNeverReplacesAPoster() {
        List<NativeContentItem> items = listing("<a href='/series/always-be-prepared_30/'>"
                + "<img src='/content/collections/portrait.png'>Always Be Prepared</a>"
                + "<a href='/series/always-be-prepared_28/'>Always Be Prepared</a>");
        assertEquals(PREPARED, items.get(0).seriesArtwork.logo);
        assertEquals("https://crazyshit.com/content/collections/portrait.png", items.get(0).imageUrl);
        assertEquals("", items.get(1).seriesArtwork.logo);
        NativeContentItem live = listing("<a href='/series/always-be-prepared_30/'>"
                + "<img class='collection-logo' src='/new.png'>Always Be Prepared</a>").get(0);
        assertEquals("https://crazyshit.com/new.png", live.seriesArtwork.logo);
        assertEquals("", live.imageUrl);
    }

    @Test public void controlFilterAppliesOnlyToSeriesAndIncludesFollowingPages() {
        String url = "https://crazyshit.com/series/test_12/";
        Document page = Jsoup.parse("<a href='/cnt/medias/45' title='Play latest from Test'>Play</a>"
                + "<a href='/cnt/medias/42'>Actual episode</a>", url);
        CrazyShitRepository repository = new CrazyShitRepository();
        assertEquals(1, repository.parseFeed(page, url, 2).size());
        assertEquals(2, repository.parseFeed(page, "https://crazyshit.com/category/test/", 1).size());
        assertFalse(SeriesArtwork.playLatest("A new way to play latest from Test"));
    }
}
