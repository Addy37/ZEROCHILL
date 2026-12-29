package com.webapp.crazyshit;

import android.app.Application;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static com.webapp.crazyshit.ContentPreference.*;
import static com.webapp.crazyshit.OnlyFapGenderShelvesTest.creator;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class OnlyFapSourceShelvesTest {
    private static NativeContentItem model(String id) {
        return creator("Same name", "https://fapello.com/model-" + id + "/");
    }

    private static NativeContentItem profile(int id) {
        return creator("Same name", "https://cum.st/creators/patreon/" + id);
    }

    private static void assertCreators(List<NativeContentItem> expected, List<NativeContentItem> actual) {
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) assertEquals(expected.get(i).url, actual.get(i).url);
    }

    @Test public void singleSourceSkipsOtherNetworkAndRejectsUnrelatedRows() throws Exception {
        OnlyFapSourceShelves f = new OnlyFapSourceShelves(
                listing -> List.of(profile(3), model("one"), model("one"), model("two")),
                listener -> fail("OnlyHaven was not selected"));
        assertCreators(List.of(model("one"), model("two")), f.fetch(FAPELLO, 16, 0).items);
        OnlyFapSourceShelves h = new OnlyFapSourceShelves(
                listing -> { throw new AssertionError("Fapello was not selected"); },
                listener -> listener.onProgress(List.of(model("x"), profile(1), profile(2))));
        OnlyFapCategoryLoader.Batch result = h.fetch(ONLYHAVEN, 16, 0);
        assertCreators(List.of(profile(1), profile(2)), result.items);
        assertFalse(result.hasMore);
        assertFalse(OnlyFapSourceShelves.accepts(ONLYHAVEN, creator("Page", "https://cum.st/posts/1")));
        assertFalse(OnlyFapSourceShelves.accepts(FAPELLO, creator("Page", "https://fapello.com/user/2/")));
    }

    @Test public void mixedShelvesAdvanceBothPoolsWithoutRepetitionAndIgnoreDisplayNameCollisions()
            throws Exception {
        AtomicInteger loads = new AtomicInteger();
        OnlyFapSourceShelves feed = new OnlyFapSourceShelves(
                listing -> List.of(model("one"), model(listing)),
                listener -> {
                    loads.incrementAndGet();
                    listener.onProgress(List.of(profile(7)));
                    listener.onProgress(List.of(profile(1), profile(2), profile(3)));
                });
        assertCreators(List.of(model("one"), profile(1), model("new")),
                feed.fetch(FAPELLO_HAVEN, 3, 0).items);
        assertCreators(List.of(model("popular"), profile(2), profile(3)),
                feed.fetch(FAPELLO_HAVEN, 3, 3).items);
        assertCreators(List.of(model("hot")), feed.fetch(FAPELLO_HAVEN, 3, 6).items);
        assertEquals(1, loads.get());
    }

    @Test public void cachedOrSuccessfulProviderSurvivesIndependentFailure() throws Exception {
        OnlyFapSourceShelves cached = new OnlyFapSourceShelves(
                listing -> { throw new IOException("listing unavailable"); },
                listener -> {
                    listener.onProgress(List.of(profile(1)));
                    throw new IOException("refresh unavailable");
                });
        assertCreators(List.of(profile(1)), cached.fetch(FAPELLO_HAVEN, 16, 0).items);
        OnlyFapSourceShelves fresh = new OnlyFapSourceShelves(
                listing -> List.of(model("one")),
                listener -> { throw new IOException("ranking unavailable"); });
        assertCreators(List.of(model("one")), fresh.fetch(FAPELLO_HAVEN, 16, 0).items);
    }

    @Test public void missingRankingDoesNotEraseAMixedRowWhenListingOnlyRepeatsAPreviousCreator()
            throws Exception {
        AtomicInteger loads = new AtomicInteger();
        OnlyFapSourceShelves feed = new OnlyFapSourceShelves(
                listing -> List.of(model(FapelloRepository.LIST_HOT.equals(listing) ? "last" : "first")),
                listener -> {
                    loads.incrementAndGet();
                    throw new IOException("ranking unavailable");
                });
        assertCreators(List.of(model("first")), feed.fetch(FAPELLO_HAVEN, 16, 0).items);
        assertThrows(IOException.class, () -> feed.fetch(FAPELLO_HAVEN, 16, 16));
        assertCreators(List.of(model("last")), feed.fetch(FAPELLO_HAVEN, 16, 32).items);
        assertEquals(1, loads.get());
    }

    @Test public void invalidatingRefreshWhileClearingTrailingRowsStopsPublication() {
        OnlyFapSourceShelves feed = new OnlyFapSourceShelves(
                listing -> { throw new AssertionError("Unexpected Fapello request"); },
                listener -> listener.onProgress(List.of(profile(1))));
        AtomicInteger callbacks = new AtomicInteger();
        OnlyFapCategoryLoader.load(ONLYHAVEN, feed, () -> callbacks.get() < 2,
                new OnlyFapCategoryLoader.Listener() {
                    public void shelf(int index, List<NativeContentItem> items, boolean failed) {
                        assertFalse(failed);
                        assertEquals(callbacks.getAndIncrement(), index);
                        assertEquals(index == 0 ? 1 : 0, items.size());
                    }
                    public void finished(boolean failed) { fail("Refresh no longer current"); }
                });
        assertEquals(2, callbacks.get());
    }

    @Test public void cancellationBetweenSourcesPreventsSecondRequest() {
        OnlyFapSourceShelves feed = new OnlyFapSourceShelves(
                listing -> { throw new AssertionError("cancelled"); },
                listener -> Thread.currentThread().interrupt());
        try {
            assertThrows(InterruptedIOException.class, () -> feed.fetch(FAPELLO_HAVEN, 16, 0));
        } finally {
            Thread.interrupted();
        }
    }
}
