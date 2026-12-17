package com.webapp.crazyshit;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static com.webapp.crazyshit.ShowsArtCatalog.lookup;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class ShowsArtCatalogTest {
    @Test public void compactAndWideMappingsAgreeWithTheReviewCatalog() throws Exception {
        Path path = Paths.get("tools/shows/catalog.json");
        if (!Files.exists(path)) path = Paths.get("..").resolve(path);
        JSONArray rows = new JSONArray(new String(Files.readAllBytes(path), java.nio.charset.StandardCharsets.UTF_8));
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String provider = row.getString("provider");
            String title = row.getString("title");
            String url = row.getString("url");
            if ("cs_show".equals(provider) || "excluded".equals(row.getString("status"))) {
                assertEquals(url, 0, lookup(url, title, false));
                assertEquals(url, 0, lookup(url, title, true));
                continue;
            }
            // Supply opaque fixture IDs for labels without an observed route.
            if (url.isEmpty()) {
                switch (provider) {
                    case "efukt": url = "https://efukt.com/series/test-" + i; break;
                    case "kaotic": url = "https://kaotic.com/category/test-" + i; break;
                    case "baddiehub": url = "https://baddiehub.com/category/test-" + i; break;
                    case "xmega": url = "https://www.xmegadrive.com/categories/test-" + i; break;
                    default: throw new AssertionError("Missing route for " + title);
                }
            }
            String asset = row.getString("asset");
            int compact = lookup(url, title, false);
            int wide = lookup(url, title, true);
            assertEquals(asset, R.drawable.class.getField(asset).getInt(null), compact);
            assertEquals(asset, R.drawable.class.getField(asset + "_wide").getInt(null), wide);
            assertNotEquals(asset, compact, wide);
        }
    }

    @Test public void routeAndProviderDisambiguateSharedOrSimilarNames() {
        assertEquals(R.drawable.show_cs_wtf, lookup("https://crazyshit.com/category/wtf", "WTF", false));
        assertEquals(R.drawable.show_kaotic_wtf, lookup("https://kaotic.com/category/wtf", "WTF", false));
        assertEquals(R.drawable.show_kaotic_fight,
                lookup("https://www.kaotic.com/categories/123/fight/", "Fight", false));
        assertEquals(R.drawable.show_cs_fights_wide,
                lookup("https://www.crazyshit.com/category/fights/?ref=a#b", "FIGHTS", true));
        assertEquals(0, lookup("https://kaotic.com/category/fight/", "WTF", true));
        assertEquals(0, lookup("https://crazyshit.com/category/unknown", "Fights", false));
        assertEquals(0, lookup("https://crazyshit.com/category/fights", "Fight", false));
        assertEquals(0, lookup("https://baddiehub.com/category/muscle/", "Outdoor", false));
        assertEquals(0, lookup("https://xmegadrive.com/categories/femdom/", "Hairy", false));
    }

    @Test public void normalizedLabelsKeepPunctuationAndMeaning() {
        String onlyFans = "https://baddiehub.com/category/only-fans/";
        assertEquals(R.drawable.show_baddiehub_only_fans, lookup(onlyFans, "OnlyFans", false));
        assertEquals(R.drawable.show_baddiehub_only_fans_wide, lookup(onlyFans, " only\u00a0  FANS ", true));
        assertEquals(R.drawable.show_cs_gallery_dumps,
                lookup("https://crazyshit.com/category/gallery-dumps", "Gallery Dumps", false));
        assertEquals(0, lookup("https://crazyshit.com/category/gallery-dumps", "Gallery Dump", false));
        assertEquals(0, lookup("https://efukt.com/series/test-41/", "Incredible Acts DEPRAVED HUMANS", true));
        assertEquals(0, lookup("https://crazyshit.com/category/war", "War this week", false));
    }

    @Test public void officialSeriesLocalFavoritesAndUnrelatedRoutesNeverReceiveCollectionTitles() {
        assertEquals(R.drawable.show_efukt_favorites,
                lookup("https://efukt.com/series/test-17/", "Favorites", false));
        assertEquals(0, lookup("app://library/favorites", "Favorites", false));
        assertEquals(0, lookup("https://efukt.com/favorites/", "Favorites", false));
        assertEquals(0, lookup("https://efukt.com/series/", "Favorites", false));
        assertEquals(0, lookup("https://crazyshit.com/series/always-be-prepared_30", "Fights", false));
        assertEquals(0, lookup("https://kaotic.com/video/9", "Funny", true));
        assertEquals(0, lookup("https://www.xmegadrive.com/categories/2/", "Footjob", false));
        assertEquals(0, lookup("https://baddiehub.com/category/outdoor/page/2", "Outdoor", true));
        assertEquals(0, lookup("https://baddiehub.com.example.org/category/only-fans", "Only Fans", false));
        assertEquals(0, lookup("https://example.org@kaotic.com/category/fight", "Fight", true));
        assertEquals(0, lookup("https://kaotic.com/category/new/", "New title", true));
        assertEquals(0, lookup(null, "Funny", true));
        assertEquals(0, lookup("https://kaotic.com/category/test/", null, false));
    }
}
