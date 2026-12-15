package com.webapp.crazyshit;

import static org.junit.Assert.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.Test;
import java.util.List;

public class SeriesArtworkTest {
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
}
