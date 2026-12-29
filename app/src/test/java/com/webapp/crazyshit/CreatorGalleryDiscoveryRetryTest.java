package com.webapp.crazyshit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** Exercise the same no-listener path and saved session that Smart Cache uses across slices. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, shadows = {
        CreatorGalleryDiscoveryRetryTest.Bunkr.class,
        CreatorGalleryDiscoveryRetryTest.Fapello.class,
        CreatorGalleryDiscoveryRetryTest.OnlyHaven.class,
        CreatorGalleryDiscoveryRetryTest.WikiFeet.class
})
public class CreatorGalleryDiscoveryRetryTest {
    private static final String RETIRED = "retiredfixture";
    private static final String CURRENT = "currentfixture";
    private static final String OLD_PROFILE = "https://fapello.com/" + RETIRED + "/";
    private static final String NEW_PROFILE = "https://fapello.com/" + CURRENT + "/";
    private static final AtomicInteger DISCOVERIES = new AtomicInteger();
    private static final AtomicInteger OLD_REQUESTS = new AtomicInteger();
    private static final AtomicInteger RECOVERIES = new AtomicInteger();
    private static final AtomicInteger FIRST_PAGES = new AtomicInteger();
    private static final AtomicInteger SECOND_PAGES = new AtomicInteger();
    private static volatile boolean unavailable;
    private String session;

    @Before public void reset() {
        unavailable = false;
        DISCOVERIES.set(0);
        OLD_REQUESTS.set(0);
        RECOVERIES.set(0);
        FIRST_PAGES.set(0);
        SECOND_PAGES.set(0);
        session = BunkrGallerySessionStore.createCreator(
                "Fixture", BunkrRepository.searchUrl(CURRENT), "fixture:discovery");
    }

    private void fetch(String query, String profile, List<String> aliases) throws IOException {
        new BunkrCreatorGalleryRepository().fetchNextPage(RuntimeEnvironment.getApplication(), session,
                query, profile, query, List.of(), List.of(), List.of(), aliases, null);
    }

    private void assertFirstPageSaved() throws Exception {
        BunkrGallerySessionStore.Snapshot saved = BunkrGallerySessionStore.committedSnapshot(session);
        assertEquals(1, saved.currentPage);
        assertFalse(saved.endReached);
        assertEquals(1, saved.items.size());
        assertEquals(NEW_PROFILE + "1/", saved.items.get(0).url);
        JSONObject cursor = new JSONObject(saved.cursor);
        assertTrue(cursor.getBoolean("fapelloLoaded"));
        assertEquals(0, cursor.getInt("fapelloSearchFailures"));
        JSONArray pending = cursor.getJSONArray("pendingModels");
        assertEquals(1, pending.length());
        assertEquals(NEW_PROFILE, pending.getJSONObject(0).getString("url"));
        assertEquals(2, pending.getJSONObject(0).getInt("next"));
    }

    @Test public void catalogAlreadyContainsReplacementWhenSelectedProfileReturns404() throws Exception {
        // Without a first-paint listener the catalog publishes before any profile request starts.
        List<String> aliases = List.of(RETIRED, CURRENT);
        fetch(RETIRED, OLD_PROFILE, aliases);
        assertEquals(1, DISCOVERIES.get());
        assertEquals(1, OLD_REQUESTS.get());
        assertEquals(1, RECOVERIES.get());
        assertEquals(1, FIRST_PAGES.get());
        assertFirstPageSaved();

        fetch(RETIRED, OLD_PROFILE, aliases);
        assertEquals(1, FIRST_PAGES.get());
        assertEquals(1, SECOND_PAGES.get());
        BunkrGallerySessionStore.Snapshot saved = BunkrGallerySessionStore.committedSnapshot(session);
        assertEquals(2, saved.currentPage);
        assertTrue(saved.endReached);
        assertEquals(2, saved.items.size());
        assertEquals(NEW_PROFILE + "2/", saved.items.get(1).url);
        assertEquals(0, new JSONObject(saved.cursor).getJSONArray("pendingModels").length());
    }

