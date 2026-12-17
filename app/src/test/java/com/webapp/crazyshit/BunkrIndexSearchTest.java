package com.webapp.crazyshit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public final class BunkrIndexSearchTest {
    @Test
    public void groupsFileHitsByAlbumWithoutChangingGalleryLinks() throws Exception {
        String payload = "{\"page\":1,\"results\":["
                + "{\"album_slug\":\"album_123\",\"album_name\":\"Sample Creator\","
                + "\"file_count\":12,\"thumbnail\":\"https://static.scdn.st/thumbs/a.png\","
                + "\"file_url\":\"https://bunkr.cr/f/some_file\"},"
                + "{\"album_slug\":\"album_123\",\"album_name\":\"Sample Creator\","
                + "\"file_count\":12},"
                + "{\"album_slug\":\"second_456\",\"album_name\":\"Second Album\","
                + "\"file_count\":3}]}";
        List<NativeContentItem> results = BunkrIndexSearch.parseResults(payload);
        assertEquals(2, results.size());
        assertEquals(NativeContentItem.KIND_SERIES, results.get(0).kind);
        assertEquals("Sample Creator", results.get(0).title);
        assertEquals("https://bunkr.cr/a/album_123", results.get(0).url);
        assertEquals("https://static.scdn.st/thumbs/a.png", results.get(0).imageUrl);
        assertEquals("12 files", results.get(0).description);
        assertEquals("https://bunkr.cr/a/second_456", results.get(1).url);
        assertTrue(BunkrRepository.isAlbumUrl(results.get(1).url));
    }

    private static JSONObject file(String slug) throws Exception {
        return new JSONObject().put("album_slug", "sample").put("slug", slug)
                .put("file_url", "https://bunkr.cr/f/" + slug)
                .put("download_url", "https://example.invalid/direct.mp4?token=private")
                .put("original", slug + ".mp4").put("thumbnail", "https://static.scdn.st/thumbs/" + slug + ".png");
    }

    private static NativeContentItem parse(AlbumSearchHits hits, JSONArray rows) throws Exception {
        return BunkrIndexSearch.parseResults(new JSONObject().put("page", 1)
                .put("results", rows).toString(), hits).get(0);
    }

    @Test public void retainsCoverFileAcrossPagesWithoutSharingHitsOrDownloads() throws Exception {
        AlbumSearchHits first = new AlbumSearchHits(), second = new AlbumSearchHits();
        NativeContentItem album = parse(first, new JSONArray().put(file("cover"))
                .put(file("different").put("album_slug", "another")));
        parse(second, new JSONArray().put(file("cover")).put(file("still")
                .put("original", "sample.jpg").put("file_url", "https://bunkr.cr/i/still")));
        Intent intent = new Intent();
        first.append(second).attach(intent, album, "  sample  ");
        List<NativeContentItem> matches = AlbumSearchHits.matches(intent, album.url);
        assertEquals(2, matches.size());
        assertEquals("sample", AlbumSearchHits.query(intent));
        assertEquals(album.imageUrl, matches.get(0).imageUrl);
        assertEquals("https://bunkr.cr/f/cover", matches.get(0).url);
        assertTrue(matches.get(0).sourceMediaUrl.isEmpty());
        assertEquals(album.url, matches.get(0).sourcePageUrl);
        assertTrue(matches.get(1).isImage());
        assertTrue(AlbumSearchHits.matches(intent, "https://bunkr.cr/a/another").isEmpty());
        Intent original = new Intent();
        first.attach(original, album, "sample");
        assertEquals(1, AlbumSearchHits.matches(original, album.url).size());
        Intent unrelated = new Intent();
        new AlbumSearchHits().attach(unrelated, album, "other");
        assertTrue(AlbumSearchHits.matches(unrelated, album.url).isEmpty());
    }

    @Test public void malformedFileHitsLeaveAlbumUsableWithoutPromotingUnverifiedMedia() throws Exception {
        AlbumSearchHits hits = new AlbumSearchHits();
        NativeContentItem album = parse(hits, new JSONArray()
                .put(file("one").put("file_url", "https://bunkr.cr@example.invalid/f/one"))
                .put(file("mirror").put("file_url", "https://bunkr.invalid/f/mirror"))
                .put(file("two").put("file_url", "https://bunkr.cr/f/unrelated"))
                .put(file("three").put("file_url", "https://bunkr.cr/f/three?token=x"))
                .put(file("four").put("original", "unknown.zip"))
                .put(file("five").put("file_url", "https://bunkr.cr/f/../five"))
                .put(file("six").put("mime", "image/jpeg")));
        Intent intent = new Intent();
        hits.attach(intent, album, "sample");
        assertTrue(AlbumSearchHits.matches(intent, album.url).isEmpty());
    }

    @Test public void boundedMatchesAndNoShortcutForBlankQueries() throws Exception {
        AlbumSearchHits hits = new AlbumSearchHits();
        JSONArray rows = new JSONArray();
        for (int i = 0; i < 95; i++) rows.put(file("video" + i));
        NativeContentItem album = parse(hits, rows);
        Intent intent = new Intent();
        hits.attach(intent, album, " ");
        assertTrue(AlbumSearchHits.matches(intent, album.url).isEmpty());
        hits.attach(intent, album, "sample");
        assertEquals(24, AlbumSearchHits.matches(intent, album.url).size());
    }

    @Test
    public void rejectsUnsafeAlbumIdsAndNonHttpsArtwork() throws Exception {
        String payload = "{\"page\":1,\"results\":["
                + "{\"album_slug\":\"../evil\",\"album_name\":\"Unsafe\"},"
                + "{\"album_slug\":\"safe_123\",\"album_name\":\"\","
                + "\"thumbnail\":\"http://example.com/tracker.png\"},"
                + "{\"album_slug\":\"other_123\",\"album_name\":\"Good\","
                + "\"thumbnail\":\"javascript:alert(1)\"}]}";
        List<NativeContentItem> results = BunkrIndexSearch.parseResults(payload);
        assertEquals(2, results.size());
        assertEquals("Bunkr album safe_123", results.get(0).title);
        assertTrue(results.get(0).imageUrl.isEmpty());
        assertTrue(results.get(1).imageUrl.isEmpty());
    }

    @Test
    public void preservesEmptyResultsAsAnEmptySearch() throws Exception {
        assertTrue(BunkrIndexSearch.parseResults(
                "{\"page\":1,\"pages\":0,\"total\":0,\"results\":[]}"
        ).isEmpty());
    }

    @Test
    public void rejectsUnexpectedResponsesRatherThanReportingNoMatches() {
        assertThrows(IOException.class, () -> BunkrIndexSearch.parseResults("<html>Blocked</html>"));
        assertThrows(IOException.class, () -> BunkrIndexSearch.parseResults("{\"message\":\"oops\"}"));
    }

    @Test
    public void interruptedReadReachesTheCheckedFallbackPath() {
        org.jsoup.Connection.Response response = (org.jsoup.Connection.Response)
                java.lang.reflect.Proxy.newProxyInstance(org.jsoup.Connection.Response.class.getClassLoader(),
                        new Class<?>[]{org.jsoup.Connection.Response.class}, (proxy, method, args) -> {
                            if (method.getName().equals("readBody")) throw new IOException("Interrupted read");
                            throw new AssertionError("Unexpected response method: " + method.getName());
                        });
        IOException error = assertThrows(IOException.class, () -> BunkrIndexSearch.parseResponse(response));
        assertEquals("Interrupted read", error.getMessage());
    }

    @Test
    public void encodesQueriesAndBoundsPage() {
        String url = BunkrIndexSearch.searchUrl("  sample + test  ", -5);
        assertTrue(url.startsWith("https://bunkrsearch.link/api/search?q="));
        assertTrue(url.contains("sample+%2B+test"));
        assertTrue(url.endsWith("&page=1"));
        assertTrue(BunkrIndexSearch.searchUrl("demo", 2).endsWith("&page=2"));
        assertFalse(BunkrIndexSearch.searchUrl("demo", 2).contains("balbums.st"));
    }
}
