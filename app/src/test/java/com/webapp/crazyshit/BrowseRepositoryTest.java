package com.webapp.crazyshit;

import org.jsoup.Jsoup;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public class BrowseRepositoryTest {
    private static List<NativeContentItem> categories(String html) {
        return new BrowseRepository().parseBrowse(Jsoup.parse(html, BrowseRepository.CATEGORIES),
                "/category/", NativeContentItem.KIND_CATEGORY);
    }

    @Test public void liveDirectoryRejectsBothProductionTileLinksByIdentity() {
        List<NativeContentItem> items = categories(
                "<div class='row tiles tiles-grid categories'><div class='tile tile-category'>"
                + "<a href='/category/cs-productions/'><img src='/cover.jpg'></a>"
                + "<div class='meta'><h3 class='title'>"
                + "<a href='https://crazyshit.com/category/CS-Productions?ref=home'>CS PRODUCTIONS</a>"
                + "</h3></div></div><div class='tile tile-category'>"
                + "<a href='/category/accidents/'>Accidents</a></div></div>");
        assertEquals(1, items.size());
        assertEquals("Accidents", items.get(0).title);
        assertEquals("", items.get(0).imageUrl);
    }

    @Test public void directoryUsesRouteIdentityAndRetainsUnillustratedCategories() {
        List<NativeContentItem> items = categories(
                "<a href='/category/crazyshit-productions'>CS Productions</a>"
                + "<main><a href='/category/fights'>Fights</a>"
                + "<a href='https://www.crazyshit.com/category/CrazyShit-Productions/?ref=site#top'>"
                + "<img src='/cover.jpg'>Renamed section</a>"
                + "<a href='/category/memes/'>Other section</a>"
                + "<a href='/category/week-in-crazy-archived/'>Week in Crazy [Archived]</a>"
                + "<a href='/category/new-category/'>CS Productions</a></main>");

        assertEquals(3, items.size());
        assertEquals("Fights", items.get(0).title);
        assertEquals("", items.get(0).imageUrl);
        assertEquals("Week in Crazy [Archived]", items.get(1).title);
        assertEquals("https://crazyshit.com/category/new-category/", items.get(2).url);
        assertEquals("CS Productions", items.get(2).title);
    }

    @Test public void navigationAndNestedOrForeignRoutesNeverBecomeCards() {
        List<NativeContentItem> items = categories(
                "<header><a href='/category/quick-link'>Quick link</a></header>"
                + "<nav><a href='/category/animals'>Menu label</a></nav>"
                + "<main><a href='/category/?sort=new'>Sort</a>"
                + "<a href='/category/fights/page/2/'>Next page</a>"
                + "<a href='https://notcrazyshit.com/category/similar'>Lookalike</a>"
                + "<a href='https://outside.example/?url=https://crazyshit.com/category/other'>Link</a>"
                + "<a href='/category/animals'>Animals</a></main>"
                + "<footer><a href='/category/footnote'>Footnote</a></footer>");

        assertEquals(1, items.size());
        assertEquals("Animals", items.get(0).title);
    }

    @Test public void splitCardsMergeAcrossSiteAliasesWithoutReplacingTheFirstUrl() {
        List<NativeContentItem> items = categories(
                "<a href='/category/nature_sucks/'>Nature Sucks</a>"
                + "<a href='/category/funny'>Funny</a>"
                + "<a href='https://www.crazyshit.com/category/nature_sucks?ref=cover#grid'>"
                + "<img data-src='/nature.jpg'></a>");

        assertEquals(2, items.size());
        assertEquals("Nature Sucks", items.get(0).title);
        assertEquals("https://crazyshit.com/category/nature_sucks/", items.get(0).url);
        assertEquals("https://crazyshit.com/nature.jpg", items.get(0).imageUrl);
        assertEquals("Funny", items.get(1).title);
        assertEquals("", items.get(1).imageUrl);
    }
}