    @Test public void selectedProfileWithoutAliasesGetsItsReplacementInTheFirstBatch() throws Exception {
        fetch(RETIRED, OLD_PROFILE, List.of());
        assertEquals(0, DISCOVERIES.get());
        assertEquals(1, OLD_REQUESTS.get());
        assertEquals(1, RECOVERIES.get());
        assertEquals(1, FIRST_PAGES.get());
        assertEquals(0, SECOND_PAGES.get());
        assertFirstPageSaved();
        assertEquals(0L, BunkrCreatorGalleryRepository.missingProfileTime(
                BunkrGallerySessionStore.committedSnapshot(session).cursor));
    }

    @Test public void totalDiscoveryFailureKeepsThrottledCatalogEligibleOnNextAttempt() throws Exception {
        unavailable = true;
        IOException error = assertThrows(IOException.class, () -> fetch(CURRENT, "", List.of(CURRENT)));
        assertTrue(BunkrCreatorGalleryRepository.rateLimitDelay(error) >= 120_000L);
        assertEquals(1, DISCOVERIES.get());
        assertEquals(0, FIRST_PAGES.get());
        BunkrGallerySessionStore.Snapshot before = BunkrGallerySessionStore.committedSnapshot(session);
        assertEquals(0, before.currentPage);
        assertTrue(before.items.isEmpty());
        assertTrue(before.cursor.isEmpty());

        // The worker requests another slice on the very same session after the provider cooldown.
        unavailable = false;
        fetch(CURRENT, "", List.of(CURRENT));
        assertEquals(2, DISCOVERIES.get());
        assertEquals(1, FIRST_PAGES.get());
        assertFirstPageSaved();
    }

    private static FapelloRepository.Model replacement() {
        return new FapelloRepository.Model(CURRENT, NEW_PROFILE, "");
    }

    @Implements(value = FapelloRepository.class, isInAndroidSdk = false)
    public static class Fapello {
        @Implementation protected List<FapelloRepository.Model> searchGalleryModels(
                Context app, String query, int limit) throws IOException {
            if (!CURRENT.equals(query)) return List.of();
            DISCOVERIES.incrementAndGet();
            if (unavailable) throw new FapelloSourceException(
                    FapelloSourceException.Reason.RATE_LIMITED, 429, "Fixture throttled");
            return List.of(replacement());
        }

        @Implementation protected FapelloRepository.Model findReplacementProfile(
                Context app, FapelloRepository.Model model) {
            RECOVERIES.incrementAndGet();
            return replacement();
        }

        @Implementation protected FapelloRepository.MediaPage fetchGalleryModelMediaPage(
                Context app, FapelloRepository.Model model, int page) throws IOException {
            if (OLD_PROFILE.equals(model.url)) {
                OLD_REQUESTS.incrementAndGet();
                throw new FapelloSourceException(FapelloSourceException.Reason.NOT_FOUND, 404, "Retired fixture");
            }
            if (page == 1) FIRST_PAGES.incrementAndGet();
            else if (page == 2) SECOND_PAGES.incrementAndGet();
            NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_IMAGE, "Fixture",
                    model.url + page + "/", "https://example.invalid/" + page + ".jpg", "", model.url, "");
            return new FapelloRepository.MediaPage(List.of(item), page == 1, "");
        }
    }

    @Implements(value = BunkrRepository.class, isInAndroidSdk = false)
    public static class Bunkr {
        @Implementation protected List<NativeContentItem> searchAlbums(
                Context app, String query, int page) throws IOException {
            if (unavailable) throw new IOException("Fixture unavailable");
            return List.of();
        }
    }

    @Implements(value = OnlyHavenRepository.class, isInAndroidSdk = false)
    public static class OnlyHaven {
        @Implementation protected List<OnlyHavenRepository.Creator> searchGalleryCreators(
                Context app, String query, int limit) throws IOException {
            if (unavailable) throw new IOException("Fixture unavailable");
            return List.of();
        }
    }

    @Implements(value = WikiFeetRepository.class, isInAndroidSdk = false)
    public static class WikiFeet {
        @Implementation protected List<WikiFeetRepository.Creator> searchConfirmedCreators(
                Context app, String query, int limit) throws IOException {
            if (unavailable) throw new IOException("Fixture unavailable");
            return List.of();
        }
    }
}
